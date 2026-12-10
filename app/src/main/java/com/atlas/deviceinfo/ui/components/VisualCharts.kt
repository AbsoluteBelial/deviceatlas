package com.atlas.deviceinfo.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atlas.deviceinfo.model.CoreFreq
import com.atlas.deviceinfo.model.NetworkQualityInfo
import com.atlas.deviceinfo.ui.i18n.LocalStrings
import com.atlas.deviceinfo.ui.theme.AtlasAmber
import com.atlas.deviceinfo.ui.theme.AtlasCoral
import com.atlas.deviceinfo.ui.theme.AtlasEmerald
import java.util.Locale

@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    heroAccent: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val surfaceColor = MaterialTheme.colorScheme.surface
    val borderColor = if (heroAccent) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.34f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val bgBrush = if (heroAccent) {
        Brush.verticalGradient(
            listOf(
                MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                surfaceColor
            )
        )
    } else null

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Box(
            modifier = if (bgBrush != null) Modifier.fillMaxWidth().background(bgBrush) else Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (icon != null) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(iconTint.copy(alpha = 0.14f))
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = iconTint,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!subtitle.isNullOrBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (trailing != null) {
                        Spacer(Modifier.width(10.dp))
                        trailing()
                    }
                }
                Spacer(Modifier.height(14.dp))
                content()
            }
        }
    }
}

