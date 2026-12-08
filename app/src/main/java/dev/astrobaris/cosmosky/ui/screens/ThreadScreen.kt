package dev.astrobaris.cosmosky.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.astrobaris.cosmosky.data.PostView
import dev.astrobaris.cosmosky.data.Profile
import dev.astrobaris.cosmosky.data.ThreadNode
import dev.astrobaris.cosmosky.ui.components.FocusedThreadPost
import dev.astrobaris.cosmosky.ui.components.PostActionCallbacks
import dev.astrobaris.cosmosky.ui.components.PostRow
import dev.astrobaris.cosmosky.ui.components.UserAvatar
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors

enum class ThreadReplySort(val label: String) {
    OLDEST("Oldest first"),
    NEWEST("Newest first"),
    MOST_LIKED("Most liked"),
}

data class ThreadUiState(
    val postUri: String,
    val isLoading: Boolean = true,
    val rootNode: ThreadNode? = null,
    val error: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadScreen(
    state: ThreadUiState,
    currentUserProfile: Profile?,
    currentUserDid: String?,
    fallbackHandle: String,
    callbacks: PostActionCallbacks,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCosmoSkyColors.current
    val focusedNode = state.rootNode as? ThreadNode.Post
    var replySort by remember { mutableStateOf(ThreadReplySort.OLDEST) }
    var showSortMenu by remember { mutableStateOf(false) }

    val parents = remember(focusedNode) {
        buildList<PostView> {
            var cursor = focusedNode?.parent
            while (cursor is ThreadNode.Post) {
                add(cursor.post)
                cursor = cursor.parent
            }
        }.asReversed()
    }

    val flatReplies = remember(focusedNode, replySort) {
        val topReplies = focusedNode?.replies.orEmpty().filterIsInstance<ThreadNode.Post>()
        val sorted = when (replySort) {
            ThreadReplySort.OLDEST -> topReplies.sortedBy { it.post.effectiveTimestamp }
            ThreadReplySort.NEWEST -> topReplies.sortedByDescending { it.post.effectiveTimestamp }
            ThreadReplySort.MOST_LIKED -> topReplies.sortedByDescending { it.post.likeCount }
        }
        buildList<Pair<PostView, Boolean>> {
            sorted.forEach { node ->
                add(node.post to false)
                val firstSub = node.replies.firstOrNull() as? ThreadNode.Post
                if (firstSub != null) {
                    add(firstSub.post to true)
                }
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Post", style = MaterialTheme.typography.titleMedium) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(Icons.Filled.Tune, contentDescription = "Sort replies")
                            }
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false },
                            ) {
                                ThreadReplySort.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (option == replySort) "✓ ${option.label}" else option.label,
                                            )
                                        },
                                        onClick = {
                                            replySort = option
                                            showSortMenu = false
                                        },
                                    )
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
                HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
            }
        },
        bottomBar = {
            if (focusedNode != null) {
                Column(modifier = Modifier.navigationBarsPadding()) {
                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { callbacks.onReplyClick(focusedNode.post) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UserAvatar(
                            avatarUrl = currentUserProfile?.safeAvatarUrl,
                            label = currentUserProfile?.label ?: fallbackHandle,
                            size = 30.dp,
                        )
                        Spacer(Modifier.width(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = "Write your reply",
                                style = MaterialTheme.typography.bodyMedium,
                                color = extended.mutedText,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        },
    ) { pad ->
        when {
            state.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(pad),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
            state.error != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(pad)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = state.error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            state.rootNode is ThreadNode.NotFound -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(pad),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Post not found.", color = extended.mutedText)
                }
            }
            state.rootNode is ThreadNode.Blocked -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(pad),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("This post is from a blocked account.", color = extended.mutedText)
                }
            }
            focusedNode != null -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(pad),
                ) {
                    items(
                        items = parents,
                        key = { "parent_${it.uri}" },
                    ) { parentPost ->
                        PostRow(
                            post = parentPost,
                            callbacks = callbacks,
                            currentUserDid = currentUserDid,
                            showThreadLineBelow = true,
                            showThreadLineAbove = parentPost != parents.first(),
                            showDivider = false,
                        )
                    }

                    item(key = "focused_${focusedNode.post.uri}") {
                        FocusedThreadPost(
                            post = focusedNode.post,
                            callbacks = callbacks,
                            currentUserDid = currentUserDid,
                        )
                    }

                    if (flatReplies.isEmpty()) {
                        item(key = "no_replies") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 28.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "No replies yet.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = extended.mutedText,
                                )
                            }
                        }
                    } else {
                        items(
                            items = flatReplies,
                            key = { (replyPost, isChild) -> "reply_${isChild}_${replyPost.uri}" },
                        ) { (replyPost, isChild) ->
                            PostRow(
                                post = replyPost,
                                callbacks = callbacks,
                                currentUserDid = currentUserDid,
                                showThreadLineAbove = isChild,
                                showDivider = true,
                            )
                        }
                    }
                }
            }
        }
    }
}
