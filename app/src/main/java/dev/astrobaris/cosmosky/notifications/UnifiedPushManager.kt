package dev.astrobaris.cosmosky.notifications

import android.content.Context
import android.content.pm.PackageManager
import dev.astrobaris.cosmosky.data.sanitizeHttpsUrl
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.unifiedpush.android.connector.UnifiedPush

data class UnifiedPushDistributorInfo(
    val packageName: String,
    val label: String,
)

/**
 * Privacy-first UnifiedPush coordinator for CosmoSky.
 *
 * Architecture:
 *   ATProto -> optional/self-hostable CosmoSky notification bridge -> UnifiedPush distributor -> CosmoSky
 *
 * Security & privacy invariants:
 * - Never sends OAuth access tokens, refresh tokens, DPoP keys, or private credentials to any
 *   UnifiedPush distributor or external bridge.
 * - Accepts only HTTPS endpoint and bridge URLs.
 * - Incoming UnifiedPush wakeups trigger an immediate expedited PDS poll via [NotificationWorker]
 *   over the user's own hardware-backed DPoP OAuth session; periodic WorkManager polling stays
 *   active as fallback.
 */
object UnifiedPushManager {
    const val INSTANCE_DEFAULT = "cosmosky_default"

    fun getInstalledDistributors(context: Context): List<UnifiedPushDistributorInfo> {
        val pm = context.packageManager
        val packages = runCatching { UnifiedPush.getDistributors(context) }.getOrDefault(emptyList())
        return packages.distinct().map { pkg ->
            val appLabel = runCatching {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo).toString()
            }.getOrDefault(pkg)
            UnifiedPushDistributorInfo(packageName = pkg, label = appLabel)
        }
    }

    fun getSavedDistributor(context: Context): String? =
        runCatching { UnifiedPush.getSavedDistributor(context) }.getOrNull()

    fun enableWithDistributor(context: Context, distributorPackage: String) {
        val appCtx = context.applicationContext
        UnifiedPush.saveDistributor(appCtx, distributorPackage)
        UnifiedPush.register(appCtx, instance = INSTANCE_DEFAULT)
    }

    fun disable(context: Context) {
        val appCtx = context.applicationContext
        runCatching { UnifiedPush.unregister(appCtx, instance = INSTANCE_DEFAULT) }
        runCatching { UnifiedPush.removeDistributor(appCtx) }
    }

    /**
     * Builds the minimal, credential-free registration payload for an optional self-hosted
     * ATProto -> UnifiedPush bridge (`did` + `endpoint` only; never tokens or DPoP material).
     */
    fun buildBridgeRegistrationPayload(did: String, endpointUrl: String) = buildJsonObject {
        put("did", did)
        put("endpoint", endpointUrl)
        put("client", "cosmosky")
    }

    /**
     * Validates that a user-configured bridge URL is a strict HTTPS URL without embedded credentials.
     */
    fun validateHttpsBridgeUrl(rawUrl: String): String? {
        val trimmed = sanitizeHttpsUrl(rawUrl) ?: return null
        val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.host.isNullOrBlank() || !uri.userInfo.isNullOrBlank()) return null
        return trimmed
    }

    /**
     * Optionally registers the device's UnifiedPush endpoint with a user-supplied HTTPS bridge.
     * Never transmits OAuth tokens, refresh tokens, passwords, or DPoP proofs.
     */
    suspend fun registerEndpointWithBridge(
        httpClient: HttpClient,
        bridgeUrl: String,
        did: String,
        endpointUrl: String,
    ): Result<Unit> {
        val validBridge = validateHttpsBridgeUrl(bridgeUrl)
            ?: return Result.failure(IllegalArgumentException("Bridge URL must be a valid HTTPS URL."))
        val validEndpoint = validateHttpsBridgeUrl(endpointUrl)
            ?: return Result.failure(IllegalArgumentException("UnifiedPush endpoint must be a valid HTTPS URL."))
        if (!did.startsWith("did:")) {
            return Result.failure(IllegalArgumentException("Valid ATProto DID required."))
        }
        return runCatching {
            val payload = buildBridgeRegistrationPayload(did = did, endpointUrl = validEndpoint)
            httpClient.post(validBridge) {
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
            Unit
        }
    }
}
