package dev.astrobaris.cosmosky.oauth

import dev.astrobaris.cosmosky.data.InMemorySessionStore
import dev.astrobaris.cosmosky.data.createAtProtoHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.headersOf
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AtProtoOAuthFlowTest {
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

    @Test
    fun `full PAR, callback validation, DPoP-Nonce retry, token exchange, single-flight refresh, and revocation flow`() = runTest {
        val parCalls = AtomicInteger(0)
        val tokenCalls = AtomicInteger(0)
        val refreshCalls = AtomicInteger(0)
        val revokeCalls = AtomicInteger(0)
        var lastParForm: Parameters? = null

        val engine = MockEngine { request ->
            val url = request.url.toString()
            when {
                url == "https://$testHandle/.well-known/atproto-did" -> respond(
                    content = testDid,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Plain.toString()),
                )
                url == "$pdsOrigin/.well-known/oauth-protected-resource" -> respondJson(
                    """{"resource":"$pdsOrigin","authorization_servers":["$authOrigin"]}""",
                )
                url == "$authOrigin/.well-known/oauth-authorization-server" -> respondJson(validAsMetadataJson())
                url == "$authOrigin/oauth/par" -> {
                    val call = parCalls.incrementAndGet()
                    assertNotNull(request.headers["DPoP"])
                    lastParForm = (request.body as FormDataContent).formData
                    if (call == 1) {
                        respond(
                            content = """{"error":"use_dpop_nonce"}""",
                            status = HttpStatusCode.BadRequest,
                            headers = headersOf(
                                HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                                "DPoP-Nonce" to listOf("par-nonce-1"),
                            ),
                        )
                    } else {
                        respond(
                            content = """{"request_uri":"urn:ietf:params:oauth:request_uri:req-1","expires_in":60}""",
                            status = HttpStatusCode.Created,
                            headers = headersOf(
                                HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                                "DPoP-Nonce" to listOf("par-nonce-2"),
                            ),
                        )
                    }
                }
                url == "$authOrigin/oauth/token" -> {
                    val formData = (request.body as FormDataContent).formData
                    assertNotNull(request.headers["DPoP"])
                    if (formData["grant_type"] == "refresh_token") {
                        refreshCalls.incrementAndGet()
                        assertEquals("refresh-token-v1", formData["refresh_token"])
                        respondJson(
                            """
                            {
                              "access_token":"access-token-v2",
                              "token_type":"DPoP",
                              "refresh_token":"refresh-token-v2",
                              "expires_in":3600,
                              "scope":"$initialScope",
                              "sub":"$testDid"
                            }
                            """.trimIndent(),
                            extraHeaders = mapOf("DPoP-Nonce" to "as-nonce-refreshed"),
                        )
                    } else {
                        val call = tokenCalls.incrementAndGet()
                        assertEquals("authorization_code", formData["grant_type"])
                        assertNotNull(formData["code_verifier"])
                        if (call == 1) {
                            respond(
                                content = """{"error":"use_dpop_nonce"}""",
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(
                                    HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                                    "DPoP-Nonce" to listOf("token-nonce-1"),
                                ),
                            )
                        } else {
                            respondJson(
                                """
                                {
                                  "access_token":"access-token-v1",
                                  "token_type":"DPoP",
                                  "refresh_token":"refresh-token-v1",
                                  "expires_in":300,
                                  "scope":"$initialScope",
                                  "sub":"$testDid"
                                }
                                """.trimIndent(),
                                extraHeaders = mapOf("DPoP-Nonce" to "as-nonce-1"),
                            )
                        }
                    }
                }
                url == "https://plc.directory/$testDid" -> respondJson(
                    """
                    {
                      "id":"$testDid",
                      "alsoKnownAs":["at://$testHandle"],
                      "service":[{"id":"#atproto_pds","type":"AtprotoPersonalDataServer","serviceEndpoint":"$pdsOrigin"}]
                    }
                    """.trimIndent(),
                )
                url == "$authOrigin/oauth/revoke" -> {
                    revokeCalls.incrementAndGet()
                    assertNotNull(request.headers["DPoP"])
                    val formData = (request.body as FormDataContent).formData
                    assertEquals("refresh-token-v2", formData["token"])
                    assertEquals("refresh_token", formData["token_type_hint"])
                    respond(content = "", status = HttpStatusCode.OK)
                }
                else -> error("Unexpected request URL: $url")
            }
        }

        var now = 1_700_000_000L
        val http = createAtProtoHttpClient(engine)
        val store = InMemorySessionStore()
        val signer = InMemoryDpopSigner()
        val initialJwk = signer.publicJwk()
        val dpop = DpopProofGenerator(signer, clockEpochSec = { now })
        val discovery = AtProtoDiscovery(http)
        val oauth = AtProtoOAuthClient(config, http, discovery, dpop, store, clockEpochSec = { now })

        // 1. Start authorization with handle (bidirectional verification + PAR + DPoP-Nonce retry)
        val authUrl = oauth.startAuthorization("@$testHandle")
        assertEquals(2, parCalls.get())
        assertTrue(authUrl.startsWith("$authOrigin/oauth/authorize?"))
        assertTrue(authUrl.contains("request_uri=urn%3Aietf%3Aparams%3Aoauth%3Arequest_uri%3Areq-1"))
        assertEquals("S256", lastParForm?.get("code_challenge_method"))
        assertEquals(config.clientId, lastParForm?.get("client_id"))
        assertEquals(config.redirectUri, lastParForm?.get("redirect_uri"))
        assertEquals(initialScope, lastParForm?.get("scope"))

        val savedPending = store.consumePendingRequest()!!
        assertEquals(Pkce.deriveCodeChallenge(savedPending.codeVerifier), lastParForm?.get("code_challenge"))
        assertEquals(testHandle, savedPending.expectedHandle)
        assertEquals("par-nonce-2", savedPending.authServerDpopNonce)
        store.savePendingRequest(savedPending)

        // 2. Callback completes token exchange + base scope check + DID/PDS/handle verification
        val callbackUri = "${config.redirectUri}?code=auth-code-xyz&state=${savedPending.state}&iss=$authOrigin"
        val session = oauth.handleCallback(callbackUri)
        assertEquals(2, tokenCalls.get())
        assertEquals(testDid, session.did)
        assertEquals(testHandle, session.handle)
        assertEquals(pdsOrigin, session.pdsUrl)
        assertEquals("access-token-v1", session.accessToken)
        assertEquals("refresh-token-v1", session.refreshToken)
        assertEquals("as-nonce-1", session.authServerDpopNonce)
        assertEquals(setOf(CosmoSkyCapability.READ_CONTENT, CosmoSkyCapability.NOTIFICATIONS), session.grantedCapabilities)

        // Replaying the same callback must fail because pending state was consumed.
        try {
            oauth.handleCallback(callbackUri)
            fail("Expected replay callback to fail")
        } catch (expected: OAuthException) {
            assertTrue(expected.message!!.contains("No pending OAuth"))
        }

        // 3. Concurrent token refresh is single-flight (only 1 network request)
        now += 400L // expired
        val refreshed = listOf(
            async { oauth.refreshSession(session) },
            async { oauth.refreshSession(session) },
        ).awaitAll()
        assertEquals(1, refreshCalls.get())
        assertEquals("access-token-v2", refreshed[0].accessToken)
        assertEquals("access-token-v2", refreshed[1].accessToken)
        assertEquals("refresh-token-v2", store.getSession()?.refreshToken)
        assertEquals("as-nonce-refreshed", store.getSession()?.authServerDpopNonce)

        // 4. Sign out revokes token, clears session, and resets DPoP keypair
        oauth.revokeAndSignOut()
        assertEquals(1, revokeCalls.get())
        assertNull(store.getSession())
        assertNotEquals(initialJwk, signer.publicJwk())
    }

    @Test
    fun `callback rejects RFC 9207 iss mismatch and unauthorized DID PDS mix-up`() = runTest {
        val engine = MockEngine { request ->
            val url = request.url.toString()
            when (url) {
                "$authOrigin/oauth/token" -> respondJson(
                    """
                    {
                      "access_token":"evil-token",
                      "token_type":"DPoP",
                      "scope":"$initialScope",
                      "expires_in":300,
                      "sub":"$testDid"
                    }
                    """.trimIndent(),
                    extraHeaders = mapOf("DPoP-Nonce" to "as-nonce-1"),
                )
                "https://plc.directory/$testDid" -> respondJson(
                    """
                    {
                      "id":"$testDid",
                      "alsoKnownAs":["at://$testHandle"],
                      "service":[{"id":"#atproto_pds","type":"AtprotoPersonalDataServer","serviceEndpoint":"$pdsOrigin"}]
                    }
                    """.trimIndent(),
                )
                "$pdsOrigin/.well-known/oauth-protected-resource" -> respondJson(
                    """{"resource":"$pdsOrigin","authorization_servers":["https://legit-auth.example.social"]}""",
                )
                else -> error("Unexpected URL: $url")
            }
        }

        val http = createAtProtoHttpClient(engine)
        val store = InMemorySessionStore()
        val dpop = DpopProofGenerator(InMemoryDpopSigner(), clockEpochSec = { 1_700_000_000L })
        val oauth = AtProtoOAuthClient(config, http, AtProtoDiscovery(http), dpop, store, clockEpochSec = { 1_700_000_000L })

        store.savePendingRequest(
            PendingOAuthRequest(
                state = "state-1",
                codeVerifier = "verifier-1",
                issuer = authOrigin,
                tokenEndpoint = "$authOrigin/oauth/token",
                createdAtEpochSec = 1_700_000_000L,
            ),
        )
        try {
            oauth.handleCallback("${config.redirectUri}?code=c1&state=state-1&iss=https://evil.example")
            fail("Expected iss mismatch rejection")
        } catch (expected: OAuthException) {
            assertTrue(expected.message!!.contains("iss"))
        }

        store.savePendingRequest(
            PendingOAuthRequest(
                state = "state-2",
                codeVerifier = "verifier-2",
                issuer = authOrigin,
                tokenEndpoint = "$authOrigin/oauth/token",
                createdAtEpochSec = 1_700_000_000L,
            ),
        )
        try {
            oauth.handleCallback("${config.redirectUri}?code=c2&state=state-2&iss=$authOrigin")
            fail("Expected unauthorized issuer rejection")
        } catch (expected: OAuthException) {
            assertTrue(expected.message!!.contains("not authorized for PDS"))
        }
        assertNull(store.getSession())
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
