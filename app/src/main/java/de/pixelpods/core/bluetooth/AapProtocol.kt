package de.pixelpods.core.bluetooth

import de.pixelpods.core.model.ChargingStatus
import de.pixelpods.core.model.ComponentBattery
import de.pixelpods.core.model.MicrophoneMode
import de.pixelpods.core.model.NoiseControlMode
import de.pixelpods.core.model.PodPlacement
import de.pixelpods.core.model.PodsBatteryState
import de.pixelpods.core.model.PodsDeviceMetadata
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Repräsentiert dekodierte eingehende Pakete vom Apple Accessory Protocol (AAP, L2CAP PSM 0x1001).
 */
sealed interface AapIncomingEvent {
    data object HandshakeAck : AapIncomingEvent
    data class BatteryUpdate(val battery: PodsBatteryState) : AapIncomingEvent
    data class EarDetectionUpdate(
        val primary: PodPlacement,
        val secondary: PodPlacement
    ) : AapIncomingEvent

    data class NoiseModeChanged(val mode: NoiseControlMode) : AapIncomingEvent
    data class ConversationAwarenessStateChanged(val enabled: Boolean) : AapIncomingEvent
    data class ConversationDuckingEvent(
        val levelByte: Int,
        val isSpeaking: Boolean
    ) : AapIncomingEvent

    data class AdaptiveNoiseStrengthChanged(val strengthPercent: Int) : AapIncomingEvent
    data class StemCycleChanged(val modes: Set<NoiseControlMode>) : AapIncomingEvent
    data class MicrophoneModeChanged(val mode: MicrophoneMode) : AapIncomingEvent
    data class MetadataReceived(val metadata: PodsDeviceMetadata) : AapIncomingEvent
    data class BleKeysReceived(val irk: ByteArray?, val encKey: ByteArray?) : AapIncomingEvent
    data class HeadTrackingSample(
        val pitchRaw: Short,
        val yawRaw: Short,
        val rollRaw: Short,
        val horizontalAccel: Short,
        val verticalAccel: Short
    ) : AapIncomingEvent

    data class UnknownPacket(val opcode: Int, val rawHex: String) : AapIncomingEvent
}

/**
 * Reine Kotlin-Implementierung des Apple Accessory Protocols (AAP / AACP) für AirPods Pro 2.
 * Enthält keinerlei Android-Abhängigkeiten und ist vollständig per JUnit testbar.
 */
object AapProtocol {

    const val PSM_AAP: Int = 0x1001

    // Magic Header für alle regulären AAP-Frames nach dem Handshake
    private val MAGIC_HEADER = byteArrayOf(0x04, 0x00, 0x04, 0x00)

    // Sub-Opcodes unter Opcode 0x0009 (Settings Read/Write)
    private const val SUBOP_MIC_MODE: Byte = 0x01
    private const val SUBOP_NOISE_CONTROL: Byte = 0x0D
    private const val SUBOP_STEM_LONG_PRESS: Byte = 0x1A
    private const val SUBOP_ONE_BUD_ANC: Byte = 0x1B
    private const val SUBOP_CONVERSATION_AWARENESS: Byte = 0x28
    private const val SUBOP_ADAPTIVE_NOISE_LEVEL: Byte = 0x2E

    /**
     * Schritt 1 des 3-Wege-Handshakes (zwingend erstes Paket auf PSM 0x1001).
     */
    fun buildHandshake(): ByteArray = byteArrayOf(
        0x00, 0x00, 0x04, 0x00,
        0x01, 0x00, 0x02, 0x00,
        0x00, 0x00, 0x00, 0x00,
        0x00, 0x00, 0x00, 0x00
    )

    /**
     * Schritt 2: Schaltet AirPods Pro 2 H2-Funktionen (Adaptive Audio & Conversation Awareness
     * während aktiver Medienwiedergabe) auf Nicht-Apple-Geräten frei.
     */
    fun buildEnablePro2Features(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x4D, 0x00, 0xFF.toByte(), 0x00,
        0x00, 0x00, 0x00, 0x00,
        0x00, 0x00
    )

