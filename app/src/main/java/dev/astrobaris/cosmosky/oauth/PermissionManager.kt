package dev.astrobaris.cosmosky.oauth

import kotlinx.serialization.Serializable
import java.net.URLDecoder

@Serializable
enum class CosmoSkyCapability(
    val displayName: String,
    val permissionPrompt: String,
    val isRequiredBase: Boolean,
) {
    READ_CONTENT(
        displayName = "Timeline, profiles & threads",
        permissionPrompt = "CosmoSky needs read-only access to load your timeline, profiles, and threads.",
        isRequiredBase = true,
    ),
    NOTIFICATIONS(
        displayName = "Notifications",
        permissionPrompt = "CosmoSky needs notification permissions to check and manage your notifications.",
        isRequiredBase = true,
    ),
    POSTING(
        displayName = "Create posts",
        permissionPrompt = "CosmoSky needs permission to create posts.",
        isRequiredBase = false,
    ),
    MEDIA_UPLOAD(
        displayName = "Media upload",
        permissionPrompt = "CosmoSky needs permission to upload images and media attachments.",
        isRequiredBase = false,
    ),
    DELETE_CONTENT(
        displayName = "Delete own content",
        permissionPrompt = "CosmoSky needs permission to delete your posts, likes, and reposts.",
        isRequiredBase = false,
    ),
    LIKES_AND_REPOSTS(
        displayName = "Likes & reposts",
        permissionPrompt = "CosmoSky needs permission to like and repost posts.",
        isRequiredBase = false,
    ),
    FOLLOWS(
        displayName = "Follow & unfollow",
        permissionPrompt = "CosmoSky needs permission to follow and unfollow accounts.",
        isRequiredBase = false,
    ),
    PROFILE_EDITING(
        displayName = "Profile editing",
        permissionPrompt = "CosmoSky needs permission to edit your profile.",
        isRequiredBase = false,
    ),
    DIRECT_MESSAGES(
        displayName = "Direct messages",
        permissionPrompt = "CosmoSky needs permission to access Messages.",
        isRequiredBase = false,
    ),
}

/**
 * Reusable progressive granular ATProto OAuth permission manager and scope builder.
 *
 * Uses official Bluesky permission-set NSIDs and granular ATProto resource scopes:
 * - Initial login requests ONLY `atproto` + read-only content + notification management.
 * - Write, media blob, delete, social-action, profile-editing, and chat scopes are requested
 *   progressively only when the user invokes the corresponding capability.
 * - Handles BOTH `include:` scopes AND the concrete expanded `rpc:` / `repo:` / `blob:` scopes
 *   emitted by `@atproto/oauth-provider` (`LexiconManager.buildTokenScope`) in token responses.
 * - Feature availability is always derived strictly from the scopes returned/granted by the
 *   authorization server, never from requested scopes.
 */
object PermissionManager {
    const val BSKY_APPVIEW_AUDIENCE = "did:web:api.bsky.app#bsky_appview"
    const val BSKY_CHAT_AUDIENCE = "did:web:api.bsky.chat#bsky_chat"
    const val BSKY_APPVIEW_AUDIENCE_ENCODED = "did:web:api.bsky.app%23bsky_appview"
    const val BSKY_CHAT_AUDIENCE_ENCODED = "did:web:api.bsky.chat%23bsky_chat"

    const val SCOPE_ATPROTO = "atproto"
    const val SCOPE_VIEW_ALL = "include:app.bsky.authViewAll?aud=$BSKY_APPVIEW_AUDIENCE_ENCODED"
    const val SCOPE_MANAGE_NOTIFICATIONS = "include:app.bsky.authManageNotifications?aud=$BSKY_APPVIEW_AUDIENCE_ENCODED"

    const val SCOPE_CREATE_POSTS = "include:app.bsky.authCreatePosts?aud=$BSKY_APPVIEW_AUDIENCE_ENCODED"
    const val SCOPE_MEDIA_BLOB = "blob:*/*"
    const val SCOPE_DELETE_CONTENT = "include:app.bsky.authDeleteContent"
    const val SCOPE_LIKE_REPO = "repo:app.bsky.feed.like?action=create&action=delete"
    const val SCOPE_REPOST_REPO = "repo:app.bsky.feed.repost?action=create&action=delete"
    const val SCOPE_FOLLOW_REPO = "repo:app.bsky.graph.follow?action=create&action=delete"
    const val SCOPE_MANAGE_PROFILE = "include:app.bsky.authManageProfile"
    const val SCOPE_FULL_CHAT_CLIENT = "include:chat.bsky.authFullChatClient?aud=$BSKY_CHAT_AUDIENCE_ENCODED"

