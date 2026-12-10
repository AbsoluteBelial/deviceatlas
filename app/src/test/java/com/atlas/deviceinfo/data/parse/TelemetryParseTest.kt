package com.atlas.deviceinfo.data.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryParseTest {
    @Test fun parsesSectionsWithMissingAndMalformedRows() {
        val raw = "noise\r\n===SECTION:GPU===\r\ngpuclk=100000000\r\n===SECTION:THERMAL===\r\n"
        val result = parseSections(raw)
        assertEquals(mapOf("GPU" to "gpuclk=100000000", "THERMAL" to ""), result)
        assertTrue(parseSections("no marker").isEmpty())
    }

    @Test fun trimsKeysAndPreservesValuesWithEquals() {
        assertEquals(
            mapOf("key" to "a=b", "empty" to ""),
            parseKeyValues(" key = a=b\n=bad\nempty=\ninvalid")
        )
    }

    @Test fun skipsInvalidProcessRowsAndNormalizesMemory() {
        val raw = """
            PID RSS %CPU NAME
            112 4096 125.5% /system/bin/render service
            44 1800 0.3 app.example
            51 100 NaN invalid
            -1 12 2.1 invalid
            52 -10 2.1 invalid
        """.trimIndent()
        val result = parseProcesses(raw)
        assertEquals(listOf(112, 44), result.map { it.pid })
        assertEquals("render service", result[0].name)
        assertEquals(4, result[0].rssMb)
        assertEquals(125.5f, result[0].cpuPct, 0f)
    }
}
