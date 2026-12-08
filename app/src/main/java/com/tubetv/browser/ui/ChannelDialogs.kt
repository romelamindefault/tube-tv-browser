package com.tubetv.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tubetv.browser.data.Channel
import com.tubetv.browser.ui.components.TvFocusableButton
import com.tubetv.browser.ui.components.TvFocusableChip
import com.tubetv.browser.ui.components.TvFocusableIconButton
import com.tubetv.browser.ui.components.TvToggleRow
import com.tubetv.browser.ui.theme.TvColors
import java.util.UUID

@Composable
fun ChannelEditorDialog(
    existing: Channel?,
    onSave: (Channel, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val isNew = existing == null
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var url by remember { mutableStateOf(existing?.url ?: "https://") }
    var category by remember { mutableStateOf(existing?.category ?: "Tube") }
    var accentHex by remember { mutableLongStateOf(existing?.accentColorHex ?: 0xFF00E5FF) }
    var desktopMode by remember { mutableStateOf(existing?.desktopMode ?: true) }
    var adBlockEnabled by remember { mutableStateOf(existing?.adBlockEnabled ?: true) }
    var autoNativePlayer by remember { mutableStateOf(existing?.autoNativePlayer ?: true) }

    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { nameFocus.requestFocus() }
    }

    val colorChoices = listOf(
        "Cyan" to 0xFF00E5FFL,
        "Amber" to 0xFFFFB300L,
        "Mint" to 0xFF69F0AEL,
        "Coral" to 0xFFFF4D6DL,
        "Violet" to 0xFFB388FFL
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 540.dp, max = 700.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(TvColors.Surface)
                .border(1.5.dp, TvColors.BorderSubtle, RoundedCornerShape(18.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isNew) "Add TV Channel" else "Edit Channel",
                    color = TvColors.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                TvFocusableIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close",
                    onClick = onDismiss
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Channel Name") },
                    colors = tvTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(nameFocus)
                )

                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    singleLine = true,
                    label = { Text("Site URL (e.g. https://site.com)") },
                    colors = tvTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("https://", "www.", ".com", ".tv", ".net", ".org").forEach { suffix ->
                        TvFocusableChip(
                            text = suffix,
                            onClick = { url += suffix }
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Badge Color:", color = TvColors.TextSecondary, fontSize = 13.sp)
                    colorChoices.forEach { (label, hex) ->
                        TvFocusableChip(
                            text = label,
                            selected = accentHex == hex,
                            accentColor = Color(hex),
                            onClick = { accentHex = hex }
                        )
                    }
                }

                TvToggleRow(
                    title = "Desktop Site Mode",
                    subtitle = "Use desktop user-agent for higher quality streams and full layouts",
                    checked = desktopMode,
                    onToggle = { desktopMode = it }
                )

                TvToggleRow(
                    title = "Channel AdBlocker",
                    subtitle = "Block ads, popunders, and pre-roll video tags on this channel",
                    checked = adBlockEnabled,
                    onToggle = { adBlockEnabled = it }
                )

                TvToggleRow(
                    title = "Auto Native Player",
                    subtitle = "Launch fullscreen HD ExoPlayer automatically on video play",
                    checked = autoNativePlayer,
                    onToggle = { autoNativePlayer = it }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TvFocusableButton(
                    text = "Cancel",
                    onClick = onDismiss,
                    modifier = Modifier.padding(end = 10.dp)
                )
                TvFocusableButton(
                    text = "Save Channel",
                    icon = Icons.Rounded.Check,
                    highlighted = true,
                    onClick = {
                        val channel = Channel(
                            id = existing?.id ?: "ch_${UUID.randomUUID().toString().take(8)}",
                            name = name,
                            url = url,
                            category = category,
                            accentColorHex = accentHex,
                            desktopMode = desktopMode,
                            adBlockEnabled = adBlockEnabled,
                            autoNativePlayer = autoNativePlayer
                        )
                        onSave(channel, isNew)
                    }
                )
            }
        }
    }
}

@Composable
fun ImportChannelsDialog(
    onImport: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    var replaceExisting by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { fieldFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 560.dp, max = 720.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(TvColors.Surface)
                .border(1.5.dp, TvColors.BorderSubtle, RoundedCornerShape(18.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Import Channel List",
                color = TvColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Paste one channel per line: `Name | https://example.com` or just `example.com`",
                color = TvColors.TextSecondary,
                fontSize = 13.sp
            )

            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Channel list") },
                colors = tvTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .focusRequester(fieldFocus)
            )

            TvToggleRow(
                title = "Replace existing channels",
                subtitle = "Off appends new URLs without duplicating existing channels",
                checked = replaceExisting,
                onToggle = { replaceExisting = it }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TvFocusableButton(
                    text = "Cancel",
                    onClick = onDismiss,
                    modifier = Modifier.padding(end = 10.dp)
                )
                TvFocusableButton(
                    text = "Import Channels",
                    icon = Icons.Rounded.Check,
                    highlighted = true,
                    onClick = { onImport(text, replaceExisting) }
                )
            }
        }
    }
}

@Composable
internal fun tvTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = TvColors.AccentCyan,
    unfocusedBorderColor = TvColors.BorderSubtle,
    focusedTextColor = TvColors.TextPrimary,
    unfocusedTextColor = TvColors.TextPrimary,
    focusedLabelColor = TvColors.AccentCyan,
    unfocusedLabelColor = TvColors.TextSecondary
)
