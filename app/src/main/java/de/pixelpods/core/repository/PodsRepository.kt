package de.pixelpods.core.repository

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanResult
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.telecom.TelecomManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.updateAll
import de.pixelpods.core.bluetooth.AapIncomingEvent
import de.pixelpods.core.bluetooth.AapL2capClient
import de.pixelpods.core.bluetooth.AapProtocol
import de.pixelpods.core.bluetooth.BatteryStateMerger
import de.pixelpods.core.bluetooth.BleDetectedPods
import de.pixelpods.core.bluetooth.BleProximityScanner
import de.pixelpods.core.media.InEarMediaController
import de.pixelpods.core.media.MediaControlAction
import de.pixelpods.core.model.AapConnectionStatus
import de.pixelpods.core.model.CallEnhancerSettings
import de.pixelpods.core.model.CaseLidState
import de.pixelpods.core.model.MicrophoneMode
import de.pixelpods.core.model.NoiseControlMode
import de.pixelpods.core.model.PodsBatteryState
import de.pixelpods.core.model.PodsUiState
import de.pixelpods.core.service.PodsForegroundService
import de.pixelpods.core.telephony.HeadGestureDetector
import de.pixelpods.core.telephony.HeadGestureType
import de.pixelpods.core.telephony.HeadMotionTracker
import de.pixelpods.core.telephony.PhoneCallPhase
import de.pixelpods.core.telephony.SmartCallSessionCoordinator
import de.pixelpods.ui.tile.ConversationAwarenessTileService
import de.pixelpods.ui.tile.NoiseControlTileService
import de.pixelpods.ui.tile.PodsControlDialogTileService
import de.pixelpods.ui.widget.PodsGlanceWidget
import de.pixelpods.ui.widget.PodsMini1x1GlanceWidget
import de.pixelpods.ui.widget.PodsSquare2x2GlanceWidget
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Zentrales Repository für alle AirPods-Pro-2-Funktionen, IRK/AES-gesicherte Closed-Case-Akkuanzeige,
 * Widget-Synchronisation, Kopfbewegungstracking und Telefonie.
 */
