package com.atlas.deviceinfo.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.DisplaySettings
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atlas.deviceinfo.BuildConfig
import com.atlas.deviceinfo.model.DeviceSnapshot
import com.atlas.deviceinfo.model.PreferredPrivilege
import com.atlas.deviceinfo.model.PrivilegeMode
import com.atlas.deviceinfo.ui.components.KeyValueRow
import com.atlas.deviceinfo.ui.components.PermissionState
import com.atlas.deviceinfo.ui.components.PermissionStateView
import com.atlas.deviceinfo.ui.components.SectionCard
import com.atlas.deviceinfo.ui.components.StatusPill
import com.atlas.deviceinfo.ui.i18n.LocalStrings
import com.atlas.deviceinfo.ui.theme.AtlasAmber
import com.atlas.deviceinfo.ui.theme.AtlasCoral
import com.atlas.deviceinfo.ui.theme.AtlasEmerald
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun SystemHwScreen(
    s: DeviceSnapshot,
    onSelectPrivilege: (PreferredPrivilege) -> Unit,
    onRequestShizuku: () -> Unit,
    onRetryRoot: () -> Unit
) {
    val str = LocalStrings.current
    val context = LocalContext.current
    var showAllSensors by rememberSaveable { mutableStateOf(false) }
    var auditTab by rememberSaveable { mutableIntStateOf(0) }
    val (modeText, modeColor) = modePillInfo(s.activePrivilege, str)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionCard(
                title = str.privilegeTitle,
                subtitle = str.privilegeSub,
                icon = Icons.Rounded.AdminPanelSettings,
                heroAccent = true,
                trailing = { StatusPill(modeText, modeColor) }
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val modes = listOf(
                        PreferredPrivilege.AUTO to str.modeAuto,
                        PreferredPrivilege.ROOT to "Root",
                        PreferredPrivilege.SHIZUKU to "Shizuku",
                        PreferredPrivilege.STANDARD to str.modeStandard
                    )
                    modes.forEach { (pref, label) ->
                        FilterChip(
                            selected = s.preferredPrivilege == pref,
                            onClick = { onSelectPrivilege(pref) },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                val shizukuText = when {
                    s.shizukuStatus.serviceBound -> "${str.shizukuBound} (uid=${s.shizukuStatus.serviceUid})"
                    s.shizukuStatus.binderAlive && s.shizukuStatus.permissionGranted -> str.shizukuAuthorized
                    s.shizukuStatus.binderAlive -> str.shizukuNeedGrant
                    else -> str.shizukuNotRunning
                }
                KeyValueRow("Shizuku Binder", shizukuText, if (s.shizukuStatus.serviceBound) AtlasEmerald else MaterialTheme.colorScheme.onSurfaceVariant, monospace = false)
                KeyValueRow(str.latencyBadge, String.format(Locale.US, "%.2f ms", s.lastTickMs), MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onRequestShizuku, modifier = Modifier.weight(1f)) {
                        Text(str.authorizeShizuku, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(onClick = onRetryRoot, modifier = Modifier.weight(1f)) {
                        Text(str.retryRoot, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        if (s.activePrivilege == PrivilegeMode.STANDARD) {
            when (s.preferredPrivilege) {
                PreferredPrivilege.ROOT -> item { PermissionStateView(PermissionState.ROOT_DENIED, onRetryRoot) }
                PreferredPrivilege.SHIZUKU -> item {
                    val state = s.shizukuStatus
                    when {
                        !state.binderAlive -> {
                            val intent = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                            PermissionStateView(PermissionState.SHIZUKU_STOPPED, intent?.let { { context.startActivity(it) } })
                        }
                        !state.permissionGranted -> PermissionStateView(PermissionState.SHIZUKU_REQUEST, onRequestShizuku)
                        !state.serviceBound -> PermissionStateView(PermissionState.SHIZUKU_CONNECTING, null)
                    }
                }
                else -> Unit
            }
        }

        item {
            SectionCard(
                title = str.auditTitle,
                subtitle = if (BuildConfig.PLAY_DISTRIBUTION) str.auditAppTab else str.auditSub,
                icon = Icons.Rounded.Shield,
                iconTint = AtlasEmerald
            ) {
                if (!BuildConfig.PLAY_DISTRIBUTION) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = auditTab == 0,
                        onClick = { auditTab = 0 },
                        label = { Text("${str.auditAppTab} (${s.appAuditLogs.size})", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = auditTab == 1,
                        onClick = { auditTab = 1 },
                        label = { Text("${str.auditSysTab} (${s.systemAppOps.size})", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (BuildConfig.PLAY_DISTRIBUTION || auditTab == 0) {
                    if (s.appAuditLogs.isEmpty()) {
                        Text(if (BuildConfig.PLAY_DISTRIBUTION) "—" else str.auditEmpty,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
                        s.appAuditLogs.take(15).forEach { log ->
                            val stColor = when (log.status) { "OK" -> AtlasEmerald; "DENIED" -> AtlasAmber; else -> AtlasCoral }
                            KeyValueRow(
                                label = "${fmt.format(Date(log.timestampMs))} [${log.channel}/${log.category}]",
                                value = "${log.summary} (${log.durationMs}ms · ${log.status})",
                                valueColor = stColor,
                                monospace = false
                            )
                        }
                    }
                } else {
                    if (s.systemAppOps.isEmpty()) {
                        Text(str.auditEmpty, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        s.systemAppOps.take(18).forEach { op ->
                            KeyValueRow(
                                label = "${str.appOpLabel(op.opKey)} · ${op.packageName}",
                                value = op.accessTime
                            )
                        }
                    }
                }
            }
        }

        item {
            val dcText = when (s.display.dcDimRaw) { "1" -> str.dcDimOn; "0" -> str.dcDimPwm; else -> "-" }
            val touchText = when (s.display.highTouchRaw) { "1" -> str.highTouchOn; "0" -> str.highTouchDefault; else -> "-" }
            SectionCard(
                title = str.displayTitle,
                subtitle = "${s.display.widthPx}×${s.display.heightPx} · ${s.display.activeRefreshHz.toInt()} Hz",
                icon = Icons.Rounded.DisplaySettings
            ) {
                KeyValueRow(str.resDpiLabel, "${s.display.widthPx} × ${s.display.heightPx} (${s.display.densityDpi} dpi)")
                KeyValueRow(str.diagInchLabel, String.format(Locale.US, "%.2f\"", s.display.sizeInches))
                KeyValueRow(str.ratesLabel, s.display.supportedRates)
                KeyValueRow(str.hdrLabel, s.display.hdrCapabilities)
                KeyValueRow(str.dcDimLabel, dcText, monospace = false)
                KeyValueRow(str.highTouchLabel, touchText, monospace = false)
            }
        }

        item {
            SectionCard(
                title = str.cameraTitle,
                subtitle = "${s.cameras.size} ${str.lensesUnit}",
                icon = Icons.Rounded.PhotoCamera,
                iconTint = AtlasAmber
            ) {
                s.cameras.forEach { cam ->
                    KeyValueRow("ID ${cam.id} (${str.facingLabel(cam.facingKey)} · ${cam.hwLevel})", "${cam.resolutionMp} · ${cam.aperture} · ${cam.focalLength}")
                }
            }
        }

        item {
            SectionCard(
                title = str.sysRootTitle,
                subtitle = s.system.buildDisplay,
                icon = Icons.Rounded.Tune
            ) {
                KeyValueRow("Android / API", "${s.system.androidVersion} (API ${s.system.sdkInt})")
                KeyValueRow(str.kernelLabel, s.system.kernelVersion)
                KeyValueRow(str.secPatchPair, "${s.system.realSecurityPatch} / ${s.system.liveSecurityPatch}")
                KeyValueRow(str.vendorPatchLabel, s.system.vendorSecurityPatch)
                KeyValueRow(str.selinux, s.system.selinuxMode, AtlasEmerald)
                if (!BuildConfig.PLAY_DISTRIBUTION) {
                    KeyValueRow(str.apatchVerLabel, s.system.apatchVersion)
                    KeyValueRow(str.loadedKpmLabel, s.system.loadedKpms)
                    KeyValueRow(str.zygiskDeny, str.denyLabel(s.system.denylistCode))
                    KeyValueRow(str.hmaStatus, hmaLabel(s, str))
                    KeyValueRow(str.piKeybox, keyboxLabel(s, str))
                }
                KeyValueRow(str.btOffloadLabel, s.system.btOffloadCap)
                KeyValueRow(str.webviewGmsLabel, "${s.system.webViewVersion} / ${s.system.gmsVersion}")
                if (s.system.enabledModules.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(8.dp))
                    Text("${str.enabledModulesPrefix} (${s.system.enabledModules.size})", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    s.system.enabledModules.forEach { m ->
                        Text(
                            text = "• $m",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        }

        item {
            val shown = if (showAllSensors) s.sensors else s.sensors.take(8)
            SectionCard(
                title = str.sensorsTitle,
                subtitle = "${s.sensors.size} ${str.sensorsUnit}",
                icon = Icons.Rounded.Sensors,
                trailing = {
                    if (s.sensors.size > 8) {
                        TextButton(onClick = { showAllSensors = !showAllSensors }) {
                            Text(if (showAllSensors) str.collapse else str.expandAll)
                        }
                    }
                }
            ) {
                shown.forEach { sensor ->
                    KeyValueRow(sensor.name, String.format(Locale.US, "%.2f mA", sensor.powerMa))
                }
            }
        }
    }
}
