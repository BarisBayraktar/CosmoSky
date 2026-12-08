package dev.astrobaris.cosmosky.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

data class AppearancePreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useMaterialYou: Boolean = false,
)

@Serializable
data class CachedFeedSource(
    val id: String,
    val title: String,
    val feedUri: String? = null,
    val kind: String = "CUSTOM_FEED",
)

@Serializable
data class UnifiedPushState(
    val enabled: Boolean = false,
    val distributorPackage: String? = null,
    val endpointUrl: String? = null,
    val bridgeUrl: String = "",
    val statusMessage: String = "Not configured",
    val lastWakeupEpochMs: Long? = null,
)

@Serializable
data class CachedAccountSnapshot(
    val did: String,
    val profile: Profile? = null,
    val homePosts: List<FeedItem> = emptyList(),
    val ownProfilePosts: List<FeedItem> = emptyList(),
    val feedSources: List<CachedFeedSource> = emptyList(),
    val interests: List<String> = emptyList(),
)

/**
 * Persists user appearance settings (System/Light/Dark + optional Material You)
 * and non-sensitive public profile/feed cache so transient DNS or offline errors
 * never wipe the user's display name, avatar, or timeline.
 *
 * Never stores OAuth tokens, refresh tokens, DPoP keys, DMs, or post drafts.
 */
class LocalPreferencesAndCache(context: Context) {
    private val appContext = context.applicationContext
    private val json = createAtProtoJson()

    private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { appContext.preferencesDataStoreFile(STORE_NAME) },
    )

    val appearanceFlow: Flow<AppearancePreferences> = dataStore.data.map { prefs ->
        val mode = prefs[KEY_THEME_MODE]?.let { raw ->
            runCatching { ThemeMode.valueOf(raw) }.getOrNull()
        } ?: ThemeMode.SYSTEM
        val materialYou = prefs[KEY_MATERIAL_YOU] ?: false
        AppearancePreferences(themeMode = mode, useMaterialYou = materialYou)
    }

    val unifiedPushFlow: Flow<UnifiedPushState> = dataStore.data.map { prefs ->
        val raw = prefs[KEY_UNIFIED_PUSH]
        if (raw.isNullOrBlank()) {
            UnifiedPushState()
        } else {
            runCatching { json.decodeFromString<UnifiedPushState>(raw) }.getOrDefault(UnifiedPushState())
        }
    }

    suspend fun getUnifiedPushState(): UnifiedPushState = unifiedPushFlow.first()

    suspend fun updateUnifiedPushState(transform: (UnifiedPushState) -> UnifiedPushState) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_UNIFIED_PUSH]
                ?.let { runCatching { json.decodeFromString<UnifiedPushState>(it) }.getOrNull() }
                ?: UnifiedPushState()
            val updated = transform(current)
            prefs[KEY_UNIFIED_PUSH] = json.encodeToString(updated)
        }
    }

    suspend fun clearUnifiedPushState() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_UNIFIED_PUSH)
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setUseMaterialYou(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_MATERIAL_YOU] = enabled
        }
    }

    suspend fun loadAccountCache(expectedDid: String): CachedAccountSnapshot? {
        val raw = dataStore.data.first()[KEY_ACCOUNT_CACHE] ?: return null
        val decoded = runCatching { json.decodeFromString<CachedAccountSnapshot>(raw) }.getOrNull()
            ?: return null
        return decoded.takeIf { it.did == expectedDid }
    }

    suspend fun saveAccountCache(snapshot: CachedAccountSnapshot) {
        val trimmed = snapshot.copy(
            homePosts = snapshot.homePosts.take(MAX_CACHED_POSTS),
            ownProfilePosts = snapshot.ownProfilePosts.take(MAX_CACHED_POSTS),
        )
        val encoded = runCatching { json.encodeToString(trimmed) }.getOrNull() ?: return
        dataStore.edit { prefs ->
            prefs[KEY_ACCOUNT_CACHE] = encoded
        }
    }

    suspend fun clearAccountCache() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_ACCOUNT_CACHE)
        }
    }

    companion object {
        private const val STORE_NAME = "cosmosky_ui_prefs_cache"
        private const val MAX_CACHED_POSTS = 40
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_MATERIAL_YOU = booleanPreferencesKey("use_material_you")
        private val KEY_ACCOUNT_CACHE = stringPreferencesKey("account_cache_v1")
        private val KEY_UNIFIED_PUSH = stringPreferencesKey("unified_push_v1")
    }
}
