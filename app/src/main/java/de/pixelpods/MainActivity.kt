package de.pixelpods

import android.Manifest
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.pixelpods.ui.screens.DashboardScreen
import de.pixelpods.ui.screens.QuickTileKind
import de.pixelpods.ui.screens.WidgetPresetSize
import de.pixelpods.ui.theme.PixelPodsTheme
import de.pixelpods.ui.tile.ConversationAwarenessTileService
import de.pixelpods.ui.tile.NoiseControlTileService
import de.pixelpods.ui.tile.PodsControlDialogTileService
import de.pixelpods.ui.widget.PodsMini1x1WidgetReceiver
import de.pixelpods.ui.widget.PodsSquare2x2WidgetReceiver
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
                val lifecycleOwner = LocalLifecycleOwner.current

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    missingPerms = computeMissingPermissions()
                    if (repo.hasBluetoothPermissions()) {
                        repo.onAppForegrounded()
                    }
                }

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_START -> {
                                missingPerms = computeMissingPermissions()
                                if (repo.hasBluetoothPermissions()) {
                                    repo.onAppForegrounded()
                                }
                            }
                            Lifecycle.Event.ON_STOP -> {
                                repo.onAppBackgrounded()
                            }
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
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
                            repo.connectToPairedAirPods(startForegroundServiceIfConnected = true)
                        } else {
                            permissionLauncher.launch(requiredRuntimePermissions().toTypedArray())
                        }
                    },
                    onForceBleScan = {
                        if (repo.hasBluetoothPermissions()) {
                            repo.forceBleRescan()
                        } else {
                            permissionLauncher.launch(requiredRuntimePermissions().toTypedArray())
                        }
                    },
                    onPinWidgetPreset = { preset -> requestPinHomescreenWidget(preset) },
                    onAddQuickTile = { tileKind -> requestAddQuickSettingsTile(tileKind) },
                    onOpenPixelClearCallingSettings = { openSoundSettings() },
                    onSelectNoiseMode = repo::setNoiseControlMode,
                    onAdaptiveStrengthChange = repo::setAdaptiveNoiseStrength,
                    onToggleConversationAwareness = repo::setConversationAwareness,
                    onToggleStemMode = repo::toggleStemCycleMode,
                    onToggleInEarAutoPause = repo::setInEarAutoPause,
                    onToggleOneBudAnc = repo::setOneBudAnc,
                    onToggleCaseSounds = repo::setCaseChargingSounds,
                    onUpdateCallSettings = repo::updateCallEnhancerSettings,
                    onSetHeadTrackingPreview = repo::setHeadTrackingPreviewActive,
                    onRecalibrateHeadMotion = repo::recalibrateHeadMotion,
                    onToggleAlternateHeadTrackingPacket = repo::setUseAlternateHeadTrackingPacket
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

    private fun requestPinHomescreenWidget(preset: WidgetPresetSize) {
        val mgr = getSystemService(AppWidgetManager::class.java) ?: return
        if (mgr.isRequestPinAppWidgetSupported) {
            val receiverClass = when (preset) {
                WidgetPresetSize.MINI_1X1 -> PodsMini1x1WidgetReceiver::class.java
                WidgetPresetSize.SQUARE_2X2 -> PodsSquare2x2WidgetReceiver::class.java
                WidgetPresetSize.WIDE_4X2 -> PodsWidgetReceiver::class.java
            }
            val provider = ComponentName(this, receiverClass)
            mgr.requestPinAppWidget(provider, null, null)
        }
    }

    /**
     * Nutzt die offizielle Android-13+-API `StatusBarManager.requestAddTileService`,
     * um eine Quick-Settings-Kachel mit einem einzigen Fingertipp direkt in die
     * Pixel-Statusleiste einzufügen!
     */
    private fun requestAddQuickSettingsTile(kind: QuickTileKind) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val statusBarManager = getSystemService(StatusBarManager::class.java) ?: return
            val (cls, labelRes, iconRes) = when (kind) {
                QuickTileKind.MODE_CYCLE -> Triple(
                    NoiseControlTileService::class.java,
                    R.string.tile_label,
                    R.drawable.ic_pods_anc
                )
                QuickTileKind.CONTROL_DIALOG -> Triple(
                    PodsControlDialogTileService::class.java,
                    R.string.tile_panel_label,
                    R.drawable.ic_pods_panel
                )
                QuickTileKind.CONVERSATION -> Triple(
                    ConversationAwarenessTileService::class.java,
                    R.string.tile_ca_label,
                    R.drawable.ic_pods_ca
                )
            }
            statusBarManager.requestAddTileService(
                ComponentName(this, cls),
                getString(labelRes),
                Icon.createWithResource(this, iconRes),
                mainExecutor
            ) { resultCode ->
                if (resultCode == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                    Toast.makeText(
                        this,
                        "Diese Kachel ist bereits in deinen Schnelleinstellungen aktiv.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        } else {
            Toast.makeText(
                this,
                "Ziehe die Statusleiste herunter -> Stift -> Kachel hinzufügen.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun openSoundSettings() {
        val intent = Intent(Settings.ACTION_SOUND_SETTINGS)
        runCatching { startActivity(intent) }
    }
}
