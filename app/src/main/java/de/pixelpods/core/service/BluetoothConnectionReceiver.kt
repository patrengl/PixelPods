package de.pixelpods.core.service

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import de.pixelpods.PixelPodsApp

/**
 * Startet bzw. beendet den PodsForegroundService automatisch, sobald sich AirPods Pro 2
 * mit dem Pixel 8 Pro verbinden oder getrennt werden.
 */
class BluetoothConnectionReceiver : BroadcastReceiver() {

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val repo = (context.applicationContext as? PixelPodsApp)?.repository ?: return
        if (!repo.hasBluetoothPermissions()) return

        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

        val name = device?.name.orEmpty().lowercase()
        if (device != null && name.isNotBlank() && "airpods" !in name && "pro" !in name) {
            return
        }

        when (action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                PodsForegroundService.startOrConnect(context)
                if (device != null) {
                    repo.connectToDevice(device)
                }
            }
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    PodsForegroundService.startOrConnect(context)
                    if (device != null) {
                        repo.connectToDevice(device)
                    }
                }
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                val stopIntent = Intent(context, PodsForegroundService::class.java).apply {
                    this.action = PodsForegroundService.ACTION_STOP_SERVICE
                }
                runCatching { context.startService(stopIntent) }
            }
        }
    }
}
