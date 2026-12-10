package de.pixelpods.core.telephony

import de.pixelpods.core.bluetooth.AapIncomingEvent
import de.pixelpods.core.bluetooth.AapProtocol
import de.pixelpods.core.bluetooth.AapProtocol.toHexString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class HeadMotionTrackerTest {

    @Test
    fun `calibrates after 10 neutral samples and outputs zero angles`() {
        val tracker = HeadMotionTracker()
        repeat(9) {
            val frame = tracker.onSample(19000, 1000, 1000, 10, -20)
            assertFalse(frame.isCalibrated)
        }
        val calibrated = tracker.onSample(19000, 1000, 1000, 15, -25)
        assertTrue(calibrated.isCalibrated)
        assertEquals(0f, calibrated.pitchDeg, 0.01f)
        assertEquals(0f, calibrated.yawDeg, 0.01f)
        assertEquals(0f, calibrated.rollDeg, 0.01f)
        assertEquals(10L, calibrated.sampleCount)
    }

    @Test
    fun `computes pitch, yaw, roll in degrees and clamps to limits`() {
        val tracker = HeadMotionTracker(calibrationSampleTarget = 3)
        repeat(3) {
            tracker.onSample(0, 0, 0, 0, 0)
        }

        // Pitch = (o2Norm + o3Norm) / 2 / 32000 * 180 -> +8000 / 32000 * 180 = +45 deg
        val pitchFrame = tracker.onSample(0, 8000, 8000, 50, 400)
        assertTrue(pitchFrame.isCalibrated)
        assertEquals(45.0f, pitchFrame.pitchDeg, 0.1f)
        assertEquals(0.0f, pitchFrame.yawDeg, 0.1f)
        assertEquals(8000.toShort(), pitchFrame.pitchDeltaRaw)

        // Yaw = (o2Norm - o3Norm) / 2 / 32000 * 180 -> (8000 - (-8000)) / 2 = +8000 -> +45 deg
        val yawFrame = tracker.onSample(0, 8000, -8000, -600, 20)
        assertEquals(0.0f, yawFrame.pitchDeg, 0.1f)
        assertEquals(45.0f, yawFrame.yawDeg, 0.1f)
        assertEquals(8000.toShort(), yawFrame.yawDeltaRaw)

        // Clamping test
        val clampedFrame = tracker.onSample(32000, 32000, 32000, 0, 0)
        assertTrue(clampedFrame.pitchDeg <= 90f)
        assertTrue(clampedFrame.rollDeg <= 90f)
    }

    @Test
    fun `recalibrate resets baseline to new resting position`() {
        val tracker = HeadMotionTracker(calibrationSampleTarget = 3)
        repeat(3) {
            tracker.onSample(0, 0, 0, 0, 0)
        }
        val moved = tracker.onSample(0, 8000, 8000, 0, 0)
        assertEquals(45.0f, moved.pitchDeg, 0.1f)

        tracker.recalibrate()
        repeat(2) {
            val f = tracker.onSample(0, 8000, 8000, 0, 0)
            assertFalse(f.isCalibrated)
        }
        val reZeroed = tracker.onSample(0, 8000, 8000, 0, 0)
        assertTrue(reZeroed.isCalibrated)
        assertEquals(0.0f, reZeroed.pitchDeg, 0.1f)
    }

    @Test
    fun `acceleration history caps at maxHistorySize`() {
        val tracker = HeadMotionTracker(maxHistorySize = 80)
        repeat(120) { idx ->
            tracker.onSample(0, 0, 0, idx.toShort(), (-idx).toShort())
        }
        val last = tracker.onSample(0, 0, 0, 999, -999)
        assertEquals(80, last.accelHistory.size)
        assertEquals(999f to -999f, last.accelHistory.last())
    }

    @Test
    fun `parses valid 70-byte 0x17 sensor frame and ignores non-sensor HID descriptor`() {
        val sensorFrame = ByteArray(70).apply {
            this[0] = 0x04
            this[1] = 0x00
            this[2] = 0x04
            this[3] = 0x00
            this[4] = 0x17
            this[5] = 0x00
            this[8] = 0x10
            this[9] = 0x00
            this[10] = 0x44
            this[11] = 0x00
        }
        ByteBuffer.wrap(sensorFrame).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(43, 1234)
            putShort(45, -567)
            putShort(47, 890)
            putShort(51, 321)
            putShort(53, -654)
        }

        val parsed = AapProtocol.parseIncomingPacket(sensorFrame) as? AapIncomingEvent.HeadTrackingSample
        assertNotNull(parsed)
        assertEquals(1234.toShort(), parsed!!.pitchRaw)
        assertEquals((-567).toShort(), parsed.yawRaw)
        assertEquals(890.toShort(), parsed.rollRaw)
        assertEquals(321.toShort(), parsed.horizontalAccel)
        assertEquals((-654).toShort(), parsed.verticalAccel)

        // Non-sensor 0x17 HID descriptor packet (byte[10]=0xD4, byte[11]=0x01) must be ignored
        val hidDescriptor = ByteArray(80).apply {
            this[0] = 0x04
            this[1] = 0x00
            this[2] = 0x04
            this[3] = 0x00
            this[4] = 0x17
            this[5] = 0x00
            this[8] = 0x10
            this[9] = 0x00
            this[10] = 0xD4.toByte()
            this[11] = 0x01
        }
        assertNull(AapProtocol.parseIncomingPacket(hidDescriptor))
    }

    @Test
    fun `alternate head tracking start and stop commands produce exact AAP bytes`() {
        assertEquals(
            "04 00 04 00 17 00 00 00 10 00 0F 00 08 73 42 0B 08 10 10 02 1A 05 01 40 9C 00 00",
            AapProtocol.buildAlternateStartHeadTrackingCommand().toHexString()
        )
        assertEquals(
            "04 00 04 00 17 00 00 00 10 00 0F 00 08 75 42 0B 08 10 10 02 1A 05 01 00 00 00 00",
            AapProtocol.buildAlternateStopHeadTrackingCommand().toHexString()
        )
        assertEquals(
            "04 00 04 00 0F 00 FF FF EF FF",
            AapProtocol.buildRequestNotificationsCompat().toHexString()
        )
    }
}
