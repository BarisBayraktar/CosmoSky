package dev.astrobaris.cosmosky.notifications

import dev.astrobaris.cosmosky.data.NotificationItem
import dev.astrobaris.cosmosky.data.PostView
import dev.astrobaris.cosmosky.data.isPostAtUri

sealed interface NotificationDeepLink {
    data class OpenThread(val postUri: String) : NotificationDeepLink
    data class OpenProfile(val actorDid: String) : NotificationDeepLink
    data object OpenNotifications : NotificationDeepLink
}

data class FormattedNotification(
    val notificationKey: String,
    val title: String,
    val contentText: String?,
    val bigText: String?,
    val useBigText: Boolean,
    val inboxLine: String,
    val avatarUrl: String?,
    val deepLink: NotificationDeepLink,
    val indexedAt: String,
    val reason: String,
)

data class FormattedGroupSummary(
    val title: String,
    val summaryText: String,
    val inboxLines: List<String>,
)

/**
 * Pure Kotlin formatter converting ATProto notification records and optional resolved subject posts
 * into accurate, sanitized human-readable titles, previews, BigText payloads, group summaries,
 * and deep-link targets.
 */
object NotificationFormatter {
    private const val MAX_TITLE_LENGTH = 120
    private const val MAX_PREVIEW_LENGTH = 140
    private const val MAX_BIG_TEXT_LENGTH = 600
    private const val BIG_TEXT_THRESHOLD = 48
    private const val MAX_INBOX_LINES = 5

