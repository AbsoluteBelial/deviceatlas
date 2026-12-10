package com.atlas.deviceinfo.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.atlas.deviceinfo.ui.i18n.LocalStrings
import com.atlas.deviceinfo.ui.i18n.ux

enum class PermissionState {
    ROOT_OR_SHIZUKU,
    ROOT_DENIED,
    SHIZUKU_STOPPED,
    SHIZUKU_REQUEST,
    SHIZUKU_DENIED,
    SHIZUKU_CONNECTING,
    LOCATION_REQUEST,
    LOCATION_DENIED,
    LOCATION_DISABLED
}

enum class CollectionFailure { TIMEOUT, OFFLINE, UNKNOWN }

@Composable
fun PermissionStateView(
    state: PermissionState,
    onAction: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val str = LocalStrings.current
    val ux = str.ux
    val title = when (state) {
        PermissionState.LOCATION_REQUEST, PermissionState.LOCATION_DENIED -> str.needLocPermTitle
        PermissionState.LOCATION_DISABLED -> str.gnssTitle
        else -> ux.requiresPrivilege
    }
    val detail = when (state) {
        PermissionState.ROOT_OR_SHIZUKU -> ux.choosePrivilege
        PermissionState.ROOT_DENIED -> ux.rootDenied
        PermissionState.SHIZUKU_STOPPED -> ux.shizukuStartHint
        PermissionState.SHIZUKU_REQUEST -> str.shizukuNeedGrant
        PermissionState.SHIZUKU_DENIED -> ux.shizukuDenied
        PermissionState.SHIZUKU_CONNECTING -> ux.shizukuConnecting
        PermissionState.LOCATION_REQUEST -> str.needLocPermSub
        PermissionState.LOCATION_DENIED -> ux.locationDenied
        PermissionState.LOCATION_DISABLED -> ux.locationOff
    }
    val actionLabel = when (state) {
        PermissionState.ROOT_OR_SHIZUKU -> str.privilegeTitle
        PermissionState.ROOT_DENIED -> str.retryRoot
        PermissionState.SHIZUKU_STOPPED, PermissionState.SHIZUKU_DENIED -> ux.openShizuku
        PermissionState.SHIZUKU_REQUEST -> str.authorizeShizuku
        PermissionState.SHIZUKU_CONNECTING -> null
        PermissionState.LOCATION_REQUEST -> str.grantLocPermBtn
        PermissionState.LOCATION_DENIED, PermissionState.LOCATION_DISABLED -> ux.openSettings
    }
    StateCard(title, detail, actionLabel, onAction, modifier)
}

@Composable
fun CollectionFailureView(
    failure: CollectionFailure,
    retrying: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ux = LocalStrings.current.ux
    val detail = if (retrying) {
        ux.retrying
    } else {
        when (failure) {
            CollectionFailure.TIMEOUT -> ux.collectorTimeout
            CollectionFailure.OFFLINE -> ux.collectorOffline
            CollectionFailure.UNKNOWN -> null
        }
    }
    StateCard(ux.collectorError, detail, ux.retry, onRetry, modifier, retrying)
}

@Composable
private fun StateCard(
    title: String,
    detail: String?,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    modifier: Modifier,
    retrying: Boolean = false
) {
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (detail != null) {
                Text(
                    detail,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (actionLabel != null && onAction != null) {
                FilledTonalButton(onClick = onAction, enabled = !retrying) {
                    Text(actionLabel)
                }
            }
        }
    }
}
