package com.atlas.deviceinfo.model

enum class PrivilegeMode { ROOT, SHIZUKU, STANDARD }

enum class PreferredPrivilege(val key: String) {
    AUTO("auto"), ROOT("root"), SHIZUKU("shizuku"), STANDARD("standard");
    companion object {
        fun fromKey(k: String?): PreferredPrivilege = entries.firstOrNull { it.key == k } ?: AUTO
    }
}

enum class IpTypeClass { DATACENTER, MOBILE, RESIDENTIAL, EDUCATION, UNKNOWN }

enum class BattStatusCode { CHARGING, DISCHARGING, FULL, NOT_CHARGING, UNKNOWN }

enum class BattHealthCode { GOOD, OVERHEAT, DEAD, OVER_VOLTAGE, COLD, NORMAL }

enum class PluggedCode { AC, USB, WIRELESS, DOCK, NONE }

data class ShizukuStatus(
    val binderAlive: Boolean = false,
    val permissionGranted: Boolean = false,
    val serviceBound: Boolean = false,
    val serviceUid: Int = -1
)

data class AuditLogEntry(
    val timestampMs: Long,
    val channel: String,
    val category: String,
    val summary: String,
    val durationMs: Long,
    val status: String
)

data class SystemAppOpEntry(
    val opKey: String,
    val packageName: String,
    val accessTime: String
)

data class CoreFreq(
    val coreIndex: Int,
    val clusterName: String,
    val curMhz: Int,
    val minMhz: Int,
    val maxMhz: Int,
    val governor: String
)

data class CpuInfo(
    val socModel: String = "-",
    val hardware: String = "",
    val abiList: String = "",
    val coreCount: Int = 0,
    val loadPercent: Float = 0f,
    val cores: List<CoreFreq> = emptyList(),
    val uptimeSeconds: Long = 0L
)

data class GpuInfo(
    val renderer: String = "-",
    val curMhz: Int = 0,
    val maxMhz: Int = 0,
    val powerLevel: String = "-",
    val throttling: Boolean = false
)

data class ProcessMemItem(
    val pid: Int,
    val name: String,
    val rssMb: Int,
    val cpuPct: String
)

data class MemoryInfo(
    val totalMb: Long = 0L,
    val availMb: Long = 0L,
    val usedMb: Long = 0L,
    val cachedMb: Long = 0L,
    val zramTotalMb: Long = 0L,
    val zramUsedMb: Long = 0L,
    val zramOrigMb: Long = 0L,
    val zramComprMb: Long = 0L,
    val zramRatio: Float = 0f,
    val zramAlgo: String = "-",
    val swappiness: Int = -1,
    val vfsCachePressure: Int = -1,
    val maxCachedProcesses: String = "-",
    val topProcesses: List<ProcessMemItem> = emptyList()
)

data class ThermalZone(
    val key: String,
    val rawName: String,
    val tempC: Float
)

data class PartitionItem(
    val mountKey: String,
    val usedGb: Float,
    val totalGb: Float
)

data class StorageInfo(
    val dataUsedGb: Float = 0f,
    val dataTotalGb: Float = 0f,
    val dataFreeGb: Float = 0f,
    val partitions: List<PartitionItem> = emptyList(),
    val ufsScheduler: String = "-",
    val readAheadKb: String = "-",
    val ioStatsRaw: String = "-"
)

data class BatteryInfo(
    val levelPct: Int = 0,
    val statusCode: BattStatusCode = BattStatusCode.UNKNOWN,
    val healthCode: BattHealthCode = BattHealthCode.NORMAL,
    val pluggedCode: PluggedCode = PluggedCode.NONE,
    val tempC: Float = 0f,
    val voltageMv: Int = 0,
    val currentMa: Int = 0,
    val powerWatt: Float = 0f,
    val hasPowerReading: Boolean = false,
    val isCharging: Boolean = false,
    val cycleCount: Int = -1,
    val sohPct: Int = -1,
    val fccMah: Int = -1,
    val designMah: Int = 5400,
    val mmiChargingEnable: String = "-",
    val chargeGuardRunning: Boolean = false
)

data class NetworkQualityInfo(
    val measured: Boolean = false,
    val dnsMs: Int = -1,
    val rttAvgMs: Int = -1,
    val rttMinMs: Int = -1,
    val rttMaxMs: Int = -1,
    val jitterMs: Int = -1,
    val lossPct: Int = 0,
    val score: Int = 0,        // 0..100
    val grade: String = "-"    // S / A / B / C / D
)

