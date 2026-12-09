package com.tubetv.browser.ui

import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tubetv.browser.browser.VirtualCursorOverlay
import com.tubetv.browser.player.NativeVideoPlayer
import com.tubetv.browser.ui.components.TvFocusableButton
import com.tubetv.browser.ui.theme.TvColors

@Composable
fun MainScreen(
    viewModel: BrowserViewModel,
    onExitApp: () -> Unit = {}
) {
    val channels by viewModel.channels.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val subscriptions by viewModel.subscriptions.collectAsStateWithLifecycle()
    val customRules by viewModel.customRules.collectAsStateWithLifecycle()
    val isFilterBusy by viewModel.isFilterBusy.collectAsStateWithLifecycle()
    val adBlockStats by viewModel.adBlockStats.collectAsStateWithLifecycle()
    val webState by viewModel.webUiState.collectAsStateWithLifecycle()
    val webViewGeneration by viewModel.webViewGeneration.collectAsStateWithLifecycle()
    val detectedStreams by viewModel.detectedStreams.collectAsStateWithLifecycle()
    val cursorState by viewModel.cursorState.collectAsStateWithLifecycle()

    val isHomeScreen by viewModel.isHomeScreen.collectAsStateWithLifecycle()
    val activeChannel by viewModel.activeChannel.collectAsStateWithLifecycle()
    val drawerOpen by viewModel.channelDrawerOpen.collectAsStateWithLifecycle()
    val topBarVisible by viewModel.topBarVisible.collectAsStateWithLifecycle()
    val cursorModeEnabled by viewModel.cursorModeEnabled.collectAsStateWithLifecycle()
    val activeModal by viewModel.activeModal.collectAsStateWithLifecycle()
    val playerSession by viewModel.playerSession.collectAsStateWithLifecycle()
    val playerQualityMenuOpen by viewModel.playerQualityMenuOpen.collectAsStateWithLifecycle()
    val channelBanner by viewModel.channelBanner.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val lastCrashLog by viewModel.lastCrashLog.collectAsStateWithLifecycle()

    val effectiveAdBlock = settings.adBlockGlobalEnabled && (activeChannel?.adBlockEnabled ?: true)

    LaunchedEffect(isHomeScreen, playerSession != null) {
        viewModel.webController.setActive(!isHomeScreen && playerSession == null)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .onSizeChanged { size ->
                viewModel.cursorController.updateViewport(size.width, size.height)
            }
    ) {
        // 1. Android WebView engine surface
        key(webViewGeneration) {
            AndroidView(
                factory = {
                    viewModel.getOrCreateWebView().also { wv ->
                        (wv.parent as? android.view.ViewGroup)?.removeView(wv)
                    }
                },
                update = { wv ->
                    wv.visibility = if (isHomeScreen || playerSession != null) View.INVISIBLE else View.VISIBLE
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // 2. Dedicated TV Channel Guide Homepage
        if (isHomeScreen) {
            HomeScreen(
                channels = channels,
                adBlockStats = adBlockStats,
                adBlockEnabled = settings.adBlockGlobalEnabled,
                onSelectChannel = { viewModel.selectChannel(it) },
                onAddChannel = { viewModel.openModal(ActiveModal.ChannelEditor(null)) },
                onEditChannel = { viewModel.openModal(ActiveModal.ChannelEditor(it)) },
                onDeleteChannel = { viewModel.deleteChannel(it.id) },
                onImportChannels = { viewModel.openModal(ActiveModal.ImportChannels) },
                onOpenUrlInput = { viewModel.openModal(ActiveModal.UrlInput) },
                onOpenAdBlock = { viewModel.openModal(ActiveModal.AdBlock) },
                onOpenSettings = { viewModel.openModal(ActiveModal.Settings) }
            )
        }

        // 3. Corner Menu/Home hotspot pill + classic Mouse Cursor overlay inside WebView
        val showCursor = !isHomeScreen &&
            cursorModeEnabled &&
            playerSession == null &&
            webState.customFullscreenView == null &&
            !drawerOpen &&
            !topBarVisible &&
            activeModal == ActiveModal.None

        if (showCursor) {
            val hotspotActive = cursorState.isHoveringMenuHotspot
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        if (hotspotActive) TvColors.AccentCyan.copy(alpha = 0.9f)
                        else TvColors.Surface.copy(alpha = 0.72f)
                    )
                    .border(
                        width = if (hotspotActive) 2.dp else 1.dp,
                        color = if (hotspotActive) Color.White else TvColors.BorderSubtle,
                        shape = RoundedCornerShape(20.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Menu,
                    contentDescription = "Menu",
                    tint = if (hotspotActive) Color.Black else TvColors.TextPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Menu",
                    color = if (hotspotActive) Color.Black else TvColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        VirtualCursorOverlay(
            cursorState = cursorState,
            visible = showCursor
        )

        // 4. Auto-hiding TV Top Bar
        TopBar(
            visible = !isHomeScreen && topBarVisible && playerSession == null,
            activeChannel = activeChannel,
            webState = webState,
            detectedStreams = detectedStreams,
            adBlockStats = adBlockStats,
            adBlockEnabled = effectiveAdBlock,
            cursorModeEnabled = cursorModeEnabled,
            onOpenHome = { viewModel.openHomeScreen() },
            onOpenChannels = { viewModel.toggleChannelDrawer(true) },
            onBack = { viewModel.navigateBackFromWeb() },
            onForward = { viewModel.webController.goForward() },
            onReload = { viewModel.webController.reload() },
            onOpenUrlInput = { viewModel.openModal(ActiveModal.UrlInput) },
            onPlayStream = { viewModel.openStreamInNativePlayer() },
            onToggleCursorMode = { viewModel.toggleCursorMode() },
            onOpenAdBlock = { viewModel.openModal(ActiveModal.AdBlock) },
            onOpenSettings = { viewModel.openModal(ActiveModal.Settings) },
            onCloseTopBar = { viewModel.hideTopBar() },
            onAnyFocusOrInteraction = { viewModel.touchTopBar() },
            modifier = Modifier.align(Alignment.TopCenter)
        )

        // 5. Left TV Channel Drawer
        ChannelDrawer(
            visible = !isHomeScreen && drawerOpen && playerSession == null,
            channels = channels,
            activeChannelId = activeChannel?.id,
            onSelectChannel = { viewModel.selectChannel(it) },
            onAddChannel = { viewModel.openModal(ActiveModal.ChannelEditor(null)) },
            onImportChannels = { viewModel.openModal(ActiveModal.ImportChannels) },
            onEditChannel = { viewModel.openModal(ActiveModal.ChannelEditor(it)) },
            onDeleteChannel = { viewModel.deleteChannel(it.id) },
            onMoveChannel = { from, to -> viewModel.moveChannel(from, to) },
            onClose = { viewModel.toggleChannelDrawer(false) }
        )

        // 6. Channel Zap Banner OSD (top-right)
        AnimatedVisibility(
            visible = !isHomeScreen && channelBanner != null && playerSession == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 82.dp, end = 32.dp)
        ) {
            channelBanner?.let { banner ->
                val accent = Color(banner.channel.accentColorHex)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(TvColors.Surface.copy(alpha = 0.94f))
                        .border(1.5.dp, accent, RoundedCornerShape(14.dp))
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accent.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = String.format("%02d", banner.channelNumber),
                            color = accent,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Column {
                        Text(
                            text = banner.channel.name,
                            color = TvColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${banner.channel.category} • CH+/CH- to zap",
                            color = TvColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // 6b. HTML5 Fullscreen fallback view (if MSE video isn't handled by ExoPlayer)
        webState.customFullscreenView?.let { fsView ->
            if (playerSession == null) {
                AndroidView(
                    factory = { fsView },
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                )
            }
        }

        // 7. Fullscreen Highest-Quality Native Video Player
        playerSession?.let { session ->
            NativeVideoPlayer(
                session = session,
                channelName = activeChannel?.name ?: "TubeTV",
                useTextureSurface = settings.useTextureVideoSurface,
                qualityMenuVisible = playerQualityMenuOpen,
                onQualityMenuVisibleChange = { viewModel.setPlayerQualityMenuOpen(it) },
                onToggleTextureSurface = {
                    val next = !settings.useTextureVideoSurface
                    viewModel.updateSettings { it.copy(useTextureVideoSurface = next) }
                    viewModel.showToast(if (next) "Switched to Texture video surface" else "Switched to SurfaceView")
                },
                onManualQualitySelected = { viewModel.markManualQualitySelected() },
                onBackClose = { viewModel.closeNativePlayerStayOnPage() },
                onStayOnPage = { viewModel.closeNativePlayerStayOnPage() },
                onPrevChannel = { viewModel.zapPrevChannel() },
                onNextChannel = { viewModel.zapNextChannel() }
            )
        }

        // 8. Modals (available from both Homepage and Browser)
        when (val modal = activeModal) {
            ActiveModal.None -> Unit
            ActiveModal.UrlInput -> {
                UrlInputDialog(
                    initialUrl = if (isHomeScreen) "" else webState.url,
                    onNavigate = { viewModel.loadCustomUrl(it) },
                    onDismiss = { viewModel.closeModal() }
                )
            }
            ActiveModal.AdBlock -> {
                AdBlockDialog(
                    adBlockGlobalEnabled = settings.adBlockGlobalEnabled,
                    stats = adBlockStats,
                    subscriptions = subscriptions,
                    customRules = customRules,
                    isBusy = isFilterBusy,
                    onToggleGlobal = { enabled ->
                        viewModel.updateSettings { it.copy(adBlockGlobalEnabled = enabled) }
                    },
                    onToggleSubscription = { id, enabled ->
                        viewModel.toggleFilterSubscription(id, enabled)
                    },
                    onAddSubscription = { name, url ->
                        viewModel.addFilterSubscription(name, url)
                    },
                    onEditSubscription = { id, name, url ->
                        viewModel.editFilterSubscription(id, name, url)
                    },
                    onRefreshSubscription = { id ->
                        viewModel.refreshFilterSubscription(id)
                    },
                    onRefreshAll = { viewModel.refreshAllFilters() },
                    onRemoveSubscription = { id -> viewModel.removeFilterSubscription(id) },
                    onAddCustomRule = { rule -> viewModel.addCustomAdRule(rule) },
                    onRemoveCustomRule = { rule -> viewModel.removeCustomAdRule(rule) },
                    onDismiss = { viewModel.closeModal() }
                )
            }
            ActiveModal.Settings -> {
                SettingsDialog(
                    settings = settings,
                    onUpdateSettings = { viewModel.updateSettings(it) },
                    onOpenAdBlock = { viewModel.openModal(ActiveModal.AdBlock) },
                    onClearDataNow = { viewModel.clearPrivateDataNow() },
                    lastCrashLog = lastCrashLog,
                    onClearCrashLog = { viewModel.clearLastCrashLog() },
                    onDismiss = { viewModel.closeModal() }
                )
            }
            is ActiveModal.ChannelEditor -> {
                ChannelEditorDialog(
                    existing = modal.existing,
                    onSave = { ch, isNew -> viewModel.saveChannel(ch, isNew) },
                    onDismiss = { viewModel.closeModal() }
                )
            }
            ActiveModal.ImportChannels -> {
                ImportChannelsDialog(
                    onImport = { text, replace -> viewModel.importChannelsFromText(text, replace) },
                    onDismiss = { viewModel.closeModal() }
                )
            }
            ActiveModal.ExitConfirm -> {
                ExitConfirmDialog(
                    onStay = { viewModel.closeModal() },
                    onConfirmExit = onExitApp
                )
            }
        }

        // 9. Stream Ready badge in browser when Native Player isn't currently open
        AnimatedVisibility(
            visible = !isHomeScreen &&
                playerSession == null &&
                detectedStreams.isNotEmpty() &&
                !topBarVisible &&
                !drawerOpen &&
                activeModal == ActiveModal.None,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(18.dp)
        ) {
            val best = detectedStreams.first()
            val playHovered = cursorModeEnabled && cursorState.isHoveringPlayHotspot
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        if (playHovered) TvColors.AccentAmber.copy(alpha = 0.94f)
                        else TvColors.Surface.copy(alpha = 0.88f)
                    )
                    .border(
                        width = if (playHovered) 2.dp else 1.dp,
                        color = if (playHovered) Color.White else TvColors.AccentAmber,
                        shape = RoundedCornerShape(20.dp)
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Play ${best.displayLabel}",
                    color = if (playHovered) Color.Black else TvColors.AccentAmber,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // 10. Lightweight Toast Banner
        AnimatedVisibility(
            visible = toastMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(TvColors.SurfaceElevated.copy(alpha = 0.95f))
                    .border(1.dp, TvColors.AccentCyan.copy(alpha = 0.7f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                Text(
                    text = toastMessage ?: "",
                    color = TvColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun ExitConfirmDialog(
    onStay: () -> Unit,
    onConfirmExit: () -> Unit
) {
    val stayFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { stayFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 400.dp, max = 520.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(TvColors.Surface)
                .border(1.5.dp, TvColors.BorderSubtle, RoundedCornerShape(18.dp))
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Exit TubeTV?",
                color = TvColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Are you sure you want to close the app?",
                color = TvColors.TextSecondary,
                fontSize = 15.sp
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(top = 6.dp)
            ) {
                TvFocusableButton(
                    text = "Stay",
                    highlighted = true,
                    onClick = onStay,
                    modifier = Modifier.focusRequester(stayFocus)
                )
                TvFocusableButton(
                    text = "Exit App",
                    accentColor = TvColors.AccentDanger,
                    highlighted = true,
                    onClick = onConfirmExit
                )
            }
        }
    }
}
