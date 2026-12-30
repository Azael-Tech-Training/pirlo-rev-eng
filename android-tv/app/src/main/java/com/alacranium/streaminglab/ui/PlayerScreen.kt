package com.alacranium.streaminglab.ui

import android.app.Activity
import android.util.Base64
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.alacranium.streaminglab.data.PlaybackRequest
import com.alacranium.streaminglab.data.ResolvedStream
import com.alacranium.streaminglab.data.streamTypeLabel
import com.alacranium.streaminglab.ui.theme.LabColors
import kotlinx.coroutines.delay
import java.net.URLEncoder

@OptIn(UnstableApi::class)
private fun buildMediaSource(request: PlaybackRequest): MediaSource {
    val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent("Mozilla/5.0 (Linux; Android TV) StreamingLabTV/1.0")
        .setAllowCrossProtocolRedirects(true)

    return when (request.resolved.type.lowercase()) {
        "dash" -> {
            val keySetJson = clearKeyJson(request.resolved)
                ?: error("La señal DASH no incluye ClearKey válido.")
            val drmCallback = LocalMediaDrmCallback(keySetJson.toByteArray(Charsets.UTF_8))
            val drmSessionManager = DefaultDrmSessionManager.Builder()
                .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
                .build(drmCallback)
            val factory = DefaultMediaSourceFactory(httpFactory)
            factory.setDrmSessionManagerProvider(object : DrmSessionManagerProvider {
                override fun get(mediaItem: MediaItem): DrmSessionManager = drmSessionManager
            })
            val item = MediaItem.Builder()
                .setUri(request.resolved.url)
                .setMimeType(MimeTypes.APPLICATION_MPD)
                .setDrmConfiguration(MediaItem.DrmConfiguration.Builder(C.CLEARKEY_UUID).build())
                .build()
            factory.createMediaSource(item)
        }
        "hls" -> {
            val item = MediaItem.Builder()
                .setUri(hlsUrl(request))
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .build()
            DefaultMediaSourceFactory(httpFactory).createMediaSource(item)
        }
        else -> error("Tipo de señal no soportado: ${request.resolved.type}")
    }
}

private fun hlsUrl(request: PlaybackRequest): String {
    val proxy = request.resolved.hlsProxy.trim().ifBlank {
        "/api/hls?u=" + URLEncoder.encode(request.resolved.url, "UTF-8")
    }
    if (proxy.startsWith("http://") || proxy.startsWith("https://")) return proxy
    val base = request.serverUrl.trimEnd('/')
    return if (proxy.startsWith("/")) base + proxy else "$base/$proxy"
}

private fun clearKeyJson(resolved: ResolvedStream): String? {
    val kid = hexToBase64Url(resolved.kid) ?: return null
    val key = hexToBase64Url(resolved.key) ?: return null
    return """{"keys":[{"kty":"oct","k":"$key","kid":"$kid"}]}"""
}

private fun hexToBase64Url(hex: String): String? {
    val clean = hex.trim()
    if (clean.isEmpty() || clean.length % 2 != 0) return null
    val bytes = ByteArray(clean.length / 2)
    for (i in bytes.indices) {
        val hi = Character.digit(clean[i * 2], 16)
        val lo = Character.digit(clean[i * 2 + 1], 16)
        if (hi < 0 || lo < 0) return null
        bytes[i] = ((hi shl 4) or lo).toByte()
    }
    return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
}

