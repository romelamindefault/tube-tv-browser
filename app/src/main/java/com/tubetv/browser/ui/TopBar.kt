package com.tubetv.browser.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AdsClick
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tubetv.browser.adblock.AdBlockStats
import com.tubetv.browser.browser.WebViewUiState
import com.tubetv.browser.data.Channel
import com.tubetv.browser.player.VideoStream
import com.tubetv.browser.ui.components.TvFocusableButton
import com.tubetv.browser.ui.components.TvFocusableIconButton
import com.tubetv.browser.ui.theme.TvColors

@Composable
fun TopBar(
    visible: Boolean,
    activeChannel: Channel?,
    webState: WebViewUiState,
    detectedStreams: List<VideoStream>,
    adBlockStats: AdBlockStats,
    adBlockEnabled: Boolean,
    cursorModeEnabled: Boolean,
    onOpenHome: () -> Unit,
    onOpenChannels: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onOpenUrlInput: () -> Unit,
    onPlayStream: () -> Unit,
    onToggleCursorMode: () -> Unit,
    onOpenAdBlock: () -> Unit,
    onOpenSettings: () -> Unit,
    onCloseTopBar: () -> Unit,
    onAnyFocusOrInteraction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val channelsBtnFocus = remember { FocusRequester() }
    val playBtnFocus = remember { FocusRequester() }

    LaunchedEffect(visible) {
        if (visible) {
            runCatching {
                if (detectedStreams.isNotEmpty()) {
                    playBtnFocus.requestFocus()
                } else {
                    channelsBtnFocus.requestFocus()
                }
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { -it },
        exit = fadeOut() + slideOutVertically { -it },
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(TvColors.Background.copy(alpha = 0.94f))
                .border(1.dp, TvColors.BorderSubtle)
                .onFocusChanged { if (it.hasFocus) onAnyFocusOrInteraction() }
        ) {
            // Row 1: Navigation + Full-width URL Address Bar + Play Stream Button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TvFocusableIconButton(
                    icon = Icons.Rounded.Home,
                    contentDescription = "Channel Home",
                    onClick = onOpenHome
                )

                TvFocusableIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    enabled = webState.canGoBack,
                    onClick = onBack
                )

                TvFocusableIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Forward",
                    enabled = webState.canGoForward,
                    onClick = onForward
                )

                TvFocusableIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Reload",
                    onClick = onReload
                )

                // Full-width regular URL / Search Bar
                var urlFocused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (urlFocused) TvColors.SurfaceFocused else TvColors.Surface)
                        .border(
                            if (urlFocused) 2.5.dp else 1.dp,
                            if (urlFocused) TvColors.AccentCyan else TvColors.BorderSubtle,
                            RoundedCornerShape(10.dp)
                        )
                        .onFocusChanged {
                            urlFocused = it.isFocused
                            if (it.isFocused) onAnyFocusOrInteraction()
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onOpenUrlInput
                        )
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = if (webState.url.startsWith("https://")) TvColors.AccentGreen else TvColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = webState.url.ifBlank { "Enter URL or search..." },
                        color = if (webState.url.isNotBlank()) TvColors.TextPrimary else TvColors.TextSecondary,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Always-visible HD Player Launch Button when streams are detected
                if (detectedStreams.isNotEmpty()) {
                    val best = detectedStreams.first()
                    TvFocusableButton(
                        text = "Play ${best.displayLabel}",
                        icon = Icons.Rounded.PlayCircle,
                        highlighted = true,
                        accentColor = TvColors.AccentAmber,
                        onClick = onPlayStream,
                        modifier = Modifier.focusRequester(playBtnFocus)
                    )
                }
            }

            // Row 2: Channels + Cursor/Focus Mode + AdBlock + Settings + Hide Menu
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TvFocusableButton(
                    text = activeChannel?.name ?: "Channels",
                    icon = Icons.Rounded.Tv,
                    highlighted = true,
                    onClick = onOpenChannels,
                    modifier = Modifier.focusRequester(channelsBtnFocus)
                )

                TvFocusableButton(
                    text = if (cursorModeEnabled) "Mouse Cursor" else "Focus Mode",
                    icon = if (cursorModeEnabled) Icons.Rounded.Mouse else Icons.Rounded.AdsClick,
                    highlighted = cursorModeEnabled,
                    onClick = onToggleCursorMode
                )

                TvFocusableButton(
                    text = if (adBlockEnabled) "AdBlock: ${adBlockStats.sessionBlocked}" else "AdBlock Off",
                    icon = Icons.Rounded.Shield,
                    highlighted = adBlockEnabled,
                    accentColor = if (adBlockEnabled) TvColors.AccentGreen else TvColors.AccentDanger,
                    onClick = onOpenAdBlock
                )

                TvFocusableButton(
                    text = "Settings",
                    icon = Icons.Rounded.Settings,
                    onClick = onOpenSettings
                )

                Spacer(modifier = Modifier.weight(1f))

                TvFocusableButton(
                    text = "Hide Menu",
                    icon = Icons.Rounded.Close,
                    onClick = onCloseTopBar
                )
            }

            if (webState.isLoading) {
                LinearProgressIndicator(
                    progress = { (webState.progress.coerceIn(0, 100) / 100f) },
                    color = TvColors.AccentCyan,
                    trackColor = TvColors.Surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(TvColors.BorderSubtle.copy(alpha = 0.4f))
                )
            }
        }
    }
}
