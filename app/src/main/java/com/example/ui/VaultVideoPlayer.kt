package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.crypto.EncryptedMediaDataSource
import com.example.crypto.Gcf2Media3DataSource
import com.example.security.ZverPrefs
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.roundToInt

private val PlayerCyberGreen = Color(0xFF00FF66)
private val PlayerCyberCyan = Color(0xFF00E5FF)
private val PlayerCyberBorder = Color(0xFF223240)
private val PlayerCyberSurface = Color(0xFF131A21)

@OptIn(UnstableApi::class)
@Composable
fun VaultVideoPlayer(
    dataSource: EncryptedMediaDataSource?,
    videoFile: File?,
    badgeLabel: String,
    isVoicePanelOpen: Boolean,
    onToggleVoicePanel: () -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isSecureMode = remember { ZverPrefs.isScreenRecBlockEnabled(context) }
    val sourceKey = remember(dataSource, videoFile) {
        videoFile?.absolutePath ?: dataSource
    }

    var isFullscreen by remember(sourceKey) { mutableStateOf(false) }
    var isPlaying by remember(sourceKey) { mutableStateOf(false) }
    var isMuted by remember(sourceKey) { mutableStateOf(false) }
    var isZoomFill by remember(sourceKey) { mutableStateOf(false) }
    var durationMs by remember(sourceKey) { mutableLongStateOf(0L) }
    var positionMs by remember(sourceKey) { mutableLongStateOf(0L) }
    var videoWidth by remember(sourceKey) { mutableIntStateOf(0) }
    var videoHeight by remember(sourceKey) { mutableIntStateOf(0) }

    val exoPlayer = remember(sourceKey) {
        val renderersFactory = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1500, 5000, 500, 1000)
            .setBackBuffer(0, false)
            .build()
        ExoPlayer.Builder(context, renderersFactory)
            .setLoadControl(loadControl)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_OFF
                playWhenReady = true
            }
    }

    DisposableEffect(exoPlayer, sourceKey) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = exoPlayer.duration
                if (dur > 0L) durationMs = dur
                if (playbackState == Player.STATE_ENDED) {
                    isPlaying = false
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoWidth = videoSize.width
                    videoHeight = videoSize.height
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                onError("МЕДИА-ПЛЕЕР: ${error.errorCodeName}")
            }
        }
        exoPlayer.addListener(listener)

        try {
            if (videoFile != null) {
                exoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(videoFile)))
            } else if (dataSource != null) {
                val mediaSource = ProgressiveMediaSource.Factory(
                    Gcf2Media3DataSource.Factory(dataSource)
                ).createMediaSource(MediaItem.fromUri("zver-gcf2://stream"))
                exoPlayer.setMediaSource(mediaSource)
            }
            exoPlayer.prepare()
        } catch (e: Exception) {
            onError("ОШИБКА СТАРТА ПЛЕЕРА: ${e.message}")
        }

        onDispose {
            try {
                exoPlayer.removeListener(listener)
                exoPlayer.playWhenReady = false
                exoPlayer.pause()
                exoPlayer.clearVideoSurface()
                exoPlayer.release()
            } catch (_: Throwable) {}
        }
    }

    LaunchedEffect(exoPlayer, isPlaying) {
        while (isPlaying) {
            try {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration
                if (dur > 0L) durationMs = dur
            } catch (_: Throwable) {}
            delay(200)
        }
    }

    fun togglePlayPause() {
        try {
            if (exoPlayer.playbackState == Player.STATE_ENDED) {
                exoPlayer.seekTo(0L)
                exoPlayer.playWhenReady = true
                exoPlayer.play()
            } else if (exoPlayer.isPlaying) {
                exoPlayer.pause()
            } else {
                exoPlayer.play()
            }
        } catch (_: Throwable) {}
    }

    fun toggleMute() {
        val next = !isMuted
        isMuted = next
        exoPlayer.volume = if (next) 0f else 1f
    }

    if (!isFullscreen) {
        Box(
            modifier = modifier
                .background(Color.Black)
                .testTag("vault_video_embedded_container")
        ) {
            ExoPlayerSurfaceHost(
                player = exoPlayer,
                isSecureMode = isSecureMode,
                isZoomFill = isZoomFill,
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { togglePlayPause() }
            )

            // Top badge + Quick Fullscreen CTA
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.56f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val resTag = if (videoWidth > 0 && videoHeight > 0) " • ${videoWidth}×${videoHeight}" else ""
                Text(
                    text = "$badgeLabel$resTag",
                    color = PlayerCyberCyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isVoicePanelOpen) PlayerCyberCyan else PlayerCyberSurface.copy(alpha = 0.9f))
                            .border(1.dp, PlayerCyberCyan.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                            .clickable { onToggleVoicePanel() }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("vault_video_voice_toggle_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Default.GraphicEq,
                            contentDescription = "Смена голоса",
                            tint = if (isVoicePanelOpen) Color.Black else PlayerCyberCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "ГОЛОС",
                            color = if (isVoicePanelOpen) Color.Black else PlayerCyberCyan,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }

                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(PlayerCyberGreen.copy(alpha = 0.18f))
                            .border(1.dp, PlayerCyberGreen, RoundedCornerShape(6.dp))
                            .clickable { isFullscreen = true }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("vault_video_fullscreen_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Default.Fullscreen,
                            contentDescription = "На весь экран",
                            tint = PlayerCyberGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "НА ВЕСЬ ЭКРАН",
                            color = PlayerCyberGreen,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                    }
                }
            }

            // Bottom transport bar
            VideoTransportBar(
                isPlaying = isPlaying,
                isMuted = isMuted,
                isZoomFill = isZoomFill,
                positionMs = positionMs,
                durationMs = durationMs,
                isFullscreen = false,
                onPlayPause = ::togglePlayPause,
                onSeekTo = { target ->
                    positionMs = target
                    try { exoPlayer.seekTo(target) } catch (_: Throwable) {}
                },
                onToggleMute = ::toggleMute,
                onToggleZoomFill = { isZoomFill = !isZoomFill },
                onToggleFullscreen = { isFullscreen = true },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    } else {
        // Placeholder cleanly holding container height while Fullscreen Dialog displays ExoPlayer
        Box(
            modifier = modifier
                .background(Color.Black)
                .clickable { isFullscreen = false },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "ПОЛНОЭКРАННЫЙ ПРОСМОТР...",
                color = PlayerCyberCyan,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        }

        VaultFullscreenVideoDialog(
            player = exoPlayer,
            isSecureMode = isSecureMode,
            isPlaying = isPlaying,
            isMuted = isMuted,
            isZoomFill = isZoomFill,
            positionMs = positionMs,
            durationMs = durationMs,
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            badgeLabel = badgeLabel,
            onPlayPause = ::togglePlayPause,
            onSeekTo = { target ->
                positionMs = target
                try { exoPlayer.seekTo(target) } catch (_: Throwable) {}
            },
            onToggleMute = ::toggleMute,
            onToggleZoomFill = { isZoomFill = !isZoomFill },
            onExitFullscreen = { isFullscreen = false }
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VaultFullscreenVideoDialog(
    player: ExoPlayer,
    isSecureMode: Boolean,
    isPlaying: Boolean,
    isMuted: Boolean,
    isZoomFill: Boolean,
    positionMs: Long,
    durationMs: Long,
    videoWidth: Int,
    videoHeight: Int,
    badgeLabel: String,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleMute: () -> Unit,
    onToggleZoomFill: () -> Unit,
    onExitFullscreen: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findEnclosingActivity() }
    val density = LocalDensity.current
    val dismissThresholdPx = remember(density) { with(density) { 96.dp.toPx() } }

    var controlsVisible by remember { mutableStateOf(true) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var manualOrientationOverride by remember { mutableStateOf<Int?>(null) }

    Dialog(
        onDismissRequest = onExitFullscreen,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler { onExitFullscreen() }

        val dialogView = LocalView.current
        DisposableEffect(dialogView, isSecureMode) {
            val window = (dialogView.parent as? DialogWindowProvider)?.window
            if (window != null) {
                if (isSecureMode) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                WindowCompat.setDecorFitsSystemWindows(window, false)
                val controller = WindowInsetsControllerCompat(window, dialogView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
            onDispose {
                if (window != null) {
                    try {
                        WindowInsetsControllerCompat(window, dialogView)
                            .show(WindowInsetsCompat.Type.systemBars())
                    } catch (_: Throwable) {}
                }
            }
        }

        // Auto-match orientation to video aspect ratio & restore original orientation on exit
        DisposableEffect(activity) {
            val originalOrientation = activity?.requestedOrientation
                ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            onDispose {
                try {
                    activity?.requestedOrientation = originalOrientation
                } catch (_: Throwable) {}
            }
        }

        LaunchedEffect(activity, videoWidth, videoHeight, manualOrientationOverride) {
            if (activity == null) return@LaunchedEffect
            val targetOrientation = manualOrientationOverride ?: when {
                videoWidth > 0 && videoHeight > 0 && videoWidth > (videoHeight * 1.05f) ->
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                videoWidth > 0 && videoHeight > 0 ->
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            if (targetOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
                try {
                    activity.requestedOrientation = targetOrientation
                } catch (_: Throwable) {}
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("vault_video_fullscreen_dialog")
        ) {
            // Video Surface + swipe-down-to-dismiss gesture (strictly separate from bottom seek slider)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .offset { IntOffset(0, dragOffsetY.roundToInt().coerceAtLeast(0)) }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { onPlayPause() }
                        )
                    }
                    .pointerInput(dismissThresholdPx) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragOffsetY > dismissThresholdPx) {
                                    onExitFullscreen()
                                } else {
                                    dragOffsetY = 0f
                                }
                            },
                            onDragCancel = { dragOffsetY = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                val next = dragOffsetY + dragAmount
                                dragOffsetY = next.coerceAtLeast(0f)
                            }
                        )
                    }
            ) {
                ExoPlayerSurfaceHost(
                    player = player,
                    isSecureMode = isSecureMode,
                    isZoomFill = isZoomFill,
                    modifier = Modifier.fillMaxSize()
                )
            }

            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .systemBarsPadding()
                ) {
                    // Top HUD bar
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.62f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val resTag = if (videoWidth > 0 && videoHeight > 0) " • ${videoWidth}×${videoHeight}" else ""
                        Text(
                            text = "$badgeLabel$resTag • СВАЙП ВНИЗ = ВЫХОД",
                            color = PlayerCyberCyan,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = {
                                    val isCurrentlyLand = (manualOrientationOverride == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) ||
                                        (manualOrientationOverride == null && videoWidth > videoHeight)
                                    manualOrientationOverride = if (isCurrentlyLand) {
                                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                    } else {
                                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    }
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Default.ScreenRotation,
                                    contentDescription = "Повернуть экран",
                                    tint = PlayerCyberCyan
                                )
                            }

                            IconButton(
                                onClick = onExitFullscreen,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("vault_video_fullscreen_exit_btn")
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Выйти из полноэкранного режима",
                                    tint = Color.White
                                )
                            }
                        }
                    }

                    // Bottom transport bar (isolated from vertical swipe gesture)
                    VideoTransportBar(
                        isPlaying = isPlaying,
                        isMuted = isMuted,
                        isZoomFill = isZoomFill,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        isFullscreen = true,
                        onPlayPause = onPlayPause,
                        onSeekTo = onSeekTo,
                        onToggleMute = onToggleMute,
                        onToggleZoomFill = onToggleZoomFill,
                        onToggleFullscreen = onExitFullscreen,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ExoPlayerSurfaceHost(
    player: ExoPlayer,
    isSecureMode: Boolean,
    isZoomFill: Boolean,
    modifier: Modifier = Modifier
) {
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                keepScreenOn = true
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                resizeMode = if (isZoomFill) {
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                } else {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
                this.player = player
                applySecureSurfaceFlag(this, isSecureMode)
            }
        },
        update = { view ->
            val targetResize = if (isZoomFill) {
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            } else {
                AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
            if (view.resizeMode != targetResize) {
                view.resizeMode = targetResize
            }
            if (view.player !== player) {
                view.player = player
            }
            applySecureSurfaceFlag(view, isSecureMode)
        },
        onRelease = { view ->
            view.player = null
        },
        modifier = modifier
    )
}

