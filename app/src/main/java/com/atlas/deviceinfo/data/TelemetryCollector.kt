package com.atlas.deviceinfo.data

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.ScanResult
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.Display
import android.webkit.WebView
import androidx.core.content.ContextCompat
import com.atlas.deviceinfo.BuildConfig
import com.atlas.deviceinfo.model.BattHealthCode
import com.atlas.deviceinfo.model.BattStatusCode
import com.atlas.deviceinfo.model.BatteryInfo
import com.atlas.deviceinfo.model.CameraItem
import com.atlas.deviceinfo.model.CoreFreq
import com.atlas.deviceinfo.model.CpuInfo
import com.atlas.deviceinfo.model.DisplayInfo
import com.atlas.deviceinfo.model.GeoLocationInfo
import com.atlas.deviceinfo.model.GpuInfo
import com.atlas.deviceinfo.model.MemoryInfo
import com.atlas.deviceinfo.model.HotProcess
import com.atlas.deviceinfo.data.parse.compactClusterTag as parseCompactClusterTag
import com.atlas.deviceinfo.data.parse.parseBatteryReading
import com.atlas.deviceinfo.data.parse.parseCpuFreqLines
import com.atlas.deviceinfo.data.parse.parseCpuStatDelta
import com.atlas.deviceinfo.data.parse.parseGpuSection
import com.atlas.deviceinfo.data.parse.parseKeyValues
import com.atlas.deviceinfo.data.parse.parseMemInfo
import com.atlas.deviceinfo.data.parse.parsePartitions
import com.atlas.deviceinfo.data.parse.parseProcesses
import com.atlas.deviceinfo.data.parse.parseSections
import com.atlas.deviceinfo.data.parse.parseSystemAppOps as parseAppOpsEntries
import com.atlas.deviceinfo.data.parse.parseThermalZones
import com.atlas.deviceinfo.data.parse.parseUfsSection
import com.atlas.deviceinfo.data.parse.parseZramSection
import com.atlas.deviceinfo.data.parse.thermalSemanticKey as resolveThermalSemanticKey
import com.atlas.deviceinfo.model.NetworkInfo
import com.atlas.deviceinfo.model.PartitionItem
import com.atlas.deviceinfo.model.PluggedCode
import com.atlas.deviceinfo.model.PrivilegeMode
import com.atlas.deviceinfo.model.ProcessMemItem
import com.atlas.deviceinfo.model.SensorItem
import com.atlas.deviceinfo.model.StorageInfo
import com.atlas.deviceinfo.model.SystemAppOpEntry
import com.atlas.deviceinfo.model.SystemRootInfo
import com.atlas.deviceinfo.model.ThermalZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.Inet4Address
import java.net.Inet6Address
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

class TelemetryCollector(private val context: Context) {

    private var prevCpuTotal = 0L
    private var prevCpuIdle = 0L
    private var cachedTopProcs: List<ProcessMemItem> = emptyList()
    private var lastProcessReadMs: Long? = null
    private var hotProcesses: List<HotProcess> = emptyList()

    data class DynamicBundle(
        val activeMode: PrivilegeMode,
        val tickDurationMs: Float,
        val cpu: CpuInfo,
        val gpu: GpuInfo,
        val memory: MemoryInfo,
        val thermals: List<ThermalZone>,
        val battery: BatteryInfo,
        val hotProcesses: List<HotProcess>
    )

    data class StaticBundle(
        val activeMode: PrivilegeMode,
        val storage: StorageInfo,
        val network: NetworkInfo,
        val display: DisplayInfo,
        val cameras: List<CameraItem>,
        val sensors: List<SensorItem>,
        val system: SystemRootInfo,
        val systemAppOps: List<SystemAppOpEntry>
    )

    suspend fun collectDynamic(showProcesses: Boolean = false): DynamicBundle = withContext(Dispatchers.IO) {
        val t0Ns = SystemClock.elapsedRealtimeNanos()
        val now = SystemClock.elapsedRealtime()
        val includeProcs = !BuildConfig.PLAY_DISTRIBUTION && showProcesses &&
            (lastProcessReadMs?.let { now - it >= 30_000L } ?: true)

        val (mode, raw) = PrivilegeEngine.runFastDynamic(
            rootScript = if (includeProcs) dynamicWithProcesses else dynamicWithoutProcesses,
            includeTopProcs = includeProcs
        )
        val sections = if (raw.isNotBlank()) parseSections(raw) else emptyMap()

        val cpu = parseCpu(sections)
        val gpu = parseGpu(sections)
        if (mode == PrivilegeMode.STANDARD) {
            lastProcessReadMs = null
            cachedTopProcs = emptyList()
            hotProcesses = emptyList()
        } else if (includeProcs) {
            lastProcessReadMs = now
            val processes = parseProcesses(sections["TOP_PROCS"].orEmpty())
            cachedTopProcs = processes.sortedByDescending { it.rssMb }.take(10).map {
                ProcessMemItem(it.pid, it.name, it.rssMb, "${it.cpuPct}%")
            }
            hotProcesses = processes.sortedByDescending { it.cpuPct }.take(5)
        }
        val memory = parseMemory(sections)
        val thermals = parseThermals(sections)
        val battery = parseBattery(sections)
        val elapsedMs = (SystemClock.elapsedRealtimeNanos() - t0Ns) / 1_000_000f

        DynamicBundle(mode, elapsedMs, cpu, gpu, memory, thermals, battery, hotProcesses)
    }

