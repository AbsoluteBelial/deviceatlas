package com.atlas.deviceinfo.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atlas.deviceinfo.BuildConfig
import com.atlas.deviceinfo.data.ReportExporter
import com.atlas.deviceinfo.model.DeviceSnapshot
import com.atlas.deviceinfo.ui.i18n.AppLang
import com.atlas.deviceinfo.ui.i18n.LocalStrings
import com.atlas.deviceinfo.ui.i18n.ux
import com.atlas.deviceinfo.ui.theme.LocalAtlasAppearance

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AtlasTopBar(
    reportSnapshot: () -> DeviceSnapshot,
    isLive: Boolean,
    isRefreshing: Boolean,
    onToggleLive: () -> Unit,
    onRefresh: () -> Unit,
    onLanguageChange: (AppLang) -> Unit,
    modifier: Modifier = Modifier
) {
    val str = LocalStrings.current
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    TopAppBar(
        modifier = modifier,
        title = {
            Text(
                "DeviceAtlas",
                modifier = Modifier.semantics { heading() },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
            actionIconContentColor = MaterialTheme.colorScheme.onBackground
        ),
        actions = {
            IconButton(onClick = onToggleLive) {
                Icon(
                    if (isLive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isLive) str.pauseLive else str.resumeLive
                )
            }
            IconButton(onClick = onRefresh, enabled = !isRefreshing) {
                Icon(Icons.Rounded.Refresh, contentDescription = str.refreshAll)
            }
            ExportMenu(reportSnapshot)
            IconButton(onClick = { settingsOpen = true }) {
                Icon(Icons.Rounded.Settings, contentDescription = str.ux.settings)
            }
        }
    )
    if (settingsOpen) {
        AtlasSettingsDialog(onDismiss = { settingsOpen = false }, onLanguageChange = onLanguageChange)
    }
}

@Composable
private fun ExportMenu(reportSnapshot: () -> DeviceSnapshot) {
    val context = LocalContext.current
    val str = LocalStrings.current
    val ux = str.ux
    var expanded by rememberSaveable { mutableStateOf(false) }
    var redact by rememberSaveable { mutableStateOf(true) }

    Box {
        IconButton(onClick = {
            redact = true
            expanded = true
        }) {
            Icon(Icons.Rounded.FileDownload, contentDescription = ux.reportExport)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minWidth = 192.dp, minHeight = 48.dp)
                    .toggleable(value = redact, role = Role.Checkbox, onValueChange = { redact = it })
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked = redact, onCheckedChange = null)
                Column(Modifier.padding(start = 8.dp).weight(1f)) {
                    Text(ux.redactReport, style = MaterialTheme.typography.bodyLarge)
                    Text(ux.redactSummary, style = MaterialTheme.typography.bodyMedium)
                }
            }
            DropdownMenuItem(
                text = { Text(str.copyReport) },
                onClick = {
                    expanded = false
                    ReportExporter.copyToClipboard(context, reportSnapshot(), str, redact)
                }
            )
            DropdownMenuItem(
                text = { Text(str.shareReport) },
                onClick = {
                    expanded = false
                    ReportExporter.share(context, reportSnapshot(), str, redact)
                }
            )
        }
    }
}

@Composable
private fun AtlasSettingsDialog(onDismiss: () -> Unit, onLanguageChange: (AppLang) -> Unit) {
    val str = LocalStrings.current
    val ux = str.ux
    val appearance = LocalAtlasAppearance.current
    val uriHandler = LocalUriHandler.current
    var showPrivacyUrl by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(ux.settings, Modifier.semantics { heading() }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    str.languageMenuTitle,
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium
                )
                Column(Modifier.selectableGroup()) {
                    AppLang.entries.forEach { language ->
                        val selected = language == str.lang
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(selected, role = Role.RadioButton, onClick = { onLanguageChange(language) }),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Text(language.nativeName, Modifier.padding(start = 12.dp))
                        }
                    }
                }
                if (appearance != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .toggleable(
                                value = appearance.dynamicColors,
                                role = Role.Switch,
                                onValueChange = appearance.onDynamicColorsChange
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(ux.dynamicColors, Modifier.weight(1f).padding(end = 8.dp))
                        Switch(checked = appearance.dynamicColors, onCheckedChange = null)
                    }
                }
                if (BuildConfig.PRIVACY_POLICY_URL.isNotEmpty()) {
                    TextButton(onClick = {
                        showPrivacyUrl = runCatching {
                            uriHandler.openUri(BuildConfig.PRIVACY_POLICY_URL)
                        }.isFailure
                    }) { Text(str.lang.privacyPolicyLabel) }
                    if (showPrivacyUrl) Text(BuildConfig.PRIVACY_POLICY_URL)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(ux.close) } }
    )
}
