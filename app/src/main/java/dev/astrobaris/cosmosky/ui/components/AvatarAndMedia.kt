package dev.astrobaris.cosmosky.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.astrobaris.cosmosky.AppContainer
import dev.astrobaris.cosmosky.data.AtProtoTextUtils
import dev.astrobaris.cosmosky.data.EmbedImageView
import dev.astrobaris.cosmosky.data.PostEmbed
import dev.astrobaris.cosmosky.data.Profile
import dev.astrobaris.cosmosky.data.QuotedRecord
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors

@Composable
fun UserAvatar(
    avatarUrl: String?,
    label: String,
    size: Dp = 42.dp,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val imageLoader = remember(context) { AppContainer.get(context).imageLoader }
    val initial = remember(label) {
        label.trimStart('@').firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    }
    val clickMod = if (onClick != null) modifier.clickable(onClick = onClick) else modifier

    Box(
        modifier = clickMod
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!avatarUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(avatarUrl)
                    .crossfade(true)
                    .build(),
                imageLoader = imageLoader,
                contentDescription = "$label avatar",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun PostEmbedView(
    embed: PostEmbed,
    onImageClick: (EmbedImageView) -> Unit,
    onExternalLinkClick: (String) -> Unit,
    onQuotedPostClick: (String) -> Unit,
    onAuthorClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (embed) {
        is PostEmbed.Images -> ImageGridEmbed(
            images = embed.images,
            onImageClick = onImageClick,
            modifier = modifier,
        )
        is PostEmbed.Video -> InlineVideoPlayer(
            video = embed,
            modifier = modifier,
        )
        is PostEmbed.External -> ExternalLinkCard(
            external = embed,
            onClick = { embed.safeExternalUrl?.let(onExternalLinkClick) },
            modifier = modifier,
        )
        is PostEmbed.Record -> QuotedRecordCard(
            record = embed.record,
            onQuotedPostClick = onQuotedPostClick,
            onAuthorClick = onAuthorClick,
            onImageClick = onImageClick,
            modifier = modifier,
        )
        is PostEmbed.RecordWithMedia -> Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            embed.media?.let { media ->
                PostEmbedView(
                    embed = media,
                    onImageClick = onImageClick,
                    onExternalLinkClick = onExternalLinkClick,
                    onQuotedPostClick = onQuotedPostClick,
                    onAuthorClick = onAuthorClick,
                )
            }
            QuotedRecordCard(
                record = embed.record,
                onQuotedPostClick = onQuotedPostClick,
                onAuthorClick = onAuthorClick,
                onImageClick = onImageClick,
            )
        }
    }
}

@Composable
private fun ImageGridEmbed(
    images: List<EmbedImageView>,
    onImageClick: (EmbedImageView) -> Unit,
    modifier: Modifier = Modifier,
) {
    var altDialogText by remember { mutableStateOf<String?>(null) }

    altDialogText?.let { alt ->
        AlertDialog(
            onDismissRequest = { altDialogText = null },
            title = { Text("Image description (ALT)") },
            text = { Text(alt, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { altDialogText = null }) { Text("Close") }
            },
        )
    }

    val shape = RoundedCornerShape(10.dp)
    val borderColor = LocalCosmoSkyColors.current.quoteCardBorder

    when (images.size) {
        1 -> {
            val img = images[0]
            val ratio = (img.aspectRatio?.floatRatio ?: 1.33f).coerceIn(0.75f, 2.0f)
            EmbedImageTile(
                image = img,
                onImageClick = { onImageClick(img) },
                onAltClick = { altDialogText = img.alt },
                modifier = modifier
                    .fillMaxWidth()
                    .clampedAspectRatio(
                        ratio = ratio,
                        minHeight = 140.dp,
                        maxHeight = 380.dp,
                    )
                    .clip(shape)
                    .border(0.5.dp, borderColor, shape),
            )
        }
        2 -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(shape)
                    .border(0.5.dp, borderColor, shape),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                images.forEach { img ->
                    EmbedImageTile(
                        image = img,
                        onImageClick = { onImageClick(img) },
                        onAltClick = { altDialogText = img.alt },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
        3 -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(shape)
                    .border(0.5.dp, borderColor, shape),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EmbedImageTile(
                    image = images[0],
                    onImageClick = { onImageClick(images[0]) },
                    onAltClick = { altDialogText = images[0].alt },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    EmbedImageTile(
                        image = images[1],
                        onImageClick = { onImageClick(images[1]) },
                        onAltClick = { altDialogText = images[1].alt },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                    EmbedImageTile(
                        image = images[2],
                        onImageClick = { onImageClick(images[2]) },
                        onAltClick = { altDialogText = images[2].alt },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }
            }
        }
        else -> {
            val shown = images.take(4)
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .clip(shape)
                    .border(0.5.dp, borderColor, shape),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    EmbedImageTile(
                        image = shown[0],
                        onImageClick = { onImageClick(shown[0]) },
                        onAltClick = { altDialogText = shown[0].alt },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    EmbedImageTile(
                        image = shown[1],
                        onImageClick = { onImageClick(shown[1]) },
                        onAltClick = { altDialogText = shown[1].alt },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    EmbedImageTile(
                        image = shown[2],
                        onImageClick = { onImageClick(shown[2]) },
                        onAltClick = { altDialogText = shown[2].alt },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    EmbedImageTile(
                        image = shown[3],
                        onImageClick = { onImageClick(shown[3]) },
                        onAltClick = { altDialogText = shown[3].alt },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmbedImageTile(
    image: EmbedImageView,
    onImageClick: () -> Unit,
    onAltClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val imageLoader = remember(context) { AppContainer.get(context).imageLoader }

    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onImageClick),
    ) {
        image.safeThumbUrl?.let { url ->
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(url)
                    .crossfade(true)
                    .build(),
                imageLoader = imageLoader,
                contentDescription = image.alt.ifBlank { "Post image" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (image.alt.isNotBlank()) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                contentColor = Color.White,
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clickable(onClick = onAltClick),
            ) {
                Text(
                    text = "ALT",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun ExternalLinkCard(
    external: PostEmbed.External,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val imageLoader = remember(context) { AppContainer.get(context).imageLoader }
    val extended = LocalCosmoSkyColors.current
    val host = remember(external.uri) { AtProtoTextUtils.extractHostLabel(external.uri) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = extended.quoteCardBackground,
        border = BorderStroke(0.75.dp, extended.quoteCardBorder),
    ) {
        Column {
            external.safeThumbUrl?.let { thumbUrl ->
                AsyncImage(
                    model = ImageRequest.Builder(context).data(thumbUrl).crossfade(true).build(),
                    imageLoader = imageLoader,
                    contentDescription = external.title.ifBlank { host },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
            }
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (external.title.isNotBlank()) {
                    Text(
                        text = external.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (external.description.isNotBlank()) {
                    Text(
                        text = external.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = extended.mutedText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(top = 4.dp),
                    thickness = 0.5.dp,
                    color = extended.hairlineDivider,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Language,
                        contentDescription = null,
                        tint = extended.mutedText,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = host,
                        style = MaterialTheme.typography.labelSmall,
                        color = extended.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuotedRecordCard(
    record: QuotedRecord,
    onQuotedPostClick: (String) -> Unit,
    onAuthorClick: (String) -> Unit,
    onImageClick: (EmbedImageView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCosmoSkyColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (record is QuotedRecord.Post) {
                    Modifier.clickable { onQuotedPostClick(record.uri) }
                } else {
                    Modifier
                },
            ),
        shape = RoundedCornerShape(10.dp),
        color = extended.quoteCardBackground,
        border = BorderStroke(0.75.dp, extended.quoteCardBorder),
    ) {
        when (record) {
            is QuotedRecord.Post -> {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        UserAvatar(
                            avatarUrl = record.author.safeAvatarUrl,
                            label = record.author.label,
                            size = 18.dp,
                            onClick = { onAuthorClick(record.author.did) },
                        )
                        Text(
                            text = record.author.label,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "@${record.author.handle}",
                            style = MaterialTheme.typography.bodySmall,
                            color = extended.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        val rel = AtProtoTextUtils.formatRelativeTime(
                            record.createdAt.ifBlank { record.indexedAt },
                        )
                        if (rel.isNotEmpty()) {
                            Text(
                                text = "· $rel",
                                style = MaterialTheme.typography.bodySmall,
                                color = extended.mutedText,
                            )
                        }
                    }
                    if (record.text.isNotBlank()) {
                        Text(
                            text = record.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val firstImages = record.embeds.filterIsInstance<PostEmbed.Images>().firstOrNull()
                    if (firstImages != null) {
                        ImageGridEmbed(
                            images = firstImages.images,
                            onImageClick = onImageClick,
                        )
                    }
                }
            }
            is QuotedRecord.FeedGenerator -> CompactQuotedMeta(
                label = "Feed · ${record.displayName}",
                creator = record.creator,
                description = record.description,
            )
            is QuotedRecord.StarterPack -> CompactQuotedMeta(
                label = "Starter Pack · ${record.name}",
                creator = record.creator,
                description = null,
            )
            is QuotedRecord.ListView -> CompactQuotedMeta(
                label = "List · ${record.name}",
                creator = record.creator,
                description = record.description,
            )
            is QuotedRecord.NotFound -> QuotedUnavailable("Quoted post not found.")
            is QuotedRecord.Blocked -> QuotedUnavailable("Quoted post is from a blocked account.")
            is QuotedRecord.Detached -> QuotedUnavailable("Quoted post removed by author.")
        }
    }
}

@Composable
private fun CompactQuotedMeta(
    label: String,
    creator: Profile,
    description: String?,
) {
    val extended = LocalCosmoSkyColors.current
    Column(
        modifier = Modifier.padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "by @${creator.handle}",
            style = MaterialTheme.typography.labelSmall,
            color = extended.mutedText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = extended.mutedText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun QuotedUnavailable(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = LocalCosmoSkyColors.current.mutedText,
        modifier = Modifier.padding(10.dp),
    )
}

@Composable
fun FullScreenImageViewer(
    image: EmbedImageView,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val imageLoader = remember(context) { AppContainer.get(context).imageLoader }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.95f))
                .clickable(onClick = onDismiss),
        ) {
            (image.safeFullsizeUrl ?: image.safeThumbUrl)?.let { url ->
                AsyncImage(
                    model = ImageRequest.Builder(context).data(url).crossfade(true).build(),
                    imageLoader = imageLoader,
                    contentDescription = image.alt.ifBlank { "Full image" },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close image",
                    tint = Color.White,
                )
            }
            if (image.alt.isNotBlank()) {
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(),
                ) {
                    Text(
                        text = image.alt,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

/**
 * Sizes a full-width media container to [ratio] (width / height) while strictly clamping
 * the resulting height to [[minHeight], [maxHeight]] before measuring the child.
 *
 * Unlike chaining `fillMaxWidth().heightIn(max = ...).aspectRatio(ratio)` — where Compose's
 * `aspectRatio` falls back to ignoring `maxHeight` when `minWidth == maxWidth`, causing the
 * child to overflow and overlap sibling elements such as the post action bar — this modifier
 * always measures and lays out the child within the clamped bounds.
 */
internal fun Modifier.clampedAspectRatio(
    ratio: Float,
    minHeight: Dp = 0.dp,
    maxHeight: Dp = Dp.Unspecified,
): Modifier = this then ClampedAspectRatioElement(
    ratio = ratio,
    minHeight = minHeight,
    maxHeight = maxHeight,
)

private data class ClampedAspectRatioElement(
    val ratio: Float,
    val minHeight: Dp,
    val maxHeight: Dp,
) : ModifierNodeElement<ClampedAspectRatioNode>() {
    override fun create(): ClampedAspectRatioNode =
        ClampedAspectRatioNode(ratio = ratio, minHeight = minHeight, maxHeight = maxHeight)

    override fun update(node: ClampedAspectRatioNode) {
        if (node.ratio != ratio || node.minHeight != minHeight || node.maxHeight != maxHeight) {
            node.ratio = ratio
            node.minHeight = minHeight
            node.maxHeight = maxHeight
            node.invalidateMeasurement()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "clampedAspectRatio"
        properties["ratio"] = ratio
        properties["minHeight"] = minHeight
        properties["maxHeight"] = maxHeight
    }
}

private class ClampedAspectRatioNode(
    var ratio: Float,
    var minHeight: Dp,
    var maxHeight: Dp,
) : LayoutModifierNode, Modifier.Node() {

    private fun Density.computeClampedHeight(width: Int, constraints: Constraints): Int {
        val safeRatio = ratio.coerceAtLeast(0.01f)
        val rawHeight = (width / safeRatio).roundToInt()
        val maxHeightPx = if (maxHeight != Dp.Unspecified) {
            minOf(constraints.maxHeight, maxHeight.roundToPx())
        } else {
            constraints.maxHeight
        }
        val boundedMax = maxHeightPx.coerceAtLeast(constraints.minHeight)
        val minHeightPx = minHeight.roundToPx().coerceIn(constraints.minHeight, boundedMax)
        val targetHeight = rawHeight.coerceIn(minHeightPx, boundedMax)
        return constraints.constrainHeight(targetHeight)
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val width = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            val intrinsic = measurable.maxIntrinsicWidth(constraints.maxHeight)
            if (intrinsic == Constraints.Infinity) constraints.minWidth else constraints.constrainWidth(intrinsic)
        }
        val height = computeClampedHeight(width, constraints)
        val placeable = measurable.measure(Constraints.fixed(width = width, height = height))
        return layout(placeable.width, placeable.height) {
            placeable.placeRelative(0, 0)
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ): Int = if (width != Constraints.Infinity) {
        computeClampedHeight(width, Constraints())
    } else {
        measurable.minIntrinsicHeight(width)
    }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ): Int = if (width != Constraints.Infinity) {
        computeClampedHeight(width, Constraints())
    } else {
        measurable.maxIntrinsicHeight(width)
    }
}
