package com.atlas.deviceinfo.ui.screens.thermal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.atlas.deviceinfo.BuildConfig
import com.atlas.deviceinfo.model.ThermalDiagState
import com.atlas.deviceinfo.model.ThrottleState
import com.atlas.deviceinfo.ui.components.PermissionState
import com.atlas.deviceinfo.ui.components.PermissionStateView
import com.atlas.deviceinfo.ui.i18n.LocalStrings
import com.atlas.deviceinfo.ui.i18n.ux

@Composable
fun ThermalScreen(
    state: ThermalDiagState,
    onPermissionAction: () -> Unit,
    modifier: Modifier = Modifier,
    permissionState: PermissionState = PermissionState.ROOT_OR_SHIZUKU
) {
    val str = LocalStrings.current
    val ux = str.ux
    val latestPower = state.samples.lastOrNull()?.powerW?.takeIf(Float::isFinite)
    val throttle = when (state.throttle) {
        ThrottleState.NONE -> ux.normal
        ThrottleState.LIGHT -> ux.lightThrottle
        ThrottleState.HEAVY -> ux.heavyThrottle
        ThrottleState.UNKNOWN -> ux.unavailable
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                ux.thermalTitle,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall
            )
        }
        item {
            ThermalSection(ux.instantPower) {
                Text(
                    latestPower?.let { String.format(str.lang.locale, "%.2f W", it) }
                        ?: if (state.samples.isEmpty()) ux.waitingSamples else ux.unavailable,
                    style = MaterialTheme.typography.titleLarge
                )
                if (latestPower != null) {
                    ThermalDetail(
                        when {
                            latestPower < 0f -> ux.chargingWatts
                            latestPower > 0f -> ux.dischargeWatts
                            else -> ux.powerBalanced
                        }
                    )
                }
            }
        }
        if (!state.privileged && state.samples.isNotEmpty()) {
            item { PermissionStateView(permissionState, onPermissionAction) }
        }
        item {
            ThermalSection(ux.historyTitle) {
                TemperatureHistory(state.samples, preferBattery = !state.privileged)
            }
        }
        item {
            ThermalSection(ux.gpuThrottle) {
                Text(throttle, style = MaterialTheme.typography.bodyLarge)
                if (state.gpuCurMhz > 0 && state.gpuMaxMhz > 0) {
                    ThermalDetail("${str.gpuFreq} · ${state.gpuCurMhz} / ${state.gpuMaxMhz} MHz")
                }
            }
        }
        if (state.privileged && !BuildConfig.PLAY_DISTRIBUTION) {
            item {
                ThermalSection(ux.hotProcesses) {
                    ThermalDetail(ux.hotProcessesBasis)
                    if (state.hotProcesses.isEmpty()) {
                        Text(ux.noHotProcesses, style = MaterialTheme.typography.bodyMedium)
                    }
                    state.hotProcesses.take(5).forEach { process ->
                        HorizontalDivider()
                        Column(Modifier.semantics(mergeDescendants = true) {}) {
                            val name = process.name.ifBlank { "PID ${process.pid}" }
                            Text(name, style = MaterialTheme.typography.bodyLarge)
                            ThermalDetail(
                                String.format(str.lang.locale, ux.processUsage, process.cpuPct, process.rssMb)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThermalSection(title: String, content: @Composable () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
internal fun ThermalDetail(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
