package com.amresalehin.emrex.files.explorer

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.Coil
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.amresalehin.emrex.core.catalog.MediaItem
import com.amresalehin.emrex.core.media.PlaybackSourceResolver
import com.amresalehin.emrex.core.media.SharedLibVlcEngine
import com.amresalehin.emrex.core.media.formatBytes
import com.amresalehin.emrex.core.storage.OkHttpDownloader
import com.amresalehin.emrex.files.rclone.RcloneServeManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer as VlcMediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.util.Locale

data class QuickMediaViewerRequest(
    val initialItem: MediaItem,
    val items: List<MediaItem>
)

private enum class VideoPlaybackEngine(val label: String) {
    EXO("Exo"),
    LIBVLC("VLC")
}

/**
 * Monochrome omni media viewer for images and videos opened from File Explorer or Rclone.
 * Supports pinch-to-zoom images, horizontal paging, and dual-engine video playback:
 * Media3 ExoPlayer with automatic + 1-tap manual LibVLC fallback for MKV, AVI, FLV,
 * DTS/AC3 audio, subtitles, and RTSP/SMB/Rclone streams.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuickMediaViewerScreen(
    request: QuickMediaViewerRequest,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val items = remember(request) {
        if (request.items.isNotEmpty()) request.items else listOf(request.initialItem)
    }
    val initialIndex = remember(request, items) {
        items.indexOfFirst { it.uri == request.initialItem.uri }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex, pageCount = { items.size })
    val currentItem = items.getOrElse(pagerState.currentPage) { request.initialItem }

    // Prefetch adjacent images into Coil's memory cache for 0ms swipes
    LaunchedEffect(pagerState.currentPage, items) {
        val loader = Coil.imageLoader(context)
        val cur = pagerState.currentPage
        val prefetchIndices = listOf(cur + 1, cur - 1, cur + 2)
        for (idx in prefetchIndices) {
            if (idx in items.indices) {
                val neighbor = items[idx]
                if (!neighbor.isVideo) {
                    val data = if (neighbor.uri.startsWith("/")) File(neighbor.uri) else neighbor.uri
                    loader.enqueue(
                        ImageRequest.Builder(context)
                            .data(data)
                            .memoryCacheKey(neighbor.uri)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .allowHardware(true)
                            .build()
                    )
                }
            }
        }
    }
    var showChrome by remember { mutableStateOf(true) }

    // Per-URI engine selection (auto-selects LibVLC for non-Media3 protocols, or after fallback)
    val engineOverrides = remember { mutableStateMapOf<String, VideoPlaybackEngine>() }
    val currentEngine = engineOverrides[currentItem.uri] ?: if (
        currentItem.isVideo && PlaybackSourceResolver.prefersLibVlc(currentItem.uri)
    ) {
        VideoPlaybackEngine.LIBVLC
    } else {
        VideoPlaybackEngine.EXO
    }

    BackHandler(onBack = onBack)

    val scope = rememberCoroutineScope()
    var isPreparingExternal by remember { mutableStateOf(false) }

    suspend fun resolveShareUri(item: MediaItem): Uri? {
        val raw = item.uri
        if (RcloneServeManager.isLocalStreamUri(raw)) {
            return withContext(Dispatchers.IO) {
                runCatching {
                    val cacheDir = File(context.cacheDir, "rclone/open_cache").apply { mkdirs() }
                    val safeName = item.name
                        .substringAfterLast('/')
                        .substringAfterLast('\\')
                        .replace(Regex("[^A-Za-z0-9._-]"), "_")
                        .ifBlank { "shared_media" }
                    val target = File(cacheDir, "${item.id}_$safeName")
                    if (!target.exists() || target.length() == 0L) {
                        val tmp = File(cacheDir, "${item.id}_${safeName}.part")
                        try {
                            val req = Request.Builder().url(raw).build()
                            OkHttpDownloader.client.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                                val body = resp.body ?: error("Empty response body")
                                tmp.outputStream().use { out ->
                                    body.byteStream().copyTo(out)
                                }
                            }
                            if (!tmp.renameTo(target)) {
                                tmp.copyTo(target, overwrite = true)
                                tmp.delete()
                            }
                        } catch (t: Throwable) {
                            runCatching { tmp.delete() }
                            throw t
                        }
                    }
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
                }.getOrNull()
            }
        }
        if (raw.startsWith("http://") || raw.startsWith("https://") || raw.startsWith("content://")) {
            return runCatching { Uri.parse(raw) }.getOrNull()
        }
        val path = if (raw.startsWith("file://")) runCatching { Uri.parse(raw).path }.getOrNull() else raw
        val file = path?.let(::File) ?: return null
        if (!file.exists()) return null
        return runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
    }

    val pillColor = Color(0xE0181818)
    val pillBorder = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1
        ) { page ->
            val item = items[page]
            val isCurrentPage = pagerState.currentPage == page
            val pageEngine = engineOverrides[item.uri] ?: if (
                item.isVideo && PlaybackSourceResolver.prefersLibVlc(item.uri)
            ) {
                VideoPlaybackEngine.LIBVLC
            } else {
                VideoPlaybackEngine.EXO
            }

            if (item.isVideo) {
                if (!isCurrentPage) {
                    // Avoid competing off-screen SurfaceViews and MediaCodec decoders during swipes.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black)
                    )
                } else if (pageEngine == VideoPlaybackEngine.LIBVLC) {
                    QuickLibVlcVideoPage(
                        item = item,
                        isActive = isCurrentPage,
                        showChrome = showChrome,
                        onToggleChrome = { showChrome = !showChrome },
                        onShowMessage = onShowMessage
                    )
                } else {
                    QuickExoVideoPage(
                        item = item,
                        isActive = isCurrentPage,
                        onFallbackToLibVlc = {
                            engineOverrides[item.uri] = VideoPlaybackEngine.LIBVLC
                            onShowMessage("Switched to LibVLC engine")
                        }
                    )
                }
            } else {
                QuickImagePage(
                    item = item,
                    onToggleChrome = { showChrome = !showChrome }
                )
            }
        }

        // Floating Top Pill Header
        if (showChrome) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = onBack,
                    shape = CircleShape,
                    color = pillColor,
                    contentColor = Color.White,
                    border = pillBorder,
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = pillColor,
                    contentColor = Color.White,
                    border = pillBorder,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = currentItem.name.ifBlank { "Media" },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = buildList {
                            if (items.size > 1) add("${pagerState.currentPage + 1} / ${items.size}")
                            if (currentItem.sizeBytes > 0L) add(formatBytes(currentItem.sizeBytes))
                        }.joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.7f),
                                maxLines = 1
                            )
                        }
                    }
                }

                if (currentItem.isVideo) {
                    Surface(
                        onClick = {
                            val next = if (currentEngine == VideoPlaybackEngine.LIBVLC) {
                                VideoPlaybackEngine.EXO
                            } else {
                                VideoPlaybackEngine.LIBVLC
                            }
                            engineOverrides[currentItem.uri] = next
                            onShowMessage("Playback engine: ${next.label}")
                        },
                        shape = CircleShape,
                        color = if (currentEngine == VideoPlaybackEngine.LIBVLC) Color.White else pillColor,
                        contentColor = if (currentEngine == VideoPlaybackEngine.LIBVLC) Color.Black else Color.White,
                        border = pillBorder
                    ) {
                        Text(
                            text = currentEngine.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }

                Surface(
                    onClick = {
                        if (!isPreparingExternal) {
                            val itemToShare = currentItem
                            scope.launch {
                                isPreparingExternal = true
                                try {
                                    if (RcloneServeManager.isLocalStreamUri(itemToShare.uri)) {
                                        onShowMessage("Preparing file to share…")
                                    }
                                    val shareUri = resolveShareUri(itemToShare)
                                    if (shareUri == null) {
                                        onShowMessage("Unable to share this file")
                                    } else {
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = if (itemToShare.isVideo) "video/*" else "image/*"
                                            putExtra(Intent.EXTRA_STREAM, shareUri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        runCatching {
                                            context.startActivity(Intent.createChooser(intent, "Share"))
                                        }.onFailure {
                                            onShowMessage("No app available to share")
                                        }
                                    }
                                } finally {
                                    isPreparingExternal = false
                                }
                            }
                        }
                    },
                    shape = CircleShape,
                    color = pillColor,
                    contentColor = Color.White,
                    border = pillBorder,
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = "Share",
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                Surface(
                    onClick = {
                        if (!isPreparingExternal) {
                            val itemToOpen = currentItem
                            scope.launch {
                                isPreparingExternal = true
                                try {
                                    if (RcloneServeManager.isLocalStreamUri(itemToOpen.uri)) {
                                        onShowMessage("Preparing file…")
                                    }
                                    val openUri = resolveShareUri(itemToOpen)
                                    if (openUri == null) {
                                        onShowMessage("Unable to open externally")
                                    } else {
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(openUri, if (itemToOpen.isVideo) "video/*" else "image/*")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        runCatching {
                                            context.startActivity(intent)
                                        }.onFailure {
                                            onShowMessage("No external viewer installed")
                                        }
                                    }
                                } finally {
                                    isPreparingExternal = false
                                }
                            }
                        }
                    },
                    shape = CircleShape,
                    color = pillColor,
                    contentColor = Color.White,
                    border = pillBorder,
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open externally",
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickImagePage(
    item: MediaItem,
    onToggleChrome: () -> Unit
) {
    val context = LocalContext.current
    var scale by remember(item.uri) { mutableFloatStateOf(1f) }
    var offsetX by remember(item.uri) { mutableFloatStateOf(0f) }
    var offsetY by remember(item.uri) { mutableFloatStateOf(0f) }

    val imageRequest = remember(item.uri, context) {
        val modelData = if (item.uri.startsWith("/")) File(item.uri) else item.uri
        ImageRequest.Builder(context)
            .data(modelData)
            .memoryCacheKey(item.uri)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .allowHardware(true)
            .crossfade(false)
            .build()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.uri) {
                detectTapGestures(
                    onTap = { onToggleChrome() },
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .pointerInput(item.uri) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = newScale
                    if (newScale > 1.01f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = imageRequest,
            contentDescription = item.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY
                )
        )
    }
}

@Composable
private fun QuickExoVideoPage(
    item: MediaItem,
    isActive: Boolean,
    onFallbackToLibVlc: () -> Unit
) {
    val context = LocalContext.current
    val player = remember(item.uri) {
        val fastLoadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000, // minBufferMs
                50_000, // maxBufferMs
                250,    // bufferForPlaybackMs (fast start)
                500     // bufferForPlaybackAfterRebufferMs
            )
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(fastLoadControl)
            .build()
            .apply {
                val uri = if (item.uri.startsWith("/")) Uri.fromFile(File(item.uri)) else Uri.parse(item.uri)
                setMediaItem(ExoMediaItem.fromUri(uri))
                prepare()
            }
    }

    DisposableEffect(player, item.uri) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (PlaybackSourceResolver.shouldAttemptLibVlcFallback(error.errorCode, item.uri)) {
                    onFallbackToLibVlc()
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player, isActive) {
        player.playWhenReady = isActive
        if (!isActive) player.pause()
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
            }
        },
        update = { view ->
            if (view.player !== player) {
                view.player = player
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun QuickLibVlcVideoPage(
    item: MediaItem,
    isActive: Boolean,
    showChrome: Boolean,
    onToggleChrome: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Load LibVLC off the main thread on cold init so the UI never freezes.
    var libVlc by remember { mutableStateOf<LibVLC?>(SharedLibVlcEngine.peekOrNull()) }
    var libVlcChecked by remember { mutableStateOf(libVlc != null) }

    LaunchedEffect(context) {
        if (libVlc == null) {
            libVlc = SharedLibVlcEngine.getOrNullAsync(context)
            libVlcChecked = true
        }
    }

    if (!libVlcChecked) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(32.dp)
            )
        }
        return
    }

    val activeLibVlc = libVlc
    if (activeLibVlc == null) {
        LaunchedEffect(item.uri) {
            onShowMessage("LibVLC unavailable on this device; using ExoPlayer")
        }
        QuickExoVideoPage(
            item = item,
            isActive = isActive,
            onFallbackToLibVlc = {}
        )
        return
    }

    val vlcPlayer = remember(item.uri, activeLibVlc) {
        VlcMediaPlayer(activeLibVlc)
    }

    var isPlaying by remember(item.uri) { mutableStateOf(false) }
    var isBuffering by remember(item.uri) { mutableStateOf(true) }
    var hasEnded by remember(item.uri) { mutableStateOf(false) }
    var positionMs by remember(item.uri) { mutableLongStateOf(0L) }
    var durationMs by remember(item.uri) { mutableLongStateOf(0L) }
    var speed by remember(item.uri) { mutableFloatStateOf(1.0f) }
    var isScrubbing by remember(item.uri) { mutableStateOf(false) }
    var scrubFraction by remember(item.uri) { mutableFloatStateOf(0f) }
    var mediaReady by remember(item.uri) { mutableStateOf(false) }
    var viewsAttached by remember(item.uri) { mutableStateOf(false) }

    val currentIsScrubbing by rememberUpdatedState(isScrubbing)

    // Bind native LibVLC push events instead of main-thread JNI polling, and release off-main-thread.
    DisposableEffect(vlcPlayer, item.uri) {
        val raw = item.uri
        val isLocalFile = PlaybackSourceResolver.isLocalMediaUri(raw) &&
            !RcloneServeManager.isLocalStreamUri(raw)
        val media = when {
            raw.startsWith("/") -> Media(activeLibVlc, raw)
            raw.startsWith("file://") -> Media(activeLibVlc, Uri.parse(raw).path ?: raw)
            else -> Media(activeLibVlc, Uri.parse(raw))
        }
        val cachingMs = if (isLocalFile) {
            SharedLibVlcEngine.LOCAL_FILE_CACHING_MS
        } else {
            SharedLibVlcEngine.NETWORK_CACHING_MS
        }
        media.setHWDecoderEnabled(true, false)
        media.addOption(":codec=mediacodec_ndk,mediacodec_jni,all")
        media.addOption(":avcodec-fast")
        media.addOption(":drop-late-frames")
        media.addOption(":skip-frames")
        media.addOption(":input-fast-seek")
        media.addOption(":clock-jitter=0")
        media.addOption(":clock-synchro=0")
        media.addOption(":file-caching=${SharedLibVlcEngine.LOCAL_FILE_CACHING_MS}")
        media.addOption(":network-caching=$cachingMs")

        vlcPlayer.setEventListener { event ->
            when (event.type) {
                VlcMediaPlayer.Event.Opening -> {
                    isBuffering = true
                    hasEnded = false
                }
                VlcMediaPlayer.Event.Buffering -> {
                    isBuffering = event.buffering < 100f
                }
                VlcMediaPlayer.Event.Playing -> {
                    isPlaying = true
                    isBuffering = false
                    hasEnded = false
                    val len = runCatching { vlcPlayer.length }.getOrDefault(-1L)
                    if (len > 0L) durationMs = len
                }
                VlcMediaPlayer.Event.Paused -> {
                    isPlaying = false
                }
                VlcMediaPlayer.Event.Stopped -> {
                    isPlaying = false
                    isBuffering = false
                }
                VlcMediaPlayer.Event.EndReached -> {
                    isPlaying = false
                    isBuffering = false
                    hasEnded = true
                    if (durationMs > 0L) positionMs = durationMs
                }
                VlcMediaPlayer.Event.EncounteredError -> {
                    isPlaying = false
                    isBuffering = false
                    onShowMessage("LibVLC playback error")
                }
                VlcMediaPlayer.Event.TimeChanged -> {
                    if (!currentIsScrubbing) {
                        positionMs = event.timeChanged.coerceAtLeast(0L)
                    }
                    if (isBuffering) isBuffering = false
                }
                VlcMediaPlayer.Event.LengthChanged -> {
                    val len = event.lengthChanged
                    if (len > 0L) durationMs = len
                }
            }
        }

        vlcPlayer.media = media
        media.release()
        mediaReady = true

        onDispose {
            mediaReady = false
            viewsAttached = false
            runCatching { vlcPlayer.setEventListener(null) }
            runCatching { vlcPlayer.detachViews() }
            SharedLibVlcEngine.releasePlayerAsync(vlcPlayer)
        }
    }

    // Pause cleanly when the app goes into the background.
    DisposableEffect(lifecycleOwner, vlcPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                runCatching {
                    if (vlcPlayer.isPlaying) {
                        vlcPlayer.pause()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Start playback only after BOTH the surface is attached and media is bound,
    // ensuring MediaCodec zero-copy hardware decoding initializes on the first try.
    LaunchedEffect(vlcPlayer, isActive, mediaReady, viewsAttached) {
        if (isActive && mediaReady && viewsAttached) {
            runCatching { vlcPlayer.play() }
        } else if (!isActive) {
            runCatching { if (vlcPlayer.isPlaying) vlcPlayer.pause() }
        }
    }

    fun seekByDelta(deltaMs: Long) {
        val total = durationMs
        if (total <= 0L) return
        val target = (positionMs + deltaMs).coerceIn(0L, total)
        positionMs = target
        runCatching { vlcPlayer.time = target }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.uri, durationMs) {
                detectTapGestures(
                    onTap = { onToggleChrome() },
                    onDoubleTap = { offset ->
                        if (durationMs > 0L) {
                            val delta = if (offset.x < size.width / 2f) -10_000L else 10_000L
                            seekByDelta(delta)
                            onShowMessage(if (delta < 0L) "-10s" else "+10s")
                        }
                    }
                )
            }
    ) {
        AndroidView(
            factory = { ctx ->
                VLCVideoLayout(ctx).also { layout ->
                    layout.keepScreenOn = true
                    vlcPlayer.attachViews(layout, null, true, false)
                    vlcPlayer.videoScale = VlcMediaPlayer.ScaleType.SURFACE_BEST_FIT
                    viewsAttached = true
                }
            },
            update = { layout ->
                layout.keepScreenOn = isPlaying
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.5.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(34.dp)
            )
        }

        if (showChrome) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(0xE0181818),
                contentColor = Color.White,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val liveFraction = if (durationMs > 0L) {
                        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val sliderValue = if (isScrubbing) scrubFraction else liveFraction
                    val displayedPositionMs = if (isScrubbing && durationMs > 0L) {
                        (scrubFraction * durationMs).toLong()
                    } else {
                        positionMs
                    }

                    Slider(
                        value = sliderValue,
                        onValueChange = { target ->
                            isScrubbing = true
                            scrubFraction = target.coerceIn(0f, 1f)
                        },
                        onValueChangeFinished = {
                            if (durationMs > 0L) {
                                val nextMs = (scrubFraction * durationMs).toLong().coerceIn(0L, durationMs)
                                positionMs = nextMs
                                runCatching {
                                    if (hasEnded) {
                                        vlcPlayer.stop()
                                        vlcPlayer.play()
                                        hasEnded = false
                                    }
                                    vlcPlayer.time = nextMs
                                }
                            }
                            isScrubbing = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                onClick = {
                                    runCatching {
                                        if (hasEnded) {
                                            hasEnded = false
                                            positionMs = 0L
                                            vlcPlayer.stop()
                                            vlcPlayer.play()
                                        } else if (vlcPlayer.isPlaying) {
                                            vlcPlayer.pause()
                                            isPlaying = false
                                        } else {
                                            vlcPlayer.play()
                                            isPlaying = true
                                        }
                                    }
                                },
                                shape = CircleShape,
                                color = Color.White,
                                contentColor = Color.Black,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = if (isPlaying) "Pause" else "Play",
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Text(
                                text = "${formatVlcTime(displayedPositionMs)} / ${formatVlcTime(durationMs)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                onClick = {
                                    val tracks = runCatching { vlcPlayer.audioTracks?.toList().orEmpty() }.getOrDefault(emptyList())
                                    if (tracks.isEmpty()) {
                                        onShowMessage("No alternate audio tracks")
                                    } else {
                                        val cur = runCatching { vlcPlayer.audioTrack }.getOrDefault(-1)
                                        val idx = tracks.indexOfFirst { it.id == cur }
                                        val next = tracks[(idx + 1) % tracks.size]
                                        runCatching { vlcPlayer.audioTrack = next.id }
                                        onShowMessage("Audio: ${next.name}")
                                    }
                                },
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.14f),
                                contentColor = Color.White,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Outlined.Audiotrack, contentDescription = "Audio track", modifier = Modifier.size(17.dp))
                                }
                            }

                            Surface(
                                onClick = {
                                    val tracks = runCatching { vlcPlayer.spuTracks?.toList().orEmpty() }.getOrDefault(emptyList())
                                    if (tracks.isEmpty()) {
                                        onShowMessage("No subtitle tracks")
                                    } else {
                                        val cur = runCatching { vlcPlayer.spuTrack }.getOrDefault(-1)
                                        val idx = tracks.indexOfFirst { it.id == cur }
                                        val next = tracks[(idx + 1) % tracks.size]
                                        runCatching { vlcPlayer.spuTrack = next.id }
                                        onShowMessage("Subtitles: ${next.name}")
                                    }
                                },
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.14f),
                                contentColor = Color.White
                            ) {
                                Text(
                                    text = "CC",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }

                            Surface(
                                onClick = {
                                    val speeds = listOf(1.0f, 1.25f, 1.5f, 2.0f, 0.75f)
                                    val next = speeds[(speeds.indexOf(speed) + 1) % speeds.size]
                                    speed = next
                                    runCatching { vlcPlayer.rate = next }
                                },
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.14f),
                                contentColor = Color.White
                            ) {
                                Text(
                                    text = "${speed}x",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatVlcTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}