    private val WHITESPACE_REGEX = Regex("\\s+")
    private val DEFAULT_REPO_ACTIONS = setOf("create", "update", "delete")

    private val REQUIRED_READ_RPCS = setOf(
        "app.bsky.feed.getTimeline",
        "app.bsky.actor.getProfile",
        "app.bsky.feed.getPostThread",
    )

    private val REQUIRED_NOTIFICATION_RPCS = setOf(
        "app.bsky.notification.listNotifications",
        "app.bsky.notification.getUnreadCount",
        "app.bsky.notification.updateSeen",
        "app.bsky.notification.putPreferences",
    )

    private val REQUIRED_CHAT_RPCS = setOf(
        "chat.bsky.convo.listConvos",
        "chat.bsky.convo.getMessages",
        "chat.bsky.convo.sendMessage",
    )

    val INITIAL_SCOPES: List<String> = listOf(
        SCOPE_ATPROTO,
        SCOPE_VIEW_ALL,
        SCOPE_MANAGE_NOTIFICATIONS,
    )

    val OPTIONAL_CAPABILITY_SCOPES: Map<CosmoSkyCapability, List<String>> = linkedMapOf(
        CosmoSkyCapability.POSTING to listOf(SCOPE_CREATE_POSTS),
        CosmoSkyCapability.MEDIA_UPLOAD to listOf(SCOPE_MEDIA_BLOB),
        CosmoSkyCapability.DELETE_CONTENT to listOf(SCOPE_DELETE_CONTENT),
        CosmoSkyCapability.LIKES_AND_REPOSTS to listOf(SCOPE_LIKE_REPO, SCOPE_REPOST_REPO),
        CosmoSkyCapability.FOLLOWS to listOf(SCOPE_FOLLOW_REPO),
        CosmoSkyCapability.PROFILE_EDITING to listOf(SCOPE_MANAGE_PROFILE),
        CosmoSkyCapability.DIRECT_MESSAGES to listOf(SCOPE_FULL_CHAT_CLIENT),
    )

    val ALL_CLIENT_METADATA_SCOPES: List<String> =
        INITIAL_SCOPES + OPTIONAL_CAPABILITY_SCOPES.values.flatten()

    fun scopesFor(capability: CosmoSkyCapability): List<String> = when (capability) {
        CosmoSkyCapability.READ_CONTENT -> listOf(SCOPE_VIEW_ALL)
        CosmoSkyCapability.NOTIFICATIONS -> listOf(SCOPE_MANAGE_NOTIFICATIONS)
        else -> OPTIONAL_CAPABILITY_SCOPES[capability].orEmpty()
    }

    fun initialScopeString(): String = INITIAL_SCOPES.joinToString(" ")

    fun metadataScopeString(): String = ALL_CLIENT_METADATA_SCOPES.joinToString(" ")

    /**
     * Builds a progressive upgrade scope string using ONLY the canonical scopes declared in
     * `client-metadata.json`: required base scopes + scopes for currently granted optional
     * capabilities + scopes for [additionalCapabilities].
     *
     * Because ATProto authorization servers expand `include:` scopes into concrete `rpc:`/`repo:`
     * scopes in token responses, rebuilding from granted capabilities ensures PAR always requests
     * scopes matching `client-metadata.json`.
     */
    fun buildUpgradeScopeString(
        currentlyGrantedScopes: Set<String>,
        additionalCapabilities: Set<CosmoSkyCapability>,
    ): String {
        val merged = LinkedHashSet<String>()
        merged.addAll(INITIAL_SCOPES)
        val existingCapabilities = grantedCapabilities(currentlyGrantedScopes)
        for (capability in CosmoSkyCapability.entries) {
            if (!capability.isRequiredBase && (capability in existingCapabilities || capability in additionalCapabilities)) {
                merged.addAll(scopesFor(capability))
            }
        }
        return merged.joinToString(" ")
    }

    fun parseScopes(scopeString: String?): Set<String> {
        val trimmed = scopeString?.trim().orEmpty()
        if (trimmed.isEmpty()) return emptySet()
        return trimmed
            .split(WHITESPACE_REGEX)
            .map { canonicalizeScope(it) }
            .filterTo(LinkedHashSet()) { it.isNotEmpty() }
    }

