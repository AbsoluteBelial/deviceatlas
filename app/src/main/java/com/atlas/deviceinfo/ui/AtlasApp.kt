package com.atlas.deviceinfo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atlas.deviceinfo.ui.components.AtlasTopBar
import com.atlas.deviceinfo.ui.components.PermissionState
import com.atlas.deviceinfo.ui.i18n.LocalStrings
import com.atlas.deviceinfo.ui.i18n.stringsFor
import com.atlas.deviceinfo.ui.i18n.ux
import com.atlas.deviceinfo.ui.screens.ComputeScreen
import com.atlas.deviceinfo.ui.screens.NetGeoScreen
import com.atlas.deviceinfo.ui.screens.OverviewScreen
import com.atlas.deviceinfo.ui.screens.StoragePowerScreen
import com.atlas.deviceinfo.ui.screens.SystemHwScreen
import com.atlas.deviceinfo.ui.screens.thermal.ThermalScreen

private val pageIcons = listOf(
    Icons.Rounded.Dashboard, Icons.Rounded.Memory, Icons.Rounded.BatteryChargingFull,
    Icons.Rounded.Public, Icons.Rounded.Tune, Icons.Rounded.Thermostat
)

@Composable
fun AtlasApp(viewModel: AtlasViewModel, locationState: PermissionState?, onLocationAction: () -> Unit) {
    val isLive by viewModel.isLive.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val lang by viewModel.lang.collectAsStateWithLifecycle()
    val str = stringsFor(lang)
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val page = AtlasPage.entries[selectedTab]
    val tabLabels = listOf(str.tabOverview, str.tabCompute, str.tabStoragePower, str.tabNetGeo, str.tabSystemHw, str.ux.thermalTitle)
    LaunchedEffect(page) { viewModel.selectPage(page) }

    CompositionLocalProvider(LocalStrings provides str) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                AtlasTopBar(
                    reportSnapshot = viewModel::reportSnapshot,
                    isLive = isLive,
                    isRefreshing = isRefreshing,
                    onToggleLive = viewModel::toggleLive,
                    onRefresh = viewModel::refreshAll,
                    onLanguageChange = viewModel::selectLanguage
                )
            },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                    AtlasPage.entries.forEachIndexed { index, item ->
                        NavigationBarItem(
                            selected = page == item,
                            onClick = { selectedTab = index },
                            alwaysShowLabel = false,
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            ),
                            icon = { Icon(pageIcons[index], contentDescription = tabLabels[index]) },
                            label = {
                                Text(tabLabels[index], style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        )
                    }
                }
            }
        ) { innerPadding ->
            AnimatedContent(
                targetState = page,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                label = "atlas_tab"
            ) { activePage ->
                PageContent(activePage, viewModel, locationState, onLocationAction) { selectedTab = it.ordinal }
            }
        }
    }
}

@Composable
private fun PageContent(
    page: AtlasPage,
    viewModel: AtlasViewModel,
    locationState: PermissionState?,
    onLocationAction: () -> Unit,
    jumpTo: (AtlasPage) -> Unit
) {
    if (page == AtlasPage.THERMAL) {
        val thermal by viewModel.thermal.collectAsStateWithLifecycle()
        ThermalScreen(thermal, onPermissionAction = { jumpTo(AtlasPage.SYSTEM_HW) })
        return
    }
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()
    val mode by viewModel.activePrivilege.collectAsStateWithLifecycle()
    when (page) {
        AtlasPage.OVERVIEW -> {
            val live by viewModel.live.collectAsStateWithLifecycle()
            val ip by viewModel.publicIp.collectAsStateWithLifecycle()
            val geo by viewModel.geo.collectAsStateWithLifecycle()
            val audit by viewModel.audit.collectAsStateWithLifecycle()
            OverviewScreen(
                snapshotFrom(live, hardware, ip, geo, active = mode, audit = audit),
                onJumpGeo = { jumpTo(AtlasPage.NET_GEO) },
                onJumpSystem = { jumpTo(AtlasPage.SYSTEM_HW) }
            )
        }
        AtlasPage.COMPUTE -> {
            val live by viewModel.live.collectAsStateWithLifecycle()
            ComputeScreen(snapshotFrom(live, active = mode)) { jumpTo(AtlasPage.SYSTEM_HW) }
        }
        AtlasPage.STORAGE_POWER -> {
            val live by viewModel.live.collectAsStateWithLifecycle()
            StoragePowerScreen(snapshotFrom(live, hardware, active = mode))
        }
        AtlasPage.NET_GEO -> {
            val ip by viewModel.publicIp.collectAsStateWithLifecycle()
            val geo by viewModel.geo.collectAsStateWithLifecycle()
            val checkingIp by viewModel.isIpRefreshing.collectAsStateWithLifecycle()
            NetGeoScreen(
                snapshotFrom(hardware = hardware, publicIp = ip, geo = geo, active = mode), locationState,
                onLocationAction, viewModel::refreshIpOnly, viewModel::refreshGeoAndPermissions, checkingIp
            )
        }
        AtlasPage.SYSTEM_HW -> {
            val live by viewModel.live.collectAsStateWithLifecycle()
            val preferred by viewModel.preferred.collectAsStateWithLifecycle()
            val shizuku by viewModel.shizukuStatus.collectAsStateWithLifecycle()
            val audit by viewModel.audit.collectAsStateWithLifecycle()
            SystemHwScreen(
                snapshotFrom(live = live, hardware = hardware, preferred = preferred, active = mode, shizuku = shizuku, audit = audit),
                viewModel::setPreferredPrivilege, viewModel::requestShizukuGrant, viewModel::retryRootCheck
            )
        }
        AtlasPage.THERMAL -> Unit
    }
}
