package com.atlas.deviceinfo.data.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryReadingTest {
    @Test fun readsSysfsMicroUnitsAtLowCurrent() {
        val reading = parseBatteryReading(
            mapOf("current_now" to "-4850", "voltage_now" to "4120000", "temp" to "178"), null, 0, 0
        )
        assertEquals(-4, reading.currentMa)
        assertEquals(4120, reading.voltageMv)
        assertEquals(17.8f, reading.temperatureC, 0.01f)
    }

    @Test fun preservesFirmwareMilliUnits() {
        val reading = parseBatteryReading(
            mapOf("current_now" to "1850", "voltage_now" to "4310", "temp" to "36.5"), null, 0, 0
        )
        assertEquals(1850, reading.currentMa)
        assertEquals(4310, reading.voltageMv)
        assertEquals(36.5f, reading.temperatureC, 0.01f)
    }

    @Test fun unsupportedPlatformCurrentIsUnavailable() {
        val reading = parseBatteryReading(emptyMap(), Int.MIN_VALUE, 4150, 271)
        assertNull(reading.currentMa)
        assertEquals(4150, reading.voltageMv)
        assertEquals(27.1f, reading.temperatureC, 0.01f)
    }
}
