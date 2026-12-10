package de.pixelpods.core.service

import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import de.pixelpods.PixelPodsApp

/**
 * Empfängt Hardware-gefilterte BLE-Pakete des AirPods-Pro-2-Cases im Hintergrund (auch wenn das
 * Case geschlossen ist und keine Classic-Bluetooth-Verbindung besteht) sowie System-Events
 * (Neustart / App-Update / Bluetooth eingeschaltet), um den passiven Scan aktiv zu halten.
 */
class BlePassiveMonitorReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val repo = (context.applicationContext as? PixelPodsApp)?.repository ?: return
        if (!repo.hasBluetoothPermissions()) return

        when (action) {
            ACTION_BLE_PASSIVE_RESULT -> {
                val results: ArrayList<ScanResult>? =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableArrayListExtra(
                            BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT,
                            ScanResult::class.java
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableArrayListExtra(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT)
                    }
                if (!results.isNullOrEmpty()) {
                    val pendingResult = goAsync()
                    repo.onPassiveBleScanResults(results) {
                        pendingResult.finish()
                    }
                }
            }

            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                repo.ensureBackgroundClosedCaseMonitoring()
            }

            BluetoothAdapter.ACTION_STATE_CHANGED -> {
                val adapterState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                when (adapterState) {
                    BluetoothAdapter.STATE_ON -> repo.onBluetoothStateChanged(true)
                    BluetoothAdapter.STATE_OFF,
                    BluetoothAdapter.STATE_TURNING_OFF -> repo.onBluetoothStateChanged(false)
                }
            }
        }
    }

    companion object {
        const val ACTION_BLE_PASSIVE_RESULT = "de.pixelpods.action.BLE_PASSIVE_RESULT"
    }
}
