package com.tubetv.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tubetv.browser.data.AppSettings
import com.tubetv.browser.ui.components.TvFocusableButton
import com.tubetv.browser.ui.components.TvFocusableIconButton
import com.tubetv.browser.ui.components.TvToggleRow
import com.tubetv.browser.ui.theme.TvColors

@Composable
fun SettingsDialog(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onOpenAdBlock: () -> Unit,
    onClearDataNow: () -> Unit,
    lastCrashLog: String? = null,
    onClearCrashLog: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 540.dp, max = 680.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(TvColors.Surface)
                .border(1.5.dp, TvColors.BorderSubtle, RoundedCornerShape(18.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "TubeTV Settings",
                    color = TvColors.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                TvFocusableIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close Settings",
                    onClick = onDismiss
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TvFocusableButton(
                    text = "AdBlock & Custom Filter Lists (Fanboy / EasyList)",
                    icon = Icons.Rounded.Shield,
                    highlighted = true,
                    accentColor = TvColors.AccentGreen,
                    onClick = onOpenAdBlock,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(firstFocus)
                )

                TvToggleRow(
                    title = "Auto Native Player",
                    subtitle = "Launch fast fullscreen ExoPlayer automatically when video plays",
                    checked = settings.autoNativePlayer,
                    onToggle = { v -> onUpdateSettings { it.copy(autoNativePlayer = v) } }
                )

                TvToggleRow(
                    title = "Highest Quality by Default",
                    subtitle = "Force maximum resolution & bitrate; override manually via D-pad anytime",
                    checked = settings.defaultHighestQuality,
                    onToggle = { v -> onUpdateSettings { it.copy(defaultHighestQuality = v) } }
                )

                TvToggleRow(
                    title = "Global Site & Video AdBlocker",
                    subtitle = "Block ad networks, VAST/VMAP pre-rolls, and popunders across channels",
                    checked = settings.adBlockGlobalEnabled,
                    onToggle = { v -> onUpdateSettings { it.copy(adBlockGlobalEnabled = v) } }
                )

                TvToggleRow(
                    title = "Default Virtual Cursor Mode",
                    subtitle = "Use D-pad as a smooth TV pointer on web pages",
                    checked = settings.defaultCursorMode,
                    onToggle = { v -> onUpdateSettings { it.copy(defaultCursorMode = v) } }
                )

                TvToggleRow(
                    title = "Video Color Fix (Texture Mode)",
                    subtitle = "Enable if video shows red/cyan doubling or chroma artifacts on your TV",
                    checked = settings.useTextureVideoSurface,
                    onToggle = { v -> onUpdateSettings { it.copy(useTextureVideoSurface = v) } }
                )

                TvToggleRow(
                    title = "Clear Browsing Data on Exit",
                    subtitle = "Automatically wipe cookies, cache, and history when closing TubeTV",
                    checked = settings.clearDataOnExit,
                    onToggle = { v -> onUpdateSettings { it.copy(clearDataOnExit = v) } }
                )

                if (!lastCrashLog.isNullOrBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(TvColors.AccentDanger.copy(alpha = 0.12f))
                            .border(1.dp, TvColors.AccentDanger.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Last Crash Log",
                                color = TvColors.AccentDanger,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            TvFocusableButton(
                                text = "Clear Log",
                                accentColor = TvColors.AccentDanger,
                                onClick = onClearCrashLog
                            )
                        }
                        Text(
                            text = lastCrashLog,
                            color = TvColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvFocusableButton(
                    text = "Clear Data Now",
                    icon = Icons.Rounded.DeleteSweep,
                    accentColor = TvColors.AccentDanger,
                    onClick = onClearDataNow
                )
                TvFocusableButton(
                    text = "Done",
                    highlighted = true,
                    onClick = onDismiss
                )
            }
        }
    }
}
