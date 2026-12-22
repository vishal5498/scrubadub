package com.example.scrubadub

import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.ui.PlayerView
import com.example.scrubadub.ui.MediaThumbnail
import com.example.scrubadub.ui.MutedText
import com.example.scrubadub.ui.RetroButton
import com.example.scrubadub.ui.RetroScreen
import com.example.scrubadub.ui.RetroTextButton
import com.example.scrubadub.ui.formatCount
import com.example.scrubadub.ui.formatDuration
import com.example.scrubadub.ui.metadataLine
import com.example.scrubadub.ui.retroFrame
import com.example.scrubadub.ui.shareMedia
import com.example.scrubadub.ui.theme.RetroTheme
import com.example.scrubadub.ui.theme.RetroType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import androidx.media3.common.MediaItem as PlayerMediaItem

/**
 * Inspect mode (R2.17 to R2.21), shown over the current screen. Photos: the full-resolution
 * original with pinch / double-tap zoom and pan; Telephoto decodes large photos in tiles.
 * Videos: playback starting paused, with play / pause, seek bar, times and mute.
 * The X or system back closes it; the card underneath is untouched, so nothing is decided here.
 */
@Composable
fun InspectScreen(
    mediaItem: MediaItem,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onClose)

    // Pixel size and length from MediaStore: items rebuilt from saved decisions don't carry them.
    val context = LocalContext.current
    val resolver = context.contentResolver
    val details by produceState(initialValue = mediaItem, mediaItem) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                resolver.query(
                    mediaItem.contentUri,
                    arrayOf(MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT, MediaStore.MediaColumns.DURATION),
                    null,
                    null,
                )?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use null
                    mediaItem.copy(width = cursor.getInt(0), height = cursor.getInt(1), durationMs = cursor.getLong(2))
                }
            }.getOrNull() ?: mediaItem
        }
    }

    // Covers the whole window, system bar areas included, in the theme's background.
    Box(modifier = modifier.fillMaxSize().background(RetroTheme.colors.background)) {
        RetroScreen(modifier = Modifier.safeDrawingPadding(), verticalSpacing = 12.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .retroFrame(shadow = null)
                        .clickable(role = Role.Button, onClickLabel = "Close", onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "✕", fontSize = 18.sp)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (mediaItem.isVideo) "VIDEO" else "PHOTO",
                        style = RetroType.Heading,
                    )
                    MutedText(
                        text = buildList {
                            if (details.width > 0 && details.height > 0) {
                                add("${formatCount(details.width)} × ${formatCount(details.height)}")
                            }
                            add(metadataLine(mediaItem))
                        }.joinToString(" · "),
                    )
                }
                RetroTextButton(text = "Share", onClick = { shareMedia(context, mediaItem) })
            }

            if (mediaItem.isVideo) {
                VideoInspect(mediaItem = details, modifier = Modifier.weight(1f).fillMaxWidth())
            } else {
                Box(modifier = Modifier.weight(1f).fillMaxWidth().mediaFrame()) {
                    ZoomableAsyncImage(
                        model = mediaItem.contentUri,
                        contentDescription = mediaItem.displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            MutedText(
                if (mediaItem.isVideo) "Close to swipe a decision." else "Pinch or double-tap to zoom. Close to swipe a decision.",
            )
        }
    }
}

/** The photo / video frame: same outline and shadow as the swipe card, media inset by the 3dp outline. */
@Composable
private fun Modifier.mediaFrame(): Modifier = this
    .retroFrame(fill = RetroTheme.colors.photoBackdrop, shadow = RetroTheme.colors.photoShadow)
    .padding(3.dp)

