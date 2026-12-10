package com.atlas.deviceinfo.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.atlas.deviceinfo.BuildConfig
import com.atlas.deviceinfo.data.IpGeoClient
import com.atlas.deviceinfo.model.DeviceSnapshot
import com.atlas.deviceinfo.model.IpTypeClass
import com.atlas.deviceinfo.ui.components.GeoProjectionCanvas
import com.atlas.deviceinfo.ui.components.CollectionFailure
import com.atlas.deviceinfo.ui.components.CollectionFailureView
import com.atlas.deviceinfo.ui.components.KeyValueRow
import com.atlas.deviceinfo.ui.components.PermissionState
import com.atlas.deviceinfo.ui.components.PermissionStateView
import com.atlas.deviceinfo.ui.components.QualityMetricStrip
import com.atlas.deviceinfo.ui.components.SectionCard
import com.atlas.deviceinfo.ui.components.StatusPill
import com.atlas.deviceinfo.ui.i18n.LocalStrings
import com.atlas.deviceinfo.ui.i18n.ux
import com.atlas.deviceinfo.ui.theme.AtlasAmber
import com.atlas.deviceinfo.ui.theme.AtlasCoral
import com.atlas.deviceinfo.ui.theme.AtlasEmerald
import java.util.Locale

@Composable
internal fun NetGeoScreen(
    s: DeviceSnapshot,
    locationState: PermissionState?,
    onLocationAction: () -> Unit,
    onRefreshIp: () -> Unit,
    onRefreshGeo: () -> Unit,
    checkingIp: Boolean
) {
    val str = LocalStrings.current
    val context = LocalContext.current
    var showNetworkDisclosure by rememberSaveable { mutableStateOf(false) }
    val requestNetworkTest: () -> Unit = {
        if (BuildConfig.PLAY_DISTRIBUTION) showNetworkDisclosure = true else onRefreshIp()
    }
    if (showNetworkDisclosure) {
        AlertDialog(
            onDismissRequest = { showNetworkDisclosure = false },
            title = { Text(str.netQualityTitle) },
            text = { Text(str.lang.networkProbeDisclosure) },
            confirmButton = {
                TextButton(onClick = {
                    showNetworkDisclosure = false
                    onRefreshIp()
                }) { Text(str.lang.startNetworkTestLabel) }
            },
            dismissButton = {
                TextButton(onClick = { showNetworkDisclosure = false }) { Text(str.ux.close) }
            }
        )
    }
    val distKm = if (s.geo.lat != null && s.geo.lon != null && s.publicIp.lat != null && s.publicIp.lon != null) {
        IpGeoClient.haversineKm(s.geo.lat, s.geo.lon, s.publicIp.lat, s.publicIp.lon)
    } else null
    val ipTypeColor = when (s.publicIp.ipType) {
        IpTypeClass.RESIDENTIAL, IpTypeClass.MOBILE -> AtlasEmerald
        IpTypeClass.DATACENTER -> AtlasAmber
        else -> MaterialTheme.colorScheme.primary
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (locationState != null) {
            item { PermissionStateView(locationState, onLocationAction) }
        }
        if (s.publicIp.error != null) {
            item {
                val cause = if (s.publicIp.error == "offline") CollectionFailure.OFFLINE else CollectionFailure.UNKNOWN
                CollectionFailureView(cause, checkingIp, requestNetworkTest)
            }
        }

        // Network Type & Quality Intelligence Card
        item {
            SectionCard(
                title = str.netQualityTitle,
                subtitle = str.netQualitySub,
                icon = Icons.Rounded.NetworkCheck,
                heroAccent = true,
                trailing = {
                    val label = if (BuildConfig.PLAY_DISTRIBUTION && !s.publicIp.quality.measured) {
                        str.lang.startNetworkTestLabel
                    } else str.retestIp
                    TextButton(onClick = requestNetworkTest, enabled = !checkingIp) { Text(label) }
                }
            ) {
                QualityMetricStrip(quality = s.publicIp.quality)
                Spacer(Modifier.height(10.dp))
                KeyValueRow(str.ipTypeLabel, str.ipTypeLabelText(s.publicIp.ipType), ipTypeColor, monospace = false)
                KeyValueRow(
                    str.ipStackLabel,
                    if (s.publicIp.dualStack) str.dualStackText else str.ipv4OnlyText,
                    if (s.publicIp.dualStack) AtlasEmerald else MaterialTheme.colorScheme.onSurface,
                    monospace = false
                )
                if (s.publicIp.tzMatchesDevice != null) {
                    KeyValueRow(
                        str.tzConsistencyLabel,
                        if (s.publicIp.tzMatchesDevice) str.tzMatched else str.tzMismatch,
                        if (s.publicIp.tzMatchesDevice) AtlasEmerald else AtlasAmber,
                        monospace = false
                    )
                }
                if (s.network.downCapMbps > 0) {
                    KeyValueRow(str.linkCapLabel, "${s.network.downCapMbps} / ${s.network.upCapMbps} Mbps")
                }
                if (s.network.wifiRssiDbm != 0) {
                    val grade = str.signalGrade(s.network.wifiRssiDbm)
                    KeyValueRow(
                        str.signalGradeLabel,
                        "$grade (${s.network.wifiRssiDbm} dBm)",
                        if (s.network.wifiRssiDbm >= -67) AtlasEmerald else AtlasAmber,
                        monospace = false
                    )
                }
            }
        }

        item {
            SectionCard(
                title = str.geoMapTitle,
                subtitle = str.geoMapSub,
                icon = Icons.Rounded.Public
            ) {
                GeoProjectionCanvas(s.geo.lat, s.geo.lon, s.publicIp.lat, s.publicIp.lon, distKm)
            }
        }

        item {
            SectionCard(
                title = str.ipGeoTitle,
                subtitle = s.publicIp.providerSource.ifBlank { "HTTPS" },
                icon = Icons.Rounded.Public,
                trailing = {
                    if (s.publicIp.asn != "-") StatusPill(s.publicIp.asn, MaterialTheme.colorScheme.primary)
                }
            ) {
                KeyValueRow(str.pubIpv4, s.publicIp.ipv4, MaterialTheme.colorScheme.primary)
                KeyValueRow(str.pubIpv6, s.publicIp.ipv6)
                KeyValueRow(str.countryRegion, "${s.publicIp.country} (${s.publicIp.countryCode})".trim(), monospace = false)
                KeyValueRow(str.stateCity, "${s.publicIp.region} · ${s.publicIp.city}", monospace = false)
                KeyValueRow(str.ispLabel, s.publicIp.isp, monospace = false)
                KeyValueRow(str.ipTzLabel, s.publicIp.timezone)
                KeyValueRow(
                    str.exitCoords,
                    if (s.publicIp.lat != null && s.publicIp.lon != null) String.format(Locale.US, "%.4f, %.4f", s.publicIp.lat, s.publicIp.lon) else "-"
                )
            }
        }

        item {
            val addrDisplay = s.geo.addressLine.ifBlank {
                when {
                    BuildConfig.PLAY_DISTRIBUTION && s.geo.lat != null -> s.geo.provider
                    s.geo.hasPermission -> str.noCachedFix
                    else -> str.locPermRequired
                }
            }
            SectionCard(
                title = str.gnssTitle,
                subtitle = addrDisplay,
                icon = Icons.Rounded.MyLocation,
                trailing = { TextButton(onClick = onRefreshGeo) { Text(str.refreshGeo) } }
            ) {
                KeyValueRow(
                    str.wgs84Label,
                    if (s.geo.lat != null && s.geo.lon != null) String.format(Locale.US, "%.6f, %.6f", s.geo.lat, s.geo.lon) else "-"
                )
                KeyValueRow(str.providerLabel, s.geo.provider)
                KeyValueRow(
                    str.altAccLabel,
                    "${s.geo.altitudeM?.let { String.format(Locale.US, "%.1fm", it) } ?: "-"} / ${s.geo.accuracyM?.let { String.format(Locale.US, "±%.1fm", it) } ?: "-"}"
                )
                KeyValueRow(
                    str.speedBearingLabel,
                    "${s.geo.speedMps?.let { String.format(Locale.US, "%.1fm/s", it) } ?: "-"} / ${s.geo.bearingDeg?.let { String.format(Locale.US, "%.0f°", it) } ?: "-"}"
                )
                if (s.geo.lat != null && s.geo.lon != null) {
                    KeyValueRow(str.isMockLabel, if (s.geo.isMock) str.mockFlagged else str.mockClean, if (s.geo.isMock) AtlasCoral else AtlasEmerald, monospace = false)
                }
                if (s.geo.lat != null && s.geo.lon != null) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            val uri = Uri.parse("geo:${s.geo.lat},${s.geo.lon}?q=${s.geo.lat},${s.geo.lon}(DeviceAtlas)")
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                .onFailure { Toast.makeText(context, str.noMapAppToast, Toast.LENGTH_SHORT).show() }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.openInMaps)
                    }
                }
            }
        }

        item {
            SectionCard(
                title = str.localNetTitle,
                subtitle = str.transportLabel(s.network.transportKeys),
                icon = Icons.Rounded.Router,
                trailing = { if (s.network.vpnActive) StatusPill(str.vpnActive, AtlasAmber) }
            ) {
                KeyValueRow(
                    str.wifiSsidLabel,
                    if (s.network.wifiSsidNeedsPerm) str.wifiSsidNeedPerm else s.network.wifiSsid,
                    monospace = false
                )
                KeyValueRow(
                    str.wifiRadioLabel,
                    if (s.network.wifiFreqMhz > 0) "${s.network.wifiStandard} · ${s.network.wifiBand} · ${s.network.wifiLinkMbps}Mbps" else "-"
                )
                KeyValueRow(str.lanIpv4Label, s.network.localIpv4)
                KeyValueRow(str.lanIpv6Label, s.network.localIpv6)
                KeyValueRow(str.dnsLabel, s.network.dnsServers)
                KeyValueRow(str.carrierLabel, "${s.network.carrierName} · ${s.network.cellularType}", monospace = false)
                KeyValueRow(str.tcpLabel, "${s.network.tcpCongestion} / TFO=${s.network.tcpFastOpen}")
                KeyValueRow(str.hostsLabel, if (s.network.hostsBlockedCount > 0) "${s.network.hostsBlockedCount}" else "-")
            }
        }
    }
}
