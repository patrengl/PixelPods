package de.pixelpods.core.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class BleDetectedPods(
    val beacon: BleProximityBeacon,
    val rssi: Int,
    val address: String
)

/**
 * Energiesparender BLE-Scanner für Apple Continuity Proximity-Beacons (0x004C / 0x07).
 * Erkennt das Öffnen des AirPods-Pro-2-Cases sofort und liefert Akkustände auch vor dem Audio-Connect.
 */
class BleProximityScanner(context: Context) {

    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)

    private val _detections = MutableSharedFlow<BleDetectedPods>(extraBufferCapacity = 16)
    val detections: SharedFlow<BleDetectedPods> = _detections.asSharedFlow()

    private var isScanning = false

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val record = result.scanRecord ?: return
            val mfgData = record.getManufacturerSpecificData(BleProximityDecoder.APPLE_COMPANY_ID)
                ?: return
            // Ignoriere sehr weit entfernte fremde AirPods (z. B. im Zug) mit schwachem Signal < -78 dBm
            if (result.rssi < -78) return

            val decoded = BleProximityDecoder.decodeManufacturerData(mfgData) ?: return
            _detections.tryEmit(
                BleDetectedPods(
                    beacon = decoded,
                    rssi = result.rssi,
                    address = result.device.address
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun startScanning(lowLatency: Boolean = false) {
        if (isScanning) return
        val scanner = bluetoothManager?.adapter?.bluetoothLeScanner ?: return

        val filter = ScanFilter.Builder()
            .setManufacturerData(
                BleProximityDecoder.APPLE_COMPANY_ID,
                byteArrayOf(0x07),
                byteArrayOf(0xFF.toByte())
            )
            .build()

        val settings = ScanSettings.Builder()
            .setScanMode(
                if (lowLatency) ScanSettings.SCAN_MODE_LOW_LATENCY
                else ScanSettings.SCAN_MODE_BALANCED
            )
            .setReportDelay(0L)
            .build()

        runCatching {
            scanner.startScan(listOf(filter), settings, scanCallback)
            isScanning = true
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScanning() {
        if (!isScanning) return
        val scanner = bluetoothManager?.adapter?.bluetoothLeScanner
        runCatching {
            scanner?.stopScan(scanCallback)
        }
        isScanning = false
    }
}
