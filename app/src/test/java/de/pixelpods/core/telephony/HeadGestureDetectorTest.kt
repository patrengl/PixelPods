package de.pixelpods.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HeadGestureDetectorTest {

    @Test
    fun `detects vertical nod with reversal as NOD_ACCEPT`() {
        val detector = HeadGestureDetector()
        // Ruhelage kalibrieren
        repeat(5) { idx ->
            assertNull(detector.onSample(pitchRaw = 0, yawRaw = 0, timestampMs = idx * 20L))
        }

        // Kopf nach unten (+1600) und zurück nach oben (-1400)
        assertNull(detector.onSample(pitchRaw = 1600, yawRaw = 50, timestampMs = 200L))
        val detected = detector.onSample(pitchRaw = -1400, yawRaw = -40, timestampMs = 420L)

        assertNotNull(detected)
        assertEquals(HeadGestureType.NOD_ACCEPT, detected!!.type)

        // Cooldown verhindert sofortige Doppelauslösung
        val duplicate = detector.onSample(pitchRaw = 1700, yawRaw = 0, timestampMs = 600L)
        assertNull(duplicate)
    }

    @Test
    fun `detects horizontal shake with reversal as SHAKE_REJECT`() {
        val detector = HeadGestureDetector()
        repeat(5) { idx ->
            detector.onSample(pitchRaw = 0, yawRaw = 0, timestampMs = idx * 20L)
        }

        assertNull(detector.onSample(pitchRaw = 30, yawRaw = -1700, timestampMs = 200L))
        val detected = detector.onSample(pitchRaw = -20, yawRaw = 1650, timestampMs = 450L)

        assertNotNull(detected)
        assertEquals(HeadGestureType.SHAKE_REJECT, detected!!.type)
    }

    @Test
    fun `single head turn without reversal does not false-trigger`() {
        val detector = HeadGestureDetector()
        repeat(5) { idx ->
            detector.onSample(pitchRaw = 0, yawRaw = 0, timestampMs = idx * 20L)
        }

        assertNull(detector.onSample(pitchRaw = 0, yawRaw = 1800, timestampMs = 200L))
        assertNull(detector.onSample(pitchRaw = 0, yawRaw = 1900, timestampMs = 300L))
        assertNull(detector.onSample(pitchRaw = 0, yawRaw = 200, timestampMs = 450L))
    }
}
