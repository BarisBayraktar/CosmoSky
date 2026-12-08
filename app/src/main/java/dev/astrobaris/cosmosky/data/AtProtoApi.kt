package dev.astrobaris.cosmosky.data

import dev.astrobaris.cosmosky.oauth.AtProtoOAuthClient
import dev.astrobaris.cosmosky.oauth.DpopProofGenerator
import dev.astrobaris.cosmosky.oauth.OAuthErrorResponse
import dev.astrobaris.cosmosky.oauth.PermissionManager
import java.io.IOException
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.time.Instant

data class UploadedPostImage(
    val blob: JsonObject,
    val alt: String,
    val aspectRatio: AspectRatio? = null,
)

data class UploadedPostVideo(
    val blob: JsonObject,
    val alt: String = "",
    val aspectRatio: AspectRatio? = null,
)

enum class ReplyGateRule(val label: String) {
    EVERYONE("Everybody can reply"),
    FOLLOWING("People you follow"),
    MENTIONED("Mentioned users only"),
    NOBODY("Nobody can reply"),
}

class AtProtoApiException(
    val statusCode: Int,
    val errorCode: String? = null,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

fun createAtProtoJson(): Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    encodeDefaults = true
}

fun createAtProtoHttpClient(engine: HttpClientEngine? = null): HttpClient {
    val json = createAtProtoJson()
    return if (engine != null) {
        HttpClient(engine) {
            expectSuccess = true
            install(ContentNegotiation) { json(json) }
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                requestTimeoutMillis = 30_000
                socketTimeoutMillis = 20_000
            }
        }
    } else {
        HttpClient(OkHttp) {
            expectSuccess = true
            engine {
                config {
                    retryOnConnectionFailure(true)
                }
            }
            install(ContentNegotiation) { json(json) }
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                requestTimeoutMillis = 30_000
                socketTimeoutMillis = 20_000
            }
        }
    }
}

