package com.atlas.deviceinfo.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.atlas.deviceinfo.data.IpGeoClient
import com.atlas.deviceinfo.model.DeviceSnapshot
import com.atlas.deviceinfo.model.PrivilegeMode
import com.atlas.deviceinfo.ui.components.KeyValueRow
import com.atlas.deviceinfo.ui.components.MetricTile
import com.atlas.deviceinfo.ui.components.RingGauge
import com.atlas.deviceinfo.ui.components.SectionCard
import com.atlas.deviceinfo.ui.components.SparklineChart
import com.atlas.deviceinfo.ui.components.StatusPill
import com.atlas.deviceinfo.ui.i18n.AtlasStrings
import com.atlas.deviceinfo.ui.i18n.LocalStrings
import com.atlas.deviceinfo.ui.theme.AtlasAmber
import com.atlas.deviceinfo.ui.theme.AtlasCoral
import com.atlas.deviceinfo.ui.theme.AtlasEmerald
import java.util.Locale

@Composable
internal fun modePillInfo(mode: PrivilegeMode, str: AtlasStrings): Pair<String, Color> = when (mode) {
    PrivilegeMode.ROOT -> str.modeRoot to AtlasEmerald
    PrivilegeMode.SHIZUKU -> str.modeShizuku to MaterialTheme.colorScheme.primary
    PrivilegeMode.STANDARD -> str.modeStandard to AtlasAmber
}

internal fun hmaLabel(s: DeviceSnapshot, str: AtlasStrings): String = when {
    s.activePrivilege != PrivilegeMode.ROOT -> "-"
    s.system.hmaErrCount == 0 -> str.hmaOkText
    s.system.hmaErrCount > 0 -> "${str.hmaTrippedPrefix} (${s.system.hmaErrCount})"
    else -> "-"
}

internal fun keyboxLabel(s: DeviceSnapshot, str: AtlasStrings): String = when (s.system.keyboxReady) {
    true -> str.keyboxReadyText
    false -> str.keyboxNoneText
    null -> "-"
}

