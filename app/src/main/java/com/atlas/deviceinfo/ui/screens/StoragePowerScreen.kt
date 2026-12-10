package com.atlas.deviceinfo.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.atlas.deviceinfo.model.DeviceSnapshot
import com.atlas.deviceinfo.ui.components.KeyValueRow
import com.atlas.deviceinfo.ui.components.MetricTile
import com.atlas.deviceinfo.ui.components.SectionCard
import com.atlas.deviceinfo.ui.components.SparklineChart
import com.atlas.deviceinfo.ui.components.StatusPill
import com.atlas.deviceinfo.ui.components.UsageProgressBar
import com.atlas.deviceinfo.ui.i18n.LocalStrings
import com.atlas.deviceinfo.ui.theme.AtlasAmber
import com.atlas.deviceinfo.ui.theme.AtlasCoral
import com.atlas.deviceinfo.ui.theme.AtlasEmerald
import java.util.Locale

@Composable
internal fun StoragePowerScreen(s: DeviceSnapshot) {
    val str = LocalStrings.current
    val dataProg = if (s.storage.dataTotalGb > 0f) s.storage.dataUsedGb / s.storage.dataTotalGb else 0f
    val ioStatsText = when (s.storage.ioStatsRaw) {
        "0" -> str.ioStatsLowOverhead
        "-" -> "-"
        else -> "${str.ioStatsOn} (${s.storage.ioStatsRaw})"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionCard(
                title = str.storageTitle,
                subtitle = String.format(Locale.US, "%.1f GB %s / %.1f GB", s.storage.dataFreeGb, str.freeShort, s.storage.dataTotalGb),
                icon = Icons.Rounded.Storage
            ) {
                UsageProgressBar(
                    label = str.mainStorageLabel,
                    rightText = String.format(Locale.US, "%.1f / %.1f GB (%.0f%%)", s.storage.dataUsedGb, s.storage.dataTotalGb, dataProg * 100f),
                    progress = dataProg,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(6.dp))
                KeyValueRow(str.ioSchedLabel, s.storage.ufsScheduler)
                KeyValueRow(str.readAheadLabel, s.storage.readAheadKb)
                KeyValueRow(str.ioStatsLabel, ioStatsText, monospace = false)
                val extraParts = s.storage.partitions.filter { it.mountKey != "/data" }
                if (extraParts.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(8.dp))
                    extraParts.forEach { part ->
                        val p = if (part.totalGb > 0f) part.usedGb / part.totalGb else 0f
                        UsageProgressBar(
                            label = str.partitionLabel(part.mountKey),
                            rightText = String.format(Locale.US, "%.2f / %.2f GB", part.usedGb, part.totalGb),
                            progress = p,
                            color = AtlasAmber
                        )
                    }
                }
            }
        }

        item {
            SectionCard(
                title = str.batteryTitle,
                subtitle = "${str.battStatus(s.battery.statusCode)} · ${str.pluggedLabel(s.battery.pluggedCode)}",
                icon = Icons.Rounded.BatteryChargingFull,
                iconTint = AtlasEmerald,
                trailing = {
                    StatusPill(
                        "${s.battery.levelPct}%",
                        when { s.battery.levelPct <= 20 -> AtlasCoral; s.battery.isCharging -> AtlasEmerald; else -> MaterialTheme.colorScheme.primary }
                    )
                }
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetricTile(
                        title = str.liveCurrentLabel,
                        value = "${s.battery.currentMa} mA",
                        subValue = if (s.battery.currentMa < 0) str.netChargeDir else str.netDischargeDir,
                        accentColor = if (s.battery.currentMa < 0) AtlasEmerald else AtlasAmber,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        title = str.livePowerVolt,
                        value = String.format(Locale.US, "%.2f W", s.battery.powerWatt),
                        subValue = String.format(Locale.US, "%.3f V · %.1f°C", s.battery.voltageMv / 1000f, s.battery.tempC),
                        accentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                KeyValueRow(str.batterySoh, if (s.battery.sohPct > 0) "${s.battery.sohPct}%" else str.battHealth(s.battery.healthCode), AtlasEmerald)
                KeyValueRow(str.cycleCount, if (s.battery.cycleCount >= 0) "${s.battery.cycleCount}" else "-")
                KeyValueRow(str.fccDesign, "${if (s.battery.fccMah > 0) "${s.battery.fccMah}" else "-"} / ${s.battery.designMah} mAh")
                KeyValueRow(str.mmiChargeEnable, s.battery.mmiChargingEnable)
                KeyValueRow(
                    str.chargeGuard,
                    if (s.battery.chargeGuardRunning) str.runningLowPower else str.notRunning,
                    valueColor = if (s.battery.chargeGuardRunning) AtlasEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                    monospace = false
                )
            }
        }

        item {
            SectionCard(
                title = str.battTempCurve,
                subtitle = str.battTempCurveSub,
                icon = Icons.Rounded.Thermostat,
                iconTint = AtlasEmerald
            ) {
                SparklineChart(s.battTempHistory, AtlasEmerald, str.battBodyTemp, "°C", 20f, 48f)
            }
        }
    }
}
