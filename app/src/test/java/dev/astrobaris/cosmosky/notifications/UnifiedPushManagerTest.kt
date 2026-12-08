package dev.astrobaris.cosmosky.notifications

import dev.astrobaris.cosmosky.data.createAtProtoHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedPushManagerTest {
    @Test
    fun `validateHttpsBridgeUrl enforces strict HTTPS and rejects cleartext or embedded credentials`() {
        assertEquals(
            "https://bridge.example.org/register",
            UnifiedPushManager.validateHttpsBridgeUrl("  https://bridge.example.org/register  "),
        )
        assertNull(UnifiedPushManager.validateHttpsBridgeUrl("http://bridge.example.org/register"))
        assertNull(UnifiedPushManager.validateHttpsBridgeUrl("https://user:pass@bridge.example.org/register"))
        assertNull(UnifiedPushManager.validateHttpsBridgeUrl("javascript:alert(1)"))
        assertNull(UnifiedPushManager.validateHttpsBridgeUrl(""))
    }

    @Test
    fun `registerEndpointWithBridge posts only DID and endpoint with zero tokens or credentials`() = runTest {
        var capturedBody: String? = null
        var capturedAuthHeader: String? = null
        var capturedDpopHeader: String? = null

        val engine = MockEngine { request ->
            capturedAuthHeader = request.headers[HttpHeaders.Authorization]
            capturedDpopHeader = request.headers["DPoP"]
            capturedBody = (request.body as? TextContent)?.text
            respond(
                content = """{"ok":true}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }

        val http = createAtProtoHttpClient(engine)
        val result = UnifiedPushManager.registerEndpointWithBridge(
            httpClient = http,
            bridgeUrl = "https://bridge.example.org/register",
            did = "did:plc:abcdefghijklmnopqrstuvwx",
            endpointUrl = "https://ntfy.sh/up123456?up=1",
        )

        assertTrue(result.isSuccess)
        assertNull("Must never transmit OAuth Authorization header to bridge", capturedAuthHeader)
        assertNull("Must never transmit DPoP proof to bridge", capturedDpopHeader)
        assertNotNull(capturedBody)
        assertTrue(capturedBody!!.contains("did:plc:abcdefghijklmnopqrstuvwx"))
        assertTrue(capturedBody!!.contains("https://ntfy.sh/up123456?up=1"))
        assertFalse(capturedBody!!.contains("access_token"))
        assertFalse(capturedBody!!.contains("refresh_token"))

        // Reject invalid DID or non-HTTPS endpoint
        assertTrue(
            UnifiedPushManager.registerEndpointWithBridge(
                httpClient = http,
                bridgeUrl = "https://bridge.example.org/register",
                did = "not-a-did",
                endpointUrl = "https://ntfy.sh/up123456?up=1",
            ).isFailure,
        )
        assertTrue(
            UnifiedPushManager.registerEndpointWithBridge(
                httpClient = http,
                bridgeUrl = "http://insecure.example/register",
                did = "did:plc:abcdefghijklmnopqrstuvwx",
                endpointUrl = "https://ntfy.sh/up123456?up=1",
            ).isFailure,
        )
    }

    @Test
    fun `registerEndpointWithBridge fails cleanly on HTTP 4xx and 5xx bridge responses`() = runTest {
        val errorStatuses = listOf(
            HttpStatusCode.BadRequest,
            HttpStatusCode.Forbidden,
            HttpStatusCode.InternalServerError,
            HttpStatusCode.ServiceUnavailable,
        )

        for (status in errorStatuses) {
            val engine = MockEngine {
                respond(
                    content = """{"error":"bridge_rejected_${status.value}"}""",
                    status = status,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
            val http = createAtProtoHttpClient(engine)
            val result = UnifiedPushManager.registerEndpointWithBridge(
                httpClient = http,
                bridgeUrl = "https://bridge.example.org/register",
                did = "did:plc:abcdefghijklmnopqrstuvwx",
                endpointUrl = "https://ntfy.sh/up123456?up=1",
            )
            assertTrue("Expected failure for HTTP ${status.value}", result.isFailure)
            assertNotNull("Expected exception for HTTP ${status.value}", result.exceptionOrNull())
        }
    }
}
