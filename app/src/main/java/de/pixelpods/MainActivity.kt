package de.pixelpods

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.pixelpods.core.service.PodsForegroundService
import de.pixelpods.ui.screens.DashboardScreen
import de.pixelpods.ui.theme.PixelPodsTheme
import de.pixelpods.ui.widget.PodsWidgetReceiver

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val repo = (application as PixelPodsApp).repository

        setContent {
            PixelPodsTheme {
                val state by repo.state.collectAsStateWithLifecycle()
                var missingPerms by remember { mutableStateOf(computeMissingPermissions()) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    missingPerms = computeMissingPermissions()
                    if (repo.hasBluetoothPermissions()) {
                        PodsForegroundService.startOrConnect(this)
                        repo.connectToPairedAirPods()
                    }
                }

                LaunchedEffect(Unit) {
                    if (repo.hasBluetoothPermissions()) {
                        PodsForegroundService.startOrConnect(this@MainActivity)
                        repo.connectToPairedAirPods()
                    }
                }

                DashboardScreen(
                    state = state,
                    missingPermissions = missingPerms,
                    onRequestPermissions = {
                        permissionLauncher.launch(requiredRuntimePermissions().toTypedArray())
                    },
                    onReconnectClick = {
                        if (repo.hasBluetoothPermissions()) {
                            PodsForegroundService.startOrConnect(this)
                            repo.connectToPairedAirPods()
                        } else {
                            permissionLauncher.launch(requiredRuntimePermissions().toTypedArray())
                        }
                    },
                    onPinWidgetClick = { requestPinHomescreenWidget() },
                    onOpenPixelClearCallingSettings = { openSoundSettings() },
                    onSelectNoiseMode = repo::setNoiseControlMode,
                    onAdaptiveStrengthChange = repo::setAdaptiveNoiseStrength,
                    onToggleConversationAwareness = repo::setConversationAwareness,
                    onToggleStemMode = repo::toggleStemCycleMode,
                    onToggleInEarAutoPause = repo::setInEarAutoPause,
                    onToggleOneBudAnc = repo::setOneBudAnc,
                    onToggleCaseSounds = repo::setCaseChargingSounds,
                    onUpdateCallSettings = repo::updateCallEnhancerSettings
                )
            }
        }
    }

    private fun requiredRuntimePermissions(): List<String> = buildList {
        add(Manifest.permission.BLUETOOTH_CONNECT)
        add(Manifest.permission.BLUETOOTH_SCAN)
        add(Manifest.permission.READ_PHONE_STATE)
        add(Manifest.permission.ANSWER_PHONE_CALLS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun computeMissingPermissions(): List<String> =
        requiredRuntimePermissions().filter { perm ->
            ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED
        }

    private fun requestPinHomescreenWidget() {
        val mgr = getSystemService(AppWidgetManager::class.java) ?: return
        if (mgr.isRequestPinAppWidgetSupported) {
            val provider = ComponentName(this, PodsWidgetReceiver::class.java)
            mgr.requestPinAppWidget(provider, null, null)
        }
    }

    private fun openSoundSettings() {
        val intent = Intent(Settings.ACTION_SOUND_SETTINGS)
        runCatching { startActivity(intent) }
    }
}
