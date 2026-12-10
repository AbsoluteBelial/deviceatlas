package com.atlas.deviceinfo

import com.atlas.deviceinfo.parse.TelemetryParserAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 直连生产类 TelemetryCollector 的温控、GPU 与 CPU 集群标签纯解析逻辑。
 */
class ThermalAndGpuParserTest {

    @Test
    fun parseThermals_convertsMillidegreesDeduplicatesAndSortsDescending() {
        val sections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("dynamic_root_pjd110.txt")
        )
        val zones = TelemetryParserAdapter.parseThermals(sections)

        // 样本中 cpu-1-3-0 与 cpuss-0 均映射到 cpu_prime，distinctBy(key) 后保留前者，共 10 个语义温区
        assertEquals(10, zones.size)
        assertEquals("cpu_prime", zones.first().key)
        assertEquals(51.2f, zones.first().tempC, 0.01f)
        assertEquals(1, zones.count { it.key == "cpu_prime" })

        val skin = zones.first { it.key == "skin" }
        assertEquals(34.2f, skin.tempC, 0.01f)
        assertEquals("skin-msm-therm", skin.rawName)

        // 严格降序排列
        for (i in 0 until zones.size - 1) {
            assertTrue(zones[i].tempC >= zones[i + 1].tempC)
        }
    }

    @Test
    fun parseThermals_acceptsDirectCelsiusAndFiltersOutOfRangeAndCapsAtTen() {
        val shizukuSections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("dynamic_shizuku_pjd110.txt")
        )
        val shizukuZones = TelemetryParserAdapter.parseThermals(shizukuSections)
        assertEquals(38.6f, shizukuZones.first { it.key == "skin" }.tempC, 0.01f)

        val edgeSections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("edge_cases.txt")
        )
        val edgeZones = TelemetryParserAdapter.parseThermals(edgeSections)

        assertEquals(10, edgeZones.size)
        assertTrue(edgeZones.all { it.tempC in 5f..115f })
        val skinZones = edgeZones.filter { it.key == "skin" }
        assertEquals(1, skinZones.size)
        assertEquals(52.0f, skinZones.first().tempC, 0.01f)
        assertFalse(edgeZones.any { it.rawName.contains("too-cold") || it.rawName.contains("too-hot") || it.rawName == "zero-sensor" })
    }

    @Test
    fun thermalSemanticKey_mapsAllKnownOnePlus12Zones() {
        assertEquals("skin", TelemetryParserAdapter.thermalSemanticKey("skin-msm-therm"))
        assertEquals("battery", TelemetryParserAdapter.thermalSemanticKey("Battery"))
        assertEquals("cpu_little", TelemetryParserAdapter.thermalSemanticKey("cpu-0-0-0"))
        assertEquals("cpu_big", TelemetryParserAdapter.thermalSemanticKey("cpu-1-0-0"))
        assertEquals("cpu_prime", TelemetryParserAdapter.thermalSemanticKey("cpu-1-3-0"))
        assertEquals("cpu_prime", TelemetryParserAdapter.thermalSemanticKey("cpuss-0"))
        assertEquals("gpu", TelemetryParserAdapter.thermalSemanticKey("gpuss-0"))
        assertEquals("ddr", TelemetryParserAdapter.thermalSemanticKey("ddr"))
        assertEquals("ufs", TelemetryParserAdapter.thermalSemanticKey("ufs-0"))
        assertEquals("modem", TelemetryParserAdapter.thermalSemanticKey("modem-0"))
        assertEquals("wlan", TelemetryParserAdapter.thermalSemanticKey("wlan"))
        assertEquals("custom-zone", TelemetryParserAdapter.thermalSemanticKey("custom-zone"))
    }

    @Test
    fun parseGpu_parsesFreqPowerLevelAndThrottling() {
        val rootSections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("dynamic_root_pjd110.txt")
        )
        val gpuNormal = TelemetryParserAdapter.parseGpu(rootSections)
        assertEquals(440, gpuNormal.curMhz)
        assertEquals(903, gpuNormal.maxMhz)
        assertEquals("0..7", gpuNormal.powerLevel)
        assertFalse(gpuNormal.throttling)

        val shizukuSections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("dynamic_shizuku_pjd110.txt")
        )
        val gpuThrottled = TelemetryParserAdapter.parseGpu(shizukuSections)
        assertEquals(680, gpuThrottled.curMhz)
        assertEquals(903, gpuThrottled.maxMhz)
        assertTrue(gpuThrottled.throttling)
    }

    @Test
    fun compactClusterTag_mapsSnapdragon8Gen3Clusters() {
        assertEquals("A520", TelemetryParserAdapter.compactClusterTag(0, 2265))
        assertEquals("A720", TelemetryParserAdapter.compactClusterTag(2, 2956))
        assertEquals("A720+", TelemetryParserAdapter.compactClusterTag(4, 3148))
        assertEquals("X4", TelemetryParserAdapter.compactClusterTag(7, 3302))
        assertEquals("C3", TelemetryParserAdapter.compactClusterTag(3, 0))
    }
}
