package de.pixelpods.core.model

import de.pixelpods.core.telephony.HeadGestureType

/**
 * Geräuschkontroll-Modi der AirPods Pro 2 gemäß AAP Opcode 0x09 / Sub-Opcode 0x0D.
 */
enum class NoiseControlMode(
    val aapValue: Byte,
    val stemBitmask: Int,
    val labelDe: String,
    val shortLabelDe: String,
    val descriptionDe: String
) {
    OFF(
        aapValue = 0x01,
        stemBitmask = 0x01,
        labelDe = "Aus",
        shortLabelDe = "Aus",
        descriptionDe = "Passive Abschirmung ohne aktive Mikrofonfilterung"
    ),
    ANC(
        aapValue = 0x02,
        stemBitmask = 0x02,
        labelDe = "Geräuschunterdrückung",
        shortLabelDe = "ANC",
        descriptionDe = "Maximale aktive Ausblendung von Umgebungsgeräuschen"
    ),
    TRANSPARENCY(
        aapValue = 0x03,
        stemBitmask = 0x04,
        labelDe = "Transparenz",
        shortLabelDe = "Transp.",
        descriptionDe = "Lässt Umgebungsgeräusche und die eigene Stimme natürlich durch"
    ),
    ADAPTIVE(
        aapValue = 0x04,
        stemBitmask = 0x08,
        labelDe = "Adaptives Audio",
        shortLabelDe = "Adaptiv",
        descriptionDe = "Dynamische Mischung aus ANC und Transparenz auf dem H2-Chip"
    );

    companion object {
        fun fromAapByte(value: Byte): NoiseControlMode? =
            entries.firstOrNull { it.aapValue == value }

        fun fromStemMask(mask: Int): Set<NoiseControlMode> =
            entries.filterTo(linkedSetOf()) { (mask and it.stemBitmask) != 0 }

        fun toStemMask(modes: Set<NoiseControlMode>): Int =
            modes.fold(0) { acc, mode -> acc or mode.stemBitmask }
    }
}

/**
 * Mikrofon-Zuweisung über AAP Sub-Opcode 0x01.
 */
enum class MicrophoneMode(val aapValue: Byte, val labelDe: String) {
    AUTO(0x00, "Automatisch wechseln"),
    ALWAYS_RIGHT(0x01, "Immer Rechts"),
    ALWAYS_LEFT(0x02, "Immer Links");

    companion object {
        fun fromAapByte(value: Byte): MicrophoneMode =
            entries.firstOrNull { it.aapValue == value } ?: AUTO
    }
}

enum class PodPlacement(val aapValue: Byte, val labelDe: String) {
    IN_EAR(0x00, "Im Ohr"),
    OUT_OF_EAR(0x01, "Außerhalb"),
    IN_CASE(0x02, "Im Case"),
    UNKNOWN(0x7F, "Unbekannt");

    companion object {
        fun fromAapByte(value: Byte): PodPlacement =
            entries.firstOrNull { it.aapValue == value } ?: UNKNOWN
    }
}

enum class CaseLidState(val labelDe: String) {
    OPEN("Case offen"),
    CLOSED("Case geschlossen"),
    NOT_IN_CASE("Außerhalb"),
    UNKNOWN("")
}

enum class ChargingStatus(val aapValue: Byte) {
    UNKNOWN(0x00),
    CHARGING(0x01),
    DISCHARGING(0x02),
    DISCONNECTED(0x04);

    val isCharging: Boolean get() = this == CHARGING

    companion object {
        fun fromAapByte(value: Byte): ChargingStatus =
            entries.firstOrNull { it.aapValue == value } ?: UNKNOWN
    }
}

data class ComponentBattery(
    val levelPercent: Int? = null,
    val status: ChargingStatus = ChargingStatus.UNKNOWN
) {
    val isAvailable: Boolean
        get() = levelPercent != null && levelPercent in 0..100 && status != ChargingStatus.DISCONNECTED
}

data class PodsBatteryState(
    val left: ComponentBattery = ComponentBattery(),
    val right: ComponentBattery = ComponentBattery(),
    val case: ComponentBattery = ComponentBattery(),
    val isExactOnePercent: Boolean = false
) {
    val lowestPodLevel: Int?
        get() = listOfNotNull(
            left.levelPercent?.takeIf { left.isAvailable },
            right.levelPercent?.takeIf { right.isAvailable }
        ).minOrNull()
}

