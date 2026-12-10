package com.atlas.deviceinfo.data

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import com.atlas.deviceinfo.BuildConfig
import com.atlas.deviceinfo.model.DeviceSnapshot
import com.atlas.deviceinfo.ui.i18n.AtlasStrings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ReportExporter {

    fun toMarkdown(s: DeviceSnapshot, str: AtlasStrings, redact: Boolean = true): String {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            .format(Date(s.updatedAtMs.takeIf { it > 0 } ?: System.currentTimeMillis()))
        val q = s.publicIp.quality
        val ipv4 = if (redact) maskIp(s.publicIp.ipv4) else s.publicIp.ipv4
        val ipv6 = if (redact) maskIp(s.publicIp.ipv6) else s.publicIp.ipv6
        val coordinateFormat = if (redact) "%.2f, %.2f" else "%.6f, %.6f"
        return buildString {
            appendLine("# DeviceAtlas Report (${str.lang.nativeName})")
            appendLine("- Time: $ts")
            appendLine("- Device: ${s.system.brand} ${s.system.model} (${s.system.device})")
            appendLine("- OS: Android ${s.system.androidVersion} (API ${s.system.sdkInt}) / ${s.system.buildDisplay}")
            appendLine("- ${str.privilegeTitle}: ${s.activePrivilege.name} (${String.format(Locale.US, "%.1f ms", s.lastTickMs)})")
            appendLine()
            appendLine("## 1. ${str.tabCompute}")
            appendLine("- SoC: ${s.cpu.socModel} (${s.cpu.coreCount}${str.coresUnit}, ${String.format(Locale.US, "%.1f%%", s.cpu.loadPercent)})")
            appendLine("- GPU: ${s.gpu.renderer} (${s.gpu.curMhz}/${s.gpu.maxMhz} MHz)")
            appendLine("- ${str.physRam}: ${s.memory.usedMb}/${s.memory.totalMb} MB | ZRAM: ${s.memory.zramAlgo} ${String.format(Locale.US, "%.2fx", s.memory.zramRatio)}")
            if (s.thermals.isNotEmpty()) {
                appendLine("- ${str.thermalZonesTitle}: " + s.thermals.take(6).joinToString(" | ") {
                    "${str.thermalLabel(it.key, it.rawName)} ${String.format(Locale.US, "%.1f°C", it.tempC)}"
                })
            }
            appendLine()
            appendLine("## 2. ${str.tabStoragePower}")
            appendLine("- ${str.mainStorageLabel}: ${String.format(Locale.US, "%.1f / %.1f GB (%.1f GB %s)", s.storage.dataUsedGb, s.storage.dataTotalGb, s.storage.dataFreeGb, str.freeShort)}")
            appendLine("- ${str.batteryTitle}: ${s.battery.levelPct}% (${str.battStatus(s.battery.statusCode)}) | ${s.battery.currentMa} mA | ${String.format(Locale.US, "%.2f W", s.battery.powerWatt)} | ${String.format(Locale.US, "%.1f°C", s.battery.tempC)} | SOH=${s.battery.sohPct}%")
            appendLine()
            appendLine("## 3. ${str.tabNetGeo}")
            appendLine("- ${str.pubIpv4}: $ipv4 | IPv6: $ipv6 | ${str.ipTypeLabel}: ${str.ipTypeLabelText(s.publicIp.ipType)}")
            appendLine("- ${str.ipLocation}: ${s.publicIp.country} ${s.publicIp.region} ${s.publicIp.city} | ${s.publicIp.isp} (${s.publicIp.asn})")
            if (q.measured) {
                appendLine("- ${str.netQualityTitle}: ${q.grade} (${q.score}/100) | RTT=${q.rttAvgMs}ms | Jitter=${q.jitterMs}ms | DNS=${q.dnsMs}ms | Loss=${q.lossPct}%")
            }
            if (s.geo.lat != null && s.geo.lon != null) {
                appendLine("- GNSS: ${String.format(Locale.US, coordinateFormat, s.geo.lat, s.geo.lon)} (${s.geo.provider}, isMock=${s.geo.isMock})")
            }
            appendLine()
            appendLine("## 4. ${str.tabSystemHw}")
            val patches = "SELinux=${s.system.selinuxMode} | Patch=${s.system.realSecurityPatch}/${s.system.liveSecurityPatch}"
            val auditCount = "${str.auditTitle}: App=${s.appAuditLogs.size}"
            appendLine("- " + if (BuildConfig.PLAY_DISTRIBUTION) patches else "$patches | APatch=${s.system.apatchVersion}")
            appendLine("- " + if (BuildConfig.PLAY_DISTRIBUTION) auditCount else "$auditCount | AppOps=${s.systemAppOps.size}")
        }
    }

    fun copyToClipboard(context: Context, snapshot: DeviceSnapshot, str: AtlasStrings, redact: Boolean) {
        val clip = ClipData.newPlainText(str.shareTitle, toMarkdown(snapshot, str, redact))
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(context, str.copiedToast, Toast.LENGTH_SHORT).show()
        }
    }

    fun share(context: Context, snapshot: DeviceSnapshot, str: AtlasStrings, redact: Boolean) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, str.shareTitle)
            putExtra(Intent.EXTRA_TEXT, toMarkdown(snapshot, str, redact))
        }
        context.startActivity(Intent.createChooser(intent, str.shareTitle))
    }

    private fun maskIp(ip: String): String = when (ip.trim()) {
        "", "-", "..." -> ip
        else -> "****"
    }
}
