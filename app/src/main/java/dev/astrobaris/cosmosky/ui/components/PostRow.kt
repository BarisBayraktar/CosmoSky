package dev.astrobaris.cosmosky.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.astrobaris.cosmosky.data.AtProtoTextUtils
import dev.astrobaris.cosmosky.data.EmbedImageView
import dev.astrobaris.cosmosky.data.FeedItem
import dev.astrobaris.cosmosky.data.PostView
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors

data class PostActionCallbacks(
    val onOpenThread: (String) -> Unit,
    val onOpenProfile: (String) -> Unit,
    val onReplyClick: (PostView) -> Unit,
    val onRepostClick: (PostView) -> Unit,
    val onQuoteClick: (PostView) -> Unit = {},
    val onLikeClick: (PostView) -> Unit,
    val onBookmarkClick: (PostView) -> Unit = {},
    val onShareClick: (PostView) -> Unit,
    val onDeleteClick: (PostView) -> Unit = {},
    val onCopyText: (String) -> Unit = {},
    val onLinkClick: (String) -> Unit,
    val onHashtagClick: (String) -> Unit,
    val onImageClick: (EmbedImageView) -> Unit,
)

/**
 * Single reusable PostView renderer shared across Home, Profile, Search, and Thread.
 */
@Composable
fun FeedPostRow(
    item: FeedItem,
    callbacks: PostActionCallbacks,
    modifier: Modifier = Modifier,
    currentUserDid: String? = null,
    pinnedPostUri: String? = null,
    showDivider: Boolean = true,
) {
    val parentPost = remember(item.reply) { item.reply?.parentPost }
    val repostedBy = remember(item.reason) { if (item.reason?.isRepost == true) item.reason.by else null }
    val isPinned = item.reason?.isPin == true ||
        item.post.viewer?.pinned == true ||
        (pinnedPostUri != null && pinnedPostUri == item.post.uri)

    PostCard(
        post = item.post,
        callbacks = callbacks,
        currentUserDid = currentUserDid,
        modifier = modifier,
        repostedByLabel = repostedBy?.label,
        repostedByDid = repostedBy?.did,
        isPinned = isPinned,
        replyToHandle = parentPost?.author?.handle,
        showDivider = showDivider,
    )
}

@Composable
fun PostRow(
    post: PostView,
    callbacks: PostActionCallbacks,
    modifier: Modifier = Modifier,
    currentUserDid: String? = null,
    repostedByLabel: String? = null,
    repostedByDid: String? = null,
    isPinned: Boolean = false,
    replyToHandle: String? = null,
    showThreadLineBelow: Boolean = false,
    showThreadLineAbove: Boolean = false,
    showDivider: Boolean = true,
) {
    PostCard(
        post = post,
        callbacks = callbacks,
        currentUserDid = currentUserDid,
        modifier = modifier,
        repostedByLabel = repostedByLabel,
        repostedByDid = repostedByDid,
        isPinned = isPinned,
        replyToHandle = replyToHandle,
        showThreadLineBelow = showThreadLineBelow,
        showThreadLineAbove = showThreadLineAbove,
        isFocusedDetail = false,
        showDivider = showDivider,
    )
}

@Composable
fun FocusedThreadPost(
    post: PostView,
    callbacks: PostActionCallbacks,
    modifier: Modifier = Modifier,
    currentUserDid: String? = null,
) {
    PostCard(
        post = post,
        callbacks = callbacks,
        currentUserDid = currentUserDid,
        modifier = modifier,
        isFocusedDetail = true,
        showDivider = true,
    )
}

