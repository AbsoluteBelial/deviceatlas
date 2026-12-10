package com.atlas.deviceinfo.data

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.SystemClock
import com.atlas.deviceinfo.BuildConfig
import com.atlas.deviceinfo.IShizukuTelemetryService
import com.atlas.deviceinfo.model.AuditLogEntry
import com.atlas.deviceinfo.model.PreferredPrivilege
import com.atlas.deviceinfo.model.PrivilegeMode
import com.atlas.deviceinfo.model.ShizukuStatus
import com.atlas.deviceinfo.shizuku.ShizukuTelemetryService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import rikka.shizuku.Shizuku
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unified high-speed privilege engine:
 * 1. Persistent Resident Root Shell (single su pipe, sentinel-framed, ~4ms/tick, zero fork overhead)
 * 2. Shizuku Binder UserService (in-process sysfs/proc reads over Binder, ~1-2ms/tick)
 * 3. Standard Android API fallback
 * Also records an immutable ring-buffer audit trail of every sensitive/privileged call.
 */
object PrivilegeEngine {

    private const val SHIZUKU_REQ_CODE = 10411
    private const val MAX_AUDIT_ENTRIES = 80

    private val auditLock = Any()
    private val auditRing = ArrayDeque<AuditLogEntry>(MAX_AUDIT_ENTRIES)
    private val _auditLogs = MutableStateFlow<List<AuditLogEntry>>(emptyList())
    val auditLogs: StateFlow<List<AuditLogEntry>> = _auditLogs.asStateFlow()

    private val _shizukuStatus = MutableStateFlow(ShizukuStatus())
    val shizukuStatus: StateFlow<ShizukuStatus> = _shizukuStatus.asStateFlow()

    @Volatile
    private var preferredMode: PreferredPrivilege = PreferredPrivilege.AUTO

    @Volatile
    private var retryRootAt = 0L

    @Volatile
    private var rootAvailable = false

    @Volatile
    private var shizukuService: IShizukuTelemetryService? = null

    @Volatile
    private var shizukuListenersRegistered = false

