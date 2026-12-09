package com.tubetv.browser.player

import android.view.KeyEvent
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.runtime.key
import androidx.compose.material.icons.rounded.Tune
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.AspectRatioFrameLayout
import com.tubetv.browser.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Web
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import com.tubetv.browser.browser.TubeWebViewController
import com.tubetv.browser.ui.components.TvFocusableButton
import com.tubetv.browser.ui.components.TvFocusableIconButton
import com.tubetv.browser.ui.components.TvFocusableRow
import com.tubetv.browser.ui.theme.TvColors
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicReference

/**
 * Fullscreen TV-first ExoPlayer with:
 * - Highest quality forced by default (adaptive max bitrate + highest MP4 variant)
 * - D-pad accessible Quality Picker (seamless adaptive track switching & direct variant switching)
 * - Fast D-pad seek (-10s/+10s), speed control, channel zapping, and WebView fallback
 */
@OptIn(UnstableApi::class)
@Composable
fun NativeVideoPlayer(
    session: PlayerSession,
    channelName: String,
    useTextureSurface: Boolean,
    qualityMenuVisible: Boolean,
    onQualityMenuVisibleChange: (Boolean) -> Unit,
    onToggleTextureSurface: () -> Unit,
    onManualQualitySelected: () -> Unit,
    onBackClose: () -> Unit,
    onStayOnPage: () -> Unit,
    onPrevChannel: () -> Unit,
    onNextChannel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var bufferedPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var seekBarFocused by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPosMs by remember { mutableLongStateOf(0L) }
    var scrubTick by remember { mutableLongStateOf(0L) }
    var playerReleased by remember { mutableStateOf(false) }
    var activeResolutionLabel by remember(session) {
        mutableStateOf(
            if (session.defaultHighestQuality) "Highest" else session.primaryStream.displayLabel
        )
    }

    var hudVisible by remember { mutableStateOf(true) }
    var hudInteractionTick by remember { mutableLongStateOf(0L) }
    var seekBadgeText by remember { mutableStateOf<String?>(null) }
    var seekAccumulatorSec by remember { mutableIntStateOf(0) }
    var seekLastTick by remember { mutableLongStateOf(0L) }

    var playbackSpeed by remember { mutableFloatStateOf(1f) }
    val speeds = remember { listOf(0.5f, 1f, 1.25f, 1.5f, 2f) }

    val failedUrls = remember(session.primaryStream.url) { mutableStateListOf<String>() }
    var manualStreamOverride by remember(session.primaryStream.url) { mutableStateOf<VideoStream?>(null) }
    var pendingResumePosMs by remember(session.primaryStream.url) { mutableLongStateOf(0L) }

    val candidateStreams = remember(session.primaryStream, session.variantStreams) {
        (listOf(session.primaryStream) + session.variantStreams).distinctBy { it.url }
    }
    val activeStream = manualStreamOverride
        ?: candidateStreams.firstOrNull { it.url !in failedUrls }
        ?: session.primaryStream

    val activeHeadersRef = remember { AtomicReference<Map<String, String>>(activeStream.headers) }
    LaunchedEffect(activeStream.headers) {
        activeHeadersRef.set(activeStream.headers)
    }

    var selectedQuality by remember(activeStream.url) {
        mutableStateOf<QualityOption>(
            if (session.defaultHighestQuality && manualStreamOverride == null) {
                QualityOption.AutoHighest
            } else {
                QualityOption.DirectVariant(activeStream)
            }
        )
    }
    var availableAdaptiveTracks by remember(activeStream.url) { mutableStateOf<List<QualityOption.AdaptiveTrack>>(emptyList()) }
    var currentTracksSnapshot by remember(activeStream.url) { mutableStateOf<Tracks?>(null) }

    val qualityOptions = remember(availableAdaptiveTracks, session.variantStreams) {
        buildList {
            add(QualityOption.AutoHighest)
            if (availableAdaptiveTracks.isNotEmpty()) {
                addAll(availableAdaptiveTracks.sortedByDescending { it.height * 10000L + it.bitrate })
            }
            if (session.variantStreams.size > 1 || availableAdaptiveTracks.isEmpty()) {
                session.variantStreams
                    .filter { !it.isAdaptive || availableAdaptiveTracks.isEmpty() }
                    .forEach { stream -> add(QualityOption.DirectVariant(stream)) }
            }
        }.distinctBy { it.key }
    }

    val trackSelector = remember {
        DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .clearVideoSizeConstraints()
                .clearViewportSizeConstraints()
                .setForceHighestSupportedBitrate(true)
                .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                .setMaxVideoBitrate(Int.MAX_VALUE)
                .setExceedVideoConstraintsIfNecessary(true)
                .setExceedRendererCapabilitiesIfNecessary(true)
                .build()
        }
    }

    val bandwidthMeter = remember {
        DefaultBandwidthMeter.Builder(context)
            .setInitialBitrateEstimate(100_000_000L)
            .build()
    }

    val dynamicHttpFactory = remember {
        DataSource.Factory {
            val headers = activeHeadersRef.get()
            val userAgent = headers.entries
                .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
                ?.value
                ?: DEFAULT_DESKTOP_UA
            val filteredHeaders = headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
            DefaultHttpDataSource.Factory()
                .setUserAgent(userAgent)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10_000)
                .setReadTimeoutMs(15_000)
                .apply {
                    if (filteredHeaders.isNotEmpty()) {
                        setDefaultRequestProperties(filteredHeaders)
                    }
                }
                .createDataSource()
        }
    }

    val exoPlayer = remember {
        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(bandwidthMeter)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dynamicHttpFactory))
            .build()
    }

    LaunchedEffect(activeStream.url) {
        if (playerReleased) return@LaunchedEffect
        activeHeadersRef.set(activeStream.headers)
        val resumeAt = pendingResumePosMs
        pendingResumePosMs = 0L
        isBuffering = true
        errorMessage = null
        runCatching {
            val resumePlay = if (exoPlayer.playbackState == Player.STATE_IDLE) true else exoPlayer.playWhenReady
            exoPlayer.setMediaItem(buildMediaItem(activeStream), resumeAt)
            exoPlayer.playWhenReady = resumePlay
            exoPlayer.prepare()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    errorMessage = null
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                currentTracksSnapshot = tracks
                val extracted = extractAdaptiveVideoTracks(tracks)
                if (extracted.isNotEmpty()) {
                    availableAdaptiveTracks = extracted
                    if (selectedQuality is QualityOption.AutoHighest) {
                        val highest = extracted
                            .filter { tracks.groups.getOrNull(it.groupIndex)?.isTrackSupported(it.trackIndex) == true }
                            .maxByOrNull { it.height * 10000L + it.bitrate }
                            ?: extracted.maxByOrNull { it.height * 10000L + it.bitrate }
                        if (highest != null) {
                            val group = tracks.groups.getOrNull(highest.groupIndex)
                            if (group != null &&
                                highest.trackIndex in 0 until group.mediaTrackGroup.length &&
                                !group.isTrackSelected(highest.trackIndex)
                            ) {
                                runCatching {
                                    trackSelector.parameters = trackSelector.buildUponParameters()
                                        .clearVideoSizeConstraints()
                                        .clearViewportSizeConstraints()
                                        .setForceHighestSupportedBitrate(true)
                                        .setExceedVideoConstraintsIfNecessary(true)
                                        .setExceedRendererCapabilitiesIfNecessary(true)
                                        .setOverrideForType(
                                            TrackSelectionOverride(group.mediaTrackGroup, highest.trackIndex)
                                        )
                                        .build()
                                }
                            }
                            activeResolutionLabel = highest.label
                            return
                        }
                    }
                }
                val selectedFormat = extracted.firstOrNull { track ->
                    val group = tracks.groups.getOrNull(track.groupIndex)
                    group?.isTrackSelected(track.trackIndex) == true
                }
                if (selectedFormat != null) {
                    activeResolutionLabel = selectedFormat.label
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (selectedQuality is QualityOption.AdaptiveTrack &&
                    (error.errorCode in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                        error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED)
                ) {
                    selectedQuality = QualityOption.AutoHighest
                    activeResolutionLabel = "Auto (Supported)"
                    errorMessage = null
                    isBuffering = true
                    runCatching {
                        trackSelector.parameters = trackSelector.buildUponParameters()
                            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                            .clearVideoSizeConstraints()
                            .clearViewportSizeConstraints()
                            .setForceHighestSupportedBitrate(true)
                            .setExceedVideoConstraintsIfNecessary(false)
                            .setExceedRendererCapabilitiesIfNecessary(false)
                            .build()
                        exoPlayer.prepare()
                        exoPlayer.play()
                    }
                    return
                }
                val nextCandidate = if (manualStreamOverride == null) {
                    candidateStreams.firstOrNull { it.url != activeStream.url && it.url !in failedUrls }
                } else null
                if (nextCandidate != null) {
                    failedUrls.add(activeStream.url)
                    isBuffering = true
                    errorMessage = null
                    return
                }
                isBuffering = false
                val httpCause = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                    .firstOrNull()
                errorMessage = if (httpCause != null) {
                    "Stream blocked (HTTP ${httpCause.responseCode}) — use Play in Webpage"
                } else {
                    "${error.errorCodeName}: ${error.localizedMessage ?: "Cannot play stream"}"
                }
                hudVisible = true
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            playerReleased = true
            exoPlayer.removeListener(listener)
            runCatching { exoPlayer.release() }
        }
    }

    // Periodic playback position poll
    LaunchedEffect(exoPlayer) {
        while (!playerReleased) {
            runCatching {
                bufferedPosMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
                if (!isScrubbing) {
                    currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                }
                val d = exoPlayer.duration
                if (d > 0) durationMs = d
            }
            delay(250L)
        }
    }

    fun commitScrub() {
        if (!isScrubbing || playerReleased) return
        val target = if (durationMs > 0) scrubPosMs.coerceIn(0L, durationMs) else scrubPosMs.coerceAtLeast(0L)
        runCatching { exoPlayer.seekTo(target) }
        currentPosMs = target
        isScrubbing = false
        hudInteractionTick = System.currentTimeMillis()
    }

    // Auto-commit D-pad scrub shortly after key repeats pause
    LaunchedEffect(isScrubbing, scrubTick) {
        if (isScrubbing) {
            delay(450L)
            commitScrub()
        }
    }

    // Auto-hide HUD after 4.5s of inactivity
    LaunchedEffect(hudVisible, qualityMenuVisible, hudInteractionTick, isPlaying, isScrubbing) {
        if (hudVisible && !qualityMenuVisible && isPlaying && !isScrubbing && errorMessage == null) {
            delay(4500L)
            hudVisible = false
        }
    }

    // Auto-clear seek badge
    LaunchedEffect(seekLastTick) {
        if (seekBadgeText != null) {
            delay(1100L)
            seekBadgeText = null
            seekAccumulatorSec = 0
        }
    }

    val seekBarFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val qualityListFocus = remember { FocusRequester() }
    val containerFocus = remember { FocusRequester() }

    LaunchedEffect(hudVisible, qualityMenuVisible) {
        if (qualityMenuVisible) {
            runCatching { qualityListFocus.requestFocus() }
        } else if (hudVisible) {
            runCatching { playPauseFocus.requestFocus() }
        } else {
            runCatching { containerFocus.requestFocus() }
        }
    }

    fun applyQuality(option: QualityOption) {
        selectedQuality = option
        onManualQualitySelected()
        when (option) {
            is QualityOption.AutoHighest -> {
                runCatching {
                    trackSelector.parameters = trackSelector.buildUponParameters()
                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                        .clearVideoSizeConstraints()
                        .clearViewportSizeConstraints()
                        .setForceHighestSupportedBitrate(true)
                        .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                        .setMaxVideoBitrate(Int.MAX_VALUE)
                        .setExceedVideoConstraintsIfNecessary(true)
                        .setExceedRendererCapabilitiesIfNecessary(true)
                        .build()
                }
                activeResolutionLabel = "Highest"
            }

            is QualityOption.AdaptiveTrack -> {
                val tracks = currentTracksSnapshot ?: exoPlayer.currentTracks
                val group = tracks.groups.getOrNull(option.groupIndex)
                if (group != null && option.trackIndex in 0 until group.mediaTrackGroup.length) {
                    runCatching {
                        trackSelector.parameters = trackSelector.buildUponParameters()
                            .clearVideoSizeConstraints()
                            .clearViewportSizeConstraints()
                            .setForceHighestSupportedBitrate(false)
                            .setExceedVideoConstraintsIfNecessary(true)
                            .setExceedRendererCapabilitiesIfNecessary(true)
                            .setOverrideForType(
                                TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex)
                            )
                            .build()
                    }
                    activeResolutionLabel = option.label
                }
            }

            is QualityOption.DirectVariant -> {
                failedUrls.remove(option.stream.url)
                errorMessage = null
                isBuffering = true
                if (option.stream.url == activeStream.url) {
                    val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val resumePlay = exoPlayer.playWhenReady
                    activeHeadersRef.set(option.stream.headers)
                    runCatching {
                        trackSelector.parameters = trackSelector.buildUponParameters()
                            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                            .clearVideoSizeConstraints()
                            .clearViewportSizeConstraints()
                            .setForceHighestSupportedBitrate(true)
                            .setExceedVideoConstraintsIfNecessary(true)
                            .setExceedRendererCapabilitiesIfNecessary(true)
                            .build()
                    }
                    exoPlayer.setMediaItem(buildMediaItem(option.stream), resumePos)
                    exoPlayer.playWhenReady = resumePlay
                    exoPlayer.prepare()
                } else {
                    pendingResumePosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    manualStreamOverride = option.stream
                }
                activeResolutionLabel = option.label
            }
        }
    }

    fun performRelativeSeek(deltaSec: Int) {
        if (playerReleased) return
        runCatching {
            val target = (exoPlayer.currentPosition + deltaSec * 1000L).coerceAtLeast(0L)
            val clamped = if (durationMs > 0) target.coerceAtMost(durationMs) else target
            exoPlayer.seekTo(clamped)
            currentPosMs = clamped
            seekAccumulatorSec += deltaSec
            val prefix = if (seekAccumulatorSec >= 0) "+${seekAccumulatorSec}s" else "${seekAccumulatorSec}s"
            seekBadgeText = if (durationMs > 0) "$prefix • ${formatDuration(clamped)}" else prefix
            seekLastTick = System.currentTimeMillis()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(containerFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || playerReleased) return@onPreviewKeyEvent false
                val code = event.nativeKeyEvent.keyCode

                if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_MEDIA_PLAY || code == KeyEvent.KEYCODE_MEDIA_PAUSE) {
                    runCatching {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                    }
                    hudVisible = true
                    hudInteractionTick = System.currentTimeMillis()
                    true
                } else if (!hudVisible && !qualityMenuVisible) {
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            performRelativeSeek(-10)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            performRelativeSeek(10)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            hudVisible = true
                            hudInteractionTick = System.currentTimeMillis()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> {
                            hudVisible = true
                            hudInteractionTick = System.currentTimeMillis()
                            true
                        }
                        else -> false
                    }
                } else {
                    hudInteractionTick = System.currentTimeMillis()
                    false
                }
            }
    ) {
        key(useTextureSurface) {
            AndroidView(
                factory = { ctx ->
                    val layoutRes = if (useTextureSurface) R.layout.player_texture_view else R.layout.player_surface_view
                    (LayoutInflater.from(ctx).inflate(layoutRes, null) as PlayerView).apply {
                        useController = false
                        keepScreenOn = true
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        if (!useTextureSurface) {
                            (videoSurfaceView as? android.view.SurfaceView)?.setZOrderMediaOverlay(true)
                        }
                        player = exoPlayer
                    }
                },
                update = { view ->
                    if (!playerReleased && view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                },
                onRelease = { view ->
                    view.player = null
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isBuffering && errorMessage == null) {
            CircularProgressIndicator(
                color = TvColors.AccentCyan,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(56.dp)
            )
        }

        // Seek feedback badge
        AnimatedVisibility(
            visible = seekBadgeText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .border(1.5.dp, TvColors.AccentCyan, RoundedCornerShape(16.dp))
                    .padding(horizontal = 28.dp, vertical = 14.dp)
            ) {
                Text(
                    text = seekBadgeText ?: "",
                    color = TvColors.TextPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Error overlay
        errorMessage?.let { err ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(TvColors.SurfaceElevated.copy(alpha = 0.94f))
                    .border(1.5.dp, TvColors.AccentDanger, RoundedCornerShape(16.dp))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Native Player Error",
                    color = TvColors.AccentDanger,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = err,
                    color = TvColors.TextSecondary,
                    fontSize = 14.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvFocusableButton(
                        text = "Play in Webpage",
                        icon = Icons.Rounded.Web,
                        onClick = onStayOnPage
                    )
                    TvFocusableButton(
                        text = "Back",
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        onClick = onBackClose
                    )
                }
            }
        }

        // Player OSD / HUD
        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top gradient bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 36.dp, vertical = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = channelName,
                            color = TvColors.AccentCyan,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = session.title.ifBlank { "Playing Video" },
                            color = TvColors.TextPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(TvColors.AccentAmber.copy(alpha = 0.18f))
                                .border(1.dp, TvColors.AccentAmber, RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = activeResolutionLabel,
                                color = TvColors.AccentAmber,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        TvFocusableButton(
                            text = "Back",
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            onClick = onBackClose
                        )
                    }
                }

                // Bottom controls + progress
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))
                            )
                        )
                        .padding(horizontal = 36.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Interactive Seek Bar & timestamps
                    val displayPosMs = if (isScrubbing) scrubPosMs else currentPosMs
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TvPlayerSeekBar(
                            positionMs = displayPosMs,
                            bufferedMs = bufferedPosMs,
                            durationMs = durationMs,
                            isFocused = seekBarFocused,
                            isScrubbing = isScrubbing,
                            focusRequester = seekBarFocus,
                            onFocusChanged = { focused ->
                                seekBarFocused = focused
                                if (focused) {
                                    hudInteractionTick = System.currentTimeMillis()
                                } else {
                                    commitScrub()
                                }
                            },
                            onScrubStep = { deltaMs ->
                                if (durationMs > 0) {
                                    val base = if (isScrubbing) scrubPosMs else currentPosMs
                                    scrubPosMs = (base + deltaMs).coerceIn(0L, durationMs)
                                    isScrubbing = true
                                    scrubTick = System.currentTimeMillis()
                                    hudInteractionTick = System.currentTimeMillis()
                                }
                            },
                            onScrubToPosition = { targetMs, commitNow ->
                                val clamped = if (durationMs > 0) targetMs.coerceIn(0L, durationMs) else targetMs.coerceAtLeast(0L)
                                if (commitNow) {
                                    isScrubbing = false
                                    exoPlayer.seekTo(clamped)
                                    currentPosMs = clamped
                                } else {
                                    scrubPosMs = clamped
                                    isScrubbing = true
                                    scrubTick = System.currentTimeMillis()
                                }
                                hudInteractionTick = System.currentTimeMillis()
                            },
                            onCommitScrub = { commitScrub() },
                            onTogglePlayPause = {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                hudInteractionTick = System.currentTimeMillis()
                            }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatDuration(displayPosMs),
                                color = if (isScrubbing || seekBarFocused) TvColors.AccentCyan else TvColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (isScrubbing) FontWeight.Bold else FontWeight.Normal
                            )
                            if (seekBarFocused || isScrubbing) {
                                Text(
                                    text = "◀ / ▶ to seek • OK to play",
                                    color = TvColors.AccentAmber,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Text(
                                text = if (durationMs > 0) formatDuration(durationMs) else "LIVE",
                                color = TvColors.TextSecondary,
                                fontSize = 13.sp
                            )
                        }
                    }

                    // Control buttons row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TvFocusableIconButton(
                                icon = Icons.Rounded.SkipPrevious,
                                contentDescription = "Previous Channel",
                                onClick = onPrevChannel
                            )
                            TvFocusableIconButton(
                                icon = Icons.Rounded.Replay10,
                                contentDescription = "Rewind 10s",
                                onClick = { performRelativeSeek(-10) }
                            )
                            TvFocusableIconButton(
                                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
                                modifier = Modifier.focusRequester(playPauseFocus),
                                highlighted = true
                            )
                            TvFocusableIconButton(
                                icon = Icons.Rounded.Forward10,
                                contentDescription = "Forward 10s",
                                onClick = { performRelativeSeek(10) }
                            )
                            TvFocusableIconButton(
                                icon = Icons.Rounded.SkipNext,
                                contentDescription = "Next Channel",
                                onClick = onNextChannel
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TvFocusableButton(
                                text = "${playbackSpeed}x",
                                icon = Icons.Rounded.Speed,
                                onClick = {
                                    val nextIdx = (speeds.indexOf(playbackSpeed) + 1) % speeds.size
                                    playbackSpeed = speeds[nextIdx]
                                    exoPlayer.setPlaybackSpeed(playbackSpeed)
                                }
                            )

                            TvFocusableButton(
                                text = "Quality: ${selectedQuality.label}",
                                icon = Icons.Rounded.HighQuality,
                                highlighted = true,
                                onClick = { onQualityMenuVisibleChange(!qualityMenuVisible) }
                            )

                            TvFocusableButton(
                                text = if (useTextureSurface) "Color: Texture" else "Fix Colors",
                                icon = Icons.Rounded.Tune,
                                highlighted = useTextureSurface,
                                onClick = onToggleTextureSurface
                            )

                            TvFocusableButton(
                                text = "Watch Page",
                                icon = Icons.Rounded.Web,
                                onClick = onStayOnPage
                            )
                        }
                    }
                }
            }
        }

        // Right-side D-pad Quality Picker Panel
        AnimatedVisibility(
            visible = qualityMenuVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(340.dp)
                    .background(TvColors.Surface.copy(alpha = 0.96f))
                    .border(1.5.dp, TvColors.BorderSubtle)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Video Quality",
                    color = TvColors.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Highest quality is selected automatically. Pick a resolution with D-pad:",
                    color = TvColors.TextSecondary,
                    fontSize = 13.sp
                )

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(qualityListFocus),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(qualityOptions, key = { it.key }) { option ->
                        val isSelected = selectedQuality.key == option.key
                        TvFocusableRow(
                            selected = isSelected,
                            onClick = {
                                applyQuality(option)
                                onQualityMenuVisibleChange(false)
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = option.label,
                                        color = if (isSelected) TvColors.AccentCyan else TvColors.TextPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                    val sub = when (option) {
                                        is QualityOption.AutoHighest -> "Forces maximum available bitrate"
                                        is QualityOption.AdaptiveTrack -> "${option.width}x${option.height} • ${option.bitrate / 1000} kbps"
                                        is QualityOption.DirectVariant -> if (option.stream.isAdaptive) "Adaptive stream" else "Direct MP4 stream"
                                    }
                                    Text(
                                        text = sub,
                                        color = TvColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Selected",
                                        tint = TvColors.AccentCyan
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                TvFocusableButton(
                    text = "Close",
                    onClick = { onQualityMenuVisibleChange(false) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun TvPlayerSeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    isFocused: Boolean,
    isScrubbing: Boolean,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onScrubStep: (Long) -> Unit,
    onScrubToPosition: (Long, Boolean) -> Unit,
    onCommitScrub: () -> Unit,
    onTogglePlayPause: () -> Unit
) {
    var barWidthPx by remember { mutableIntStateOf(1) }
    var pillWidthPx by remember { mutableIntStateOf(0) }

    val activeFraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val bufferedFraction = if (durationMs > 0L) {
        (bufferedMs.toFloat() / durationMs.toFloat()).coerceIn(activeFraction, 1f)
    } else 0f

    fun posForX(xPx: Float): Long {
        if (durationMs <= 0L) return 0L
        val fraction = (xPx / barWidthPx.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        return (fraction * durationMs).toLong()
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        if ((isFocused || isScrubbing) && durationMs > 0L) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp)
            ) {
                val thumbX = activeFraction * barWidthPx.toFloat()
                val pillX = (thumbX - pillWidthPx / 2f)
                    .roundToInt()
                    .coerceIn(0, (barWidthPx - pillWidthPx).coerceAtLeast(0))
                val pillAccent = if (isScrubbing) TvColors.AccentAmber else TvColors.AccentCyan
                Box(
                    modifier = Modifier
                        .offset { IntOffset(pillX, 0) }
                        .onSizeChanged { pillWidthPx = it.width }
                        .clip(RoundedCornerShape(8.dp))
                        .background(TvColors.SurfaceElevated.copy(alpha = 0.96f))
                        .border(1.dp, pillAccent, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isFocused && !isScrubbing) {
                            "${formatDuration(positionMs)}  •  ◀ Scrub ▶"
                        } else {
                            formatDuration(positionMs)
                        },
                        color = pillAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .focusRequester(focusRequester)
                .onFocusChanged { onFocusChanged(it.isFocused) }
                .onPreviewKeyEvent { event ->
                    val code = event.nativeKeyEvent.keyCode
                    when (event.type) {
                        KeyEventType.KeyDown -> when (code) {
                            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (durationMs > 0L) {
                                    val rep = event.nativeKeyEvent.repeatCount
                                    val stepMs = when {
                                        rep <= 1 -> 10_000L
                                        rep <= 6 -> 15_000L
                                        rep <= 15 -> 30_000L
                                        else -> 60_000L
                                    }
                                    onScrubStep(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -stepMs else stepMs)
                                    true
                                } else {
                                    false
                                }
                            }
                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                                if (isScrubbing) onCommitScrub() else onTogglePlayPause()
                                true
                            }
                            else -> false
                        }
                        KeyEventType.KeyUp -> {
                            if ((code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) && isScrubbing) {
                                onCommitScrub()
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                }
                .onSizeChanged { barWidthPx = it.width }
                .pointerInput(durationMs) {
                    detectTapGestures { offset ->
                        if (durationMs > 0L) {
                            onScrubToPosition(posForX(offset.x), true)
                        }
                    }
                }
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { start ->
                            if (durationMs > 0L) {
                                onScrubToPosition(posForX(start.x), false)
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            if (durationMs > 0L) {
                                onScrubToPosition(posForX(change.position.x), false)
                            }
                        },
                        onDragEnd = { onCommitScrub() },
                        onDragCancel = { onCommitScrub() }
                    )
                }
                .focusable()
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackHeightPx = (if (isFocused || isScrubbing) 10.dp else 6.dp).toPx()
                val topY = (size.height - trackHeightPx) / 2f
                val corner = CornerRadius(trackHeightPx / 2f, trackHeightPx / 2f)
                val fillColor = if (isScrubbing) TvColors.AccentAmber else TvColors.AccentCyan

                // Background track
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.22f),
                    topLeft = Offset(0f, topY),
                    size = Size(size.width, trackHeightPx),
                    cornerRadius = corner
                )

                // Buffered progress
                if (bufferedFraction > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.42f),
                        topLeft = Offset(0f, topY),
                        size = Size(size.width * bufferedFraction, trackHeightPx),
                        cornerRadius = corner
                    )
                }

                // Active progress
                val activeW = size.width * activeFraction
                if (activeW > 0f) {
                    drawRoundRect(
                        color = fillColor,
                        topLeft = Offset(0f, topY),
                        size = Size(activeW, trackHeightPx),
                        cornerRadius = corner
                    )
                }

                // Thumb
                val thumbCenterX = activeW.coerceIn(0f, size.width)
                val centerY = size.height / 2f
                if (isFocused || isScrubbing) {
                    drawCircle(
                        color = fillColor.copy(alpha = 0.32f),
                        radius = 12.dp.toPx(),
                        center = Offset(thumbCenterX, centerY)
                    )
                    drawCircle(
                        color = fillColor,
                        radius = 8.dp.toPx(),
                        center = Offset(thumbCenterX, centerY)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 5.5.dp.toPx(),
                        center = Offset(thumbCenterX, centerY)
                    )
                } else if (durationMs > 0L) {
                    drawCircle(
                        color = fillColor,
                        radius = 5.dp.toPx(),
                        center = Offset(thumbCenterX, centerY)
                    )
                }
            }
        }
    }
}

