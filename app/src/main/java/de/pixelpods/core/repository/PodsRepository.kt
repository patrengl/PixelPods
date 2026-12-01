package de.pixelpods.core.repository

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.telecom.TelecomManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.updateAll
import de.pixelpods.core.bluetooth.AapIncomingEvent
import de.pixelpods.core.bluetooth.AapL2capClient
import de.pixelpods.core.bluetooth.AapProtocol
import de.pixelpods.core.bluetooth.BleProximityScanner
import de.pixelpods.core.media.InEarMediaController
import de.pixelpods.core.media.MediaControlAction
import de.pixelpods.core.model.AapConnectionStatus
import de.pixelpods.core.model.CallEnhancerSettings
import de.pixelpods.core.model.MicrophoneMode
import de.pixelpods.core.model.NoiseControlMode
import de.pixelpods.core.model.PodsUiState
import de.pixelpods.core.telephony.HeadGestureDetector
import de.pixelpods.core.telephony.HeadGestureType
import de.pixelpods.core.telephony.PhoneCallPhase
import de.pixelpods.core.telephony.SmartCallSessionCoordinator
import de.pixelpods.ui.tile.NoiseControlTileService
import de.pixelpods.ui.widget.PodsGlanceWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Zentrales Repository für alle AirPods-Pro-2-Funktionen, Widget-Synchronisation und Telefonie.
 */
