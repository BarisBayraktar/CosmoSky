package dev.astrobaris.cosmosky.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal val AtProtoModelJson = createAtProtoJson()

@Serializable
data class ContentLabel(
    val src: String = "",
    val uri: String = "",
    @SerialName("val")
    val value: String = "",
)

@Serializable
data class ActivitySubscription(
    val post: Boolean = false,
    val reply: Boolean = false,
) {
    val isSubscribed: Boolean
        get() = post || reply
}

@Serializable
data class ProfileAssociatedActivitySubscription(
    val allowSubscriptions: String? = null,
)

@Serializable
data class ProfileAssociated(
    val lists: Int? = null,
    val feedgens: Int? = null,
    val starterPacks: Int? = null,
    val activitySubscription: ProfileAssociatedActivitySubscription? = null,
)

@Serializable
data class ProfileViewer(
    val muted: Boolean = false,
    val blockedBy: Boolean = false,
    val blocking: String? = null,
    val following: String? = null,
    val followedBy: String? = null,
    val activitySubscription: ActivitySubscription? = null,
)

@Serializable
data class ProfileLink(
    val uri: String = "",
    val cid: String = "",
    val url: String = "",
    val title: String? = null,
    val icon: String? = null,
) {
    val safeUrl: String?
        get() = sanitizeWebUrl(url)

    val safeIconUrl: String?
        get() = sanitizeHttpsUrl(icon)

    val displayTitle: String
        get() = title?.trim()?.takeIf { it.isNotEmpty() }
            ?: safeUrl?.removePrefix("https://")?.removePrefix("http://")?.removePrefix("www.")?.substringBefore('/')
            ?: url
}

@Serializable
data class Profile(
    val did: String,
    val handle: String,
    val displayName: String? = null,
    val avatar: String? = null,
    val banner: String? = null,
    val description: String? = null,
    val followersCount: Int? = null,
    val followsCount: Int? = null,
    val postsCount: Int? = null,
    val indexedAt: String? = null,
    val pinnedPost: StrongRef? = null,
    val associated: ProfileAssociated? = null,
    val viewer: ProfileViewer? = null,
    val labels: List<ContentLabel> = emptyList(),
    val links: List<ProfileLink> = emptyList(),
) {
    val label: String
        get() = displayName?.trim()?.takeIf { it.isNotEmpty() } ?: "@$handle"

    val safeAvatarUrl: String?
        get() = sanitizeHttpsUrl(avatar)

    val safeBannerUrl: String?
        get() = sanitizeHttpsUrl(banner)
}

@Serializable
data class ByteSlice(
    val byteStart: Int,
    val byteEnd: Int,
)

@Serializable
data class FacetFeature(
    @SerialName("\$type")
    val type: String = "",
    val did: String? = null,
    val uri: String? = null,
    val tag: String? = null,
)

@Serializable
data class Facet(
    val index: ByteSlice,
    val features: List<FacetFeature> = emptyList(),
)

@Serializable
data class StrongRef(
    val uri: String,
    val cid: String,
)

@Serializable
data class PostReplyRef(
    val root: StrongRef,
    val parent: StrongRef,
)

@Serializable
data class PostRecord(
    val text: String = "",
    val createdAt: String = "",
    val facets: List<Facet> = emptyList(),
    val reply: PostReplyRef? = null,
    val langs: List<String> = emptyList(),
    val embed: JsonElement? = null,
)

@Serializable
data class PostViewer(
    val repost: String? = null,
    val like: String? = null,
    val bookmarked: Boolean = false,
    val threadMuted: Boolean = false,
    val replyDisabled: Boolean = false,
    val embeddingDisabled: Boolean = false,
    val pinned: Boolean = false,
)

@Serializable
data class AspectRatio(
    val width: Int,
    val height: Int,
) {
    val floatRatio: Float
        get() = if (width > 0 && height > 0) width.toFloat() / height.toFloat() else 1f
}

@Serializable
data class EmbedImageView(
    val thumb: String,
    val fullsize: String,
    val alt: String = "",
    val aspectRatio: AspectRatio? = null,
) {
    val safeThumbUrl: String?
        get() = sanitizeHttpsUrl(thumb)

    val safeFullsizeUrl: String?
        get() = sanitizeHttpsUrl(fullsize)
}

