package dev.astrobaris.cosmosky.notifications

import dev.astrobaris.cosmosky.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/**
 * Receives UnifiedPush distributor events (endpoint registration, wakeups, failures, unregistration).
 *
 * On any incoming push wakeup, immediately schedules an expedited [NotificationWorker] poll
 * against the user's PDS over their hardware-backed DPoP OAuth session — so no sensitive
 * notification content or credentials ever need to pass through a third-party push server.
 */
class CosmoSkyUnifiedPushService : PushService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val appCtx = applicationContext
        val container = AppContainer.get(appCtx)
        val validatedEndpoint = UnifiedPushManager.validateHttpsBridgeUrl(endpoint.url)
        val distributor = UnifiedPushManager.getSavedDistributor(appCtx)

        serviceScope.launch {
            if (validatedEndpoint == null) {
                container.localCache.updateUnifiedPushState {
                    it.copy(
                        enabled = false,
                        endpointUrl = null,
                        statusMessage = "Rejected non-HTTPS distributor endpoint.",
                    )
                }
                return@launch
            }

            container.localCache.updateUnifiedPushState {
                it.copy(
                    enabled = true,
                    distributorPackage = distributor ?: it.distributorPackage,
                    endpointUrl = validatedEndpoint,
                    statusMessage = "Connected",
                )
            }

            // If user configured an optional HTTPS bridge URL, sync {did, endpoint} without any tokens.
            val currentState = container.localCache.getUnifiedPushState()
            val session = container.sessionStore.getSession()
            if (currentState.bridgeUrl.isNotBlank() && session != null) {
                val res = UnifiedPushManager.registerEndpointWithBridge(
                    httpClient = container.httpClient,
                    bridgeUrl = currentState.bridgeUrl,
                    did = session.did,
                    endpointUrl = validatedEndpoint,
                )
                container.localCache.updateUnifiedPushState {
                    it.copy(
                        statusMessage = if (res.isSuccess) {
                            "Connected · Synced with bridge"
                        } else {
                            "Connected · Bridge sync failed (${res.exceptionOrNull()?.message ?: "network error"})"
                        },
                    )
                }
            }
        }
    }

    override fun onMessage(message: PushMessage, instance: String) {
        val appCtx = applicationContext
        val container = AppContainer.get(appCtx)
        val nowMs = System.currentTimeMillis()
        serviceScope.launch {
            container.localCache.updateUnifiedPushState {
                it.copy(lastWakeupEpochMs = nowMs)
            }
        }
        // Trigger immediate expedited PDS poll over DPoP OAuth session.
        NotificationWorker.triggerImmediatePoll(appCtx)
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        val appCtx = applicationContext
        val container = AppContainer.get(appCtx)
        serviceScope.launch {
            container.localCache.updateUnifiedPushState {
                it.copy(
                    enabled = false,
                    endpointUrl = null,
                    statusMessage = "Registration failed (${reason.name}) · Using polling fallback",
                )
            }
        }
        // Ensure periodic polling fallback remains scheduled.
        NotificationWorker.schedule(appCtx)
    }

    override fun onUnregistered(instance: String) {
        val appCtx = applicationContext
        val container = AppContainer.get(appCtx)
        serviceScope.launch {
            container.localCache.updateUnifiedPushState {
                it.copy(
                    enabled = false,
                    distributorPackage = null,
                    endpointUrl = null,
                    statusMessage = "Unregistered · Using polling fallback",
                )
            }
        }
        NotificationWorker.schedule(appCtx)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
