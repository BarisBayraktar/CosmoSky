package dev.astrobaris.cosmosky.oauth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

object Pkce {
    private val secureRandom = SecureRandom()

    fun generateCodeVerifier(): String = randomBase64Url(32)

    fun deriveCodeChallenge(codeVerifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.toByteArray(Charsets.US_ASCII))
        return base64UrlEncode(digest)
    }

    fun generateState(): String = randomBase64Url(32)

    fun generateJti(): String = randomBase64Url(16)

    fun sha256Base64Url(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.US_ASCII))
        return base64UrlEncode(digest)
    }

    fun base64UrlEncode(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    private fun randomBase64Url(numBytes: Int): String {
        val bytes = ByteArray(numBytes)
        secureRandom.nextBytes(bytes)
        return base64UrlEncode(bytes)
    }
}