@Composable
fun MetricTile(
    title: String,
    value: String,
    subValue: String,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(7.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = subValue,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun QualityMetricStrip(quality: NetworkQualityInfo) {
    val str = LocalStrings.current
    val gradeColor = when (quality.grade) {
        "S", "A" -> AtlasEmerald
        "B" -> MaterialTheme.colorScheme.primary
        "C" -> AtlasAmber
        else -> AtlasCoral
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        MiniStatCell(
            label = str.qualityScoreLabel,
            value = if (quality.measured) "${quality.grade} · ${quality.score}" else "-",
            color = gradeColor,
            modifier = Modifier.weight(1f)
        )
        MiniStatCell(
            label = str.rttLabel,
            value = if (quality.rttAvgMs >= 0) "${quality.rttAvgMs}ms" else "-",
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        MiniStatCell(
            label = str.jitterLabel,
            value = if (quality.jitterMs >= 0) "${quality.jitterMs}ms" else "-",
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        MiniStatCell(
            label = str.dnsLatencyLabel,
            value = if (quality.dnsMs >= 0) "${quality.dnsMs}ms" else "-",
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        MiniStatCell(
            label = str.lossLabel,
            value = if (quality.measured) "${quality.lossPct}%" else "-",
            color = if (quality.lossPct > 0) AtlasCoral else AtlasEmerald,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun MiniStatCell(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            ),
            color = color,
            maxLines = 1,
            softWrap = false
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun KeyValueRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    monospace: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.5.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(0.42f)
                .padding(end = 10.dp)
        )
        Text(
            text = value,
            style = if (monospace) {
                MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp)
            } else {
                MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium)
            },
            color = valueColor,
            textAlign = TextAlign.End,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.58f)
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(0.6.dp, color.copy(alpha = 0.28f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = color,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun RingGauge(
    progress: Float,
    centerValue: String,
    centerSub: String,
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 86.dp
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val clamped = progress.coerceIn(0f, 1f)
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
            Canvas(modifier = Modifier.size(size)) {
                val stroke = 7.5.dp.toPx()
                val inset = stroke / 2f
                val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
                drawArc(
                    color = trackColor,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
                drawArc(
                    color = color,
                    startAngle = 135f,
                    sweepAngle = 270f * clamped,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = centerValue,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = centerSub,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun UsageProgressBar(
    label: String,
    rightText: String,
    progress: Float,
    color: Color = MaterialTheme.colorScheme.primary
) {
    val clamped = progress.coerceIn(0f, 1f)
    val track = MaterialTheme.colorScheme.surfaceVariant
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp)
            )
            Text(
                text = rightText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.End
            )
        }
        Spacer(Modifier.height(5.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
        ) {
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(color = track, size = size, cornerRadius = radius)
            if (clamped > 0f) {
                drawRoundRect(
                    color = color,
                    size = Size(size.width * clamped, size.height),
                    cornerRadius = radius
                )
            }
        }
    }
}

@Composable
fun SparklineChart(
    values: List<Float>,
    color: Color,
    title: String,
    unit: String,
    minBound: Float = 0f,
    maxBound: Float = 100f,
    modifier: Modifier = Modifier
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val latest = values.lastOrNull()
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Text(
                text = if (latest != null) String.format(Locale.US, "%.1f%s", latest, unit) else "-",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = color,
                softWrap = false
            )
        }
        Spacer(Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
        ) {
            val w = size.width
            val h = size.height
            drawLine(gridColor, Offset(0f, h * 0.25f), Offset(w, h * 0.25f), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, h * 0.65f), Offset(w, h * 0.65f), strokeWidth = 1f)

            if (values.size < 2) return@Canvas
            val range = (maxBound - minBound).coerceAtLeast(1f)
            val stepX = w / (values.size - 1).coerceAtLeast(1)

            val linePath = Path()
            val fillPath = Path()
            values.forEachIndexed { idx, v ->
                val x = idx * stepX
                val norm = ((v - minBound) / range).coerceIn(0f, 1f)
                val y = h - (norm * (h - 6f)) - 3f
                if (idx == 0) {
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, h)
                    fillPath.lineTo(x, y)
                } else {
                    linePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo((values.size - 1) * stepX, h)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(listOf(color.copy(alpha = 0.26f), Color.Transparent))
            )
            drawPath(
                path = linePath,
                color = color,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
fun CoreFreqBarChart(cores: List<CoreFreq>) {
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cores.forEach { c ->
            val ratio = if (c.maxMhz > 0) (c.curMhz.toFloat() / c.maxMhz.toFloat()).coerceIn(0f, 1f) else 0f
            val barColor = when {
                c.maxMhz >= 3250 -> AtlasCoral
                c.maxMhz >= 3050 -> AtlasAmber
                c.maxMhz >= 2600 -> primary
                else -> AtlasEmerald
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "C${c.coreIndex}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    softWrap = false,
                    modifier = Modifier.width(24.dp)
                )
                Text(
                    text = c.clusterName,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = barColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.width(46.dp)
                )
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(8.dp)
                ) {
                    val r = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    drawRoundRect(color = track, size = size, cornerRadius = r)
                    if (ratio > 0f) {
                        drawRoundRect(color = barColor, size = Size(size.width * ratio, size.height), cornerRadius = r)
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${c.curMhz}/${c.maxMhz}",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End,
                    softWrap = false,
                    modifier = Modifier.width(86.dp)
                )
            }
        }
    }
}

@Composable
fun GeoProjectionCanvas(
    deviceLat: Double?,
    deviceLon: Double?,
    ipLat: Double?,
    ipLon: Double?,
    distKm: Double?
) {
    val str = LocalStrings.current
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisColor = MaterialTheme.colorScheme.outline
    val deviceColor = MaterialTheme.colorScheme.primary
    val ipColor = AtlasAmber

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(152.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
        ) {
            val w = size.width
            val h = size.height
            for (i in 1..7) {
                val x = w * (i / 8f)
                drawLine(if (i == 4) axisColor else gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = if (i == 4) 1.4f else 0.8f)
            }
            for (j in 1..5) {
                val y = h * (j / 6f)
                drawLine(if (j == 3) axisColor else gridColor, Offset(0f, y), Offset(w, y), strokeWidth = if (j == 3) 1.4f else 0.8f)
            }

            fun toPoint(lat: Double, lon: Double): Offset = Offset(
                (((lon + 180.0) / 360.0) * w).toFloat().coerceIn(8f, w - 8f),
                (((90.0 - lat) / 180.0) * h).toFloat().coerceIn(8f, h - 8f)
            )

            val devPt = if (deviceLat != null && deviceLon != null) toPoint(deviceLat, deviceLon) else null
            val ipPt = if (ipLat != null && ipLon != null) toPoint(ipLat, ipLon) else null

            if (devPt != null && ipPt != null) {
                drawLine(
                    color = deviceColor.copy(alpha = 0.72f),
                    start = devPt,
                    end = ipPt,
                    strokeWidth = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                )
            }
            if (ipPt != null) {
                drawCircle(color = ipColor.copy(alpha = 0.26f), radius = 14.dp.toPx(), center = ipPt)
                drawCircle(color = ipColor, radius = 5.dp.toPx(), center = ipPt)
            }
            if (devPt != null) {
                drawCircle(color = deviceColor.copy(alpha = 0.28f), radius = 14.dp.toPx(), center = devPt)
                drawCircle(color = deviceColor, radius = 5.5.dp.toPx(), center = devPt)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(deviceColor))
                Spacer(Modifier.width(5.dp))
                Text(str.deviceGpsLegend, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.size(8.dp).clip(CircleShape).background(ipColor))
                Spacer(Modifier.width(5.dp))
                Text(str.ipExitLegend, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (distKm != null) {
                StatusPill(
                    text = String.format(Locale.US, "%s %.0f km", str.offsetKmPrefix, distKm),
                    color = if (distKm < 80.0) AtlasEmerald else AtlasAmber
                )
            }
        }
    }
}
