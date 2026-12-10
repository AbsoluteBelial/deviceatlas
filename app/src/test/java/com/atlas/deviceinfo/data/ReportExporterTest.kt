package com.atlas.deviceinfo.data

import com.atlas.deviceinfo.model.DeviceSnapshot
import com.atlas.deviceinfo.model.GeoLocationInfo
import com.atlas.deviceinfo.model.PublicIpInfo
import com.atlas.deviceinfo.ui.i18n.AppLang
import com.atlas.deviceinfo.ui.i18n.stringsFor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportExporterTest {
    private val snapshot = DeviceSnapshot(
        geo = GeoLocationInfo(hasPermission = true, lat = 37.123456, lon = -122.876543),
        publicIp = PublicIpInfo(ipv4 = "203.0.113.42", ipv6 = "2001:db8::ab")
    )

    @Test fun defaultReportRedactsCoordinatesAndPublicAddresses() {
        for (lang in AppLang.entries) {
            val report = ReportExporter.toMarkdown(snapshot, stringsFor(lang))
            assertTrue(report.contains("37.12, -122.88"))
            assertFalse(report.contains("37.123456"))
            assertFalse(report.contains("203.0.113.42"))
            assertFalse(report.contains("2001:db8::ab"))
        }
    }

    @Test fun explicitOptOutPreservesTelemetry() {
        val report = ReportExporter.toMarkdown(snapshot, stringsFor(AppLang.EN), redact = false)
        assertTrue(report.contains("37.123456, -122.876543"))
        assertTrue(report.contains("203.0.113.42"))
        assertTrue(report.contains("2001:db8::ab"))
    }
}