data class PodsDeviceMetadata(
    val name: String = "AirPods Pro 2",
    val modelNumber: String = "A3048",
    val serialNumber: String = "",
    val firmwareVersion: String = ""
)

sealed interface AapConnectionStatus {
    data object Disconnected : AapConnectionStatus
    data object Connecting : AapConnectionStatus
    data class Connected(val deviceAddress: String) : AapConnectionStatus
    data class BleFallbackOnly(val reason: String) : AapConnectionStatus
    data class Error(val message: String) : AapConnectionStatus

    val canWriteControls: Boolean
        get() = this is Connected
}

/**
 * Einstellungen für den Pixel 8 Pro Smart Call Enhancer.
 */
data class CallEnhancerSettings(
    val autoTransparencyOnCall: Boolean = true,
    val callListeningMode: NoiseControlMode = NoiseControlMode.TRANSPARENCY,
    val pauseConversationAwarenessInCall: Boolean = true,
    val enableCallVoiceBoost: Boolean = true,
    val headGesturesForCalls: Boolean = true,
    val preferredMicMode: MicrophoneMode = MicrophoneMode.AUTO,
    val singlePressMuteInCall: Boolean = true
)

/**
 * Live-Zustand des 50-Hz-AAP-IMU-Streams (Kopf- & AirPod-Bewegung).
 */
data class HeadMotionState(
    val isStreaming: Boolean = false,
    val isCalibrated: Boolean = false,
    val useAlternatePacket: Boolean = false,
    val pitchDeg: Float = 0f,
    val yawDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val horizontalAccel: Float = 0f,
    val verticalAccel: Float = 0f,
    val sampleCount: Long = 0L,
    val lastGesture: HeadGestureType? = null,
    val lastGestureTimestampMs: Long = 0L,
    val accelHistory: List<Pair<Float, Float>> = emptyList()
)

/**
 * Diagnose-Zustand für aktiven und passiven BLE-Scanner (inkl. Closed-Case-Monitor).
 */
data class BleDiagnosticsState(
    val isActiveScanning: Boolean = false,
    val isPassiveRegistered: Boolean = false,
    val lastScanErrorCode: Int? = null,
    val lastBeaconEpochMs: Long = 0L,
    val lastBeaconVerifiedByIrk: Boolean = false,
    val lastBeaconExactOnePercent: Boolean = false,
    val totalBeaconsReceived: Int = 0
)

/**
 * Gesamtzustand der AirPods Pro 2 für App, Glance-Widget und Quick-Settings-Kachel.
 */
data class PodsUiState(
    val aapStatus: AapConnectionStatus = AapConnectionStatus.Disconnected,
    val isClassicAudioConnected: Boolean = false,
    val hasBleKeys: Boolean = false,
    val metadata: PodsDeviceMetadata = PodsDeviceMetadata(),
    val battery: PodsBatteryState = PodsBatteryState(),
    val lastBatteryUpdateEpochMs: Long = 0L,
    val lidState: CaseLidState = CaseLidState.UNKNOWN,
    val noiseMode: NoiseControlMode = NoiseControlMode.ANC,
    val adaptiveNoiseStrength: Int = 50,
    val conversationAwarenessEnabled: Boolean = true,
    val isSpeakingDetected: Boolean = false,
    val stemCycleModes: Set<NoiseControlMode> = setOf(
        NoiseControlMode.ANC,
        NoiseControlMode.ADAPTIVE,
        NoiseControlMode.TRANSPARENCY
    ),
    val primaryPlacement: PodPlacement = PodPlacement.UNKNOWN,
    val secondaryPlacement: PodPlacement = PodPlacement.UNKNOWN,
    val inEarAutoPauseEnabled: Boolean = true,
    val oneBudAncEnabled: Boolean = true,
    val caseChargingSoundsEnabled: Boolean = true,
    val callSettings: CallEnhancerSettings = CallEnhancerSettings(),
    val headMotion: HeadMotionState = HeadMotionState(),
    val bleDiagnostics: BleDiagnosticsState = BleDiagnosticsState(),
    val isCallActive: Boolean = false,
    val isPhoneRinging: Boolean = false,
    val lastLidOpenCount: Int? = null,
    val rssiDbm: Int? = null
)