class AtProtoApi(
    private val httpClient: HttpClient,
    private val oauthClient: AtProtoOAuthClient,
    private val dpop: DpopProofGenerator,
    private val sessionStore: SessionStore,
) {
    private val json = createAtProtoJson()

    // --- Feeds & Threads ---

    suspend fun timeline(limit: Int = 30, cursor: String? = null): Timeline = executePdsGet(
        xrpcPath = "/xrpc/app.bsky.feed.getTimeline",
        params = buildList {
            add("limit" to limit.coerceIn(1, 100).toString())
            cursor?.takeIf { it.isNotBlank() }?.let { add("cursor" to it) }
        },
    )

    suspend fun customFeed(feedUri: String, limit: Int = 30, cursor: String? = null): Timeline = executePdsGet(
        xrpcPath = "/xrpc/app.bsky.feed.getFeed",
        params = buildList {
            add("feed" to feedUri)
            add("limit" to limit.coerceIn(1, 100).toString())
            cursor?.takeIf { it.isNotBlank() }?.let { add("cursor" to it) }
        },
    )

    suspend fun getListFeed(listUri: String, limit: Int = 30, cursor: String? = null): Timeline = executePdsGet(
        xrpcPath = "/xrpc/app.bsky.feed.getListFeed",
        params = buildList {
            add("list" to listUri)
            add("limit" to limit.coerceIn(1, 100).toString())
            cursor?.takeIf { it.isNotBlank() }?.let { add("cursor" to it) }
        },
    )

    suspend fun getList(listUri: String): GraphListView = executePdsGet<GetListResponse>(
        xrpcPath = "/xrpc/app.bsky.graph.getList",
        params = listOf("list" to listUri, "limit" to "1"),
    ).list

    suspend fun getTrendingTopics(limit: Int = 10): GetTrendingTopicsResponse = executePdsGet(
        xrpcPath = "/xrpc/app.bsky.unspecced.getTrendingTopics",
        params = listOf("limit" to limit.coerceIn(1, 25).toString()),
    )

    suspend fun getPostThread(uri: String, depth: Int = 6, parentHeight: Int = 10): ThreadNode? {
        val response = executePdsGet<GetPostThreadResponse>(
            xrpcPath = "/xrpc/app.bsky.feed.getPostThread",
            params = listOf(
                "uri" to uri,
                "depth" to depth.coerceIn(0, 10).toString(),
                "parentHeight" to parentHeight.coerceIn(0, 80).toString(),
            ),
        )
        return parseThreadNode(response.thread)
    }

    /**
     * Batch-fetches post views (up to 25 URIs per request per ATProto spec) to avoid N+1 requests.
     */
    suspend fun getPosts(uris: Collection<String>): List<PostView> {
        val validUris = uris.asSequence()
            .filter { isPostAtUri(it) }
            .distinct()
            .toList()
        if (validUris.isEmpty()) return emptyList()

        val results = mutableListOf<PostView>()
        for (chunk in validUris.chunked(25)) {
            val response = executePdsGet<GetPostsResponse>(
                xrpcPath = "/xrpc/app.bsky.feed.getPosts",
                params = chunk.map { "uris" to it },
            )
            results.addAll(response.posts)
        }
        return results
    }

    // --- Notifications ---

    suspend fun notifications(limit: Int = 40, cursor: String? = null): NotificationPage = executePdsGet(
        xrpcPath = "/xrpc/app.bsky.notification.listNotifications",
        params = buildList {
            add("limit" to limit.coerceIn(1, 100).toString())
            cursor?.takeIf { it.isNotBlank() }?.let { add("cursor" to it) }
        },
    )

    suspend fun getUnreadNotificationCount(): Int = executePdsGet<UnreadCountResponse>(
        xrpcPath = "/xrpc/app.bsky.notification.getUnreadCount",
        params = emptyList(),
    ).count

    suspend fun updateSeenNotifications(seenAt: String = Instant.now().toString()) {
        val body = buildJsonObject {
            put("seenAt", seenAt)
        }
        executePdsPostNoBody(
            xrpcPath = "/xrpc/app.bsky.notification.updateSeen",
            body = body,
        )
    }

    // --- Profiles, Feeds & Search ---

    suspend fun getProfile(actor: String): Profile = executePdsGet(
        xrpcPath = "/xrpc/app.bsky.actor.getProfile",
        params = listOf("actor" to actor),
    )

    suspend fun getAuthorFeed(
        actor: String,
        filter: String = "posts_no_replies",
        limit: Int = 30,
        cursor: String? = null,
        includePins: Boolean = filter == "posts_no_replies",
    ): Timeline = executePdsGet(
        xrpcPath = "/xrpc/app.bsky.feed.getAuthorFeed",
        params = buildList {
            add("actor" to actor)
            add("filter" to filter)
            if (includePins) {
                add("includePins" to "true")
            }
            add("limit" to limit.coerceIn(1, 100).toString())
            cursor?.takeIf { it.isNotBlank() }?.let { add("cursor" to it) }
        },
    )

    suspend fun getActorLikes(
        actor: String,
        limit: Int = 30,
        cursor: String? = null,
    ): Timeline = executePdsGet(
        xrpcPath = "/xrpc/app.bsky.feed.getActorLikes",
        params = buildList {
            add("actor" to actor)
            add("limit" to limit.coerceIn(1, 100).toString())
            cursor?.takeIf { it.isNotBlank() }?.let { add("cursor" to it) }
        },
    )

    suspend fun searchPosts(query: String, limit: Int = 25, cursor: String? = null): SearchPostsResponse =
        executePdsGet(
            xrpcPath = "/xrpc/app.bsky.feed.searchPosts",
            params = buildList {
                add("q" to query)
                add("limit" to limit.coerceIn(1, 100).toString())
                cursor?.takeIf { it.isNotBlank() }?.let { add("cursor" to it) }
            },
        )

    suspend fun searchActors(query: String, limit: Int = 25, cursor: String? = null): SearchActorsResponse =
        executePdsGet(
            xrpcPath = "/xrpc/app.bsky.actor.searchActors",
            params = buildList {
                add("q" to query)
                add("limit" to limit.coerceIn(1, 100).toString())
                cursor?.takeIf { it.isNotBlank() }?.let { add("cursor" to it) }
            },
        )

    suspend fun getPreferences(): PreferencesResponse = executePdsGet(
        xrpcPath = "/xrpc/app.bsky.actor.getPreferences",
        params = emptyList(),
    )

    suspend fun getFeedGenerators(feeds: List<String>): List<FeedGeneratorView> {
        val valid = feeds.filter { it.startsWith("at://") }.distinct().take(25)
        if (valid.isEmpty()) return emptyList()
        return executePdsGet<GetFeedGeneratorsResponse>(
            xrpcPath = "/xrpc/app.bsky.feed.getFeedGenerators",
            params = valid.map { "feeds" to it },
        ).feeds
    }

    suspend fun getPopularFeedGenerators(
        query: String? = null,
        limit: Int = 25,
        cursor: String? = null,
    ): GetPopularFeedGeneratorsResponse = executePdsGet(
        xrpcPath = "/xrpc/app.bsky.unspecced.getPopularFeedGenerators",
        params = buildList {
            query?.trim()?.takeIf { it.isNotEmpty() }?.let { add("query" to it) }
            add("limit" to limit.coerceIn(1, 100).toString())
            cursor?.takeIf { it.isNotBlank() }?.let { add("cursor" to it) }
        },
    )

    suspend fun getSuggestions(limit: Int = 25, cursor: String? = null): GetSuggestionsResponse = executePdsGet(
        xrpcPath = "/xrpc/app.bsky.actor.getSuggestions",
        params = buildList {
            add("limit" to limit.coerceIn(1, 100).toString())
            cursor?.takeIf { it.isNotBlank() }?.let { add("cursor" to it) }
        },
    )

    suspend fun resolveHandleDid(handle: String): String? = runCatching {
        val obj = executePdsGet<JsonObject>(
            xrpcPath = "/xrpc/com.atproto.identity.resolveHandle",
            params = listOf("handle" to handle.trim().lowercase()),
        )
        (obj["did"] as? JsonPrimitive)?.content?.takeIf { it.startsWith("did:") }
    }.getOrNull()

    // --- Progressive-permission Write Operations ---

    suspend fun uploadBlob(bytes: ByteArray, mimeType: String): JsonObject {
        val response = executePdsRawPost<UploadBlobResponse>(
            xrpcPath = "/xrpc/com.atproto.repo.uploadBlob",
            bytes = bytes,
            mimeType = mimeType,
        )
        return response.blob
    }

    suspend fun createPost(
        text: String,
        facets: List<Facet> = emptyList(),
        reply: PostReplyRef? = null,
        uploadedImages: List<UploadedPostImage> = emptyList(),
        uploadedVideo: UploadedPostVideo? = null,
        quotedPost: StrongRef? = null,
        selfLabels: List<String> = emptyList(),
        replyGateRule: ReplyGateRule = ReplyGateRule.EVERYONE,
        langs: List<String> = listOf("en"),
    ): CreateRecordResponse {
        val session = oauthClient.getValidSession()
        val mediaEmbed: JsonObject? = when {
            uploadedImages.isNotEmpty() -> buildJsonObject {
                put("\$type", "app.bsky.embed.images")
                put(
                    "images",
                    buildJsonArray {
                        for (img in uploadedImages) {
                            add(
                                buildJsonObject {
                                    put("alt", img.alt)
                                    put("image", img.blob)
                                    img.aspectRatio?.let { ar ->
                                        put(
                                            "aspectRatio",
                                            buildJsonObject {
                                                put("width", ar.width)
                                                put("height", ar.height)
                                            },
                                        )
                                    }
                                },
                            )
                        }
                    },
                )
            }
            uploadedVideo != null -> buildJsonObject {
                put("\$type", "app.bsky.embed.video")
                put("video", uploadedVideo.blob)
                if (uploadedVideo.alt.isNotBlank()) {
                    put("alt", uploadedVideo.alt)
                }
                uploadedVideo.aspectRatio?.let { ar ->
                    put(
                        "aspectRatio",
                        buildJsonObject {
                            put("width", ar.width)
                            put("height", ar.height)
                        },
                    )
                }
            }
            else -> null
        }

        val quoteEmbed: JsonObject? = quotedPost?.let { q ->
            buildJsonObject {
                put("\$type", "app.bsky.embed.record")
                put(
                    "record",
                    buildJsonObject {
                        put("uri", q.uri)
                        put("cid", q.cid)
                    },
                )
            }
        }

        val finalEmbed: JsonObject? = when {
            mediaEmbed != null && quoteEmbed != null -> buildJsonObject {
                put("\$type", "app.bsky.embed.recordWithMedia")
                put("record", quoteEmbed)
                put("media", mediaEmbed)
            }
            mediaEmbed != null -> mediaEmbed
            quoteEmbed != null -> quoteEmbed
            else -> null
        }

        val record = buildJsonObject {
            put("\$type", "app.bsky.feed.post")
            put("text", text)
            put("createdAt", Instant.now().toString())
            if (langs.isNotEmpty()) {
                put("langs", JsonArray(langs.map { JsonPrimitive(it) }))
            }
            if (facets.isNotEmpty()) {
                put("facets", json.encodeToJsonElement(facets))
            }
            if (reply != null) {
                put("reply", json.encodeToJsonElement(reply))
            }
            if (finalEmbed != null) {
                put("embed", finalEmbed)
            }
            if (selfLabels.isNotEmpty()) {
                put(
                    "labels",
                    buildJsonObject {
                        put("\$type", "com.atproto.label.defs#selfLabels")
                        put(
                            "values",
                            buildJsonArray {
                                selfLabels.forEach { labelVal ->
                                    add(buildJsonObject { put("val", labelVal) })
                                }
                            },
                        )
                    },
                )
            }
        }
        val payload = buildJsonObject {
            put("repo", session.did)
            put("collection", "app.bsky.feed.post")
            put("record", record)
        }
        val created = executePdsPost<CreateRecordResponse>(
            xrpcPath = "/xrpc/com.atproto.repo.createRecord",
            body = payload,
        )

        if (reply == null && replyGateRule != ReplyGateRule.EVERYONE) {
            val allowRules = when (replyGateRule) {
                ReplyGateRule.FOLLOWING -> buildJsonArray {
                    add(buildJsonObject { put("\$type", "app.bsky.feed.threadgate#followingRule") })
                }
                ReplyGateRule.MENTIONED -> buildJsonArray {
                    add(buildJsonObject { put("\$type", "app.bsky.feed.threadgate#mentionRule") })
                }
                ReplyGateRule.NOBODY -> buildJsonArray {}
                ReplyGateRule.EVERYONE -> null
            }
            if (allowRules != null) {
                val rkey = created.uri.substringAfterLast('/')
                val gatePayload = buildJsonObject {
                    put("repo", session.did)
                    put("collection", "app.bsky.feed.threadgate")
                    put("rkey", rkey)
                    put(
                        "record",
                        buildJsonObject {
                            put("\$type", "app.bsky.feed.threadgate")
                            put("post", created.uri)
                            put("allow", allowRules)
                            put("createdAt", Instant.now().toString())
                        },
                    )
                }
                runCatching { executePdsPostNoBody("/xrpc/com.atproto.repo.createRecord", gatePayload) }
            }
        }
        return created
    }

    suspend fun updateProfileRecord(
        displayName: String,
        description: String,
        newAvatarBlob: JsonObject? = null,
        newBannerBlob: JsonObject? = null,
    ) {
        val session = oauthClient.getValidSession()
        val existing = runCatching {
            executePdsGet<GetRecordResponse>(
                xrpcPath = "/xrpc/com.atproto.repo.getRecord",
                params = listOf(
                    "repo" to session.did,
                    "collection" to "app.bsky.actor.profile",
                    "rkey" to "self",
                ),
            )
        }.getOrNull()

        val mergedRecord = buildJsonObject {
            // Preserve existing unknown/extra fields such as pinnedPost, labels, joinedViaStarterPack
            existing?.value?.forEach { (k, v) ->
                if (k !in setOf("displayName", "description", "avatar", "banner", "\$type")) {
                    put(k, v)
                }
            }
            put("\$type", "app.bsky.actor.profile")
            put("displayName", displayName.trim())
            put("description", description.trim())
            val avatarToSave = newAvatarBlob ?: existing?.value?.get("avatar")
            if (avatarToSave != null) {
                put("avatar", avatarToSave)
            }
            val bannerToSave = newBannerBlob ?: existing?.value?.get("banner")
            if (bannerToSave != null) {
                put("banner", bannerToSave)
            }
        }

        val payload = buildJsonObject {
            put("repo", session.did)
            put("collection", "app.bsky.actor.profile")
            put("rkey", "self")
            put("record", mergedRecord)
            existing?.cid?.let { put("swapRecord", it) }
        }
        executePdsPostNoBody("/xrpc/com.atproto.repo.putRecord", payload)
    }

    suspend fun createProfileLink(url: String, title: String): CreateRecordResponse {
        val session = oauthClient.getValidSession()
        val safeUrl = sanitizeWebUrl(url)
            ?: throw AtProtoApiException(400, "invalid_url", "Profile link must be a valid http(s) URL.")
        val record = buildJsonObject {
            put("\$type", "app.bsky.actor.link")
            put("url", safeUrl)
            put("title", title.trim())
            put("createdAt", Instant.now().toString())
        }
        val payload = buildJsonObject {
            put("repo", session.did)
            put("collection", "app.bsky.actor.link")
            put("record", record)
        }
        return executePdsPost("/xrpc/com.atproto.repo.createRecord", payload)
    }

    suspend fun updateProfileLink(uri: String, url: String, title: String) {
        val session = oauthClient.getValidSession()
        val safeUrl = sanitizeWebUrl(url)
            ?: throw AtProtoApiException(400, "invalid_url", "Profile link must be a valid http(s) URL.")
        if (!isValidAtUri(uri)) {
            throw AtProtoApiException(400, "invalid_uri", "Invalid AT URI for profile link.")
        }
        val parts = uri.removePrefix("at://").split('/')
        val collection = parts[1]
        val rkey = parts[2]
        val existing = runCatching {
            executePdsGet<GetRecordResponse>(
                xrpcPath = "/xrpc/com.atproto.repo.getRecord",
                params = listOf(
                    "repo" to session.did,
                    "collection" to collection,
                    "rkey" to rkey,
                ),
            )
        }.getOrNull()

        val mergedRecord = buildJsonObject {
            existing?.value?.forEach { (k, v) ->
                if (k !in setOf("url", "title", "\$type")) {
                    put(k, v)
                }
            }
            put("\$type", "app.bsky.actor.link")
            put("url", safeUrl)
            put("title", title.trim())
            if (existing?.value?.containsKey("createdAt") != true) {
                put("createdAt", Instant.now().toString())
            }
        }
        val payload = buildJsonObject {
            put("repo", session.did)
            put("collection", collection)
            put("rkey", rkey)
            put("record", mergedRecord)
            existing?.cid?.let { put("swapRecord", it) }
        }
        executePdsPostNoBody("/xrpc/com.atproto.repo.putRecord", payload)
    }

    suspend fun putActivitySubscription(
        subjectDid: String,
        post: Boolean,
        reply: Boolean,
    ): PutActivitySubscriptionResponse {
        val payload = buildJsonObject {
            put("subject", subjectDid)
            put(
                "activitySubscription",
                buildJsonObject {
                    put("post", post)
                    put("reply", reply)
                },
            )
        }
        return executePdsPost(
            xrpcPath = "/xrpc/app.bsky.notification.putActivitySubscription",
            body = payload,
            proxyHeader = PermissionManager.BSKY_APPVIEW_AUDIENCE,
        )
    }

    suspend fun likePost(uri: String, cid: String): CreateRecordResponse {
        val session = oauthClient.getValidSession()
        val payload = buildJsonObject {
            put("repo", session.did)
            put("collection", "app.bsky.feed.like")
            put(
                "record",
                buildJsonObject {
                    put("\$type", "app.bsky.feed.like")
                    put(
                        "subject",
                        buildJsonObject {
                            put("uri", uri)
                            put("cid", cid)
                        },
                    )
                    put("createdAt", Instant.now().toString())
                },
            )
        }
        return executePdsPost("/xrpc/com.atproto.repo.createRecord", payload)
    }

    suspend fun repostPost(uri: String, cid: String): CreateRecordResponse {
        val session = oauthClient.getValidSession()
        val payload = buildJsonObject {
            put("repo", session.did)
            put("collection", "app.bsky.feed.repost")
            put(
                "record",
                buildJsonObject {
                    put("\$type", "app.bsky.feed.repost")
                    put(
                        "subject",
                        buildJsonObject {
                            put("uri", uri)
                            put("cid", cid)
                        },
                    )
                    put("createdAt", Instant.now().toString())
                },
            )
        }
        return executePdsPost("/xrpc/com.atproto.repo.createRecord", payload)
    }

    suspend fun followActor(subjectDid: String): CreateRecordResponse {
        val session = oauthClient.getValidSession()
        val payload = buildJsonObject {
            put("repo", session.did)
            put("collection", "app.bsky.graph.follow")
            put(
                "record",
                buildJsonObject {
                    put("\$type", "app.bsky.graph.follow")
                    put("subject", subjectDid)
                    put("createdAt", Instant.now().toString())
                },
            )
        }
        return executePdsPost("/xrpc/com.atproto.repo.createRecord", payload)
    }

    suspend fun createBookmark(uri: String, cid: String) {
        val payload = buildJsonObject {
            put("uri", uri)
            put("cid", cid)
        }
        executePdsPostNoBody("/xrpc/app.bsky.bookmark.createBookmark", payload)
    }

    suspend fun deleteBookmark(uri: String) {
        val payload = buildJsonObject {
            put("uri", uri)
        }
        executePdsPostNoBody("/xrpc/app.bsky.bookmark.deleteBookmark", payload)
    }

    suspend fun deleteRecordByUri(recordUri: String) {
        if (!isValidAtUri(recordUri)) {
            throw AtProtoApiException(statusCode = 400, errorCode = "invalid_uri", message = "Invalid AT-URI for delete.")
        }
        val parts = recordUri.removePrefix("at://").split('/')
        val repo = parts[0]
        val collection = parts[1]
        val rkey = parts[2]
        val payload = buildJsonObject {
            put("repo", repo)
            put("collection", collection)
            put("rkey", rkey)
        }
        executePdsPostNoBody("/xrpc/com.atproto.repo.deleteRecord", payload)
    }

    // --- Direct Messages (Bluesky Chat via PDS service proxy) ---

    suspend fun listConvos(limit: Int = 30, cursor: String? = null): ConvoListResponse = executePdsGet(
        xrpcPath = "/xrpc/chat.bsky.convo.listConvos",
        params = buildList {
            add("limit" to limit.coerceIn(1, 100).toString())
            cursor?.takeIf { it.isNotBlank() }?.let { add("cursor" to it) }
        },
        proxyHeader = PermissionManager.BSKY_CHAT_AUDIENCE,
    )

    suspend fun getConvoMessages(convoId: String, limit: Int = 40, cursor: String? = null): ConvoMessagesResponse =
        executePdsGet(
            xrpcPath = "/xrpc/chat.bsky.convo.getMessages",
            params = buildList {
                add("convoId" to convoId)
                add("limit" to limit.coerceIn(1, 100).toString())
                cursor?.takeIf { it.isNotBlank() }?.let { add("cursor" to it) }
            },
            proxyHeader = PermissionManager.BSKY_CHAT_AUDIENCE,
        )

    suspend fun sendConvoMessage(convoId: String, text: String): ChatMessageView {
        val payload = buildJsonObject {
            put("convoId", convoId)
            put(
                "message",
                buildJsonObject {
                    put("text", text)
                },
            )
        }
        return executePdsPost(
            xrpcPath = "/xrpc/chat.bsky.convo.sendMessage",
            body = payload,
            proxyHeader = PermissionManager.BSKY_CHAT_AUDIENCE,
        )
    }

    suspend fun getConvoForMembers(memberDids: List<String>): GetConvoResponse =
        executePdsGet(
            xrpcPath = "/xrpc/chat.bsky.convo.getConvoForMembers",
            params = memberDids.distinct().map { "members" to it },
            proxyHeader = PermissionManager.BSKY_CHAT_AUDIENCE,
        )

    // --- DPoP-bound PDS Execution Core ---

    private suspend inline fun <reified T> executePdsGet(
        xrpcPath: String,
        params: List<Pair<String, String>>,
        proxyHeader: String? = null,
    ): T {
        val response = executeDpopRequest(
            httpMethod = "GET",
            xrpcPath = xrpcPath,
        ) { fullUrl, accessToken, proof ->
            httpClient.get(fullUrl) {
                header(HttpHeaders.Authorization, "DPoP $accessToken")
                header("DPoP", proof)
                proxyHeader?.let { header("atproto-proxy", it) }
                params.forEach { (k, v) -> parameter(k, v) }
            }
        }
        return response.body()
    }

    private suspend inline fun <reified T> executePdsPost(
        xrpcPath: String,
        body: JsonObject,
        proxyHeader: String? = null,
    ): T {
        val response = executeDpopRequest(
            httpMethod = "POST",
            xrpcPath = xrpcPath,
        ) { fullUrl, accessToken, proof ->
            httpClient.post(fullUrl) {
                header(HttpHeaders.Authorization, "DPoP $accessToken")
                header("DPoP", proof)
                proxyHeader?.let { header("atproto-proxy", it) }
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        return response.body()
    }

    private suspend fun executePdsPostNoBody(
        xrpcPath: String,
        body: JsonObject,
        proxyHeader: String? = null,
    ) {
        executeDpopRequest(
            httpMethod = "POST",
            xrpcPath = xrpcPath,
        ) { fullUrl, accessToken, proof ->
            httpClient.post(fullUrl) {
                header(HttpHeaders.Authorization, "DPoP $accessToken")
                header("DPoP", proof)
                proxyHeader?.let { header("atproto-proxy", it) }
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
    }

    private suspend inline fun <reified T> executePdsRawPost(
        xrpcPath: String,
        bytes: ByteArray,
        mimeType: String,
    ): T {
        val parsedContentType = runCatching { ContentType.parse(mimeType) }
            .getOrDefault(ContentType.Image.JPEG)
        val response = executeDpopRequest(
            httpMethod = "POST",
            xrpcPath = xrpcPath,
        ) { fullUrl, accessToken, proof ->
            httpClient.post(fullUrl) {
                header(HttpHeaders.Authorization, "DPoP $accessToken")
                header("DPoP", proof)
                setBody(ByteArrayContent(bytes = bytes, contentType = parsedContentType))
            }
        }
        return response.body()
    }

    private suspend fun executeDpopRequest(
        httpMethod: String,
        xrpcPath: String,
        call: suspend (fullUrl: String, accessToken: String, proof: String) -> HttpResponse,
    ): HttpResponse {
        var session = oauthClient.getValidSession()
        var refreshed = false
        var retriedTransientGet = false

        repeat(4) {
            val baseUrl = session.pdsUrl.trimEnd('/')
            val fullUrl = "$baseUrl$xrpcPath"
            val proof = dpop.createProof(
                httpMethod = httpMethod,
                url = fullUrl,
                accessToken = session.accessToken,
                nonce = session.pdsDpopNonce,
            )

            try {
                val response = call(fullUrl, session.accessToken, proof)
                val newNonce = response.headers["DPoP-Nonce"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw AtProtoApiException(
                        statusCode = response.status.value,
                        errorCode = "missing_dpop_nonce",
                        message = "PDS response missing required DPoP-Nonce header.",
                    )
                if (newNonce != session.pdsDpopNonce) {
                    session = session.copy(pdsDpopNonce = newNonce)
                    sessionStore.updatePdsNonce(session.did, newNonce)
                }
                return response
            } catch (e: CancellationException) {
                throw e
            } catch (e: AtProtoApiException) {
                throw e
            } catch (e: IOException) {
                // Retry idempotent GET requests once on transient stale-socket / VPN DNS hiccups.
                if (httpMethod == "GET" && !retriedTransientGet) {
                    retriedTransientGet = true
                    delay(500L)
                    return@repeat
                }
                throw e
            } catch (e: ClientRequestException) {
                val status = e.response.status.value
                val serverNonce = e.response.headers["DPoP-Nonce"]?.trim()?.takeIf { it.isNotEmpty() }
                val errorBody = parseError(e.response)

                if (status == 401 && isUseDpopNonce(e.response, errorBody)) {
                    if (serverNonce == null) {
                        throw AtProtoApiException(
                            statusCode = status,
                            errorCode = "missing_dpop_nonce",
                            message = "PDS requested use_dpop_nonce without returning a DPoP-Nonce header.",
                            cause = e,
                        )
                    }
                    session = session.copy(pdsDpopNonce = serverNonce)
                    sessionStore.updatePdsNonce(session.did, serverNonce)
                    return@repeat
                }

                if (status == 401 && !refreshed) {
                    refreshed = true
                    session = oauthClient.refreshSession(session)
                    return@repeat
                }

                throw AtProtoApiException(
                    statusCode = status,
                    errorCode = errorBody.error.takeIf { it.isNotBlank() },
                    message = buildErrorMessage(status, errorBody),
                    cause = e,
                )
            } catch (e: ResponseException) {
                val status = e.response.status.value
                val errorBody = parseError(e.response)
                throw AtProtoApiException(
                    statusCode = status,
                    errorCode = errorBody.error.takeIf { it.isNotBlank() },
                    message = buildErrorMessage(status, errorBody),
                    cause = e,
                )
            }
        }

        throw AtProtoApiException(
            statusCode = 401,
            errorCode = "unauthorized",
            message = "Authenticated PDS request failed after DPoP nonce and token refresh retries.",
        )
    }

    private fun isUseDpopNonce(response: HttpResponse, body: OAuthErrorResponse): Boolean {
        if (body.error.equals("use_dpop_nonce", ignoreCase = true)) return true
        val wwwAuth = response.headers["WWW-Authenticate"].orEmpty()
        return wwwAuth.contains("use_dpop_nonce", ignoreCase = true)
    }

    private suspend fun parseError(response: HttpResponse): OAuthErrorResponse {
        val raw = runCatching { response.bodyAsText() }.getOrDefault("")
        return runCatching { json.decodeFromString<OAuthErrorResponse>(raw) }
            .getOrDefault(OAuthErrorResponse())
    }

    private fun buildErrorMessage(status: Int, body: OAuthErrorResponse): String {
        val parts = listOfNotNull(
            body.error.takeIf { it.isNotBlank() },
            body.errorDescription?.takeIf { it.isNotBlank() },
        )
        return if (parts.isNotEmpty()) {
            "ATProto API error ($status): ${parts.joinToString(" - ")}"
        } else {
            "ATProto API error (HTTP $status)."
        }
    }
}
