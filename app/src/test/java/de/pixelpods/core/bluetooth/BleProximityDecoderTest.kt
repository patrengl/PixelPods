package de.pixelpods.core.bluetooth

import de.pixelpods.core.model.CaseLidState
import de.pixelpods.core.model.ChargingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class BleProximityDecoderTest {

    @Test
    fun `never swaps left and right battery when alternating pods broadcast`() {
        // Paket A: Linker Pod sendet (primaryLeft = Bit 5 = 0x20 gesetzt)
        // Bei primaryLeft == true liegt Links im UNTEREN Nibble (8 -> 80%) und Rechts im OBEREN Nibble (9 -> 90%)!
        val fromLeftPod = byteArrayOf(
            0x07, 0x19, 0x01,
            0x24, 0x20,
            0x2A,          // primaryLeft = true
            0x98.toByte(), // upper=9 (Right 90%), lower=8 (Left 80%)
            0x47,          // Case charging, Case = 70%
            0x02,
            0x00,
            0x04
        )

        // Paket B: 200ms später sendet der rechte Pod (primaryLeft = false -> Werte im Paket sind gespiegelt!)
        // upper=8 (Left 80%), lower=9 (Right 90%)
        val fromRightPod = byteArrayOf(
            0x07, 0x19, 0x01,
            0x24, 0x20,
            0x0A,          // primaryLeft = false
            0x89.toByte(), // upper=8 (Left 80%), lower=9 (Right 90%)
            0x47,
            0x02,
            0x00,
            0x04
        )

        val decodedA = BleProximityDecoder.decodeManufacturerData(fromLeftPod)!!
        val decodedB = BleProximityDecoder.decodeManufacturerData(fromRightPod)!!

        // Beide Pakete müssen identische Werte liefern -> KEIN Springen zwischen 80% und 90%!
        assertEquals(80, decodedA.battery.left.levelPercent)
        assertEquals(90, decodedA.battery.right.levelPercent)
        assertEquals(80, decodedB.battery.left.levelPercent)
        assertEquals(90, decodedB.battery.right.levelPercent)
        assertEquals(70, decodedA.battery.case.levelPercent)
        assertEquals(ChargingStatus.CHARGING, decodedA.battery.case.status)
    }

    @Test
    fun `decrypts 1-percent exact battery from closed AirPods Pro 2 case via MagicAccEncKey`() {
        val encKey = ByteArray(16) { idx -> (0x21 + idx * 3).toByte() }

        // Klartext-Block (16 Bytes) für geschlossenes Case (primaryLeft = true -> idx 1=Left, 2=Right, 3=Case):
        // Left = 87% ladend (0x80 or 87), Right = 93% ladend (0x80 or 93), Case = 64% entladend (64)
        val plainTail = ByteArray(16)
        plainTail[0] = 0x01
        plainTail[1] = (0x80 or 87).toByte()
        plainTail[2] = (0x80 or 93).toByte()
        plainTail[3] = 64.toByte()

        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(encKey, "AES"))
        val encryptedTail = cipher.doFinal(plainTail)

        // Öffentlicher Header: Geschlossenes Case mit beiden Pods im Case (Status = 0x64: Bit6 + Bit5 + Bit2)
        // LidByte = 0x09 (Bit 3 = 1 -> CLOSED, Count = 1)
        val header = byteArrayOf(
            0x07, 0x19, 0x01,
            0x24, 0x20,
            0x64,          // thisInCase=1, primaryLeft=1, bothInCase=1
            0x99.toByte(), // ungenaue 90% im öffentlichen Nibble
            0x36,          // ungenaue 60% im öffentlichen Nibble
            0x09,          // Deckel geschlossen!
            0x00,
            0x00
        )
        val full27Bytes = header + encryptedTail

        val decoded = BleProximityDecoder.decodeManufacturerData(full27Bytes, encKey)
        assertNotNull(decoded)
        assertTrue(decoded!!.battery.isExactOnePercent)
        assertEquals(CaseLidState.CLOSED, decoded.lidState)
        assertFalse(decoded.isLidOpen)
        assertTrue(decoded.bothPodsInCase)

        // Exakte 1%-Werte statt der groben 90%/60% Nibbles!
        assertEquals(87, decoded.battery.left.levelPercent)
        assertTrue(decoded.battery.left.status.isCharging)
        assertEquals(93, decoded.battery.right.levelPercent)
        assertTrue(decoded.battery.right.status.isCharging)
        assertEquals(64, decoded.battery.case.levelPercent)
        assertFalse(decoded.battery.case.status.isCharging)
    }

    @Test
    fun `rejects pairing mode and non-0x19 frames and handles 0xF disconnected nibble`() {
        val pairingMode = byteArrayOf(
            0x07, 0x19, 0x00, // 0x00 = Pairing mode -> muss ignoriert werden!
            0x24, 0x20, 0x20, 0x55, 0x55, 0x00, 0x00, 0x00
        )
        assertNull(BleProximityDecoder.decodeManufacturerData(pairingMode))

        val wrongLength = byteArrayOf(
            0x07, 0x13, 0x01, // falsche Sub-Länge -> anderes Continuity-Paket!
            0x24, 0x20, 0x20, 0x55, 0x55, 0x00, 0x00, 0x00
        )
        assertNull(BleProximityDecoder.decodeManufacturerData(wrongLength))

        val singlePod = byteArrayOf(
            0x07, 0x19, 0x01,
            0x14, 0x20, // AirPods Pro 2 Lightning
            0x20,       // primaryLeft = true -> lower=Left (0xA -> 100%), upper=Right (0xF -> null)
            0xFA.toByte(),
            0x0F,       // Case = 0xF -> null
            0x08,
            0x00,
            0x04
        )
        val decoded = BleProximityDecoder.decodeManufacturerData(singlePod)!!
        assertEquals(100, decoded.battery.left.levelPercent)
        assertNull(decoded.battery.right.levelPercent)
        assertNull(decoded.battery.case.levelPercent)
    }

    @Test
    fun `extracts and decrypts closed-case 1-percent battery from multi-TLV Apple Continuity frame`() {
        val encKey = ByteArray(16) { idx -> (0x10 + idx * 5).toByte() }
        val plainTail = ByteArray(16).apply {
            this[0] = 0x01
            this[1] = (0x80 or 72).toByte() // Left = 72% charging
            this[2] = (0x80 or 81).toByte() // Right = 81% charging
            this[3] = 53.toByte()           // Case = 53% discharging
        }
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(encKey, "AES"))
        val encryptedTail = cipher.doFinal(plainTail)

        // Vorausgehender Nearby-Info TLV (Type 0x10, Len 0x05, 5 Bytes)
        val nearbyInfoTlv = byteArrayOf(
            0x10, 0x05, 0x1A, 0x10, 0x00, 0x00, 0x00
        )

        val proximityHeader = byteArrayOf(
            0x07, 0x19, 0x01,
            0x24, 0x20,
            0x64,          // thisInCase=1, primaryLeft=1, bothInCase=1
            0x78,          // grob 70% / 80%
            0x05,          // grob 50% Case
            0x0B,          // Deckel geschlossen
            0x00,
            0x00
        )

        val combinedMultiTlv = nearbyInfoTlv + proximityHeader + encryptedTail
        val decoded = BleProximityDecoder.decodeManufacturerData(combinedMultiTlv, encKey)

        assertNotNull(decoded)
        assertTrue(decoded!!.battery.isExactOnePercent)
        assertEquals(CaseLidState.CLOSED, decoded.lidState)
        assertEquals(72, decoded.battery.left.levelPercent)
        assertTrue(decoded.battery.left.status.isCharging)
        assertEquals(81, decoded.battery.right.levelPercent)
        assertTrue(decoded.battery.right.status.isCharging)
        assertEquals(53, decoded.battery.case.levelPercent)
        assertFalse(decoded.battery.case.status.isCharging)
    }

    @Test
    fun `paired proximity scan filter uses 27-byte Apple Continuity prefix`() {
        val (data, mask) = BleProximityScanner.buildPairedProximityFilterData()
        assertEquals(27, data.size)
        assertEquals(27, mask.size)
        assertEquals(0x07.toByte(), data[0])
        assertEquals(0x19.toByte(), data[1])
        assertEquals(0xFF.toByte(), mask[0])
        assertEquals(0xFF.toByte(), mask[1])
        assertEquals(0x00.toByte(), mask[2])
    }
}
