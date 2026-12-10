package com.atlas.deviceinfo

import com.atlas.deviceinfo.data.IpGeoClient
import com.atlas.deviceinfo.data.ReportExporter
import com.atlas.deviceinfo.model.BattStatusCode
import com.atlas.deviceinfo.model.BatteryInfo
import com.atlas.deviceinfo.model.CpuInfo
import com.atlas.deviceinfo.model.DeviceSnapshot
import com.atlas.deviceinfo.model.GeoLocationInfo
import com.atlas.deviceinfo.model.GpuInfo
import com.atlas.deviceinfo.model.HotProcess
import com.atlas.deviceinfo.model.IpTypeClass
import com.atlas.deviceinfo.model.MemoryInfo
import com.atlas.deviceinfo.model.NetworkQualityInfo
import com.atlas.deviceinfo.model.PreferredPrivilege
import com.atlas.deviceinfo.model.PrivilegeMode
import com.atlas.deviceinfo.model.PublicIpInfo
import com.atlas.deviceinfo.model.StorageInfo
import com.atlas.deviceinfo.model.SystemRootInfo
import com.atlas.deviceinfo.model.ThermalDiagState
import com.atlas.deviceinfo.model.ThermalSample
import com.atlas.deviceinfo.model.ThermalZone
import com.atlas.deviceinfo.model.ThrottleState
import com.atlas.deviceinfo.ui.i18n.AppLang
import com.atlas.deviceinfo.ui.i18n.stringsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 覆盖现有公开生产接口：地理距离计算、权限偏好映射、6 语言 Markdown 报告导出与 v2.2.0 发热诊断共享契约。
 */
class PublicContractsAndExporterTest {

    @Test
    fun haversineKm_calculatesZeroAndRealWorldDistancesAccurately() {
        assertEquals(0.0, IpGeoClient.haversineKm(31.2304, 121.4737, 31.2304, 121.4737), 0.001)
        // 上海 -> 北京 直线距离约 1068 km
        val shToBj = IpGeoClient.haversineKm(31.2304, 121.4737, 39.9042, 116.4074)
        assertTrue("Expected ~1068km, got $shToBj", shToBj in 1050.0..1090.0)
    }

    @Test
    fun preferredPrivilege_fromKeyHandlesKnownAndUnknownKeys() {
        assertEquals(PreferredPrivilege.AUTO, PreferredPrivilege.fromKey("auto"))
        assertEquals(PreferredPrivilege.ROOT, PreferredPrivilege.fromKey("root"))
        assertEquals(PreferredPrivilege.SHIZUKU, PreferredPrivilege.fromKey("shizuku"))
        assertEquals(PreferredPrivilege.STANDARD, PreferredPrivilege.fromKey("standard"))
        assertEquals(PreferredPrivilege.AUTO, PreferredPrivilege.fromKey(null))
        assertEquals(PreferredPrivilege.AUTO, PreferredPrivilege.fromKey("invalid"))
    }

    @Test
    fun reportExporter_generatesValidMarkdownAcrossAllSixLanguages() {
        val snapshot = DeviceSnapshot(
            updatedAtMs = 1_796_875_200_000L,
            activePrivilege = PrivilegeMode.ROOT,
            lastTickMs = 6.4f,
            cpu = CpuInfo(socModel = "Snapdragon 8 Gen 3 (SM8650)", coreCount = 8, loadPercent = 24.5f),
            gpu = GpuInfo(renderer = "Adreno 750", curMhz = 440, maxMhz = 903),
            memory = MemoryInfo(totalMb = 15272, usedMb = 7636, zramAlgo = "lz4", zramRatio = 3.0f),
            thermals = listOf(ThermalZone("skin", "skin-msm-therm", 34.2f)),
            storage = StorageInfo(dataUsedGb = 186.0f, dataTotalGb = 447.0f, dataFreeGb = 261.0f),
            battery = BatteryInfo(
                levelPct = 82,
                statusCode = BattStatusCode.DISCHARGING,
                tempC = 32.8f,
                currentMa = -485,
                powerWatt = 2.0f,
                sohPct = 97
            ),
            publicIp = PublicIpInfo(
                ipv4 = "203.0.113.42",
                ipv6 = "2001:db8::1",
                country = "TestLand",
                region = "TestRegion",
                city = "TestCity",
                isp = "Example Fiber",
                asn = "AS64500",
                ipType = IpTypeClass.RESIDENTIAL,
                quality = NetworkQualityInfo(
                    measured = true,
                    dnsMs = 18,
                    rttAvgMs = 32,
                    jitterMs = 4,
                    lossPct = 0,
                    score = 96,
                    grade = "S"
                )
            ),
            geo = GeoLocationInfo(hasPermission = true, lat = 31.230416, lon = 121.473701, provider = "fused", isMock = false),
            system = SystemRootInfo(
                brand = "OnePlus",
                model = "PJD110",
                device = "OP5929L1",
                androidVersion = "16",
                sdkInt = 36,
                buildDisplay = "BP4A.251205.006",
                selinuxMode = "Enforcing",
                realSecurityPatch = "2025-12-05",
                liveSecurityPatch = "2025-12-05",
                apatchVersion = "11039"
            )
        )

        assertEquals(6, AppLang.entries.size)
        for (lang in AppLang.entries) {
            val md = ReportExporter.toMarkdown(snapshot, stringsFor(lang))
            assertTrue(md.contains("# DeviceAtlas Report (${lang.nativeName})"))
            assertTrue(md.contains("OnePlus PJD110"))
            assertTrue(md.contains("Snapdragon 8 Gen 3 (SM8650)"))
            assertTrue(md.contains("34.2°C"))
            assertTrue(md.contains("S (96/100)"))
            assertTrue(
                "Expected either raw or redacted GNSS coordinates in report",
                md.contains("31.230416, 121.473701") || md.contains("31.23, 121.47")
            )
        }
    }

    @Test
    fun thermalDiagContract_supportsGapBeforeAndPrivilegeStates() {
        val defaultState = ThermalDiagState()
        assertFalse(defaultState.privileged)
        assertEquals(ThrottleState.UNKNOWN, defaultState.throttle)
        assertTrue(defaultState.samples.isEmpty())

        val s1 = ThermalSample(
            timestampMs = 1_000L,
            powerW = 2.4f,
            skinC = 35.0f,
            cpuC = 48.0f,
            gpuC = 42.0f,
            batteryC = 33.5f,
            cpuLoadPct = 22.0f,
            gapBefore = false
        )
        val s2 = s1.copy(timestampMs = 65_000L, skinC = 37.5f, gapBefore = true)
        val state = ThermalDiagState(
            samples = listOf(s1, s2),
            throttle = ThrottleState.LIGHT,
            gpuCurMhz = 580,
            gpuMaxMhz = 903,
            hotProcesses = listOf(HotProcess(1245, "com.android.systemui", 8.4f, 403)),
            privileged = true
        )

        assertTrue(state.privileged)
        assertFalse(state.samples[0].gapBefore)
        assertTrue(state.samples[1].gapBefore)
        assertEquals(1, state.hotProcesses.size)
    }
}