@Composable
private fun VideoTransportBar(
    isPlaying: Boolean,
    isMuted: Boolean,
    isZoomFill: Boolean,
    positionMs: Long,
    durationMs: Long,
    isFullscreen: Boolean,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleMute: () -> Unit,
    onToggleZoomFill: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.78f))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        if (durationMs > 0L) {
            Slider(
                value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                onValueChange = { v -> onSeekTo(v.toLong()) },
                valueRange = 0f..durationMs.toFloat(),
                modifier = Modifier.fillMaxWidth(),
                colors = SliderDefaults.colors(
                    thumbColor = PlayerCyberGreen,
                    activeTrackColor = PlayerCyberGreen,
                    inactiveTrackColor = PlayerCyberBorder
                )
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onPlayPause,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("vault_video_play_pause_btn")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Пауза" else "Воспроизвести",
                        tint = PlayerCyberGreen
                    )
                }

                IconButton(
                    onClick = onToggleMute,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (isMuted) "Включить звук" else "Выключить звук",
                        tint = if (isMuted) Color.Gray else PlayerCyberCyan
                    )
                }

                Text(
                    text = "${formatVideoTime(positionMs)} / ${formatVideoTime(durationMs)}",
                    color = Color.White,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onToggleZoomFill,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AspectRatio,
                        contentDescription = if (isZoomFill) "Вписать целиком" else "Заполнить экран",
                        tint = if (isZoomFill) PlayerCyberGreen else PlayerCyberCyan
                    )
                }

                IconButton(
                    onClick = onToggleFullscreen,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        contentDescription = if (isFullscreen) "Свернуть" else "На весь экран",
                        tint = PlayerCyberGreen
                    )
                }
            }
        }
    }
}

private fun formatVideoTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}

@OptIn(UnstableApi::class)
private fun applySecureSurfaceFlag(playerView: PlayerView, secure: Boolean) {
    try {
        (playerView.videoSurfaceView as? SurfaceView)?.setSecure(secure)
        applySecureSurfaceRecursive(playerView, secure)
    } catch (_: Throwable) {}
}

private fun applySecureSurfaceRecursive(view: View, secure: Boolean) {
    if (view is SurfaceView) {
        view.setSecure(secure)
    } else if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            applySecureSurfaceRecursive(view.getChildAt(i), secure)
        }
    }
}

private tailrec fun Context.findEnclosingActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findEnclosingActivity()
    else -> null
}
