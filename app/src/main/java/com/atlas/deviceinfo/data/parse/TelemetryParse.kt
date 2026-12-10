package com.atlas.deviceinfo.data.parse

import com.atlas.deviceinfo.model.CoreFreq
import com.atlas.deviceinfo.model.GpuInfo
import com.atlas.deviceinfo.model.HotProcess
import com.atlas.deviceinfo.model.PartitionItem
import com.atlas.deviceinfo.model.SystemAppOpEntry
import com.atlas.deviceinfo.model.ThermalZone
import kotlin.math.abs

private val whitespace = Regex("\\s+")
private val bracketedRegex = Regex("""\[([^\]]+)]""")
private val appOpTimeRegex = Regex("""(\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2})""")

data class BatteryReading(
    val currentMa: Int?,
    val voltageMv: Int,
    val temperatureC: Float
)

data class CpuStatDelta(
    val loadPercent: Float,
    val total: Long,
    val idle: Long
)

data class ParsedMemInfo(
    val totalMb: Long,
    val availMb: Long,
    val usedMb: Long,
    val cachedMb: Long,
    val swapTotalMb: Long,
    val swapFreeMb: Long
)

data class ParsedZramInfo(
    val totalMb: Long,
    val usedMb: Long,
    val origMb: Long,
    val comprMb: Long,
    val ratio: Float,
    val algo: String,
    val swappiness: Int,
    val vfsCachePressure: Int
)

data class ParsedUfsInfo(
    val scheduler: String,
    val readAheadKb: String,
    val ioStatsRaw: String
)

fun parseSections(raw: String): Map<String, String> {
    val sections = linkedMapOf<String, StringBuilder>()
    var current: StringBuilder? = null
    raw.lineSequence().forEach { line ->
        if (line.startsWith("===SECTION:") && line.endsWith("===")) {
            val key = line.removePrefix("===SECTION:").removeSuffix("===")
            current = StringBuilder().also { sections[key] = it }
        } else {
            current?.appendLine(line)
        }
    }
    return sections.mapValues { it.value.toString().trim() }
}

fun parseKeyValues(raw: String): Map<String, String> = buildMap {
    raw.lineSequence().forEach { line ->
        val separator = line.indexOf('=')
        if (separator > 0) {
            put(line.substring(0, separator).trim(), line.substring(separator + 1).trim())
        }
    }
}

fun parseProcesses(raw: String): List<HotProcess> = raw.lineSequence().mapNotNull { line ->
    val fields = line.trim().split(whitespace, limit = 4)
    if (fields.size != 4) return@mapNotNull null
    val pid = fields[0].toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
    val rssKb = fields[1].toLongOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null
    val cpu = fields[2].removeSuffix("%").toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f } ?: return@mapNotNull null
    val name = fields[3].substringAfterLast('/').takeIf { it.isNotBlank() } ?: return@mapNotNull null
    HotProcess(pid, name, cpu, (rssKb / 1024L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
}.toList()

fun parseBatteryReading(
    values: Map<String, String>,
    apiCurrentMicroA: Int?,
    apiVoltageMv: Int,
    apiTemperatureTenths: Int
): BatteryReading {
    val sysVoltage = values["voltage_now"]?.toIntOrNull()?.takeIf { it > 0 }
    val inMicroUnits = sysVoltage == null || sysVoltage >= 100_000
    val current = values["current_now"]?.toIntOrNull()?.let {
        if (inMicroUnits || abs(it.toLong()) > 20_000L) it / 1000 else it
    } ?: apiCurrentMicroA?.takeUnless { it == Int.MIN_VALUE }?.div(1000)
    val millivolts = sysVoltage?.let { if (inMicroUnits) it / 1000 else it } ?: apiVoltageMv
    val systemTemp = values["temp"]?.toFloatOrNull()?.takeIf { it.isFinite() }?.let {
        if (inMicroUnits || abs(it) > 150f) it / 10f else it
    }
    return BatteryReading(current, millivolts, systemTemp ?: apiTemperatureTenths / 10f)
}

fun compactClusterTag(index: Int, maxMhz: Int): String = when {
    maxMhz >= 3250 -> "X4"
    maxMhz >= 3050 -> "A720+"
    maxMhz >= 2600 -> "A720"
    maxMhz > 0 -> "A520"
    else -> "C$index"
}

fun parseCpuFreqLines(raw: String): List<CoreFreq> {
    if (raw.isBlank()) return emptyList()
    return raw.lineSequence().mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        val p = line.split('|')
        if (p.size < 5) return@mapNotNull null
        val idx = p[0].toIntOrNull() ?: return@mapNotNull null
        val cur = ((p[1].toLongOrNull() ?: 0L) / 1000L).toInt()
        val min = ((p[2].toLongOrNull() ?: 0L) / 1000L).toInt()
        val max = ((p[3].toLongOrNull() ?: 0L) / 1000L).toInt()
        CoreFreq(idx, compactClusterTag(idx, max), cur, min, max, p[4].ifBlank { "-" })
    }.sortedBy { it.coreIndex }.toList()
}