    /**
     * Validates that the authorization server returned `atproto` plus the required base
     * read-content and notifications permissions (either in `include:` form or expanded
     * `rpc:` form from `@atproto/oauth-provider`).
     */
    fun validateReturnedScopes(scopeString: String?, isRefresh: Boolean): Set<String> {
        val granted = parseScopes(scopeString)
        val missing = mutableListOf<String>()
        if (SCOPE_ATPROTO !in granted) {
            missing += SCOPE_ATPROTO
        }
        if (!hasCapability(granted, CosmoSkyCapability.READ_CONTENT)) {
            missing += SCOPE_VIEW_ALL
        }
        if (!hasCapability(granted, CosmoSkyCapability.NOTIFICATIONS)) {
            missing += SCOPE_MANAGE_NOTIFICATIONS
        }
        if (missing.isNotEmpty()) {
            val detail = missing.joinToString(", ")
            val message = if (isRefresh) {
                "Refreshed token response missing required base permissions: $detail"
            } else {
                "Token response missing required base permissions: $detail"
            }
            if (isRefresh) {
                throw OAuthSessionExpiredException(message)
            } else {
                throw OAuthException(message)
            }
        }
        return granted
    }

    fun grantedCapabilities(grantedScopes: Set<String>): Set<CosmoSkyCapability> {
        val canonical = grantedScopes.mapTo(LinkedHashSet()) { canonicalizeScope(it) }
        if (SCOPE_ATPROTO !in canonical) return emptySet()
        return CosmoSkyCapability.entries.filterTo(LinkedHashSet()) { capability ->
            hasCapability(canonical, capability)
        }
    }

    fun hasCapability(grantedScopes: Set<String>, capability: CosmoSkyCapability): Boolean {
        val canonical = grantedScopes.mapTo(LinkedHashSet()) { canonicalizeScope(it) }
        if (SCOPE_ATPROTO !in canonical) return false
        return when (capability) {
            CosmoSkyCapability.READ_CONTENT ->
                hasInclude(canonical, "app.bsky.authViewAll", BSKY_APPVIEW_AUDIENCE) ||
                    hasRpcMethods(canonical, BSKY_APPVIEW_AUDIENCE, REQUIRED_READ_RPCS)

            CosmoSkyCapability.NOTIFICATIONS ->
                hasInclude(canonical, "app.bsky.authManageNotifications", BSKY_APPVIEW_AUDIENCE) ||
                    hasRpcMethods(canonical, BSKY_APPVIEW_AUDIENCE, REQUIRED_NOTIFICATION_RPCS)

            CosmoSkyCapability.POSTING ->
                hasInclude(canonical, "app.bsky.authCreatePosts", BSKY_APPVIEW_AUDIENCE) ||
                    hasRepoActions(canonical, "app.bsky.feed.post", setOf("create"))

            CosmoSkyCapability.MEDIA_UPLOAD ->
                hasBlobAccept(canonical, "*/*")

            CosmoSkyCapability.DELETE_CONTENT ->
                hasInclude(canonical, "app.bsky.authDeleteContent", null) ||
                    (
                        hasRepoActions(canonical, "app.bsky.feed.post", setOf("delete")) &&
                            hasRepoActions(canonical, "app.bsky.feed.like", setOf("delete")) &&
                            hasRepoActions(canonical, "app.bsky.feed.repost", setOf("delete"))
                        )

            CosmoSkyCapability.LIKES_AND_REPOSTS ->
                hasRepoActions(canonical, "app.bsky.feed.like", setOf("create", "delete")) &&
                    hasRepoActions(canonical, "app.bsky.feed.repost", setOf("create", "delete"))

            CosmoSkyCapability.FOLLOWS ->
                hasRepoActions(canonical, "app.bsky.graph.follow", setOf("create", "delete"))

            CosmoSkyCapability.PROFILE_EDITING ->
                hasInclude(canonical, "app.bsky.authManageProfile", null) ||
                    hasRepoActions(canonical, "app.bsky.actor.profile", setOf("create", "update", "delete"))

            CosmoSkyCapability.DIRECT_MESSAGES ->
                hasInclude(canonical, "chat.bsky.authFullChatClient", BSKY_CHAT_AUDIENCE) ||
                    hasRpcMethods(canonical, BSKY_CHAT_AUDIENCE, REQUIRED_CHAT_RPCS)
        }
    }

    fun isTransitionalScope(scope: String): Boolean =
        scope.trim().lowercase().startsWith("transition:")