private fun buildMediaItem(stream: VideoStream): MediaItem {
    val builder = MediaItem.Builder().setUri(stream.url)
    val mime = stream.mimeType?.lowercase().orEmpty()
    when {
        mime.contains("mpegurl") -> builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        mime.contains("dash") -> builder.setMimeType(MimeTypes.APPLICATION_MPD)
        mime.contains("mp4") -> builder.setMimeType(MimeTypes.VIDEO_MP4)
        mime.contains("webm") -> builder.setMimeType(MimeTypes.VIDEO_WEBM)
    }
    return builder.build()
}

private fun extractAdaptiveVideoTracks(tracks: Tracks): List<QualityOption.AdaptiveTrack> {
    val result = ArrayList<QualityOption.AdaptiveTrack>()
    val seenKeys = HashSet<String>()
    for ((gIdx, group) in tracks.groups.withIndex()) {
        if (group.type != C.TRACK_TYPE_VIDEO) continue
        for (tIdx in 0 until group.length) {
            val support = group.getTrackSupport(tIdx)
            if (support == C.FORMAT_UNSUPPORTED_TYPE ||
                support == C.FORMAT_UNSUPPORTED_SUBTYPE ||
                support == C.FORMAT_UNSUPPORTED_DRM
            ) {
                continue
            }
            val fmt = group.getTrackFormat(tIdx)
            val height = fmt.height.coerceAtLeast(0)
            val width = fmt.width.coerceAtLeast(0)
            val bitrate = fmt.bitrate.coerceAtLeast(0)
            if (height <= 0 && bitrate <= 0) continue

            val label = when {
                height >= 2160 -> "${height}p 4K"
                height >= 1440 -> "${height}p QHD"
                height >= 1080 -> "${height}p HD"
                height > 0 -> "${height}p"
                else -> "${bitrate / 1000} kbps"
            }
            val dedup = "${height}_${bitrate / 100_000}"
            if (seenKeys.add(dedup)) {
                result.add(
                    QualityOption.AdaptiveTrack(
                        groupIndex = gIdx,
                        trackIndex = tIdx,
                        width = width,
                        height = height,
                        bitrate = bitrate,
                        label = label
                    )
                )
            }
        }
    }
    return result
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) {
        String.format("%d:%02d:%02d", h, m, s)
    } else {
        String.format("%02d:%02d", m, s)
    }
}

private const val DEFAULT_DESKTOP_UA = TubeWebViewController.DESKTOP_UA
