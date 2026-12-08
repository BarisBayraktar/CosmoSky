package dev.astrobaris.cosmosky.oauth

import dev.astrobaris.cosmosky.data.InMemorySessionStore
import dev.astrobaris.cosmosky.data.createAtProtoHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ProgressivePermissionsOAuthTest {
    private val config = OAuthConfig(
        clientId = "https://barisbayraktar.codefloe.page/cosmosky-oauth/client-metadata.json",
        redirectUri = "page.codefloe.barisbayraktar:/callback",
    )
    private val testDid = "did:plc:abcdefghijklmnopqrstuvwx"
    private val testHandle = "alice.example.social"
    private val pdsOrigin = "https://pds.example.social"
    private val authOrigin = "https://auth.example.social"

    private fun validAsMetadataJson() = """
        {
          "issuer":"$authOrigin",
          "authorization_endpoint":"$authOrigin/oauth/authorize",
          "token_endpoint":"$authOrigin/oauth/token",
          "pushed_authorization_request_endpoint":"$authOrigin/oauth/par",
          "revocation_endpoint":"$authOrigin/oauth/revoke",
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
    fun `initial login requests only base read and notification scopes with zero write, blob, chat, or transitional scopes`() = runTest {
        var parScope: String? = null
        val engine = MockEngine { request ->
            when (request.url.toString()) {
                "$pdsOrigin/.well-known/oauth-protected-resource" -> respondJson(
                    """{"resource":"$pdsOrigin","authorization_servers":["$authOrigin"]}""",
                )
                "$authOrigin/.well-known/oauth-authorization-server" -> respondJson(validAsMetadataJson())
                "$authOrigin/oauth/par" -> {
                    parScope = (request.body as FormDataContent).formData["scope"]
                    respond(
                        content = """{"request_uri":"urn:ietf:params:oauth:request_uri:init-1","expires_in":60}""",
                        status = HttpStatusCode.Created,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                            "DPoP-Nonce" to listOf("par-nonce-1"),
                        ),
                    )
                }
                else -> error("Unexpected URL: ${request.url}")
            }
        }

        val http = createAtProtoHttpClient(engine)
        val store = InMemorySessionStore()
        val dpop = DpopProofGenerator(InMemoryDpopSigner(), clockEpochSec = { 1_700_000_000L })
        val oauth = AtProtoOAuthClient(config, http, AtProtoDiscovery(http), dpop, store, clockEpochSec = { 1_700_000_000L })

        oauth.startAuthorization(pdsOrigin)

        val requested = PermissionManager.parseScopes(parScope)
        assertEquals(
            setOf(
                PermissionManager.SCOPE_ATPROTO,
                PermissionManager.SCOPE_VIEW_ALL,
                PermissionManager.SCOPE_MANAGE_NOTIFICATIONS,
            ),
            requested,
        )
        assertTrue(requested.none { it.startsWith("transition:") })
        assertTrue(requested.none { it.startsWith("repo:") })
        assertTrue(requested.none { it.startsWith("blob:") })
        assertTrue(requested.none { it.contains("chat.bsky") })
        assertTrue(requested.none { it.contains("authCreatePosts") })
        assertTrue(requested.none { it.contains("authDeleteContent") })
        assertTrue(requested.none { it.contains("authManageProfile") })
        assertTrue(requested.none { it.contains("authManageModeration") })
        assertTrue(requested.none { it.startsWith("account:") })
        assertTrue(requested.none { it.startsWith("identity:") })

        // Verify metadata scope also contains zero transitional scopes and includes all progressive capabilities.
        val metadataScopes = PermissionManager.parseScopes(PermissionManager.metadataScopeString())
        assertTrue(metadataScopes.none { it.startsWith("transition:") })
        assertTrue(PermissionManager.SCOPE_CREATE_POSTS in metadataScopes)
        assertTrue(PermissionManager.SCOPE_MEDIA_BLOB in metadataScopes)
        assertTrue(PermissionManager.SCOPE_DELETE_CONTENT in metadataScopes)
        assertTrue(PermissionManager.SCOPE_LIKE_REPO in metadataScopes)
        assertTrue(PermissionManager.SCOPE_REPOST_REPO in metadataScopes)
        assertTrue(PermissionManager.SCOPE_FOLLOW_REPO in metadataScopes)
        assertTrue(PermissionManager.SCOPE_MANAGE_PROFILE in metadataScopes)
        assertTrue(PermissionManager.SCOPE_FULL_CHAT_CLIENT in metadataScopes)

        // OAuthConfig rejects any transitional scope prefix.
        val invalidConfig = config.copy(initialScope = "${PermissionManager.initialScopeString()} transition:legacy")
        assertFalse(invalidConfig.isConfigured)
    }

    @Test
    fun `progressive upgrades request only the specific capability scope and refresh preserves granted capabilities`() = runTest {
        val capturedParScopes = mutableListOf<String>()
        var nextReturnedScope = ""

        val engine = MockEngine { request ->
            when (request.url.toString()) {
                "$authOrigin/.well-known/oauth-authorization-server" -> respondJson(validAsMetadataJson())
                "$authOrigin/oauth/par" -> {
                    val scope = (request.body as FormDataContent).formData["scope"]!!
                    capturedParScopes += scope
                    respond(
                        content = """{"request_uri":"urn:ietf:params:oauth:request_uri:upg-${capturedParScopes.size}","expires_in":60}""",
                        status = HttpStatusCode.Created,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                            "DPoP-Nonce" to listOf("par-nonce-${capturedParScopes.size}"),
                        ),
                    )
                }
                "$authOrigin/oauth/token" -> {
                    val form = (request.body as FormDataContent).formData
                    val grantType = form["grant_type"]
                    respondJson(
                        """
                        {
                          "access_token":"tok-$grantType-${capturedParScopes.size}",
                          "token_type":"DPoP",
                          "refresh_token":"ref-${capturedParScopes.size}",
                          "expires_in":3600,
                          "scope":"$nextReturnedScope",
                          "sub":"$testDid"
                        }
                        """.trimIndent(),
                        extraHeaders = mapOf("DPoP-Nonce" to "token-nonce-${capturedParScopes.size}"),
                    )
                }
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
                    """{"resource":"$pdsOrigin","authorization_servers":["$authOrigin"]}""",
                )
                "https://$testHandle/.well-known/atproto-did" -> respond(
                    content = testDid,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Plain.toString()),
                )
                else -> error("Unexpected URL: ${request.url}")
            }
        }

        val http = createAtProtoHttpClient(engine)
        val initialSession = OAuthSession(
            did = testDid,
            handle = testHandle,
            pdsUrl = pdsOrigin,
            issuer = authOrigin,
            tokenEndpoint = "$authOrigin/oauth/token",
            revocationEndpoint = "$authOrigin/oauth/revoke",
            accessToken = "tok-initial",
            refreshToken = "ref-initial",
            scope = PermissionManager.initialScopeString(),
            grantedScopes = PermissionManager.INITIAL_SCOPES.toSet(),
            expiresAtEpochSec = 1_700_000_500L,
            authServerDpopNonce = "as-nonce-0",
            pdsDpopNonce = "pds-nonce-preserved",
        )
        val store = InMemorySessionStore().apply { saveSession(initialSession) }
        val dpop = DpopProofGenerator(InMemoryDpopSigner(), clockEpochSec = { 1_700_000_000L })
        val oauth = AtProtoOAuthClient(config, http, AtProtoDiscovery(http), dpop, store, clockEpochSec = { 1_700_000_000L })

        // 1. Upgrade to POSTING only
        oauth.startPermissionUpgrade(setOf(CosmoSkyCapability.POSTING))
        val postingRequested = PermissionManager.parseScopes(capturedParScopes.last())
        assertEquals(
            PermissionManager.INITIAL_SCOPES.toSet() + PermissionManager.SCOPE_CREATE_POSTS,
            postingRequested,
        )
        val pending1 = store.consumePendingRequest()!!
        store.savePendingRequest(pending1)
        nextReturnedScope = capturedParScopes.last()
        val afterPosting = oauth.handleCallback("${config.redirectUri}?code=c1&state=${pending1.state}&iss=$authOrigin")
        assertTrue(afterPosting.hasCapability(CosmoSkyCapability.POSTING))
        assertFalse(afterPosting.hasCapability(CosmoSkyCapability.MEDIA_UPLOAD))
        assertFalse(afterPosting.hasCapability(CosmoSkyCapability.DIRECT_MESSAGES))
        assertEquals("pds-nonce-preserved", afterPosting.pdsDpopNonce)

        // 2. Upgrade to MEDIA_UPLOAD adds blob:*/* while preserving POSTING
        oauth.startPermissionUpgrade(setOf(CosmoSkyCapability.MEDIA_UPLOAD))
        val mediaRequested = PermissionManager.parseScopes(capturedParScopes.last())
        assertEquals(
            PermissionManager.INITIAL_SCOPES.toSet() +
                PermissionManager.SCOPE_CREATE_POSTS +
                PermissionManager.SCOPE_MEDIA_BLOB,
            mediaRequested,
        )
        val pending2 = store.consumePendingRequest()!!
        store.savePendingRequest(pending2)
        nextReturnedScope = capturedParScopes.last()
        val afterMedia = oauth.handleCallback("${config.redirectUri}?code=c2&state=${pending2.state}&iss=$authOrigin")
        assertTrue(afterMedia.hasCapability(CosmoSkyCapability.POSTING))
        assertTrue(afterMedia.hasCapability(CosmoSkyCapability.MEDIA_UPLOAD))
        assertFalse(afterMedia.hasCapability(CosmoSkyCapability.DIRECT_MESSAGES))

        // 3. Upgrade to DIRECT_MESSAGES adds chat.bsky.authFullChatClient with bsky_chat audience
        oauth.startPermissionUpgrade(setOf(CosmoSkyCapability.DIRECT_MESSAGES))
        val chatRequested = PermissionManager.parseScopes(capturedParScopes.last())
        assertTrue(PermissionManager.SCOPE_FULL_CHAT_CLIENT in chatRequested)
        val pending3 = store.consumePendingRequest()!!
        store.savePendingRequest(pending3)
        nextReturnedScope = capturedParScopes.last()
        val afterChat = oauth.handleCallback("${config.redirectUri}?code=c3&state=${pending3.state}&iss=$authOrigin")
        assertTrue(afterChat.hasCapability(CosmoSkyCapability.DIRECT_MESSAGES))

        // 4. Refresh preserves all granted capabilities
        val refreshed = oauth.refreshSession(afterChat)
        assertTrue(refreshed.hasCapability(CosmoSkyCapability.READ_CONTENT))
        assertTrue(refreshed.hasCapability(CosmoSkyCapability.NOTIFICATIONS))
        assertTrue(refreshed.hasCapability(CosmoSkyCapability.POSTING))
        assertTrue(refreshed.hasCapability(CosmoSkyCapability.MEDIA_UPLOAD))
        assertTrue(refreshed.hasCapability(CosmoSkyCapability.DIRECT_MESSAGES))
    }

    @Test
    fun `declined optional permission upgrade keeps existing session intact and does not log out`() = runTest {
        val engine = MockEngine { request ->
            when (request.url.toString()) {
                "$authOrigin/.well-known/oauth-authorization-server" -> respondJson(validAsMetadataJson())
                "$authOrigin/oauth/par" -> respond(
                    content = """{"request_uri":"urn:ietf:params:oauth:request_uri:upg-deny","expires_in":60}""",
                    status = HttpStatusCode.Created,
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                        "DPoP-Nonce" to listOf("par-nonce-deny"),
                    ),
                )
                else -> error("Unexpected URL: ${request.url}")
            }
        }

        val http = createAtProtoHttpClient(engine)
        val existingSession = OAuthSession(
            did = testDid,
            handle = testHandle,
            pdsUrl = pdsOrigin,
            issuer = authOrigin,
            tokenEndpoint = "$authOrigin/oauth/token",
            accessToken = "active-tok",
            refreshToken = "active-ref",
            scope = PermissionManager.initialScopeString(),
            grantedScopes = PermissionManager.INITIAL_SCOPES.toSet(),
            expiresAtEpochSec = 2_000_000_000L,
            authServerDpopNonce = "as-nonce-active",
        )
        val store = InMemorySessionStore().apply { saveSession(existingSession) }
        val dpop = DpopProofGenerator(InMemoryDpopSigner(), clockEpochSec = { 1_700_000_000L })
        val oauth = AtProtoOAuthClient(config, http, AtProtoDiscovery(http), dpop, store, clockEpochSec = { 1_700_000_000L })

        oauth.startPermissionUpgrade(setOf(CosmoSkyCapability.DIRECT_MESSAGES))
        val pending = store.consumePendingRequest()!!
        store.savePendingRequest(pending)

        try {
            oauth.handleCallback("${config.redirectUri}?error=access_denied&error_description=User+declined&state=${pending.state}&iss=$authOrigin")
            fail("Expected OAuthPermissionUpgradeDeclinedException")
        } catch (expected: OAuthPermissionUpgradeDeclinedException) {
            assertEquals(setOf(CosmoSkyCapability.DIRECT_MESSAGES), expected.requestedCapabilities)
        }

        // Session MUST remain intact and signed in; only DIRECT_MESSAGES remains disabled.
        val stillActive = store.getSession()
        assertNotNull(stillActive)
        assertEquals("active-tok", stillActive?.accessToken)
        assertEquals("active-ref", stillActive?.refreshToken)
        assertTrue(stillActive!!.hasCapability(CosmoSkyCapability.READ_CONTENT))
        assertTrue(stillActive.hasCapability(CosmoSkyCapability.NOTIFICATIONS))
        assertFalse(stillActive.hasCapability(CosmoSkyCapability.DIRECT_MESSAGES))
    }

    @Test
    fun `returned granted scopes control feature availability even when wider scopes were requested`() = runTest {
        val engine = MockEngine { request ->
            when (request.url.toString()) {
                "$authOrigin/oauth/token" -> respondJson(
                    // Server granted ONLY base scopes (plus unencoded '#' aud variant), NOT posting!
                    """
                    {
                      "access_token":"tok-subset",
                      "token_type":"DPoP",
                      "refresh_token":"ref-subset",
                      "expires_in":3600,
                      "scope":"atproto include:app.bsky.authViewAll?aud=did:web:api.bsky.app#bsky_appview include:app.bsky.authManageNotifications?aud=did:web:api.bsky.app#bsky_appview",
                      "sub":"$testDid"
                    }
                    """.trimIndent(),
                    extraHeaders = mapOf("DPoP-Nonce" to "as-nonce-subset"),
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
                    """{"resource":"$pdsOrigin","authorization_servers":["$authOrigin"]}""",
                )
                "https://$testHandle/.well-known/atproto-did" -> respond(
                    content = testDid,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Plain.toString()),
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
                state = "st-subset",
                codeVerifier = "ver-subset",
                issuer = authOrigin,
                tokenEndpoint = "$authOrigin/oauth/token",
                expectedDid = testDid,
                expectedHandle = testHandle,
                isPermissionUpgrade = true,
                requestedUpgradeCapabilities = listOf(CosmoSkyCapability.POSTING),
                createdAtEpochSec = 1_700_000_000L,
            ),
        )

        val session = oauth.handleCallback("${config.redirectUri}?code=c1&state=st-subset&iss=$authOrigin")
        assertTrue(session.hasCapability(CosmoSkyCapability.READ_CONTENT))
        assertTrue(session.hasCapability(CosmoSkyCapability.NOTIFICATIONS))
        // Posting was requested, NOT returned -> feature MUST remain disabled!
        assertFalse(session.hasCapability(CosmoSkyCapability.POSTING))
    }

    @Test
    fun `granular repo scopes accurately gate likes, reposts, follows, delete, and profile editing`() {
        val base = PermissionManager.INITIAL_SCOPES.toSet()

        // Only like create (missing delete & repost) -> LIKES_AND_REPOSTS stays false
        val partialLike = base + "repo:app.bsky.feed.like?action=create"
        assertFalse(PermissionManager.hasCapability(partialLike, CosmoSkyCapability.LIKES_AND_REPOSTS))

        // Full likes + reposts scopes -> enabled, while FOLLOWS remains false
        val withLikesAndReposts = base + PermissionManager.SCOPE_LIKE_REPO + PermissionManager.SCOPE_REPOST_REPO
        assertTrue(PermissionManager.hasCapability(withLikesAndReposts, CosmoSkyCapability.LIKES_AND_REPOSTS))
        assertFalse(PermissionManager.hasCapability(withLikesAndReposts, CosmoSkyCapability.FOLLOWS))

        // Follows, delete, profile editing each enable only their exact capability
        val withFollow = base + PermissionManager.SCOPE_FOLLOW_REPO
        assertTrue(PermissionManager.hasCapability(withFollow, CosmoSkyCapability.FOLLOWS))
        assertFalse(PermissionManager.hasCapability(withFollow, CosmoSkyCapability.DELETE_CONTENT))

        val withDelete = base + PermissionManager.SCOPE_DELETE_CONTENT
        assertTrue(PermissionManager.hasCapability(withDelete, CosmoSkyCapability.DELETE_CONTENT))
        assertFalse(PermissionManager.hasCapability(withDelete, CosmoSkyCapability.PROFILE_EDITING))

        val withProfile = base + PermissionManager.SCOPE_MANAGE_PROFILE
        assertTrue(PermissionManager.hasCapability(withProfile, CosmoSkyCapability.PROFILE_EDITING))
        assertFalse(PermissionManager.hasCapability(withProfile, CosmoSkyCapability.POSTING))
    }

    @Test
    fun `expanded concrete rpc and repo scopes returned by real Bluesky oauth-provider validate and rebuild canonical PAR upgrade scopes`() {
        // Exact expanded format emitted by @atproto/oauth-provider LexiconManager.buildTokenScope
        val expandedInitialTokenScope = listOf(
            "atproto",
            "rpc?lxm=app.bsky.actor.getProfile&lxm=app.bsky.feed.getPostThread&lxm=app.bsky.feed.getTimeline&aud=did:web:api.bsky.app%23bsky_appview",
            "rpc?lxm=app.bsky.notification.getUnreadCount&lxm=app.bsky.notification.listNotifications&lxm=app.bsky.notification.putPreferences&lxm=app.bsky.notification.updateSeen&aud=did:web:api.bsky.app%23bsky_appview",
        ).joinToString(" ")

        val granted = PermissionManager.validateReturnedScopes(expandedInitialTokenScope, isRefresh = false)
        assertEquals(
            setOf(CosmoSkyCapability.READ_CONTENT, CosmoSkyCapability.NOTIFICATIONS),
            PermissionManager.grantedCapabilities(granted),
        )

        // Rebuilding upgrade scope for POSTING must emit canonical client-metadata.json scopes (NOT raw rpc? scopes)
        val upgradeForPost = PermissionManager.parseScopes(
            PermissionManager.buildUpgradeScopeString(granted, setOf(CosmoSkyCapability.POSTING)),
        )
        assertEquals(
            setOf(
                PermissionManager.SCOPE_ATPROTO,
                PermissionManager.SCOPE_VIEW_ALL,
                PermissionManager.SCOPE_MANAGE_NOTIFICATIONS,
                PermissionManager.SCOPE_CREATE_POSTS,
            ),
            upgradeForPost,
        )

        // Expanded token response after POSTING + MEDIA_UPLOAD + DIRECT_MESSAGES upgrade
        val expandedUpgradedScope = listOf(
            expandedInitialTokenScope,
            "repo?collection=app.bsky.feed.post&collection=app.bsky.feed.postgate&collection=app.bsky.feed.threadgate&action=create",
            "blob:*/*",
            "rpc?lxm=chat.bsky.convo.getMessages&lxm=chat.bsky.convo.listConvos&lxm=chat.bsky.convo.sendMessage&aud=did:web:api.bsky.chat%23bsky_chat",
        ).joinToString(" ")

        val upgradedGranted = PermissionManager.validateReturnedScopes(expandedUpgradedScope, isRefresh = true)
        assertTrue(PermissionManager.hasCapability(upgradedGranted, CosmoSkyCapability.READ_CONTENT))
        assertTrue(PermissionManager.hasCapability(upgradedGranted, CosmoSkyCapability.NOTIFICATIONS))
        assertTrue(PermissionManager.hasCapability(upgradedGranted, CosmoSkyCapability.POSTING))
        assertTrue(PermissionManager.hasCapability(upgradedGranted, CosmoSkyCapability.MEDIA_UPLOAD))
        assertTrue(PermissionManager.hasCapability(upgradedGranted, CosmoSkyCapability.DIRECT_MESSAGES))
        assertFalse(PermissionManager.hasCapability(upgradedGranted, CosmoSkyCapability.DELETE_CONTENT))
        assertFalse(PermissionManager.hasCapability(upgradedGranted, CosmoSkyCapability.PROFILE_EDITING))

        // Partial expanded RPC (missing notification RPCs) MUST still be rejected!
        val missingNotifications = "atproto rpc?lxm=app.bsky.actor.getProfile&lxm=app.bsky.feed.getPostThread&lxm=app.bsky.feed.getTimeline&aud=did:web:api.bsky.app%23bsky_appview"
        try {
            PermissionManager.validateReturnedScopes(missingNotifications, isRefresh = false)
            fail("Expected rejection when expanded notification RPCs are missing")
        } catch (expected: OAuthException) {
            assertTrue(expected.message!!.contains("missing required base permissions"))
        }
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