@Composable
internal fun OverviewScreen(
    s: DeviceSnapshot,
    onJumpGeo: () -> Unit,
    onJumpSystem: () -> Unit
) {
    val str = LocalStrings.current
    val ramProg = if (s.memory.totalMb > 0) s.memory.usedMb.toFloat() / s.memory.totalMb else 0f
    val stProg = if (s.storage.dataTotalGb > 0f) s.storage.dataUsedGb / s.storage.dataTotalGb else 0f
    val skinTemp = s.thermals.firstOrNull { it.key == "skin" }?.tempC ?: s.battery.tempC
    val distKm = if (s.geo.lat != null && s.geo.lon != null && s.publicIp.lat != null && s.publicIp.lon != null) {
        IpGeoClient.haversineKm(s.geo.lat, s.geo.lon, s.publicIp.lat, s.publicIp.lon)
    } else null
    val (modeText, modeColor) = modePillInfo(s.activePrivilege, str)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionCard(
                title = "${s.system.brand.ifBlank { "Android" }} ${s.system.model}".trim(),
                subtitle = "Android ${s.system.androidVersion} (API ${s.system.sdkInt}) · ${s.cpu.socModel}",
                icon = Icons.Rounded.Smartphone,
                heroAccent = true,
                trailing = { StatusPill(modeText, modeColor) }
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    RingGauge(
                        progress = (s.cpu.loadPercent / 100f).coerceIn(0f, 1f),
                        centerValue = "${s.cpu.loadPercent.toInt()}%",
                        centerSub = "${s.cpu.coreCount}${str.coresUnit}",
                        label = str.cpuLoad,
                        color = MaterialTheme.colorScheme.primary
                    )
                    RingGauge(
                        progress = ramProg,
                        centerValue = "${(ramProg * 100).toInt()}%",
                        centerSub = String.format(Locale.US, "%.1fG", s.memory.usedMb / 1024f),
                        label = str.physRam,
                        color = AtlasEmerald
                    )
                    RingGauge(
                        progress = stProg,
                        centerValue = "${(stProg * 100).toInt()}%",
                        centerSub = "${s.storage.dataFreeGb.toInt()}G ${str.freeShort}",
                        label = str.dataStorage,
                        color = AtlasAmber
                    )
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricTile(
                    title = str.battThermal,
                    value = "${s.battery.levelPct}%",
                    subValue = String.format(Locale.US, "%s %.1f° · %s %.1f°", str.skinTempShort, skinTemp, str.battTempShort, s.battery.tempC),
                    accentColor = if (skinTemp >= 41f) AtlasCoral else AtlasEmerald,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = str.liveCurrentPower,
                    value = "${s.battery.currentMa} mA",
                    subValue = String.format(Locale.US, "%.2f W · %s", s.battery.powerWatt, str.pluggedLabel(s.battery.pluggedCode)),
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricTile(
                    title = str.zramPool,
                    value = if (s.memory.zramRatio > 0f) String.format(Locale.US, "%.2fx", s.memory.zramRatio) else "-",
                    subValue = "${s.memory.zramAlgo} · ${String.format(Locale.US, "%.1f/%.0fG", s.memory.zramUsedMb / 1024f, s.memory.zramTotalMb / 1024f)}",
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = str.gpuFreq,
                    value = "${s.gpu.curMhz} MHz",
                    subValue = "${str.maxShort} ${s.gpu.maxMhz} · ${if (s.gpu.throttling) str.throttled else str.fullSpeed}",
                    accentColor = if (s.gpu.throttling) AtlasCoral else AtlasAmber,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            val q = s.publicIp.quality
            SectionCard(
                title = str.pubExitGeo,
                subtitle = "${str.transportLabel(s.network.transportKeys)} · ${str.ipTypeLabelText(s.publicIp.ipType)}",
                icon = Icons.Rounded.Public,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (q.measured) {
                            StatusPill("${q.grade} · ${q.rttAvgMs}ms", if (q.score >= 76) AtlasEmerald else AtlasAmber)
                        }
                        TextButton(onClick = onJumpGeo) { Text(str.details) }
                    }
                }
            ) {
                KeyValueRow(str.pubIpv4, s.publicIp.ipv4, MaterialTheme.colorScheme.primary)
                KeyValueRow(str.ipLocation, "${s.publicIp.country} ${s.publicIp.region} ${s.publicIp.city}".trim(), monospace = false)
                KeyValueRow(
                    str.deviceCoord,
                    if (s.geo.lat != null && s.geo.lon != null) {
                        String.format(Locale.US, "%.5f, %.5f", s.geo.lat, s.geo.lon)
                    } else if (s.geo.hasPermission) str.noCachedFix else str.locPermRequired
                )
                if (distKm != null) {
                    KeyValueRow(str.gpsIpDist, String.format(Locale.US, "%.1f km", distKm), if (distKm < 80.0) AtlasEmerald else AtlasAmber)
                }
            }
        }

        item {
            SectionCard(
                title = str.liveTrends,
                subtitle = str.sampleIntervalSub,
                icon = Icons.Rounded.Speed
            ) {
                SparklineChart(s.cpuLoadHistory, MaterialTheme.colorScheme.primary, str.cpuAvgLoad, "%", 0f, 100f)
                Spacer(Modifier.height(12.dp))
                SparklineChart(s.skinTempHistory, AtlasAmber, str.skinSurfaceTemp, "°C", 20f, 55f)
            }
        }

        item {
            SectionCard(
                title = str.securityChassis,
                subtitle = "${str.uptimePrefix} ${formatUptime(s.cpu.uptimeSeconds)} · ${str.auditTitle} (${s.appAuditLogs.size})",
                icon = Icons.Rounded.Shield,
                iconTint = AtlasEmerald,
                trailing = {
                    TextButton(onClick = onJumpSystem) { Text(str.details) }
                }
            ) {
                KeyValueRow(str.selinux, s.system.selinuxMode, AtlasEmerald)
                KeyValueRow(str.secPatchPair, "${s.system.realSecurityPatch} / ${s.system.liveSecurityPatch}")
                KeyValueRow(str.zygiskDeny, str.denyLabel(s.system.denylistCode))
                KeyValueRow(str.hmaStatus, hmaLabel(s, str))
                KeyValueRow(str.piKeybox, keyboxLabel(s, str))
            }
        }
    }
}

internal fun formatUptime(sec: Long): String =
    String.format(Locale.US, "%02d:%02d:%02d", sec / 3600L, (sec % 3600L) / 60L, sec % 60L)
