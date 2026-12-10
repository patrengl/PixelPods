package de.pixelpods.core.bluetooth

import android.annotation.SuppressLint
import de.pixelpods.core.model.CaseLidState
import de.pixelpods.core.model.ChargingStatus
import de.pixelpods.core.model.ComponentBattery
import de.pixelpods.core.model.PodsBatteryState
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Ergebnis eines dekodierten Apple Continuity Proximity Pairing BLE-Pakets (Company ID 0x004C, Typ 0x07).
 */
data class BleProximityBeacon(
    val modelId: Int,
    val modelName: String,
    val isAirPodsPro2: Boolean,
    val battery: PodsBatteryState,
    val leftInEar: Boolean,
    val rightInEar: Boolean,
    val bothPodsInCase: Boolean,
    val lidState: CaseLidState,
    val lidFlipCount: Int
) {
    val bothOrOneInEar: Boolean get() = leftInEar || rightInEar
    val isLidOpen: Boolean get() = lidState == CaseLidState.OPEN
}

/**
 * Dekodiert Apple Continuity 0x07 0x19 BLE-Advertisements – sowohl den öffentlichen Teil (10%-Schritte)
 * als auch den AES-128-ECB-verschlüsselten 16-Byte-Anhang (`MagicAccEncKey` -> 1%-genaue Werte für
 * Links, Rechts und Ladecase, selbst wenn das Case der AirPods Pro 2 geschlossen ist!).
 */
object BleProximityDecoder {

    const val APPLE_COMPANY_ID: Int = 0x004C
    const val PROXIMITY_PAIRING_TYPE: Byte = 0x07
    const val PAIRED_MESSAGE_LENGTH: Byte = 0x19

    private val KNOWN_MODELS = mapOf(
        0x0220 to "AirPods (1. Gen)",
        0x0F20 to "AirPods (2. Gen)",
        0x1320 to "AirPods (3. Gen)",
        0x1920 to "AirPods 4",
        0x1B20 to "AirPods 4 (ANC)",
        0x0E20 to "AirPods Pro (1. Gen)",
        0x1420 to "AirPods Pro 2 (Lightning)",
        0x2420 to "AirPods Pro 2 (USB-C)",
        0x2720 to "AirPods Pro 3",
        0x0A20 to "AirPods Max",
        0x1F20 to "AirPods Max (USB-C)"
    )

    /**
     * Erwartet das Manufacturer-Specific-Data-Array (ohne die 2 Bytes Company ID 0x4C 0x00).
     * Durchläuft auch Multi-TLV Apple-Continuity-Frames (z. B. Nearby Info + Proximity Pairing),
     * um geschlossene AirPods Pro 2 zuverlässig zu finden.
     * Wenn [encryptionKey] (16 Bytes `MagicAccEncKey` aus AAP 0x0031) übergeben wird und das Paket
     * den 16-Byte-Verschlüsselungsblock enthält (>= 27 Bytes), werden die exakten 1%-Batteriewerte
     * entschlüsselt.
     */
    fun decodeManufacturerData(
        data: ByteArray,
        encryptionKey: ByteArray? = null
    ): BleProximityBeacon? {
        var offset = 0
        while (offset + 2 <= data.size) {
            val type = data[offset]
            val len = data[offset + 1].toInt() and 0xFF
            val payloadEnd = offset + 2 + len

            if (type == PROXIMITY_PAIRING_TYPE && len == (PAIRED_MESSAGE_LENGTH.toInt() and 0xFF)) {
                val sliceEnd = minOf(payloadEnd, data.size)
                if (sliceEnd - offset >= 11) {
                    val slice = if (offset == 0 && sliceEnd == data.size) {
                        data
                    } else {
                        data.copyOfRange(offset, sliceEnd)
                    }
                    decodeProximitySlice(slice, encryptionKey)?.let { return it }
                }
            }

            if (len == 0 || payloadEnd > data.size) break
            offset = payloadEnd
        }
        return null
    }

    private fun decodeProximitySlice(
        data: ByteArray,
        encryptionKey: ByteArray?
    ): BleProximityBeacon? {
        // Mindestlänge für Paired-Mode Proximity Message: 11 Bytes (bzw. 27 Bytes inkl. 16B AES-Tail)
        if (data.size < 11) return null
        if (data[0] != PROXIMITY_PAIRING_TYPE) return null
        if (data[1] != PAIRED_MESSAGE_LENGTH) return null

        // data[2] == 0x00 ist ungekoppelt im Pairing-Modus (anderes Byte-Layout -> überspringen!)
        if (data[2] != 0x01.toByte()) return null

        val modelId = ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF)
        val modelName = KNOWN_MODELS[modelId] ?: "AirPods (0x%04X)".format(modelId)
        val isPro2 = modelId == 0x1420 || modelId == 0x2420

        val statusByte = data[5].toInt() and 0xFF
        val isPrimaryLeft = (statusByte and 0x20) != 0       // Bit 5
        val isThisPodInCase = (statusByte and 0x40) != 0     // Bit 6
        val isOnePodInCase = (statusByte and 0x10) != 0      // Bit 4
        val areBothPodsInCase = (statusByte and 0x04) != 0   // Bit 2

        // WICHTIG: Ist der linke Pod primär (Bit 5 gesetzt), liegt Links im UNTEREN Nibble.
        // Ist der rechte Pod primär (Bit 5 nicht gesetzt), sind Links & Rechts getauscht!
        val areValuesFlipped = !isPrimaryLeft

