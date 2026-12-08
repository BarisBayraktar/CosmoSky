package dev.astrobaris.cosmosky.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.astrobaris.cosmosky.oauth.OAuthSession
import dev.astrobaris.cosmosky.oauth.PendingOAuthRequest
import dev.astrobaris.cosmosky.oauth.Pkce
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class NotificationCursor(
    val initialized: Boolean = false,
    val lastSeenIndexedAt: String? = null,
    val seenUris: List<String> = emptyList(),
)

interface SecretCipher {
    fun encrypt(plaintext: ByteArray): ByteArray
    fun decrypt(ciphertext: ByteArray): ByteArray
    fun resetKey()
}

/**
 * Stores OAuth session and pending PKCE/PAR state encrypted via Android Keystore AES-256-GCM
 * on top of asynchronous Jetpack DataStore. CosmoSky never stores a user's password.
 */
interface SessionStore {
    val sessionFlow: Flow<OAuthSession?>
    suspend fun getSession(): OAuthSession?
    suspend fun saveSession(session: OAuthSession)
    suspend fun updatePdsNonce(expectedDid: String, nonce: String)
    suspend fun savePendingRequest(request: PendingOAuthRequest)
    suspend fun peekPendingRequest(): PendingOAuthRequest?
    suspend fun consumePendingRequest(): PendingOAuthRequest?
    suspend fun consumePendingRequestIfStateMatches(expectedState: String): PendingOAuthRequest?
    suspend fun getNotificationCursor(): NotificationCursor
    suspend fun saveNotificationCursor(expectedDid: String, cursor: NotificationCursor)
    suspend fun clearAll()
}

class AndroidKeyStoreAesGcmCipher(
    private val alias: String = DEFAULT_ALIAS,
) : SecretCipher {
    private val lock = Any()

    override fun encrypt(plaintext: ByteArray): ByteArray = synchronized(lock) {
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext)
        ByteArray(2 + iv.size + encrypted.size).apply {
            this[0] = FORMAT_VERSION
            this[1] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 2, iv.size)
            System.arraycopy(encrypted, 0, this, 2 + iv.size, encrypted.size)
        }
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray = synchronized(lock) {
        if (ciphertext.size < 3 || ciphertext[0] != FORMAT_VERSION) {
            throw GeneralSecurityException("Unsupported encrypted payload format.")
        }
        val ivLen = ciphertext[1].toInt() and 0xFF
        if (ivLen <= 0 || 2 + ivLen >= ciphertext.size) {
            throw GeneralSecurityException("Invalid IV length in encrypted payload.")
        }
        val iv = ciphertext.copyOfRange(2, 2 + ivLen)
        val body = ciphertext.copyOfRange(2 + ivLen, ciphertext.size)
        val key = getExistingKey() ?: throw GeneralSecurityException("AndroidKeyStore key missing.")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.doFinal(body)
    }

    override fun resetKey() = synchronized(lock) {
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(alias)) ks.deleteEntry(alias)
        }
        Unit
    }

    private fun getExistingKey(): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return runCatching { ks.getKey(alias, null) as? SecretKey }.getOrNull()
    }

    private fun getOrCreateKey(): SecretKey {
        getExistingKey()?.let { return it }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val FORMAT_VERSION: Byte = 1
        private const val GCM_TAG_BITS = 128
        const val DEFAULT_ALIAS = "cosmosky_session_aes256_gcm_v1"
    }
}

