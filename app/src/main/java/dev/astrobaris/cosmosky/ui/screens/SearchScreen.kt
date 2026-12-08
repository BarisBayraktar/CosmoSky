package dev.astrobaris.cosmosky.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Interests
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.astrobaris.cosmosky.data.FeedGeneratorView
import dev.astrobaris.cosmosky.data.PostView
import dev.astrobaris.cosmosky.data.Profile
import dev.astrobaris.cosmosky.data.TrendingTopic
import dev.astrobaris.cosmosky.ui.components.PostActionCallbacks
import dev.astrobaris.cosmosky.ui.components.PostRow
import dev.astrobaris.cosmosky.ui.components.UserAvatar
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors

data class SearchUiState(
    val query: String = "",
    val activeSubTab: Int = 0, // 0 = Posts, 1 = People, 2 = Feeds
    val isLoading: Boolean = false,
    val posts: List<PostView> = emptyList(),
    val actors: List<Profile> = emptyList(),
    val feeds: List<FeedGeneratorView> = emptyList(),
    val hasSearched: Boolean = false,
    // Discover surface data (all from real ATProto APIs)
    val userInterests: List<String> = emptyList(),
    val trendingTopics: List<TrendingTopic> = emptyList(),
    val selectedTopic: String? = null,
    val isLoadingDiscover: Boolean = false,
    val suggestedAccounts: List<Profile> = emptyList(),
    val popularFeeds: List<FeedGeneratorView> = emptyList(),
    val busyFollowDids: Set<String> = emptySet(),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    state: SearchUiState,
    currentUserDid: String?,
    listState: LazyListState,
    callbacks: PostActionCallbacks,
    onQueryChange: (String) -> Unit,
    onSubTabChange: (Int) -> Unit,
    onSubmitSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onSelectTopic: (String?) -> Unit,
    onToggleFollow: (Profile) -> Unit,
    onOpenFeed: (FeedGeneratorView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCosmoSkyColors.current
    val keyboard = LocalSoftwareKeyboardController.current

    Column(modifier = modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            placeholder = { Text("Search posts, people, or feeds") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = onClearSearch) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    keyboard?.hide()
                    onSubmitSearch()
                },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("search_input"),
        )

        if (!state.hasSearched) {
            // Bluesky-style Discover surface (interests, suggested accounts, topic chips, skeletons, popular feeds)
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("discover_list"),
            ) {
                if (state.userInterests.isNotEmpty()) {
                    item(key = "discover_interests") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Interests,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = "Your interests",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                state.userInterests.forEach { interest ->
                                    val label = interest.replaceFirstChar { it.uppercase() }
                                    Surface(
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.clickable { onSelectTopic(interest) },
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                    }
                }

                if (state.trendingTopics.isNotEmpty()) {
                    item(key = "discover_trending") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Trending",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                state.trendingTopics.forEach { trend ->
                                    Surface(
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.clickable {
                                            onQueryChange(trend.label)
                                            onSubmitSearch()
                                        },
                                    ) {
                                        Text(
                                            text = trend.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                    }
                }

                // Suggested accounts header + topic chips
                item(key = "discover_suggested_header") {
                    val topicChips = buildList<Pair<String?, String>> {
                        add(null to "For You")
                        state.userInterests.forEach { tag ->
                            add(tag to tag.replaceFirstChar { it.uppercase() })
                        }
                        val defaults = listOf("Science", "Technology", "Education", "Art", "News")
                        defaults.forEach { d ->
                            if (state.userInterests.none { it.equals(d, ignoreCase = true) }) {
                                add(d.lowercase() to d)
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AccountCircle,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Suggested accounts",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(topicChips, key = { it.first ?: "for_you" }) { (topicKey, label) ->
                                val selected = state.selectedTopic == topicKey
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    border = BorderStroke(
                                        width = if (selected) 1.dp else 0.5.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else extended.quoteCardBorder,
                                    ),
                                    modifier = Modifier.clickable { onSelectTopic(topicKey) },
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (state.isLoadingDiscover && state.suggestedAccounts.isEmpty()) {
                    items(count = 4, key = { "discover_skeleton_$it" }) {
                        SuggestedAccountSkeletonRow()
                        HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                    }
                } else if (state.suggestedAccounts.isNotEmpty()) {
                    items(
                        items = state.suggestedAccounts,
                        key = { "suggested_${it.did}" },
                    ) { actor ->
                        ActorDiscoverRow(
                            actor = actor,
                            isOwnAccount = actor.did == currentUserDid,
                            isFollowBusy = actor.did in state.busyFollowDids,
                            onProfileClick = { callbacks.onOpenProfile(actor.did) },
                            onFollowClick = { onToggleFollow(actor) },
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                    }
                }

                // Popular Feeds section (real ATProto getPopularFeedGenerators)
                if (state.popularFeeds.isNotEmpty()) {
                    item(key = "discover_feeds_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tag,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Discover feeds",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    items(
                        items = state.popularFeeds.take(8),
                        key = { "popular_feed_${it.uri}" },
                    ) { feed ->
                        FeedGeneratorRow(feed = feed, onClick = { onOpenFeed(feed) })
                        HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                    }
                }
            }
            return
        }

        // Active Search Results Mode: Posts | People | Feeds
        TabRow(
            selectedTabIndex = state.activeSubTab,
            containerColor = MaterialTheme.colorScheme.background,
            divider = { HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider) },
        ) {
            Tab(selected = state.activeSubTab == 0, onClick = { onSubTabChange(0) }, text = { Text("Posts") })
            Tab(selected = state.activeSubTab == 1, onClick = { onSubTabChange(1) }, text = { Text("People") })
            Tab(selected = state.activeSubTab == 2, onClick = { onSubTabChange(2) }, text = { Text("Feeds") })
        }

        when {
            state.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            state.activeSubTab == 0 -> {
                if (state.posts.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No matching posts.", color = extended.mutedText)
                    }
                } else {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(items = state.posts, key = { "search_post_${it.uri}" }) { post ->
                            PostRow(post = post, callbacks = callbacks, currentUserDid = currentUserDid)
                        }
                    }
                }
            }
            state.activeSubTab == 1 -> {
                if (state.actors.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No matching people.", color = extended.mutedText)
                    }
                } else {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(items = state.actors, key = { "search_actor_${it.did}" }) { actor ->
                            ActorDiscoverRow(
                                actor = actor,
                                isOwnAccount = actor.did == currentUserDid,
                                isFollowBusy = actor.did in state.busyFollowDids,
                                onProfileClick = { callbacks.onOpenProfile(actor.did) },
                                onFollowClick = { onToggleFollow(actor) },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                        }
                    }
                }
            }
            else -> {
                if (state.feeds.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No matching feeds.", color = extended.mutedText)
                    }
                } else {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(items = state.feeds, key = { "search_feed_${it.uri}" }) { feed ->
                            FeedGeneratorRow(feed = feed, onClick = { onOpenFeed(feed) })
                            HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ActorDiscoverRow(
    actor: Profile,
    isOwnAccount: Boolean,
    isFollowBusy: Boolean,
    onProfileClick: () -> Unit,
    onFollowClick: () -> Unit,
) {
    val extended = LocalCosmoSkyColors.current
    val isFollowing = actor.viewer?.following != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onProfileClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            UserAvatar(
                avatarUrl = actor.safeAvatarUrl,
                label = actor.label,
                size = 44.dp,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = actor.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "@${actor.handle}",
                    style = MaterialTheme.typography.bodySmall,
                    color = extended.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!isOwnAccount) {
                Spacer(Modifier.width(8.dp))
                if (isFollowing) {
                    OutlinedButton(
                        onClick = onFollowClick,
                        enabled = !isFollowBusy,
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    ) {
                        Text("Following", style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    Button(
                        onClick = onFollowClick,
                        enabled = !isFollowBusy,
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Text("Follow", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        if (!actor.description.isNullOrBlank()) {
            Text(
                text = actor.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun FeedGeneratorRow(
    feed: FeedGeneratorView,
    onClick: () -> Unit,
) {
    val extended = LocalCosmoSkyColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.Top,
    ) {
        UserAvatar(
            avatarUrl = feed.avatar?.takeIf { it.startsWith("https://", ignoreCase = true) },
            label = feed.displayName,
            size = 40.dp,
        )
        Spacer(Modifier.width(10.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = feed.displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            feed.creator?.let { creator ->
                Text(
                    text = "Feed by @${creator.handle}",
                    style = MaterialTheme.typography.labelSmall,
                    color = extended.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!feed.description.isNullOrBlank()) {
                Text(
                    text = feed.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = extended.mutedText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun SuggestedAccountSkeletonRow() {
    val extended = LocalCosmoSkyColors.current
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeleton_alpha",
    )
    val barColor = extended.skeletonBase

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(alpha)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("discover_skeleton_row"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(barColor),
            )
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .width(180.dp)
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(barColor),
                )
                Box(
                    modifier = Modifier
                        .width(120.dp)
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(barColor),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(barColor),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(0.62f)
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(barColor),
        )
    }
}