data class PublicIpInfo(
    val ipv4: String = "...",
    val ipv6: String = "-",
    val country: String = "-",
    val countryCode: String = "",
    val region: String = "-",
    val city: String = "-",
    val isp: String = "-",
    val org: String = "-",
    val asn: String = "-",
    val timezone: String = "-",
    val lat: Double? = null,
    val lon: Double? = null,
    val ipType: IpTypeClass = IpTypeClass.UNKNOWN,
    val dualStack: Boolean = false,
    val tzMatchesDevice: Boolean? = null,
    val providerSource: String = "",
    val quality: NetworkQualityInfo = NetworkQualityInfo(),
    val error: String? = null
)

data class GeoLocationInfo(
    val hasPermission: Boolean = false,
    val lat: Double? = null,
    val lon: Double? = null,
    val altitudeM: Double? = null,
    val accuracyM: Float? = null,
    val speedMps: Float? = null,
    val bearingDeg: Float? = null,
    val provider: String = "-",
    val isMock: Boolean = false,
    val addressLine: String = "",
    val timestampMs: Long = 0L
)

data class NetworkInfo(
    val transportKeys: List<String> = emptyList(), // WIFI, CELLULAR, ETHERNET, VPN
    val vpnActive: Boolean = false,
    val wifiSsid: String = "-",
    val wifiSsidNeedsPerm: Boolean = false,
    val wifiFreqMhz: Int = 0,
    val wifiBand: String = "-",
    val wifiStandard: String = "-",
    val wifiLinkMbps: Int = 0,
    val wifiRssiDbm: Int = 0,
    val downCapMbps: Int = 0,
    val upCapMbps: Int = 0,
    val localIpv4: String = "-",
    val localIpv6: String = "-",
    val dnsServers: String = "-",
    val carrierName: String = "-",
    val cellularType: String = "-",
    val tcpCongestion: String = "-",
    val tcpFastOpen: String = "-",
    val hostsBlockedCount: Int = 0
)

data class DisplayInfo(
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val densityDpi: Int = 0,
    val sizeInches: Float = 0f,
    val activeRefreshHz: Float = 0f,
    val supportedRates: String = "-",
    val hdrCapabilities: String = "-",
    val dcDimRaw: String = "-",
    val highTouchRaw: String = "-"
)

data class CameraItem(
    val id: String,
    val facingKey: String, // REAR / FRONT / EXT
    val hwLevel: String,
    val resolutionMp: String,
    val aperture: String,
    val focalLength: String
)

data class SensorItem(
    val name: String,
    val vendor: String,
    val typeName: String,
    val powerMa: Float
)

data class SystemRootInfo(
    val brand: String = "",
    val model: String = "",
    val device: String = "",
    val androidVersion: String = "",
    val sdkInt: Int = 0,
    val buildDisplay: String = "",
    val kernelVersion: String = "",
    val liveSecurityPatch: String = "",
    val realSecurityPatch: String = "",
    val vendorSecurityPatch: String = "",
    val selinuxMode: String = "-",
    val rootGranted: Boolean = false,
    val apatchVersion: String = "-",
    val loadedKpms: String = "-",
    val denylistCode: String = "-",
    val hmaErrCount: Int = -1,
    val keyboxReady: Boolean? = null,
    val btOffloadCap: String = "-",
    val webViewVersion: String = "-",
    val gmsVersion: String = "-",
    val enabledModules: List<String> = emptyList()
)

data class DeviceSnapshot(
    val updatedAtMs: Long = 0L,
    val activePrivilege: PrivilegeMode = PrivilegeMode.STANDARD,
    val preferredPrivilege: PreferredPrivilege = PreferredPrivilege.AUTO,
    val shizukuStatus: ShizukuStatus = ShizukuStatus(),
    val lastTickMs: Float = 0f,
    val cpu: CpuInfo = CpuInfo(),
    val gpu: GpuInfo = GpuInfo(),
    val memory: MemoryInfo = MemoryInfo(),
    val thermals: List<ThermalZone> = emptyList(),
    val storage: StorageInfo = StorageInfo(),
    val battery: BatteryInfo = BatteryInfo(),
    val publicIp: PublicIpInfo = PublicIpInfo(),
    val geo: GeoLocationInfo = GeoLocationInfo(),
    val network: NetworkInfo = NetworkInfo(),
    val display: DisplayInfo = DisplayInfo(),
    val cameras: List<CameraItem> = emptyList(),
    val sensors: List<SensorItem> = emptyList(),
    val system: SystemRootInfo = SystemRootInfo(),
    val appAuditLogs: List<AuditLogEntry> = emptyList(),
    val systemAppOps: List<SystemAppOpEntry> = emptyList(),
    val cpuLoadHistory: List<Float> = emptyList(),
    val skinTempHistory: List<Float> = emptyList(),
    val battTempHistory: List<Float> = emptyList()
)
