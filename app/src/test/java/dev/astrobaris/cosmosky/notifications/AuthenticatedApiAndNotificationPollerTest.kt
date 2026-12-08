package dev.astrobaris.cosmosky.notifications

import dev.astrobaris.cosmosky.data.AtProtoApi
import dev.astrobaris.cosmosky.data.AtProtoApiException
import dev.astrobaris.cosmosky.data.InMemorySessionStore
import dev.astrobaris.cosmosky.data.NotificationItem
import dev.astrobaris.cosmosky.data.Profile
import dev.astrobaris.cosmosky.data.createAtProtoHttpClient
import dev.astrobaris.cosmosky.oauth.AtProtoDiscovery
import dev.astrobaris.cosmosky.oauth.AtProtoOAuthClient
import dev.astrobaris.cosmosky.oauth.DpopProofGenerator
import dev.astrobaris.cosmosky.oauth.InMemoryDpopSigner
import dev.astrobaris.cosmosky.oauth.OAuthConfig
import dev.astrobaris.cosmosky.oauth.OAuthSession
import dev.astrobaris.cosmosky.oauth.PermissionManager
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class AuthenticatedApiAndNotificationPollerTest {
    private val config = OAuthConfig(
        clientId = "https://barisbayraktar.codefloe.page/cosmosky-oauth/client-metadata.json",
        redirectUri = "page.codefloe.barisbayraktar:/callback",
    )
    private val did = "did:plc:abcdefghijklmnopqrstuvwx"
    private val pdsUrl = "https://custom-pds.example.org"
    private val authUrl = "https://auth.example.org"
    private val initialScope = PermissionManager.initialScopeString()

    private fun baseSession(accessToken: String = "tok-1") = OAuthSession(
        did = did,
        handle = "alice.example.org",
        pdsUrl = pdsUrl,
        issuer = authUrl,
        tokenEndpoint = "$authUrl/oauth/token",
        revocationEndpoint = "$authUrl/oauth/revoke",
        accessToken = accessToken,
        refreshToken = "ref-1",
        scope = initialScope,
        grantedScopes = PermissionManager.INITIAL_SCOPES.toSet(),
        expiresAtEpochSec = 2_000_000_000L,
    )

    @Test
    fun `AtProtoApi uses DPoP on custom PDS, retries DPoP-Nonce and expired token refresh, and throws on HTTP errors`() = runTest {
        val pdsCalls = AtomicInteger(0)
        val refreshCalls = AtomicInteger(0)

        val engine = MockEngine { request ->
            val url = request.url.toString()
            when {
                url.startsWith("$pdsUrl/xrpc/app.bsky.notification.listNotifications") -> {
                    val call = pdsCalls.incrementAndGet()
                    val authHeader = request.headers[HttpHeaders.Authorization].orEmpty()
                    assertTrue("Must use DPoP auth scheme, not Bearer", authHeader.startsWith("DPoP "))
                    assertTrue("Must include DPoP proof header", !request.headers["DPoP"].isNullOrBlank())

                    when (call) {
                        1 -> respond(
                            content = """{"error":"use_dpop_nonce"}""",
                            status = HttpStatusCode.Unauthorized,
                            headers = headersOf(
                                HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                                "DPoP-Nonce" to listOf("pds-nonce-1"),
                            ),
                        )
                        2 -> respond(
                            content = """{"error":"ExpiredToken","message":"Token expired"}""",
                            status = HttpStatusCode.Unauthorized,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                        else -> {
                            assertEquals("DPoP tok-2", authHeader)
                            respond(
                                content = """
                                {
                                  "notifications": [
                                    {
                                      "uri": "at://did:plc:bob/app.bsky.feed.like/1",
                                      "cid": "cid-1",
                                      "author": {"did": "did:plc:bob", "handle": "bob.example.org", "displayName": ""},
                                      "reason": "quote",
                                      "isRead": false,
                                      "indexedAt": "2026-12-08T00:10:00.000Z"
                                    }
                                  ]
                                }
                                """.trimIndent(),
                                status = HttpStatusCode.OK,
                                headers = headersOf(
                                    HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                                    "DPoP-Nonce" to listOf("pds-nonce-2"),
                                ),
                            )
                        }
                    }
                }
                url == "$authUrl/oauth/token" -> {
                    refreshCalls.incrementAndGet()
                    respond(
                        content = """{"access_token":"tok-2","token_type":"DPoP","refresh_token":"ref-2","scope":"$initialScope","expires_in":3600,"sub":"$did"}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                            "DPoP-Nonce" to listOf("as-nonce-2"),
                        ),
                    )
                }
                url.startsWith("$pdsUrl/xrpc/app.bsky.feed.getTimeline") -> {
                    respond(
                        content = """{"error":"InternalServerError","message":"upstream down"}""",
                        status = HttpStatusCode.InternalServerError,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
                else -> error("Unexpected URL: $url")
            }
        }

        val http = createAtProtoHttpClient(engine)
        val store = InMemorySessionStore().apply { saveSession(baseSession()) }
        val dpop = DpopProofGenerator(InMemoryDpopSigner(), clockEpochSec = { 1_700_000_000L })
        val oauth = AtProtoOAuthClient(config, http, AtProtoDiscovery(http), dpop, store, clockEpochSec = { 1_700_000_000L })
        val api = AtProtoApi(http, oauth, dpop, store)

        val page = api.notifications()
        assertEquals(3, pdsCalls.get())
        assertEquals(1, refreshCalls.get())
        assertEquals(1, page.notifications.size)
        assertEquals("pds-nonce-2", store.getSession()?.pdsDpopNonce)
        assertEquals("@bob.example.org quoted your post", NotificationPoller.formatTitle(page.notifications.first()))

        try {
            api.timeline()
            fail("Expected AtProtoApiException for HTTP 500 instead of silent empty list")
        } catch (expected: AtProtoApiException) {
            assertEquals(500, expected.statusCode)
        }
    }

    @Test
    fun `AtProtoApi rejects PDS 200 and 401 use_dpop_nonce responses missing DPoP-Nonce header`() = runTest {
        val refreshCalls = AtomicInteger(0)
        var mode = "ok_without_nonce"

        val engine = MockEngine { request ->
            val url = request.url.toString()
            when {
                url.startsWith("$pdsUrl/xrpc/app.bsky.feed.getTimeline") -> {
                    if (mode == "ok_without_nonce") {
                        respond(
                            content = """{"feed":[]}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    } else {
                        respond(
                            content = """{"error":"use_dpop_nonce"}""",
                            status = HttpStatusCode.Unauthorized,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                        )
                    }
                }
                url == "$authUrl/oauth/token" -> {
                    refreshCalls.incrementAndGet()
                    error("Must not attempt token refresh on missing DPoP-Nonce")
                }
                else -> error("Unexpected URL: $url")
            }
        }

        val http = createAtProtoHttpClient(engine)
        val store = InMemorySessionStore().apply { saveSession(baseSession()) }
        val dpop = DpopProofGenerator(InMemoryDpopSigner(), clockEpochSec = { 1_700_000_000L })
        val oauth = AtProtoOAuthClient(config, http, AtProtoDiscovery(http), dpop, store, clockEpochSec = { 1_700_000_000L })
        val api = AtProtoApi(http, oauth, dpop, store)

        try {
            api.timeline()
            fail("Expected rejection when PDS 200 lacks DPoP-Nonce")
        } catch (expected: AtProtoApiException) {
            assertEquals("missing_dpop_nonce", expected.errorCode)
        }

        mode = "401_use_dpop_nonce_without_nonce"
        try {
            api.timeline()
            fail("Expected rejection when PDS 401 use_dpop_nonce lacks DPoP-Nonce")
        } catch (expected: AtProtoApiException) {
            assertEquals("missing_dpop_nonce", expected.errorCode)
        }
        assertEquals(0, refreshCalls.get())
    }

    @Test
    fun `NotificationPoller handles empty initial poll, deleted newest item without flood, isRead filtering, and permission gating`() = runTest {
        var currentPayload = """{"notifications":[]}"""

        val engine = MockEngine {
            respond(
                content = currentPayload,
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                    "DPoP-Nonce" to listOf("pds-nonce-ok"),
                ),
            )
        }
        val http = createAtProtoHttpClient(engine)
        val store = InMemorySessionStore().apply { saveSession(baseSession()) }
        val dpop = DpopProofGenerator(InMemoryDpopSigner(), clockEpochSec = { 1_700_000_000L })
        val oauth = AtProtoOAuthClient(config, http, AtProtoDiscovery(http), dpop, store, clockEpochSec = { 1_700_000_000L })
        val api = AtProtoApi(http, oauth, dpop, store)
        val poller = NotificationPoller(api, store)

        val delivered = mutableListOf<NotificationItem>()

        assertEquals(PollOutcome.Initialized, poller.poll({ true }) { delivered += it })
        assertTrue(delivered.isEmpty())

        currentPayload = """
            {
              "notifications": [
                {
                  "uri": "at://did:plc:u1/app.bsky.feed.like/2",
                  "cid": "cid-2",
                  "author": {"did": "did:plc:u1", "handle": "u1.bsky.social", "displayName": "User One"},
                  "reason": "like",
                  "isRead": false,
                  "indexedAt": "2026-12-08T00:05:00.000Z"
                },
                {
                  "uri": "at://did:plc:u2/app.bsky.feed.like/1",
                  "cid": "cid-1",
                  "author": {"did": "did:plc:u2", "handle": "u2.bsky.social"},
                  "reason": "like",
                  "isRead": true,
                  "indexedAt": "2026-12-08T00:04:00.000Z"
                }
              ]
            }
        """.trimIndent()
        assertEquals(PollOutcome.PermissionDenied, poller.poll({ false }) { delivered += it })
        assertTrue(delivered.isEmpty())

        assertEquals(PollOutcome.Delivered(1), poller.poll({ true }) { delivered += it })
        assertEquals(listOf("at://did:plc:u1/app.bsky.feed.like/2"), delivered.map { it.uri })
        delivered.clear()

        currentPayload = """
            {
              "notifications": [
                {
                  "uri": "at://did:plc:old/app.bsky.feed.like/0",
                  "cid": "cid-0",
                  "author": {"did": "did:plc:old", "handle": "old.bsky.social"},
                  "reason": "like",
                  "isRead": false,
                  "indexedAt": "2026-12-08T00:01:00.000Z"
                }
              ]
            }
        """.trimIndent()
        assertEquals(PollOutcome.Delivered(0), poller.poll({ true }) { delivered += it })
        assertTrue(delivered.isEmpty())
    }

    @Test
    fun `formatTitle falls back to handle when displayName is blank`() {
        val item = NotificationItem(
            uri = "at://did:plc:x/app.bsky.feed.post/1",
            cid = "cid-x",
            author = Profile(did = "did:plc:x", handle = "blank.bsky.social", displayName = "   "),
            reason = "reply",
            indexedAt = "2026-12-08T00:00:00.000Z",
        )
        assertEquals("@blank.bsky.social replied to you", NotificationPoller.formatTitle(item))
    }

    @Test
    fun `pollFormatted batch-resolves like and repost subjects without N+1 requests and extracts reply text`() = runTest {
        val getPostsCalls = AtomicInteger(0)
        var pollRound = 0

        val engine = MockEngine { request ->
            val url = request.url.toString()
            when {
                url.startsWith("$pdsUrl/xrpc/app.bsky.notification.listNotifications") -> {
                    val body = if (pollRound == 0) {
                        """{"notifications":[]}"""
                    } else {
                        """
                        {
                          "notifications": [
                            {
                              "uri": "at://did:plc:baris/app.bsky.feed.post/reply1",
                              "cid": "cid-r1",
                              "author": {"did": "did:plc:baris", "handle": "baris.bsky.social", "displayName": "Barış", "avatar": "https://cdn.bsky.app/avatar/baris.jpg"},
                              "reason": "reply",
                              "record": {"text": "This is the actual reply text about astrophysics!", "createdAt": "2026-12-08T01:02:00.000Z"},
                              "isRead": false,
                              "indexedAt": "2026-12-08T01:02:00.000Z"
                            },
                            {
                              "uri": "at://did:plc:baris/app.bsky.feed.like/like1",
                              "cid": "cid-l1",
                              "author": {"did": "did:plc:baris", "handle": "baris.bsky.social", "displayName": "Barış"},
                              "reason": "like",
                              "reasonSubject": "at://did:plc:me/app.bsky.feed.post/orig1",
                              "isRead": false,
                              "indexedAt": "2026-12-08T01:01:00.000Z"
                            },
                            {
                              "uri": "at://did:plc:ege/app.bsky.feed.repost/rep1",
                              "cid": "cid-rp1",
                              "author": {"did": "did:plc:ege", "handle": "ege.bsky.social", "displayName": "Ege"},
                              "reason": "repost",
                              "reasonSubject": "at://did:plc:me/app.bsky.feed.post/orig1",
                              "isRead": false,
                              "indexedAt": "2026-12-08T01:00:30.000Z"
                            },
                            {
                              "uri": "at://did:plc:deniz/app.bsky.graph.follow/f1",
                              "cid": "cid-f1",
                              "author": {"did": "did:plc:deniz", "handle": "deniz.bsky.social", "displayName": "Deniz"},
                              "reason": "follow",
                              "isRead": false,
                              "indexedAt": "2026-12-08T01:00:00.000Z"
                            }
                          ]
                        }
                        """.trimIndent()
                    }
                    respond(
                        content = body,
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                            "DPoP-Nonce" to listOf("pds-nonce-ok"),
                        ),
                    )
                }
                url.startsWith("$pdsUrl/xrpc/app.bsky.feed.getPosts") -> {
                    getPostsCalls.incrementAndGet()
                    assertTrue(url.contains("at%3A%2F%2Fdid%3Aplc%3Ame%2Fapp.bsky.feed.post%2Forig1"))
                    respond(
                        content = """
                        {
                          "posts": [
                            {
                              "uri": "at://did:plc:me/app.bsky.feed.post/orig1",
                              "cid": "cid-orig1",
                              "author": {"did": "did:plc:me", "handle": "me.bsky.social", "displayName": "Me"},
                              "record": {"text": "Observing JWST deep field spectra tonight!", "createdAt": "2026-12-08T00:30:00.000Z"},
                              "indexedAt": "2026-12-08T00:30:00.000Z"
                            }
                          ]
                        }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                            "DPoP-Nonce" to listOf("pds-nonce-ok-2"),
                        ),
                    )
                }
                else -> error("Unexpected URL: $url")
            }
        }

        val http = createAtProtoHttpClient(engine)
        val store = InMemorySessionStore().apply { saveSession(baseSession()) }
        val dpop = DpopProofGenerator(InMemoryDpopSigner(), clockEpochSec = { 1_700_000_000L })
        val oauth = AtProtoOAuthClient(config, http, AtProtoDiscovery(http), dpop, store, clockEpochSec = { 1_700_000_000L })
        val api = AtProtoApi(http, oauth, dpop, store)
        val poller = NotificationPoller(api, store)

        val delivered = mutableListOf<FormattedNotification>()
        assertEquals(PollOutcome.Initialized, poller.pollFormatted({ true }) { delivered += it })
        assertEquals(0, getPostsCalls.get())

        pollRound = 1
        // Permission denied must NOT trigger extra getPosts call
        assertEquals(PollOutcome.PermissionDenied, poller.pollFormatted({ false }) { delivered += it })
        assertEquals(0, getPostsCalls.get())

        assertEquals(PollOutcome.Delivered(4), poller.pollFormatted({ true }) { delivered += it })
        assertEquals("Both like and repost share one batched getPosts call", 1, getPostsCalls.get())
        assertEquals(4, delivered.size)

        val follow = delivered[0]
        assertEquals("Deniz followed you", follow.title)
        assertEquals(null, follow.contentText)
        assertEquals(NotificationDeepLink.OpenProfile("did:plc:deniz"), follow.deepLink)

        val repost = delivered[1]
        assertEquals("Ege reposted your post", repost.title)
        assertEquals("Observing JWST deep field spectra tonight!", repost.contentText)
        assertEquals(NotificationDeepLink.OpenThread("at://did:plc:me/app.bsky.feed.post/orig1"), repost.deepLink)

        val like = delivered[2]
        assertEquals("Barış liked your post", like.title)
        assertEquals("Observing JWST deep field spectra tonight!", like.contentText)

        val reply = delivered[3]
        assertEquals("Barış replied to you", reply.title)
        assertEquals("This is the actual reply text about astrophysics!", reply.contentText)
        assertTrue(reply.useBigText)
        assertEquals("https://cdn.bsky.app/avatar/baris.jpg", reply.avatarUrl)
        assertEquals(NotificationDeepLink.OpenThread("at://did:plc:baris/app.bsky.feed.post/reply1"), reply.deepLink)
    }

    @Test
    fun `AtProtoApi retries idempotent GET once on transient IOException without failing offline`() = runTest {
        val attempts = AtomicInteger(0)
        val engine = MockEngine { request ->
            val url = request.url.toString()
            if (url.startsWith("$pdsUrl/xrpc/app.bsky.feed.getTimeline")) {
                if (attempts.incrementAndGet() == 1) {
                    throw IOException("Connection reset by peer")
                }
                respond(
                    content = """{"feed":[]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                        "DPoP-Nonce" to listOf("pds-nonce-recovered"),
                    ),
                )
            } else {
                error("Unexpected URL: $url")
            }
        }

        val http = createAtProtoHttpClient(engine)
        val store = InMemorySessionStore().apply { saveSession(baseSession()) }
        val dpop = DpopProofGenerator(InMemoryDpopSigner(), clockEpochSec = { 1_700_000_000L })
        val oauth = AtProtoOAuthClient(config, http, AtProtoDiscovery(http), dpop, store, clockEpochSec = { 1_700_000_000L })
        val api = AtProtoApi(http, oauth, dpop, store)

        val timeline = api.timeline()
        assertEquals(2, attempts.get())
        assertTrue(timeline.feed.isEmpty())
    }
}