    suspend fun collectStatic(): StaticBundle = withContext(Dispatchers.IO) {
        val (mode, raw) = PrivilegeEngine.runPrivilegedScript(
            script = if (BuildConfig.PLAY_DISTRIBUTION) STATIC_PRIV_SCRIPT
                else "$STATIC_PRIV_SCRIPT\n$SIDELOAD_DIAGNOSTICS_SCRIPT",
            auditTag = "Static hardware / security snapshot"
        )
        val sections = if (raw.isNotBlank()) parseSections(raw) else emptyMap()

        val storage = runCatching { parseStorage(sections) }.getOrDefault(StorageInfo())
        val network = runCatching { parseNetwork(sections) }.getOrDefault(NetworkInfo())
        val display = runCatching { parseDisplay(sections) }.getOrDefault(DisplayInfo())
        val cameras = runCatching { collectCameras() }.getOrDefault(emptyList())
        val sensors = runCatching { collectSensors() }.getOrDefault(emptyList())
        val system = runCatching { parseSystemRoot(sections, mode) }.getOrDefault(
            SystemRootInfo(
                brand = Build.BRAND,
                model = Build.MODEL,
                device = Build.DEVICE,
                androidVersion = Build.VERSION.RELEASE,
                sdkInt = Build.VERSION.SDK_INT,
                buildDisplay = Build.DISPLAY,
                rootGranted = mode == PrivilegeMode.ROOT
            )
        )
        val appOps = runCatching { parseSystemAppOps(sections["APPOPS"].orEmpty()) }.getOrDefault(emptyList())

        StaticBundle(mode, storage, network, display, cameras, sensors, system, appOps)
    }

    suspend fun collectGeoLocation(locale: Locale = Locale.getDefault()): GeoLocationInfo = withContext(Dispatchers.IO) {
        val t0 = SystemClock.elapsedRealtime()
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasPerm = fine || coarse

        var bestLoc: Location? = null
        if (hasPerm) {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (lm != null && lm.isLocationEnabled) {
                for (p in listOf(
                    LocationManager.FUSED_PROVIDER,
                    LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER
                )) {
                    try {
                        @SuppressLint("MissingPermission")
                        val loc = lm.getLastKnownLocation(p)
                        if (loc != null && (bestLoc == null || loc.time > bestLoc.time)) bestLoc = loc
                    } catch (_: Exception) {
                    }
                }
            }
        }

        if (bestLoc != null) {
            val isMock = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) bestLoc.isMock
            else @Suppress("DEPRECATION") bestLoc.isFromMockProvider
            val addr = if (BuildConfig.PLAY_DISTRIBUTION) "" else reverseGeocode(bestLoc.latitude, bestLoc.longitude, locale)
            PrivilegeEngine.logAudit(
                "API", "LOCATION", "LocationManager (${bestLoc.provider})",
                SystemClock.elapsedRealtime() - t0, "OK"
            )
            return@withContext GeoLocationInfo(
                hasPermission = true,
                lat = bestLoc.latitude,
                lon = bestLoc.longitude,
                altitudeM = if (bestLoc.hasAltitude()) bestLoc.altitude else null,
                accuracyM = if (bestLoc.hasAccuracy()) bestLoc.accuracy else null,
                speedMps = if (bestLoc.hasSpeed()) bestLoc.speed else null,
                bearingDeg = if (bestLoc.hasBearing()) bestLoc.bearing else null,
                provider = bestLoc.provider ?: "unknown",
                isMock = isMock,
                addressLine = addr,
                timestampMs = bestLoc.time
            )
        }

