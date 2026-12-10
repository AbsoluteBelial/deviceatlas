package com.atlas.deviceinfo

import com.atlas.deviceinfo.parse.TelemetryParserAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 验证 Section 分帧解析与 Key=Value 块解析（覆盖 Root 动态/静态样本、Shizuku 样本与畸形边界）。
 */
class TelemetrySectionsAndKvTest {

    @Test
    fun parseSections_splitsAllDynamicRootSections() {
        val raw = TelemetryParserAdapter.loadFixture("dynamic_root_pjd110.txt")
        val sections = TelemetryParserAdapter.parseSections(raw)

        val expected = setOf("CPU_STAT", "CPU_FREQ", "GPU", "MEMINFO", "ZRAM", "THERMAL", "BATTERY", "TOP_PROCS")
        assertEquals(expected, sections.keys)
        assertTrue(sections["CPU_STAT"]!!.startsWith("cpu "))
        assertEquals(8, sections["CPU_FREQ"]!!.lines().size)
    }

    @Test
    fun parseSections_splitsAllStaticRootSections() {
        val raw = TelemetryParserAdapter.loadFixture("static_root_pjd110.txt")
        val sections = TelemetryParserAdapter.parseSections(raw)

        val expected = setOf("DF", "UFS", "NET", "DISPLAY", "SYSROOT", "MODULES", "APPOPS")
        assertEquals(expected, sections.keys)
        assertEquals(3, sections["MODULES"]!!.lines().size)
    }

    @Test
    fun parseSections_ignoresPreambleBeforeFirstHeader() {
        val raw = TelemetryParserAdapter.loadFixture("edge_cases.txt")
        val sections = TelemetryParserAdapter.parseSections(raw)

        assertFalse(sections.values.any { it.contains("preamble line") })
        assertTrue(sections.containsKey("THERMAL"))
        assertTrue(sections.containsKey("KV_EDGE"))
    }

    @Test
    fun parseKv_handlesEqualsInValueWhitespaceAndMalformedLines() {
        val raw = TelemetryParserAdapter.loadFixture("edge_cases.txt")
        val sections = TelemetryParserAdapter.parseSections(raw)
        val kv = TelemetryParserAdapter.parseKv(sections["KV_EDGE"].orEmpty())

        assertEquals("value", kv["normal"])
        assertEquals("a=b=c", kv["with_equals"])
        assertEquals("spaced_value", kv["spaced_key"])
        assertEquals("", kv["empty_val"])
        assertNull(kv["no_equals_line"])
        assertFalse(kv.containsKey(""))
    }

    @Test
    fun parseKv_extractsShizukuDynamicBatteryAndGpu() {
        val raw = TelemetryParserAdapter.loadFixture("dynamic_shizuku_pjd110.txt")
        val sections = TelemetryParserAdapter.parseSections(raw)

        val gpuKv = TelemetryParserAdapter.parseKv(sections["GPU"].orEmpty())
        assertEquals("680000000", gpuKv["gpuclk"])
        assertEquals("1", gpuKv["throttling"])

        val battKv = TelemetryParserAdapter.parseKv(sections["BATTERY"].orEmpty())
        assertEquals("1850", battKv["current_now"])
        assertEquals("4310", battKv["voltage_now"])
        assertEquals("-1", battKv["battery_soh"])
        assertNull(battKv["charge_guard"])
    }
}
