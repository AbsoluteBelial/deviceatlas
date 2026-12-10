package com.atlas.deviceinfo

import com.atlas.deviceinfo.parse.TelemetryParserAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 验证系统 AppOps 审计日志解析（直连 TelemetryCollector）与热点进程 TOP_PROCS 解析（自动对接 data/parse/）。
 */
class AppOpsAndTopProcsParserTest {

    @Test
    fun parseSystemAppOps_extractsAndSortsByTimestampDescending() {
        val sections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("static_root_pjd110.txt")
        )
        val entries = TelemetryParserAdapter.parseSystemAppOps(sections["APPOPS"].orEmpty())

        // READ_CLIPBOARD 同一 Package 下的第二条 Access 应在 currentPkg 清空后被去重跳过，共 5 条
        assertEquals(5, entries.size)
        assertEquals("RECORD_AUDIO", entries[0].opKey)
        assertEquals("com.example.recorder", entries[0].packageName)
        assertEquals("2000-01-01 22:26:01", entries[0].accessTime)

        assertEquals("FINE_LOCATION", entries[1].opKey)
        assertEquals("com.atlas.deviceinfo", entries[1].packageName)
        assertEquals("2000-01-01 22:25:10", entries[1].accessTime)

        assertEquals("CAMERA", entries.last().opKey)
        assertEquals("2000-01-01 20:10:00", entries.last().accessTime)
    }

    @Test
    fun parseSystemAppOps_ignoresOrphanAccessAndCapsAt25Entries() {
        val edgeSections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("edge_cases.txt")
        )
        val edgeEntries = TelemetryParserAdapter.parseSystemAppOps(edgeSections["APPOPS"].orEmpty())
        assertEquals(2, edgeEntries.size)
        assertTrue(edgeEntries.any { it.packageName == "com.example.latest" && it.accessTime == "2000-01-01 23:59:59" })
        val fallback = edgeEntries.first { it.packageName == "com.example.notime" }
        assertTrue(fallback.accessTime.length <= 24)

        val largeInput = buildString {
            appendLine("OP:FINE_LOCATION")
            for (i in 1..35) {
                appendLine("  Package com.test.pkg$i:")
                appendLine("    Access: [top-s]2000-01-01 22:${String.format("%02d", i % 60)}:00.000")
            }
        }
        val capped = TelemetryParserAdapter.parseSystemAppOps(largeInput)
        assertEquals(25, capped.size)
    }

    @Test
    fun parseHotProcesses_parsesRootFixtureAndStripsBinaryPath() {
        val sections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("dynamic_root_pjd110.txt")
        )
        val procs = TelemetryParserAdapter.parseHotProcesses(sections["TOP_PROCS"].orEmpty())

        assertEquals(5, procs.size)
        assertEquals(1245, procs[0].pid)
        assertEquals("com.android.systemui", procs[0].name)
        assertEquals(403, procs[0].rssMb)
        assertEquals(8.4f, procs[0].cpuPct, 0.01f)

        assertEquals("surfaceflinger", procs[1].name)
        assertEquals(257, procs[1].rssMb)
        assertEquals(3.2f, procs[1].cpuPct, 0.01f)
    }

    @Test
    fun parseHotProcesses_filtersMalformedRowsAndHandlesPercentSuffix() {
        val edgeSections = TelemetryParserAdapter.parseSections(
            TelemetryParserAdapter.loadFixture("edge_cases.txt")
        )
        val procs = TelemetryParserAdapter.parseHotProcesses(edgeSections["TOP_PROCS"].orEmpty())

        assertEquals(2, procs.size)
        assertEquals(102, procs[0].pid)
        assertEquals("my_daemon", procs[0].name)
        assertEquals(4, procs[0].rssMb)
        assertEquals(2.5f, procs[0].cpuPct, 0.01f)

        assertEquals(103, procs[1].pid)
        assertEquals("simple_proc", procs[1].name)
        assertEquals(1, procs[1].rssMb)
        assertEquals(0.0f, procs[1].cpuPct, 0.01f)
    }
}
