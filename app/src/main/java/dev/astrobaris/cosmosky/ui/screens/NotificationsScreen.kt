package dev.astrobaris.cosmosky.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.astrobaris.cosmosky.data.AtProtoTextUtils
import dev.astrobaris.cosmosky.data.NotificationItem
import dev.astrobaris.cosmosky.data.PostView
import dev.astrobaris.cosmosky.notifications.NotificationDeepLink
import dev.astrobaris.cosmosky.notifications.NotificationFormatter
import dev.astrobaris.cosmosky.ui.components.UserAvatar
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    notifications: List<NotificationItem>,
    subjectPosts: Map<String, PostView>,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    hasMore: Boolean,
    listState: LazyListState,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenThread: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCosmoSkyColors.current

    val shouldLoadMore by remember(hasMore, isLoadingMore) {
        derivedStateOf {
            if (!hasMore || isLoadingMore) return@derivedStateOf false
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            layoutInfo.totalItemsCount > 0 && lastVisible >= layoutInfo.totalItemsCount - 5
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onLoadMore()
    }

    PullToRefreshBox(
        isRefreshing = isLoading && notifications.isNotEmpty(),
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        if (notifications.isEmpty() && !isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No notifications yet.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = extended.mutedText,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("notifications_list"),
            ) {
                items(
                    items = notifications,
                    key = { "${it.uri}_${it.indexedAt}" },
                ) { notif ->
                    NotificationRow(
                        item = notif,
                        subjectPosts = subjectPosts,
                        onOpenThread = onOpenThread,
                        onOpenProfile = onOpenProfile,
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                }

                if (isLoadingMore) {
                    item(key = "notif_loading_more") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NotificationRow(
    item: NotificationItem,
    subjectPosts: Map<String, PostView>,
    onOpenThread: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCosmoSkyColors.current
    val formatted = remember(item, subjectPosts) { NotificationFormatter.format(item, subjectPosts) }
    val actionText = remember(item.reason) { NotificationFormatter.formatInAppActionText(item.reason) }
    val relTime = remember(item.indexedAt) { AtProtoTextUtils.formatRelativeTime(item.indexedAt) }
    val (reasonIcon, reasonTint) = notificationIconFor(item.reason, extended.likeActive, extended.repostActive, extended.followAccent, MaterialTheme.colorScheme.primary)

    val rowBackground = if (!item.isRead) extended.unreadHighlight else Color.Transparent

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(rowBackground)
            .clickable {
                when (val link = formatted.deepLink) {
                    is NotificationDeepLink.OpenThread -> onOpenThread(link.postUri)
                    is NotificationDeepLink.OpenProfile -> onOpenProfile(link.actorDid)
                    NotificationDeepLink.OpenNotifications -> onOpenProfile(item.author.did)
                }
            }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Left reason icon column (aligned like Bluesky)
        Box(
            modifier = Modifier
                .width(34.dp)
                .padding(top = 4.dp),
            contentAlignment = Alignment.TopEnd,
        ) {
            Icon(
                imageVector = reasonIcon,
                contentDescription = item.reason,
                tint = reasonTint,
                modifier = Modifier.size(20.dp),
            )
        }

        Spacer(Modifier.width(10.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                UserAvatar(
                    avatarUrl = item.author.safeAvatarUrl,
                    label = item.author.label,
                    size = 34.dp,
                    onClick = { onOpenProfile(item.author.did) },
                )
                Spacer(Modifier.weight(1f))
                if (!item.isRead) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .testTag("notif_unread_dot_${item.uri}"),
                    )
                }
                if (relTime.isNotEmpty()) {
                    Text(
                        text = relTime,
                        style = MaterialTheme.typography.labelSmall,
                        color = extended.mutedText,
                    )
                }
            }

            val headline = buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)) {
                    append(item.author.label)
                }
                append(" ")
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f))) {
                    append(actionText)
                }
            }
            Text(
                text = headline,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            formatted.contentText?.let { preview ->
                Spacer(Modifier.height(1.dp))
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.reason in setOf("reply", "mention", "quote", "subscribed-post")) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        extended.mutedText
                    },
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun notificationIconFor(
    reason: String,
    likeColor: Color,
    repostColor: Color,
    followColor: Color,
    primaryColor: Color,
): Pair<ImageVector, Color> = when (reason) {
    "like", "like-via-repost" -> Icons.Filled.Favorite to likeColor
    "repost", "repost-via-repost" -> Icons.Filled.Repeat to repostColor
    "follow", "starterpack-joined" -> Icons.Filled.PersonAdd to followColor
    "reply" -> Icons.AutoMirrored.Filled.Reply to primaryColor
    "mention" -> Icons.Filled.AlternateEmail to primaryColor
    "quote" -> Icons.Filled.FormatQuote to primaryColor
    "verified" -> Icons.Filled.Verified to followColor
    else -> Icons.Filled.Notifications to primaryColor
}
