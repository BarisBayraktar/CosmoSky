package dev.astrobaris.cosmosky.ui.screens

import android.net.Uri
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.astrobaris.cosmosky.AppContainer
import dev.astrobaris.cosmosky.ui.components.UserAvatar
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors

data class EditableProfileLink(
    val localId: String,
    val existingUri: String? = null,
    val title: String = "",
    val url: String = "",
    val existingIconUrl: String? = null,
)

data class EditProfileState(
    val isOpen: Boolean = false,
    val displayName: String = "",
    val description: String = "",
    val existingAvatarUrl: String? = null,
    val existingBannerUrl: String? = null,
    val newAvatarUri: Uri? = null,
    val newBannerUri: Uri? = null,
    val links: List<EditableProfileLink> = emptyList(),
    val originalLinkUris: Set<String> = emptySet(),
    val isSaving: Boolean = false,
    val error: String? = null,
)

@Composable
fun EditProfileScreen(
    state: EditProfileState,
    handle: String,
    onDisplayNameChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onPickAvatar: () -> Unit,
    onPickBanner: () -> Unit,
    onAddLink: () -> Unit = {},
    onUpdateLink: (String, String, String) -> Unit = { _, _, _ -> },
    onRemoveLink: (String) -> Unit = {},
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCosmoSkyColors.current
    val context = LocalContext.current
    val imageLoader = remember(context) { AppContainer.get(context).imageLoader }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss, enabled = !state.isSaving) {
                    Text("Cancel")
                }
                Text("Edit Profile", style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = onSave,
                    enabled = !state.isSaving,
                    shape = RoundedCornerShape(20.dp),
                ) {
                    if (state.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text("Save")
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                state.error?.let { err ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                    ) {
                        Text(err, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                    }
                }

                // Editable banner + overlapping editable avatar
                Box(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(132.dp)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .clickable(enabled = !state.isSaving, onClick = onPickBanner),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bannerModel: Any? = state.newBannerUri ?: state.existingBannerUrl
                        if (bannerModel != null) {
                            AsyncImage(
                                model = ImageRequest.Builder(context).data(bannerModel).crossfade(true).build(),
                                imageLoader = imageLoader,
                                contentDescription = "Banner preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Surface(
                            color = Color.Black.copy(alpha = 0.58f),
                            contentColor = Color.White,
                            shape = CircleShape,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.PhotoCamera,
                                    contentDescription = "Change banner",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .padding(start = 16.dp, top = 88.dp)
                            .size(82.dp)
                            .clip(CircleShape)
                            .border(3.dp, MaterialTheme.colorScheme.background, CircleShape)
                            .clickable(enabled = !state.isSaving, onClick = onPickAvatar),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (state.newAvatarUri != null) {
                            AsyncImage(
                                model = ImageRequest.Builder(context).data(state.newAvatarUri).build(),
                                imageLoader = imageLoader,
                                contentDescription = "New avatar preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            UserAvatar(
                                avatarUrl = state.existingAvatarUrl,
                                label = state.displayName.ifBlank { handle },
                                size = 82.dp,
                            )
                        }
                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            contentColor = Color.White,
                            shape = CircleShape,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.PhotoCamera,
                                    contentDescription = "Change avatar",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    OutlinedTextField(
                        value = state.displayName,
                        onValueChange = { if (it.length <= 64) onDisplayNameChange(it) },
                        label = { Text("Display Name") },
                        singleLine = true,
                        enabled = !state.isSaving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.description,
                        onValueChange = { if (it.length <= 256) onDescriptionChange(it) },
                        label = { Text("Bio") },
                        minLines = 3,
                        maxLines = 6,
                        enabled = !state.isSaving,
                        supportingText = { Text("${state.description.length}/256") },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Link,
                                contentDescription = null,
                                tint = extended.mutedText,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Links",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = "${state.links.size}/10",
                            style = MaterialTheme.typography.labelSmall,
                            color = extended.mutedText,
                        )
                    }

                    state.links.forEachIndexed { index, link ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Link ${index + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = extended.mutedText,
                                    )
                                    IconButton(
                                        onClick = { onRemoveLink(link.localId) },
                                        enabled = !state.isSaving,
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Delete,
                                            contentDescription = "Remove link",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = link.title,
                                    onValueChange = { if (it.length <= 64) onUpdateLink(link.localId, it, link.url) },
                                    label = { Text("Title (e.g. Personal website)") },
                                    singleLine = true,
                                    enabled = !state.isSaving,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = link.url,
                                    onValueChange = { onUpdateLink(link.localId, link.title, it) },
                                    label = { Text("URL") },
                                    placeholder = { Text("https://example.org") },
                                    singleLine = true,
                                    enabled = !state.isSaving,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    if (state.links.size < 10) {
                        OutlinedButton(
                            onClick = onAddLink,
                            enabled = !state.isSaving,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("edit_profile_add_link_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.size(6.dp))
                            Text("Add link")
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}
