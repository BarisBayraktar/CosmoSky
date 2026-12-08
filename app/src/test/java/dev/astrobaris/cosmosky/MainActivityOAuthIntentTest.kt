package dev.astrobaris.cosmosky

import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import dev.astrobaris.cosmosky.data.InMemorySessionStore
import dev.astrobaris.cosmosky.data.createAtProtoHttpClient
import dev.astrobaris.cosmosky.oauth.DpopProofGenerator
import dev.astrobaris.cosmosky.oauth.InMemoryDpopSigner
import dev.astrobaris.cosmosky.oauth.OAuthConfig
import dev.astrobaris.cosmosky.oauth.PermissionManager
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityOAuthIntentTest {
    private val testConfig = OAuthConfig(
        clientId = "https://barisbayraktar.codefloe.page/cosmosky-oauth/client-metadata.json",
        redirectUri = "page.codefloe.barisbayraktar:/callback",
    )
    private val testDid = "did:plc:abcdefghijklmnopqrstuvwx"
    private val testHandle = "alice.example.social"
    private val pdsOrigin = "https://pds.example.social"
    private val authOrigin = "https://auth.example.social"
    private val initialScope = PermissionManager.initialScopeString()

    private lateinit var store: InMemorySessionStore
    private lateinit var container: AppContainer

    private fun createMockEngine(): MockEngine = MockEngine { request ->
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
                content = """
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
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
            url == "$authOrigin/oauth/par" -> respond(
                content = """{"request_uri":"urn:ietf:params:oauth:request_uri:activity-req","expires_in":60}""",
                status = HttpStatusCode.Created,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                    "DPoP-Nonce" to listOf("par-nonce-1"),
                ),
            )
            url == "$authOrigin/oauth/token" -> respond(
                content = """
                    {
                      "access_token":"access-token-activity",
                      "token_type":"DPoP",
                      "refresh_token":"refresh-token-activity",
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
            else -> respond(
                content = """{}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }
    }

    @Before
    fun setUp() {
        store = InMemorySessionStore()
        val appContext = ApplicationProvider.getApplicationContext<android.app.Application>()
        container = AppContainer(
            appContext = appContext,
            oauthConfig = testConfig,
            httpClient = createAtProtoHttpClient(createMockEngine()),
            sessionStore = store,
            dpop = DpopProofGenerator(InMemoryDpopSigner()),
        )
        AppContainer.setForTesting(container)
    }

    @After
    fun tearDown() {
        AppContainer.setForTesting(null)
    }

    private fun drainAsyncWork(maxMillis: Long = 1_500L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + maxMillis
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(20L)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `isOAuthCallbackUri fails closed on wrong scheme, wrong path, and injected authority`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create()
        val activity = controller.get()

        assertTrue(activity.isOAuthCallbackUri(Uri.parse("page.codefloe.barisbayraktar:/callback?code=abc&state=xyz")))
        assertTrue(activity.isOAuthCallbackUri(Uri.parse("page.codefloe.barisbayraktar:/callback?error=access_denied&state=xyz")))

        // Never accept a URI merely because it contains code or error
        assertFalse(activity.isOAuthCallbackUri(Uri.parse("evil.scheme:/callback?code=abc&state=xyz")))
        assertFalse(activity.isOAuthCallbackUri(Uri.parse("https://evil.example/callback?error=access_denied")))
        assertFalse(activity.isOAuthCallbackUri(Uri.parse("page.codefloe.barisbayraktar:/wrongpath?code=abc&state=xyz")))
        assertFalse(activity.isOAuthCallbackUri(Uri.parse("page.codefloe.barisbayraktar://evil.example/callback?code=abc")))
        assertFalse(activity.isOAuthCallbackUri(Uri.parse("page.codefloe.barisbayraktar:///callback?error=access_denied")))
        assertFalse(activity.isOAuthCallbackUri(Uri.parse("page.codefloe.barisbayraktar:/callback#code=abc")))
        controller.destroy()
    }

    @Test
    fun `malicious explicit VIEW intents while legitimate OAuth is pending never destroy pending OAuth request`() {
        runBlocking {
        // Start a real legitimate OAuth flow so pending state is stored
        container.oauthClient.startAuthorization(testHandle)
        val legitimatePending = store.peekPendingRequest()
        assertNotNull(legitimatePending)
        val validState = legitimatePending!!.state

        // 1. Malicious explicit VIEW intent delivered at activity launch (onCreate)
        val maliciousLaunchIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("evil.scheme:/callback?code=forged-launch&state=$validState&iss=$authOrigin"),
        )
        val controller = Robolectric.buildActivity(MainActivity::class.java, maliciousLaunchIntent)
            .create()
            .start()
            .resume()

        drainAsyncWork(200L) { false }
        assertEquals(
            "Malicious launch VIEW intent must not destroy pending OAuth request",
            legitimatePending,
            store.peekPendingRequest(),
        )
        assertNull(store.getSession())

        // 2. Malicious explicit VIEW intents delivered via onNewIntent while OAuth is pending
        val maliciousIntents = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("evil.scheme:/callback?error=access_denied&state=$validState")),
            Intent(Intent.ACTION_VIEW, Uri.parse("page.codefloe.barisbayraktar:/other?code=forged&state=$validState&iss=$authOrigin")),
            Intent(Intent.ACTION_VIEW, Uri.parse("page.codefloe.barisbayraktar://evil.example/callback?error=access_denied&state=$validState")),
            Intent(Intent.ACTION_VIEW, Uri.parse("${testConfig.redirectUri}?error=access_denied")),
            Intent(Intent.ACTION_VIEW, Uri.parse("${testConfig.redirectUri}?error=access_denied&state=wrong-state")),
        )

        for (maliciousIntent in maliciousIntents) {
            controller.newIntent(maliciousIntent)
            drainAsyncWork(200L) { false }
            assertEquals(
                "Malicious onNewIntent (${maliciousIntent.data}) must never destroy pending OAuth request",
                legitimatePending,
                store.peekPendingRequest(),
            )
            assertNull(store.getSession())
        }

        // 3. Deliver the legitimate callback intent: sign-in MUST still succeed
        val legitimateIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("${testConfig.redirectUri}?code=legit-code&state=$validState&iss=$authOrigin"),
        )
        controller.newIntent(legitimateIntent)

        drainAsyncWork(2_000L) { runBlocking { store.getSession() != null } }
        val savedSession = store.getSession()
        assertNotNull("Legitimate callback after malicious VIEW intents must still succeed", savedSession)
        assertEquals(testDid, savedSession!!.did)
        assertNull("Legitimate callback must consume pending request", store.peekPendingRequest())
        controller.destroy()
        }
    }

    @Test
    fun `legitimate authorization denial intent with valid state cleanly consumes pending request`() {
        runBlocking {
        container.oauthClient.startAuthorization(testHandle)
        val validState = store.peekPendingRequest()!!.state

        val controller = Robolectric.buildActivity(MainActivity::class.java)
            .create()
            .start()
            .resume()

        val denialIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("${testConfig.redirectUri}?error=access_denied&error_description=User+denied&state=$validState&iss=$authOrigin"),
        )
        controller.newIntent(denialIntent)

        drainAsyncWork(2_000L) { runBlocking { store.peekPendingRequest() == null } }
        assertNull("Legitimate denial intent with valid state must consume pending request", store.peekPendingRequest())
        assertNull("Denied login must not establish a session", store.getSession())
        controller.destroy()
        }
    }
}