sealed interface QuotedRecord {
    val uri: String

    data class Post(
        override val uri: String,
        val cid: String,
        val author: Profile,
        val text: String,
        val createdAt: String,
        val indexedAt: String,
        val embeds: List<PostEmbed> = emptyList(),
    ) : QuotedRecord

    data class FeedGenerator(
        override val uri: String,
        val displayName: String,
        val creator: Profile,
        val description: String? = null,
        val avatar: String? = null,
    ) : QuotedRecord

    data class StarterPack(
        override val uri: String,
        val name: String,
        val creator: Profile,
    ) : QuotedRecord

    data class ListView(
        override val uri: String,
        val name: String,
        val creator: Profile,
        val description: String? = null,
    ) : QuotedRecord

    data class NotFound(override val uri: String) : QuotedRecord
    data class Blocked(override val uri: String) : QuotedRecord
    data class Detached(override val uri: String) : QuotedRecord
}

sealed interface PostEmbed {
    data class Images(val images: List<EmbedImageView>) : PostEmbed

    data class Video(
        val cid: String? = null,
        val playlist: String? = null,
        val thumbnail: String? = null,
        val alt: String? = null,
        val aspectRatio: AspectRatio? = null,
    ) : PostEmbed {
        val safeThumbnailUrl: String?
            get() = sanitizeHttpsUrl(thumbnail)

        val safePlaylistUrl: String?
            get() = sanitizeHttpsUrl(playlist)
    }

    data class External(
        val uri: String,
        val title: String,
        val description: String,
        val thumb: String? = null,
    ) : PostEmbed {
        val safeThumbUrl: String?
            get() = sanitizeHttpsUrl(thumb)

        val safeExternalUrl: String?
            get() = sanitizeWebUrl(uri)
    }

    data class Record(val record: QuotedRecord) : PostEmbed

    data class RecordWithMedia(
        val media: PostEmbed?,
        val record: QuotedRecord,
    ) : PostEmbed
}

@Serializable
data class PostView(
    val uri: String,
    val cid: String,
    val author: Profile,
    val record: PostRecord = PostRecord(),
    val embed: JsonObject? = null,
    val replyCount: Int = 0,
    val repostCount: Int = 0,
    val likeCount: Int = 0,
    val quoteCount: Int = 0,
    val indexedAt: String = "",
    val viewer: PostViewer? = null,
    val labels: List<ContentLabel> = emptyList(),
) {
    val parsedEmbed: PostEmbed?
        get() = parsePostEmbed(embed)

    val rkey: String
        get() = uri.substringAfterLast('/')

    val effectiveTimestamp: String
        get() = record.createdAt.takeIf { it.isNotBlank() } ?: indexedAt

    val shareUrl: String
        get() = "https://bsky.app/profile/${author.handle}/post/$rkey"

    fun visibleWarningLabels(): List<String> {
        val warnValues = mapOf(
            "porn" to "Adult Content",
            "sexual" to "Sexually Suggestive",
            "nudity" to "Nudity",
            "nsfw" to "Sensitive Content",
            "graphic-media" to "Graphic Media",
            "gore" to "Graphic Media",
            "spoiler" to "Spoiler",
        )
        return labels.mapNotNull { warnValues[it.value.lowercase()] }.distinct()
    }
}

@Serializable
data class FeedReplyRef(
    val root: JsonObject? = null,
    val parent: JsonObject? = null,
    val grandparentAuthor: Profile? = null,
) {
    val parentPost: PostView?
        get() = parseReplyPostView(parent)

    val rootPost: PostView?
        get() = parseReplyPostView(root)
}

@Serializable
data class FeedReason(
    @SerialName("\$type")
    val type: String = "",
    val by: Profile? = null,
    val indexedAt: String? = null,
) {
    val isRepost: Boolean
        get() = type == "app.bsky.feed.defs#reasonRepost" && by != null

    val isPin: Boolean
        get() = type == "app.bsky.feed.defs#reasonPin"
}