class DataStoreSessionStore(
    context: Context,
    private val cipher: SecretCipher = AndroidKeyStoreAesGcmCipher(),
) : SessionStore {
    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()

    private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { appContext.preferencesDataStoreFile(STORE_FILE_NAME) },
    )

    override val sessionFlow: Flow<OAuthSession?> = dataStore.data.map { prefs ->
        decodeEncrypted<OAuthSession>(prefs[KEY_SESSION])
    }

    override suspend fun getSession(): OAuthSession? {
        val prefs = dataStore.data.first()
        val raw = prefs[KEY_SESSION] ?: return null
        val decoded = decodeEncrypted<OAuthSession>(raw)
        if (decoded == null) {
            // Recover gracefully from Keystore reset / D2D corruption without crashing on launch.
            clearAll()
        }
        return decoded
    }

    override suspend fun saveSession(session: OAuthSession) = mutex.withLock {
        val encoded = encodeEncrypted(session)
        dataStore.edit { prefs ->
            prefs[KEY_SESSION] = encoded
        }
        Unit
    }

    override suspend fun updatePdsNonce(expectedDid: String, nonce: String) = mutex.withLock {
        val current = decodeEncrypted<OAuthSession>(dataStore.data.first()[KEY_SESSION]) ?: return@withLock
        if (current.did != expectedDid) return@withLock
        val encoded = encodeEncrypted(current.copy(pdsDpopNonce = nonce))
        dataStore.edit { prefs ->
            prefs[KEY_SESSION] = encoded
        }
        Unit
    }

    override suspend fun savePendingRequest(request: PendingOAuthRequest) = mutex.withLock {
        val encoded = encodeEncrypted(request)
        dataStore.edit { prefs ->
            prefs[KEY_PENDING_OAUTH] = encoded
        }
        Unit
    }

    override suspend fun peekPendingRequest(): PendingOAuthRequest? = mutex.withLock {
        decodeEncrypted<PendingOAuthRequest>(dataStore.data.first()[KEY_PENDING_OAUTH])
    }

    override suspend fun consumePendingRequest(): PendingOAuthRequest? = mutex.withLock {
        var result: PendingOAuthRequest? = null
        dataStore.edit { prefs ->
            result = decodeEncrypted<PendingOAuthRequest>(prefs[KEY_PENDING_OAUTH])
            prefs.remove(KEY_PENDING_OAUTH)
        }
        result
    }

    override suspend fun consumePendingRequestIfStateMatches(expectedState: String): PendingOAuthRequest? =
        mutex.withLock {
            var matched: PendingOAuthRequest? = null
            dataStore.edit { prefs ->
                val current = decodeEncrypted<PendingOAuthRequest>(prefs[KEY_PENDING_OAUTH])
                if (current != null && Pkce.constantTimeEquals(current.state, expectedState)) {
                    matched = current
                    prefs.remove(KEY_PENDING_OAUTH)
                }
            }
            matched
        }

    override suspend fun getNotificationCursor(): NotificationCursor {
        val raw = dataStore.data.first()[KEY_NOTIF_CURSOR] ?: return NotificationCursor()
        return decodeEncrypted<NotificationCursor>(raw) ?: NotificationCursor()
    }

    override suspend fun saveNotificationCursor(expectedDid: String, cursor: NotificationCursor) = mutex.withLock {
        // Prevent an in-flight worker from writing cursor state back after sign-out or account switch.
        val activeSession = decodeEncrypted<OAuthSession>(dataStore.data.first()[KEY_SESSION]) ?: return@withLock
        if (activeSession.did != expectedDid) return@withLock
        val encoded = encodeEncrypted(cursor)
        dataStore.edit { prefs ->
            prefs[KEY_NOTIF_CURSOR] = encoded
        }
        Unit
    }

    override suspend fun clearAll() = mutex.withLock {
        dataStore.edit { it.clear() }
        Unit
    }

    private inline fun <reified T> encodeEncrypted(value: T): String {
        val plaintext = json.encodeToString(value).toByteArray(Charsets.UTF_8)
        val encrypted = cipher.encrypt(plaintext)
        return Base64.getEncoder().encodeToString(encrypted)
    }

    private inline fun <reified T> decodeEncrypted(encoded: String?): T? {
        if (encoded.isNullOrBlank()) return null
        return runCatching {
            val encrypted = Base64.getDecoder().decode(encoded)
            val plaintext = cipher.decrypt(encrypted)
            json.decodeFromString<T>(plaintext.toString(Charsets.UTF_8))
        }.getOrNull()
    }

    companion object {
        private const val STORE_FILE_NAME = "cosmosky_session"
        private val KEY_SESSION = stringPreferencesKey("session_enc")
        private val KEY_PENDING_OAUTH = stringPreferencesKey("pending_oauth_enc")
        private val KEY_NOTIF_CURSOR = stringPreferencesKey("notif_cursor_enc")
    }
}

class InMemorySessionStore : SessionStore {
    private val mutex = Mutex()
    private val _session = MutableStateFlow<OAuthSession?>(null)
    private var pending: PendingOAuthRequest? = null
    private var cursor: NotificationCursor = NotificationCursor()

    override val sessionFlow: Flow<OAuthSession?> = _session.asStateFlow()

    override suspend fun getSession(): OAuthSession? = mutex.withLock { _session.value }

    override suspend fun saveSession(session: OAuthSession) = mutex.withLock {
        _session.value = session
    }

    override suspend fun updatePdsNonce(expectedDid: String, nonce: String) = mutex.withLock {
        val current = _session.value ?: return@withLock
        if (current.did == expectedDid) {
            _session.value = current.copy(pdsDpopNonce = nonce)
        }
    }

    override suspend fun savePendingRequest(request: PendingOAuthRequest) = mutex.withLock {
        pending = request
    }

    override suspend fun peekPendingRequest(): PendingOAuthRequest? = mutex.withLock { pending }

    override suspend fun consumePendingRequest(): PendingOAuthRequest? = mutex.withLock {
        val current = pending
        pending = null
        current
    }

    override suspend fun consumePendingRequestIfStateMatches(expectedState: String): PendingOAuthRequest? =
        mutex.withLock {
            val current = pending
            if (current != null && Pkce.constantTimeEquals(current.state, expectedState)) {
                pending = null
                current
            } else {
                null
            }
        }

    override suspend fun getNotificationCursor(): NotificationCursor = mutex.withLock { cursor }

    override suspend fun saveNotificationCursor(expectedDid: String, cursor: NotificationCursor) = mutex.withLock {
        if (_session.value?.did == expectedDid) {
            this.cursor = cursor
        }
    }

    override suspend fun clearAll() = mutex.withLock {
        _session.value = null
        pending = null
        cursor = NotificationCursor()
    }
}
