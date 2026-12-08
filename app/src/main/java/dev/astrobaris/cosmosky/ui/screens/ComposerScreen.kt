package dev.astrobaris.cosmosky.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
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
import dev.astrobaris.cosmosky.data.PostView
import dev.astrobaris.cosmosky.data.Profile
import dev.astrobaris.cosmosky.data.ReplyGateRule
import dev.astrobaris.cosmosky.ui.components.UserAvatar
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors
import java.util.Locale

data class ComposerImageAttachment(
    val uri: Uri,
    val altText: String = "",
)

data class ComposerVideoAttachment(
    val uri: Uri,
    val altText: String = "",
)

data class ComposerState(
    val isOpen: Boolean = false,
    val text: String = "",
    val replyTo: PostView? = null,
    val quotedPost: PostView? = null,
    val attachments: List<ComposerImageAttachment> = emptyList(),
    val videoAttachment: ComposerVideoAttachment? = null,
    val selectedLang: String = Locale.getDefault().language.takeIf { it.isNotBlank() } ?: "en",
    val selfLabels: Set<String> = emptySet(),
    val replyGateRule: ReplyGateRule = ReplyGateRule.EVERYONE,
    val isSubmitting: Boolean = false,
    val error: String? = null,
) {
    val graphemeCount: Int
        get() = AtProtoTextUtils.countGraphemes(text)

    val remainingGraphemes: Int
        get() = AtProtoTextUtils.MAX_POST_GRAPHEMES - graphemeCount

    val canSubmit: Boolean
        get() = !isSubmitting &&
            (text.isNotBlank() || attachments.isNotEmpty() || videoAttachment != null || quotedPost != null) &&
            remainingGraphemes >= 0
}

private val COMPOSER_LANGUAGES = listOf(
    "en" to "English",
    "tr" to "Türkçe",
    "de" to "Deutsch",
    "fr" to "Français",
    "es" to "Español",
    "it" to "Italiano",
    "pt" to "Português",
    "ja" to "日本語",
)

private val CONTENT_WARNING_OPTIONS = listOf(
    "sexual" to "Suggestive",
    "nudity" to "Nudity",
    "porn" to "Adult Content",
    "graphic-media" to "Graphic Media",
)