    /**
     * Schritt 3: Abonniert Live-Benachrichtigungen (Akku, In-Ear, Moduswechsel, Sprache).
     * Nutzt FF FF FF FF für zuverlässige Akku-Telegramme auf allen AirPods Pro 2 Firmwares.
     */
    fun buildRequestNotifications(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x0F, 0x00,
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()
    )

    /**
     * Kompatibilitäts-Variante für Benachrichtigungs-Registrierung (vor FF FF FF FF gesendet).
     */
    fun buildRequestNotificationsCompat(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x0F, 0x00,
        0xFF.toByte(), 0xFF.toByte(), 0xEF.toByte(), 0xFF.toByte()
    )

    /**
     * Fragt Identity Resolving Key (IRK = 0x01) und BLE-Verschlüsselungsschlüssel
     * (MagicAccEncKey = 0x04 -> Bitmaske 0x05) ab (Opcode 0x0030).
     */
    fun buildRequestBleKeys(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x30, 0x00,
        0x05, 0x00
    )

    /**
     * Schaltet den Geräuschkontroll-Modus um (Aus / ANC / Transparenz / Adaptiv).
     * Format: 04 00 04 00 09 00 0D [mode] 00 00 00
     */
    fun buildNoiseControlCommand(mode: NoiseControlMode): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x09, 0x00,
        SUBOP_NOISE_CONTROL,
        mode.aapValue,
        0x00, 0x00, 0x00
    )

    /**
     * Setzt die Stärke der Geräuschfilterung im Modus "Adaptives Audio" stufenlos von 0 bis 100 %.
     * 0 = mehr Umgebungsgeräusche zulassen, 100 = maximale Filterung.
     * Format: 04 00 04 00 09 00 2E [level] 00 00 00
     */
    fun buildAdaptiveNoiseStrengthCommand(strengthPercent: Int): ByteArray {
        val clamped = strengthPercent.coerceIn(0, 100)
        return byteArrayOf(
            0x04, 0x00, 0x04, 0x00,
            0x09, 0x00,
            SUBOP_ADAPTIVE_NOISE_LEVEL,
            clamped.toByte(),
            0x00, 0x00, 0x00
        )
    }

    /**
     * Schaltet Konversationserkennung (Conversation Awareness) ein (0x01) oder aus (0x02).
     * Format: 04 00 04 00 09 00 28 [01|02] 00 00 00
     */
    fun buildConversationAwarenessCommand(enabled: Boolean): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x09, 0x00,
        SUBOP_CONVERSATION_AWARENESS,
        if (enabled) 0x01 else 0x02,
        0x00, 0x00, 0x00
    )

    /**
     * Konfiguriert, zwischen welchen Modi ein langes Drücken am Stiel wechselt.
     * Erfordert mindestens 2 ausgewählte Modi.
     * Format: 04 00 04 00 09 00 1A [bitmask] 00 00 00
     */
    fun buildStemLongPressCycleCommand(modes: Set<NoiseControlMode>): ByteArray {
        require(modes.size >= 2) {
            "Für den Stiel-Wechselzyklus müssen mindestens 2 Modi ausgewählt sein."
        }
        val mask = NoiseControlMode.toStemMask(modes)
        return byteArrayOf(
            0x04, 0x00, 0x04, 0x00,
            0x09, 0x00,
            SUBOP_STEM_LONG_PRESS,
            mask.toByte(),
            0x00, 0x00, 0x00
        )
    }

    /**
     * Legt das aktive Mikrofon fest (Auto / Immer Rechts / Immer Links).
     */
    fun buildMicrophoneModeCommand(mode: MicrophoneMode): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x09, 0x00,
        SUBOP_MIC_MODE,
        mode.aapValue,
        0x00, 0x00, 0x00
    )

    /**
     * Erlaubt Geräuschunterdrückung auch mit nur einem eingesetzten AirPod.
     */
    fun buildOneBudAncCommand(enabled: Boolean): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x09, 0x00,
        SUBOP_ONE_BUD_ANC,
        if (enabled) 0x01 else 0x02,
        0x00, 0x00, 0x00
    )

    /**
     * Konfiguriert die Anrufsteuerung am Stiel (1x Drücken = Stummschalten, 2x Drücken = Auflegen).
     * Opcode 0x0024.
     */
    fun buildCallControlsCommand(singlePressMute: Boolean): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x24, 0x00,
        if (singlePressMute) 0x02 else 0x01,
        0x00,
        0x01,
        0x00,
        0x01
    )

    /**
     * Aktiviert/deaktiviert Apples H2-Sprachklarheits-Anpassung (Headphone Accommodations, Opcode 0x0053)
     * speziell für Telefonate (`enablePhoneVoiceClarity = true`), um HFP-Stimmen auf dem Pixel 8 Pro
     * im Präsenzbereich (1–4 kHz) deutlich klarer wiederzugeben.
     */
    fun buildHeadphoneCallAccommodationCommand(
        enablePhoneVoiceClarity: Boolean,
        enableMediaAssist: Boolean = false
    ): ByteArray {
        // 8 Frequenzbänder (250 Hz .. 8 kHz) als IEEE-754 Little-Endian Floats, 4x wiederholt (128 Bytes)
        val vocalPresenceCurve = floatArrayOf(
            12.0f, 14.0f, 18.0f, 24.0f, 28.0f, 30.0f, 26.0f, 20.0f
        )
        val flatCurve = FloatArray(8) { 0.0f }
        val activeCurve = if (enablePhoneVoiceClarity || enableMediaAssist) vocalPresenceCurve else flatCurve

        val buffer = ByteBuffer.allocate(140).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x53, 0x00, 0x84.toByte(), 0x00, 0x02, 0x02))
        buffer.put(if (enablePhoneVoiceClarity) 0x01.toByte() else 0x02.toByte())
        buffer.put(if (enableMediaAssist) 0x01.toByte() else 0x02.toByte())
        repeat(4) {
            for (band in activeCurve) {
                buffer.putFloat(band)
            }
        }
        return buffer.array()
    }

    /**
     * Schaltet die Ladecase-Töne der AirPods Pro 2 ein (0x00) oder aus (0x01).
     */
    fun buildCaseChargingSoundsCommand(enabled: Boolean): ByteArray = byteArrayOf(
        0x12, 0x3A, 0x00, 0x01, 0x00, 0x08,
        if (enabled) 0x00 else 0x01
    )

    /**
     * Startet den 50-Hz-IMU-Kopfgesten-Stream (Opcode 0x0017), z. B. während das Pixel 8 Pro klingelt.
     */
    fun buildStartHeadTrackingCommand(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x17, 0x00, 0x00, 0x00,
        0x10, 0x00, 0x10, 0x00,
        0x08, 0xA1.toByte(), 0x02, 0x42,
        0x0B, 0x08, 0x0E, 0x10,
        0x02, 0x1A, 0x05, 0x01,
        0x40, 0x9C.toByte(), 0x00, 0x00
    )

    /**
     * Stoppt den 50-Hz-IMU-Stream nach Gesprächsannahme/-ende zur Batterieschonung.
     */
    fun buildStopHeadTrackingCommand(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x17, 0x00, 0x00, 0x00,
        0x10, 0x00, 0x11, 0x00,
        0x08, 0x7E, 0x10, 0x02,
        0x42, 0x0B, 0x08, 0x4E,
        0x10, 0x02, 0x1A, 0x05,
        0x01, 0x00, 0x00, 0x00,
        0x00
    )

    /**
     * Alternative Variante zum Starten des 50-Hz-IMU-Streams (für neuere/abweichende AirPods-Firmwares).
     */
    fun buildAlternateStartHeadTrackingCommand(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x17, 0x00,
        0x00, 0x00, 0x10, 0x00, 0x0F, 0x00,
        0x08, 0x73, 0x42, 0x0B, 0x08, 0x10,
        0x10, 0x02, 0x1A, 0x05, 0x01, 0x40,
        0x9C.toByte(), 0x00, 0x00
    )

    /**
     * Alternative Variante zum Stoppen des 50-Hz-IMU-Streams.
     */
    fun buildAlternateStopHeadTrackingCommand(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x17, 0x00,
        0x00, 0x00, 0x10, 0x00, 0x0F, 0x00,
        0x08, 0x75, 0x42, 0x0B, 0x08, 0x10,
        0x10, 0x02, 0x1A, 0x05, 0x01, 0x00,
        0x00, 0x00, 0x00
    )

    /**
     * Dekodiert ein eingehendes L2CAP-Paket vom AirPods-AAP-Server.
     * Wirft niemals Exceptions bei unbekannten oder abgeschnittenen Frames.
     */
    fun parseIncomingPacket(packet: ByteArray): AapIncomingEvent? {
        if (packet.size < 6) return null

        // Handshake ACK: 01 00 04 00 ...
        if (packet[0] == 0x01.toByte() && packet[1] == 0x00.toByte() &&
            packet[2] == 0x04.toByte() && packet[3] == 0x00.toByte()
        ) {
            return AapIncomingEvent.HandshakeAck
        }

        // Standard AAP Magic Prefix prüfen: 04 00 04 00
        for (i in MAGIC_HEADER.indices) {
            if (packet[i] != MAGIC_HEADER[i]) {
                return AapIncomingEvent.UnknownPacket(opcode = -1, rawHex = packet.toHexString())
            }
        }

        val opcode = ((packet[5].toInt() and 0xFF) shl 8) or (packet[4].toInt() and 0xFF)

        return when (opcode) {
            0x0004 -> parseBatteryPacket(packet)
            0x0006 -> parseEarDetectionPacket(packet)
            0x0009 -> parseControlSettingPacket(packet)
            0x0017 -> parseHeadTrackingPacket(packet)
            0x001D -> parseMetadataPacket(packet)
            0x0031 -> parseBleKeysPacket(packet)
            0x004B -> parseConversationDuckingPacket(packet)
            else -> AapIncomingEvent.UnknownPacket(opcode = opcode, rawHex = packet.toHexString())
        }
    }

    private fun parseBatteryPacket(packet: ByteArray): AapIncomingEvent? {
        if (packet.size < 7) return null
        val count = packet[6].toInt() and 0xFF
        if (count == 0 || packet.size < 7 + count * 5) return null

        var left = ComponentBattery()
        var right = ComponentBattery()
        var case = ComponentBattery()

        var offset = 7
        repeat(count) {
            val componentType = packet[offset].toInt() and 0xFF
            // packet[offset + 1] == 0x01 spacer
            val level = (packet[offset + 2].toInt() and 0xFF).coerceIn(0, 100)
            val status = ChargingStatus.fromAapByte(packet[offset + 3])
            // packet[offset + 4] == 0x01 end marker
            val comp = ComponentBattery(
                levelPercent = if (status == ChargingStatus.DISCONNECTED) null else level,
                status = status
            )
            when (componentType) {
                0x04 -> left = comp
                0x02 -> right = comp
                0x08 -> case = comp
            }
            offset += 5
        }

        return AapIncomingEvent.BatteryUpdate(
            PodsBatteryState(
                left = left,
                right = right,
                case = case,
                isExactOnePercent = true
            )
        )
    }

    private fun parseEarDetectionPacket(packet: ByteArray): AapIncomingEvent? {
        if (packet.size < 8) return null
        return AapIncomingEvent.EarDetectionUpdate(
            primary = PodPlacement.fromAapByte(packet[6]),
            secondary = PodPlacement.fromAapByte(packet[7])
        )
    }

    private fun parseControlSettingPacket(packet: ByteArray): AapIncomingEvent? {
        if (packet.size < 8) return null
        val subOp = packet[6]
        val value = packet[7]
        return when (subOp) {
            SUBOP_NOISE_CONTROL -> {
                val mode = NoiseControlMode.fromAapByte(value) ?: return null
                AapIncomingEvent.NoiseModeChanged(mode)
            }
            SUBOP_CONVERSATION_AWARENESS -> {
                val enabled = when (value.toInt() and 0xFF) {
                    0x01 -> true
                    0x02 -> false
                    else -> return null
                }
                AapIncomingEvent.ConversationAwarenessStateChanged(enabled)
            }
            SUBOP_ADAPTIVE_NOISE_LEVEL -> {
                val level = (value.toInt() and 0xFF).coerceIn(0, 100)
                AapIncomingEvent.AdaptiveNoiseStrengthChanged(level)
            }
            SUBOP_STEM_LONG_PRESS -> {
                val modes = NoiseControlMode.fromStemMask(value.toInt() and 0xFF)
                if (modes.isEmpty()) null else AapIncomingEvent.StemCycleChanged(modes)
            }
            SUBOP_MIC_MODE -> {
                AapIncomingEvent.MicrophoneModeChanged(MicrophoneMode.fromAapByte(value))
            }
            else -> AapIncomingEvent.UnknownPacket(opcode = 0x0009, rawHex = packet.toHexString())
        }
    }

    private fun parseConversationDuckingPacket(packet: ByteArray): AapIncomingEvent? {
        // Format: 04 00 04 00 4B 00 02 00 01 [level]
        if (packet.size < 10) return null
        val level = packet[9].toInt() and 0xFF
        val isSpeaking = level in 1..2
        return AapIncomingEvent.ConversationDuckingEvent(levelByte = level, isSpeaking = isSpeaking)
    }

    private fun parseMetadataPacket(packet: ByteArray): AapIncomingEvent? {
        // Format: 04 00 04 00 1D [6 header bytes] [null-terminated UTF-8 strings...]
        if (packet.size < 12) return null
        val strings = mutableListOf<String>()
        var start = 11
        for (idx in 11 until packet.size) {
            if (packet[idx] == 0x00.toByte()) {
                if (idx > start) {
                    val str = runCatching {
                        String(packet, start, idx - start, Charsets.UTF_8)
                    }.getOrNull()
                    if (!str.isNullOrBlank()) {
                        strings.add(str)
                    }
                }
                start = idx + 1
                if (strings.size >= 5) break
            }
        }
        if (strings.isEmpty()) return null
        return AapIncomingEvent.MetadataReceived(
            PodsDeviceMetadata(
                name = strings.getOrElse(0) { "AirPods Pro 2" },
                modelNumber = strings.getOrElse(1) { "A3048" },
                serialNumber = strings.getOrElse(3) { "" },
                firmwareVersion = strings.getOrElse(4) { "" }
            )
        )
    }

    private fun parseBleKeysPacket(packet: ByteArray): AapIncomingEvent {
        // TLV-Antwort (Opcode 0x0031, z. B. 47 Bytes auf AirPods Pro 2):
        // [0..5] Header (04 00 04 00 31 00), [6] keyCount, danach je Key:
        // [offset] keyType (0x01 = IRK, 0x04 = ENC_KEY), [offset+1] 0x00,
        // [offset+2] keyLen (0x10 = 16), [offset+3] 0x00, [offset+4 .. offset+4+keyLen] Bytes
        if (packet.size < 7) return AapIncomingEvent.BleKeysReceived(irk = null, encKey = null)
        val keyCount = packet[6].toInt() and 0xFF
        var offset = 7
        var irk: ByteArray? = null
        var encKey: ByteArray? = null

        repeat(keyCount) {
            if (offset + 4 > packet.size) return@repeat
            val keyType = packet[offset].toInt() and 0xFF
            val keyLength = packet[offset + 2].toInt() and 0xFF
            offset += 4
            if (keyLength <= 0 || offset + keyLength > packet.size) return@repeat
            val keyBytes = packet.copyOfRange(offset, offset + keyLength)
            when (keyType) {
                0x01 -> if (keyLength == 16) irk = keyBytes
                0x04 -> if (keyLength == 16) encKey = keyBytes
            }
            offset += keyLength
        }
        return AapIncomingEvent.BleKeysReceived(irk = irk, encKey = encKey)
    }

    private fun parseHeadTrackingPacket(packet: ByteArray): AapIncomingEvent? {
        // Offsets gemäß AAP IMU Spezifikation: Orientation1=43, Orientation2=45, Orientation3=47, HAccel=51, VAccel=53
        // Sensor-Pakete haben mindestens 60 Bytes und Marker byte[8]==0x10, byte[9]==0x00, byte[11]==0x00
        if (packet.size < 60) return null
        if (packet[8] != 0x10.toByte() || packet[9] != 0x00.toByte() || packet[11] != 0x00.toByte()) {
            return null
        }
        val buf = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        return AapIncomingEvent.HeadTrackingSample(
            pitchRaw = buf.getShort(43),
            yawRaw = buf.getShort(45),
            rollRaw = buf.getShort(47),
            horizontalAccel = buf.getShort(51),
            verticalAccel = buf.getShort(53)
        )
    }

    fun ByteArray.toHexString(): String =
        joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
}