@Composable
fun PostCard(
    post: PostView,
    callbacks: PostActionCallbacks,
    modifier: Modifier = Modifier,
    currentUserDid: String? = null,
    repostedByLabel: String? = null,
    repostedByDid: String? = null,
    isPinned: Boolean = false,
    replyToHandle: String? = null,
    showThreadLineBelow: Boolean = false,
    showThreadLineAbove: Boolean = false,
    isFocusedDetail: Boolean = false,
    showDivider: Boolean = true,
) {
    val extended = LocalCosmoSkyColors.current
    val parsedEmbed = remember(post.embed) { post.parsedEmbed }
    val warningLabels = remember(post.labels) { post.visibleWarningLabels() }
    var revealLabeledContent by remember(post.uri) { mutableStateOf(false) }

    if (isFocusedDetail) {
        val detailTime = remember(post.effectiveTimestamp) {
            AtProtoTextUtils.formatDetailTimestamp(post.effectiveTimestamp)
        }
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { callbacks.onOpenProfile(post.author.did) },
            ) {
                UserAvatar(
                    avatarUrl = post.author.safeAvatarUrl,
                    label = post.author.label,
                    size = 46.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = post.author.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "@${post.author.handle}",
                        style = MaterialTheme.typography.bodySmall,
                        color = extended.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (warningLabels.isNotEmpty() && !revealLabeledContent) {
                ContentWarningShield(
                    labels = warningLabels,
                    onShow = { revealLabeledContent = true },
                )
            } else {
                if (post.record.text.isNotBlank()) {
                    RichPostText(
                        text = post.record.text,
                        facets = post.record.facets,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 23.sp),
                        onLinkClick = callbacks.onLinkClick,
                        onMentionClick = callbacks.onOpenProfile,
                        onHashtagClick = callbacks.onHashtagClick,
                    )
                }

                if (parsedEmbed != null) {
                    PostEmbedView(
                        embed = parsedEmbed,
                        onImageClick = callbacks.onImageClick,
                        onExternalLinkClick = callbacks.onLinkClick,
                        onQuotedPostClick = callbacks.onOpenThread,
                        onAuthorClick = callbacks.onOpenProfile,
                    )
                }
            }

            if (detailTime.isNotBlank()) {
                Text(
                    text = detailTime,
                    style = MaterialTheme.typography.bodySmall,
                    color = extended.mutedText,
                )
            }

            if (post.repostCount > 0 || post.quoteCount > 0 || post.likeCount > 0) {
                HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (post.repostCount > 0) {
                        StatLabel(count = post.repostCount, singular = "repost", plural = "reposts")
                    }
                    if (post.quoteCount > 0) {
                        StatLabel(count = post.quoteCount, singular = "quote", plural = "quotes")
                    }
                    if (post.likeCount > 0) {
                        StatLabel(count = post.likeCount, singular = "like", plural = "likes")
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)

            PostActionBar(
                post = post,
                isOwnPost = currentUserDid != null && currentUserDid == post.author.did,
                highlightLikePill = true,
                callbacks = callbacks,
            )
        }
        if (showDivider) {
            HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
        }
        return
    }

    val relativeTime = remember(post.effectiveTimestamp) {
        AtProtoTextUtils.formatRelativeTime(post.effectiveTimestamp)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable { callbacks.onOpenThread(post.uri) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 12.dp,
                    end = 12.dp,
                    top = if (showThreadLineAbove) 0.dp else 10.dp,
                    bottom = if (showThreadLineBelow) 2.dp else 8.dp,
                ),
        ) {
            if (isPinned) {
                ContextLabelRow(
                    icon = Icons.Filled.PushPin,
                    text = "Pinned",
                    onClick = null,
                )
            } else if (repostedByLabel != null) {
                ContextLabelRow(
                    icon = Icons.Filled.Repeat,
                    text = "Reposted by $repostedByLabel",
                    onClick = repostedByDid?.let { did -> { callbacks.onOpenProfile(did) } },
                )
            }

            val threadLineColor = extended.hairlineDivider
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val centerX = 21.dp.toPx()
                        val strokeWidth = 2.dp.toPx()
                        val topLineHeight = 10.dp.toPx()
                        val avatarSizePx = 42.dp.toPx()
                        if (showThreadLineAbove) {
                            drawLine(
                                color = threadLineColor,
                                start = Offset(centerX, 0f),
                                end = Offset(centerX, topLineHeight),
                                strokeWidth = strokeWidth,
                            )
                        }
                        if (showThreadLineBelow) {
                            val startY = (if (showThreadLineAbove) topLineHeight else 0f) + avatarSizePx + 4.dp.toPx()
                            if (size.height > startY) {
                                drawLine(
                                    color = threadLineColor,
                                    start = Offset(centerX, startY),
                                    end = Offset(centerX, size.height),
                                    strokeWidth = strokeWidth,
                                )
                            }
                        }
                    },
                verticalAlignment = Alignment.Top,
            ) {
                // Left avatar column (no IntrinsicSize.Min so aspectRatio embeds never corrupt Row height)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(42.dp),
                ) {
                    if (showThreadLineAbove) {
                        Spacer(Modifier.height(10.dp))
                    }
                    UserAvatar(
                        avatarUrl = post.author.safeAvatarUrl,
                        label = post.author.label,
                        size = 42.dp,
                        onClick = { callbacks.onOpenProfile(post.author.did) },
                    )
                }

                Spacer(Modifier.width(10.dp))

                // Main post content column
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = if (showThreadLineAbove) 8.dp else 0.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // Single-line Bluesky author header: Display Name @handle · 23h
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("post_header_${post.rkey}"),
                    ) {
                        Text(
                            text = post.author.label,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { callbacks.onOpenProfile(post.author.did) },
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "@${post.author.handle}",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp),
                            color = extended.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (relativeTime.isNotEmpty()) {
                            Text(
                                text = " · $relativeTime",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp),
                                color = extended.mutedText,
                                maxLines = 1,
                            )
                        }
                    }

                    if (replyToHandle != null && !showThreadLineAbove) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Reply,
                                contentDescription = null,
                                tint = extended.mutedText,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Replying to @$replyToHandle",
                                style = MaterialTheme.typography.labelMedium,
                                color = extended.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (warningLabels.isNotEmpty() && !revealLabeledContent) {
                        ContentWarningShield(
                            labels = warningLabels,
                            onShow = { revealLabeledContent = true },
                        )
                    } else {
                        if (post.record.text.isNotBlank()) {
                            RichPostText(
                                text = post.record.text,
                                facets = post.record.facets,
                                onLinkClick = callbacks.onLinkClick,
                                onMentionClick = callbacks.onOpenProfile,
                                onHashtagClick = callbacks.onHashtagClick,
                                onPlainTextClick = { callbacks.onOpenThread(post.uri) },
                            )
                        }

                        if (parsedEmbed != null) {
                            Spacer(Modifier.height(3.dp))
                            PostEmbedView(
                                embed = parsedEmbed,
                                onImageClick = callbacks.onImageClick,
                                onExternalLinkClick = callbacks.onLinkClick,
                                onQuotedPostClick = callbacks.onOpenThread,
                                onAuthorClick = callbacks.onOpenProfile,
                                modifier = Modifier.testTag("post_embed_${post.rkey}"),
                            )
                        }
                    }

                    Spacer(Modifier.height(2.dp))
                    PostActionBar(
                        post = post,
                        isOwnPost = currentUserDid != null && currentUserDid == post.author.did,
                        highlightLikePill = false,
                        callbacks = callbacks,
                        modifier = Modifier.testTag("post_actions_${post.rkey}"),
                    )
                }
            }
        }

        if (showDivider) {
            HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
        }
    }
}

