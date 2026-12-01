package de.pixelpods.core.bluetooth

import de.pixelpods.core.model.ChargingStatus
import de.pixelpods.core.model.ComponentBattery
import de.pixelpods.core.model.PodsBatteryState

/**
 * Ergebnis eines dekodierten Apple Continuity Proximity Pairing BLE-Pakets (Company ID 0x004C, Typ 0x07).
 */
data class BleProximityBeacon(
    val modelId: Int,
    val modelName: String,
    val isAirPodsPro2: Boolean,
    val battery: PodsBatteryState,
    val bothOrOneInEar: Boolean,
    val isLidOpen: Boolean,
    val lidFlipCount: Int
)

/**
 * Dekodiert unverschlüsselte Apple Continuity 0x07 BLE-Advertisements als schnellen Fallback
 * (z. B. direkt beim Öffnen des Ladecases, noch bevor Classic Bluetooth verbunden ist, oder auf
 * älteren Android-Versionen ohne L2CAP-Fix).
 */
object BleProximityDecoder {

    const val APPLE_COMPANY_ID: Int = 0x004C
    private const val PROXIMITY_PAIRING_TYPE: Byte = 0x07

    private val KNOWN_MODELS = mapOf(
        0x0220 to "AirPods (1. Gen)",
        0x0F20 to "AirPods (2. Gen)",
        0x1320 to "AirPods (3. Gen)",
        0x1920 to "AirPods 4",
        0x1B20 to "AirPods 4 (ANC)",
        0x0E20 to "AirPods Pro (1. Gen)",
        0x1420 to "AirPods Pro 2 (Lightning)",
        0x2420 to "AirPods Pro 2 (USB-C)",
        0x0A20 to "AirPods Max"
    )

    /**
     * Erwartet das Manufacturer-Specific-Data-Array (ohne die 2 Bytes Company ID 0x4C 0x00,
     * so wie `ScanRecord.getManufacturerSpecificData(0x004C)` es unter Android liefert).
     */
    fun decodeManufacturerData(data: ByteArray): BleProximityBeacon? {
        // Paired-Mode Proximity-Pakete starten mit 0x07 0x19 (Gesamtlänge mind. 10 Bytes für unverschlüsselten Teil)
        if (data.size < 10) return null
        if (data[0] != PROXIMITY_PAIRING_TYPE) return null

        // Bytes 3..4 enthalten die 16-Bit Modell-ID (Big-Endian Darstellung wie 0x1420 / 0x2420)
        val modelId = ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF)
        val modelName = KNOWN_MODELS[modelId] ?: "AirPods (0x%04X)".format(modelId)
        val isPro2 = modelId == 0x1420 || modelId == 0x2420

        val statusByte = data[5].toInt() and 0xFF
        val isPrimaryLeft = (statusByte and 0x20) != 0
        val anyInEar = (statusByte and 0x02) != 0 || (statusByte and 0x08) != 0

        // Byte 6: Obere 4 Bit = Pod 1, Untere 4 Bit = Pod 2 (jeweils 0..10 -> 0..100% in 10%-Schritten, 0xF = unbekannt)
        val podsByte = data[6].toInt() and 0xFF
        val podHighNibble = (podsByte ushr 4) and 0x0F
        val podLowNibble = podsByte and 0x0F

        // Byte 7: Obere 4 Bit = Lade-Flags, Untere 4 Bit = Case-Akku
        val caseFlagsByte = data[7].toInt() and 0xFF
        val flagsNibble = (caseFlagsByte ushr 4) and 0x0F
        val caseNibble = caseFlagsByte and 0x0F

        val leftRaw = if (isPrimaryLeft) podHighNibble else podLowNibble
        val rightRaw = if (isPrimaryLeft) podLowNibble else podHighNibble

        val leftCharging = if (isPrimaryLeft) (flagsNibble and 0x01) != 0 else (flagsNibble and 0x02) != 0
        val rightCharging = if (isPrimaryLeft) (flagsNibble and 0x02) != 0 else (flagsNibble and 0x01) != 0
        val caseCharging = (flagsNibble and 0x04) != 0

        // Byte 8: Lid-Indication (Bit 3 = geschlossen Flag, untere 3 Bits = Zähler)
        val lidByte = data[8].toInt() and 0xFF
        val isLidOpen = (lidByte and 0x08) == 0
        val lidCount = lidByte and 0x07

        val battery = PodsBatteryState(
            left = nibbleToBattery(leftRaw, leftCharging),
            right = nibbleToBattery(rightRaw, rightCharging),
            case = nibbleToBattery(caseNibble, caseCharging),
            isExactOnePercent = false
        )

        return BleProximityBeacon(
            modelId = modelId,
            modelName = modelName,
            isAirPodsPro2 = isPro2,
            battery = battery,
            bothOrOneInEar = anyInEar,
            isLidOpen = isLidOpen,
            lidFlipCount = lidCount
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
