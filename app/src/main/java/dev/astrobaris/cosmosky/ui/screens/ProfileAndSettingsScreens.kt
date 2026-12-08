package dev.astrobaris.cosmosky.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.astrobaris.cosmosky.AppContainer
import dev.astrobaris.cosmosky.data.AtProtoTextUtils
import dev.astrobaris.cosmosky.data.FeedItem
import dev.astrobaris.cosmosky.data.Profile
import dev.astrobaris.cosmosky.data.extractProfileLinks
import dev.astrobaris.cosmosky.ui.components.FeedPostRow
import dev.astrobaris.cosmosky.ui.components.PostActionCallbacks
import dev.astrobaris.cosmosky.ui.components.RichPostText
import dev.astrobaris.cosmosky.ui.components.UserAvatar
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors

enum class ProfileFeedTab(val title: String, val filter: String) {
    POSTS("Posts", "posts_no_replies"),
    REPLIES("Replies", "posts_with_replies"),
    MEDIA("Media", "posts_with_media"),
    VIDEOS("Videos", "posts_with_video"),
    LIKES("Likes", "likes"),
}

data class ProfileUiState(
    val actor: String = "",
    val fallbackHandle: String? = null,
    val profile: Profile? = null,
    val activeTab: ProfileFeedTab = ProfileFeedTab.POSTS,
    val posts: List<FeedItem> = emptyList(),
    val cursor: String? = null,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val isFollowBusy: Boolean = false,
    val error: String? = null,
) {
    /**
     * Never exposes raw DID as display name when a resolved/cached profile or handle exists.
     */
    val displayTitle: String
        get() = profile?.label
            ?: fallbackHandle?.takeIf { it.isNotBlank() }?.let { "@$it" }
            ?: if (actor.startsWith("did:")) "Profile" else "@$actor"

    val displayHandle: String?
        get() = profile?.handle?.takeIf { it.isNotBlank() }
            ?: fallbackHandle?.takeIf { it.isNotBlank() }
            ?: actor.takeIf { it.isNotBlank() && !it.startsWith("did:") }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    state: ProfileUiState,
    isOwnProfile: Boolean,
    currentUserDid: String?,
    listState: LazyListState,
    callbacks: PostActionCallbacks,
    onRefresh: () -> Unit,
    onSelectSubTab: (ProfileFeedTab) -> Unit,
    onLoadMore: () -> Unit,
    onToggleFollow: (Profile) -> Unit,
    onEditProfile: () -> Unit,
    onShareProfile: (String) -> Unit,
    onCopyHandle: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCosmoSkyColors.current
    val context = LocalContext.current
    val imageLoader = remember(context) { AppContainer.get(context).imageLoader }
    var showOverflowMenu by remember { mutableStateOf(false) }

    val tabs = remember(isOwnProfile) {
        if (isOwnProfile) {
            ProfileFeedTab.entries
        } else {
            listOf(ProfileFeedTab.POSTS, ProfileFeedTab.REPLIES, ProfileFeedTab.MEDIA, ProfileFeedTab.VIDEOS)
        }
    }

    val profileLinks = remember(state.profile?.description) {
        extractProfileLinks(state.profile?.description)
    }

    val shouldLoadMore by remember(state.cursor, state.isLoadingMore) {
        derivedStateOf {
            if (state.cursor == null || state.isLoadingMore) return@derivedStateOf false
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            layoutInfo.totalItemsCount > 2 && lastVisible >= layoutInfo.totalItemsCount - 4
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onLoadMore()
    }

    PullToRefreshBox(
        isRefreshing = state.isLoading && (state.profile != null || state.posts.isNotEmpty()),
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("profile_list"),
        ) {
            item(key = "profile_header") {
                val profile = state.profile
                val handleText = state.displayHandle
                val profileShareUrl = "https://bsky.app/profile/${handleText ?: state.actor}"
                val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                val bannerHeight = 124.dp + statusBarTop
                val avatarSize = 84.dp
                val avatarTopOffset = bannerHeight - 44.dp
                val actionsTopOffset = bannerHeight + 10.dp

                Column(modifier = Modifier.fillMaxWidth()) {
                    // Edge-to-edge banner extending seamlessly behind status bar + overlapping circular avatar
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(bannerHeight)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                        ) {
                            profile?.safeBannerUrl?.let { bannerUrl ->
                                AsyncImage(
                                    model = ImageRequest.Builder(context).data(bannerUrl).crossfade(true).build(),
                                    imageLoader = imageLoader,
                                    contentDescription = "Profile banner",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            // Subtle top scrim so status bar icons & back button stay crisp over bright banners
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(statusBarTop + 36.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Black.copy(alpha = 0.30f),
                                                Color.Transparent,
                                            ),
                                        ),
                                    ),
                            )

                            if (onBack != null) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.55f),
                                    contentColor = Color.White,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .statusBarsPadding()
                                        .padding(10.dp)
                                        .size(38.dp)
                                        .align(Alignment.TopStart),
                                ) {
                                    IconButton(onClick = onBack) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "Back",
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // Overlapping circular avatar with clean background cutout ring
                        Box(
                            modifier = Modifier
                                .padding(start = 16.dp, top = avatarTopOffset)
                                .size(avatarSize + 8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.background)
                                .border(4.dp, MaterialTheme.colorScheme.background, CircleShape)
                                .padding(4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            UserAvatar(
                                avatarUrl = profile?.safeAvatarUrl,
                                label = state.displayTitle,
                                size = avatarSize,
                            )
                        }

                        // Action buttons right-aligned below banner with balanced height & spacing
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(end = 16.dp, top = actionsTopOffset),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (isOwnProfile) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(0.5.dp, extended.quoteCardBorder),
                                    modifier = Modifier
                                        .heightIn(min = 36.dp)
                                        .testTag("profile_edit_button")
                                        .clickable(onClick = onEditProfile),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    ) {
                                        Text(
                                            text = "Edit Profile",
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                    }
                                }
                            } else if (profile != null) {
                                val isFollowing = profile.viewer?.following != null
                                if (isFollowing) {
                                    OutlinedButton(
                                        onClick = { onToggleFollow(profile) },
                                        enabled = !state.isFollowBusy,
                                        shape = RoundedCornerShape(20.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                        modifier = Modifier.heightIn(min = 36.dp),
                                    ) {
                                        Text("Following")
                                    }
                                } else {
                                    Button(
                                        onClick = { onToggleFollow(profile) },
                                        enabled = !state.isFollowBusy,
                                        shape = RoundedCornerShape(20.dp),
                                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                                        modifier = Modifier.heightIn(min = 36.dp),
                                    ) {
                                        Text("Follow")
                                    }
                                }
                            }

                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(0.5.dp, extended.quoteCardBorder),
                                modifier = Modifier
                                    .size(36.dp)
                                    .clickable { onShareProfile(profileShareUrl) },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Outlined.Share,
                                        contentDescription = "Share profile",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }

                            Box {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(0.5.dp, extended.quoteCardBorder),
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clickable { showOverflowMenu = true },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.MoreHoriz,
                                            contentDescription = "Profile options",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = showOverflowMenu,
                                    onDismissRequest = { showOverflowMenu = false },
                                ) {
                                    if (isOwnProfile) {
                                        DropdownMenuItem(
                                            text = { Text("Settings") },
                                            leadingIcon = { Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                            onClick = {
                                                showOverflowMenu = false
                                                onOpenSettings()
                                            },
                                        )
                                    }
                                    handleText?.let { h ->
                                        DropdownMenuItem(
                                            text = { Text("Copy handle (@$h)") },
                                            leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                            onClick = {
                                                showOverflowMenu = false
                                                onCopyHandle("@$h")
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Share profile link") },
                                        leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            showOverflowMenu = false
                                            onShareProfile(profileShareUrl)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // Display name, @handle, stats, bio, real profile links
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = state.displayTitle,
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, lineHeight = 30.sp),
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("profile_display_name"),
                        )
                        if (handleText != null) {
                            Text(
                                text = "@$handleText",
                                style = MaterialTheme.typography.bodyMedium,
                                color = extended.mutedText,
                            )
                        }

                        if (profile != null) {
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                ProfileMetric(profile.followersCount ?: 0, "followers")
                                ProfileMetric(profile.followsCount ?: 0, "following")
                                ProfileMetric(profile.postsCount ?: 0, "posts")
                            }

                            if (!profile.description.isNullOrBlank()) {
                                Spacer(Modifier.height(6.dp))
                                RichPostText(
                                    text = profile.description,
                                    facets = emptyList(),
                                    onLinkClick = callbacks.onLinkClick,
                                    onMentionClick = callbacks.onOpenProfile,
                                    onHashtagClick = callbacks.onHashtagClick,
                                )
                            }

                            if (profileLinks.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    profileLinks.forEach { link ->
                                        Surface(
                                            shape = RoundedCornerShape(18.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            border = BorderStroke(0.5.dp, extended.quoteCardBorder),
                                            modifier = Modifier.clickable { callbacks.onLinkClick(link.url) },
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            ) {
                                                Text(
                                                    text = link.label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Icon(
                                                    imageVector = Icons.Outlined.NorthEast,
                                                    contentDescription = null,
                                                    tint = extended.mutedText,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Natural-width scrollable profile tab strip (eliminates accidental 90dp Material clipping)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        tabs.forEach { tab ->
                            val isSelected = tab == state.activeTab
                            Column(
                                modifier = Modifier
                                    .width(IntrinsicSize.Max)
                                    .clickable { onSelectSubTab(tab) }
                                    .padding(horizontal = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = tab.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else extended.mutedText,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(vertical = 11.dp),
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(2.5.dp)
                                        .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                                        .background(
                                            if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        ),
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                }
            }

            if (state.isLoading && state.posts.isEmpty()) {
                item(key = "profile_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(36.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (state.posts.isEmpty()) {
                item(key = "profile_empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(36.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = state.error ?: "No posts yet.",
                            color = extended.mutedText,
                        )
                    }
                }
            } else {
                items(
                    items = state.posts,
                    key = { "${state.activeTab.name}_${it.stableKey}" },
                ) { item ->
                    FeedPostRow(
                        item = item,
                        callbacks = callbacks,
                        currentUserDid = currentUserDid,
                        pinnedPostUri = state.profile?.pinnedPost?.uri,
                    )
                }

                if (state.isLoadingMore) {
                    item(key = "profile_loading_more") {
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
private fun ProfileMetric(count: Int, label: String) {
    val extended = LocalCosmoSkyColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = AtProtoTextUtils.formatCompactCount(count).ifEmpty { "0" },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = extended.mutedText,
        )
    }
}
