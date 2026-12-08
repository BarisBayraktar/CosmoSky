package dev.astrobaris.cosmosky.oauth

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.math.BigInteger
import java.net.URI
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

@Serializable
data class EcPublicJwk(
    val kty: String = "EC",
    val crv: String = "P-256",
    val x: String,
    val y: String,
)

@Serializable
private data class DpopHeader(
    val typ: String = "dpop+jwt",
    val alg: String = "ES256",
    val jwk: EcPublicJwk,
)

@Serializable
private data class DpopPayload(
    val jti: String,
    val htm: String,
    val htu: String,
    val iat: Long,
    val nonce: String? = null,
    val ath: String? = null,
)

interface DpopKeySigner {
    fun publicJwk(): EcPublicJwk
    fun signEs256(signingInput: ByteArray): ByteArray
    fun resetKey()
}

class DpopProofGenerator(
    private val signer: DpopKeySigner,
    private val clockEpochSec: () -> Long = { System.currentTimeMillis() / 1000L },
    private val jtiProvider: () -> String = { Pkce.generateJti() },
) {
    private val json = Json { encodeDefaults = true; explicitNulls = false }

    fun createProof(
        httpMethod: String,
        url: String,
        accessToken: String? = null,
        nonce: String? = null,
    ): String {
        val header = DpopHeader(jwk = signer.publicJwk())
        val payload = DpopPayload(
            jti = jtiProvider(),
            htm = httpMethod.uppercase(),
            htu = normalizeHtu(url),
            iat = clockEpochSec(),
            nonce = nonce?.takeIf { it.isNotBlank() },
            ath = accessToken?.takeIf { it.isNotBlank() }?.let { Pkce.sha256Base64Url(it) },
        )
        val encodedHeader = Pkce.base64UrlEncode(json.encodeToString(header).toByteArray(Charsets.UTF_8))
        val encodedPayload = Pkce.base64UrlEncode(json.encodeToString(payload).toByteArray(Charsets.UTF_8))
        val signingInput = "$encodedHeader.$encodedPayload"
        val signature = signer.signEs256(signingInput.toByteArray(Charsets.US_ASCII))
        val encodedSignature = Pkce.base64UrlEncode(signature)
        return "$signingInput.$encodedSignature"
    }

    fun resetKey() = signer.resetKey()

    companion object {
        /**
         * RFC 9449 Section 4.2: htu is the HTTP URI without query and fragment parts.
         */
        fun normalizeHtu(url: String): String {
            val uri = URI(url)
            val scheme = uri.scheme?.lowercase()
                ?: throw OAuthException("DPoP target URL missing scheme.")
            val host = uri.host?.lowercase()
                ?: throw OAuthException("DPoP target URL missing host.")
            val port = uri.port
            val includePort = port != -1 && !((scheme == "https" && port == 443) || (scheme == "http" && port == 80))
            val authority = if (includePort) "$host:$port" else host
            val path = uri.rawPath.orEmpty()
            return "$scheme://$authority$path"
        }

        fun ecPublicKeyToJwk(publicKey: ECPublicKey): EcPublicJwk {
            val point = publicKey.w
            return EcPublicJwk(
                x = Pkce.base64UrlEncode(unsignedCoordinateBytes(point.affineX, 32)),
                y = Pkce.base64UrlEncode(unsignedCoordinateBytes(point.affineY, 32)),
            )
        }

        fun unsignedCoordinateBytes(value: BigInteger, size: Int = 32): ByteArray {
            val raw = value.toByteArray()
            val out = ByteArray(size)
            val srcOffset = if (raw.size > size && raw[0] == 0.toByte()) raw.size - size else 0
            val copyLen = minOf(raw.size - srcOffset, size)
            if (raw.size - srcOffset > size) {
                throw OAuthException("EC coordinate exceeds $size bytes.")
            }
            System.arraycopy(raw, srcOffset, out, size - copyLen, copyLen)
            return out
        }

        /**
         * Converts ASN.1 DER ECDSA signature from JCA SHA256withECDSA into
         * 64-byte IEEE P1363 (r || s) required by JWS ES256 (RFC 7515).
         */
        fun derToP1363(der: ByteArray, componentSize: Int = 32): ByteArray {
            if (der.size < 8 || der[0] != 0x30.toByte()) {
                throw OAuthException("Invalid DER ECDSA signature.")
            }
            var offset = 1
            val seqLenByte = der[offset++].toInt() and 0xFF
            if (seqLenByte and 0x80 != 0) {
                val lenBytes = seqLenByte and 0x7F
                if (lenBytes <= 0 || lenBytes > 2 || offset + lenBytes > der.size) {
                    throw OAuthException("Invalid DER sequence length.")
                }
                offset += lenBytes
            }

            val (r, afterR) = readDerInteger(der, offset)
            val (s, _) = readDerInteger(der, afterR)

            val out = ByteArray(componentSize * 2)
            copyIntegerPadded(r, out, 0, componentSize)
            copyIntegerPadded(s, out, componentSize, componentSize)
            return out
        }

        private fun readDerInteger(der: ByteArray, start: Int): Pair<ByteArray, Int> {
            if (start + 2 > der.size || der[start] != 0x02.toByte()) {
                throw OAuthException("Invalid DER INTEGER tag.")
            }
            val len = der[start + 1].toInt() and 0xFF
            val valueStart = start + 2
            val valueEnd = valueStart + len
            if (len <= 0 || valueEnd > der.size) {
                throw OAuthException("Invalid DER INTEGER length.")
            }
            return der.copyOfRange(valueStart, valueEnd) to valueEnd
        }

        private fun copyIntegerPadded(src: ByteArray, dst: ByteArray, dstOffset: Int, componentSize: Int) {
            var trimmedStart = 0
            while (trimmedStart < src.size - 1 && src[trimmedStart] == 0.toByte()) {
                trimmedStart++
            }
            val trimmedLen = src.size - trimmedStart
            if (trimmedLen > componentSize) {
                throw OAuthException("ECDSA integer component exceeds $componentSize bytes.")
            }
            System.arraycopy(src, trimmedStart, dst, dstOffset + (componentSize - trimmedLen), trimmedLen)
        }
    }
}

