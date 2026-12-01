package de.pixelpods.core.bluetooth

import de.pixelpods.core.bluetooth.AapProtocol.toHexString
import de.pixelpods.core.model.ChargingStatus
import de.pixelpods.core.model.ComponentBattery
import de.pixelpods.core.model.PodsBatteryState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class ClosedCaseAndRpaTest {

    private fun hexToBytes(hex: String): ByteArray =
        hex.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `parses real 47-byte AirPods Pro 2 USB-C AAP 0x0031 IRK and ENC key packet`() {
        assertEquals(
            "04 00 04 00 30 00 05 00",
            AapProtocol.buildRequestBleKeys().toHexString()
        )

        val realCapture = hexToBytes(
            "04 00 04 00 31 00 02 " +
                "01 00 10 00 A0 94 D4 BB 03 29 03 27 99 39 14 8D C4 64 60 95 " +
                "04 00 10 00 80 45 5C F4 F7 74 39 B8 4F AF 74 C8 4E 02 17 B7"
        )
        assertEquals(47, realCapture.size)

        val evt = AapProtocol.parseIncomingPacket(realCapture) as? AapIncomingEvent.BleKeysReceived
        assertNotNull(evt)
        assertNotNull(evt!!.irk)
        assertNotNull(evt.encKey)
        assertEquals(16, evt.irk!!.size)
        assertEquals(0xA0.toByte(), evt.irk!![0])
        assertEquals(0x95.toByte(), evt.irk!![15])
        assertEquals(16, evt.encKey!!.size)
        assertEquals(0x80.toByte(), evt.encKey!![0])
        assertEquals(0xB7.toByte(), evt.encKey!![15])
    }

    @Test
    fun `RpaAddressResolver matches valid Bluetooth Core Spec RPA and rejects foreign MACs`() {
        val irk = hexToBytes("A0 94 D4 BB 03 29 03 27 99 39 14 8D C4 64 60 95")
        // Erzeuge gültige RPA gemäß Bluetooth Core Spec: prand (MSB 01xxxxxx = 0x5A, 0x12, 0x34)
        val prandLittleEndian = byteArrayOf(0x34, 0x12, 0x5A)
        val rPadded = ByteArray(16).apply {
            prandLittleEndian.copyInto(this, 0, 0, 3)
        }
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(irk.reversedArray(), "AES"))
        val hashLittleEndian = cipher.doFinal(rPadded.reversedArray()).reversedArray().copyOfRange(0, 3)

        val fullRpaBigEndian = (hashLittleEndian + prandLittleEndian).reversedArray()
        val macStr = fullRpaBigEndian.joinToString(":") { "%02X".format(it.toInt() and 0xFF) }

        assertTrue(RpaAddressResolver.matchesIrk(macStr, irk))
        assertFalse(RpaAddressResolver.matchesIrk("5A:12:34:00:00:00", irk))
        assertFalse(RpaAddressResolver.matchesIrk("AA:BB:CC:DD:EE:FF", irk))
    }

    @Test
    fun `BatteryStateMerger retains closed case battery and prevents 10-percent jitter`() {
        val exactFromCase = PodsBatteryState(
            left = ComponentBattery(94, ChargingStatus.DISCHARGING),
            right = ComponentBattery(92, ChargingStatus.DISCHARGING),
            case = ComponentBattery(76, ChargingStatus.DISCHARGING),
            isExactOnePercent = true
        )

        // AAP meldet bei geschlossenem leerem Case `case = DISCONNECTED` -> 76% muss erhalten bleiben!
        val aapOutOfCase = PodsBatteryState(
            left = ComponentBattery(93, ChargingStatus.DISCHARGING),
            right = ComponentBattery(91, ChargingStatus.DISCHARGING),
            case = ComponentBattery(null, ChargingStatus.DISCONNECTED),
            isExactOnePercent = true
        )
        val afterAap = BatteryStateMerger.merge(
            previous = exactFromCase,
            incoming = aapOutOfCase,
            previousExactTimestampMs = 1000L,
            nowMs = 5000L
        )
        assertEquals(93, afterAap.left.levelPercent)
        assertEquals(91, afterAap.right.levelPercent)
        assertEquals(76, afterAap.case.levelPercent)

        // Kurz darauf trifft ein grobes 10%-Fallback-Paket ein (90% / 90% / 80%) -> darf 93%/91%/76% NICHT überschreiben!
        val coarseFrame = PodsBatteryState(
            left = ComponentBattery(90, ChargingStatus.DISCHARGING),
            right = ComponentBattery(90, ChargingStatus.DISCHARGING),
            case = ComponentBattery(80, ChargingStatus.DISCHARGING),
            isExactOnePercent = false
        )
        val afterCoarse = BatteryStateMerger.merge(
            previous = afterAap,
            incoming = coarseFrame,
            previousExactTimestampMs = 5000L,
            nowMs = 15_000L
        )
        assertEquals(93, afterCoarse.left.levelPercent)
        assertEquals(91, afterCoarse.right.levelPercent)
        assertEquals(76, afterCoarse.case.levelPercent)
        assertTrue(afterCoarse.isExactOnePercent)
    }
}
