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
import android.os.SystemClock
import de.pixelpods.core.model.BleDiagnosticsState
import de.pixelpods.core.service.BlePassiveMonitorReceiver
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class BleDetectedPods(
    val beacon: BleProximityBeacon,
    val rssi: Int,
    val address: String,
    val verifiedByIrk: Boolean
)

/**
 * Zweistufiger BLE-Scanner für AirPods Pro 2 Continuity-Beacons (`0x004C` / `07 19`):
 *
 * 1. **Kryptografischer IRK-Filter & AES-1%-Entschlüsselung:** Sobald `irk` und `encKey` über AAP
 *    empfangen wurden, werden ausschließlich Pakete der eigenen AirPods Pro 2 (inkl. geschlossenem
 *    Ladecase auch bei schwachem Signal) akzeptiert und auf 1% genau entschlüsselt.
 * 2. **Hardware-gefilterter Hintergrund-Scan (`PendingIntent`):** Empfängt auch bei geschlossenem
 *    Case und getrennter Classic-Bluetooth-Verbindung periodische Case-Statuspakete über den
 *    Bluetooth-Chip des Pixel 8 Pro (mit Rate-Limit-Schutz gegen Androids 5-Scans/30s-Limit).
 */
class BleProximityScanner(private val context: Context) {

    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)

    private val _detections = MutableSharedFlow<BleDetectedPods>(extraBufferCapacity = 32)
    val detections: SharedFlow<BleDetectedPods> = _detections.asSharedFlow()

    private val _diagnostics = MutableStateFlow(BleDiagnosticsState())
    val diagnostics: StateFlow<BleDiagnosticsState> = _diagnostics.asStateFlow()

    @Volatile
    private var irkKey: ByteArray? = null

    @Volatile
    private var encKey: ByteArray? = null

    private var isActiveCallbackScanning = false
    private var activeLowLatency = false
    private var lastActiveStartMonoMs = -60_000L

    private var isPassiveScanRegistered = false
    private var lastPassiveRegisterMonoMs = -60_000L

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

        override fun onScanFailed(errorCode: Int) {
            synchronized(this@BleProximityScanner) {
                isActiveCallbackScanning = false
            }
            _diagnostics.update {
                it.copy(
                    isActiveScanning = false,
                    lastScanErrorCode = errorCode
                )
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
            // Funktioniert selbst durch ein geschlossenes Case in der Tasche ohne RSSI-Cutoff.
            if (!RpaAddressResolver.matchesIrk(result.device.address, currentIrk)) {
                return null
            }
            true
        } else {
            // Vor dem allerersten AAP-Key-Austausch: Erlaubt auch geschlossenes Case (-84 dBm)
            if (result.rssi < UNKEYED_MIN_RSSI_DBM) return null
            false
        }

        val decoded = BleProximityDecoder.decodeManufacturerData(
            data = mfgData,
            encryptionKey = encKey
        ) ?: return null

        if (!verifiedByIrk && !decoded.isAirPodsPro2) {
            return null
        }

        _diagnostics.update {
            it.copy(
                lastBeaconEpochMs = System.currentTimeMillis(),
                lastBeaconVerifiedByIrk = verifiedByIrk,
                lastBeaconExactOnePercent = decoded.battery.isExactOnePercent,
                totalBeaconsReceived = it.totalBeaconsReceived + 1
            )
        }

        return BleDetectedPods(
            beacon = decoded,
            rssi = result.rssi,
            address = result.device.address,
            verifiedByIrk = verifiedByIrk
        )
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    fun startScanning(lowLatency: Boolean = false) {
        registerPassiveClosedCaseScan(force = false)

        val adapter = bluetoothManager?.adapter ?: return
        if (!adapter.isEnabled) return
        val scanner = adapter.bluetoothLeScanner ?: return

        val now = SystemClock.elapsedRealtime()
        if (isActiveCallbackScanning && activeLowLatency == lowLatency) {
            return
        }
        if (now - lastActiveStartMonoMs < ACTIVE_RESCAN_COOLDOWN_MS) {
            return
        }

        if (isActiveCallbackScanning) {
            runCatching { scanner.stopScan(scanCallback) }
            isActiveCallbackScanning = false
        }

        val settings = ScanSettings.Builder()
            .setScanMode(
                if (lowLatency) ScanSettings.SCAN_MODE_LOW_LATENCY
                else ScanSettings.SCAN_MODE_BALANCED
            )
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setReportDelay(0L)
            .build()

        val filters = buildActiveAppleFilters(adapter.isOffloadedFilteringSupported)
        lastActiveStartMonoMs = now

        runCatching {
            scanner.startScan(filters, settings, scanCallback)
            isActiveCallbackScanning = true
            activeLowLatency = lowLatency
            _diagnostics.update {
                it.copy(
                    isActiveScanning = true,
                    lastScanErrorCode = null
                )
            }
        }.onFailure {
            isActiveCallbackScanning = false
            _diagnostics.update { it.copy(isActiveScanning = false) }
        }
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    fun forceActiveScanPulse() {
        val adapter = bluetoothManager?.adapter ?: return
        if (!adapter.isEnabled) return
        val scanner = adapter.bluetoothLeScanner ?: return

        val now = SystemClock.elapsedRealtime()
        if (now - lastActiveStartMonoMs < ACTIVE_RESCAN_COOLDOWN_MS) {
            return
        }

        if (isActiveCallbackScanning) {
            runCatching { scanner.stopScan(scanCallback) }
            isActiveCallbackScanning = false
        }
        startScanning(lowLatency = true)
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    fun stopActiveScanningKeepPassive() {
        if (isActiveCallbackScanning) {
            val scanner = bluetoothManager?.adapter?.bluetoothLeScanner
            runCatching { scanner?.stopScan(scanCallback) }
            isActiveCallbackScanning = false
            _diagnostics.update { it.copy(isActiveScanning = false) }
        }
        registerPassiveClosedCaseScan(force = false)
    }

    @Synchronized
    fun onBluetoothAdapterStateChanged(enabled: Boolean) {
        if (!enabled) {
            isActiveCallbackScanning = false
            isPassiveScanRegistered = false
            _diagnostics.update {
                it.copy(
                    isActiveScanning = false,
                    isPassiveRegistered = false
                )
            }
        } else {
            registerPassiveClosedCaseScan(force = true)
        }
    }

    /**
     * Registriert einen vom Android-Bluetooth-Chip in Hardware gefilterten PendingIntent-Scan.
     * Dadurch wacht PixelPods kurz auf, sobald das geschlossene AirPods-Pro-2-Case seinen
     * periodischen BLE-Akkustatus sendet, entschlüsselt die 1%-Werte und aktualisiert das Widget.
     */
    @SuppressLint("MissingPermission")
    @Synchronized
    fun registerPassiveClosedCaseScan(force: Boolean = false) {
        val adapter = bluetoothManager?.adapter ?: return
        if (!adapter.isEnabled) {
            isPassiveScanRegistered = false
            _diagnostics.update { it.copy(isPassiveRegistered = false) }
            return
        }
        val scanner = adapter.bluetoothLeScanner ?: return

        val now = SystemClock.elapsedRealtime()
        if (!force && isPassiveScanRegistered && (now - lastPassiveRegisterMonoMs) < PASSIVE_REREGISTER_COOLDOWN_MS) {
            return
        }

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
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setReportDelay(0L)
            .build()

        lastPassiveRegisterMonoMs = now
        runCatching {
            scanner.startScan(buildPairedProximityFilters(), settings, pendingIntent)
            isPassiveScanRegistered = true
            _diagnostics.update { it.copy(isPassiveRegistered = true) }
        }
    }

    companion object {
        private const val PASSIVE_SCAN_REQUEST_CODE = 7701
        private const val UNKEYED_MIN_RSSI_DBM = -84
        private const val ACTIVE_RESCAN_COOLDOWN_MS = 6_000L
        private const val PASSIVE_REREGISTER_COOLDOWN_MS = 30_000L
        private const val PROXIMITY_FILTER_BYTES = 27

        /**
         * 27-Byte-Filterdaten + Maske exakt auf Apple Proximity Pairing (`07 19 ...`),
         * kompatibel mit Hardware-Offload-Filtern (CAPod/LibrePods-Standard).
         */
        fun buildPairedProximityFilterData(): Pair<ByteArray, ByteArray> {
            val mfgData = ByteArray(PROXIMITY_FILTER_BYTES).apply {
                this[0] = BleProximityDecoder.PROXIMITY_PAIRING_TYPE
                this[1] = BleProximityDecoder.PAIRED_MESSAGE_LENGTH
            }
            val mfgMask = ByteArray(PROXIMITY_FILTER_BYTES).apply {
                this[0] = 0xFF.toByte()
                this[1] = 0xFF.toByte()
            }
            return mfgData to mfgMask
        }

        /**
         * Hardware-Filter für den passiven Hintergrund-Scan (`PendingIntent`).
         */
        fun buildPairedProximityFilters(): List<ScanFilter> {
            val (mfgData, mfgMask) = buildPairedProximityFilterData()
            return listOf(
                ScanFilter.Builder()
                    .setManufacturerData(
                        BleProximityDecoder.APPLE_COMPANY_ID,
                        mfgData,
                        mfgMask
                    )
                    .build()
            )
        }

        /**
         * Aktiver Vordergrund-Filter: Bei Hardware-Offload wird allgemein auf Apples Company-ID
         * `0x004C` gefiltert, damit Multi-TLV Continuity-Frames im Controller niemals verworfen werden.
         */
        fun buildActiveAppleFilters(offloadSupported: Boolean): List<ScanFilter> {
            if (!offloadSupported) return emptyList()
            return listOf(
                ScanFilter.Builder()
                    .setManufacturerData(
                        BleProximityDecoder.APPLE_COMPANY_ID,
                        byteArrayOf(),
                        byteArrayOf()
                    )
                    .build()
            )
        }
    }
}
