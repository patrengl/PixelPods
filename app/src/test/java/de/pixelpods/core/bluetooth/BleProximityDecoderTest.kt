package de.pixelpods.core.bluetooth

import de.pixelpods.core.model.ChargingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BleProximityDecoderTest {

    @Test
    fun `decodes AirPods Pro 2 USB-C proximity beacon accurately`() {
        // 0x07 = Proximity Pairing, 0x19 = Length, 0x01 = Paired
        // 0x24 0x20 = AirPods Pro 2 (USB-C)
        // Status = 0x2A (Primary Left + In-Ear)
        // Pods = 0x98 (Left = 90%, Right = 80%)
        // CaseFlags = 0x47 (Case charging = 0x4, Case battery = 70%)
        // Lid = 0x02 (Lid open, count = 2)
        val mfgData = byteArrayOf(
            0x07, 0x19, 0x01,
            0x24, 0x20,
            0x2A,
            0x98.toByte(),
            0x47,
            0x02,
            0x00
        )

        val decoded = BleProximityDecoder.decodeManufacturerData(mfgData)
        assertNotNull(decoded)
        assertTrue(decoded!!.isAirPodsPro2)
        assertEquals("AirPods Pro 2 (USB-C)", decoded.modelName)
        assertEquals(90, decoded.battery.left.levelPercent)
        assertEquals(80, decoded.battery.right.levelPercent)
        assertEquals(70, decoded.battery.case.levelPercent)
        assertEquals(ChargingStatus.CHARGING, decoded.battery.case.status)
        assertTrue(decoded.bothOrOneInEar)
        assertTrue(decoded.isLidOpen)
        assertEquals(2, decoded.lidFlipCount)
    }

    @Test
    fun `handles disconnected component nibble 0xF cleanly`() {
        val mfgData = byteArrayOf(
            0x07, 0x19, 0x01,
            0x14, 0x20, // AirPods Pro 2 Lightning
            0x20,
            0xAF.toByte(), // Left = 100%, Right = Disconnected (0xF)
            0x0F,          // Case = Disconnected (0xF)
            0x08,          // Lid closed
            0x00
        )

        val decoded = BleProximityDecoder.decodeManufacturerData(mfgData)
        assertNotNull(decoded)
        assertTrue(decoded!!.isAirPodsPro2)
        assertEquals(100, decoded.battery.left.levelPercent)
        assertNull(decoded.battery.right.levelPercent)
        assertEquals(ChargingStatus.DISCONNECTED, decoded.battery.right.status)
        assertNull(decoded.battery.case.levelPercent)
        assertFalse(decoded.isLidOpen)
    }
}
