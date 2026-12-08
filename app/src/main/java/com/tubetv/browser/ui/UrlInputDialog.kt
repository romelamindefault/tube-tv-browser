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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tubetv.browser.ui.components.TvFocusableButton
import com.tubetv.browser.ui.components.TvFocusableChip
import com.tubetv.browser.ui.components.TvTextField
import com.tubetv.browser.ui.theme.TvColors

@Composable
fun UrlInputDialog(
    initialUrl: String,
    onNavigate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf(initialUrl) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 540.dp, max = 720.dp)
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

            TvTextField(
                value = input,
                onValueChange = { input = it },
                label = "Website URL or search query (press OK to type)",
                placeholder = "https://example.com or search terms",
                requestInitialFocus = true,
                onDone = { onNavigate(input) },
                modifier = Modifier.fillMaxWidth()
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