fun parseCpuStatDelta(statRaw: String, prevTotal: Long, prevIdle: Long): CpuStatDelta? {
    val statLine = statRaw.lineSequence().firstOrNull { it.startsWith("cpu ") } ?: return null
    val nums = statLine.trim().split(whitespace).drop(1).mapNotNull { it.toLongOrNull() }
    if (nums.size < 4) return null
    val idle = nums[3] + (nums.getOrNull(4) ?: 0L)
    val total = nums.sum()
    val loadPct = if (prevTotal > 0L && total > prevTotal) {
        val dTotal = total - prevTotal
        val dIdle = idle - prevIdle
        (((dTotal - dIdle).toFloat() / dTotal.toFloat()) * 100f).coerceIn(0f, 100f)
    } else 0f
    return CpuStatDelta(loadPct, total, idle)
}

fun parseGpuSection(
    raw: String,
    renderer: String,
    fallbackCurHz: Long = 0L,
    fallbackMaxHz: Long = 0L
): GpuInfo {
    val kv = parseKeyValues(raw)
    val curHz = kv["gpuclk"]?.toLongOrNull() ?: fallbackCurHz
    val maxHz = kv["max_gpuclk"]?.toLongOrNull() ?: fallbackMaxHz
    return GpuInfo(
        renderer = renderer,
        curMhz = (curHz / 1_000_000L).toInt(),
        maxMhz = (maxHz / 1_000_000L).toInt(),
        powerLevel = "${kv["min_pwrlevel"] ?: "-"}..${kv["max_pwrlevel"] ?: "-"}",
        throttling = kv["throttling"] == "1"
    )
}

fun parseMemInfo(
    raw: String,
    fallbackTotalMb: Long = 0L,
    fallbackAvailMb: Long = 0L
): ParsedMemInfo {
    var totalMb = fallbackTotalMb
    var availMb = fallbackAvailMb
    var cachedMb = 0L
    var swapTotalMb = 0L
    var swapFreeMb = 0L
    for (line in raw.lineSequence()) {
        val parts = line.trim().split(whitespace)
        val kb = parts.getOrNull(1)?.toLongOrNull() ?: continue
        when (parts[0]) {
            "MemTotal:" -> totalMb = kb / 1024L
            "MemAvailable:" -> availMb = kb / 1024L
            "Cached:" -> cachedMb = kb / 1024L
            "SwapTotal:" -> swapTotalMb = kb / 1024L
            "SwapFree:" -> swapFreeMb = kb / 1024L
        }
    }
    val usedMb = (totalMb - availMb).coerceAtLeast(0L)
    return ParsedMemInfo(totalMb, availMb, usedMb, cachedMb, swapTotalMb, swapFreeMb)
}

fun parseZramSection(raw: String, swapTotalMb: Long, swapFreeMb: Long): ParsedZramInfo {
    val kv = parseKeyValues(raw)
    val diskBytes = kv["disksize"]?.toLongOrNull() ?: 0L
    val zramTotalMb = if (diskBytes > 0L) diskBytes / (1024L * 1024L) else swapTotalMb
    val zramUsedMb = (swapTotalMb - swapFreeMb).coerceAtLeast(0L)
    val mmStat = kv["mm_stat"]?.trim()?.split(whitespace).orEmpty()
    val origMb = (mmStat.getOrNull(0)?.toLongOrNull() ?: 0L) / (1024L * 1024L)
    val comprMb = (mmStat.getOrNull(1)?.toLongOrNull() ?: 0L) / (1024L * 1024L)
    val ratio = if (comprMb > 0L) origMb.toFloat() / comprMb.toFloat() else 0f
    val algoRaw = kv["comp_algorithm"].orEmpty()
    val algo = bracketedRegex.find(algoRaw)?.groupValues?.getOrNull(1) ?: algoRaw.trim().ifBlank { "-" }
    return ParsedZramInfo(
        totalMb = zramTotalMb,
        usedMb = zramUsedMb,
        origMb = origMb,
        comprMb = comprMb,
        ratio = ratio,
        algo = algo,
        swappiness = kv["swappiness"]?.toIntOrNull() ?: -1,
        vfsCachePressure = kv["vfs_cache_pressure"]?.toIntOrNull() ?: -1
    )
}