        val xorFactor = areValuesFlipped xor isThisPodInCase
        val leftInEar = if (xorFactor) (statusByte and 0x08) != 0 else (statusByte and 0x02) != 0
        val rightInEar = if (xorFactor) (statusByte and 0x02) != 0 else (statusByte and 0x08) != 0

        // Öffentliche 10%-Batterie-Nibbles
        val podsByte = data[6].toInt() and 0xFF
        val upperNibble = (podsByte ushr 4) and 0x0F
        val lowerNibble = podsByte and 0x0F

        val leftNibble = if (areValuesFlipped) upperNibble else lowerNibble
        val rightNibble = if (areValuesFlipped) lowerNibble else upperNibble

        val flagsCaseByte = data[7].toInt() and 0xFF
        val flagsNibble = (flagsCaseByte ushr 4) and 0x0F
        val caseNibble = flagsCaseByte and 0x0F

        val leftChargingPub = if (areValuesFlipped) (flagsNibble and 0x02) != 0 else (flagsNibble and 0x01) != 0
        val rightChargingPub = if (areValuesFlipped) (flagsNibble and 0x01) != 0 else (flagsNibble and 0x02) != 0
        val caseChargingPub = (flagsNibble and 0x04) != 0

        // Deckelstatus: Nur zuverlässig, wenn der sendende Pod/Case selbst im Case-Kontext ist
        val lidByte = data[8].toInt() and 0xFF
        val hasCaseContext = isThisPodInCase || isOnePodInCase || areBothPodsInCase
        val lidReliable = isThisPodInCase || areBothPodsInCase
        val lidState = when {
            !hasCaseContext -> CaseLidState.NOT_IN_CASE
            !lidReliable -> CaseLidState.UNKNOWN
            ((lidByte ushr 3) and 0x01) == 0 -> CaseLidState.OPEN
            else -> CaseLidState.CLOSED
        }
        val lidCount = lidByte and 0x07

        // Öffentliche 10%-Werte als Basis
        var leftBat = nibbleToBattery(leftNibble, leftChargingPub)
        var rightBat = nibbleToBattery(rightNibble, rightChargingPub)
        var caseBat = nibbleToBattery(caseNibble, caseChargingPub)
        var exactOnePercent = false

        // Falls 16-Byte AES-Payload + MagicAccEncKey vorhanden -> 1%-genaue Batterie entschlüsseln!
        if (encryptionKey != null && encryptionKey.size == 16 && data.size >= 27) {
            val encryptedTail = data.copyOfRange(data.size - 16, data.size)
            val decrypted = decryptPayloadTail(encryptedTail, encryptionKey)
            if (decrypted != null) {
                val leftIdx = if (areValuesFlipped) 2 else 1
                val rightIdx = if (areValuesFlipped) 1 else 2

                val encLeft = parseEncryptedBatteryByte(decrypted[leftIdx])
                val encRight = parseEncryptedBatteryByte(decrypted[rightIdx])
                val encCase = parseEncryptedBatteryByte(decrypted[3])

                if (encLeft != null || encRight != null || encCase != null) {
                    if (encLeft != null) leftBat = encLeft
                    if (encRight != null) rightBat = encRight
                    if (encCase != null) caseBat = encCase
                    exactOnePercent = true
                }
            }
        }

        return BleProximityBeacon(
            modelId = modelId,
            modelName = modelName,
            isAirPodsPro2 = isPro2,
            battery = PodsBatteryState(
                left = leftBat,
                right = rightBat,
                case = caseBat,
                isExactOnePercent = exactOnePercent
            ),
            leftInEar = leftInEar,
            rightInEar = rightInEar,
            bothPodsInCase = areBothPodsInCase,
            lidState = lidState,
            lidFlipCount = lidCount
        )
    }

    @SuppressLint("GetInstance")
    fun decryptPayloadTail(encrypted16Bytes: ByteArray, encKey16Bytes: ByteArray): ByteArray? {
        if (encrypted16Bytes.size != 16 || encKey16Bytes.size != 16) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/ECB/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(encKey16Bytes, "AES"))
            val out = cipher.doFinal(encrypted16Bytes)
            if (out.size == 16) out else null
        }.getOrNull()
    }

    private fun parseEncryptedBatteryByte(rawByte: Byte): ComponentBattery? {
        val unsigned = rawByte.toInt() and 0xFF
        if (unsigned == 0xFF || unsigned == 0x7F) return null
        val isCharging = (unsigned and 0x80) != 0
        val level = unsigned and 0x7F
        if (level > 100) return null
        return ComponentBattery(
            levelPercent = level,
            status = if (isCharging) ChargingStatus.CHARGING else ChargingStatus.DISCHARGING
        )
    }

    private fun nibbleToBattery(nibble: Int, isCharging: Boolean): ComponentBattery {
        if (nibble == 0x0F) {
            return ComponentBattery(levelPercent = null, status = ChargingStatus.DISCONNECTED)
        }
        val percent = when {
            nibble in 0..9 -> nibble * 10
            nibble in 10..14 -> 100
            else -> null
        }
        return ComponentBattery(
            levelPercent = percent,
            status = if (isCharging) ChargingStatus.CHARGING else ChargingStatus.DISCHARGING
        )
    }
}
