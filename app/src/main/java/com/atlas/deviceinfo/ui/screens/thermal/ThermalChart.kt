package com.atlas.deviceinfo.ui.screens.thermal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.atlas.deviceinfo.model.ThermalSample
import com.atlas.deviceinfo.ui.i18n.AtlasStrings
import com.atlas.deviceinfo.ui.i18n.LocalStrings
import com.atlas.deviceinfo.ui.i18n.ux
import kotlin.math.ceil
import kotlin.math.floor

private const val MINUTE_MS = 60_000L
private val historyWindows = listOf(5, 15)

private enum class Sensor(
    val warmC: Int,
    val hotC: Int,
    val temperature: (ThermalSample) -> Float?
) {
    SKIN(40, 45, ThermalSample::skinC),
    BATTERY(40, 45, ThermalSample::batteryC),
    CPU(70, 85, ThermalSample::cpuC),
    GPU(70, 85, ThermalSample::gpuC);

    fun label(str: AtlasStrings): String = when (this) {
        SKIN -> str.skinTempShort
        BATTERY -> str.battTempShort
        CPU -> "CPU"
        GPU -> "GPU"
    }
}

private data class Point(val timeMs: Long, val temperatureC: Float?, val gapBefore: Boolean)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TemperatureHistory(samples: List<ThermalSample>, preferBattery: Boolean) {
    val str = LocalStrings.current
    val ux = str.ux
    var minutes by rememberSaveable { mutableIntStateOf(5) }
    var chosenSensor by rememberSaveable { mutableStateOf<Sensor?>(null) }
    val sensor = chosenSensor ?: if (preferBattery) Sensor.BATTERY else Sensor.SKIN
    val latestTime = samples.lastOrNull()?.timestampMs
    val windowMs = minutes * MINUTE_MS
    val windowStart = latestTime?.minus(windowMs) ?: 0L
    val points = remember(samples, sensor, windowStart) {
        samples.asSequence()
            .dropWhile { it.timestampMs < windowStart }
            .map { Point(it.timestampMs, sensor.temperature(it)?.takeIf(Float::isFinite), it.gapBefore) }
            .toList()
    }
    val values = remember(points) { points.mapNotNull(Point::temperatureC) }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        historyWindows.forEach { window ->
            FilterChip(
                selected = minutes == window,
                onClick = { minutes = window },
                label = { Text(String.format(str.lang.locale, ux.historyMinutes, window)) }
            )
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Sensor.entries.forEach { option ->
            FilterChip(
                selected = sensor == option,
                onClick = { chosenSensor = option },
                label = { Text(option.label(str)) }
            )
        }
    }
    if (values.isEmpty()) {
        ThermalDetail(if (samples.isEmpty()) ux.waitingSamples else ux.unavailable)
        return
    }

    val minC = values.min()
    val maxC = values.max()
    val lower = floor(minOf(minC - 2f, sensor.warmC - 5f) / 5f) * 5f
    val upper = ceil(maxOf(maxC + 2f, sensor.hotC + 5f) / 5f) * 5f
    val summary = String.format(
        str.lang.locale, ux.chartSummary, sensor.label(str), minutes,
        formatTemperature(str, values.last()), formatTemperature(str, minC), formatTemperature(str, maxC)
    )
    ThermalDetail(
        String.format(str.lang.locale, "%d °C", upper.toInt()),
        Modifier.clearAndSetSemantics {}
    )
    TemperatureChart(points, windowStart, windowMs, lower..upper, sensor, summary)
    ThermalDetail(
        String.format(str.lang.locale, "%d °C", lower.toInt()),
        Modifier.clearAndSetSemantics {}
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        ThermalDetail(String.format(str.lang.locale, ux.historyAgo, minutes), Modifier.clearAndSetSemantics {})
        ThermalDetail(ux.historyLatest, Modifier.clearAndSetSemantics {})
    }
    ThermalDetail(String.format(str.lang.locale, ux.temperatureThresholds, sensor.warmC, sensor.hotC))
    val firstValid = points.indexOfFirst { it.temperatureC != null }
    val lastValid = points.indexOfLast { it.temperatureC != null }
    if (points.subList(firstValid + 1, lastValid + 1).any { it.gapBefore || it.temperatureC == null }) {
        ThermalDetail(ux.historyGaps)
    }
}

@Composable
private fun TemperatureChart(
    points: List<Point>,
    windowStart: Long,
    windowMs: Long,
    range: ClosedFloatingPointRange<Float>,
    sensor: Sensor,
    summary: String
) {
    val colors = MaterialTheme.colorScheme
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(144.dp)
            .semantics { contentDescription = summary }
    ) {
        val stroke = 2.dp.toPx()
        val inset = stroke / 2
        fun y(temp: Float) = size.height * (range.endInclusive - temp) / (range.endInclusive - range.start)
        val warmY = y(sensor.warmC.toFloat())
        val hotY = y(sensor.hotC.toFloat())
        drawRect(colors.surfaceVariant)
        drawRect(colors.tertiary.copy(alpha = 0.13f), Offset(0f, hotY), Size(size.width, warmY - hotY))
        drawRect(colors.error.copy(alpha = 0.18f), size = Size(size.width, hotY))
        val dashPx = 4.dp.toPx()
        val dashes = PathEffect.dashPathEffect(floatArrayOf(dashPx, dashPx))
        for (boundary in listOf(hotY, warmY)) {
            drawLine(
                colors.onSurfaceVariant,
                Offset(0f, boundary),
                Offset(size.width, boundary),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashes
            )
        }

        var previous: Offset? = null
        for (point in points) {
            val temperature = point.temperatureC
            if (temperature == null) {
                previous = null
                continue
            }
            val fraction = (point.timeMs - windowStart).toFloat() / windowMs
            val position = Offset(inset + (size.width - stroke) * fraction, y(temperature))
            previous?.takeUnless { point.gapBefore }?.let { start ->
                drawLine(colors.onSurface, start, position, strokeWidth = stroke)
            }
            drawCircle(colors.onSurface, radius = inset, center = position)
            previous = position
        }
    }
}

private fun formatTemperature(str: AtlasStrings, celsius: Float) =
    String.format(str.lang.locale, "%.1f °C", celsius)
