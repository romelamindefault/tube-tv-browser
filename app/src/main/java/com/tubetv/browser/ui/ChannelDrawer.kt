package com.tubetv.browser.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tubetv.browser.data.Channel
import com.tubetv.browser.ui.components.TvFocusableButton
import com.tubetv.browser.ui.components.TvFocusableIconButton
import com.tubetv.browser.ui.components.TvFocusableRow
import com.tubetv.browser.ui.theme.TvColors

@Composable
fun ChannelDrawer(
    visible: Boolean,
    channels: List<Channel>,
    activeChannelId: String?,
    onSelectChannel: (Channel) -> Unit,
    onAddChannel: () -> Unit,
    onImportChannels: () -> Unit,
    onEditChannel: (Channel) -> Unit,
    onDeleteChannel: (Channel) -> Unit,
    onMoveChannel: (Int, Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(visible) {
        if (visible) {
            runCatching { firstFocus.requestFocus() }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInHorizontally { -it },
        exit = fadeOut() + slideOutHorizontally { -it },
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(460.dp)
                    .background(TvColors.Surface.copy(alpha = 0.98f))
                    .border(1.dp, TvColors.BorderSubtle)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "TV Channels",
                            color = TvColors.TextPrimary,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "CH+ / CH- zaps channels anytime",
                            color = TvColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    TvFocusableIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close Channels",
                        onClick = onClose
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TvFocusableButton(
                        text = "Add Channel",
                        icon = Icons.Rounded.Add,
                        highlighted = true,
                        onClick = onAddChannel,
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(firstFocus)
                    )
                    TvFocusableButton(
                        text = "Import List",
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        onClick = onImportChannels,
                        modifier = Modifier.weight(1f)
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(channels, key = { _, ch -> ch.id }) { index, channel ->
                        val isActive = channel.id == activeChannelId
                        val accent = Color(channel.accentColorHex)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TvFocusableRow(
                                selected = isActive,
                                accentColor = accent,
                                onClick = { onSelectChannel(channel) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(accent.copy(alpha = 0.18f))
                                        .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(8.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = String.format("%02d", index + 1),
                                        color = accent,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = channel.name,
                                        color = TvColors.TextPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = channel.url.substringAfter("://"),
                                        color = TvColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            TvFocusableIconButton(
                                icon = Icons.Rounded.ArrowUpward,
                                contentDescription = "Move Up",
                                enabled = index > 0,
                                onClick = { onMoveChannel(index, index - 1) }
                            )
                            TvFocusableIconButton(
                                icon = Icons.Rounded.ArrowDownward,
                                contentDescription = "Move Down",
                                enabled = index < channels.lastIndex,
                                onClick = { onMoveChannel(index, index + 1) }
                            )
                            TvFocusableIconButton(
                                icon = Icons.Rounded.Edit,
                                contentDescription = "Edit Channel",
                                onClick = { onEditChannel(channel) }
                            )
                            TvFocusableIconButton(
                                icon = Icons.Rounded.Delete,
                                contentDescription = "Delete Channel",
                                accentColor = TvColors.AccentDanger,
                                enabled = channels.size > 1,
                                onClick = { onDeleteChannel(channel.id.let { channel }) }
                            )
                        }
                    }
                }
            }
        }
    }
}
