package dev.astrobaris.cosmosky.oauth

import dev.astrobaris.cosmosky.data.InMemorySessionStore
import dev.astrobaris.cosmosky.data.createAtProtoHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class OAuthCallbackHardeningTest {
    private val config = OAuthConfig(
        clientId = "https://barisbayraktar.codefloe.page/cosmosky-oauth/client-metadata.json",
        redirectUri = "page.codefloe.barisbayraktar:/callback",
    )
    private val testDid = "did:plc:abcdefghijklmnopqrstuvwx"
    private val testHandle = "alice.example.social"
    private val pdsOrigin = "https://pds.example.social"
    private val authOrigin = "https://auth.example.social"
    private val initialScope = PermissionManager.initialScopeString()

    private fun validAsMetadataJson(issuer: String = authOrigin) = """
        {
          "issuer":"$issuer",
          "authorization_endpoint":"$issuer/oauth/authorize",
          "token_endpoint":"$issuer/oauth/token",
          "pushed_authorization_request_endpoint":"$issuer/oauth/par",
          "revocation_endpoint":"$issuer/oauth/revoke",
          "response_types_supported":["code"],
          "grant_types_supported":["authorization_code","refresh_token"],
          "code_challenge_methods_supported":["S256"],
          "token_endpoint_auth_methods_supported":["none","private_key_jwt"],
          "token_endpoint_auth_signing_alg_values_supported":["ES256"],
          "scopes_supported":["atproto"],
          "dpop_signing_alg_values_supported":["ES256"],
          "authorization_response_iss_parameter_supported":true,
          "require_pushed_authorization_requests":true,
          "client_id_metadata_document_supported":true
        }
    """.trimIndent()

    private fun createOAuthEngine(): MockEngine = MockEngine { request ->
        val url = request.url.toString()
        when {
            url == "https://$testHandle/.well-known/atproto-did" -> respond(
                content = testDid,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Plain.toString()),
            )
            url == "https://plc.directory/$testDid" -> respond(
                content = """
                    {
                      "id":"$testDid",
                      "alsoKnownAs":["at://$testHandle"],
                      "service":[{"id":"#atproto_pds","type":"AtprotoPersonalDataServer","serviceEndpoint":"$pdsOrigin"}]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
            url == "$pdsOrigin/.well-known/oauth-protected-resource" -> respond(
                content = """{"resource":"$pdsOrigin","authorization_servers":["$authOrigin"]}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
            url == "$authOrigin/.well-known/oauth-authorization-server" -> respond(
                content = validAsMetadataJson(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
            url == "$authOrigin/oauth/par" -> respond(
                content = """{"request_uri":"urn:ietf:params:oauth:request_uri:hardening-req","expires_in":60}""",
                status = HttpStatusCode.Created,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                    "DPoP-Nonce" to listOf("par-nonce-1"),
                ),
            )
            url == "$authOrigin/oauth/token" -> respond(
                content = """
                    {
                      "access_token":"access-token-legit",
                      "token_type":"DPoP",
                      "refresh_token":"refresh-token-legit",
                      "expires_in":300,
                      "scope":"$initialScope",
                      "sub":"$testDid"
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                    "DPoP-Nonce" to listOf("as-nonce-1"),
                ),
            )
            else -> error("Unexpected request URL: $url")
        }
    }

    @Test
    fun `matchesRedirectUri enforces exact scheme, authority, and path while allowing variable query parameters`() {
        // Valid matches with variable query params
        assertTrue(config.matchesRedirectUri("page.codefloe.barisbayraktar:/callback?code=abc&state=xyz&iss=https://auth.example.social"))
        assertTrue(config.matchesRedirectUri("PAGE.CODEFLOE.BARISBAYRAKTAR:/callback?error=access_denied&state=xyz"))
        assertTrue(config.matchesRedirectUri("page.codefloe.barisbayraktar:/callback"))

        // Wrong scheme + valid-looking code or error
        assertFalse(config.matchesRedirectUri("evil.scheme:/callback?code=validcode123&state=validstate&iss=https://auth.example.social"))
        assertFalse(config.matchesRedirectUri("https://barisbayraktar.codefloe.page/callback?code=validcode123&state=validstate"))
        assertFalse(config.matchesRedirectUri("evil.scheme:/callback?error=access_denied"))

        // Correct scheme + wrong path or authority injection
        assertFalse(config.matchesRedirectUri("page.codefloe.barisbayraktar:/wrong?code=abc&state=xyz"))
        assertFalse(config.matchesRedirectUri("page.codefloe.barisbayraktar:/callback/?code=abc&state=xyz"))
        assertFalse(config.matchesRedirectUri("page.codefloe.barisbayraktar:/callback/extra?code=abc&state=xyz"))
        assertFalse(config.matchesRedirectUri("page.codefloe.barisbayraktar://evil.example/callback?code=abc&state=xyz"))
        assertFalse(config.matchesRedirectUri("page.codefloe.barisbayraktar:///callback?code=abc&state=xyz"))
        assertFalse(config.matchesRedirectUri("page.codefloe.barisbayraktar:/callback#code=abc"))
        assertFalse(config.matchesRedirectUri("page.codefloe.barisbayraktar:callback?code=abc"))

        // Unconfigured redirectUri always fails closed
        val blankConfig = OAuthConfig(clientId = config.clientId, redirectUri = "")
        assertFalse(blankConfig.matchesRedirectUri("page.codefloe.barisbayraktar:/callback?code=abc"))
        assertFalse(blankConfig.matchesRedirectUri("https://evil.example/cb?error=access_denied"))

        // HTTPS redirect URI also enforces strict host, port, and path
        val httpsConfig = OAuthConfig(
            clientId = config.clientId,
            redirectUri = "https://barisbayraktar.codefloe.page/oauth/callback",
        )
        assertTrue(httpsConfig.matchesRedirectUri("https://barisbayraktar.codefloe.page/oauth/callback?code=1&state=2"))
        assertFalse(httpsConfig.matchesRedirectUri("https://evil.example/oauth/callback?code=1&state=2"))
        assertFalse(httpsConfig.matchesRedirectUri("https://barisbayraktar.codefloe.page:8443/oauth/callback?code=1&state=2"))
        assertFalse(httpsConfig.matchesRedirectUri("https://barisbayraktar.codefloe.page/other?code=1&state=2"))
        assertFalse(httpsConfig.matchesRedirectUri("https://user@barisbayraktar.codefloe.page/oauth/callback?code=1&state=2"))
    }

    @Test
    fun `malicious callbacks never destroy legitimate pending OAuth state and legitimate callback still succeeds`() = runTest {
        val store = InMemorySessionStore()
        val http = createAtProtoHttpClient(createOAuthEngine())
        val client = AtProtoOAuthClient(
            config = config,
            httpClient = http,
            discovery = AtProtoDiscovery(http),
            dpop = DpopProofGenerator(InMemoryDpopSigner()),
            sessionStore = store,
            clockEpochSec = { 1_700_000_000L },
        )

        client.startAuthorization(testHandle)
        val legitimatePending = store.peekPendingRequest()
        assertNotNull("Expected legitimate pending OAuth request", legitimatePending)
        val validState = legitimatePending!!.state

        val maliciousCallbacks = listOf(
            // Wrong scheme + valid-looking code (even with leaked valid state & iss)
            "evil.scheme:/callback?code=forged-code&state=$validState&iss=$authOrigin",
            // Wrong scheme + error
            "https://evil.example/callback?error=access_denied&state=$validState",
            // Correct scheme + wrong path
            "page.codefloe.barisbayraktar:/wrongpath?code=forged-code&state=$validState&iss=$authOrigin",
            // Correct scheme + injected authority
            "page.codefloe.barisbayraktar://evil.example/callback?error=access_denied&state=$validState",
            // Correct redirect URI + error WITHOUT state
            "${config.redirectUri}?error=access_denied&error_description=forged",
            // Correct redirect URI + error WITH WRONG state
            "${config.redirectUri}?error=access_denied&state=wrong-state-12345&iss=$authOrigin",
            // Correct redirect URI + error WITH WRONG iss even if state matches
            "${config.redirectUri}?error=access_denied&state=$validState&iss=https://evil-issuer.example",
            // Correct redirect URI + code WITHOUT state
            "${config.redirectUri}?code=forged-code&iss=$authOrigin",
            // Correct redirect URI + code WITH WRONG state
            "${config.redirectUri}?code=forged-code&state=wrong-state-12345&iss=$authOrigin",
        )

        for (maliciousUri in maliciousCallbacks) {
            try {
                client.handleCallback(maliciousUri)
                fail("Expected OAuthException for malicious callback: $maliciousUri")
            } catch (_: OAuthException) {
                // Expected rejection
            }
            val stillPending = store.peekPendingRequest()
            assertEquals(
                "Malicious callback must NEVER destroy pending OAuth request: $maliciousUri",
                legitimatePending,
                stillPending,
            )
            assertNull("No session should be created by malicious callback: $maliciousUri", store.getSession())
        }

        // Now deliver the legitimate callback: it MUST still succeed!
        val session = client.handleCallback("${config.redirectUri}?code=legit-auth-code&state=$validState&iss=$authOrigin")
        assertEquals(testDid, session.did)
        assertEquals(testHandle, session.handle)
        assertNull("Legitimate callback must consume pending request", store.peekPendingRequest())
    }

    @Test
    fun `legitimate authorization denial with valid state cleanly consumes pending request`() = runTest {
        val store = InMemorySessionStore()
        val http = createAtProtoHttpClient(createOAuthEngine())
        val client = AtProtoOAuthClient(
            config = config,
            httpClient = http,
            discovery = AtProtoDiscovery(http),
            dpop = DpopProofGenerator(InMemoryDpopSigner()),
            sessionStore = store,
            clockEpochSec = { 1_700_000_000L },
        )

        client.startAuthorization(testHandle)
        val validState = store.peekPendingRequest()!!.state

        try {
            client.handleCallback(
                "${config.redirectUri}?error=access_denied&error_description=User+cancelled&state=$validState&iss=$authOrigin",
            )
            fail("Expected OAuthException for legitimate user denial")
        } catch (e: OAuthException) {
            assertTrue(e.message.orEmpty().contains("access_denied"))
            assertTrue(e.message.orEmpty().contains("User cancelled"))
        }

        assertNull(
            "Legitimate denial with verified state must consume pending request",
            store.peekPendingRequest(),
        )
    }

    @Test
    fun `legitimate permission upgrade denial with valid state consumes pending upgrade and keeps existing session`() = runTest {
        val store = InMemorySessionStore()
        val http = createAtProtoHttpClient(createOAuthEngine())
        val client = AtProtoOAuthClient(
            config = config,
            httpClient = http,
            discovery = AtProtoDiscovery(http),
            dpop = DpopProofGenerator(InMemoryDpopSigner()),
            sessionStore = store,
            clockEpochSec = { 1_700_000_000L },
        )

        val existingSession = OAuthSession(
            did = testDid,
            handle = testHandle,
            pdsUrl = pdsOrigin,
            issuer = authOrigin,
            tokenEndpoint = "$authOrigin/oauth/token",
            revocationEndpoint = "$authOrigin/oauth/revoke",
            accessToken = "existing-access",
            refreshToken = "existing-refresh",
            expiresAtEpochSec = 1_700_003_600L,
            scope = initialScope,
            authServerDpopNonce = "as-nonce-existing",
            pdsDpopNonce = "pds-nonce-existing",
        )
        store.saveSession(existingSession)

        client.startPermissionUpgrade(setOf(CosmoSkyCapability.POSTING))
        val validState = store.peekPendingRequest()!!.state

        // First: forged error without state must NOT cancel the upgrade request
        try {
            client.handleCallback("${config.redirectUri}?error=access_denied")
            fail("Expected OAuthException for forged denial without state")
        } catch (_: OAuthException) {
            // Expected
        }
        assertNotNull("Forged denial must not destroy pending upgrade request", store.peekPendingRequest())

        // Second: legitimate denial with valid state must consume pending upgrade and preserve session
        try {
            client.handleCallback("${config.redirectUri}?error=access_denied&state=$validState&iss=$authOrigin")
            fail("Expected OAuthPermissionUpgradeDeclinedException for legitimate upgrade denial")
        } catch (e: OAuthPermissionUpgradeDeclinedException) {
            assertEquals(setOf(CosmoSkyCapability.POSTING), e.requestedCapabilities)
        }

        assertNull("Legitimate upgrade denial must consume pending request", store.peekPendingRequest())
        assertEquals(existingSession, store.getSession())
    }
}
