package dev.astrobaris.cosmosky.notifications

import dev.astrobaris.cosmosky.data.AtProtoApi
import dev.astrobaris.cosmosky.data.NotificationCursor
import dev.astrobaris.cosmosky.data.NotificationItem
import dev.astrobaris.cosmosky.data.PostView
import dev.astrobaris.cosmosky.data.SessionStore
import dev.astrobaris.cosmosky.oauth.CosmoSkyCapability
import dev.astrobaris.cosmosky.oauth.OAuthSessionExpiredException
import kotlinx.coroutines.CancellationException

sealed interface PollOutcome {
    data object SignedOut : PollOutcome
    data object Initialized : PollOutcome
    data object PermissionDenied : PollOutcome
    data class Delivered(val count: Int) : PollOutcome
}

/**
 * Pure Kotlin notification polling, batch subject-post enrichment, and cursor deduplication engine.
 *
 * Guarantees:
 * - Never alerts on already-read notifications (`isRead == true`).
 * - Seeds an initialized cursor on first poll even for empty accounts so the first real notification is never lost.
 * - Uses `lastSeenIndexedAt` + bounded `seenUris` so deleting/unliking the newest item never triggers a 50-item flood.
 * - Resolves like/repost subject post previews in a single batched `app.bsky.feed.getPosts` call (zero N+1 requests).
 * - Advances cursor only after notification permission is verified and delivery succeeds.
 */
class NotificationPoller(
    private val api: AtProtoApi,
    private val sessionStore: SessionStore,
) {
    suspend fun poll(
        canPostNotifications: () -> Boolean,
        deliver: (List<NotificationItem>) -> Unit,
    ): PollOutcome {
        val session = sessionStore.getSession() ?: return PollOutcome.SignedOut
        if (!session.hasCapability(CosmoSkyCapability.NOTIFICATIONS)) {
            return PollOutcome.PermissionDenied
        }
        val items = api.notifications().notifications
        val cursor = sessionStore.getNotificationCursor()

        val updatedCursor = computeNextCursor(cursor, items)

        if (!cursor.initialized) {
            sessionStore.saveNotificationCursor(session.did, updatedCursor)
            return PollOutcome.Initialized
        }

        val fresh = filterFreshNotifications(items, cursor)
        if (fresh.isEmpty()) {
            if (updatedCursor != cursor) {
                sessionStore.saveNotificationCursor(session.did, updatedCursor)
            }
            return PollOutcome.Delivered(0)
        }

        if (!canPostNotifications()) {
            return PollOutcome.PermissionDenied
        }

        deliver(fresh.asReversed())
        sessionStore.saveNotificationCursor(session.did, updatedCursor)
        return PollOutcome.Delivered(fresh.size)
    }

    suspend fun pollFormatted(
        canPostNotifications: () -> Boolean,
        deliver: suspend (List<FormattedNotification>) -> Unit,
    ): PollOutcome {
        val session = sessionStore.getSession() ?: return PollOutcome.SignedOut
        if (!session.hasCapability(CosmoSkyCapability.NOTIFICATIONS)) {
            return PollOutcome.PermissionDenied
        }
        val items = api.notifications().notifications
        val cursor = sessionStore.getNotificationCursor()

        val updatedCursor = computeNextCursor(cursor, items)

        if (!cursor.initialized) {
            sessionStore.saveNotificationCursor(session.did, updatedCursor)
            return PollOutcome.Initialized
        }

        val fresh = filterFreshNotifications(items, cursor)
        if (fresh.isEmpty()) {
            if (updatedCursor != cursor) {
                sessionStore.saveNotificationCursor(session.did, updatedCursor)
            }
            return PollOutcome.Delivered(0)
        }

        if (!canPostNotifications()) {
            return PollOutcome.PermissionDenied
        }

        val subjectUris = fresh
            .mapNotNull { it.subjectPostUriForLookup() }
            .distinct()
            .take(MAX_SUBJECT_POSTS_PER_POLL)

        val subjectPosts: Map<String, PostView> = if (subjectUris.isNotEmpty()) {
            try {
                api.getPosts(subjectUris).associateBy { it.uri }
            } catch (e: CancellationException) {
                throw e
            } catch (e: OAuthSessionExpiredException) {
                throw e
            } catch (_: Exception) {
                // Best-effort subject preview enrichment: still deliver notifications cleanly.
                emptyMap()
            }
        } else {
            emptyMap()
        }

        val formatted = fresh.asReversed().map { item ->
            NotificationFormatter.format(item, subjectPosts)
        }

        deliver(formatted)
        sessionStore.saveNotificationCursor(session.did, updatedCursor)
        return PollOutcome.Delivered(formatted.size)
    }

    companion object {
        private const val MAX_SEEN_URIS = 100
        private const val MAX_SUBJECT_POSTS_PER_POLL = 25

        fun filterFreshNotifications(
            items: List<NotificationItem>,
            cursor: NotificationCursor,
        ): List<NotificationItem> {
            val seenSet = cursor.seenUris.toHashSet()
            val lastSeenTs = cursor.lastSeenIndexedAt
            return items.filter { item ->
                !item.isRead &&
                    item.uri !in seenSet &&
                    (lastSeenTs == null || item.indexedAt >= lastSeenTs)
            }
        }

        fun computeNextCursor(previous: NotificationCursor, items: List<NotificationItem>): NotificationCursor {
            val newestTs = listOfNotNull(
                previous.lastSeenIndexedAt,
                items.maxOfOrNull { it.indexedAt },
            ).maxOrNull()

            val mergedUris = LinkedHashSet<String>(MAX_SEEN_URIS)
            for (item in items) {
                mergedUris.add(item.uri)
                if (mergedUris.size >= MAX_SEEN_URIS) break
            }
            if (mergedUris.size < MAX_SEEN_URIS) {
                for (uri in previous.seenUris) {
                    mergedUris.add(uri)
                    if (mergedUris.size >= MAX_SEEN_URIS) break
                }
            }

            return NotificationCursor(
                initialized = true,
                lastSeenIndexedAt = newestTs,
                seenUris = mergedUris.toList(),
            )
        }

        fun formatTitle(item: NotificationItem): String = NotificationFormatter.formatTitle(item)
    }
}