/** Video player with retro controls (R2.19). Starts paused; pauses when the app goes to the background. */
@OptIn(UnstableApi::class)
@Composable
private fun VideoInspect(mediaItem: MediaItem, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // If the hardware decoder fails partway through a file, rebuild the player once with
    // software decoders first. Decoder fallback alone only covers decoders that fail to start.
    var softwareDecoders by remember(mediaItem.contentUri) { mutableStateOf(false) }
    var playAfterRetry by remember(mediaItem.contentUri) { mutableStateOf(false) }
    val player = remember(mediaItem.contentUri, softwareDecoders) {
        val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
        if (softwareDecoders) {
            renderers.setMediaCodecSelector { mimeType, requiresSecure, requiresTunneling ->
                MediaCodecUtil.getDecoderInfos(mimeType, requiresSecure, requiresTunneling)
                    .sortedByDescending { it.softwareOnly }
            }
        }
        ExoPlayer.Builder(context, renderers).build().apply {
            setMediaItem(PlayerMediaItem.fromUri(mediaItem.contentUri))
            playWhenReady = playAfterRetry
            prepare()
        }
    }

    var isPlaying by remember(player) { mutableStateOf(false) }
    var ended by remember(player) { mutableStateOf(false) }
    var muted by remember(player) { mutableStateOf(false) }
    // The poster (Android's thumbnail) shows until the player draws its first frame.
    var firstFrameShown by remember(player) { mutableStateOf(false) }
    var failed by remember(player) { mutableStateOf(false) }
    var positionMs by remember(player) { mutableLongStateOf(0L) }
    var durationMs by remember(player) { mutableLongStateOf(mediaItem.durationMs) }
    // While the seek bar is dragged, show the drag position rather than the player's.
    var dragFraction by remember(player) { mutableStateOf<Float?>(null) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onRenderedFirstFrame() {
                firstFrameShown = true
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!softwareDecoders) {
                    playAfterRetry = player.playWhenReady
                    softwareDecoders = true
                } else {
                    failed = true
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                ended = state == Player.STATE_ENDED
                if (player.duration != C.TIME_UNSET) durationMs = player.duration
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LifecycleResumeEffect(player) {
        onPauseOrDispose { player.pause() }
    }

    // Poll the position for the seek bar and elapsed time.
    LaunchedEffect(player) {
        while (true) {
            positionMs = player.currentPosition
            delay(250)
        }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth().mediaFrame()) {
            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        useController = false
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        this.player = player
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (!firstFrameShown || failed) {
                MediaThumbnail(
                    mediaItem = mediaItem,
                    contentScale = ContentScale.Fit,
                    videoFrameSizePx = 1080,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (failed) {
                Text(
                    text = "Can't play this video",
                    style = RetroType.Small,
                    color = RetroTheme.colors.ink,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(RetroTheme.colors.background)
                        .padding(12.dp),
                )
            }
        }

        val colors = RetroTheme.colors
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val fraction = dragFraction
                ?: if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
            Slider(
                value = fraction,
                onValueChange = { dragFraction = it },
                onValueChangeFinished = {
                    dragFraction?.let { player.seekTo((it * durationMs).toLong()) }
                    dragFraction = null
                },
                enabled = durationMs > 0 && !failed,
                colors = SliderDefaults.colors(
                    thumbColor = colors.primary,
                    activeTrackColor = colors.progress,
                    inactiveTrackColor = colors.surface,
                ),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RetroButton(
                    text = if (isPlaying) "Pause" else "Play",
                    onClick = {
                        when {
                            isPlaying -> player.pause()
                            ended -> {
                                player.seekTo(0)
                                player.play()
                            }
                            else -> player.play()
                        }
                    },
                    compact = true,
                    enabled = !failed,
                )
                val shownPosition = dragFraction?.let { (it * durationMs).toLong() } ?: positionMs
                MutedText(
                    text = "${formatDuration(shownPosition)} / ${formatDuration(durationMs)}",
                    modifier = Modifier.weight(1f),
                )
                RetroTextButton(
                    text = if (muted) "Unmute" else "Mute",
                    onClick = {
                        muted = !muted
                        player.volume = if (muted) 0f else 1f
                    },
                )
            }
        }
    }
}