    private fun hasInclude(canonicalGranted: Set<String>, expectedNsid: String, expectedAud: String?): Boolean {
        for (scope in canonicalGranted) {
            val parsed = parseStructuredScope(scope) ?: continue
            if (parsed.prefix != "include") continue
            val nsid = parsed.positional ?: parsed.params["nsid"]?.singleOrNull() ?: continue
            if (nsid != expectedNsid) continue
            val aud = parsed.params["aud"]?.singleOrNull()
            if (expectedAud == null) {
                if (aud == null) return true
            } else if (aud == expectedAud) {
                return true
            }
        }
        return false
    }

    private fun hasRpcMethods(
        canonicalGranted: Set<String>,
        requiredAud: String,
        requiredLxms: Set<String>,
    ): Boolean {
        val covered = HashSet<String>()
        for (scope in canonicalGranted) {
            val parsed = parseStructuredScope(scope) ?: continue
            if (parsed.prefix != "rpc") continue
            val aud = parsed.params["aud"]?.singleOrNull() ?: continue
            if (aud != requiredAud && aud != "*") continue

            val lxms = buildList {
                parsed.positional?.let { add(it) }
                parsed.params["lxm"]?.let { addAll(it) }
            }
            if ("*" in lxms) return true
            covered.addAll(lxms)
        }
        return requiredLxms.all { it in covered }
    }

    private fun hasRepoActions(
        canonicalGranted: Set<String>,
        collection: String,
        requiredActions: Set<String>,
    ): Boolean {
        val coveredActions = HashSet<String>()
        for (scope in canonicalGranted) {
            val parsed = parseStructuredScope(scope) ?: continue
            if (parsed.prefix != "repo") continue
            val collections = buildList {
                parsed.positional?.let { add(it) }
                parsed.params["collection"]?.let { addAll(it) }
            }
            if (collection !in collections && "*" !in collections) continue
            val actions = parsed.params["action"].orEmpty()
            if (actions.isEmpty()) {
                coveredActions.addAll(DEFAULT_REPO_ACTIONS)
            } else {
                coveredActions.addAll(actions)
            }
        }
        return requiredActions.all { it in coveredActions }
    }

    private fun hasBlobAccept(canonicalGranted: Set<String>, requiredMime: String): Boolean {
        for (scope in canonicalGranted) {
            val parsed = parseStructuredScope(scope) ?: continue
            if (parsed.prefix != "blob") continue
            val accepts = buildList {
                parsed.positional?.let { add(it) }
                parsed.params["accept"]?.let { addAll(it) }
            }
            if (requiredMime in accepts || "*/*" in accepts) return true
        }
        return false
    }

    private data class ParsedScope(
        val prefix: String,
        val positional: String?,
        val params: Map<String, List<String>>,
    )

    private fun parseStructuredScope(raw: String): ParsedScope? {
        val qIdx = raw.indexOf('?')
        val cIdx = raw.indexOf(':')
        val prefixEnd = when {
            qIdx == -1 && cIdx == -1 -> -1
            qIdx == -1 -> cIdx
            cIdx == -1 -> qIdx
            else -> minOf(qIdx, cIdx)
        }
        if (prefixEnd == -1) return null

        val prefix = raw.substring(0, prefixEnd)
        val positional = if (cIdx != -1 && (qIdx == -1 || cIdx < qIdx)) {
            val part = if (qIdx == -1) raw.substring(cIdx + 1) else raw.substring(cIdx + 1, qIdx)
            decodeComponent(part).takeIf { it.isNotEmpty() }
        } else {
            null
        }

        val params = LinkedHashMap<String, MutableList<String>>()
        if (qIdx != -1 && qIdx < raw.length - 1) {
            for (pair in raw.substring(qIdx + 1).split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val key = decodeComponent(pair.substring(0, eq))
                val value = decodeComponent(pair.substring(eq + 1))
                params.getOrPut(key) { mutableListOf() }.add(value)
            }
        }
        return ParsedScope(prefix = prefix, positional = positional, params = params)
    }

    private fun decodeComponent(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    /**
     * Normalizes `#` vs `%23` in `aud=` query params while preserving canonical scope strings.
     */
    fun canonicalizeScope(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if ("aud=" in trimmed) {
            val qIdx = trimmed.indexOf('?')
            if (qIdx != -1) {
                val head = trimmed.substring(0, qIdx)
                val query = trimmed.substring(qIdx + 1).split('&').joinToString("&") { pair ->
                    if (pair.startsWith("aud=")) {
                        "aud=" + pair.removePrefix("aud=").replace("#", "%23")
                    } else {
                        pair
                    }
                }
                return "$head?$query"
            }
        }
        return trimmed
    }
}