class PodsRepository(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val prefsStore = PodsPreferencesStore(appContext)
    private val aapClient = AapL2capClient(scope)
    private val bleScanner = BleProximityScanner(appContext)
    private val inEarController = InEarMediaController()
    private val callCoordinator = SmartCallSessionCoordinator()
    private val gestureDetector = HeadGestureDetector()

    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val telecomManager = appContext.getSystemService(TelecomManager::class.java)
    private val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)

    private val _state = MutableStateFlow(PodsUiState())
    val state: StateFlow<PodsUiState> = _state.asStateFlow()

    private var savedMediaVolumeBeforeDucking: Int? = null

    init {
        scope.launch {
            val saved = prefsStore.configFlow.first()
            val stemModes = NoiseControlMode.fromStemMask(saved.stemCycleMask).ifEmpty {
                setOf(NoiseControlMode.ANC, NoiseControlMode.ADAPTIVE, NoiseControlMode.TRANSPARENCY)
            }
            _state.update {
                it.copy(
                    noiseMode = saved.lastNoiseMode,
                    adaptiveNoiseStrength = saved.adaptiveNoiseStrength,
                    conversationAwarenessEnabled = saved.conversationAwarenessEnabled,
                    stemCycleModes = stemModes,
                    inEarAutoPauseEnabled = saved.inEarAutoPauseEnabled,
                    oneBudAncEnabled = saved.oneBudAncEnabled,
                    caseChargingSoundsEnabled = saved.caseChargingSoundsEnabled,
                    callSettings = saved.callSettings
                )
            }
        }

        // AAP Verbindungsstatus beobachten
        scope.launch {
            aapClient.status.collect { connStatus ->
                _state.update {
                    it.copy(
                        aapStatus = connStatus,
                        isClassicAudioConnected = connStatus is AapConnectionStatus.Connected ||
                            connStatus is AapConnectionStatus.BleFallbackOnly
                    )
                }
                if (connStatus is AapConnectionStatus.Connected) {
                    applyStoredPreferencesToPods()
                }
                refreshSystemSurfaces()
            }
        }

        // Eingehende AAP-Pakete verarbeiten
        scope.launch {
            aapClient.events.collect { event ->
                handleAapEvent(event)
            }
        }

        // BLE Proximity Beacons als schnellen Akku-/Deckel-Kanal beobachten
        scope.launch {
            bleScanner.detections.collect { detection ->
                _state.update { current ->
                    // Überschreibe 1%-genaue AAP-Batteriewerte nicht mit 10%-BLE-Schätzwerten, solange AAP aktiv ist
                    val updatedBattery = if (current.aapStatus is AapConnectionStatus.Connected &&
                        current.battery.isExactOnePercent
                    ) {
                        current.battery
                    } else {
                        detection.beacon.battery
                    }
                    current.copy(
                        battery = updatedBattery,
                        lastLidOpenCount = detection.beacon.lidFlipCount,
                        rssiDbm = detection.rssi
                    )
                }
                refreshSystemSurfaces()
            }
        }
    }

    fun hasBluetoothPermissions(): Boolean {
        val connectGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
        val scanGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.BLUETOOTH_SCAN
        ) == PackageManager.PERMISSION_GRANTED
        return connectGranted && scanGranted
    }

    @SuppressLint("MissingPermission")
    fun connectToPairedAirPods() {
        if (!hasBluetoothPermissions()) return
        bleScanner.startScanning(lowLatency = false)

        scope.launch {
            val adapter = bluetoothManager?.adapter ?: return@launch
            val connectedDevices = bluetoothManager.getConnectedDevices(BluetoothProfile.GATT) +
                adapter.bondedDevices.orEmpty().filter { isLikelyAirPods(it) && isClassicConnected(it) }

            val target = connectedDevices.firstOrNull { isLikelyAirPods(it) }
                ?: adapter.bondedDevices.orEmpty().firstOrNull { isLikelyAirPods(it) && isClassicConnected(it) }

            if (target != null) {
                aapClient.connect(target)
            }
        }
    }

    fun connectToDevice(device: BluetoothDevice) {
        if (!hasBluetoothPermissions()) return
        bleScanner.startScanning(lowLatency = false)
        scope.launch {
            aapClient.connect(device)
        }
    }

    fun onDeviceDisconnected() {
        aapClient.disconnect()
        inEarController.reset()
        gestureDetector.reset()
        _state.update {
            it.copy(
                aapStatus = AapConnectionStatus.Disconnected,
                isClassicAudioConnected = false,
                isSpeakingDetected = false
            )
        }
        scope.launch { refreshSystemSurfaces() }
    }

    /**
     * Sofortiger 1-Tap-Moduswechsel aus App, Homescreen-Widget oder Quick-Settings-Tile.
     */
    fun setNoiseControlMode(mode: NoiseControlMode) {
        _state.update { it.copy(noiseMode = mode) }
        scope.launch {
            prefsStore.saveLastNoiseMode(mode)
            aapClient.sendPacket(AapProtocol.buildNoiseControlCommand(mode))
            refreshSystemSurfaces()
        }
    }

    /**
     * Schaltet zum nächsten Modus im konfigurierten Stiel-Zyklus weiter (genutzt von Quick-Settings-Kachel).
     */
    fun cycleNoiseControlMode() {
        val currentState = _state.value
        val orderedCycle = NoiseControlMode.entries.filter { it in currentState.stemCycleModes }
            .ifEmpty { listOf(NoiseControlMode.ANC, NoiseControlMode.ADAPTIVE, NoiseControlMode.TRANSPARENCY) }
        val idx = orderedCycle.indexOf(currentState.noiseMode)
        val next = orderedCycle[(idx + 1) % orderedCycle.size]
        setNoiseControlMode(next)
    }

    fun setAdaptiveNoiseStrength(strength: Int) {
        val clamped = strength.coerceIn(0, 100)
        _state.update { it.copy(adaptiveNoiseStrength = clamped) }
        scope.launch {
            prefsStore.saveAdaptiveStrength(clamped)
            aapClient.sendPacket(AapProtocol.buildAdaptiveNoiseStrengthCommand(clamped))
        }
    }

    fun setConversationAwareness(enabled: Boolean) {
        _state.update { it.copy(conversationAwarenessEnabled = enabled) }
        scope.launch {
            prefsStore.saveConversationAwareness(enabled)
            aapClient.sendPacket(AapProtocol.buildConversationAwarenessCommand(enabled))
            refreshSystemSurfaces()
        }
    }

    fun toggleStemCycleMode(mode: NoiseControlMode) {
        val current = _state.value.stemCycleModes
        val updated = if (mode in current) {
            if (current.size <= 2) return // Mindestens 2 Modi erforderlich
            current - mode
        } else {
            current + mode
        }
        _state.update { it.copy(stemCycleModes = updated) }
        scope.launch {
            prefsStore.saveStemCycleModes(updated)
            aapClient.sendPacket(AapProtocol.buildStemLongPressCycleCommand(updated))
        }
    }

    fun setInEarAutoPause(enabled: Boolean) {
        _state.update { it.copy(inEarAutoPauseEnabled = enabled) }
        scope.launch { prefsStore.saveInEarAutoPause(enabled) }
    }

    fun setOneBudAnc(enabled: Boolean) {
        _state.update { it.copy(oneBudAncEnabled = enabled) }
        scope.launch {
            prefsStore.saveOneBudAnc(enabled)
            aapClient.sendPacket(AapProtocol.buildOneBudAncCommand(enabled))
        }
    }

    fun setCaseChargingSounds(enabled: Boolean) {
        _state.update { it.copy(caseChargingSoundsEnabled = enabled) }
        scope.launch {
            prefsStore.saveCaseChargingSounds(enabled)
            aapClient.sendPacket(AapProtocol.buildCaseChargingSoundsCommand(enabled))
        }
    }

    fun updateCallEnhancerSettings(newSettings: CallEnhancerSettings) {
        _state.update { it.copy(callSettings = newSettings) }
        scope.launch {
            prefsStore.saveCallSettings(newSettings)
            aapClient.sendPacket(AapProtocol.buildMicrophoneModeCommand(newSettings.preferredMicMode))
            aapClient.sendPacket(AapProtocol.buildCallControlsCommand(newSettings.singlePressMuteInCall))
            aapClient.sendPacket(
                AapProtocol.buildHeadphoneCallAccommodationCommand(
                    enablePhoneVoiceClarity = newSettings.enableCallVoiceBoost
                )
            )
            refreshSystemSurfaces()
        }
    }

    fun setPreferredMicrophone(mode: MicrophoneMode) {
        updateCallEnhancerSettings(_state.value.callSettings.copy(preferredMicMode = mode))
    }

    /**
     * Aufgerufen vom PodsForegroundService, wenn sich Telefonie- oder VoIP-Modus ändert.
     */
    fun onPhoneCallPhaseUpdated(phase: PhoneCallPhase) {
        val current = _state.value
        val packets = callCoordinator.onCallPhaseChanged(
            newPhase = phase,
            currentNoiseMode = current.noiseMode,
            currentConversationAwareness = current.conversationAwarenessEnabled,
            settings = current.callSettings
        )
        if (phase != PhoneCallPhase.RINGING) {
            gestureDetector.reset()
        }
        _state.update {
            it.copy(
                isCallActive = phase == PhoneCallPhase.ACTIVE_CALL,
                isPhoneRinging = phase == PhoneCallPhase.RINGING
            )
        }
        scope.launch {
            for (pkt in packets) {
                aapClient.sendPacket(pkt)
            }
            refreshSystemSurfaces()
        }
    }

    private suspend fun applyStoredPreferencesToPods() {
        val s = _state.value
        if (s.stemCycleModes.size >= 2) {
            aapClient.sendPacket(AapProtocol.buildStemLongPressCycleCommand(s.stemCycleModes))
        }
        aapClient.sendPacket(AapProtocol.buildMicrophoneModeCommand(s.callSettings.preferredMicMode))
        aapClient.sendPacket(AapProtocol.buildOneBudAncCommand(s.oneBudAncEnabled))
        aapClient.sendPacket(AapProtocol.buildCallControlsCommand(s.callSettings.singlePressMuteInCall))
        if (s.callSettings.enableCallVoiceBoost) {
            aapClient.sendPacket(
                AapProtocol.buildHeadphoneCallAccommodationCommand(enablePhoneVoiceClarity = true)
            )
        }
    }

    private suspend fun handleAapEvent(event: AapIncomingEvent) {
        when (event) {
            AapIncomingEvent.HandshakeAck -> Unit

            is AapIncomingEvent.BatteryUpdate -> {
                _state.update { it.copy(battery = event.battery) }
                refreshSystemSurfaces()
            }

            is AapIncomingEvent.NoiseModeChanged -> {
                _state.update { it.copy(noiseMode = event.mode) }
                if (!_state.value.isCallActive) {
                    prefsStore.saveLastNoiseMode(event.mode)
                }
                refreshSystemSurfaces()
            }

            is AapIncomingEvent.ConversationAwarenessStateChanged -> {
                _state.update { it.copy(conversationAwarenessEnabled = event.enabled) }
                refreshSystemSurfaces()
            }

            is AapIncomingEvent.ConversationDuckingEvent -> {
                _state.update { it.copy(isSpeakingDetected = event.isSpeaking) }
                handleMediaDuckingForConversation(event.levelByte)
            }

            is AapIncomingEvent.AdaptiveNoiseStrengthChanged -> {
                _state.update { it.copy(adaptiveNoiseStrength = event.strengthPercent) }
            }

            is AapIncomingEvent.StemCycleChanged -> {
                _state.update { it.copy(stemCycleModes = event.modes) }
            }

            is AapIncomingEvent.MicrophoneModeChanged -> {
                _state.update {
                    it.copy(callSettings = it.callSettings.copy(preferredMicMode = event.mode))
                }
                refreshSystemSurfaces()
            }

            is AapIncomingEvent.EarDetectionUpdate -> {
                val s = _state.value
                _state.update {
                    it.copy(
                        primaryPlacement = event.primary,
                        secondaryPlacement = event.secondary
                    )
                }
                val action = inEarController.onPlacementChanged(
                    primary = event.primary,
                    secondary = event.secondary,
                    autoPauseEnabled = s.inEarAutoPauseEnabled,
                    isMediaCurrentlyPlaying = audioManager?.isMusicActive == true
                )
                dispatchMediaAction(action)
            }

            is AapIncomingEvent.MetadataReceived -> {
                _state.update { it.copy(metadata = event.metadata) }
            }

            is AapIncomingEvent.HeadTrackingSample -> {
                if (_state.value.isPhoneRinging && _state.value.callSettings.headGesturesForCalls) {
                    val detected = gestureDetector.onSample(
                        pitchRaw = event.pitchRaw,
                        yawRaw = event.yawRaw,
                        timestampMs = SystemClock.elapsedRealtime()
                    )
                    if (detected != null) {
                        handleRingingHeadGesture(detected.type)
                    }
                }
            }

            is AapIncomingEvent.BleKeysReceived -> Unit
            is AapIncomingEvent.UnknownPacket -> Unit
        }
    }

    private fun handleMediaDuckingForConversation(levelByte: Int) {
        val am = audioManager ?: return
        if (_state.value.isCallActive) return

        when {
            levelByte in 1..2 -> {
                val currentVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (savedMediaVolumeBeforeDucking == null && currentVol > 2) {
                    savedMediaVolumeBeforeDucking = currentVol
                    val ducked = (currentVol * 0.25f).toInt().coerceAtLeast(1)
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, ducked, 0)
                }
            }
            levelByte == 3 || levelByte >= 8 -> {
                savedMediaVolumeBeforeDucking?.let { original ->
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, original, 0)
                    savedMediaVolumeBeforeDucking = null
                }
            }
        }
    }

    private fun dispatchMediaAction(action: MediaControlAction?) {
        val am = audioManager ?: return
        val keyCode = when (action) {
            MediaControlAction.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaControlAction.RESUME -> KeyEvent.KEYCODE_MEDIA_PLAY
            null -> return
        }
        val now = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    @SuppressLint("MissingPermission")
    private fun handleRingingHeadGesture(type: HeadGestureType) {
        val hasAnswerPerm = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ANSWER_PHONE_CALLS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasAnswerPerm) return

        runCatching {
            when (type) {
                HeadGestureType.NOD_ACCEPT -> telecomManager?.acceptRingingCall()
                HeadGestureType.SHAKE_REJECT -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        @Suppress("DEPRECATION")
                        telecomManager?.endCall()
                    }
                }
            }
        }
    }

    private suspend fun refreshSystemSurfaces() {
        runCatching {
            PodsGlanceWidget().updateAll(appContext)
        }
        runCatching {
            TileService.requestListeningState(
                appContext,
                ComponentName(appContext, NoiseControlTileService::class.java)
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun isLikelyAirPods(device: BluetoothDevice): Boolean {
        val name = device.name.orEmpty().lowercase()
        if ("airpods" in name || "pro" in name) return true
        val uuids = device.uuids?.map { it.uuid.toString().lowercase() }.orEmpty()
        return uuids.any { it.startsWith("74ec2172-0bad-4d01-8f77-997b2be0722a") }
    }

    private fun isClassicConnected(device: BluetoothDevice): Boolean {
        return runCatching {
            val method = BluetoothDevice::class.java.getMethod("isConnected")
            method.invoke(device) as? Boolean ?: false
        }.getOrDefault(false)
    }
}
