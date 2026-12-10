package com.atlas.deviceinfo

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.atlas.deviceinfo.ui.AtlasApp
import com.atlas.deviceinfo.ui.AtlasViewModel
import com.atlas.deviceinfo.ui.components.PermissionState
import com.atlas.deviceinfo.ui.theme.DeviceAtlasTheme

class MainActivity : ComponentActivity() {

    private val viewModel: AtlasViewModel by viewModels()
    private val prefs by lazy { getSharedPreferences("atlas_prefs", MODE_PRIVATE) }
    private var locationState by mutableStateOf<PermissionState?>(null)

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updateLocationState()
        viewModel.refreshGeoAndPermissions()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            DeviceAtlasTheme {
                AtlasApp(
                    viewModel = viewModel,
                    locationState = locationState,
                    onLocationAction = ::handleLocationAction
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        updateLocationState()
        viewModel.setVisible(true)
    }

    override fun onStop() {
        viewModel.setVisible(false)
        super.onStop()
    }

    private fun updateLocationState() {
        val granted = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        locationState = when {
            granted && getSystemService(LocationManager::class.java).isLocationEnabled -> null
            granted -> PermissionState.LOCATION_DISABLED
            prefs.getBoolean("location_requested", false) &&
                !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION) -> PermissionState.LOCATION_DENIED
            else -> PermissionState.LOCATION_REQUEST
        }
    }

    private fun handleLocationAction() {
        when (locationState) {
            PermissionState.LOCATION_DENIED -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            PermissionState.LOCATION_DISABLED -> startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            else -> requestTelemetryPermissions()
        }
    }

    private fun requestTelemetryPermissions() {
        prefs.edit().putBoolean("location_requested", true).apply()
        val locationPermissions = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        permLauncher.launch(if (BuildConfig.PLAY_DISTRIBUTION) locationPermissions
            else locationPermissions + Manifest.permission.READ_PHONE_STATE)
    }
}
