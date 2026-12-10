package com.atlas.deviceinfo.ui

import android.app.Application
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.atlas.deviceinfo.BuildConfig
import com.atlas.deviceinfo.data.AtlasLog
import com.atlas.deviceinfo.data.FloatRingBuffer
import com.atlas.deviceinfo.data.IpGeoClient
import com.atlas.deviceinfo.data.PrivilegeEngine
import com.atlas.deviceinfo.data.TelemetryCollector
import com.atlas.deviceinfo.model.*
import com.atlas.deviceinfo.ui.i18n.AppLang
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class AtlasPage(val intervalMs: Long = 0) {
    OVERVIEW(2_000), COMPUTE(2_000), STORAGE_POWER(5_000), NET_GEO, SYSTEM_HW, THERMAL(2_000)
}

internal data class LiveTelemetry(
    val readings: TelemetryCollector.DynamicBundle? = null,
    val updatedAtMs: Long = 0,
    val cpuHistory: List<Float> = emptyList(),
    val skinHistory: List<Float> = emptyList(),
    val batteryHistory: List<Float> = emptyList()
)

class AtlasViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("atlas_prefs", Context.MODE_PRIVATE)
    private val power = app.getSystemService(PowerManager::class.java)
    private val collector = TelemetryCollector(app)
    private val sampleLock = Mutex()
    private val cpuHistory = FloatRingBuffer(30)
    private val skinHistory = FloatRingBuffer(30)
    private val batteryHistory = FloatRingBuffer(30)
    private val thermalHistory = ArrayDeque<ThermalSample>(460)
    private var markThermalGap = true

    private val _lang = MutableStateFlow(AppLang.fromCode(prefs.getString("lang", "zh-CN")))
    val lang = _lang.asStateFlow()
    private val defaultPrivilege = if (BuildConfig.PLAY_DISTRIBUTION) PreferredPrivilege.STANDARD else PreferredPrivilege.AUTO
    private val _preferred = MutableStateFlow(PreferredPrivilege.fromKey(prefs.getString("priv_mode", defaultPrivilege.key)))
    internal val preferred = _preferred.asStateFlow()
    private val _live = MutableStateFlow(LiveTelemetry())
    internal val live = _live.asStateFlow()
    private val _hardware = MutableStateFlow<TelemetryCollector.StaticBundle?>(null)
    internal val hardware = _hardware.asStateFlow()
    private val _publicIp = MutableStateFlow(PublicIpInfo())
    internal val publicIp = _publicIp.asStateFlow()
    private val _geo = MutableStateFlow(GeoLocationInfo())
    internal val geo = _geo.asStateFlow()
    private val _thermal = MutableStateFlow(ThermalDiagState())
    internal val thermal = _thermal.asStateFlow()

    private val _isLive = MutableStateFlow(true)
    val isLive = _isLive.asStateFlow()
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing = _isRefreshing.asStateFlow()
    private val _isIpRefreshing = MutableStateFlow(false)
    internal val isIpRefreshing = _isIpRefreshing.asStateFlow()
    private val _activePrivilege = MutableStateFlow(PrivilegeMode.STANDARD)
    internal val activePrivilege = _activePrivilege.asStateFlow()
    internal val audit = PrivilegeEngine.auditLogs
    internal val shizukuStatus = PrivilegeEngine.shizukuStatus

    private var page = AtlasPage.OVERVIEW
    private var foreground: CoroutineScope? = null
    private var pageJob: Job? = null
    private var rootProbeJob: Job? = null
    private var staticJob: Job? = null
    private var manualJob: Job? = null
    private var ipJob: Job? = null
    private var geoJob: Job? = null
    private var lastIpProbeMs: Long? = null
    private var lastIpLang: AppLang? = null

    init {
        PrivilegeEngine.setPreferredMode(_preferred.value)
    }

    fun setVisible(visible: Boolean) {
        if (visible == (foreground != null)) return
        if (!visible) {
            foreground?.coroutineContext?.get(Job)?.cancel()
            foreground = null
            _isRefreshing.value = false
            _isIpRefreshing.value = false
            markThermalGap = true
            return
        }
        foreground = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]))
        PrivilegeEngine.initShizuku()
        PrivilegeEngine.refreshShizukuState()
        scheduleRootProbe()
        startPage()
    }

    internal fun selectPage(next: AtlasPage) {
        if (next == page) return
        page = next
        startPage()
    }

    private fun startPage() {
        pageJob?.cancel()
        val selected = page
        pageJob = foreground?.launch {
            if (selected == AtlasPage.NET_GEO) refreshNetworkPage()
            if (selected.intervalMs == 0L) {
                attempt("page") {
                    prepareChannels()
                    refreshHardware().joinIfPresent()
                }
                return@launch
            }
            _isLive.collectLatest { enabled ->
                if (!enabled) {
                    markThermalGap = true
                    if (_hardware.value == null) refreshHardware().joinIfPresent()
                    return@collectLatest
                }
                if (_hardware.value == null) refreshHardware()
                while (isActive) {
                    attempt("sample") { sample(selected) }
                    delay(if (power.isPowerSaveMode || power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE) {
                        selected.intervalMs * 2
                    } else selected.intervalMs)
                }
            }
        }
    }

    fun selectLanguage(next: AppLang) {
        if (_lang.value == next) return
        _lang.value = next
        prefs.edit().putString("lang", next.code).apply()
        ipJob?.cancel()
        geoJob?.cancel()
        _geo.value = _geo.value.copy(addressLine = "")
        if (page == AtlasPage.NET_GEO) refreshNetworkPage()
    }

    fun setPreferredPrivilege(pref: PreferredPrivilege) {
        prefs.edit().putString("priv_mode", pref.key).apply()
        _preferred.value = pref
        if (pref != PreferredPrivilege.AUTO && pref != PreferredPrivilege.ROOT) rootProbeJob?.cancel()
        PrivilegeEngine.setPreferredMode(pref)
        if (pref == PreferredPrivilege.SHIZUKU) requestShizukuGrant()
        staticJob?.cancel()
        manualJob?.cancel()
        startPage()
        refreshAll(includeNetwork = false)
    }

    fun requestShizukuGrant() {
        if (foreground != null) PrivilegeEngine.requestShizukuPermission()
    }

    fun toggleLive() {
        _isLive.value = !_isLive.value
    }

    fun refreshAll() = refreshAll(includeNetwork = true)

    private fun refreshAll(includeNetwork: Boolean) {
        if (manualJob?.isActive == true) return
        manualJob = foreground?.launch {
            _isRefreshing.value = true
            try {
                val chosenPage = page
                val hardwareRead = refreshHardware()
                val ipRead = if (includeNetwork && !BuildConfig.PLAY_DISTRIBUTION) refreshIp() else null
                val geoRead = if (includeNetwork) refreshGeo() else null
                attempt("refresh") { sample(chosenPage) }
                hardwareRead.joinIfPresent()
                ipRead.joinIfPresent()
                geoRead.joinIfPresent()
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun refreshIpOnly() {
        refreshIp()
    }

    fun refreshGeoAndPermissions() {
        refreshGeo()
        refreshHardware()
    }

    fun retryRootCheck() {
        if (manualJob?.isActive == true) return
        manualJob = foreground?.launch {
            _isRefreshing.value = true
            try {
                attempt("root retry") {
                    rootProbeJob?.cancelAndJoin()
                    sampleLock.withLock { PrivilegeEngine.probeRoot(force = true) }
                    sample(page)
                    refreshHardware().joinIfPresent()
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    private fun refreshNetworkPage() {
        if (!BuildConfig.PLAY_DISTRIBUTION) refreshIp()
        refreshGeo()
    }

    private fun refreshIp(): Job? {
        if (ipJob?.isActive == true) return ipJob
        val scope = foreground ?: return null
        val now = SystemClock.elapsedRealtime()
        val language = _lang.value
        if (lastIpLang == language && lastIpProbeMs?.let { now - it < 30_000L } == true) return null
        lastIpProbeMs = now
        lastIpLang = language
        ipJob = scope.launch {
            _isIpRefreshing.value = true
            try {
                attempt("network probe") {
                    val result = IpGeoClient.fetchPublicIp(language)
                    _publicIp.value = result
                    PrivilegeEngine.logAudit("API", "NETWORK", "Network quality probe", 0L, if (result.error == null) "OK" else "ERR")
                }
            } finally {
                _isIpRefreshing.value = false
            }
        }
        return ipJob
    }

    private fun refreshGeo(): Job? {
        if (geoJob?.isActive == true) return geoJob
        geoJob = foreground?.launch {
            attempt("location") { _geo.value = collector.collectGeoLocation(_lang.value.locale) }
        }
        return geoJob
    }

    private fun refreshHardware(): Job? {
        if (staticJob?.isActive == true) return staticJob
        staticJob = foreground?.launch {
            attempt("hardware") {
                sampleLock.withLock {
                    prepareChannels()
                    val snapshot = collector.collectStatic()
                    _hardware.value = snapshot
                    _activePrivilege.value = snapshot.activeMode
                }
            }
        }
        return staticJob
    }

    private suspend fun prepareChannels() {
        scheduleRootProbe()
        PrivilegeEngine.restoreShizuku()
    }

    private fun scheduleRootProbe() {
        if (rootProbeJob?.isActive == true || !PrivilegeEngine.shouldProbeRoot()) return
        rootProbeJob = foreground?.launch {
            attempt("root probe") {
                if (PrivilegeEngine.probeRoot()) {
                    staticJob?.join()
                    refreshHardware()
                }
            }
        }
    }

    private suspend fun sample(selected: AtlasPage) = sampleLock.withLock {
        prepareChannels()
        val reading = collector.collectDynamic(selected == AtlasPage.COMPUTE || selected == AtlasPage.THERMAL)
        val now = System.currentTimeMillis()
        val skin = reading.thermals.firstOrNull { it.key == "skin" }?.tempC
        cpuHistory.add(reading.cpu.loadPercent)
        skinHistory.add(skin ?: reading.battery.tempC)
        batteryHistory.add(reading.battery.tempC)
        _activePrivilege.value = reading.activeMode
        _live.value = LiveTelemetry(
            reading, now,
            cpuHistory.toList(), skinHistory.toList(), batteryHistory.toList()
        )
        if (selected.intervalMs > 0) {
            val previous = thermalHistory.lastOrNull()
            if (previous != null && now < previous.timestampMs) thermalHistory.clear()
            val battery = reading.battery
            while (thermalHistory.firstOrNull()?.let { now - it.timestampMs > 900_000L } == true || thermalHistory.size >= 460) {
                thermalHistory.removeFirst()
            }
            thermalHistory.addLast(ThermalSample(
                timestampMs = now,
                powerW = battery.powerWatt.takeIf { battery.hasPowerReading }?.let { if (battery.isCharging) -it else it },
                skinC = skin,
                cpuC = reading.thermals.filter { it.key.startsWith("cpu_") }.maxOfOrNull { it.tempC },
                gpuC = reading.thermals.firstOrNull { it.key == "gpu" }?.tempC,
                batteryC = battery.tempC.takeIf { battery.voltageMv > 0 },
                cpuLoadPct = reading.cpu.loadPercent.takeIf { reading.activeMode != PrivilegeMode.STANDARD },
                gapBefore = previous != null && (markThermalGap || now - previous.timestampMs > 12_000L)
            ))
            markThermalGap = false
            _thermal.value = ThermalDiagState(
                samples = thermalHistory.toList(),
                throttle = when {
                    power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE -> ThrottleState.HEAVY
                    power.currentThermalStatus >= PowerManager.THERMAL_STATUS_LIGHT || reading.gpu.throttling -> ThrottleState.LIGHT
                    power.currentThermalStatus == PowerManager.THERMAL_STATUS_NONE -> ThrottleState.NONE
                    else -> ThrottleState.UNKNOWN
                },
                gpuCurMhz = reading.gpu.curMhz,
                gpuMaxMhz = reading.gpu.maxMhz,
                hotProcesses = reading.hotProcesses,
                privileged = reading.activeMode != PrivilegeMode.STANDARD
            )
        }
        AtlasLog.sample(selected.name, reading.activeMode.name, reading.tickDurationMs)
    }

    internal fun reportSnapshot(): DeviceSnapshot =
        snapshotFrom(live.value, hardware.value, publicIp.value, geo.value, preferred.value,
            activePrivilege.value, shizukuStatus.value, audit.value)

    private suspend fun attempt(operation: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            AtlasLog.failure(operation)
        }
    }

    private suspend fun Job?.joinIfPresent() {
        this?.join()
    }
}

internal fun snapshotFrom(
    live: LiveTelemetry = LiveTelemetry(),
    hardware: TelemetryCollector.StaticBundle? = null,
    publicIp: PublicIpInfo = PublicIpInfo(),
    geo: GeoLocationInfo = GeoLocationInfo(),
    preferred: PreferredPrivilege = PreferredPrivilege.AUTO,
    active: PrivilegeMode = PrivilegeMode.STANDARD,
    shizuku: ShizukuStatus = ShizukuStatus(),
    audit: List<AuditLogEntry> = emptyList()
): DeviceSnapshot {
    val dyn = live.readings
    return DeviceSnapshot(
        updatedAtMs = live.updatedAtMs,
        activePrivilege = active,
        preferredPrivilege = preferred,
        shizukuStatus = shizuku,
        lastTickMs = dyn?.tickDurationMs ?: 0f,
        cpu = dyn?.cpu ?: CpuInfo(),
        gpu = dyn?.gpu ?: GpuInfo(),
        memory = dyn?.memory ?: MemoryInfo(),
        thermals = dyn?.thermals.orEmpty(),
        storage = hardware?.storage ?: StorageInfo(),
        battery = dyn?.battery ?: BatteryInfo(),
        publicIp = publicIp,
        geo = geo,
        network = hardware?.network ?: NetworkInfo(),
        display = hardware?.display ?: DisplayInfo(),
        cameras = hardware?.cameras.orEmpty(),
        sensors = hardware?.sensors.orEmpty(),
        system = hardware?.system ?: SystemRootInfo(),
        appAuditLogs = audit,
        systemAppOps = hardware?.systemAppOps.orEmpty(),
        cpuLoadHistory = live.cpuHistory,
        skinTempHistory = live.skinHistory,
        battTempHistory = live.batteryHistory
    )
}