@Composable
fun ComposerScreen(
    state: ComposerState,
    currentUserProfile: Profile?,
    fallbackHandle: String,
    onTextChange: (String) -> Unit,
    onAttachImageClick: () -> Unit,
    onCameraClick: () -> Unit = {},
    onAttachVideoClick: () -> Unit = {},
    onRemoveAttachment: (Int) -> Unit,
    onRemoveVideo: () -> Unit = {},
    onRemoveQuote: () -> Unit = {},
    onUpdateAltText: (Int, String) -> Unit,
    onUpdateVideoAltText: (String) -> Unit = {},
    onSelectLanguage: (String) -> Unit = {},
    onToggleSelfLabel: (String) -> Unit = {},
    onSelectReplyGate: (ReplyGateRule) -> Unit = {},
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCosmoSkyColors.current
    val context = LocalContext.current
    val imageLoader = remember(context) { AppContainer.get(context).imageLoader }
    var editingAltIndex by remember { mutableStateOf<Int?>(null) }
    var editingVideoAlt by remember { mutableStateOf(false) }
    var altDraft by remember { mutableStateOf("") }
    var showLangMenu by remember { mutableStateOf(false) }
    var showLabelMenu by remember { mutableStateOf(false) }
    var showReplyGateMenu by remember { mutableStateOf(false) }

    if (editingAltIndex != null || editingVideoAlt) {
        AlertDialog(
            onDismissRequest = {
                editingAltIndex = null
                editingVideoAlt = false
            },
            title = { Text("Add media description (ALT)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Describe this media for people using screen readers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = extended.mutedText,
                    )
                    OutlinedTextField(
                        value = altDraft,
                        onValueChange = { if (it.length <= 1000) altDraft = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("composer_alt_input"),
                        placeholder = { Text("Descriptive ALT text") },
                        minLines = 3,
                        maxLines = 6,
                    )
                    Text(
                        text = "${altDraft.length}/1000",
                        style = MaterialTheme.typography.labelSmall,
                        color = extended.mutedText,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (editingVideoAlt) {
                            onUpdateVideoAltText(altDraft.trim())
                        } else {
                            editingAltIndex?.let { onUpdateAltText(it, altDraft.trim()) }
                        }
                        editingAltIndex = null
                        editingVideoAlt = false
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        editingAltIndex = null
                        editingVideoAlt = false
                    },
                ) { Text("Cancel") }
            },
        )
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("composer_screen"),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Top bar: Cancel + Post pill button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss, enabled = !state.isSubmitting) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge)
                }

                Button(
                    onClick = onSubmit,
                    enabled = state.canSubmit,
                    shape = RoundedCornerShape(20.dp),
                    contentPadding = ButtonDefaults.ContentPadding,
                    modifier = Modifier.testTag("composer_post_button"),
                ) {
                    if (state.isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(if (state.replyTo != null) "Reply" else "Post")
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                state.error?.let { err ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                // Reply context preview
                state.replyTo?.let { parent ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(42.dp),
                        ) {
                            UserAvatar(
                                avatarUrl = parent.author.safeAvatarUrl,
                                label = parent.author.label,
                                size = 38.dp,
                            )
                            Box(
                                modifier = Modifier
                                    .padding(vertical = 4.dp)
                                    .width(2.dp)
                                    .height(28.dp)
                                    .background(extended.hairlineDivider),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = parent.author.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "@${parent.author.handle}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extended.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (parent.record.text.isNotBlank()) {
                                Text(
                                    text = parent.record.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extended.mutedText,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }

                // User avatar + multiline text editor
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    UserAvatar(
                        avatarUrl = currentUserProfile?.safeAvatarUrl,
                        label = currentUserProfile?.label ?: fallbackHandle,
                        size = 42.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(top = 6.dp),
                    ) {
                        if (state.text.isEmpty()) {
                            Text(
                                text = if (state.replyTo != null) "Write your reply" else "What's up?",
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp),
                                color = extended.mutedText,
                            )
                        }
                        BasicTextField(
                            value = state.text,
                            onValueChange = onTextChange,
                            enabled = !state.isSubmitting,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 17.sp,
                                lineHeight = 23.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("composer_text_input"),
                        )
                    }
                }

                // Image attachments preview strip with ALT badges
                if (state.attachments.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        itemsIndexed(state.attachments) { idx, attachment ->
                            Box(
                                modifier = Modifier
                                    .size(136.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .border(0.5.dp, extended.quoteCardBorder, RoundedCornerShape(10.dp)),
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context).data(attachment.uri).build(),
                                    imageLoader = imageLoader,
                                    contentDescription = attachment.altText.ifBlank { "Attached image ${idx + 1}" },
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Surface(
                                    color = Color.Black.copy(alpha = 0.72f),
                                    contentColor = Color.White,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(26.dp)
                                        .clickable { onRemoveAttachment(idx) },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Filled.Close, contentDescription = "Remove image", modifier = Modifier.size(16.dp))
                                    }
                                }
                                val hasAlt = attachment.altText.isNotBlank()
                                Surface(
                                    color = if (hasAlt) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.75f),
                                    contentColor = if (hasAlt) MaterialTheme.colorScheme.onPrimary else Color.White,
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(6.dp)
                                        .testTag("composer_alt_button_$idx")
                                        .clickable {
                                            altDraft = attachment.altText
                                            editingVideoAlt = false
                                            editingAltIndex = idx
                                        },
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                    ) {
                                        if (hasAlt) {
                                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(12.dp))
                                            Spacer(Modifier.width(2.dp))
                                        }
                                        Text(
                                            text = if (hasAlt) "ALT" else "+ ALT",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Video attachment card
                state.videoAttachment?.let { vid ->
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = extended.quoteCardBackground,
                        border = BorderStroke(0.75.dp, extended.quoteCardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Videocam,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Video attached", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (vid.altText.isNotBlank()) "ALT: ${vid.altText}" else "Tap ALT to add description",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extended.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(
                                onClick = {
                                    altDraft = vid.altText
                                    editingAltIndex = null
                                    editingVideoAlt = true
                                },
                            ) {
                                Text(if (vid.altText.isNotBlank()) "Edit ALT" else "+ ALT")
                            }
                            IconButton(onClick = onRemoveVideo) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove video")
                            }
                        }
                    }
                }

                // Quoted post preview card
                state.quotedPost?.let { quoted ->
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = extended.quoteCardBackground,
                        border = BorderStroke(0.75.dp, extended.quoteCardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                UserAvatar(
                                    avatarUrl = quoted.author.safeAvatarUrl,
                                    label = quoted.author.label,
                                    size = 18.dp,
                                )
                                Text(
                                    text = quoted.author.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "@${quoted.author.handle}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extended.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = onRemoveQuote, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Filled.Close, contentDescription = "Remove quote", modifier = Modifier.size(16.dp))
                                }
                            }
                            if (quoted.record.text.isNotBlank()) {
                                Text(
                                    text = quoted.record.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Reply gate & self-label status chips above toolbar
            if (state.replyTo == null || state.selfLabels.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.replyTo == null) {
                        Box {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.clickable { showReplyGateMenu = true },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = state.replyGateRule.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = showReplyGateMenu,
                                onDismissRequest = { showReplyGateMenu = false },
                            ) {
                                ReplyGateRule.entries.forEach { rule ->
                                    DropdownMenuItem(
                                        text = { Text(if (rule == state.replyGateRule) "✓ ${rule.label}" else rule.label) },
                                        onClick = {
                                            onSelectReplyGate(rule)
                                            showReplyGateMenu = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (state.selfLabels.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f),
                        ) {
                            Text(
                                text = "Warning: ${state.selfLabels.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }

            // Bottom composer toolbar above IME
            HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onAttachImageClick,
                        enabled = !state.isSubmitting && state.videoAttachment == null && state.attachments.size < 4,
                        modifier = Modifier.testTag("composer_attach_image"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Image,
                            contentDescription = "Attach image",
                            tint = if (state.videoAttachment == null && state.attachments.size < 4) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                extended.mutedText
                            },
                        )
                    }
                    IconButton(
                        onClick = onCameraClick,
                        enabled = !state.isSubmitting && state.videoAttachment == null && state.attachments.size < 4,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoCamera,
                            contentDescription = "Take photo",
                            tint = if (state.videoAttachment == null && state.attachments.size < 4) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                extended.mutedText
                            },
                        )
                    }
                    IconButton(
                        onClick = onAttachVideoClick,
                        enabled = !state.isSubmitting && state.attachments.isEmpty() && state.videoAttachment == null,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Videocam,
                            contentDescription = "Attach video",
                            tint = if (state.attachments.isEmpty() && state.videoAttachment == null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                extended.mutedText
                            },
                        )
                    }
                    // Content warning / self-labels button
                    Box {
                        IconButton(onClick = { showLabelMenu = true }, enabled = !state.isSubmitting) {
                            Icon(
                                imageVector = Icons.Outlined.Shield,
                                contentDescription = "Content warnings",
                                tint = if (state.selfLabels.isNotEmpty()) MaterialTheme.colorScheme.primary else extended.mutedText,
                            )
                        }
                        DropdownMenu(
                            expanded = showLabelMenu,
                            onDismissRequest = { showLabelMenu = false },
                        ) {
                            CONTENT_WARNING_OPTIONS.forEach { (key, title) ->
                                val active = key in state.selfLabels
                                DropdownMenuItem(
                                    text = { Text(if (active) "✓ $title" else title) },
                                    onClick = {
                                        onToggleSelfLabel(key)
                                        showLabelMenu = false
                                    },
                                )
                            }
                        }
                    }
                    // Language selector
                    Box {
                        TextButton(onClick = { showLangMenu = true }, enabled = !state.isSubmitting) {
                            Icon(
                                imageVector = Icons.Outlined.Language,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = state.selectedLang.uppercase(Locale.ROOT),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        DropdownMenu(
                            expanded = showLangMenu,
                            onDismissRequest = { showLangMenu = false },
                        ) {
                            COMPOSER_LANGUAGES.forEach { (code, name) ->
                                DropdownMenuItem(
                                    text = { Text(if (code == state.selectedLang) "✓ $name" else name) },
                                    onClick = {
                                        onSelectLanguage(code)
                                        showLangMenu = false
                                    },
                                )
                            }
                        }
                    }
                }

                // Remaining grapheme counter + progress ring
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(end = 6.dp),
                ) {
                    val remaining = state.remainingGraphemes
                    val counterColor = when {
                        remaining < 0 -> MaterialTheme.colorScheme.error
                        remaining <= 20 -> Color(0xFFF59E0B)
                        else -> extended.mutedText
                    }
                    Text(
                        text = remaining.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = counterColor,
                        modifier = Modifier.testTag("composer_char_count"),
                    )
                    val progress = (state.graphemeCount.toFloat() / AtProtoTextUtils.MAX_POST_GRAPHEMES.toFloat())
                        .coerceIn(0f, 1f)
                    CircularProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.5.dp,
                        color = if (remaining < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        trackColor = extended.hairlineDivider,
                    )
                }
            }
        }
    }
}
