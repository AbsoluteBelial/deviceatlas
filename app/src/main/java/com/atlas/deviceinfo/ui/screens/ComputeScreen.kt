package com.atlas.deviceinfo.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.atlas.deviceinfo.model.DeviceSnapshot
import com.atlas.deviceinfo.model.PrivilegeMode
import com.atlas.deviceinfo.ui.components.CoreFreqBarChart
import com.atlas.deviceinfo.ui.components.KeyValueRow
import com.atlas.deviceinfo.ui.components.SectionCard
import com.atlas.deviceinfo.ui.components.StatusPill
import com.atlas.deviceinfo.ui.components.PermissionState
import com.atlas.deviceinfo.ui.components.PermissionStateView
import com.atlas.deviceinfo.ui.components.UsageProgressBar
import com.atlas.deviceinfo.ui.i18n.LocalStrings
import com.atlas.deviceinfo.ui.i18n.ux
import com.atlas.deviceinfo.ui.theme.AtlasAmber
import com.atlas.deviceinfo.ui.theme.AtlasCoral
import com.atlas.deviceinfo.ui.theme.AtlasEmerald
import java.util.Locale

@Composable
internal fun ComputeScreen(s: DeviceSnapshot, openPermissions: () -> Unit) {
    val str = LocalStrings.current
    val ramProg = if (s.memory.totalMb > 0) s.memory.usedMb.toFloat() / s.memory.totalMb else 0f
    val zramProg = if (s.memory.zramTotalMb > 0) s.memory.zramUsedMb.toFloat() / s.memory.zramTotalMb else 0f

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionCard(
                title = str.cpuArchTitle,
                subtitle = "${s.cpu.socModel} · ${str.governorPrefix}: ${s.cpu.cores.firstOrNull()?.governor ?: "-"}",
                icon = Icons.Rounded.Memory,
                trailing = { StatusPill(String.format(Locale.US, "%s %.1f%%", str.loadPrefix, s.cpu.loadPercent), MaterialTheme.colorScheme.primary) }
            ) {
                if (s.cpu.cores.isNotEmpty()) CoreFreqBarChart(s.cpu.cores)
                else Text(str.waitingFreq, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(8.dp))
                KeyValueRow(str.abiSupport, s.cpu.abiList)
                KeyValueRow(str.uptimeLabel, formatUptime(s.cpu.uptimeSeconds))
            }
        }

        item {
            SectionCard(
                title = str.gpuTitle,
                subtitle = s.gpu.renderer,
                icon = Icons.Rounded.Speed,
                iconTint = AtlasAmber,
                trailing = { StatusPill(if (s.gpu.throttling) str.throttled else str.fullSpeed, if (s.gpu.throttling) AtlasCoral else AtlasEmerald) }
            ) {
                val gpuRatio = if (s.gpu.maxMhz > 0) s.gpu.curMhz.toFloat() / s.gpu.maxMhz else 0f
                UsageProgressBar(str.coreFreqLabel, "${s.gpu.curMhz} / ${s.gpu.maxMhz} MHz", gpuRatio, AtlasAmber)
                KeyValueRow(str.powerLevelLabel, s.gpu.powerLevel)
            }
        }

        item {
            SectionCard(
                title = str.memZramTitle,
                subtitle = "${s.memory.zramAlgo} · swappiness=${s.memory.swappiness}",
                icon = Icons.Rounded.Storage,
                iconTint = AtlasEmerald
            ) {
                UsageProgressBar(
                    label = str.physRam,
                    rightText = String.format(Locale.US, "%.1f / %.1f GB", s.memory.usedMb / 1024f, s.memory.totalMb / 1024f),
                    progress = ramProg,
                    color = MaterialTheme.colorScheme.primary
                )
                UsageProgressBar(
                    label = str.zramSwapLabel,
                    rightText = String.format(Locale.US, "%.1f / %.1f GB", s.memory.zramUsedMb / 1024f, s.memory.zramTotalMb / 1024f),
                    progress = zramProg,
                    color = AtlasEmerald
                )
                Spacer(Modifier.height(6.dp))
                KeyValueRow(
                    str.zramEffLabel,
                    if (s.memory.zramRatio > 0f) String.format(Locale.US, "%.2fx (%d→%d MB)", s.memory.zramRatio, s.memory.zramOrigMb, s.memory.zramComprMb) else "-"
                )
                KeyValueRow(str.pageCacheLabel, "${s.memory.cachedMb} MB")
                KeyValueRow(str.maxCachedLabel, s.memory.maxCachedProcesses)
            }
        }

        item {
            SectionCard(
                title = str.thermalZonesTitle,
                subtitle = "${str.thermalZonesSub} (${s.thermals.size})",
                icon = Icons.Rounded.Thermostat,
                iconTint = AtlasCoral
            ) {
                if (s.thermals.isEmpty()) {
                    if (s.activePrivilege == PrivilegeMode.STANDARD) {
                        PermissionStateView(PermissionState.ROOT_OR_SHIZUKU, openPermissions)
                    } else {
                        Text(str.ux.unavailable, style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    s.thermals.forEach { z ->
                        val c = when { z.tempC >= 46f -> AtlasCoral; z.tempC >= 39f -> AtlasAmber; else -> AtlasEmerald }
                        UsageProgressBar(
                            label = str.thermalLabel(z.key, z.rawName),
                            rightText = String.format(Locale.US, "%.1f °C", z.tempC),
                            progress = ((z.tempC - 20f) / 45f).coerceIn(0.05f, 1f),
                            color = c
                        )
                    }
                }
            }
        }

        if (s.memory.topProcesses.isNotEmpty()) {
            item {
                SectionCard(title = str.topProcsTitle, subtitle = str.topProcsSub, icon = Icons.Rounded.Memory) {
                    s.memory.topProcesses.forEach { p ->
                        KeyValueRow("${p.name} (#${p.pid})", "${p.rssMb} MB · ${p.cpuPct}")
                    }
                }
            }
        }
    }
}
