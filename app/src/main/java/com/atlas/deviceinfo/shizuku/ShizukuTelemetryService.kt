package com.atlas.deviceinfo.shizuku

import android.os.Process
import androidx.annotation.Keep
import com.atlas.deviceinfo.IShizukuTelemetryService
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/**
 * Runs inside Shizuku's privileged process (uid 2000 shell or uid 0 root).
 * Reads /proc and /sys in-process over Binder with zero fork overhead (<2ms).
 */
@Keep
class ShizukuTelemetryService : IShizukuTelemetryService.Stub() {

    private var cachedThermalZones: List<Pair<String, String>>? = null

    private val commandWatchdog = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "Atlas-ShizukuWatchdog").apply { isDaemon = true }
    }

    override fun destroy() {
        runCatching { commandWatchdog.shutdownNow() }
        exitProcess(0)
    }

    override fun getUid(): Int = Process.myUid()

    override fun readFastDynamic(includeTopProcs: Boolean): String {
        val sb = StringBuilder(2048)

        sb.append("===SECTION:CPU_STAT===\n")
        readFirstLine("/proc/stat")?.let { sb.append(it).append('\n') }

        sb.append("===SECTION:CPU_FREQ===\n")
        for (i in 0 until 12) {
            val base = "/sys/devices/system/cpu/cpu$i/cpufreq"
            if (!File(base).exists()) {
                if (i >= 4) break else continue
            }
            val cur = readFirstLine("$base/scaling_cur_freq") ?: "0"
            val min = readFirstLine("$base/cpuinfo_min_freq") ?: "0"
            val max = readFirstLine("$base/cpuinfo_max_freq") ?: "0"
            val gov = readFirstLine("$base/scaling_governor") ?: "-"
            sb.append(i).append('|').append(cur).append('|').append(min)
                .append('|').append(max).append('|').append(gov).append('\n')
        }

        sb.append("===SECTION:GPU===\n")
        sb.append("gpuclk=").append(readFirstLine("/sys/class/kgsl/kgsl-3d0/gpuclk") ?: "0").append('\n')
        sb.append("max_gpuclk=").append(readFirstLine("/sys/class/kgsl/kgsl-3d0/max_gpuclk") ?: "0").append('\n')
        sb.append("min_pwrlevel=").append(readFirstLine("/sys/class/kgsl/kgsl-3d0/min_pwrlevel") ?: "-").append('\n')
        sb.append("max_pwrlevel=").append(readFirstLine("/sys/class/kgsl/kgsl-3d0/max_pwrlevel") ?: "-").append('\n')
        sb.append("throttling=").append(readFirstLine("/sys/class/kgsl/kgsl-3d0/throttling") ?: "0").append('\n')

        sb.append("===SECTION:MEMINFO===\n")
        try {
            File("/proc/meminfo").bufferedReader().useLines { lines ->
                lines.forEach { l ->
                    if (l.startsWith("MemTotal:") || l.startsWith("MemAvailable:") ||
                        l.startsWith("Cached:") || l.startsWith("SwapTotal:") || l.startsWith("SwapFree:")
                    ) {
                        sb.append(l).append('\n')
                    }
                }
            }
        } catch (_: Exception) {
        }

        sb.append("===SECTION:ZRAM===\n")
        sb.append("disksize=").append(readFirstLine("/sys/block/zram0/disksize") ?: "0").append('\n')
        sb.append("mm_stat=").append(readFirstLine("/sys/block/zram0/mm_stat") ?: "").append('\n')
        sb.append("comp_algorithm=").append(readFirstLine("/sys/block/zram0/comp_algorithm") ?: "-").append('\n')
        sb.append("swappiness=").append(readFirstLine("/proc/sys/vm/swappiness") ?: "-1").append('\n')
        sb.append("vfs_cache_pressure=").append(readFirstLine("/proc/sys/vm/vfs_cache_pressure") ?: "-1").append('\n')

        sb.append("===SECTION:THERMAL===\n")
        val zones = cachedThermalZones ?: discoverThermalZones().also { cachedThermalZones = it }
        for ((type, tempPath) in zones) {
            val v = readFirstLine(tempPath)
            if (!v.isNullOrBlank()) {
                sb.append(type).append('|').append(v).append('\n')
            }
        }

        sb.append("===SECTION:BATTERY===\n")
        sb.append("current_now=").append(readFirstLine("/sys/class/power_supply/battery/current_now") ?: "").append('\n')
        sb.append("voltage_now=").append(readFirstLine("/sys/class/power_supply/battery/voltage_now") ?: "").append('\n')
        sb.append("temp=").append(readFirstLine("/sys/class/power_supply/battery/temp") ?: "").append('\n')
        sb.append("status=").append(readFirstLine("/sys/class/power_supply/battery/status") ?: "").append('\n')
        sb.append("cycle_count=").append(readFirstLine("/sys/class/power_supply/battery/cycle_count") ?: "-1").append('\n')
        sb.append("battery_soh=").append(readFirstLine("/sys/class/oplus_chg/battery/battery_soh") ?: "-1").append('\n')
        sb.append("battery_fcc=").append(readFirstLine("/sys/class/oplus_chg/battery/battery_fcc") ?: "-1").append('\n')
        sb.append("mmi_charging_enable=").append(readFirstLine("/sys/class/oplus_chg/battery/mmi_charging_enable") ?: "-").append('\n')

        if (includeTopProcs) {
            sb.append("===SECTION:TOP_PROCS===\n")
            sb.append(exec("ps -Ao pid,rss,pcpu,name 2>/dev/null"))
            sb.append('\n')
        }
        return sb.toString()
    }

    override fun exec(script: String): String {
        val process = try {
            ProcessBuilder("sh", "-c", script).redirectErrorStream(true).start()
        } catch (_: java.io.IOException) {
            return ""
        }
        val timedOut = AtomicBoolean(false)
        val kill = commandWatchdog.schedule({
            timedOut.set(true)
            process.destroyForcibly()
        }, 2_500, TimeUnit.MILLISECONDS)
        return try {
            process.outputStream.close()
            val output = StringBuilder()
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                val buffer = CharArray(4096)
                while (true) {
                    val size = reader.read(buffer)
                    if (size < 0) break
                    if (output.length + size > 262_144) return ""
                    output.append(buffer, 0, size)
                }
            }
            val exited = process.waitFor(100, TimeUnit.MILLISECONDS)
            if (timedOut.get() || !exited) {
                ""
            } else if (process.exitValue() == 0 || output.isNotEmpty()) {
                // 多段静态脚本末尾 grep 无匹配时可能返回退出码 1，只要未超时且有有效输出即保留
                output.toString()
            } else {
                ""
            }
        } catch (_: Exception) {
            ""
        } finally {
            kill.cancel(false)
            process.destroyForcibly()
        }
    }

    private fun discoverThermalZones(): List<Pair<String, String>> {
        val dir = File("/sys/class/thermal")
        val list = mutableListOf<Pair<String, String>>()
        val files = dir.listFiles { _, name -> name.startsWith("thermal_zone") } ?: return emptyList()
        for (z in files) {
            val tp = readFirstLine("${z.absolutePath}/type") ?: continue
            val wanted = tp == "skin-msm-therm" || tp == "battery" ||
                tp == "cpu-0-0-0" || tp == "cpu-1-0-0" || tp == "cpu-1-3-0" ||
                tp == "cpuss-0" || tp == "gpuss-0" || tp == "ddr" ||
                tp.startsWith("ufs") || tp == "wlan" || tp.startsWith("modem")
            if (wanted) {
                list += tp to "${z.absolutePath}/temp"
            }
        }
        return list
    }

    private fun readFirstLine(path: String): String? = try {
        val f = File(path)
        if (!f.canRead()) null else f.bufferedReader().use { it.readLine()?.trim() }
    } catch (_: Exception) {
        null
    }
}
