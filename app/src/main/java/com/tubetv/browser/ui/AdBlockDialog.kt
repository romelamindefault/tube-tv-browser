package com.tubetv.browser.ui

import android.text.InputType
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tubetv.browser.adblock.AdBlockStats
import com.tubetv.browser.adblock.FilterListSubscription
import com.tubetv.browser.ui.components.TvFocusableButton
import com.tubetv.browser.ui.components.TvFocusableChip
import com.tubetv.browser.ui.components.TvFocusableIconButton
import com.tubetv.browser.ui.components.TvFocusableRow
import com.tubetv.browser.ui.components.TvTextField
import com.tubetv.browser.ui.theme.TvColors

@Composable
fun AdBlockDialog(
    adBlockGlobalEnabled: Boolean,
    stats: AdBlockStats,
    subscriptions: List<FilterListSubscription>,
    customRules: List<String>,
    isBusy: Boolean,
    onToggleGlobal: (Boolean) -> Unit,
    onToggleSubscription: (String, Boolean) -> Unit,
    onAddSubscription: (String, String) -> Unit,
    onEditSubscription: (String, String, String) -> Unit,
    onRefreshSubscription: (String) -> Unit,
    onRefreshAll: () -> Unit,
    onRemoveSubscription: (String) -> Unit,
    onAddCustomRule: (String) -> Unit,
    onRemoveCustomRule: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Filter Lists, 1 = Custom Rules
    var editingSubId by remember { mutableStateOf<String?>(null) }
    var newListName by remember { mutableStateOf("") }
    var newListUrl by remember { mutableStateOf("") }
    var newCustomRule by remember { mutableStateOf("") }

    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.75f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 640.dp, max = 860.dp)
                .fillMaxHeight(0.86f)
                .clip(RoundedCornerShape(18.dp))
                .background(TvColors.Surface)
                .border(1.5.dp, TvColors.BorderSubtle, RoundedCornerShape(18.dp))
                .padding(26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = if (adBlockGlobalEnabled) TvColors.AccentGreen else TvColors.AccentDanger
                    )
                    Column {
                        Text(
                            text = "TubeTV AdBlock & Filter Lists",
                            color = TvColors.TextPrimary,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )
                        val enabledCount = subscriptions.count { it.isEnabled }
                        Text(
                            text = "$enabledCount lists active • ${stats.pageBlocked} blocked on page • ${stats.sessionBlocked} total blocked",
                            color = TvColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            color = TvColors.AccentCyan,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                    TvFocusableButton(
                        text = if (adBlockGlobalEnabled) "Protection ON" else "Protection OFF",
                        highlighted = true,
                        accentColor = if (adBlockGlobalEnabled) TvColors.AccentGreen else TvColors.AccentDanger,
                        onClick = { onToggleGlobal(!adBlockGlobalEnabled) },
                        modifier = Modifier.focusRequester(firstFocus)
                    )
                    TvFocusableIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close",
                        onClick = onDismiss
                    )
                }
            }

            // Tabs & Update All
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvFocusableButton(
                        text = "Filter Lists (${subscriptions.size})",
                        highlighted = selectedTab == 0,
                        onClick = { selectedTab = 0 }
                    )
                    TvFocusableButton(
                        text = "Manual Rules (${customRules.size})",
                        highlighted = selectedTab == 1,
                        onClick = { selectedTab = 1 }
                    )
                }

                if (selectedTab == 0) {
                    TvFocusableButton(
                        text = "Update All Lists",
                        icon = Icons.Rounded.Refresh,
                        onClick = onRefreshAll
                    )
                }
            }

            if (selectedTab == 0) {
                // Add remote filter list bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TvTextField(
                        value = newListName,
                        onValueChange = { newListName = it },
                        label = "List Name (optional)",
                        placeholder = "e.g. Custom Ads",
                        inputType = InputType.TYPE_CLASS_TEXT,
                        modifier = Modifier.weight(0.32f)
                    )
                    TvTextField(
                        value = newListUrl,
                        onValueChange = { newListUrl = it },
                        label = "Filter List URL (EasyList / ABP / Hosts)",
                        placeholder = "https://.../list.txt",
                        onDone = {
                            if (newListUrl.isNotBlank()) {
                                val targetEditId = editingSubId
                                if (targetEditId != null) {
                                    onEditSubscription(targetEditId, newListName, newListUrl)
                                    editingSubId = null
                                } else {
                                    onAddSubscription(newListName, newListUrl)
                                }
                                newListName = ""
                                newListUrl = ""
                            }
                        },
                        modifier = Modifier.weight(0.50f)
                    )
                    TvFocusableButton(
                        text = if (editingSubId != null) "Save List" else "Add List",
                        icon = if (editingSubId != null) Icons.Rounded.Save else Icons.Rounded.Add,
                        highlighted = true,
                        onClick = {
                            if (newListUrl.isNotBlank()) {
                                val targetEditId = editingSubId
                                if (targetEditId != null) {
                                    onEditSubscription(targetEditId, newListName, newListUrl)
                                    editingSubId = null
                                } else {
                                    onAddSubscription(newListName, newListUrl)
                                }
                                newListName = ""
                                newListUrl = ""
                            }
                        }
                    )
                    if (editingSubId != null) {
                        TvFocusableIconButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Cancel Edit",
                            onClick = {
                                editingSubId = null
                                newListName = ""
                                newListUrl = ""
                            }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Fanboy Annoyance" to "https://secure.fanboy.co.nz/fanboy-annoyance.txt",
                        "EasyList" to "https://easylist.to/easylist/easylist.txt",
                        "OISD Small" to "https://small.oisd.nl/abp"
                    ).forEach { (presetName, presetUrl) ->
                        TvFocusableChip(
                            text = "+ $presetName",
                            onClick = {
                                newListName = presetName
                                newListUrl = presetUrl
                            }
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(subscriptions, key = { it.id }) { sub ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TvFocusableRow(
                                selected = sub.isEnabled,
                                accentColor = TvColors.AccentGreen,
                                onClick = { onToggleSubscription(sub.id, !sub.isEnabled) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = sub.name,
                                        color = TvColors.TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val statusText = buildString {
                                        append("${sub.ruleCount} rules")
                                        if (!sub.isBundled) {
                                            append(" • ")
                                            append(sub.url.substringAfter("://").substringBefore('/'))
                                        }
                                        if (sub.lastError != null) {
                                            append(" • Error: ${sub.lastError}")
                                        }
                                    }
                                    Text(
                                        text = statusText,
                                        color = if (sub.lastError != null) TvColors.AccentDanger else TvColors.TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Switch(
                                    checked = sub.isEnabled,
                                    onCheckedChange = null,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.Black,
                                        checkedTrackColor = TvColors.AccentGreen
                                    )
                                )
                            }

                            if (!sub.isBundled) {
                                TvFocusableIconButton(
                                    icon = Icons.Rounded.Edit,
                                    contentDescription = "Edit List",
                                    highlighted = editingSubId == sub.id,
                                    onClick = {
                                        editingSubId = sub.id
                                        newListName = sub.name
                                        newListUrl = sub.url
                                    }
                                )
                                TvFocusableIconButton(
                                    icon = Icons.Rounded.Refresh,
                                    contentDescription = "Update List",
                                    onClick = { onRefreshSubscription(sub.id) }
                                )
                                TvFocusableIconButton(
                                    icon = Icons.Rounded.Delete,
                                    contentDescription = "Delete List",
                                    accentColor = TvColors.AccentDanger,
                                    onClick = {
                                        if (editingSubId == sub.id) {
                                            editingSubId = null
                                            newListName = ""
                                            newListUrl = ""
                                        }
                                        onRemoveSubscription(sub.id)
                                    }
                                )
                            }
                        }
                    }
                }
            } else {
                // Custom Rules Tab
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TvTextField(
                        value = newCustomRule,
                        onValueChange = { newCustomRule = it },
                        label = "Add rule (e.g. ||adsite.com^, ##.banner, *preroll*)",
                        placeholder = "||adsite.com^",
                        onDone = {
                            if (newCustomRule.isNotBlank()) {
                                onAddCustomRule(newCustomRule)
                                newCustomRule = ""
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    TvFocusableButton(
                        text = "Add Rule",
                        icon = Icons.Rounded.Add,
                        highlighted = true,
                        onClick = {
                            if (newCustomRule.isNotBlank()) {
                                onAddCustomRule(newCustomRule)
                                newCustomRule = ""
                            }
                        }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("||", "^", "##.", "\$third-party", "@@||").forEach { token ->
                        TvFocusableChip(
                            text = token,
                            onClick = { newCustomRule += token }
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (customRules.isEmpty()) {
                        item {
                            Text(
                                text = "No manual rules added yet. Add domains, ABP patterns, or CSS selectors above.",
                                color = TvColors.TextSecondary,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(vertical = 20.dp)
                            )
                        }
                    } else {
                        items(customRules, key = { it }) { rule ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(TvColors.SurfaceElevated)
                                        .border(1.dp, TvColors.BorderSubtle, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                ) {
                                    Text(
                                        text = rule,
                                        color = TvColors.TextPrimary,
                                        fontSize = 14.sp
                                    )
                                }
                                TvFocusableIconButton(
                                    icon = Icons.Rounded.Delete,
                                    contentDescription = "Delete Rule",
                                    accentColor = TvColors.AccentDanger,
                                    onClick = { onRemoveCustomRule(rule) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
