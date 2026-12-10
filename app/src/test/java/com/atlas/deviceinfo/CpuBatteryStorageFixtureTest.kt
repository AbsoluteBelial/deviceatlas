package com.atlas.deviceinfo

import com.atlas.deviceinfo.model.CoreFreq
import com.atlas.deviceinfo.model.PartitionItem
import com.atlas.deviceinfo.parse.TelemetryParserAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 针对真机样本中 CPU 频率/负载差分、ZRAM、电池单位归一化与存储分区 (df -k) 的解析契约测试。
 * 注：研发线将对应纯函数抽入 `data/parse/` 后，可直接替换本测试中的本地契约 helper 为对应纯函数调用。
 */
class CpuBatteryStorageFixtureTest {

    @Test
    fun cpuFreqAndStatDelta_matchesOnePlus12EightCoreLayout() {
        val rootSections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("dynamic_root_pjd110.txt")
        )
        val shizukuSections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("dynamic_shizuku_pjd110.txt")
        )

        val cores = parseCpuFreqLines(rootSections["CPU_FREQ"].orEmpty())
        assertEquals(8, cores.size)
        assertEquals("A520", cores[0].clusterName)
        assertEquals("A720", cores[2].clusterName)
        assertEquals("A720+", cores[4].clusterName)
        assertEquals("X4", cores[7].clusterName)
        assertEquals(2592, cores[7].curMhz)
        assertEquals(3302, cores[7].maxMhz)
        assertEquals("walt", cores[7].governor)

        // 两次 /proc/stat 采样差分：
        // sample1: total=5136440, idle=4820120+14200=4834320
        // sample2: total=5137470, idle=4820820+14210=4835030
        // dTotal=1030, dIdle=710 -> load=(320/1030)*100 ≈ 31.07%
        val s1 = parseCpuStatPair(rootSections["CPU_STAT"].orEmpty())!!
        val s2 = parseCpuStatPair(shizukuSections["CPU_STAT"].orEmpty())!!
        val dTotal = s2.first - s1.first
        val dIdle = s2.second - s1.second
        val loadPct = (((dTotal - dIdle).toFloat() / dTotal.toFloat()) * 100f).coerceIn(0f, 100f)

        assertEquals(1030L, dTotal)
        assertEquals(710L, dIdle)
        assertEquals(31.07f, loadPct, 0.05f)
    }

    @Test
    fun batteryUnitNormalization_handlesMicroAndMilliUnitsConsistently() {
        val rootBatt = TelemetryParserAdapter.parseKv(
            TelemetryParserAdapter.parseSections(
                TelemetryParserAdapter.loadFixture("dynamic_root_pjd110.txt")
            )["BATTERY"].orEmpty()
        )
        val rootNorm = normalizeBatteryUnits(rootBatt)
        assertEquals(-485, rootNorm.currentMa)
        assertEquals(4120, rootNorm.voltageMv)
        assertEquals(32.8f, rootNorm.tempC, 0.01f)
        assertEquals(1.998f, rootNorm.powerWatt, 0.01f)
        assertEquals(142, rootNorm.cycleCount)
        assertEquals(97, rootNorm.sohPct)
        assertTrue(rootNorm.chargeGuardRunning)

        val shizukuBatt = TelemetryParserAdapter.parseKv(
            TelemetryParserAdapter.parseSections(
                TelemetryParserAdapter.loadFixture("dynamic_shizuku_pjd110.txt")
            )["BATTERY"].orEmpty()
        )
        val shizukuNorm = normalizeBatteryUnits(shizukuBatt)
        assertEquals(1850, shizukuNorm.currentMa)
        assertEquals(4310, shizukuNorm.voltageMv)
        assertEquals(36.5f, shizukuNorm.tempC, 0.01f)
        assertEquals(7.974f, shizukuNorm.powerWatt, 0.01f)
        assertEquals(-1, shizukuNorm.sohPct)
        assertFalse(shizukuNorm.chargeGuardRunning)
    }

    @Test
    fun zramAndUfsBracketExtraction_parsesRatioAndActiveAlgorithm() {
        val dynSections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("dynamic_root_pjd110.txt")
        )
        val zramKv = TelemetryParserAdapter.parseKv(dynSections["ZRAM"].orEmpty())
        val mm = zramKv["mm_stat"].orEmpty().trim().split(Regex("\\s+"))
        val origMb = (mm[0].toLong() / (1024L * 1024L))
        val comprMb = (mm[1].toLong() / (1024L * 1024L))
        val ratio = origMb.toFloat() / comprMb.toFloat()

        assertEquals(4096L, origMb)
        assertEquals(1365L, comprMb)
        assertEquals(3.00f, ratio, 0.02f)
        assertEquals("lz4", extractActiveBracketToken(zramKv["comp_algorithm"].orEmpty()))

        val staticSections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("static_root_pjd110.txt")
        )
        val ufsKv = TelemetryParserAdapter.parseKv(staticSections["UFS"].orEmpty())
        assertEquals("mq-deadline", extractActiveBracketToken(ufsKv["scheduler"].orEmpty()))
        assertEquals("128", ufsKv["read_ahead_kb"])
        assertEquals("plain_sched", extractActiveBracketToken("  plain_sched "))
        assertEquals("-", extractActiveBracketToken("   "))
    }

    @Test
    fun dfPartitions_mapsKnownMountsDeduplicatesDataAndSkipsSmallOrUnknownMounts() {
        val staticSections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("static_root_pjd110.txt")
        )
        val partitions = parseDfPartitions(staticSections["DF"].orEmpty())

        assertEquals(listOf("/", "/data", "/system_ext", "/product", "/vendor", "/odm"), partitions.map { it.mountKey })
        val dataPart = partitions.first { it.mountKey == "/data" }
        assertEquals(447.0f, dataPart.totalGb, 0.5f)
        assertEquals(186.0f, dataPart.usedGb, 0.5f)
    }

    @Test
    fun syntheticSm8650Fixtures_parseTopologyZramBatteryAndDuplicateMounts() {
        val dyn = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("synthetic_sm8650_dynamic.txt")
        )
        val cores = parseCpuFreqLines(dyn["CPU_FREQ"].orEmpty())
        assertEquals(8, cores.size)
        // 覆盖 SM8650 中按最大频率区分的两组 A720 核。
        assertEquals(listOf("A520", "A520", "A720+", "A720+", "A720+", "A720", "A720", "X4"), cores.map { it.clusterName })

        val gpu = TelemetryParserAdapter.parseGpu(dyn)
        assertEquals(260, gpu.curMhz)
        assertEquals(903, gpu.maxMhz)
        assertEquals("11..0", gpu.powerLevel)
        assertFalse(gpu.throttling)

        val thermals = TelemetryParserAdapter.parseThermals(dyn)
        assertEquals(7, thermals.size)
        assertEquals(30.25f, thermals.first { it.key == "skin" }.tempC, 0.01f)

        val batt = normalizeBatteryUnits(TelemetryParserAdapter.parseKv(dyn["BATTERY"].orEmpty()))
        assertEquals(-240, batt.currentMa)
        assertEquals(4200, batt.voltageMv)
        assertEquals(31.0f, batt.tempC, 0.01f)
        assertEquals(1.008f, batt.powerWatt, 0.01f)
        assertEquals(90, batt.sohPct)

        val zram = TelemetryParserAdapter.parseKv(dyn["ZRAM"].orEmpty())
        assertEquals("zstd", extractActiveBracketToken(zram["comp_algorithm"].orEmpty()))
        assertEquals("8", zram["swappiness"])

        val procs = TelemetryParserAdapter.parseHotProcesses(dyn["TOP_PROCS"].orEmpty())
        assertEquals(5, procs.size)
        assertEquals("system_server", procs.first().name)
        assertEquals(256, procs.first().rssMb)

        val st = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("synthetic_sm8650_static.txt")
        )
        val dfParts = parseDfPartitions(st["DF"].orEmpty())
        assertEquals(listOf("/", "/data", "/system_ext", "/product", "/vendor", "/odm"), dfParts.map { it.mountKey })
        assertTrue(dfParts.first { it.mountKey == "/data" }.totalGb > 900f)
    }

    private fun parseCpuFreqLines(block: String): List<CoreFreq> = block.lines()
        .filter { it.isNotBlank() }
        .mapNotNull { line ->
            val p = line.split('|')
            if (p.size < 5) return@mapNotNull null
            val idx = p[0].toIntOrNull() ?: return@mapNotNull null
            val cur = ((p[1].toLongOrNull() ?: 0L) / 1000L).toInt()
            val min = ((p[2].toLongOrNull() ?: 0L) / 1000L).toInt()
            val max = ((p[3].toLongOrNull() ?: 0L) / 1000L).toInt()
            CoreFreq(idx, TelemetryParserAdapter.compactClusterTag(idx, max), cur, min, max, p[4].ifBlank { "-" })
        }
        .sortedBy { it.coreIndex }

    private fun parseCpuStatPair(block: String): Pair<Long, Long>? {
        val statLine = block.lines().firstOrNull { it.startsWith("cpu ") } ?: return null
        val nums = statLine.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (nums.size < 4) return null
        val idle = nums[3] + (nums.getOrNull(4) ?: 0L)
        return nums.sum() to idle
    }

    private data class NormalizedBatt(
        val currentMa: Int,
        val voltageMv: Int,
        val tempC: Float,
        val powerWatt: Float,
        val cycleCount: Int,
        val sohPct: Int,
        val chargeGuardRunning: Boolean
    )

    private fun normalizeBatteryUnits(kv: Map<String, String>): NormalizedBatt {
        val rawCurr = kv["current_now"]?.toIntOrNull() ?: 0
        val currentMa = if (abs(rawCurr) > 20_000) rawCurr / 1000 else rawCurr
        val rawVolt = kv["voltage_now"]?.toIntOrNull() ?: 0
        val voltageMv = if (rawVolt > 100_000) rawVolt / 1000 else rawVolt
        val tempC = kv["temp"]?.toFloatOrNull()?.let { if (it > 200f) it / 10f else it } ?: 0f
        return NormalizedBatt(
            currentMa = currentMa,
            voltageMv = voltageMv,
            tempC = tempC,
            powerWatt = (abs(currentMa) * voltageMv) / 1_000_000f,
            cycleCount = kv["cycle_count"]?.toIntOrNull() ?: -1,
            sohPct = kv["battery_soh"]?.toIntOrNull() ?: -1,
            chargeGuardRunning = kv["charge_guard"] == "1"
        )
    }

    private fun extractActiveBracketToken(raw: String): String =
        Regex("""\[([^\]]+)]""").find(raw)?.groupValues?.getOrNull(1) ?: raw.trim().ifBlank { "-" }

    private fun parseDfPartitions(block: String): List<PartitionItem> {
        val partitions = mutableListOf<PartitionItem>()
        for (line in block.lines()) {
            val p = line.trim().split(Regex("\\s+"))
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
        return partitions.distinctBy { it.mountKey }
    }
}
