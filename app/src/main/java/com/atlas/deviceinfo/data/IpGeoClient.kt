package com.atlas.deviceinfo.data

import android.os.SystemClock
import com.atlas.deviceinfo.BuildConfig
import com.atlas.deviceinfo.model.IpTypeClass
import com.atlas.deviceinfo.model.NetworkQualityInfo
import com.atlas.deviceinfo.model.PublicIpInfo
import com.atlas.deviceinfo.ui.i18n.AppLang
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object IpGeoClient {

    suspend fun fetchPublicIp(lang: AppLang = AppLang.EN): PublicIpInfo = withContext(Dispatchers.IO) {
        val qualityDeferred = async { measureNetworkQuality() }
        val ipv6Deferred = async {
            fetchText("https://api6.ipify.org", 2500)?.trim()?.takeIf { it.contains(":") } ?: "-"
        }

        val apiLang = when (lang) {
            AppLang.ZH_CN, AppLang.ZH_TW -> "zh-CN"
            AppLang.JA -> "ja"
            AppLang.ES -> "es"
            AppLang.KO, AppLang.EN -> "en"
        }

        val baseInfo = probeProviders(apiLang)
        val ipv6 = ipv6Deferred.await()
        val quality = qualityDeferred.await()

        val deviceTz = TimeZone.getDefault().id
        val tzMatch = if (baseInfo.timezone.isNotBlank() && baseInfo.timezone != "-") {
            baseInfo.timezone.equals(deviceTz, ignoreCase = true)
        } else null

        baseInfo.copy(
            ipv6 = ipv6,
            dualStack = ipv6 != "-",
            tzMatchesDevice = tzMatch,
            ipType = classifyIpType(baseInfo.isp, baseInfo.org, baseInfo.asn),
            quality = quality
        )
    }

    private suspend fun probeProviders(apiLang: String): PublicIpInfo {
        // Primary: ipwho.is (HTTPS, localized, ASN + ISP + Org + Timezone)
        try {
            val raw = fetchText("https://ipwho.is/?lang=$apiLang", 5000)
            if (!raw.isNullOrBlank()) {
                val j = JSONObject(raw)
                if (j.optBoolean("success", false)) {
                    val conn = j.optJSONObject("connection")
                    val tz = j.optJSONObject("timezone")
                    val isp = conn?.optString("isp", "-")?.ifBlank { "-" } ?: "-"
                    val org = conn?.optString("org", "-")?.ifBlank { isp } ?: isp
                    return PublicIpInfo(
                        ipv4 = j.optString("ip", "-"),
                        country = j.optString("country", "-"),
                        countryCode = j.optString("country_code", ""),
                        region = j.optString("region", "-"),
                        city = j.optString("city", "-"),
                        isp = isp,
                        org = org,
                        asn = conn?.let { "AS${it.optInt("asn", 0)}" }?.takeIf { it != "AS0" } ?: "-",
                        timezone = tz?.optString("id", "-") ?: "-",
                        lat = j.optDouble("latitude").takeIf { !it.isNaN() },
                        lon = j.optDouble("longitude").takeIf { !it.isNaN() },
                        providerSource = "ipwho.is"
                    )
                }
            }
        } catch (_: Exception) {
        }

        // Fallback 1: ipinfo.io
        try {
            val raw = fetchText("https://ipinfo.io/json", 5000)
            if (!raw.isNullOrBlank()) {
                val j = JSONObject(raw)
                val ip = j.optString("ip", "")
                if (ip.isNotBlank()) {
                    val orgFull = j.optString("org", "-")
                    val asn = orgFull.substringBefore(" ", "").takeIf { it.startsWith("AS") } ?: "-"
                    val isp = orgFull.substringAfter(" ", orgFull)
                    val loc = j.optString("loc", "").split(",")
                    return PublicIpInfo(
                        ipv4 = ip,
                        country = j.optString("country", "-"),
                        countryCode = j.optString("country", ""),
                        region = j.optString("region", "-"),
                        city = j.optString("city", "-"),
                        isp = isp,
                        org = isp,
                        asn = asn,
                        timezone = j.optString("timezone", "-"),
                        lat = loc.getOrNull(0)?.toDoubleOrNull(),
                        lon = loc.getOrNull(1)?.toDoubleOrNull(),
                        providerSource = "ipinfo.io"
                    )
                }
            }
        } catch (_: Exception) {
        }

        // Fallback 2: api.ip.sb
        try {
            val raw = fetchText("https://api.ip.sb/geoip", 5000)
            if (!raw.isNullOrBlank()) {
                val j = JSONObject(raw)
                val ip = j.optString("ip", "")
                if (ip.isNotBlank()) {
                    val isp = j.optString("isp", j.optString("organization", "-"))
                    val org = j.optString("organization", isp)
                    return PublicIpInfo(
                        ipv4 = ip,
                        country = j.optString("country", "-"),
                        countryCode = j.optString("country_code", ""),
                        region = j.optString("region", "-"),
                        city = j.optString("city", "-"),
                        isp = isp,
                        org = org,
                        asn = j.optInt("asn", 0).takeIf { it > 0 }?.let { "AS$it" } ?: "-",
                        timezone = j.optString("timezone", "-"),
                        lat = j.optDouble("latitude").takeIf { !it.isNaN() },
                        lon = j.optDouble("longitude").takeIf { !it.isNaN() },
                        providerSource = "ip.sb"
                    )
                }
            }
        } catch (_: Exception) {
        }

        return PublicIpInfo(ipv4 = "-", error = "offline")
    }

    /**
     * Real network quality benchmark:
     * 1. DNS resolution timing (ms)
     * 2. 4x TCP/443 handshake RTT samples -> min / avg / max / jitter / packet loss %
     * 3. Weighted score (0..100) + grade (S / A / B / C / D)
     */
    suspend fun measureNetworkQuality(): NetworkQualityInfo = withContext(Dispatchers.IO) {
        var dnsMs = -1
        var probeIp = "1.1.1.1"
        try {
            val t0 = SystemClock.elapsedRealtime()
            val addrs = InetAddress.getAllByName("www.gstatic.com")
            dnsMs = (SystemClock.elapsedRealtime() - t0).toInt().coerceAtLeast(1)
            addrs.firstOrNull()?.hostAddress?.let { probeIp = it }
        } catch (_: Exception) {
        }

        val samples = mutableListOf<Int>()
        val targets = listOf(probeIp, "1.1.1.1", probeIp, "1.1.1.1")
        for (host in targets) {
            ensureActive()
            val rtt = tcpConnectMs(host, 443, 2200)
            if (rtt >= 0) samples += rtt
        }

        if (samples.isEmpty()) {
            return@withContext NetworkQualityInfo(
                measured = true,
                dnsMs = dnsMs,
                lossPct = 100,
                score = 0,
                grade = "D"
            )
        }

        val avg = samples.average().roundToInt()
        val min = samples.min()
        val max = samples.max()
        val jitter = if (samples.size >= 2) {
            samples.zipWithNext { a, b -> abs(a - b) }.average().roundToInt()
        } else 0
        val lossPct = (((targets.size - samples.size) * 100f) / targets.size).roundToInt()

        // Composite quality score out of 100
        val rttPenalty = when {
            avg <= 35 -> 0
            avg <= 80 -> ((avg - 35) * 0.25f).roundToInt()
            avg <= 180 -> 12 + ((avg - 80) * 0.28f).roundToInt()
            else -> 40 + ((avg - 180) * 0.15f).roundToInt().coerceAtMost(35)
        }
        val jitterPenalty = (jitter * 0.45f).roundToInt().coerceAtMost(20)
        val lossPenalty = (lossPct * 0.7f).roundToInt().coerceAtMost(45)
        val dnsPenalty = if (dnsMs > 120) ((dnsMs - 120) / 15).coerceAtMost(10) else 0
        val score = (100 - rttPenalty - jitterPenalty - lossPenalty - dnsPenalty).coerceIn(0, 100)
        val grade = when {
            score >= 90 -> "S"
            score >= 76 -> "A"
            score >= 58 -> "B"
            score >= 38 -> "C"
            else -> "D"
        }

        NetworkQualityInfo(
            measured = true,
            dnsMs = dnsMs,
            rttAvgMs = avg,
            rttMinMs = min,
            rttMaxMs = max,
            jitterMs = jitter,
            lossPct = lossPct,
            score = score,
            grade = grade
        )
    }

    private fun tcpConnectMs(host: String, port: Int, timeoutMs: Int): Int {
        val sock = Socket()
        return try {
            val t0 = SystemClock.elapsedRealtime()
            sock.connect(InetSocketAddress(host, port), timeoutMs)
            (SystemClock.elapsedRealtime() - t0).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            -1
        } finally {
            runCatching { sock.close() }
        }
    }

    private fun classifyIpType(isp: String, org: String, asn: String): IpTypeClass {
        val s = "$isp $org $asn".lowercase()
        if (s.isBlank() || s.trim() == "- - -") return IpTypeClass.UNKNOWN

        val dcKeywords = listOf(
            "amazon", "aws", "google cloud", "google llc", "cloudflare", "digitalocean", "vultr",
            "choopa", "linode", "akamai", "hetzner", "ovh", "oracle", "microsoft", "azure",
            "alibaba", "aliyun", "tencent", "huawei cloud", "m247", "datacamp", "leaseweb",
            "cdn77", "zenlayer", "dmit", "bandwagon", "it7", "racknerd", "quadranet", "cogent",
            "hosting", "datacenter", "data center", "cloud", "server", "vps", "proxy", "vpn",
            "fastly", "scaleway", "contabo", "kamatera", "gcore", "xtom", "sharktech"
        )
        if (dcKeywords.any { s.contains(it) }) return IpTypeClass.DATACENTER

        val eduKeywords = listOf("university", "college", "institute", "academy", "education", "cernet", "edu")
        if (eduKeywords.any { s.contains(it) }) return IpTypeClass.EDUCATION

        val mobileKeywords = listOf(
            "mobile", "cellular", "wireless", "vodafone", "t-mobile", "three", "o2", "verizon wireless",
            "docomo", "kddi", "softbank", "china mobile", "cmnet", "globe telecom", "smart communications",
            "singtel mobile", "starhub mobile", "telstra mobile"
        )
        if (mobileKeywords.any { s.contains(it) }) return IpTypeClass.MOBILE

        val resKeywords = listOf(
            "telecom", "unicom", "broadband", "fiber", "fibre", "cable", "comcast", "xfinity",
            "charter", "spectrum", "at&t", "verizon", "bt ", "virgin media", "sky uk", "deutsche telekom",
            "orange", "ntt", "kt corporation", "sk broadband", "lg uplus", "chunghwa", "hinet",
            "pccw", "hkbn", "singtel", "pldt", "converge", "rogers", "bell canada", "telus", "optus"
        )
        if (resKeywords.any { s.contains(it) }) return IpTypeClass.RESIDENTIAL

        return IpTypeClass.RESIDENTIAL
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    private suspend fun fetchText(urlStr: String, timeoutMs: Int): String? {
        currentCoroutineContext().ensureActive()
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                requestMethod = "GET"
                if (BuildConfig.PLAY_DISTRIBUTION) instanceFollowRedirects = false
                setRequestProperty("User-Agent", "DeviceAtlas/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else null
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