@OptIn(UnstableApi::class)
@Composable
fun FullscreenPlayerScreen(
    request: PlaybackRequest,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val focusRequester = remember { FocusRequester() }
    var isBuffering by remember { mutableStateOf(true) }
    var isPaused by remember { mutableStateOf(false) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var showOsd by remember { mutableStateOf(true) }
    var osdTick by remember { mutableLongStateOf(0L) }
    var reloadTick by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    playerError = null
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                isPaused = !isPlaying && exoPlayer.playbackState == Player.STATE_READY
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                playerError = "Error de reproducción (${error.errorCodeName}): ${error.localizedMessage ?: "Señal no disponible"}"
                showOsd = true
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(request.optionUrl, request.resolved.url, reloadTick) {
        isBuffering = true
        playerError = null
        showOsd = true
        osdTick = System.currentTimeMillis()

        runCatching { buildMediaSource(request) }
            .onSuccess { source ->
                exoPlayer.setMediaSource(source)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }
            .onFailure { err ->
                isBuffering = false
                playerError = err.message ?: "No se pudo preparar la señal."
                showOsd = true
            }
    }

    LaunchedEffect(osdTick, isPaused, playerError) {
        if (!isPaused && playerError == null) {
            delay(4500)
            showOsd = false
        }
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (keyEvent.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                        onClose()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    KeyEvent.KEYCODE_SPACE -> {
                        if (playerError != null) {
                            reloadTick += 1
                        } else if (exoPlayer.isPlaying) {
                            exoPlayer.pause()
                        } else {
                            exoPlayer.play()
                        }
                        showOsd = true
                        osdTick = System.currentTimeMillis()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (exoPlayer.isCurrentMediaItemSeekable) {
                            exoPlayer.seekTo((exoPlayer.currentPosition - 15_000L).coerceAtLeast(0L))
                        }
                        showOsd = true
                        osdTick = System.currentTimeMillis()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (exoPlayer.isCurrentMediaItemSeekable) {
                            exoPlayer.seekTo(exoPlayer.currentPosition + 15_000L)
                        }
                        showOsd = true
                        osdTick = System.currentTimeMillis()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        showOsd = true
                        osdTick = System.currentTimeMillis()
                        true
                    }
                    else -> false
                }
            }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setBackgroundColor(android.graphics.Color.BLACK)
                }
            }
        )

        if (isBuffering && playerError == null) {
            CircularProgressIndicator(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(56.dp),
                color = LabColors.Accent,
                strokeWidth = 5.dp
            )
        }

        if (playerError != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(LabColors.Surface.copy(alpha = 0.94f), RoundedCornerShape(16.dp))
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "No se pudo reproducir la señal",
                    color = LabColors.Accent,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = playerError.orEmpty(),
                    color = LabColors.Ink,
                    fontSize = 15.sp
                )
                Text(
                    text = "OK Reintentar   ·   Atrás Volver",
                    color = LabColors.InkMuted,
                    fontSize = 14.sp
                )
            }
        }

        AnimatedVisibility(
            visible = showOsd,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, LabColors.Bg.copy(alpha = 0.94f))
                        )
                    )
                    .padding(horizontal = 48.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier
                            .background(LabColors.LiveRed, RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(Color.White, CircleShape)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "EN VIVO",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = streamTypeLabel(request.resolved.type),
                        color = LabColors.Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (isPaused) {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "PAUSADO",
                            color = LabColors.Accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Text(
                    text = request.eventTitle,
                    color = LabColors.Ink,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "${request.signalLabel} · ${streamTypeLabel(request.resolved.type)}",
                    color = LabColors.InkMuted,
                    fontSize = 16.sp
                )
                Text(
                    text = "← / → ±15s   ·   OK Pausa / Reanudar   ·   Atrás Volver",
                    color = LabColors.Accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
fun IframePlayerScreen(
    request: PlaybackRequest,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            webView?.destroy()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    settings.userAgentString = settings.userAgentString + " StreamingLabTV/1.0"
                    webViewClient = WebViewClient()
                    isFocusable = true
                    isFocusableInTouchMode = true
                    setOnKeyListener { _, keyCode, event ->
                        if (event.action == KeyEvent.ACTION_DOWN &&
                            (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE)
                        ) {
                            onClose()
                            true
                        } else {
                            false
                        }
                    }
                    loadUrl(request.resolved.url)
                    requestFocus()
                    webView = this
                }
            }
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, LabColors.Bg.copy(alpha = 0.94f))
                    )
                )
                .padding(horizontal = 40.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "IFRAME",
                    color = LabColors.Accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier
                        .background(LabColors.SurfaceRaised, RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                )
                Text(
                    text = "${request.eventTitle} · ${request.signalLabel}",
                    color = LabColors.Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "Atrás para volver · Esta señal usa el reproductor web original",
                color = LabColors.InkMuted,
                fontSize = 12.sp
            )
        }
    }
}