    // Strip ASCII control chars (except \n) and Unicode BiDi override/isolate controls to prevent spoofing.
    private val UNSAFE_CONTROL_REGEX = Regex("[\\u0000-\\u0009\\u000B-\\u001F\\u007F-\\u009F\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
    private val MULTI_SPACE_REGEX = Regex("[ \\t]+")
    private val MULTI_NEWLINE_REGEX = Regex("\\n{3,}")

    fun formatTitle(item: NotificationItem): String {
        val actor = sanitizeSingleLine(item.author.label).ifEmpty { "@${sanitizeSingleLine(item.author.handle)}" }
        val rawTitle = when (item.reason) {
            "like" -> "$actor liked your post"
            "like-via-repost" -> "$actor liked your repost"
            "repost" -> "$actor reposted your post"
            "repost-via-repost" -> "$actor reposted your repost"
            "reply" -> "$actor replied to you"
            "mention" -> "$actor mentioned you"
            "quote" -> "$actor quoted your post"
            "follow" -> "$actor followed you"
            "starterpack-joined" -> "$actor joined via your starter pack"
            "subscribed-post" -> "New post from $actor"
            "verified" -> "$actor verified your account"
            "unverified" -> "$actor removed verification"
            else -> "$actor interacted with you"
        }
        return truncate(rawTitle, MAX_TITLE_LENGTH)
    }

    fun formatInAppActionText(reason: String): String = when (reason) {
        "like" -> "liked your post"
        "like-via-repost" -> "liked your repost"
        "repost" -> "reposted your post"
        "repost-via-repost" -> "reposted your repost"
        "reply" -> "replied to you"
        "mention" -> "mentioned you"
        "quote" -> "quoted your post"
        "follow" -> "followed you"
        "starterpack-joined" -> "joined via your starter pack"
        "subscribed-post" -> "published a new post"
        "verified" -> "verified your account"
        "unverified" -> "removed verification"
        else -> "interacted with you"
    }

    fun format(
        item: NotificationItem,
        subjectPosts: Map<String, PostView> = emptyMap(),
    ): FormattedNotification {
        val title = formatTitle(item)
        val rawBody = extractBodyText(item, subjectPosts)
        val sanitizedFull = rawBody?.let { sanitizeMultiline(it) }?.takeIf { it.isNotEmpty() }
        val bigText = sanitizedFull?.let { truncate(it, MAX_BIG_TEXT_LENGTH) }
        val contentText = sanitizedFull?.let { truncate(collapseNewlines(it), MAX_PREVIEW_LENGTH) }
        val useBigText = bigText != null && (bigText.length > BIG_TEXT_THRESHOLD || '\n' in bigText)

        val inboxLine = if (!contentText.isNullOrEmpty()) {
            truncate("$title: $contentText", MAX_PREVIEW_LENGTH)
        } else {
            title
        }

        return FormattedNotification(
            notificationKey = item.uri,
            title = title,
            contentText = contentText,
            bigText = bigText,
            useBigText = useBigText,
            inboxLine = inboxLine,
            avatarUrl = item.author.safeAvatarUrl,
            deepLink = resolveDeepLink(item),
            indexedAt = item.indexedAt,
            reason = item.reason,
        )
    }

    fun formatGroupSummary(
        items: List<FormattedNotification>,
        totalCount: Int = items.size,
    ): FormattedGroupSummary {
        val count = totalCount.coerceAtLeast(items.size)
        val summaryText = if (count == 1) "1 new notification" else "$count new notifications"
        val lines = items.takeLast(MAX_INBOX_LINES).asReversed().map { it.inboxLine }
        return FormattedGroupSummary(
            title = "CosmoSky",
            summaryText = summaryText,
            inboxLines = lines,
        )
    }

    fun resolveDeepLink(item: NotificationItem): NotificationDeepLink {
        return when (item.reason) {
            "reply", "mention", "quote", "subscribed-post" -> {
                if (isPostAtUri(item.uri)) {
                    NotificationDeepLink.OpenThread(item.uri)
                } else {
                    NotificationDeepLink.OpenNotifications
                }
            }
            "like", "repost", "like-via-repost", "repost-via-repost" -> {
                val targetPost = item.subjectPostUriForLookup()
                if (targetPost != null) {
                    NotificationDeepLink.OpenThread(targetPost)
                } else {
                    NotificationDeepLink.OpenNotifications
                }
            }
            "follow", "starterpack-joined", "verified", "unverified" -> {
                if (item.author.did.startsWith("did:")) {
                    NotificationDeepLink.OpenProfile(item.author.did)
                } else {
                    NotificationDeepLink.OpenNotifications
                }
            }
            else -> {
                val postUri = item.navigablePostUri()
                if (postUri != null) {
                    NotificationDeepLink.OpenThread(postUri)
                } else {
                    NotificationDeepLink.OpenNotifications
                }
            }
        }
    }

    private fun extractBodyText(
        item: NotificationItem,
        subjectPosts: Map<String, PostView>,
    ): String? {
        return when (item.reason) {
            "reply", "mention", "quote", "subscribed-post" -> {
                item.recordPostText() ?: item.recordMediaFallback()
            }
            "like", "repost", "like-via-repost", "repost-via-repost" -> {
                val subjectUri = item.subjectPostUriForLookup()
                val subjectPost = subjectUri?.let { subjectPosts[it] }
                subjectPost?.record?.text?.trim()?.takeIf { it.isNotEmpty() }
                    ?: subjectPost?.let { postMediaSummary(it) }
            }
            "follow", "starterpack-joined", "verified", "unverified" -> null
            else -> {
                item.recordPostText()
                    ?: item.subjectPostUriForLookup()?.let { subjectPosts[it]?.record?.text?.trim()?.takeIf { t -> t.isNotEmpty() } }
                    ?: item.recordMediaFallback()
            }
        }
    }

    private fun postMediaSummary(post: PostView): String? {
        return when (post.parsedEmbed) {
            is dev.astrobaris.cosmosky.data.PostEmbed.Images -> "[Image post]"
            is dev.astrobaris.cosmosky.data.PostEmbed.Video -> "[Video post]"
            is dev.astrobaris.cosmosky.data.PostEmbed.External -> {
                val ext = post.parsedEmbed as? dev.astrobaris.cosmosky.data.PostEmbed.External
                ext?.title?.trim()?.takeIf { it.isNotEmpty() } ?: "[Link post]"
            }
            is dev.astrobaris.cosmosky.data.PostEmbed.Record -> "[Quoted post]"
            is dev.astrobaris.cosmosky.data.PostEmbed.RecordWithMedia -> "[Media post]"
            null -> null
        }
    }

    internal fun sanitizeSingleLine(input: String): String {
        val cleaned = UNSAFE_CONTROL_REGEX.replace(input, "")
            .replace('\r', ' ')
            .replace('\n', ' ')
        return MULTI_SPACE_REGEX.replace(cleaned, " ").trim()
    }

    internal fun sanitizeMultiline(input: String): String {
        val normalized = input.replace("\r\n", "\n").replace('\r', '\n')
        val stripped = UNSAFE_CONTROL_REGEX.replace(normalized, "")
        val linesCollapsed = stripped.lines().joinToString("\n") { line ->
            MULTI_SPACE_REGEX.replace(line, " ").trim()
        }
        return MULTI_NEWLINE_REGEX.replace(linesCollapsed, "\n\n").trim()
    }

    private fun collapseNewlines(input: String): String =
        MULTI_SPACE_REGEX.replace(input.replace('\n', ' '), " ").trim()

    private fun truncate(text: String, maxLen: Int): String {
        if (text.length <= maxLen) return text
        return text.take(maxLen - 1).trimEnd() + "…"
    }
}
