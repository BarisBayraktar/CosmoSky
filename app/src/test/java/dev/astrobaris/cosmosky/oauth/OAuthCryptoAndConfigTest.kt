package dev.astrobaris.cosmosky.oauth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.Signature
import java.util.Base64

class OAuthCryptoAndConfigTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `OAuthConfig validates ATProto native client_id and single-slash reverse-domain redirect_uri`() {
        val valid = OAuthConfig(
            clientId = "https://cosmosky.astrobaris.dev/client-metadata.json",
            redirectUri = "dev.astrobaris.cosmosky:/callback",
        )
        assertTrue(valid.isConfigured)

        val empty = OAuthConfig(clientId = "", redirectUri = "")
        assertFalse(empty.isConfigured)

        val httpClientId = OAuthConfig(
            clientId = "http://cosmosky.astrobaris.dev/client-metadata.json",
            redirectUri = "dev.astrobaris.cosmosky:/callback",
        )
        assertFalse(httpClientId.isConfigured)

        val doubleSlashRedirect = OAuthConfig(
            clientId = "https://cosmosky.astrobaris.dev/client-metadata.json",
            redirectUri = "dev.astrobaris.cosmosky://callback",
        )
        assertFalse(doubleSlashRedirect.isConfigured)

        val wrongDomainScheme = OAuthConfig(
            clientId = "https://cosmosky.astrobaris.dev/client-metadata.json",
            redirectUri = "com.example.other:/callback",
        )
        assertFalse(wrongDomainScheme.isConfigured)
    }

    @Test
    fun `PKCE S256 matches RFC 7636 Appendix B test vector`() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val expectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        assertEquals(expectedChallenge, Pkce.deriveCodeChallenge(verifier))
    }

    @Test
    fun `DPoP proof builds valid ES256 JWT with normalized htu, ath, nonce, and verifiable signature`() {
        val signer = InMemoryDpopSigner()
        val generator = DpopProofGenerator(
            signer = signer,
            clockEpochSec = { 1_700_000_000L },
            jtiProvider = { "test-jti-123" },
        )

        val token = "eyJ0eXAiOiJhdCtqd3QiLCJhbGciOiJFUzI1NiJ9.payload.sig"
        val proof = generator.createProof(
            httpMethod = "get",
            url = "https://pds.example.com:443/xrpc/app.bsky.notification.listNotifications?limit=50#frag",
            accessToken = token,
            nonce = "server-nonce-1",
        )

        val parts = proof.split('.')
        assertEquals(3, parts.size)

        val decoder = Base64.getUrlDecoder()
        val header = json.parseToJsonElement(String(decoder.decode(parts[0]), Charsets.UTF_8)).jsonObject
        val payload = json.parseToJsonElement(String(decoder.decode(parts[1]), Charsets.UTF_8)).jsonObject

        assertEquals("dpop+jwt", header["typ"]?.jsonPrimitive?.content)
        assertEquals("ES256", header["alg"]?.jsonPrimitive?.content)
        val jwk = header["jwk"]!!.jsonObject
        assertEquals("EC", jwk["kty"]?.jsonPrimitive?.content)
        assertEquals("P-256", jwk["crv"]?.jsonPrimitive?.content)
        assertEquals(32, decoder.decode(jwk["x"]!!.jsonPrimitive.content).size)
        assertEquals(32, decoder.decode(jwk["y"]!!.jsonPrimitive.content).size)

        assertEquals("test-jti-123", payload["jti"]?.jsonPrimitive?.content)
        assertEquals("GET", payload["htm"]?.jsonPrimitive?.content)
        assertEquals(
            "https://pds.example.com/xrpc/app.bsky.notification.listNotifications",
            payload["htu"]?.jsonPrimitive?.content,
        )
        assertEquals("1700000000", payload["iat"]?.jsonPrimitive?.content)
        assertEquals("server-nonce-1", payload["nonce"]?.jsonPrimitive?.content)
        assertEquals(Pkce.sha256Base64Url(token), payload["ath"]?.jsonPrimitive?.content)

        // Verify the 64-byte IEEE P1363 ES256 signature cryptographically against the EC public key.
        val rawSig = decoder.decode(parts[2])
        assertEquals(64, rawSig.size)
        val derSig = p1363ToDer(rawSig)
        val verifier = Signature.getInstance("SHA256withECDSA").apply {
            initVerify(signer.publicKey)
            update("${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII))
        }
        assertTrue(verifier.verify(derSig))
    }

    private fun p1363ToDer(p1363: ByteArray): ByteArray {
        val r = BigInteger(1, p1363.copyOfRange(0, 32)).toByteArray()
        val s = BigInteger(1, p1363.copyOfRange(32, 64)).toByteArray()
        val bodyLen = 2 + r.size + 2 + s.size
        return byteArrayOf(0x30, bodyLen.toByte(), 0x02, r.size.toByte()) + r +
            byteArrayOf(0x02, s.size.toByte()) + s
    }
}
