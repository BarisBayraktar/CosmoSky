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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AtProtoSecurityComplianceTest {
    private val config = OAuthConfig(
        clientId = "https://barisbayraktar.codefloe.page/cosmosky-oauth/client-metadata.json",
        redirectUri = "page.codefloe.barisbayraktar:/callback",
    )
    private val testDid = "did:plc:abcdefghijklmnopqrstuvwx"
    private val otherDid = "did:plc:zyxwvutsrqponmlkjihgfedc"
    private val pdsOrigin = "https://pds.example.social"
    private val authOrigin = "https://auth.example.social"
    private val initialScope = PermissionManager.initialScopeString()

    private fun validAsMeta() = AuthorizationServerMetadata(
        issuer = authOrigin,
        authorizationEndpoint = "$authOrigin/oauth/authorize",
        tokenEndpoint = "$authOrigin/oauth/token",
        pushedAuthorizationRequestEndpoint = "$authOrigin/oauth/par",
        revocationEndpoint = "$authOrigin/oauth/revoke",
        responseTypesSupported = listOf("code"),
        grantTypesSupported = listOf("authorization_code", "refresh_token"),
        codeChallengeMethodsSupported = listOf("S256"),
        tokenEndpointAuthMethodsSupported = listOf("none", "private_key_jwt"),
        tokenEndpointAuthSigningAlgValuesSupported = listOf("ES256"),
        scopesSupported = listOf("atproto"),
        dpopSigningAlgValuesSupported = listOf("ES256"),
        authorizationResponseIssParameterSupported = true,
        requirePushedAuthorizationRequests = true,
        clientIdMetadataDocumentSupported = true,
    )

    // --- 1. Returned token scope enforcement (`atproto` + required base permissions) ---

    @Test
    fun `token exchange rejects missing, empty, non-atproto, or incomplete base scopes`() = runTest {
        val badScopes = listOf<String?>(
            null,
            "",
            "atproto",
            "atproto ${PermissionManager.SCOPE_VIEW_ALL}",
            "atproto ${PermissionManager.SCOPE_MANAGE_NOTIFICATIONS}",
            "${PermissionManager.SCOPE_VIEW_ALL} ${PermissionManager.SCOPE_MANAGE_NOTIFICATIONS}",
            "atproto-spoof ${PermissionManager.SCOPE_VIEW_ALL} ${PermissionManager.SCOPE_MANAGE_NOTIFICATIONS}",
        )

        for (badScope in badScopes) {
            val scopeJson = if (badScope == null) "" else """"scope":"$badScope","""
            val engine = MockEngine { request ->
                when (request.url.toString()) {
                    "$authOrigin/oauth/token" -> respondJson(
                        """{"access_token":"tok","token_type":"DPoP",$scopeJson"expires_in":300,"sub":"$testDid"}""",
                        extraHeaders = mapOf("DPoP-Nonce" to "as-nonce-1"),
                    )
                    else -> error("Unexpected request after scope failure: ${request.url}")
                }
            }
            val http = createAtProtoHttpClient(engine)
            val store = InMemorySessionStore()
            val dpop = DpopProofGenerator(InMemoryDpopSigner(), clockEpochSec = { 1_700_000_000L })
            val oauth = AtProtoOAuthClient(config, http, AtProtoDiscovery(http), dpop, store, clockEpochSec = { 1_700_000_000L })
            store.savePendingRequest(
                PendingOAuthRequest(
                    state = "st-1",
                    codeVerifier = "ver-1",
                    issuer = authOrigin,
                    tokenEndpoint = "$authOrigin/oauth/token",
                    createdAtEpochSec = 1_700_000_000L,
                ),
            )

            try {
                oauth.handleCallback("${config.redirectUri}?code=c1&state=st-1&iss=$authOrigin")
                fail("Expected token exchange to reject scope=$badScope")
            } catch (expected: OAuthException) {
                assertTrue(expected.message!!.contains("missing required base permissions"))
            }
            assertNull(store.getSession())
        }
    }

    @Test
    fun `token refresh rejects response missing required base permissions without overwriting session`() = runTest {
        val engine = MockEngine { request ->
            when (request.url.toString()) {
                "$authOrigin/oauth/token" -> respondJson(
                    """{"access_token":"new-tok","token_type":"DPoP","refresh_token":"new-ref","scope":"atproto","expires_in":300,"sub":"$testDid"}""",
                    extraHeaders = mapOf("DPoP-Nonce" to "as-nonce-2"),
                )
                else -> error("Unexpected URL: ${request.url}")
            }
        }
        val http = createAtProtoHttpClient(engine)
        val initial = OAuthSession(
            did = testDid,
            pdsUrl = pdsOrigin,
            issuer = authOrigin,
            tokenEndpoint = "$authOrigin/oauth/token",
            accessToken = "old-tok",
            refreshToken = "old-ref",
            scope = initialScope,
            grantedScopes = PermissionManager.INITIAL_SCOPES.toSet(),
            expiresAtEpochSec = 1_600_000_000L,
            authServerDpopNonce = "as-nonce-1",
        )
        val store = InMemorySessionStore().apply { saveSession(initial) }
        val dpop = DpopProofGenerator(InMemoryDpopSigner(), clockEpochSec = { 1_700_000_000L })
        val oauth = AtProtoOAuthClient(config, http, AtProtoDiscovery(http), dpop, store, clockEpochSec = { 1_700_000_000L })

        try {
            oauth.refreshSession(initial)
            fail("Expected refresh to reject missing base scopes")
        } catch (expected: OAuthSessionExpiredException) {
            assertTrue(expected.message!!.contains("missing required base permissions"))
        }
        assertEquals("old-tok", store.getSession()?.accessToken)
    }

    // --- 2. Mandatory DPoP-Nonce on PAR, token exchange, and token refresh ---

    @Test
    fun `PAR rejects 201 and 400 use_dpop_nonce responses missing DPoP-Nonce header`() = runTest {
        var parMode = "created_without_nonce"
        val engine = MockEngine { request ->
            when (request.url.toString()) {
                "$pdsOrigin/.well-known/oauth-protected-resource" -> respondJson(
                    """{"resource":"$pdsOrigin","authorization_servers":["$authOrigin"]}""",
                )
                "$authOrigin/.well-known/oauth-authorization-server" -> respondJson(
                    """
                    {
                      "issuer":"$authOrigin",
                      "authorization_endpoint":"$authOrigin/oauth/authorize",
                      "token_endpoint":"$authOrigin/oauth/token",
                      "pushed_authorization_request_endpoint":"$authOrigin/oauth/par",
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
                    """.trimIndent(),
                )
                "$authOrigin/oauth/par" -> {
                    if (parMode == "created_without_nonce") {
                        respond(
                            content = """{"request_uri":"urn:ietf:params:oauth:request_uri:r1","expires_in":60}""",
                            status = HttpStatusCode.Created,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    } else {
                        respond(
                            content = """{"error":"use_dpop_nonce"}""",
                            status = HttpStatusCode.BadRequest,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    }
                }
                else -> error("Unexpected URL: ${request.url}")
            }
        }

        val http = createAtProtoHttpClient(engine)
        val store = InMemorySessionStore()
        val dpop = DpopProofGenerator(InMemoryDpopSigner(), clockEpochSec = { 1_700_000_000L })
        val oauth = AtProtoOAuthClient(config, http, AtProtoDiscovery(http), dpop, store, clockEpochSec = { 1_700_000_000L })

        try {
            oauth.startAuthorization(pdsOrigin)
            fail("Expected PAR 201 without DPoP-Nonce to be rejected")
        } catch (expected: OAuthException) {
            assertTrue(expected.message!!.contains("DPoP-Nonce"))
        }

        parMode = "error_without_nonce"
        try {
            oauth.startAuthorization(pdsOrigin)
            fail("Expected PAR use_dpop_nonce without DPoP-Nonce to be rejected")
        } catch (expected: OAuthException) {
            assertTrue(expected.message!!.contains("DPoP-Nonce"))
        }
    }

    @Test
    fun `token exchange and refresh reject 200 responses missing DPoP-Nonce header`() = runTest {
        val engine = MockEngine { request ->
            when (request.url.toString()) {
                "$authOrigin/oauth/token" -> respondJson(
                    """{"access_token":"tok","token_type":"DPoP","refresh_token":"ref","scope":"$initialScope","expires_in":300,"sub":"$testDid"}""",
                )
                else -> error("Unexpected URL: ${request.url}")
            }
        }
        val http = createAtProtoHttpClient(engine)
        val store = InMemorySessionStore()
        val dpop = DpopProofGenerator(InMemoryDpopSigner(), clockEpochSec = { 1_700_000_000L })
        val oauth = AtProtoOAuthClient(config, http, AtProtoDiscovery(http), dpop, store, clockEpochSec = { 1_700_000_000L })

        store.savePendingRequest(
            PendingOAuthRequest(
                state = "st-nonce",
                codeVerifier = "ver-nonce",
                issuer = authOrigin,
                tokenEndpoint = "$authOrigin/oauth/token",
                authServerDpopNonce = "prior-par-nonce",
                createdAtEpochSec = 1_700_000_000L,
            ),
        )
        try {
            oauth.handleCallback("${config.redirectUri}?code=c1&state=st-nonce&iss=$authOrigin")
            fail("Expected token exchange without DPoP-Nonce to be rejected")
        } catch (expected: OAuthException) {
            assertTrue(expected.message!!.contains("DPoP-Nonce"))
        }
        assertNull(store.getSession())

        val existing = OAuthSession(
            did = testDid,
            pdsUrl = pdsOrigin,
            issuer = authOrigin,
            tokenEndpoint = "$authOrigin/oauth/token",
            accessToken = "old-tok",
            refreshToken = "old-ref",
            scope = initialScope,
            grantedScopes = PermissionManager.INITIAL_SCOPES.toSet(),
            expiresAtEpochSec = 1_600_000_000L,
            authServerDpopNonce = "prior-as-nonce",
        )
        store.saveSession(existing)
        try {
            oauth.refreshSession(existing)
            fail("Expected token refresh without DPoP-Nonce to be rejected")
        } catch (expected: OAuthException) {
            assertTrue(expected.message!!.contains("DPoP-Nonce"))
        }
        assertEquals("old-tok", store.getSession()?.accessToken)
    }

    // --- 3. Full ATProto Authorization Server metadata validation ---

    @Test
    fun `AS metadata validation rejects missing or non-compliant required ATProto OAuth fields`() {
        val discovery = AtProtoDiscovery(createAtProtoHttpClient(MockEngine { error("no network") }))
        val base = validAsMeta()

        discovery.validateAuthorizationServerMetadata(base, authOrigin)

        val invalidCases = listOf(
            "issuer mismatch" to base.copy(issuer = "https://other.example"),
            "missing PAR endpoint" to base.copy(pushedAuthorizationRequestEndpoint = null),
            "http revocation endpoint" to base.copy(revocationEndpoint = "http://auth.example.social/revoke"),
            "missing response_types_supported" to base.copy(responseTypesSupported = null),
            "response_types_supported lacks code" to base.copy(responseTypesSupported = listOf("token")),
            "missing grant_types_supported" to base.copy(grantTypesSupported = null),
            "grant_types_supported lacks refresh_token" to base.copy(grantTypesSupported = listOf("authorization_code")),
            "grant_types_supported lacks authorization_code" to base.copy(grantTypesSupported = listOf("refresh_token")),
            "missing code_challenge_methods_supported" to base.copy(codeChallengeMethodsSupported = null),
            "empty code_challenge_methods_supported" to base.copy(codeChallengeMethodsSupported = emptyList()),
            "code_challenge_methods_supported lacks S256" to base.copy(codeChallengeMethodsSupported = listOf("plain")),
            "missing token_endpoint_auth_methods_supported" to base.copy(tokenEndpointAuthMethodsSupported = null),
            "token_endpoint_auth_methods_supported lacks none" to base.copy(tokenEndpointAuthMethodsSupported = listOf("private_key_jwt")),
            "token_endpoint_auth_methods_supported lacks private_key_jwt" to base.copy(tokenEndpointAuthMethodsSupported = listOf("none")),
            "missing token_endpoint_auth_signing_alg_values_supported" to base.copy(tokenEndpointAuthSigningAlgValuesSupported = null),
            "token_endpoint_auth_signing_alg_values_supported lacks ES256" to base.copy(tokenEndpointAuthSigningAlgValuesSupported = listOf("RS256")),
            "missing scopes_supported" to base.copy(scopesSupported = null),
            "scopes_supported lacks atproto" to base.copy(scopesSupported = listOf("openid")),
            "missing dpop_signing_alg_values_supported" to base.copy(dpopSigningAlgValuesSupported = null),
            "empty dpop_signing_alg_values_supported" to base.copy(dpopSigningAlgValuesSupported = emptyList()),
            "dpop_signing_alg_values_supported lacks ES256" to base.copy(dpopSigningAlgValuesSupported = listOf("RS256")),
            "authorization_response_iss_parameter_supported null" to base.copy(authorizationResponseIssParameterSupported = null),
            "authorization_response_iss_parameter_supported false" to base.copy(authorizationResponseIssParameterSupported = false),
            "require_pushed_authorization_requests null" to base.copy(requirePushedAuthorizationRequests = null),
            "require_pushed_authorization_requests false" to base.copy(requirePushedAuthorizationRequests = false),
            "client_id_metadata_document_supported null" to base.copy(clientIdMetadataDocumentSupported = null),
            "client_id_metadata_document_supported false" to base.copy(clientIdMetadataDocumentSupported = false),
        )

        for ((label, candidate) in invalidCases) {
            try {
                discovery.validateAuthorizationServerMetadata(candidate, authOrigin)
                fail("Expected AS metadata validation to reject: $label")
            } catch (_: OAuthException) {
                // expected
            }
        }
    }

    // --- 4. Mandatory bidirectional handle verification ---

    @Test
    fun `discoverTarget rejects handle when DID document does not declare it as primary alsoKnownAs`() = runTest {
        val cases = listOf(
            "empty alsoKnownAs" to "[]",
            "mismatched handle" to """["at://bob.example.social"]""",
            "matching handle only in second position" to """["at://bob.example.social","at://alice.example.social"]""",
            "wrong URI scheme" to """["https://alice.example.social"]""",
        )

        for ((label, alsoKnownAsJson) in cases) {
            val engine = MockEngine { request ->
                when (request.url.toString()) {
                    "https://alice.example.social/.well-known/atproto-did" -> respond(
                        content = testDid,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Plain.toString()),
                    )
                    "https://plc.directory/$testDid" -> respondJson(
                        """
                        {
                          "id":"$testDid",
                          "alsoKnownAs":$alsoKnownAsJson,
                          "service":[{"id":"#atproto_pds","type":"AtprotoPersonalDataServer","serviceEndpoint":"$pdsOrigin"}]
                        }
                        """.trimIndent(),
                    )
                    else -> error("Unexpected URL for $label: ${request.url}")
                }
            }

            val discovery = AtProtoDiscovery(createAtProtoHttpClient(engine))
            try {
                discovery.discoverTarget("alice.example.social")
                fail("Expected bidirectional handle verification failure for: $label")
            } catch (expected: OAuthException) {
                assertTrue(expected.message!!.contains("Bidirectional handle verification failed"))
            }
        }
    }

    @Test
    fun `verifyAccountAuthority rejects post-exchange handle hijack and strips unverified spoofed handle on PDS login`() = runTest {
        val engine = MockEngine { request ->
            when (request.url.toString()) {
                "https://plc.directory/$testDid" -> respondJson(
                    """
                    {
                      "id":"$testDid",
                      "alsoKnownAs":["at://spoofed.example.social"],
                      "service":[{"id":"#atproto_pds","type":"AtprotoPersonalDataServer","serviceEndpoint":"$pdsOrigin"}]
                    }
                    """.trimIndent(),
                )
                "$pdsOrigin/.well-known/oauth-protected-resource" -> respondJson(
                    """{"resource":"$pdsOrigin","authorization_servers":["$authOrigin"]}""",
                )
                "https://spoofed.example.social/.well-known/atproto-did" -> respond(
                    content = otherDid,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Plain.toString()),
                )
                else -> error("Unexpected URL: ${request.url}")
            }
        }

        val discovery = AtProtoDiscovery(createAtProtoHttpClient(engine))

        try {
            discovery.verifyAccountAuthority(
                did = testDid,
                expectedIssuer = authOrigin,
                expectedHandle = "spoofed.example.social",
            )
            fail("Expected post-exchange bidirectional handle mismatch to reject")
        } catch (expected: OAuthException) {
            assertTrue(expected.message!!.contains("Bidirectional handle verification failed"))
        }

        val authority = discovery.verifyAccountAuthority(
            did = testDid,
            expectedIssuer = authOrigin,
            expectedHandle = null,
        )
        assertEquals(pdsOrigin, authority.pdsUrl)
        assertNull("Unverified alsoKnownAs handle must not be trusted", authority.verifiedHandle)
    }

    private fun io.ktor.client.engine.mock.MockRequestHandleScope.respondJson(
        body: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ) = respond(
        content = body,
        status = HttpStatusCode.OK,
        headers = headersOf(
            *(listOf(HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString())) +
                extraHeaders.map { (k, v) -> k to listOf(v) }).toTypedArray(),
        ),
    )
}