class AndroidKeyStoreDpopSigner(
    private val alias: String = DEFAULT_ALIAS,
) : DpopKeySigner {
    private val lock = Any()

    override fun publicJwk(): EcPublicJwk = synchronized(lock) {
        val entry = ensureKeyEntry()
        val pub = entry.certificate.publicKey as? ECPublicKey
            ?: throw OAuthException("AndroidKeyStore DPoP key is not an EC key.")
        DpopProofGenerator.ecPublicKeyToJwk(pub)
    }

    override fun signEs256(signingInput: ByteArray): ByteArray = synchronized(lock) {
        val entry = ensureKeyEntry()
        val der = Signature.getInstance("SHA256withECDSA").run {
            initSign(entry.privateKey)
            update(signingInput)
            sign()
        }
        DpopProofGenerator.derToP1363(der)
    }

    override fun resetKey() = synchronized(lock) {
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(alias)) {
                ks.deleteEntry(alias)
            }
        }
        Unit
    }

    private fun ensureKeyEntry(): KeyStore.PrivateKeyEntry {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = runCatching {
            ks.getEntry(alias, null) as? KeyStore.PrivateKeyEntry
        }.getOrNull()
        if (existing != null) return existing

        runCatching { if (ks.containsAlias(alias)) ks.deleteEntry(alias) }
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build()
        generator.initialize(spec)
        generator.generateKeyPair()

        return ks.getEntry(alias, null) as? KeyStore.PrivateKeyEntry
            ?: throw OAuthException("Failed to create AndroidKeyStore DPoP key.")
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_ALIAS = "cosmosky_dpop_es256_v1"
    }
}

class InMemoryDpopSigner : DpopKeySigner {
    private val lock = Any()
    private var keyPair: KeyPair = generate()

    val publicKey: ECPublicKey
        get() = synchronized(lock) { keyPair.public as ECPublicKey }

    override fun publicJwk(): EcPublicJwk = synchronized(lock) {
        DpopProofGenerator.ecPublicKeyToJwk(keyPair.public as ECPublicKey)
    }

    override fun signEs256(signingInput: ByteArray): ByteArray = synchronized(lock) {
        val privateKey: PrivateKey = keyPair.private
        val der = Signature.getInstance("SHA256withECDSA").run {
            initSign(privateKey)
            update(signingInput)
            sign()
        }
        DpopProofGenerator.derToP1363(der)
    }

    override fun resetKey() = synchronized(lock) {
        keyPair = generate()
    }

    private fun generate(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
}
