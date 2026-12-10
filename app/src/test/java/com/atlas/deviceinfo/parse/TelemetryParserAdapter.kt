package com.atlas.deviceinfo.parse

import com.atlas.deviceinfo.data.parse.parseGpuSection
import com.atlas.deviceinfo.data.parse.parseKeyValues
import com.atlas.deviceinfo.data.parse.parseProcesses
import com.atlas.deviceinfo.data.parse.parseThermalZones

internal object TelemetryParserAdapter {
    fun loadFixture(name: String): String {
        val stream = checkNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/$name")) {
            "Missing test fixture: fixtures/$name"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    fun parseSections(raw: String) = com.atlas.deviceinfo.data.parse.parseSections(raw)
    fun parseKv(raw: String) = parseKeyValues(raw)
    fun parseThermals(sections: Map<String, String>) = parseThermalZones(sections["THERMAL"].orEmpty())
    fun thermalSemanticKey(raw: String) = com.atlas.deviceinfo.data.parse.thermalSemanticKey(raw)
    fun compactClusterTag(index: Int, maxMhz: Int) = com.atlas.deviceinfo.data.parse.compactClusterTag(index, maxMhz)
    fun parseGpu(sections: Map<String, String>) = parseGpuSection(sections["GPU"].orEmpty(), "Adreno 750")
    fun parseSystemAppOps(raw: String) = com.atlas.deviceinfo.data.parse.parseSystemAppOps(raw)
    fun parseHotProcesses(raw: String) = parseProcesses(raw)
}
