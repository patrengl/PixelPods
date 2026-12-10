package de.pixelpods.core.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.Build
import android.os.ParcelUuid
import de.pixelpods.core.model.AapConnectionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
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
import kotlinx.coroutines.withTimeout
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Verwaltet die direkte Bluetooth-Classic-L2CAP-Verbindung zum Apple Accessory Protocol (PSM 0x1001).
 *
 * Auf dem Google Pixel 8 Pro funktioniert dies ab Android 16 QPR3 (März 2026) bzw. Android 17
 * komplett ohne Root-Rechte (über `BluetoothSocketSettings`, Hidden-API-L2CAP-Fabrik oder Konstruktor-Fallback).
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
                HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/")
            }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun connect(
        device: BluetoothDevice,
        adapter: BluetoothAdapter? = null
    ): Boolean = withContext(ioDispatcher) {
        disconnect()
        _status.value = AapConnectionStatus.Connecting

        val socketResult = openClassicL2capSocket(device, AapProtocol.PSM_AAP, adapter)
        val socket = socketResult.getOrElse { err ->
            _status.value = AapConnectionStatus.BleFallbackOnly(
                reason = "L2CAP-Fabrik nicht erreichbar (${err.javaClass.simpleName}). " +
                    "Bitte prüfe Android 16 QPR3+ / Android 17 Update auf dem Pixel 8 Pro."
            )
            return@withContext false
        }

        try {
            connectWithTimeout(socket, device, CONNECT_TIMEOUT_MS)
            activeSocket = socket

            // Lese-Loop ZUERST starten, damit frühe ACKs, Akku-Pakete und 0x0031-Keys nicht verpasst werden!
            startReadLoop(socket)

            // AAP-Initialisierungssequenz unter Write-Lock senden
            writeMutex.withLock {
                sendRawLocked(socket, AapProtocol.buildHandshake())
                delay(60)
                sendRawLocked(socket, AapProtocol.buildRequestNotificationsCompat())
                delay(30)
                sendRawLocked(socket, AapProtocol.buildRequestNotifications())
                delay(30)
                sendRawLocked(socket, AapProtocol.buildEnablePro2Features())
                delay(30)
                sendRawLocked(socket, AapProtocol.buildRequestBleKeys())
            }

            _status.value = AapConnectionStatus.Connected(device.address)
            true
        } catch (tce: TimeoutCancellationException) {
            runCatching { socket.close() }
            if (activeSocket === socket) activeSocket = null
            _status.value = AapConnectionStatus.BleFallbackOnly(
                reason = "Zeitüberschreitung beim L2CAP-Verbindungsaufbau (${tce.message ?: "Timeout"})."
            )
            false
        } catch (ce: CancellationException) {
            runCatching { socket.close() }
            if (activeSocket === socket) activeSocket = null
            throw ce
        } catch (ioe: IOException) {
            runCatching { socket.close() }
            if (activeSocket === socket) activeSocket = null
            _status.value = AapConnectionStatus.BleFallbackOnly(
                reason = "AAP L2CAP PSM 0x1001 vom Bluetooth-Stack abgelehnt (${ioe.message ?: "IO-Fehler"}). " +
                    "Für direkte Steuerung ohne Root wird auf Pixel-Geräten Android 16 QPR3 (März 2026+) benötigt."
            )
            false
        }
    }

    suspend fun requestBleKeys(): Boolean = sendPacket(AapProtocol.buildRequestBleKeys())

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

    @SuppressLint("MissingPermission")
    private suspend fun connectWithTimeout(
        socket: BluetoothSocket,
        device: BluetoothDevice,
        timeoutMs: Long
    ) {
        val result = CompletableDeferred<Result<Unit>>()
        val cancelled = AtomicBoolean(false)
        val connectThread = Thread(
            {
                val outcome = runCatching { socket.connect() }
                result.complete(outcome)
                if (cancelled.get() && outcome.isSuccess) {
                    runCatching { socket.close() }
                }
            },
            "AAP-L2CAP-connect-${device.address}"
        ).apply {
            isDaemon = true
            start()
        }

        try {
            withTimeout(timeoutMs) {
                result.await().getOrThrow()
            }
        } catch (e: Exception) {
            cancelled.set(true)
            runCatching { socket.close() }
            connectThread.interrupt()
            throw e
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
            val buffer = ByteArray(2048)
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

    @SuppressLint("MissingPermission")
    private fun openClassicL2capSocket(
        device: BluetoothDevice,
        psm: Int,
        adapter: BluetoothAdapter?
    ): Result<BluetoothSocket> {
        // Tier 1: Offizielle Android-17+-API über BluetoothSocketSettings
        tryPublicSocketSettingsApi(device, psm)?.let { return Result.success(it) }

        // Tier 2: Hidden-API via HiddenApiBypass — createInsecureL2capSocket zuerst (CAPod-verifiziert auf Pixel)
        val insecureAttempt = runCatching {
            HiddenApiBypass.invoke(
                BluetoothDevice::class.java,
                device,
                "createInsecureL2capSocket",
                psm
            ) as BluetoothSocket
        }
        if (insecureAttempt.isSuccess) return insecureAttempt

        val secureAttempt = runCatching {
            HiddenApiBypass.invoke(
                BluetoothDevice::class.java,
                device,
                "createL2capSocket",
                psm
            ) as BluetoothSocket
        }
        if (secureAttempt.isSuccess) return secureAttempt

        // Tier 3: Direkter BluetoothSocket-Konstruktor-Fallback (z. B. A16 QPR3 Konstruktor-Signaturen)
        return tryDirectSocketConstructors(device, psm, adapter)
    }

    @SuppressLint("MissingPermission")
    private fun tryPublicSocketSettingsApi(device: BluetoothDevice, psm: Int): BluetoothSocket? {
        return runCatching {
            val settingsClass = Class.forName("android.bluetooth.BluetoothSocketSettings")
            val builderClass = Class.forName("android.bluetooth.BluetoothSocketSettings\$Builder")
            val builder = builderClass.getDeclaredConstructor().newInstance()
            builderClass.getMethod("setSocketType", Int::class.javaPrimitiveType).invoke(builder, TYPE_L2CAP)
            builderClass.getMethod("setL2capPsm", Int::class.javaPrimitiveType).invoke(builder, psm)
            builderClass.getMethod("setAuthenticationRequired", Boolean::class.javaPrimitiveType).invoke(builder, false)
            builderClass.getMethod("setEncryptionRequired", Boolean::class.javaPrimitiveType).invoke(builder, false)
            val settings = builderClass.getMethod("build").invoke(builder)
            val createMethod = BluetoothDevice::class.java.getMethod("createUsingSocketSettings", settingsClass)
            createMethod.invoke(device, settings) as BluetoothSocket
        }.getOrNull()
    }

    private fun tryDirectSocketConstructors(
        device: BluetoothDevice,
        psm: Int,
        adapter: BluetoothAdapter?
    ): Result<BluetoothSocket> {
        val uuid = ParcelUuid.fromString(APPLE_AAP_SERVICE_UUID)
        val constructorSpecs = buildList<Array<Any>> {
            if (adapter != null) {
                add(arrayOf(adapter, device, TYPE_L2CAP, true, true, psm, uuid))
            }
            add(arrayOf(device, TYPE_L2CAP, true, true, psm, uuid))
            add(arrayOf(device, TYPE_L2CAP, 1, true, true, psm, uuid))
            add(arrayOf(TYPE_L2CAP, 1, true, true, device, psm, uuid))
            add(arrayOf(TYPE_L2CAP, true, true, device, psm, uuid))
        }

        var lastError: Throwable? = null
        for (params in constructorSpecs) {
            val attempt = runCatching {
                val paramTypes = params.map { it::class.javaPrimitiveType ?: it::class.java }.toTypedArray()
                val ctor = BluetoothSocket::class.java.getDeclaredConstructor(*paramTypes)
                ctor.isAccessible = true
                ctor.newInstance(*params) as BluetoothSocket
            }
            if (attempt.isSuccess) return attempt
            lastError = attempt.exceptionOrNull()
        }

        return Result.failure(
            lastError ?: IllegalStateException("Kein passender L2CAP-BluetoothSocket-Konstruktor gefunden")
        )
    }

    companion object {
        private const val TYPE_L2CAP = 3
        private const val CONNECT_TIMEOUT_MS = 5_000L
        private const val APPLE_AAP_SERVICE_UUID = "74ec2172-0bad-4d01-8f77-997b2be0722a"
    }
}
