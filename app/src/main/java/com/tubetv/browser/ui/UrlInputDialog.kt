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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tubetv.browser.ui.components.TvFocusableButton
import com.tubetv.browser.ui.components.TvFocusableChip
import com.tubetv.browser.ui.theme.TvColors

@Composable
fun UrlInputDialog(
    initialUrl: String,
    onNavigate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf(initialUrl) }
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
                .widthIn(min = 520.dp, max = 700.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(TvColors.Surface)
                .border(1.5.dp, TvColors.BorderSubtle, RoundedCornerShape(18.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Go to URL or Search",
                color = TvColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                label = { Text("Website URL or search query") },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go
                ),
                keyboardActions = KeyboardActions(
                    onGo = { onNavigate(input) }
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = TvColors.AccentCyan,
                    unfocusedBorderColor = TvColors.BorderSubtle,
                    focusedTextColor = TvColors.TextPrimary,
                    unfocusedTextColor = TvColors.TextPrimary,
                    focusedLabelColor = TvColors.AccentCyan,
                    unfocusedLabelColor = TvColors.TextSecondary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(fieldFocus)
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("https://", "www.", ".com", ".tv", ".net", ".org").forEach { snippet ->
                    TvFocusableChip(
                        text = snippet,
                        onClick = { input += snippet }
                    )
                }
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
                    text = "Go",
                    icon = Icons.Rounded.Public,
                    highlighted = true,
                    onClick = { onNavigate(input) }
                )
            }
        }
    }
}
