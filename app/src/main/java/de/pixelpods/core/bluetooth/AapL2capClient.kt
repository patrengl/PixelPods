package de.pixelpods.core.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.Build
import de.pixelpods.core.model.AapConnectionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.IOException

/**
 * Verwaltet die direkte Bluetooth-Classic-L2CAP-Verbindung zum Apple Accessory Protocol (PSM 0x1001).
 *
 * Auf dem Google Pixel 8 Pro funktioniert dies ab Android 16 QPR3 (März 2026) bzw. Android 17
 * komplett ohne Root-Rechte, indem die @hide-Fabrikmethode `createL2capSocket(0x1001)` über
 * HiddenApiBypass aufgerufen wird.
 */
class AapL2capClient(
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _status = MutableStateFlow<AapConnectionStatus>(AapConnectionStatus.Disconnected)
    val status: StateFlow<AapConnectionStatus> = _status.asStateFlow()

    private val _events = MutableSharedFlow<AapIncomingEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<AapIncomingEvent> = _events.asSharedFlow()

    private val writeMutex = Mutex()
    private var activeSocket: BluetoothSocket? = null
    private var readerJob: Job? = null

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/BluetoothDevice;")
            }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun connect(device: BluetoothDevice): Boolean = withContext(ioDispatcher) {
        disconnect()
        _status.value = AapConnectionStatus.Connecting

        val socketResult = openClassicL2capSocket(device, AapProtocol.PSM_AAP)
        val socket = socketResult.getOrElse { err ->
            _status.value = AapConnectionStatus.BleFallbackOnly(
                reason = "L2CAP-Fabrik nicht erreichbar (${err.javaClass.simpleName}). " +
                    "Bitte prüfe Android 16 QPR3+ / Android 17 Update auf dem Pixel 8 Pro."
            )
            return@withContext false
        }

        try {
            socket.connect()
            activeSocket = socket

            // 3-Stufen AAP Handshake senden
            sendRawLocked(socket, AapProtocol.buildHandshake())
            delay(80)
            sendRawLocked(socket, AapProtocol.buildEnablePro2Features())
            delay(60)
            sendRawLocked(socket, AapProtocol.buildRequestNotifications())
            delay(40)
            sendRawLocked(socket, AapProtocol.buildRequestBleKeys())

            _status.value = AapConnectionStatus.Connected(device.address)
            startReadLoop(socket)
            true
        } catch (ce: CancellationException) {
            runCatching { socket.close() }
            throw ce
        } catch (ioe: IOException) {
            runCatching { socket.close() }
            activeSocket = null
            _status.value = AapConnectionStatus.BleFallbackOnly(
                reason = "AAP L2CAP PSM 0x1001 vom Bluetooth-Stack abgelehnt (${ioe.message ?: "IO-Fehler"}). " +
                    "Für direkte Steuerung ohne Root wird auf Pixel-Geräten Android 16 QPR3 (März 2026+) benötigt."
            )
            false
        }
    }

    suspend fun sendPacket(bytes: ByteArray): Boolean = withContext(ioDispatcher) {
        val socket = activeSocket ?: return@withContext false
        if (!socket.isConnected) return@withContext false
        writeMutex.withLock {
            try {
                sendRawLocked(socket, bytes)
                true
            } catch (_: IOException) {
                disconnect()
                false
            }
        }
    }

    fun disconnect() {
        readerJob?.cancel()
        readerJob = null
        runCatching { activeSocket?.close() }
        activeSocket = null
        if (_status.value !is AapConnectionStatus.BleFallbackOnly) {
            _status.value = AapConnectionStatus.Disconnected
        }
    }

    private fun sendRawLocked(socket: BluetoothSocket, bytes: ByteArray) {
        val out = socket.outputStream
        out.write(bytes)
        out.flush()
    }

    private fun startReadLoop(socket: BluetoothSocket) {
        readerJob?.cancel()
        readerJob = scope.launch(ioDispatcher) {
            val buffer = ByteArray(1024)
            try {
                val input = socket.inputStream
                while (isActive && socket.isConnected) {
                    val readCount = input.read(buffer)
                    if (readCount <= 0) break
                    val frame = buffer.copyOfRange(0, readCount)
                    val parsed = AapProtocol.parseIncomingPacket(frame)
                    if (parsed != null) {
                        _events.emit(parsed)
                    }
                }
            } catch (_: IOException) {
                // Verbindung regulär geschlossen oder Kopfhörer ins Case gelegt
            } finally {
                if (activeSocket === socket) {
                    runCatching { socket.close() }
                    activeSocket = null
                    _status.value = AapConnectionStatus.Disconnected
                }
            }
        }
    }

    private fun openClassicL2capSocket(device: BluetoothDevice, psm: Int): Result<BluetoothSocket> {
        // 1. Versuche verschlüsselten BR/EDR L2CAP Socket über HiddenApiBypass
        val secureAttempt = runCatching {
            HiddenApiBypass.invoke(
                BluetoothDevice::class.java,
                device,
                "createL2capSocket",
                psm
            ) as BluetoothSocket
        }
        if (secureAttempt.isSuccess) return secureAttempt

        // 2. Fallback auf createInsecureL2capSocket über HiddenApiBypass
        return runCatching {
            HiddenApiBypass.invoke(
                BluetoothDevice::class.java,
                device,
                "createInsecureL2capSocket",
                psm
            ) as BluetoothSocket
        }
    }
}
