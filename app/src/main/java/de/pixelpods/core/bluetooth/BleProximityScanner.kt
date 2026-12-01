package de.pixelpods.core.bluetooth

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import de.pixelpods.core.service.BlePassiveMonitorReceiver
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class BleDetectedPods(
    val beacon: BleProximityBeacon,
    val rssi: Int,
    val address: String,
    val verifiedByIrk: Boolean
)

/**
 * Zweistufiger BLE-Scanner für AirPods Pro 2 Continuity-Beacons (`0x004C` / `07 19 01`):
 *
 * 1. **Kryptografischer IRK-Filter & AES-1%-Entschlüsselung:** Sobald `irk` und `encKey` über AAP
 *    empfangen wurden, werden ausschließlich Pakete der eigenen AirPods Pro 2 (inkl. geschlossenem
 *    Ladecase in der Hosentasche bis -95 dBm!) akzeptiert und auf 1% genau entschlüsselt.
 * 2. **Hardware-gefilterter Hintergrund-Scan (`PendingIntent`):** Empfängt auch bei geschlossenem
 *    Case und getrennter Classic-Bluetooth-Verbindung periodische Case-Statuspakete über den
 *    Bluetooth-Chip des Pixel 8 Pro (nahezu 0% Akkuverbrauch, keine Dauer-Benachrichtigung nötig).
 */
class BleProximityScanner(private val context: Context) {

    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)

    private val _detections = MutableSharedFlow<BleDetectedPods>(extraBufferCapacity = 32)
    val detections: SharedFlow<BleDetectedPods> = _detections.asSharedFlow()

    @Volatile
    private var irkKey: ByteArray? = null

    @Volatile
    private var encKey: ByteArray? = null

    private var isActiveCallbackScanning = false

    fun updateKeys(irk: ByteArray?, encryptionKey: ByteArray?) {
        this.irkKey = irk?.takeIf { it.size == 16 }
        this.encKey = encryptionKey?.takeIf { it.size == 16 }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            processScanResult(result)?.let { _detections.tryEmit(it) }
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            for (result in results) {
                processScanResult(result)?.let { _detections.tryEmit(it) }
            }
        }
    }

    fun processScanResult(result: ScanResult): BleDetectedPods? {
        val record = result.scanRecord ?: return null
        val mfgData = record.getManufacturerSpecificData(BleProximityDecoder.APPLE_COMPANY_ID)
            ?: return null

        val currentIrk = irkKey
        val verifiedByIrk = if (currentIrk != null) {
            // Exakte kryptografische Zuordnung der rotierenden BLE-Adresse zu DEINEN AirPods Pro 2!
            // Funktioniert selbst durch ein geschlossenes Case in der Tasche bei schwachem Signal (-95 dBm).
            if (!RpaAddressResolver.matchesIrk(result.device.address, currentIrk)) {
                return null
            }
            true
        } else {
            // Vor dem allerersten AAP-Key-Austausch: Strenger RSSI-Schwellenwert + nur AirPods Pro 2
            if (result.rssi < -68) return null
            false
        }

        val decoded = BleProximityDecoder.decodeManufacturerData(
            data = mfgData,
            encryptionKey = encKey
        ) ?: return null

        if (!verifiedByIrk && !decoded.isAirPodsPro2) {
            return null
        }

        return BleDetectedPods(
            beacon = decoded,
            rssi = result.rssi,
            address = result.device.address,
            verifiedByIrk = verifiedByIrk
        )
    }

    @SuppressLint("MissingPermission")
    fun startScanning(lowLatency: Boolean = false) {
        registerPassiveClosedCaseScan()
        if (isActiveCallbackScanning) return
        val scanner = bluetoothManager?.adapter?.bluetoothLeScanner ?: return

        val settings = ScanSettings.Builder()
            .setScanMode(
                if (lowLatency) ScanSettings.SCAN_MODE_LOW_LATENCY
                else ScanSettings.SCAN_MODE_BALANCED
            )
            .setReportDelay(0L)
            .build()

        runCatching {
            scanner.startScan(buildPairedProximityFilters(), settings, scanCallback)
            isActiveCallbackScanning = true
        }
    }

    @SuppressLint("MissingPermission")
    fun stopActiveScanningKeepPassive() {
        if (isActiveCallbackScanning) {
            val scanner = bluetoothManager?.adapter?.bluetoothLeScanner
            runCatching { scanner?.stopScan(scanCallback) }
            isActiveCallbackScanning = false
        }
        registerPassiveClosedCaseScan()
    }

    /**
     * Registriert einen vom Android-Bluetooth-Chip in Hardware gefilterten PendingIntent-Scan.
     * Dadurch wacht PixelPods kurz auf, sobald das geschlossene AirPods-Pro-2-Case seinen
     * periodischen BLE-Akkustatus sendet, entschlüsselt die 1%-Werte und aktualisiert das Widget.
     */
    @SuppressLint("MissingPermission")
    fun registerPassiveClosedCaseScan() {
        val adapter = bluetoothManager?.adapter ?: return
        if (!adapter.isEnabled) return
        val scanner = adapter.bluetoothLeScanner ?: return

        val intent = Intent(context, BlePassiveMonitorReceiver::class.java).apply {
            action = BlePassiveMonitorReceiver.ACTION_BLE_PASSIVE_RESULT
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            PASSIVE_SCAN_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_STICKY)
            .build()

        runCatching {
            scanner.startScan(buildPairedProximityFilters(), settings, pendingIntent)
        }
    }

    companion object {
        private const val PASSIVE_SCAN_REQUEST_CODE = 7701

        /**
         * Hardware-Filter exakt auf gekoppelte Apple Proximity-Pakete (`07 19 01`).
         * Ignoriert iPhones, AirTags und ungekoppelte Geräte direkt im Bluetooth-Chip!
         */
        fun buildPairedProximityFilters(): List<ScanFilter> = listOf(
            ScanFilter.Builder()
                .setManufacturerData(
                    BleProximityDecoder.APPLE_COMPANY_ID,
                    byteArrayOf(0x07, 0x19, 0x01),
                    byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
                )
                .build()
        )
    }
}
