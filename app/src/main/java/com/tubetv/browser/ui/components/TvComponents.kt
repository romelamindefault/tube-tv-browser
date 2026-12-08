package com.tubetv.browser.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tubetv.browser.ui.theme.TvColors

@Composable
fun TvFocusableButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    highlighted: Boolean = false,
    accentColor: Color = TvColors.AccentCyan,
    enabled: Boolean = true
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, label = "btnScale")
    val bg by animateColorAsState(
        when {
            !enabled -> TvColors.Surface.copy(alpha = 0.5f)
            focused -> TvColors.SurfaceFocused
            highlighted -> accentColor.copy(alpha = 0.22f)
            else -> TvColors.SurfaceElevated
        },
        label = "btnBg"
    )
    val borderColor = when {
        focused -> accentColor
        highlighted -> accentColor.copy(alpha = 0.65f)
        else -> TvColors.BorderSubtle
    }

    Row(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(if (focused) 2.5.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable(enabled)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = when {
                    !enabled -> TvColors.TextSecondary.copy(alpha = 0.5f)
                    focused || highlighted -> accentColor
                    else -> TvColors.TextPrimary
                },
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = text,
            color = if (enabled) TvColors.TextPrimary else TvColors.TextSecondary.copy(alpha = 0.5f),
            fontSize = 14.sp,
            fontWeight = if (focused || highlighted) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun TvFocusableIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    accentColor: Color = TvColors.AccentCyan,
    enabled: Boolean = true
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "iconScale")
    val bg by animateColorAsState(
        when {
            !enabled -> TvColors.Surface.copy(alpha = 0.45f)
            focused -> TvColors.SurfaceFocused
            highlighted -> accentColor.copy(alpha = 0.24f)
            else -> TvColors.SurfaceElevated
        },
        label = "iconBg"
    )
    val borderColor = when {
        focused -> accentColor
        highlighted -> accentColor.copy(alpha = 0.65f)
        else -> TvColors.BorderSubtle
    }

    Box(
        modifier = modifier
            .scale(scale)
            .size(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(if (focused) 2.5.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable(enabled)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                !enabled -> TvColors.TextSecondary.copy(alpha = 0.4f)
                focused || highlighted -> accentColor
                else -> TvColors.TextPrimary
            },
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
fun TvFocusableChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    accentColor: Color = TvColors.AccentCyan
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, label = "chipScale")
    val bg = when {
        focused -> TvColors.SurfaceFocused
        selected -> accentColor.copy(alpha = 0.22f)
        else -> TvColors.SurfaceElevated
    }
    val borderColor = when {
        focused -> accentColor
        selected -> accentColor.copy(alpha = 0.7f)
        else -> TvColors.BorderSubtle
    }

    Box(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .border(if (focused) 2.dp else 1.dp, borderColor, RoundedCornerShape(20.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            text = text,
            color = if (focused || selected) accentColor else TvColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
fun TvFocusableRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    accentColor: Color = TvColors.AccentCyan,
    content: @Composable RowScope.() -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.02f else 1f, label = "rowScale")
    val bg by animateColorAsState(
        when {
            focused -> TvColors.SurfaceFocused
            selected -> accentColor.copy(alpha = 0.14f)
            else -> TvColors.SurfaceElevated
        },
        label = "rowBg"
    )
    val borderColor = when {
        focused -> accentColor
        selected -> accentColor.copy(alpha = 0.55f)
        else -> TvColors.BorderSubtle
    }

    Row(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(if (focused) 2.5.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
fun TvToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    TvFocusableRow(
        selected = checked,
        onClick = { onToggle(!checked) },
        modifier = modifier
    ) {
        androidx.compose.foundation.layout.Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = TvColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = TvColors.TextSecondary,
                fontSize = 12.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = TvColors.AccentCyan,
                uncheckedThumbColor = TvColors.TextSecondary,
                uncheckedTrackColor = TvColors.Surface
            )
        )
    }
}
