package com.tubetv.browser.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tubetv.browser.adblock.AdBlockStats
import com.tubetv.browser.data.Channel
import com.tubetv.browser.ui.components.TvFocusableButton
import com.tubetv.browser.ui.components.TvFocusableIconButton
import com.tubetv.browser.ui.theme.TvColors

/**
 * TV Channel Guide Homepage showing all configured channels with instant open, edit, delete,
 * and add/import controls.
 */
@Composable
fun HomeScreen(
    channels: List<Channel>,
    adBlockStats: AdBlockStats,
    adBlockEnabled: Boolean,
    onSelectChannel: (Channel) -> Unit,
    onAddChannel: () -> Unit,
    onEditChannel: (Channel) -> Unit,
    onDeleteChannel: (Channel) -> Unit,
    onImportChannels: () -> Unit,
    onOpenUrlInput: () -> Unit,
    onOpenAdBlock: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val firstItemFocus = remember { FocusRequester() }

    LaunchedEffect(channels.isEmpty()) {
        runCatching { firstItemFocus.requestFocus() }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .padding(horizontal = 36.dp, vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(TvColors.AccentCyan.copy(alpha = 0.16f))
                        .border(1.5.dp, TvColors.AccentCyan, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tv,
                        contentDescription = null,
                        tint = TvColors.AccentCyan,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Column {
                    Text(
                        text = "TubeTV Channels",
                        color = TvColors.TextPrimary,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${channels.size} channels • Mouse cursor active inside sites • ${adBlockStats.totalRules} AdBlock rules",
                        color = TvColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TvFocusableButton(
                    text = "Add Channel",
                    icon = Icons.Rounded.Add,
                    highlighted = true,
                    onClick = onAddChannel,
                    modifier = if (channels.isEmpty()) Modifier.focusRequester(firstItemFocus) else Modifier
                )
                TvFocusableButton(
                    text = "Import",
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    onClick = onImportChannels
                )
                TvFocusableButton(
                    text = "Go to URL",
                    icon = Icons.Rounded.Public,
                    onClick = onOpenUrlInput
                )
                TvFocusableButton(
                    text = if (adBlockEnabled) "AdBlock ON" else "AdBlock OFF",
                    icon = Icons.Rounded.Shield,
                    highlighted = adBlockEnabled,
                    accentColor = if (adBlockEnabled) TvColors.AccentGreen else TvColors.AccentDanger,
                    onClick = onOpenAdBlock
                )
                TvFocusableIconButton(
                    icon = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    onClick = onOpenSettings
                )
            }
        }

        // Channels Grid
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(channels, key = { _, ch -> ch.id }) { index, channel ->
                ChannelGuideCard(
                    index = index,
                    channel = channel,
                    canDelete = channels.size > 1,
                    onOpen = { onSelectChannel(channel) },
                    onEdit = { onEditChannel(channel) },
                    onDelete = { onDeleteChannel(channel) },
                    openModifier = if (index == 0) Modifier.focusRequester(firstItemFocus) else Modifier
                )
            }

            item(key = "add_channel_tile") {
                AddChannelTile(onClick = onAddChannel)
            }
        }
    }
}

@Composable
private fun ChannelGuideCard(
    index: Int,
    channel: Channel,
    canDelete: Boolean,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    openModifier: Modifier = Modifier
) {
    val accent = Color(channel.accentColorHex)
    var cardFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (cardFocused) 1.02f else 1f, label = "cardScale")
    val cardBg by animateColorAsState(
        if (cardFocused) TvColors.SurfaceFocused else TvColors.Surface,
        label = "cardBg"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .clip(RoundedCornerShape(16.dp))
            .background(cardBg)
            .border(
                width = if (cardFocused) 2.5.dp else 1.2.dp,
                color = if (cardFocused) accent else TvColors.BorderSubtle,
                shape = RoundedCornerShape(16.dp)
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Main clickable channel body
        Column(
            modifier = openModifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .onFocusChanged { cardFocused = it.isFocused }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpen
                )
                .padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(accent.copy(alpha = 0.2f))
                        .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = String.format("CH %02d", index + 1),
                        color = accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (channel.adBlockEnabled) {
                        StatusTag(text = "AdBlock", color = TvColors.AccentGreen)
                    }
                    if (channel.autoNativePlayer) {
                        StatusTag(text = "HD", color = TvColors.AccentAmber)
                    }
                }
            }

            Text(
                text = channel.name,
                color = TvColors.TextPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = channel.url.substringAfter("://"),
                color = TvColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Explicit card actions: Open / Edit / Delete
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TvFocusableButton(
                text = "Watch",
                icon = Icons.Rounded.PlayArrow,
                highlighted = true,
                accentColor = accent,
                onClick = onOpen,
                modifier = Modifier.weight(1f)
            )
            TvFocusableIconButton(
                icon = Icons.Rounded.Edit,
                contentDescription = "Edit Channel",
                onClick = onEdit
            )
            TvFocusableIconButton(
                icon = Icons.Rounded.Delete,
                contentDescription = "Delete Channel",
                accentColor = TvColors.AccentDanger,
                enabled = canDelete,
                onClick = onDelete
            )
        }
    }
}

@Composable
private fun StatusTag(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun AddChannelTile(onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.02f else 1f, label = "addTileScale")
    val bg by animateColorAsState(
        if (focused) TvColors.SurfaceFocused else TvColors.Surface.copy(alpha = 0.65f),
        label = "addTileBg"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(166.dp)
            .scale(scale)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(
                width = if (focused) 2.5.dp else 1.5.dp,
                color = if (focused) TvColors.AccentCyan else TvColors.BorderSubtle,
                shape = RoundedCornerShape(16.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = null,
            tint = if (focused) TvColors.AccentCyan else TvColors.TextSecondary,
            modifier = Modifier.size(34.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Add New Channel",
            color = if (focused) TvColors.AccentCyan else TvColors.TextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "Save a site name & URL",
            color = TvColors.TextSecondary,
            fontSize = 12.sp
        )
    }
}