class PodsRepository(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val prefsStore = PodsPreferencesStore(appContext)
    private val aapClient = AapL2capClient(scope)
    private val bleScanner = BleProximityScanner(appContext)
    private val inEarController = InEarMediaController()
    private val callCoordinator = SmartCallSessionCoordinator()
    private val gestureDetector = HeadGestureDetector()
    private val previewGestureDetector = HeadGestureDetector()
    private val headMotionTracker = HeadMotionTracker()

    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val telecomManager = appContext.getSystemService(TelecomManager::class.java)
    private val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)

    private val _state = MutableStateFlow(PodsUiState())
    val state: StateFlow<PodsUiState> = _state.asStateFlow()

    private val initCompleted = CompletableDeferred<Unit>()
    private var lastExactBatteryMonoMs: Long = -1_000_000L
    private var savedMediaVolumeBeforeDucking: Int? = null
    private var keyRetryJob: Job? = null

    @Volatile
    private var isHeadTrackingPreviewActive = false
    private var lastMotionUiEmitMonoMs = 0L

    init {
        scope.launch {
            val saved = prefsStore.configFlow.first()
            bleScanner.updateKeys(saved.irkBytes, saved.encKeyBytes)

            val stemModes = NoiseControlMode.fromStemMask(saved.stemCycleMask).ifEmpty {
                setOf(NoiseControlMode.ANC, NoiseControlMode.ADAPTIVE, NoiseControlMode.TRANSPARENCY)
            }
            if (saved.cachedBattery.isExactOnePercent) {
                lastExactBatteryMonoMs = SystemClock.elapsedRealtime()
            }

            _state.update {
                it.copy(
                    hasBleKeys = saved.irkBytes != null && saved.encKeyBytes != null,
                    battery = saved.cachedBattery,
                    lastBatteryUpdateEpochMs = saved.lastBatteryEpochMs,
                    noiseMode = saved.lastNoiseMode,
                    adaptiveNoiseStrength = saved.adaptiveNoiseStrength,
                    conversationAwarenessEnabled = saved.conversationAwarenessEnabled,
                    stemCycleModes = stemModes,
                    inEarAutoPauseEnabled = saved.inEarAutoPauseEnabled,
                    oneBudAncEnabled = saved.oneBudAncEnabled,
                    caseChargingSoundsEnabled = saved.caseChargingSoundsEnabled,
                    callSettings = saved.callSettings,
                    headMotion = it.headMotion.copy(
                        useAlternatePacket = saved.useAlternateHeadTrackingPacket
                    )
                )
            }
            initCompleted.complete(Unit)

            if (hasBluetoothPermissions()) {
                bleScanner.registerPassiveClosedCaseScan(force = false)
            }
            refreshSystemSurfaces()
        }

        // AAP Verbindungsstatus beobachten
        scope.launch {
            aapClient.status.collect { connStatus ->
                keyRetryJob?.cancel()
                keyRetryJob = null

                _state.update { cur ->
                    cur.copy(
                        aapStatus = connStatus,
                        isClassicAudioConnected = connStatus is AapConnectionStatus.Connected ||
                            connStatus is AapConnectionStatus.BleFallbackOnly,
                        headMotion = if (connStatus is AapConnectionStatus.Disconnected) {
                            cur.headMotion.copy(isStreaming = false, isCalibrated = false)
                        } else {
                            cur.headMotion
                        }
                    )
                }
                if (connStatus is AapConnectionStatus.Connected) {
                    applyStoredPreferencesToPods()
                    if (!_state.value.hasBleKeys) {
                        keyRetryJob = scope.launch {
                            delay(1500)
                            if (_state.value.aapStatus is AapConnectionStatus.Connected &&
                                !_state.value.hasBleKeys
                            ) {
                                aapClient.requestBleKeys()
                            }
                        }
                    }
                } else if (connStatus is AapConnectionStatus.Disconnected) {
                    isHeadTrackingPreviewActive = false
                    headMotionTracker.reset()
                    previewGestureDetector.reset()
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

        // Aktive BLE Proximity Beacons beobachten
        scope.launch {
            bleScanner.detections.collect { detection ->
                applyBleDetection(detection)
                refreshSystemSurfaces()
            }
        }

        // BLE-Scanner-Diagnose beobachten
        scope.launch {
            bleScanner.diagnostics.collect { diag ->
                _state.update { it.copy(bleDiagnostics = diag) }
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
    fun isAnyAirPodsClassicConnected(): Boolean {
        if (!hasBluetoothPermissions()) return false
        val adapter = bluetoothManager?.adapter ?: return false
        return adapter.bondedDevices.orEmpty().any { isLikelyAirPods(it) && isClassicConnected(it) }
    }

    fun ensureBackgroundClosedCaseMonitoring() {
        if (!hasBluetoothPermissions()) return
        scope.launch {
            initCompleted.await()
            bleScanner.registerPassiveClosedCaseScan(force = false)
        }
    }

    fun onAppForegrounded() {
        if (!hasBluetoothPermissions()) return
        bleScanner.registerPassiveClosedCaseScan(force = false)
        bleScanner.startScanning(lowLatency = true)
        val status = _state.value.aapStatus
        if (status !is AapConnectionStatus.Connected && status !is AapConnectionStatus.Connecting) {
            connectToPairedAirPods(startForegroundServiceIfConnected = true)
        }
    }

    fun onAppBackgrounded() {
        setHeadTrackingPreviewActive(false)
        if (_state.value.aapStatus !is AapConnectionStatus.Connected) {
            bleScanner.stopActiveScanningKeepPassive()
        }
    }

    fun forceBleRescan() {
        if (!hasBluetoothPermissions()) return
        bleScanner.forceActiveScanPulse()
        bleScanner.registerPassiveClosedCaseScan(force = true)
    }

    fun onBluetoothStateChanged(enabled: Boolean) {
        if (!hasBluetoothPermissions()) return
        bleScanner.onBluetoothAdapterStateChanged(enabled)
    }

    /**
     * Verarbeitet im Hintergrund empfangene Hardware-gefilterte BLE-Pakete (z. B. vom
     * geschlossenen AirPods-Pro-2-Case in der Tasche oder auf dem Ladepad).
     */
    fun onPassiveBleScanResults(results: List<ScanResult>, onComplete: () -> Unit) {
        scope.launch {
            try {
                initCompleted.await()
                var anyUpdated = false
                for (result in results) {
                    val detected = bleScanner.processScanResult(result)
                    if (detected != null) {
                        applyBleDetection(detected)
                        anyUpdated = true
                    }
                }
                if (anyUpdated) {
                    refreshSystemSurfaces()
                }
            } finally {
                onComplete()
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToPairedAirPods(startForegroundServiceIfConnected: Boolean = true) {
        if (!hasBluetoothPermissions()) return
        bleScanner.startScanning(lowLatency = true)

        scope.launch {
            initCompleted.await()
            val curStatus = _state.value.aapStatus
            if (curStatus is AapConnectionStatus.Connected || curStatus is AapConnectionStatus.Connecting) {
                return@launch
            }

            val adapter = bluetoothManager?.adapter ?: return@launch
            val connectedDevices = bluetoothManager.getConnectedDevices(BluetoothProfile.GATT) +
                adapter.bondedDevices.orEmpty().filter { isLikelyAirPods(it) && isClassicConnected(it) }

            val target = connectedDevices.firstOrNull { isLikelyAirPods(it) }
                ?: adapter.bondedDevices.orEmpty().firstOrNull { isLikelyAirPods(it) && isClassicConnected(it) }

            if (target != null) {
                if (startForegroundServiceIfConnected && isClassicConnected(target)) {
                    PodsForegroundService.startOrConnect(appContext)
                }
                aapClient.connect(target, adapter)
            }
        }
    }

    fun connectToDevice(device: BluetoothDevice) {
        if (!hasBluetoothPermissions()) return
        bleScanner.startScanning(lowLatency = false)
        scope.launch {
            initCompleted.await()
            val curStatus = _state.value.aapStatus
            if (curStatus is AapConnectionStatus.Connected || curStatus is AapConnectionStatus.Connecting) {
                return@launch
            }
            aapClient.connect(device, bluetoothManager?.adapter)
        }
    }

    fun onDeviceDisconnected() {
        aapClient.disconnect()
        // WICHTIG: Aktiven High-Duty-Scan beenden, aber passiven Hardware-BLE-Scan für das
        // geschlossene AirPods-Pro-2-Case weiterlaufen lassen!
        bleScanner.stopActiveScanningKeepPassive()
        inEarController.reset()
        gestureDetector.reset()
        previewGestureDetector.reset()
        headMotionTracker.reset()
        isHeadTrackingPreviewActive = false
        _state.update { cur ->
            cur.copy(
                aapStatus = AapConnectionStatus.Disconnected,
                isClassicAudioConnected = false,
                isSpeakingDetected = false,
                headMotion = cur.headMotion.copy(
                    isStreaming = false,
                    isCalibrated = false
                )
            )
        }
        scope.launch { refreshSystemSurfaces() }
    }

    fun setHeadTrackingPreviewActive(active: Boolean) {
        if (isHeadTrackingPreviewActive == active) return
        isHeadTrackingPreviewActive = active
        if (active) {
            headMotionTracker.reset()
            previewGestureDetector.reset()
            lastMotionUiEmitMonoMs = 0L
            _state.update { cur ->
                cur.copy(
                    headMotion = cur.headMotion.copy(
                        isStreaming = cur.aapStatus is AapConnectionStatus.Connected,
                        isCalibrated = false,
                        pitchDeg = 0f,
                        yawDeg = 0f,
                        rollDeg = 0f,
                        horizontalAccel = 0f,
                        verticalAccel = 0f,
                        sampleCount = 0L,
                        lastGesture = null,
                        accelHistory = emptyList()
                    )
                )
            }
            if (_state.value.aapStatus is AapConnectionStatus.Connected) {
                val useAlt = _state.value.headMotion.useAlternatePacket
                val cmd = if (useAlt) {
                    AapProtocol.buildAlternateStartHeadTrackingCommand()
                } else {
                    AapProtocol.buildStartHeadTrackingCommand()
                }
                scope.launch { aapClient.sendPacket(cmd) }
            }
        } else {
            headMotionTracker.reset()
            previewGestureDetector.reset()
            _state.update { cur ->
                cur.copy(
                    headMotion = cur.headMotion.copy(
                        isStreaming = false,
                        isCalibrated = false
                    )
                )
            }
            if (!_state.value.isPhoneRinging && _state.value.aapStatus is AapConnectionStatus.Connected) {
                val useAlt = _state.value.headMotion.useAlternatePacket
                val cmd = if (useAlt) {
                    AapProtocol.buildAlternateStopHeadTrackingCommand()
                } else {
                    AapProtocol.buildStopHeadTrackingCommand()
                }
                scope.launch { aapClient.sendPacket(cmd) }
            }
        }
    }

    fun recalibrateHeadMotion() {
        headMotionTracker.recalibrate()
        previewGestureDetector.reset()
        lastMotionUiEmitMonoMs = 0L
        _state.update { cur ->
            cur.copy(
                headMotion = cur.headMotion.copy(
                    isCalibrated = false,
                    pitchDeg = 0f,
                    yawDeg = 0f,
                    rollDeg = 0f,
                    lastGesture = null
                )
            )
        }
    }

    fun setUseAlternateHeadTrackingPacket(useAlternate: Boolean) {
        val prev = _state.value.headMotion.useAlternatePacket
        if (prev == useAlternate) return
        _state.update { cur ->
            cur.copy(headMotion = cur.headMotion.copy(useAlternatePacket = useAlternate))
        }
        scope.launch {
            prefsStore.saveUseAlternateHeadTrackingPacket(useAlternate)
            if (isHeadTrackingPreviewActive && _state.value.aapStatus is AapConnectionStatus.Connected) {
                val stopOld = if (prev) {
                    AapProtocol.buildAlternateStopHeadTrackingCommand()
                } else {
                    AapProtocol.buildStopHeadTrackingCommand()
                }
                val startNew = if (useAlternate) {
                    AapProtocol.buildAlternateStartHeadTrackingCommand()
                } else {
                    AapProtocol.buildStartHeadTrackingCommand()
                }
                aapClient.sendPacket(stopOld)
                delay(40)
                aapClient.sendPacket(startNew)
            }
        }
    }

    fun setNoiseControlMode(mode: NoiseControlMode) {
        _state.update { it.copy(noiseMode = mode) }
        scope.launch {
            prefsStore.saveLastNoiseMode(mode)
            aapClient.sendPacket(AapProtocol.buildNoiseControlCommand(mode))
            refreshSystemSurfaces()
        }
    }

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
            if (current.size <= 2) return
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

    fun onPhoneCallPhaseUpdated(phase: PhoneCallPhase) {
        val current = _state.value
        val packets = callCoordinator.onCallPhaseChanged(
            newPhase = phase,
            currentNoiseMode = current.noiseMode,
            currentConversationAwareness = current.conversationAwarenessEnabled,
            settings = current.callSettings
        )
        if (phase == PhoneCallPhase.RINGING && !isHeadTrackingPreviewActive) {
            headMotionTracker.reset()
            gestureDetector.reset()
        } else if (phase != PhoneCallPhase.RINGING) {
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
                if (isHeadTrackingPreviewActive && pkt.size >= 6 && pkt[4] == 0x17.toByte() && phase != PhoneCallPhase.RINGING) {
                    continue
                }
                aapClient.sendPacket(pkt)
            }
            refreshSystemSurfaces()
        }
    }

    private suspend fun applyBleDetection(detection: BleDetectedPods) {
        // Während AAP aktiv verbunden ist, akzeptieren wir aus BLE nur IRK-verifizierte Pakete
        // (damit z. B. das geschlossene Ladecase seinen eigenen Akkustand weiter melden kann,
        // während die Ohrhörer im Ohr sind!).
        val currentStatus = _state.value.aapStatus
        if (currentStatus is AapConnectionStatus.Connected &&
            _state.value.hasBleKeys &&
            !detection.verifiedByIrk
        ) {
            return
        }

        mergeAndPersistBattery(
            incoming = detection.beacon.battery,
            lidState = detection.beacon.lidState,
            lidFlipCount = detection.beacon.lidFlipCount,
            rssi = detection.rssi
        )
    }

    private suspend fun mergeAndPersistBattery(
        incoming: PodsBatteryState,
        lidState: CaseLidState? = null,
        lidFlipCount: Int? = null,
        rssi: Int? = null
    ) {
        val nowMono = SystemClock.elapsedRealtime()
        val nowEpoch = System.currentTimeMillis()
        val prev = _state.value.battery

        val merged = BatteryStateMerger.merge(
            previous = prev,
            incoming = incoming,
            previousExactTimestampMs = lastExactBatteryMonoMs,
            nowMs = nowMono
        )
        if (incoming.isExactOnePercent) {
            lastExactBatteryMonoMs = nowMono
        }

        _state.update { cur ->
            cur.copy(
                battery = merged,
                lastBatteryUpdateEpochMs = nowEpoch,
                lidState = lidState?.takeIf { it != CaseLidState.UNKNOWN } ?: cur.lidState,
                lastLidOpenCount = lidFlipCount ?: cur.lastLidOpenCount,
                rssiDbm = rssi ?: cur.rssiDbm
            )
        }
        prefsStore.saveCachedBattery(merged, nowEpoch)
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
                mergeAndPersistBattery(incoming = event.battery)
                refreshSystemSurfaces()
            }

            is AapIncomingEvent.BleKeysReceived -> {
                if (event.irk != null || event.encKey != null) {
                    prefsStore.saveBleKeys(event.irk, event.encKey)
                    val latest = prefsStore.configFlow.first()
                    bleScanner.updateKeys(latest.irkBytes, latest.encKeyBytes)
                    _state.update {
                        it.copy(hasBleKeys = latest.irkBytes != null && latest.encKeyBytes != null)
                    }
                    bleScanner.registerPassiveClosedCaseScan(force = true)
                    refreshSystemSurfaces()
                }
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
                val nowMono = SystemClock.elapsedRealtime()
                val frame = headMotionTracker.onSample(
                    o1 = event.pitchRaw,
                    o2 = event.yawRaw,
                    o3 = event.rollRaw,
                    horizontalAccel = event.horizontalAccel,
                    verticalAccel = event.verticalAccel
                )

                val shouldDetectCallGesture = _state.value.isPhoneRinging &&
                    _state.value.callSettings.headGesturesForCalls
                if (shouldDetectCallGesture && frame.isCalibrated) {
                    val detectedCall = gestureDetector.onSample(
                        pitchRaw = frame.pitchDeltaRaw,
                        yawRaw = frame.yawDeltaRaw,
                        timestampMs = nowMono
                    )
                    if (detectedCall != null) {
                        handleRingingHeadGesture(detectedCall.type)
                    }
                }

                if (isHeadTrackingPreviewActive) {
                    val previewDetected = if (frame.isCalibrated) {
                        previewGestureDetector.onSample(
                            pitchRaw = frame.pitchDeltaRaw,
                            yawRaw = frame.yawDeltaRaw,
                            timestampMs = nowMono
                        )
                    } else {
                        null
                    }
                    if (previewDetected != null || nowMono - lastMotionUiEmitMonoMs >= 33L) {
                        lastMotionUiEmitMonoMs = nowMono
                        _state.update { cur ->
                            cur.copy(
                                headMotion = cur.headMotion.copy(
                                    isStreaming = true,
                                    isCalibrated = frame.isCalibrated,
                                    pitchDeg = frame.pitchDeg,
                                    yawDeg = frame.yawDeg,
                                    rollDeg = frame.rollDeg,
                                    horizontalAccel = frame.horizontalAccel,
                                    verticalAccel = frame.verticalAccel,
                                    sampleCount = frame.sampleCount,
                                    lastGesture = previewDetected?.type ?: cur.headMotion.lastGesture,
                                    lastGestureTimestampMs = if (previewDetected != null) {
                                        System.currentTimeMillis()
                                    } else {
                                        cur.headMotion.lastGestureTimestampMs
                                    },
                                    accelHistory = frame.accelHistory
                                )
                            )
                        }
                    }
                }
            }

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
            @Suppress("DEPRECATION")
            when (type) {
                HeadGestureType.NOD_ACCEPT -> telecomManager?.acceptRingingCall()
                HeadGestureType.SHAKE_REJECT -> telecomManager?.endCall()
            }
        }
    }

    private suspend fun refreshSystemSurfaces() {
        runCatching { PodsGlanceWidget().updateAll(appContext) }
        runCatching { PodsMini1x1GlanceWidget().updateAll(appContext) }
        runCatching { PodsSquare2x2GlanceWidget().updateAll(appContext) }

        listOf(
            NoiseControlTileService::class.java,
            PodsControlDialogTileService::class.java,
            ConversationAwarenessTileService::class.java
        ).forEach { serviceCls ->
            runCatching {
                TileService.requestListeningState(
                    appContext,
                    ComponentName(appContext, serviceCls)
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun isLikelyAirPods(device: BluetoothDevice): Boolean {
        val name = device.name.orEmpty().lowercase()
        if ("airpods" in name || "pro" in name) return true
        val uuids = device.uuids?.map { it.uuid.toString().lowercase() }.orEmpty()
        return uuids.any {
            it.startsWith("74ec2172-0bad-4d01-8f77-997b2be0722a") ||
                it.startsWith("2a72e02b-7b99-778f-014d-ad0b7221ec74")
        }
    }

    private fun isClassicConnected(device: BluetoothDevice): Boolean {
        return runCatching {
            val method = BluetoothDevice::class.java.getMethod("isConnected")
            method.invoke(device) as? Boolean ?: false
        }.getOrDefault(false)
    }
}