fun thermalSemanticKey(raw: String): String = when {
    raw.contains("skin-msm") -> "skin"
    raw.equals("battery", ignoreCase = true) -> "battery"
    raw.startsWith("cpu-0-0") -> "cpu_little"
    raw.startsWith("cpu-1-3") || raw.contains("cpuss") -> "cpu_prime"
    raw.startsWith("cpu-1-") -> "cpu_big"
    raw.contains("gpuss") -> "gpu"
    raw.contains("ddr") -> "ddr"
    raw.contains("ufs") -> "ufs"
    raw.contains("modem") -> "modem"
    raw.contains("wlan") -> "wlan"
    else -> raw
}

fun parseThermalZones(raw: String): List<ThermalZone> {
    if (raw.isBlank()) return emptyList()
    return raw.lineSequence().mapNotNull { line ->
        val p = line.split('|')
        val rawName = p.getOrNull(0)?.trim() ?: return@mapNotNull null
        val rawTemp = p.getOrNull(1)?.trim()?.toFloatOrNull() ?: return@mapNotNull null
        val tempC = if (abs(rawTemp) > 200f) rawTemp / 1000f else rawTemp
        if (tempC in 5f..115f) ThermalZone(thermalSemanticKey(rawName), rawName, tempC) else null
    }.distinctBy { it.key }.sortedByDescending { it.tempC }.take(10).toList()
}

fun parsePartitions(dfRaw: String, fallbackUsedGb: Float, fallbackTotalGb: Float): List<PartitionItem> {
    val partitions = mutableListOf<PartitionItem>()
    for (line in dfRaw.lineSequence()) {
        val p = line.trim().split(whitespace)
        if (p.size >= 6 && p[1].toLongOrNull() != null) {
            val totKb = p[1].toLong()
            val usedKb = p[2].toLong()
            val rawMount = p.last()
            val key = when {
                rawMount == "/" -> "/"
                rawMount == "/data" || rawMount.startsWith("/mnt/pass_through") -> "/data"
                rawMount.startsWith("/system_ext") -> "/system_ext"
                rawMount.startsWith("/product") -> "/product"
                rawMount.startsWith("/vendor") -> "/vendor"
                rawMount.startsWith("/odm") -> "/odm"
                else -> continue
            }
            if (totKb > 10_000L) {
                partitions += PartitionItem(key, usedKb / (1024f * 1024f), totKb / (1024f * 1024f))
            }
        }
    }
    return partitions.distinctBy { it.mountKey }.ifEmpty {
        listOf(PartitionItem("/data", fallbackUsedGb, fallbackTotalGb))
    }
}

fun parseUfsSection(raw: String): ParsedUfsInfo {
    val kv = parseKeyValues(raw)
    val schedRaw = kv["scheduler"].orEmpty()
    val sched = bracketedRegex.find(schedRaw)?.groupValues?.getOrNull(1) ?: schedRaw.trim().ifBlank { "-" }
    return ParsedUfsInfo(
        scheduler = sched,
        readAheadKb = kv["read_ahead_kb"]?.let { "$it KB" } ?: "-",
        ioStatsRaw = kv["iostats"] ?: "-"
    )
}

fun parseSystemAppOps(raw: String): List<SystemAppOpEntry> {
    if (raw.isBlank()) return emptyList()
    val entries = mutableListOf<SystemAppOpEntry>()
    var currentOp = ""
    var currentPkg = ""
    for (line in raw.lineSequence()) {
        val t = line.trim()
        when {
            t.startsWith("OP:") -> {
                currentOp = t.removePrefix("OP:")
                currentPkg = ""
            }
            t.startsWith("Package ") && t.endsWith(":") -> {
                currentPkg = t.removePrefix("Package ").removeSuffix(":")
            }
            t.startsWith("Access:") && currentPkg.isNotBlank() -> {
                val ts = appOpTimeRegex.find(t)?.groupValues?.getOrNull(1) ?: t.substringAfter("Access:").take(24)
                entries += SystemAppOpEntry(currentOp, currentPkg, ts)
                currentPkg = ""
            }
        }
    }
    return entries.sortedByDescending { it.accessTime }.take(25)
}