        PrivilegeEngine.logAudit(
            "API", "LOCATION", if (hasPerm) "No cached GNSS fix" else "Location permission not granted",
            SystemClock.elapsedRealtime() - t0, if (hasPerm) "OK" else "DENIED"
        )
        GeoLocationInfo(hasPermission = hasPerm)
    }

    private suspend fun reverseGeocode(lat: Double, lon: Double, locale: Locale): String {
        if (!Geocoder.isPresent()) return ""
        val geocoder = Geocoder(context, locale)
        return withTimeoutOrNull(3000L) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    try {
                        geocoder.getFromLocation(lat, lon, 1) { list ->
                            if (cont.isActive) cont.resume(list.firstOrNull()?.getAddressLine(0).orEmpty())
                        }
                    } catch (_: Exception) {
                        if (cont.isActive) cont.resume("")
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                runCatching { geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()?.getAddressLine(0) }.getOrNull().orEmpty()
            }
        }.orEmpty()
    }

    private fun parseCpu(sections: Map<String, String>): CpuInfo {
        val coreCount = Runtime.getRuntime().availableProcessors()
        val parsedCores = parseCpuFreqLines(sections["CPU_FREQ"].orEmpty())
        val cores = if (parsedCores.isNotEmpty()) {
            parsedCores
        } else {
            (0 until coreCount).map { i ->
                val base = "/sys/devices/system/cpu/cpu$i/cpufreq"
                val cur = ((readSmallFile("$base/scaling_cur_freq")?.toLongOrNull() ?: 0L) / 1000L).toInt()
                val min = ((readSmallFile("$base/cpuinfo_min_freq")?.toLongOrNull() ?: 0L) / 1000L).toInt()
                val max = ((readSmallFile("$base/cpuinfo_max_freq")?.toLongOrNull() ?: 0L) / 1000L).toInt()
                val gov = readSmallFile("$base/scaling_governor") ?: "-"
                CoreFreq(i, compactClusterTag(i, max), cur, min, max, gov)
            }
        }

        var loadPct = 0f
        val statRaw = sections["CPU_STAT"]?.ifBlank { null } ?: readSmallFile("/proc/stat").orEmpty()
        parseCpuStatDelta(statRaw, prevCpuTotal, prevCpuIdle)?.let { delta ->
            loadPct = delta.loadPercent
            prevCpuTotal = delta.total
            prevCpuIdle = delta.idle
        }
        if (loadPct == 0f && cores.isNotEmpty()) {
            val activeMax = cores.sumOf { it.maxMhz.coerceAtLeast(1) }.toFloat()
            val activeCur = cores.sumOf { it.curMhz }.toFloat()
            if (activeMax > 0f && activeCur > 0f) loadPct = ((activeCur / activeMax) * 100f).coerceIn(0f, 100f)
        }

        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val raw = Build.SOC_MODEL
            when {
                raw.equals("SM8650", ignoreCase = true) || raw.contains("8650") -> "Snapdragon 8 Gen 3 ($raw)"
                raw.isNotBlank() && raw != Build.UNKNOWN -> "${Build.SOC_MANUFACTURER} $raw".trim()
                else -> Build.HARDWARE
            }
        } else Build.HARDWARE

        return CpuInfo(
            socModel = socModel,
            hardware = Build.HARDWARE,
            abiList = Build.SUPPORTED_ABIS.joinToString(", "),
            coreCount = coreCount,
            loadPercent = loadPct,
            cores = cores.sortedBy { it.coreIndex },
            uptimeSeconds = SystemClock.elapsedRealtime() / 1000L
        )
    }

    private fun compactClusterTag(index: Int, maxMhz: Int): String =
        parseCompactClusterTag(index, maxMhz)

    private fun parseGpu(sections: Map<String, String>): GpuInfo {
        val raw = sections["GPU"].orEmpty()
        val fallbackCurHz = readSmallFile("/sys/class/kgsl/kgsl-3d0/gpuclk")?.toLongOrNull() ?: 0L
        val fallbackMaxHz = readSmallFile("/sys/class/kgsl/kgsl-3d0/max_gpuclk")?.toLongOrNull() ?: 0L
        val renderer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Build.SOC_MODEL.contains("8650")) {
            "Adreno 750"
        } else "Adreno / GLES"
        return parseGpuSection(raw, renderer, fallbackCurHz, fallbackMaxHz)
    }

    private fun parseMemory(sections: Map<String, String>): MemoryInfo {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)

        val meminfoRaw = sections["MEMINFO"]?.ifBlank { null } ?: readSmallFile("/proc/meminfo").orEmpty()
        val mem = parseMemInfo(
            raw = meminfoRaw,
            fallbackTotalMb = mi.totalMem / (1024L * 1024L),
            fallbackAvailMb = mi.availMem / (1024L * 1024L)
        )
        val zram = parseZramSection(sections["ZRAM"].orEmpty(), mem.swapTotalMb, mem.swapFreeMb)

        val amConst = runCatching { Settings.Global.getString(context.contentResolver, "activity_manager_constants") }.getOrNull().orEmpty()
        val maxCached = Regex("""max_cached_processes=(\d+)""").find(amConst)?.groupValues?.getOrNull(1) ?: "-"

        return MemoryInfo(
            mem.totalMb, mem.availMb, mem.usedMb, mem.cachedMb,
            zram.totalMb, zram.usedMb, zram.origMb, zram.comprMb, zram.ratio, zram.algo,
            zram.swappiness, zram.vfsCachePressure, maxCached, cachedTopProcs
        )
    }

    private fun parseThermals(sections: Map<String, String>): List<ThermalZone> =
        parseThermalZones(sections["THERMAL"].orEmpty())

    private fun thermalSemanticKey(raw: String): String =
        resolveThermalSemanticKey(raw)

    private fun parseBattery(sections: Map<String, String>): BatteryInfo {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100 / scale) else 0
        val statusCode = when (intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> BattStatusCode.CHARGING
            BatteryManager.BATTERY_STATUS_DISCHARGING -> BattStatusCode.DISCHARGING
            BatteryManager.BATTERY_STATUS_FULL -> BattStatusCode.FULL
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> BattStatusCode.NOT_CHARGING
            else -> BattStatusCode.UNKNOWN
        }
        val healthCode = when (intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> BattHealthCode.GOOD
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> BattHealthCode.OVERHEAT
            BatteryManager.BATTERY_HEALTH_DEAD -> BattHealthCode.DEAD
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> BattHealthCode.OVER_VOLTAGE
            BatteryManager.BATTERY_HEALTH_COLD -> BattHealthCode.COLD
            else -> BattHealthCode.NORMAL
        }
        val pluggedCode = when (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
            BatteryManager.BATTERY_PLUGGED_AC -> PluggedCode.AC
            BatteryManager.BATTERY_PLUGGED_USB -> PluggedCode.USB
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> PluggedCode.WIRELESS
            BatteryManager.BATTERY_PLUGGED_DOCK -> PluggedCode.DOCK
            else -> PluggedCode.NONE
        }
        val tempTenth = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val voltageMvExtra = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0

        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val kv = parseKeyValues(sections["BATTERY"].orEmpty())
        val apiCurrent = if (kv["current_now"]?.toIntOrNull() == null) {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        } else null
        val reading = parseBatteryReading(kv, apiCurrent, voltageMvExtra, tempTenth)
        val currentMa = reading.currentMa ?: 0
        val voltageMv = reading.voltageMv

        return BatteryInfo(
            levelPct = pct,
            statusCode = statusCode,
            healthCode = healthCode,
            pluggedCode = pluggedCode,
            tempC = reading.temperatureC,
            voltageMv = voltageMv,
            currentMa = currentMa,
            powerWatt = abs(currentMa.toFloat()) * voltageMv / 1_000_000f,
            hasPowerReading = reading.currentMa != null && voltageMv > 0,
            isCharging = statusCode == BattStatusCode.CHARGING,
            cycleCount = kv["cycle_count"]?.toIntOrNull() ?: -1,
            sohPct = kv["battery_soh"]?.toIntOrNull() ?: -1,
            fccMah = kv["battery_fcc"]?.toIntOrNull() ?: -1,
            designMah = 5400,
            mmiChargingEnable = kv["mmi_charging_enable"] ?: "-",
            chargeGuardRunning = kv["charge_guard"] == "1"
        )
    }

    private fun parseStorage(sections: Map<String, String>): StorageInfo {
        val stat = StatFs(Environment.getDataDirectory().path)
        val totalGb = stat.totalBytes.toFloat() / (1024f * 1024f * 1024f)
        val freeGb = stat.availableBytes.toFloat() / (1024f * 1024f * 1024f)
        val usedGb = (totalGb - freeGb).coerceAtLeast(0f)

        val dedup = parsePartitions(sections["DF"].orEmpty(), usedGb, totalGb)
        val ufs = parseUfsSection(sections["UFS"].orEmpty())

        return StorageInfo(
            dataUsedGb = usedGb,
            dataTotalGb = totalGb,
            dataFreeGb = freeGb,
            partitions = dedup,
            ufsScheduler = ufs.scheduler,
            readAheadKb = ufs.readAheadKb,
            ioStatsRaw = ufs.ioStatsRaw
        )
    }

    @SuppressLint("MissingPermission")
    private fun parseNetwork(sections: Map<String, String>): NetworkInfo {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNet = cm.activeNetwork
        val caps = if (activeNet != null) cm.getNetworkCapabilities(activeNet) else null
        val linkProps = if (activeNet != null) cm.getLinkProperties(activeNet) else null

        val transportKeys = mutableListOf<String>()
        var vpnActive = false
        if (caps != null) {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transportKeys += "WIFI"
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transportKeys += "CELLULAR"
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transportKeys += "ETHERNET"
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                vpnActive = true
                transportKeys += "VPN"
            }
        }
        val downMbps = ((caps?.linkDownstreamBandwidthKbps ?: 0) / 1000).coerceAtLeast(0)
        val upMbps = ((caps?.linkUpstreamBandwidthKbps ?: 0) / 1000).coerceAtLeast(0)

        var wifiSsid = "-"
        var ssidNeedsPerm = false
        var wifiFreq = 0
        var wifiBand = "-"
        var wifiStd = "-"
        var wifiLink = 0
        var wifiRssi = 0
        val wifiInfo: WifiInfo? = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) caps?.transportInfo as? WifiInfo else null)
            ?: @Suppress("DEPRECATION") (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.connectionInfo
        if (wifiInfo != null && wifiInfo.networkId != -1) {
            val rawSsid = wifiInfo.ssid?.removeSurrounding("\"").orEmpty()
            if (rawSsid.isBlank() || rawSsid == "<unknown ssid>") {
                ssidNeedsPerm = true
            } else {
                wifiSsid = rawSsid
            }
            wifiFreq = wifiInfo.frequency
            wifiBand = when {
                wifiFreq >= 5925 -> "6 GHz"
                wifiFreq >= 4900 -> "5 GHz"
                wifiFreq >= 2400 -> "2.4 GHz"
                else -> "-"
            }
            wifiStd = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                when (wifiInfo.wifiStandard) {
                    ScanResult.WIFI_STANDARD_11BE -> "Wi-Fi 7"
                    ScanResult.WIFI_STANDARD_11AX -> if (wifiFreq >= 5925) "Wi-Fi 6E" else "Wi-Fi 6"
                    ScanResult.WIFI_STANDARD_11AC -> "Wi-Fi 5"
                    ScanResult.WIFI_STANDARD_11N -> "Wi-Fi 4"
                    else -> "Wi-Fi"
                }
            } else "Wi-Fi"
            wifiLink = wifiInfo.linkSpeed
            wifiRssi = wifiInfo.rssi
        }

        val addrs = linkProps?.linkAddresses?.map { it.address }.orEmpty()
        val localV4 = addrs.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress ?: "-"
        val localV6 = addrs.firstOrNull { it is Inet6Address && !it.isLinkLocalAddress && !it.isLoopbackAddress }?.hostAddress ?: "-"
        val dns = linkProps?.dnsServers?.mapNotNull { it.hostAddress }?.joinToString(", ")?.ifBlank { "-" } ?: "-"

        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val carrier = tm?.networkOperatorName?.ifBlank { "-" } ?: "-"
        val hasPhonePerm = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        val cellType = if (hasPhonePerm && tm != null) {
            PrivilegeEngine.logAudit("API", "PHONE", "TelephonyManager.dataNetworkType", 0L, "OK")
            runCatching {
                when (tm.dataNetworkType) {
                    TelephonyManager.NETWORK_TYPE_NR -> "5G NR"
                    TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
                    TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_HSPA -> "3G HSPA"
                    else -> "Idle"
                }
            }.getOrDefault("-")
        } else "-"

        val netKv = parseKeyValues(sections["NET"].orEmpty())
        return NetworkInfo(
            transportKeys = transportKeys,
            vpnActive = vpnActive,
            wifiSsid = wifiSsid,
            wifiSsidNeedsPerm = ssidNeedsPerm,
            wifiFreqMhz = wifiFreq,
            wifiBand = wifiBand,
            wifiStandard = wifiStd,
            wifiLinkMbps = wifiLink,
            wifiRssiDbm = wifiRssi,
            downCapMbps = downMbps,
            upCapMbps = upMbps,
            localIpv4 = localV4,
            localIpv6 = localV6,
            dnsServers = dns,
            carrierName = carrier,
            cellularType = cellType,
            tcpCongestion = netKv["tcp_cc"] ?: "-",
            tcpFastOpen = netKv["tcp_tfo"] ?: "-",
            hostsBlockedCount = netKv["hosts_lines"]?.toIntOrNull() ?: 0
        )
    }

    private fun parseDisplay(sections: Map<String, String>): DisplayInfo {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        val displayCtx = if (display != null) context.createDisplayContext(display) else context
        val resDm = displayCtx.resources.displayMetrics

        val widthPx = display?.mode?.physicalWidth ?: resDm.widthPixels
        val heightPx = display?.mode?.physicalHeight ?: resDm.heightPixels
        val xdpi = resDm.xdpi.takeIf { it > 50f } ?: resDm.densityDpi.toFloat()
        val ydpi = resDm.ydpi.takeIf { it > 50f } ?: resDm.densityDpi.toFloat()
        val inches = hypot(widthPx / xdpi.toDouble(), heightPx / ydpi.toDouble()).toFloat()

        val rates = display?.supportedModes?.map { it.refreshRate.roundToInt() }?.distinct()?.sorted()?.joinToString("/") { "${it}Hz" } ?: "-"
        val hdrTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            display?.mode?.supportedHdrTypes ?: IntArray(0)
        } else {
            @Suppress("DEPRECATION") display?.hdrCapabilities?.supportedHdrTypes ?: IntArray(0)
        }
        val hdrStr = hdrTypes.toList().mapNotNull { t ->
            when (t) { 1 -> "Dolby Vision"; 2 -> "HDR10"; 3 -> "HLG"; 4 -> "HDR10+"; else -> null }
        }.distinct().joinToString(" / ").ifBlank { "SDR" }

        val dispKv = parseKeyValues(sections["DISPLAY"].orEmpty())
        return DisplayInfo(
            widthPx = widthPx,
            heightPx = heightPx,
            densityDpi = resDm.densityDpi,
            sizeInches = inches,
            activeRefreshHz = display?.mode?.refreshRate ?: 0f,
            supportedRates = rates,
            hdrCapabilities = hdrStr,
            dcDimRaw = dispKv["dc_dim"] ?: "-",
            highTouchRaw = dispKv["high_touch"] ?: "-"
        )
    }

    private fun collectCameras(): List<CameraItem> {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return emptyList()
        return runCatching {
            cm.cameraIdList.map { id ->
                val c = cm.getCameraCharacteristics(id)
                val facingKey = when (c.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_BACK -> "REAR"
                    CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
                    else -> "EXT"
                }
                val hw = when (c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "L3"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIM"
                    else -> "LEG"
                }
                val px = c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
                val mp = if (px != null) String.format(Locale.US, "%.1fMP", (px.width.toLong() * px.height.toLong()) / 1e6) else "-"
                val ap = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull()?.let { String.format(Locale.US, "f/%.2f", it) } ?: "-"
                val fl = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()?.let { String.format(Locale.US, "%.1fmm", it) } ?: "-"
                CameraItem(id, facingKey, hw, mp, ap, fl)
            }
        }.getOrDefault(emptyList())
    }

    private fun collectSensors(): List<SensorItem> {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return emptyList()
        return sm.getSensorList(Sensor.TYPE_ALL).map {
            SensorItem(it.name, it.vendor, it.stringType.substringAfterLast('.'), it.power)
        }
    }

    private fun parseSystemRoot(sections: Map<String, String>, mode: PrivilegeMode): SystemRootInfo {
        val kv = parseKeyValues(sections["SYSROOT"].orEmpty())
        val modules = sections["MODULES"]?.lines()?.filter { it.isNotBlank() }.orEmpty()
        val webViewVer = runCatching { WebView.getCurrentWebViewPackage()?.versionName }.getOrNull() ?: "-"
        val gmsVer = runCatching { context.packageManager.getPackageInfo("com.google.android.gms", 0).versionName }.getOrNull() ?: "-"

        return SystemRootInfo(
            brand = Build.BRAND,
            model = Build.MODEL,
            device = Build.DEVICE,
            androidVersion = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            buildDisplay = Build.DISPLAY,
            kernelVersion = kv["kernel"]?.ifBlank { null } ?: System.getProperty("os.version") ?: "-",
            liveSecurityPatch = Build.VERSION.SECURITY_PATCH,
            realSecurityPatch = kv["real_patch"]?.ifBlank { Build.VERSION.SECURITY_PATCH } ?: Build.VERSION.SECURITY_PATCH,
            vendorSecurityPatch = kv["vendor_patch"]?.ifBlank { "-" } ?: "-",
            selinuxMode = kv["selinux"]?.ifBlank { "-" } ?: "-",
            rootGranted = mode == PrivilegeMode.ROOT,
            apatchVersion = kv["apatch_ver"]?.ifBlank { "-" } ?: "-",
            loadedKpms = kv["kpm_list"]?.ifBlank { "-" } ?: "-",
            denylistCode = kv["denylist_enforce"] ?: "-",
            hmaErrCount = if (mode == PrivilegeMode.ROOT) (kv["hma_err"]?.toIntOrNull() ?: -1) else -1,
            keyboxReady = when (kv["keybox_exists"]) { "1" -> true; "0" -> false; else -> null },
            btOffloadCap = kv["bt_offload"]?.ifBlank { "-" } ?: "-",
            webViewVersion = webViewVer,
            gmsVersion = gmsVer,
            enabledModules = modules
        )
    }

    private fun parseSystemAppOps(raw: String): List<SystemAppOpEntry> =
        parseAppOpsEntries(raw)

    private fun readSmallFile(path: String): String? = runCatching {
        val f = File(path)
        if (f.canRead()) f.bufferedReader().use { it.readText().trim() } else null
    }.getOrNull()

    companion object {
        private val dynamicWithoutProcesses = buildFastRootDynamicScript(false)
        private val dynamicWithProcesses = buildFastRootDynamicScript(true)

        private fun buildFastRootDynamicScript(includeTopProcs: Boolean): String {
            val topBlock = if (includeTopProcs) {
                """
                echo "===SECTION:TOP_PROCS==="
                ps -Ao pid,rss,pcpu,name 2>/dev/null
                """.trimIndent()
            } else ""

            return """
                echo "===SECTION:CPU_STAT==="
                read -r line < /proc/stat 2>/dev/null && echo "${'$'}line"
                echo "===SECTION:CPU_FREQ==="
                for c in /sys/devices/system/cpu/cpu[0-9]*; do
                  idx=${'$'}{c##*cpu}
                  cur=0; min=0; max=0; gov="-"
                  read -r cur < "${'$'}c/cpufreq/scaling_cur_freq" 2>/dev/null
                  read -r min < "${'$'}c/cpufreq/cpuinfo_min_freq" 2>/dev/null
                  read -r max < "${'$'}c/cpufreq/cpuinfo_max_freq" 2>/dev/null
                  read -r gov < "${'$'}c/cpufreq/scaling_governor" 2>/dev/null
                  echo "${'$'}idx|${'$'}cur|${'$'}min|${'$'}max|${'$'}gov"
                done
                echo "===SECTION:GPU==="
                v=0; read -r v < /sys/class/kgsl/kgsl-3d0/gpuclk 2>/dev/null; echo "gpuclk=${'$'}v"
                v=0; read -r v < /sys/class/kgsl/kgsl-3d0/max_gpuclk 2>/dev/null; echo "max_gpuclk=${'$'}v"
                v="-"; read -r v < /sys/class/kgsl/kgsl-3d0/min_pwrlevel 2>/dev/null; echo "min_pwrlevel=${'$'}v"
                v="-"; read -r v < /sys/class/kgsl/kgsl-3d0/max_pwrlevel 2>/dev/null; echo "max_pwrlevel=${'$'}v"
                v=0; read -r v < /sys/class/kgsl/kgsl-3d0/throttling 2>/dev/null; echo "throttling=${'$'}v"
                echo "===SECTION:MEMINFO==="
                while read -r k val _; do
                  case "${'$'}k" in MemTotal:|MemAvailable:|Cached:|SwapTotal:|SwapFree:) echo "${'$'}k ${'$'}val" ;; esac
                done < /proc/meminfo 2>/dev/null
                echo "===SECTION:ZRAM==="
                v=0; read -r v < /sys/block/zram0/disksize 2>/dev/null; echo "disksize=${'$'}v"
                v=""; read -r v < /sys/block/zram0/mm_stat 2>/dev/null; echo "mm_stat=${'$'}v"
                v="-"; read -r v < /sys/block/zram0/comp_algorithm 2>/dev/null; echo "comp_algorithm=${'$'}v"
                v=-1; read -r v < /proc/sys/vm/swappiness 2>/dev/null; echo "swappiness=${'$'}v"
                v=-1; read -r v < /proc/sys/vm/vfs_cache_pressure 2>/dev/null; echo "vfs_cache_pressure=${'$'}v"
                echo "===SECTION:THERMAL==="
                if [ -z "${'$'}ATLAS_TZ_INIT" ]; then
                  ATLAS_TZ_INIT=1
                  ATLAS_TZ_LIST=""
                  for z in /sys/class/thermal/thermal_zone*; do
                    tp=""
                    read -r tp < "${'$'}z/type" 2>/dev/null || continue
                    case "${'$'}tp" in
                      skin-msm-therm|battery|cpu-0-0-0|cpu-1-0-0|cpu-1-3-0|cpuss-0|gpuss-0|ddr|ufs*|wlan|modem*)
                        ATLAS_TZ_LIST="${'$'}ATLAS_TZ_LIST ${'$'}tp|${'$'}z/temp"
                        ;;
                    esac
                  done
                fi
                for item in ${'$'}ATLAS_TZ_LIST; do
                  tp=${'$'}{item%%|*}
                  path=${'$'}{item#*|}
                  val=""
                  read -r val < "${'$'}path" 2>/dev/null
                  [ -n "${'$'}val" ] && echo "${'$'}tp|${'$'}val"
                done
                echo "===SECTION:BATTERY==="
                v=""; read -r v < /sys/class/power_supply/battery/current_now 2>/dev/null; echo "current_now=${'$'}v"
                v=""; read -r v < /sys/class/power_supply/battery/voltage_now 2>/dev/null; echo "voltage_now=${'$'}v"
                v=""; read -r v < /sys/class/power_supply/battery/temp 2>/dev/null; echo "temp=${'$'}v"
                v=""; read -r v < /sys/class/power_supply/battery/status 2>/dev/null; echo "status=${'$'}v"
                v=-1; read -r v < /sys/class/power_supply/battery/cycle_count 2>/dev/null; echo "cycle_count=${'$'}v"
                v=-1; read -r v < /sys/class/oplus_chg/battery/battery_soh 2>/dev/null; echo "battery_soh=${'$'}v"
                v=-1; read -r v < /sys/class/oplus_chg/battery/battery_fcc 2>/dev/null; echo "battery_fcc=${'$'}v"
                v="-"; read -r v < /sys/class/oplus_chg/battery/mmi_charging_enable 2>/dev/null; echo "mmi_charging_enable=${'$'}v"
                if [ "${'$'}{ATLAS_CG_TICKS:-0}" -le 0 ]; then
                  ATLAS_CG_PID=$(pgrep -f oplus_charge_guard 2>/dev/null | head -n 1)
                  ATLAS_CG_TICKS=15
                fi
                ATLAS_CG_TICKS=$((ATLAS_CG_TICKS - 1))
                if [ -n "${'$'}ATLAS_CG_PID" ] && [ -d "/proc/${'$'}ATLAS_CG_PID" ]; then
                  echo "charge_guard=1"
                else
                  echo "charge_guard=0"
                fi
                $topBlock
            """.trimIndent()
        }

        private val STATIC_PRIV_SCRIPT = """
            echo "===SECTION:DF==="
            df -k / /data /system_ext /product /vendor /odm 2>/dev/null | tail -n +2
            echo "===SECTION:UFS==="
            echo "scheduler=$(cat /sys/block/sda/queue/scheduler 2>/dev/null || echo -)"
            echo "read_ahead_kb=$(cat /sys/block/sda/queue/read_ahead_kb 2>/dev/null || echo -)"
            echo "iostats=$(cat /sys/block/sda/queue/iostats 2>/dev/null || echo -)"
            echo "===SECTION:NET==="
            echo "tcp_cc=$(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null || echo -)"
            echo "tcp_tfo=$(cat /proc/sys/net/ipv4/tcp_fastopen 2>/dev/null || echo -)"
            echo "hosts_lines=$(wc -l < /system/etc/hosts 2>/dev/null || echo 0)"
            echo "===SECTION:DISPLAY==="
            echo "dc_dim=$(cat /sys/kernel/oplus_display/dimlayer_bl_en 2>/dev/null || echo -)"
            echo "high_touch=$(settings get system high_touch_polling_rate_enable 2>/dev/null || echo -)"
            echo "===SECTION:SYSROOT==="
            echo "kernel=$(uname -r 2>/dev/null || echo -)"
            echo "selinux=$(getenforce 2>/dev/null || echo -)"
            echo "real_patch=$(grep '^ro.build.version.security_patch=' /system/build.prop 2>/dev/null | cut -d= -f2)"
            echo "vendor_patch=$(getprop ro.vendor.build.security_patch 2>/dev/null || echo -)"
            echo "bt_offload=$(getprop persist.vendor.qcom.bluetooth.a2dp_offload_cap 2>/dev/null || echo -)"
        """.trimIndent()

        private val SIDELOAD_DIAGNOSTICS_SCRIPT = """
            echo "apatch_ver=$(/data/adb/apd -V 2>/dev/null | head -n 1 || echo -)"
            echo "kpm_list=$(find /data/adb/ap/kpm -name '*.kpm' 2>/dev/null | sed 's|.*/||' | tr '\n' ',' | sed 's/,$//')"
            echo "denylist_enforce=$(cat /data/adb/zygisksu/denylist_enforce 2>/dev/null || echo -)"
            LSP_LOG=$(ls -t /data/adb/lspd/log/modules_*.log 2>/dev/null | head -n 1)
            if [ -n "${'$'}LSP_LOG" ]; then
              echo "hma_err=$(grep -c 'PmsHookTarget34.*Fatal' "${'$'}LSP_LOG" 2>/dev/null || echo 0)"
            else
              echo "hma_err=0"
            fi
            [ -s /data/adb/tricky_store/keybox.xml ] && echo "keybox_exists=1" || echo "keybox_exists=0"
            echo "===SECTION:MODULES==="
            for m in /data/adb/modules/*; do
              [ -d "${'$'}m" ] || continue
              [ -f "${'$'}m/disable" ] && continue
              name=$(grep '^name=' "${'$'}m/module.prop" 2>/dev/null | head -n 1 | cut -d= -f2)
              ver=$(grep '^version=' "${'$'}m/module.prop" 2>/dev/null | head -n 1 | cut -d= -f2)
              id=${'$'}{m##*/}
              echo "${'$'}{name:-${'$'}id} (${'$'}{ver:-?})"
            done
            echo "===SECTION:APPOPS==="
            for op in FINE_LOCATION CAMERA RECORD_AUDIO READ_CLIPBOARD; do
              echo "OP:${'$'}op"
              dumpsys appops --op "${'$'}op" 2>/dev/null | grep -E '^\s*(Package |Access:)' | head -n 16
            done
        """.trimIndent()
    }
}