    private val rootCalls = BoundedCall("Atlas-Root")
    private val shizukuCalls = BoundedCall("Atlas-Shizuku")
    private val shizukuControl = BoundedCall("Atlas-ShizukuControl")
    private val restartShizukuService = AtomicBoolean(false)
    private val rootProcess = AtomicReference<Process?>()
    private val rootCleanup = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Atlas-RootCleanup").apply { isDaemon = true }
    }
    private var nextBindAt = 0L
    private data class RootSession(val process: Process, val writer: BufferedWriter)
    @Volatile private var rootSession: RootSession? = null
    private const val CALL_TIMEOUT_MS = 3_000L
    private const val RETRY_DELAY_MS = 30_000L
    private const val MAX_RESPONSE_BYTES = 262_144
    private val cmdSeq = AtomicInteger(0)

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, ShizukuTelemetryService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("shizuku_telemetry")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val svc = IShizukuTelemetryService.Stub.asInterface(service)
            shizukuService = svc
            updateShizukuState(bound = svc != null, uid = -1)
            logAudit("SHIZUKU", "IPC", "Bind ShizukuTelemetryService", 0L, "OK")
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shizukuService = null
            updateShizukuState(bound = false, uid = -1)
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshShizukuState()
        if (hasShizukuPermission()) {
            bindShizukuService()
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        shizukuService = null
        updateShizukuState(binderAlive = false, perm = false, bound = false, uid = -1)
    }

    private val permResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == SHIZUKU_REQ_CODE) {
            val granted = grantResult == PackageManager.PERMISSION_GRANTED
            logAudit("SHIZUKU", "PERM", "Shizuku permission result", 0L, if (granted) "OK" else "DENIED")
            refreshShizukuState()
            if (granted) bindShizukuService()
        }
    }

    fun initShizuku() {
        if (shizukuListenersRegistered) return
        shizukuListenersRegistered = true
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permResultListener)
            refreshShizukuState()
            if (hasShizukuPermission()) bindShizukuService()
        }
    }

    fun setPreferredMode(mode: PreferredPrivilege) {
        if (preferredMode != mode) retryRootAt = 0L
        preferredMode = mode
        if (mode == PreferredPrivilege.STANDARD || mode == PreferredPrivilege.SHIZUKU) resetRoot()
        logAudit("API", "MODE", "Switch privilege preference -> ${mode.key}", 0L, "OK")
    }

    fun getPreferredMode(): PreferredPrivilege = preferredMode

    fun requestShizukuPermission(): Boolean {
        return runCatching {
            if (!Shizuku.pingBinder()) {
                logAudit("SHIZUKU", "PERM", "Shizuku binder offline", 0L, "DENIED")
                refreshShizukuState()
                return false
            }
            if (hasShizukuPermission()) {
                bindShizukuService()
                return true
            }
            Shizuku.requestPermission(SHIZUKU_REQ_CODE)
            logAudit("SHIZUKU", "PERM", "Requested Shizuku runtime grant", 0L, "OK")
            true
        }.getOrDefault(false)
    }

    private fun hasShizukuPermission(): Boolean = runCatching {
        Shizuku.pingBinder() && !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    private fun bindShizukuService() {
        if (shizukuService != null) return
        val now = SystemClock.elapsedRealtime()
        if (now < nextBindAt) return
        nextBindAt = now + 5_000L
        runCatching {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
        }
    }

    fun refreshShizukuState() {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val perm = if (alive) hasShizukuPermission() else false
        val svc = shizukuService
        val bound = alive && perm && svc != null
        val uid = if (bound) _shizukuStatus.value.serviceUid else -1
        updateShizukuState(binderAlive = alive, perm = perm, bound = bound, uid = uid)
    }

    private fun updateShizukuState(
        binderAlive: Boolean = _shizukuStatus.value.binderAlive,
        perm: Boolean = _shizukuStatus.value.permissionGranted,
        bound: Boolean = _shizukuStatus.value.serviceBound,
        uid: Int = _shizukuStatus.value.serviceUid
    ) {
        _shizukuStatus.value = ShizukuStatus(binderAlive, perm, bound, uid)
    }

    fun shouldProbeRoot(): Boolean =
        (preferredMode == PreferredPrivilege.ROOT || preferredMode == PreferredPrivilege.AUTO) &&
            !rootAvailable && SystemClock.elapsedRealtime() >= retryRootAt

    suspend fun probeRoot(force: Boolean = false): Boolean {
        if (preferredMode != PreferredPrivilege.ROOT && preferredMode != PreferredPrivilege.AUTO) return false
        if (force) {
            resetRoot()
            retryRootAt = 0L
        }
        val now = SystemClock.elapsedRealtime()
        if (rootAvailable || now < retryRootAt) return false
        retryRootAt = now + RETRY_DELAY_MS
        val ready = try {
            rootCalls.run(CALL_TIMEOUT_MS, ::resetRoot) { openRootSession() != null } == true
        } catch (cancelled: CancellationException) {
            retryRootAt = 0L
            throw cancelled
        }
        rootAvailable = ready
        if (!ready) resetRoot()
        logAudit("ROOT", "SHELL", "Root availability", SystemClock.elapsedRealtime() - now, if (ready) "OK" else "UNAVAILABLE")
        return ready
    }

    private fun activeMode(): PrivilegeMode {
        val shizukuReady = shizukuService != null && _shizukuStatus.value.permissionGranted
        return when (preferredMode) {
            PreferredPrivilege.STANDARD -> PrivilegeMode.STANDARD
            PreferredPrivilege.SHIZUKU -> if (shizukuReady) PrivilegeMode.SHIZUKU else PrivilegeMode.STANDARD
            PreferredPrivilege.ROOT -> if (rootAvailable) PrivilegeMode.ROOT else PrivilegeMode.STANDARD
            PreferredPrivilege.AUTO -> when {
                rootAvailable -> PrivilegeMode.ROOT
                shizukuReady -> PrivilegeMode.SHIZUKU
                else -> PrivilegeMode.STANDARD
            }
        }
    }

    suspend fun runFastDynamic(rootScript: String, includeTopProcs: Boolean): Pair<PrivilegeMode, String> =
        read(rootScript) { it.readFastDynamic(includeTopProcs) }

    suspend fun runPrivilegedScript(script: String, auditTag: String): Pair<PrivilegeMode, String> {
        val start = SystemClock.elapsedRealtime()
        val result = read(script) { it.exec(script) }
        val status = if (result.first == PrivilegeMode.STANDARD) "UNAVAILABLE" else "OK"
        logAudit(result.first.name, "SHELL", auditTag, SystemClock.elapsedRealtime() - start, status)
        return result
    }

    private suspend fun read(
        rootScript: String,
        shizukuRead: (IShizukuTelemetryService) -> String
    ): Pair<PrivilegeMode, String> {
        val attempted = activeMode()
        val output = when (attempted) {
            PrivilegeMode.ROOT -> rootCalls.run(CALL_TIMEOUT_MS, ::resetRoot) {
                val session = rootSession?.takeIf { it.process.isAlive && rootProcess.get() === it.process }
                session?.let { exchange(it, rootScript) }
            }?.also { if (it.isBlank()) resetRoot() }
            PrivilegeMode.SHIZUKU -> readShizuku(shizukuRead)
            PrivilegeMode.STANDARD -> return attempted to ""
        }
        if (!output.isNullOrBlank()) return attempted to output

        AtlasLog.failure(attempted.name)
        if (attempted == PrivilegeMode.ROOT) {
            resetRoot()
            // Retry from the foreground control path on the following sample.
            retryRootAt = 0L
            if (preferredMode == PreferredPrivilege.AUTO) {
                readShizuku(shizukuRead)?.takeIf { it.isNotBlank() }?.let { return PrivilegeMode.SHIZUKU to it }
            }
        }
        return PrivilegeMode.STANDARD to ""
    }

    private suspend fun readShizuku(read: (IShizukuTelemetryService) -> String): String? {
        val service = shizukuService ?: return null
        val data = shizukuCalls.run(CALL_TIMEOUT_MS) {
            val output = read(service)
            if (_shizukuStatus.value.serviceUid < 0 && shizukuService === service) {
                val uid = service.uid
                _shizukuStatus.update { if (it.serviceBound && shizukuService === service) it.copy(serviceUid = uid) else it }
            }
            output
        }
        if (data.isNullOrBlank() && shizukuService === service) {
            restartShizukuService.set(true)
            shizukuService = null
            updateShizukuState(bound = false, uid = -1)
            logAudit("SHIZUKU", "IPC", "Telemetry service did not respond", CALL_TIMEOUT_MS, "ERR")
        }
        return data
    }

    suspend fun restoreShizuku() {
        if (preferredMode != PreferredPrivilege.AUTO && preferredMode != PreferredPrivilege.SHIZUKU) return
        if (shizukuService != null || !_shizukuStatus.value.permissionGranted) return
        if (restartShizukuService.get()) {
            val removed = shizukuControl.run(CALL_TIMEOUT_MS) {
                Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
                true
            } == true
            if (!removed) return
            restartShizukuService.set(false)
            nextBindAt = 0L
        }
        bindShizukuService()
    }

    fun logAudit(
        channel: String,
        category: String,
        summary: String,
        durationMs: Long,
        status: String
    ) {
        val entry = AuditLogEntry(System.currentTimeMillis(), channel, category, summary, durationMs, status)
        synchronized(auditLock) {
            if (auditRing.size == MAX_AUDIT_ENTRIES) auditRing.removeLast()
            auditRing.addFirst(entry)
            _auditLogs.value = auditRing.toList()
        }
    }

    private fun openRootSession(): RootSession? {
        resetRoot()
        if (Thread.currentThread().isInterrupted) return null
        val process = ProcessBuilder("su").redirectErrorStream(true).start()
        rootProcess.set(process)
        if (Thread.currentThread().isInterrupted) {
            resetRoot()
            return null
        }
        val session = RootSession(process, BufferedWriter(OutputStreamWriter(process.outputStream)))
        val uid = exchange(session, "id -u")?.lineSequence()?.any { it.trim() == "0" } == true
        if (!uid || !process.isAlive) {
            resetRoot()
            return null
        }
        rootSession = session
        return session
    }

    private fun exchange(session: RootSession, script: String): String? {
        val marker = "__ATLAS_END_${cmdSeq.incrementAndGet()}__"
        session.writer.write(script)
        session.writer.write("\nprintf '\\n%s\\n' '$marker'\n")
        session.writer.flush()
        val delimiter = "\n$marker\n".encodeToByteArray()
        val input = session.process.inputStream
        val buffer = ByteArray(4096)
        val output = ByteArrayOutputStream(2048)
        var matched = 0
        while (!Thread.currentThread().isInterrupted) {
            val available = input.available()
            if (available == 0) {
                if (!session.process.isAlive) return null
                Thread.sleep(5)
                continue
            }
            val count = input.read(buffer, 0, available.coerceAtMost(buffer.size))
            if (count < 0 || output.size() + count > MAX_RESPONSE_BYTES) return null
            for (index in 0 until count) {
                val byte = buffer[index]
                matched = when {
                    byte == delimiter[matched] -> matched + 1
                    byte == delimiter[0] -> 1
                    else -> 0
                }
                if (matched == delimiter.size) {
                    output.write(buffer, 0, index + 1)
                    val bytes = output.toByteArray()
                    return bytes.decodeToString(endIndex = bytes.size - delimiter.size)
                }
            }
            output.write(buffer, 0, count)
        }
        return null
    }

    private fun resetRoot() {
        rootAvailable = false
        rootSession = null
        val process = rootProcess.getAndSet(null)
        if (process != null) rootCleanup.execute { runCatching { process.destroyForcibly() } }
    }
}