@Composable
private fun ContentWarningShield(
    labels: List<String>,
    onShow: () -> Unit,
) {
    val extended = LocalCosmoSkyColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = extended.quoteCardBackground,
        border = BorderStroke(0.75.dp, extended.quoteCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = extended.mutedText,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = labels.joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            TextButton(onClick = onShow) {
                Text("Show")
            }
        }
    }
}

@Composable
private fun StatLabel(count: Int, singular: String, plural: String) {
    val extended = LocalCosmoSkyColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = AtProtoTextUtils.formatCompactCount(count),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = if (count == 1) singular else plural,
            style = MaterialTheme.typography.bodySmall,
            color = extended.mutedText,
        )
    }
}

@Composable
private fun ContextLabelRow(
    icon: ImageVector,
    text: String,
    onClick: (() -> Unit)?,
) {
    val extended = LocalCosmoSkyColors.current
    val mod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = mod
            .padding(start = 30.dp, bottom = 4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = extended.mutedText,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = extended.mutedText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PostActionBar(
    post: PostView,
    isOwnPost: Boolean,
    highlightLikePill: Boolean,
    callbacks: PostActionCallbacks,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCosmoSkyColors.current
    val isLiked = post.viewer?.like != null
    val isReposted = post.viewer?.repost != null
    val isBookmarked = post.viewer?.bookmarked == true
    var showRepostMenu by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 1. Reply
        PostActionItem(
            icon = Icons.Outlined.ChatBubbleOutline,
            count = post.replyCount,
            tint = extended.mutedText,
            description = "Reply (${post.replyCount})",
            onClick = { callbacks.onReplyClick(post) },
        )

        // 2. Repost / Quote menu
        Box {
            PostActionItem(
                icon = Icons.Filled.Repeat,
                count = post.repostCount + post.quoteCount,
                tint = if (isReposted) extended.repostActive else extended.mutedText,
                description = if (isReposted) "Repost options (${post.repostCount})" else "Repost or quote (${post.repostCount})",
                onClick = { showRepostMenu = true },
            )
            DropdownMenu(
                expanded = showRepostMenu,
                onDismissRequest = { showRepostMenu = false },
            ) {
                DropdownMenuItem(
                    text = { Text(if (isReposted) "Undo repost" else "Repost") },
                    leadingIcon = { Icon(Icons.Filled.Repeat, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        showRepostMenu = false
                        callbacks.onRepostClick(post)
                    },
                )
                DropdownMenuItem(
                    text = { Text("Quote post") },
                    leadingIcon = { Icon(Icons.Outlined.FormatQuote, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        showRepostMenu = false
                        callbacks.onQuoteClick(post)
                    },
                )
            }
        }

        // 3. Like (with subtle pill on detail view matching reference screenshot)
        val likeContent: @Composable () -> Unit = {
            PostActionItem(
                icon = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                count = post.likeCount,
                tint = if (isLiked) extended.likeActive else extended.mutedText,
                description = if (isLiked) "Unlike (${post.likeCount})" else "Like (${post.likeCount})",
                onClick = { callbacks.onLikeClick(post) },
            )
        }
        if (highlightLikePill && post.likeCount > 0) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Box(modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)) {
                    likeContent()
                }
            }
        } else {
            likeContent()
        }

        // 4. Bookmark
        PostActionItem(
            icon = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
            count = 0,
            tint = if (isBookmarked) MaterialTheme.colorScheme.primary else extended.mutedText,
            description = if (isBookmarked) "Remove bookmark" else "Bookmark post",
            onClick = { callbacks.onBookmarkClick(post) },
        )

        // 5. Share
        PostActionItem(
            icon = Icons.Outlined.Share,
            count = 0,
            tint = extended.mutedText,
            description = "Share post",
            onClick = { callbacks.onShareClick(post) },
        )

        // 6. Overflow menu (...)
        Box {
            PostActionItem(
                icon = Icons.Filled.MoreHoriz,
                count = 0,
                tint = extended.mutedText,
                description = "More post options",
                onClick = { showOverflowMenu = true },
            )
            DropdownMenu(
                expanded = showOverflowMenu,
                onDismissRequest = { showOverflowMenu = false },
            ) {
                if (post.record.text.isNotBlank()) {
                    DropdownMenuItem(
                        text = { Text("Copy post text") },
                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            showOverflowMenu = false
                            callbacks.onCopyText(post.record.text)
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text("Copy link to post") },
                    leadingIcon = { Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        showOverflowMenu = false
                        callbacks.onCopyText(post.shareUrl)
                    },
                )
                DropdownMenuItem(
                    text = { Text("Quote post") },
                    leadingIcon = { Icon(Icons.Outlined.FormatQuote, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        showOverflowMenu = false
                        callbacks.onQuoteClick(post)
                    },
                )
                DropdownMenuItem(
                    text = { Text("View @${post.author.handle}") },
                    leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        showOverflowMenu = false
                        callbacks.onOpenProfile(post.author.did)
                    },
                )
                if (isOwnPost) {
                    DropdownMenuItem(
                        text = { Text("Delete post", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = {
                            showOverflowMenu = false
                            callbacks.onDeleteClick(post)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PostActionItem(
    icon: ImageVector,
    count: Int,
    tint: Color,
    description: String,
    onClick: () -> Unit,
) {
    val label = remember(count) { AtProtoTextUtils.formatCompactCount(count) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .widthIn(min = 36.dp)
            .heightIn(min = 36.dp)
            .semantics { contentDescription = description }
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
        if (label.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = tint,
                maxLines = 1,
            )
        }
    }
}