@Serializable
data class FeedItem(
    val post: PostView,
    val reply: FeedReplyRef? = null,
    val reason: FeedReason? = null,
    val feedContext: String? = null,
) {
    val stableKey: String
        get() = buildString {
            append(post.uri)
            if (reason?.isRepost == true) {
                append("|repost:")
                append(reason.by?.did.orEmpty())
                append('@')
                append(reason.indexedAt.orEmpty())
            } else if (reason?.isPin == true) {
                append("|pin")
            }
        }
}

@Serializable
data class Timeline(
    val feed: List<FeedItem> = emptyList(),
    val cursor: String? = null,
)

@Serializable
data class NotificationItem(
    val uri: String,
    val cid: String,
    val author: Profile,
    val reason: String,
    val reasonSubject: String? = null,
    val record: JsonObject? = null,
    val isRead: Boolean = false,
    val indexedAt: String,
    val labels: List<ContentLabel> = emptyList(),
) {
    fun recordPostText(): String? {
        val raw = record?.get("text")?.let { it as? JsonPrimitive }?.contentOrNull
        return raw?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun recordMediaFallback(): String? {
        val embedObj = record?.get("embed") as? JsonObject ?: return null
        val type = embedObj["\$type"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
        return when {
            type.contains("embed.images") -> "[Image]"
            type.contains("embed.video") -> "[Video]"
            type.contains("embed.external") -> {
                val title = (embedObj["external"] as? JsonObject)
                    ?.get("title")?.let { it as? JsonPrimitive }?.contentOrNull?.trim()
                if (!title.isNullOrEmpty()) title else "[Link]"
            }
            type.contains("embed.recordWithMedia") -> "[Media & quoted post]"
            type.contains("embed.record") -> "[Quoted post]"
            else -> null
        }
    }

    fun recordSubjectUri(): String? {
        val subjectObj = record?.get("subject") as? JsonObject ?: return null
        return subjectObj["uri"]?.let { it as? JsonPrimitive }?.contentOrNull
    }

    fun recordReplyParentUri(): String? {
        val replyObj = record?.get("reply") as? JsonObject ?: return null
        val parentObj = replyObj["parent"] as? JsonObject ?: return null
        return parentObj["uri"]?.let { it as? JsonPrimitive }?.contentOrNull
    }

    /**
     * Resolves the post AT-URI that this notification references for subject post preview
     * (used by like, repost, like-via-repost, repost-via-repost).
     */
    fun subjectPostUriForLookup(): String? {
        val candidates = when (reason) {
            "like", "repost" -> listOf(reasonSubject, recordSubjectUri())
            "like-via-repost", "repost-via-repost" -> listOf(recordSubjectUri(), reasonSubject)
            else -> emptyList()
        }
        return candidates.firstOrNull { isPostAtUri(it) }
    }

    /**
     * Resolves the post AT-URI to open when tapping this notification, if applicable.
     */
    fun navigablePostUri(): String? = when (reason) {
        "reply", "mention", "quote", "subscribed-post" -> uri.takeIf { isPostAtUri(it) }
        "like", "repost", "like-via-repost", "repost-via-repost" -> subjectPostUriForLookup()
        else -> uri.takeIf { isPostAtUri(it) } ?: reasonSubject?.takeIf { isPostAtUri(it) }
    }
}

@Serializable
data class NotificationPage(
    val notifications: List<NotificationItem> = emptyList(),
    val cursor: String? = null,
    val seenAt: String? = null,
)

@Serializable
data class UnreadCountResponse(
    val count: Int = 0,
)

@Serializable
data class GetPostsResponse(
    val posts: List<PostView> = emptyList(),
)

@Serializable
data class GetPostThreadResponse(
    val thread: JsonObject,
)

sealed interface ThreadNode {
    data class Post(
        val post: PostView,
        val parent: ThreadNode? = null,
        val replies: List<ThreadNode> = emptyList(),
    ) : ThreadNode

    data class NotFound(val uri: String) : ThreadNode
    data class Blocked(val uri: String) : ThreadNode
}

@Serializable
data class SearchPostsResponse(
    val posts: List<PostView> = emptyList(),
    val cursor: String? = null,
    val hitsTotal: Int? = null,
)

@Serializable
data class SearchActorsResponse(
    val actors: List<Profile> = emptyList(),
    val cursor: String? = null,
)

@Serializable
data class PreferencesResponse(
    val preferences: List<JsonObject> = emptyList(),
)

@Serializable
data class FeedGeneratorView(
    val uri: String,
    val cid: String = "",
    val did: String = "",
    val creator: Profile? = null,
    val displayName: String,
    val description: String? = null,
    val avatar: String? = null,
    val likeCount: Int? = null,
)

@Serializable
data class GetFeedGeneratorsResponse(
    val feeds: List<FeedGeneratorView> = emptyList(),
)

@Serializable
data class GraphListView(
    val uri: String,
    val cid: String = "",
    val name: String,
    val purpose: String = "",
    val description: String? = null,
    val avatar: String? = null,
    val creator: Profile? = null,
)

@Serializable
data class GetListResponse(
    val list: GraphListView,
)

@Serializable
data class TrendingTopic(
    val topic: String,
    val displayName: String? = null,
    val description: String? = null,
    val link: String = "",
) {
    val label: String
        get() = displayName?.trim()?.takeIf { it.isNotEmpty() } ?: topic
}

@Serializable
data class GetTrendingTopicsResponse(
    val topics: List<TrendingTopic> = emptyList(),
    val suggested: List<TrendingTopic> = emptyList(),
)

@Serializable
data class GetPopularFeedGeneratorsResponse(
    val feeds: List<FeedGeneratorView> = emptyList(),
    val cursor: String? = null,
)

@Serializable
data class GetSuggestionsResponse(
    val actors: List<Profile> = emptyList(),
    val cursor: String? = null,
)

@Serializable
data class GetRecordResponse(
    val uri: String,
    val cid: String? = null,
    val value: JsonObject,
)

data class SavedFeedEntry(
    val type: String, // "timeline" or "feed"
    val value: String, // "following" or "at://..."
    val pinned: Boolean,
)

data class ProfileLinkItem(
    val label: String,
    val url: String,
)

@Serializable
data class CreateRecordResponse(
    val uri: String,
    val cid: String,
)

@Serializable
data class UploadBlobResponse(
    val blob: JsonObject,
)

// --- Bluesky Chat (Direct Messages, gated by chat.bsky.authFullChatClient) ---

@Serializable
data class ChatMessageView(
    val id: String = "",
    val rev: String = "",
    val text: String = "",
    val sender: ChatSender = ChatSender(),
    val sentAt: String = "",
)

@Serializable
data class ChatSender(
    val did: String = "",
)

@Serializable
data class ConvoView(
    val id: String,
    val rev: String = "",
    val members: List<Profile> = emptyList(),
    val lastMessage: JsonObject? = null,
    val muted: Boolean = false,
    val unreadCount: Int = 0,
) {
    fun lastMessageText(): String? {
        val text = lastMessage?.get("text")?.let { it as? JsonPrimitive }?.contentOrNull?.trim()
        return text?.takeIf { it.isNotEmpty() }
    }

    fun lastMessageSentAt(): String? =
        lastMessage?.get("sentAt")?.let { it as? JsonPrimitive }?.contentOrNull

    fun otherMember(myDid: String): Profile? =
        members.firstOrNull { it.did != myDid } ?: members.firstOrNull()
}

@Serializable
data class ConvoListResponse(
    val convos: List<ConvoView> = emptyList(),
    val cursor: String? = null,
)

@Serializable
data class GetConvoResponse(
    val convo: ConvoView,
)

@Serializable
data class PutActivitySubscriptionResponse(
    val subject: String = "",
    val activitySubscription: ActivitySubscription? = null,
)

@Serializable
data class ConvoMessagesResponse(
    val messages: List<JsonObject> = emptyList(),
    val cursor: String? = null,
) {
    fun parsedMessages(): List<ChatMessageView> = messages.mapNotNull { obj ->
        val type = obj["\$type"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
        if (type == "chat.bsky.convo.defs#deletedMessageView") return@mapNotNull null
        runCatching { AtProtoModelJson.decodeFromJsonElement<ChatMessageView>(obj) }.getOrNull()
    }
}

// --- Parsing & validation helpers ---

fun isPostAtUri(uri: String?): Boolean {
    if (uri.isNullOrBlank()) return false
    if (!uri.startsWith("at://")) return false
    val parts = uri.removePrefix("at://").split('/')
    return parts.size == 3 && parts[0].isNotBlank() && parts[1] == "app.bsky.feed.post" && parts[2].isNotBlank()
}

fun isValidAtUri(uri: String?): Boolean {
    if (uri.isNullOrBlank()) return false
    if (!uri.startsWith("at://")) return false
    val parts = uri.removePrefix("at://").split('/')
    return parts.size == 3 && parts.all { it.isNotBlank() }
}

fun sanitizeHttpsUrl(url: String?): String? {
    val trimmed = url?.trim() ?: return null
    if (trimmed.isEmpty()) return null
    return if (trimmed.startsWith("https://", ignoreCase = true)) trimmed else null
}

fun sanitizeWebUrl(url: String?): String? {
    val trimmed = url?.trim() ?: return null
    if (trimmed.isEmpty()) return null
    return if (trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
        trimmed
    } else {
        null
    }
}

private fun parseReplyPostView(obj: JsonObject?): PostView? {
    if (obj == null) return null
    val type = obj["\$type"]?.let { it as? JsonPrimitive }?.contentOrNull
    if (type != null && type != "app.bsky.feed.defs#postView") return null
    return runCatching { AtProtoModelJson.decodeFromJsonElement<PostView>(obj) }.getOrNull()
}

fun parseThreadNode(obj: JsonObject?): ThreadNode? {
    if (obj == null) return null
    val type = obj["\$type"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
    val uri = obj["uri"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
    return when (type) {
        "app.bsky.feed.defs#notFoundPost" -> ThreadNode.NotFound(uri)
        "app.bsky.feed.defs#blockedPost" -> ThreadNode.Blocked(uri)
        else -> {
            val postObj = obj["post"] as? JsonObject ?: return null
            val post = runCatching { AtProtoModelJson.decodeFromJsonElement<PostView>(postObj) }.getOrNull() ?: return null
            val parent = parseThreadNode(obj["parent"] as? JsonObject)
            val replies = (obj["replies"] as? JsonArray)?.mapNotNull { el ->
                parseThreadNode(el as? JsonObject)
            }.orEmpty()
            ThreadNode.Post(post = post, parent = parent, replies = replies)
        }
    }
}

fun parsePostEmbed(obj: JsonObject?): PostEmbed? {
    if (obj == null) return null
    val type = obj["\$type"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
    return when (type) {
        "app.bsky.embed.images#view" -> {
            val images = (obj["images"] as? JsonArray)?.mapNotNull { el ->
                runCatching { AtProtoModelJson.decodeFromJsonElement<EmbedImageView>(el) }.getOrNull()
            }.orEmpty()
            if (images.isEmpty()) null else PostEmbed.Images(images)
        }

        "app.bsky.embed.video#view" -> {
            val aspect = (obj["aspectRatio"] as? JsonObject)?.let { ar ->
                val w = ar["width"]?.jsonPrimitive?.intOrNull
                val h = ar["height"]?.jsonPrimitive?.intOrNull
                if (w != null && h != null && w > 0 && h > 0) AspectRatio(w, h) else null
            }
            PostEmbed.Video(
                cid = obj["cid"]?.let { it as? JsonPrimitive }?.contentOrNull,
                playlist = obj["playlist"]?.let { it as? JsonPrimitive }?.contentOrNull,
                thumbnail = obj["thumbnail"]?.let { it as? JsonPrimitive }?.contentOrNull,
                alt = obj["alt"]?.let { it as? JsonPrimitive }?.contentOrNull,
                aspectRatio = aspect,
            )
        }

        "app.bsky.embed.external#view" -> {
            val ext = obj["external"] as? JsonObject ?: return null
            val uri = ext["uri"]?.let { it as? JsonPrimitive }?.contentOrNull ?: return null
            PostEmbed.External(
                uri = uri,
                title = ext["title"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty(),
                description = ext["description"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty(),
                thumb = ext["thumb"]?.let { it as? JsonPrimitive }?.contentOrNull,
            )
        }

        "app.bsky.embed.record#view" -> {
            val recordObj = obj["record"] as? JsonObject ?: return null
            val quoted = parseQuotedRecord(recordObj) ?: return null
            PostEmbed.Record(quoted)
        }

        "app.bsky.embed.recordWithMedia#view" -> {
            val media = parsePostEmbed(obj["media"] as? JsonObject)
            val recordContainer = obj["record"] as? JsonObject
            val innerRecordObj = (recordContainer?.get("record") as? JsonObject) ?: recordContainer
            val quoted = innerRecordObj?.let { parseQuotedRecord(it) }
            if (quoted != null) {
                PostEmbed.RecordWithMedia(media = media, record = quoted)
            } else {
                media
            }
        }

        else -> null
    }
}

private fun parseQuotedRecord(obj: JsonObject): QuotedRecord? {
    val type = obj["\$type"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
    val uri = obj["uri"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
    return when (type) {
        "app.bsky.embed.record#viewRecord" -> {
            val cid = obj["cid"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
            val authorObj = obj["author"] as? JsonObject ?: return null
            val author = runCatching { AtProtoModelJson.decodeFromJsonElement<Profile>(authorObj) }.getOrNull() ?: return null
            val valueObj = obj["value"] as? JsonObject
            val text = valueObj?.get("text")?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
            val createdAt = valueObj?.get("createdAt")?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
            val indexedAt = obj["indexedAt"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
            val nestedEmbeds = (obj["embeds"] as? JsonArray)?.mapNotNull { el ->
                parsePostEmbed(el as? JsonObject)
            }.orEmpty()
            QuotedRecord.Post(
                uri = uri,
                cid = cid,
                author = author,
                text = text,
                createdAt = createdAt,
                indexedAt = indexedAt,
                embeds = nestedEmbeds,
            )
        }

        "app.bsky.embed.record#viewNotFound" -> QuotedRecord.NotFound(uri)
        "app.bsky.embed.record#viewBlocked" -> QuotedRecord.Blocked(uri)
        "app.bsky.embed.record#viewDetached" -> QuotedRecord.Detached(uri)

        "app.bsky.feed.defs#generatorView" -> {
            val creatorObj = obj["creator"] as? JsonObject ?: return null
            val creator = runCatching { AtProtoModelJson.decodeFromJsonElement<Profile>(creatorObj) }.getOrNull() ?: return null
            val name = obj["displayName"]?.let { it as? JsonPrimitive }?.contentOrNull ?: "Custom Feed"
            QuotedRecord.FeedGenerator(
                uri = uri,
                displayName = name,
                creator = creator,
                description = obj["description"]?.let { it as? JsonPrimitive }?.contentOrNull,
                avatar = obj["avatar"]?.let { it as? JsonPrimitive }?.contentOrNull,
            )
        }

        "app.bsky.graph.defs#starterPackViewBasic" -> {
            val creatorObj = obj["creator"] as? JsonObject ?: return null
            val creator = runCatching { AtProtoModelJson.decodeFromJsonElement<Profile>(creatorObj) }.getOrNull() ?: return null
            val recordObj = obj["record"] as? JsonObject
            val name = recordObj?.get("name")?.let { it as? JsonPrimitive }?.contentOrNull ?: "Starter Pack"
            QuotedRecord.StarterPack(uri = uri, name = name, creator = creator)
        }

        "app.bsky.graph.defs#listView" -> {
            val creatorObj = obj["creator"] as? JsonObject ?: return null
            val creator = runCatching { AtProtoModelJson.decodeFromJsonElement<Profile>(creatorObj) }.getOrNull() ?: return null
            val name = obj["name"]?.let { it as? JsonPrimitive }?.contentOrNull ?: "List"
            QuotedRecord.ListView(
                uri = uri,
                name = name,
                creator = creator,
                description = obj["description"]?.let { it as? JsonPrimitive }?.contentOrNull,
            )
        }

        else -> null
    }
}

fun extractPinnedFeedUris(preferences: List<JsonObject>): List<String> {
    return extractSavedFeedOrder(preferences)
        .filter { it.pinned && it.type == "feed" && it.value.startsWith("at://") }
        .map { it.value }
        .distinct()
}

fun extractSavedFeedOrder(preferences: List<JsonObject>): List<SavedFeedEntry> {
    val result = mutableListOf<SavedFeedEntry>()
    val seen = HashSet<String>()
    // Prefer savedFeedsPrefV2 when present (official Bluesky v2 format supporting timeline, feed, and list)
    for (pref in preferences) {
        val type = pref["\$type"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
        if (type == "app.bsky.actor.defs#savedFeedsPrefV2") {
            val items = pref["items"] as? JsonArray ?: continue
            for (el in items) {
                val itemObj = el as? JsonObject ?: continue
                val pinnedPrim = itemObj["pinned"] as? JsonPrimitive
                val pinned = pinnedPrim?.booleanOrNull == true || pinnedPrim?.contentOrNull == "true"
                val rawType = itemObj["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val value = itemObj["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val normalizedType = when {
                    rawType == "timeline" -> "timeline"
                    rawType == "list" || value.contains("/app.bsky.graph.list/") -> "list"
                    rawType == "feed" || value.contains("/app.bsky.feed.generator/") -> "feed"
                    else -> rawType
                }
                if (normalizedType.isNotEmpty() && value.isNotEmpty() && seen.add("$normalizedType:$value")) {
                    result.add(SavedFeedEntry(type = normalizedType, value = value, pinned = pinned))
                }
            }
        }
    }
    if (result.isNotEmpty()) return result

    // Fallback to v1 savedFeedsPref if v2 is absent
    for (pref in preferences) {
        val type = pref["\$type"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
        if (type == "app.bsky.actor.defs#savedFeedsPref") {
            val pinned = (pref["pinned"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            val saved = (pref["saved"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            val pinnedSet = pinned.toSet()
            for (uri in pinned + saved) {
                if (!uri.startsWith("at://")) continue
                val feedType = if (uri.contains("/app.bsky.graph.list/")) "list" else "feed"
                if (seen.add("$feedType:$uri")) {
                    result.add(SavedFeedEntry(type = feedType, value = uri, pinned = uri in pinnedSet))
                }
            }
        }
    }
    return result
}

fun extractUserInterests(preferences: List<JsonObject>): List<String> {
    val tags = LinkedHashSet<String>()
    for (pref in preferences) {
        val type = pref["\$type"]?.let { it as? JsonPrimitive }?.contentOrNull.orEmpty()
        if (type == "app.bsky.actor.defs#interestsPref") {
            val arr = pref["tags"] as? JsonArray ?: continue
            for (el in arr) {
                val tag = el.jsonPrimitive.contentOrNull?.trim()
                if (!tag.isNullOrEmpty()) tags.add(tag)
            }
        }
    }
    return tags.toList()
}

private val PROFILE_URL_REGEX = Regex("""(?i)\bhttps?://[^\s<>()\[\]{}"']+""")

fun extractProfileLinks(description: String?): List<ProfileLinkItem> {
    if (description.isNullOrBlank()) return emptyList()
    val seen = LinkedHashSet<String>()
    val items = mutableListOf<ProfileLinkItem>()
    for (match in PROFILE_URL_REGEX.findAll(description)) {
        var raw = match.value
        while (raw.isNotEmpty() && raw.last() in charArrayOf('.', ',', '!', '?', ';', ':', ')')) {
            raw = raw.dropLast(1)
        }
        val safe = sanitizeWebUrl(raw) ?: continue
        if (!seen.add(safe)) continue
        val host = AtProtoTextUtils.extractHostLabel(safe).lowercase()
        val label = when {
            host.contains("youtube.com") || host == "youtu.be" -> "YouTube"
            host.contains("instagram.com") -> "Instagram"
            host.contains("tiktok.com") -> "TikTok"
            host.contains("github.com") -> "GitHub"
            host.contains("codeberg.org") || host.contains("codefloe.com") -> "Code"
            host.contains("linkedin.com") -> "LinkedIn"
            host.contains("twitch.tv") -> "Twitch"
            host.contains("mastodon") -> "Mastodon"
            else -> host
        }
        items.add(ProfileLinkItem(label = label, url = safe))
    }
    return items
}
