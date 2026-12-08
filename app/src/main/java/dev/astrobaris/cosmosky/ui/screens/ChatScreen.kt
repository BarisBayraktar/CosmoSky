package dev.astrobaris.cosmosky.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.astrobaris.cosmosky.data.AtProtoTextUtils
import dev.astrobaris.cosmosky.data.ChatMessageView
import dev.astrobaris.cosmosky.data.ConvoView
import dev.astrobaris.cosmosky.oauth.CosmoSkyCapability
import dev.astrobaris.cosmosky.ui.components.UserAvatar
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors

data class ChatUiState(
    val isLoadingConvos: Boolean = false,
    val convos: List<ConvoView> = emptyList(),
    val activeConvo: ConvoView? = null,
    val isLoadingMessages: Boolean = false,
    val messages: List<ChatMessageView> = emptyList(),
    val isSending: Boolean = false,
)

@Composable
fun ChatTabScreen(
    hasChatPermission: Boolean,
    myDid: String,
    state: ChatUiState,
    listState: LazyListState,
    onGrantChatPermission: () -> Unit,
    onRefreshConvos: () -> Unit,
    onOpenConvo: (ConvoView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCosmoSkyColors.current

    if (!hasChatPermission) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Outlined.Forum,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Direct Messages",
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = CosmoSkyCapability.DIRECT_MESSAGES.permissionPrompt,
                style = MaterialTheme.typography.bodyMedium,
                color = extended.mutedText,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = onGrantChatPermission,
                shape = RoundedCornerShape(20.dp),
            ) {
                Text("Enable Chat")
            }
        }
        return
    }

    if (state.isLoadingConvos && state.convos.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }

    if (state.convos.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "No conversations yet.",
                style = MaterialTheme.typography.bodyLarge,
                color = extended.mutedText,
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onRefreshConvos, shape = RoundedCornerShape(20.dp)) {
                Text("Refresh")
            }
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
    ) {
        items(
            items = state.convos,
            key = { it.id },
        ) { convo ->
            val peer = convo.otherMember(myDid)
            val preview = convo.lastMessageText() ?: "Open conversation"
            val rel = convo.lastMessageSentAt()?.let { AtProtoTextUtils.formatRelativeTime(it) }.orEmpty()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenConvo(convo) }
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UserAvatar(
                    avatarUrl = peer?.safeAvatarUrl,
                    label = peer?.label ?: "Chat",
                    size = 44.dp,
                )
                Spacer(Modifier.width(10.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = peer?.label ?: "Conversation",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (convo.unreadCount > 0) FontWeight.Bold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (rel.isNotEmpty()) {
                            Text(
                                text = rel,
                                style = MaterialTheme.typography.labelSmall,
                                color = extended.mutedText,
                            )
                        }
                    }
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (convo.unreadCount > 0) MaterialTheme.colorScheme.onSurface else extended.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationDetailScreen(
    convo: ConvoView,
    myDid: String,
    messages: List<ChatMessageView>,
    isLoading: Boolean,
    isSending: Boolean,
    onSendMessage: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCosmoSkyColors.current
    val peer = remember(convo, myDid) { convo.otherMember(myDid) }
    var draft by remember { mutableStateOf("") }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable(enabled = peer != null) {
                                peer?.let { onOpenProfile(it.did) }
                            },
                        ) {
                            UserAvatar(
                                avatarUrl = peer?.safeAvatarUrl,
                                label = peer?.label ?: "Chat",
                                size = 32.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = peer?.label ?: "Chat",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                peer?.let {
                                    Text(
                                        text = "@${it.handle}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extended.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            Column(
                modifier = Modifier
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Write a message") },
                        shape = RoundedCornerShape(22.dp),
                        maxLines = 4,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    IconButton(
                        onClick = {
                            val trimmed = draft.trim()
                            if (trimmed.isNotEmpty()) {
                                onSendMessage(trimmed)
                                draft = ""
                            }
                        },
                        enabled = !isSending && draft.isNotBlank(),
                    ) {
                        if (isSending) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send message",
                                tint = if (draft.isNotBlank()) MaterialTheme.colorScheme.primary else extended.mutedText,
                            )
                        }
                    }
                }
            }
        },
    ) { pad ->
        if (isLoading && messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(pad),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                reverseLayout = true,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    items = messages,
                    key = { "${it.id}_${it.sentAt}" },
                ) { msg ->
                    val isMine = msg.sender.did == myDid
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
                    ) {
                        Surface(
                            color = if (isMine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.widthIn(max = 280.dp),
                        ) {
                            Text(
                                text = msg.text,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
