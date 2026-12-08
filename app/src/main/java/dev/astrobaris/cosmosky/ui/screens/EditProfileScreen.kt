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
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.astrobaris.cosmosky.AppContainer
import dev.astrobaris.cosmosky.ui.components.UserAvatar
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors

data class EditProfileState(
    val isOpen: Boolean = false,
    val displayName: String = "",
    val description: String = "",
    val existingAvatarUrl: String? = null,
    val existingBannerUrl: String? = null,
    val newAvatarUri: Uri? = null,
    val newBannerUri: Uri? = null,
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
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}
