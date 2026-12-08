package com.tubetv.browser.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.viewinterop.AndroidView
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
        Column(modifier = Modifier.weight(1f)) {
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

/**
 * Android TV-reliable text input backed by a styled native EditText so D-pad navigation,
 * DPAD_CENTER soft-keyboard opening (Gboard TV / Leanback IME), and quick-type chips work cleanly.
 */
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    minLines: Int = 1,
    inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
    requestInitialFocus: Boolean = false,
    onDone: (() -> Unit)? = null
) {
    val latestOnValueChange = remember { mutableStateOf(onValueChange) }.apply {
        this.value = onValueChange
    }
    val latestOnDone = remember { mutableStateOf(onDone) }.apply {
        this.value = onDone
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            color = TvColors.TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        AndroidView(
            modifier = Modifier.fillMaxWidth(),
            factory = { ctx ->
                val density = ctx.resources.displayMetrics.density
                val dp = { v: Float -> (v * density).toInt() }

                fun makeBg(focused: Boolean): GradientDrawable = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 10f * density
                    setColor(if (focused) 0xFF1E2838.toInt() else 0xFF141B26.toInt())
                    setStroke(
                        if (focused) dp(2.5f) else dp(1.5f),
                        if (focused) 0xFF00E5FF.toInt() else 0xFF2B374B.toInt()
                    )
                }

                EditText(ctx).apply {
                    isFocusable = true
                    isFocusableInTouchMode = true
                    setSingleLine(singleLine)
                    if (!singleLine) {
                        this.minLines = minLines
                        maxLines = 8
                        gravity = Gravity.TOP or Gravity.START
                        this.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    } else {
                        gravity = Gravity.CENTER_VERTICAL or Gravity.START
                        this.inputType = inputType
                    }
                    imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                        if (singleLine) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_NULL

                    setTextColor(0xFFF4F7FB.toInt())
                    setHintTextColor(0xFF75859B.toInt())
                    hint = placeholder
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
                    background = makeBg(false)
                    setText(value)
                    setSelection(text?.length ?: 0)

                    setOnFocusChangeListener { v, hasFocus ->
                        v.background = makeBg(hasFocus)
                    }

                    setOnClickListener { v ->
                        v.requestFocus()
                        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        imm?.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
                    }

                    setOnKeyListener { v, keyCode, event ->
                        if (event.action == KeyEvent.ACTION_UP &&
                            (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
                        ) {
                            v.requestFocus()
                            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                            imm?.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
                            true
                        } else {
                            false
                        }
                    }

                    setOnEditorActionListener { _, actionId, _ ->
                        if (actionId == EditorInfo.IME_ACTION_DONE ||
                            actionId == EditorInfo.IME_ACTION_GO ||
                            actionId == EditorInfo.IME_ACTION_NEXT
                        ) {
                            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                            imm?.hideSoftInputFromWindow(windowToken, 0)
                            latestOnDone.value?.invoke()
                            true
                        } else {
                            false
                        }
                    }

                    addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                        override fun afterTextChanged(s: Editable?) {
                            if (tag == "syncing") return
                            val newStr = s?.toString() ?: ""
                            latestOnValueChange.value(newStr)
                        }
                    })

                    if (requestInitialFocus) {
                        post { requestFocus() }
                    }
                }
            },
            update = { editText ->
                val current = editText.text?.toString() ?: ""
                if (current != value) {
                    editText.tag = "syncing"
                    editText.setText(value)
                    editText.setSelection(value.length)
                    editText.tag = null
                }
            }
        )
    }
}
