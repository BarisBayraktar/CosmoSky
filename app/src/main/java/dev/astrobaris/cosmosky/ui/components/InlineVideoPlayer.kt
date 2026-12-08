package dev.astrobaris.cosmosky.ui.components

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.astrobaris.cosmosky.AppContainer
import dev.astrobaris.cosmosky.data.PostEmbed
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(UnstableApi::class)
@Composable
fun InlineVideoPlayer(
    video: PostEmbed.Video,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val container = remember(context) { AppContainer.get(context) }
    val shape = RoundedCornerShape(12.dp)
    val ratio = (video.aspectRatio?.floatRatio ?: (16f / 9f)).coerceIn(0.6f, 2.0f)
    val playlistUrl = video.safePlaylistUrl

    var isActivated by remember(playlistUrl) { mutableStateOf(false) }
    var isPlaying by remember(playlistUrl) { mutableStateOf(false) }
    var isBuffering by remember(playlistUrl) { mutableStateOf(false) }
    var isMuted by remember(playlistUrl) { mutableStateOf(false) }
    var remainingMs by remember(playlistUrl) { mutableLongStateOf(0L) }
    var showAltDialog by remember { mutableStateOf(false) }

    if (showAltDialog && !video.alt.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = { showAltDialog = false },
            title = { Text("Video description (ALT)") },
            text = { Text(video.alt, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { showAltDialog = false }) { Text("Close") }
            },
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp)
            .aspectRatio(ratio)
            .clip(shape)
            .background(Color.Black)
            .border(0.5.dp, LocalCosmoSkyColors.current.quoteCardBorder, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (isActivated && playlistUrl != null) {
            val exoPlayer = remember(playlistUrl) {
                val dataSourceFactory = OkHttpDataSource.Factory(container.mediaOkHttpClient)
                val hlsSource = HlsMediaSource.Factory(dataSourceFactory)
                    .createMediaSource(MediaItem.fromUri(playlistUrl))
                ExoPlayer.Builder(context).build().apply {
                    setMediaSource(hlsSource)
                    repeatMode = Player.REPEAT_MODE_ONE
                    playWhenReady = true
                    prepare()
                }
            }

            DisposableEffect(exoPlayer) {
                val listener = object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) {
                        isPlaying = playing
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        isBuffering = state == Player.STATE_BUFFERING
                    }
                }
                exoPlayer.addListener(listener)
                onDispose {
                    exoPlayer.removeListener(listener)
                    exoPlayer.release()
                }
            }

            LaunchedEffect(exoPlayer, isMuted) {
                exoPlayer.volume = if (isMuted) 0f else 1f
            }

            LaunchedEffect(exoPlayer, isPlaying) {
                while (true) {
                    val duration = exoPlayer.duration
                    val pos = exoPlayer.currentPosition
                    if (duration > 0L) {
                        remainingMs = (duration - pos).coerceAtLeast(0L)
                    }
                    delay(500L)
                }
            }

            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .clickable {
                        if (exoPlayer.isPlaying) {
                            exoPlayer.pause()
                        } else {
                            exoPlayer.play()
                        }
                    },
            )

            if (isBuffering) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(34.dp),
                )
            }

            // Bottom-left Play/Pause + Remaining Duration pill (matching Bluesky reference)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.7f),
                    contentColor = Color.White,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.clickable {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                    },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Pause video" else "Play video",
                            modifier = Modifier.size(16.dp),
                        )
                        if (remainingMs > 0L) {
                            Text(
                                text = formatVideoTime(remainingMs),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            // Bottom-right Mute/Unmute button
            Surface(
                color = Color.Black.copy(alpha = 0.7f),
                contentColor = Color.White,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .size(30.dp)
                    .clickable { isMuted = !isMuted },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (isMuted) "Unmute video" else "Mute video",
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        } else {
            // Thumbnail preview with Play button; tapping starts real HLS ExoPlayer playback inline
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(enabled = playlistUrl != null) { isActivated = true },
                contentAlignment = Alignment.Center,
            ) {
                video.safeThumbnailUrl?.let { thumb ->
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(thumb).crossfade(true).build(),
                        imageLoader = container.imageLoader,
                        contentDescription = video.alt?.takeIf { it.isNotBlank() } ?: "Embedded video",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Surface(
                    color = Color.Black.copy(alpha = 0.68f),
                    contentColor = Color.White,
                    shape = CircleShape,
                    modifier = Modifier.size(54.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Play video",
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
            }
        }

        // Top-right ALT badge (matching Bluesky reference screenshot 1)
        if (!video.alt.isNullOrBlank()) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                contentColor = Color.White,
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clickable { showAltDialog = true },
            ) {
                Text(
                    text = "ALT",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

private fun formatVideoTime(millis: Long): String {
    val totalSec = (millis / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.ROOT, "%d:%02d", mins, secs)
}
