package de.pixelpods.core.bluetooth

import de.pixelpods.core.bluetooth.AapProtocol.toHexString
import de.pixelpods.core.model.ChargingStatus
import de.pixelpods.core.model.MicrophoneMode
import de.pixelpods.core.model.NoiseControlMode
import de.pixelpods.core.model.PodPlacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AapProtocolTest {

    private fun hexToBytes(hex: String): ByteArray =
        hex.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `three-step handshake packets match captured AirPods Pro 2 bytes`() {
        assertEquals(
            "00 00 04 00 01 00 02 00 00 00 00 00 00 00 00 00",
            AapProtocol.buildHandshake().toHexString()
        )
        assertEquals(
            "04 00 04 00 4D 00 FF 00 00 00 00 00 00 00",
            AapProtocol.buildEnablePro2Features().toHexString()
        )
        assertEquals(
            "04 00 04 00 0F 00 FF FF FF FF",
            AapProtocol.buildRequestNotifications().toHexString()
        )
    }

    @Test
    fun `noise control commands produce exact AAP frames`() {
        assertEquals(
            "04 00 04 00 09 00 0D 01 00 00 00",
            AapProtocol.buildNoiseControlCommand(NoiseControlMode.OFF).toHexString()
        )
        assertEquals(
            "04 00 04 00 09 00 0D 02 00 00 00",
            AapProtocol.buildNoiseControlCommand(NoiseControlMode.ANC).toHexString()
        )
        assertEquals(
            "04 00 04 00 09 00 0D 03 00 00 00",
            AapProtocol.buildNoiseControlCommand(NoiseControlMode.TRANSPARENCY).toHexString()
        )
        assertEquals(
            "04 00 04 00 09 00 0D 04 00 00 00",
            AapProtocol.buildNoiseControlCommand(NoiseControlMode.ADAPTIVE).toHexString()
        )
    }

    @Test
    fun `adaptive noise slider clamps to 0-100 and formats byte`() {
        assertEquals(
            "04 00 04 00 09 00 2E 32 00 00 00",
            AapProtocol.buildAdaptiveNoiseStrengthCommand(50).toHexString()
        )
        assertEquals(
            "04 00 04 00 09 00 2E 64 00 00 00",
            AapProtocol.buildAdaptiveNoiseStrengthCommand(140).toHexString()
        )
        assertEquals(
            "04 00 04 00 09 00 2E 00 00 00 00",
            AapProtocol.buildAdaptiveNoiseStrengthCommand(-10).toHexString()
        )
    }

    @Test
    fun `stem long press bitmasks match AirPods Pro 2 specification`() {
        // ANC (2) + Transparency (4) = 0x06
        assertEquals(
            "04 00 04 00 09 00 1A 06 00 00 00",
            AapProtocol.buildStemLongPressCycleCommand(
                setOf(NoiseControlMode.ANC, NoiseControlMode.TRANSPARENCY)
            ).toHexString()
        )
        // ANC (2) + Transparency (4) + Adaptive (8) = 0x0E
        assertEquals(
            "04 00 04 00 09 00 1A 0E 00 00 00",
            AapProtocol.buildStemLongPressCycleCommand(
                setOf(
                    NoiseControlMode.ANC,
                    NoiseControlMode.TRANSPARENCY,
                    NoiseControlMode.ADAPTIVE
                )
            ).toHexString()
        )
        // Alle 4 Modi = 0x0F
        assertEquals(
            "04 00 04 00 09 00 1A 0F 00 00 00",
            AapProtocol.buildStemLongPressCycleCommand(NoiseControlMode.entries.toSet()).toHexString()
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `stem long press rejects fewer than two modes`() {
        AapProtocol.buildStemLongPressCycleCommand(setOf(NoiseControlMode.ANC))
    }

    @Test
    fun `headphone call accommodation packet has 140 bytes and sets phone boost byte`() {
        val pkt = AapProtocol.buildHeadphoneCallAccommodationCommand(enablePhoneVoiceClarity = true)
        assertEquals(140, pkt.size)
        assertEquals(0x53.toByte(), pkt[4])
        assertEquals(0x01.toByte(), pkt[10]) // Phone clarity enabled
        assertEquals(0x02.toByte(), pkt[11]) // Media assist disabled
    }

    @Test
    fun `parses real AirPods Pro 2 battery packet accurately`() {
        // Aus AAP Definitions.md: Right=100% discharging, Left=99% charging, Case=17% discharging
        val raw = hexToBytes("04 00 04 00 04 00 03 02 01 64 02 01 04 01 63 01 01 08 01 11 02 01")
        val event = AapProtocol.parseIncomingPacket(raw) as? AapIncomingEvent.BatteryUpdate
        assertNotNull(event)
        val bat = event!!.battery
        assertTrue(bat.isExactOnePercent)
        assertEquals(99, bat.left.levelPercent)
        assertEquals(ChargingStatus.CHARGING, bat.left.status)
        assertEquals(100, bat.right.levelPercent)
        assertEquals(ChargingStatus.DISCHARGING, bat.right.status)
        assertEquals(17, bat.case.levelPercent)
        assertEquals(ChargingStatus.DISCHARGING, bat.case.status)
    }

    @Test
    fun `parses ear detection, noise control, conversation ducking, and mic mode`() {
        val earEvt = AapProtocol.parseIncomingPacket(
            hexToBytes("04 00 04 00 06 00 00 02")
        ) as AapIncomingEvent.EarDetectionUpdate
        assertEquals(PodPlacement.IN_EAR, earEvt.primary)
        assertEquals(PodPlacement.IN_CASE, earEvt.secondary)

        val noiseEvt = AapProtocol.parseIncomingPacket(
            hexToBytes("04 00 04 00 09 00 0D 04 00 00 00")
        ) as AapIncomingEvent.NoiseModeChanged
        assertEquals(NoiseControlMode.ADAPTIVE, noiseEvt.mode)

        val caStateEvt = AapProtocol.parseIncomingPacket(
            hexToBytes("04 00 04 00 09 00 28 01 00 00 00")
        ) as AapIncomingEvent.ConversationAwarenessStateChanged
        assertTrue(caStateEvt.enabled)

        val duckSpeak = AapProtocol.parseIncomingPacket(
            hexToBytes("04 00 04 00 4B 00 02 00 01 01")
        ) as AapIncomingEvent.ConversationDuckingEvent
        assertTrue(duckSpeak.isSpeaking)

        val duckStop = AapProtocol.parseIncomingPacket(
            hexToBytes("04 00 04 00 4B 00 02 00 01 09")
        ) as AapIncomingEvent.ConversationDuckingEvent
        assertFalse(duckStop.isSpeaking)

        val micEvt = AapProtocol.parseIncomingPacket(
            hexToBytes("04 00 04 00 09 00 01 02 00 00 00")
        ) as AapIncomingEvent.MicrophoneModeChanged
        assertEquals(MicrophoneMode.ALWAYS_LEFT, micEvt.mode)
    }

    @Test
    fun `parses device metadata packet without crashing`() {
        val raw = hexToBytes(
            "04 00 04 00 1D 00 02 D5 00 04 00 " +
                "41 69 72 50 6F 64 73 20 50 72 6F 00 " +
                "41 33 30 34 38 00 " +
                "41 70 70 6C 65 20 49 6E 63 2E 00 " +
                "51 58 4E 52 48 48 59 58 50 36 00 " +
                "37 41 33 30 35 00"
        )
        val metaEvt = AapProtocol.parseIncomingPacket(raw) as? AapIncomingEvent.MetadataReceived
        assertNotNull(metaEvt)
        assertEquals("AirPods Pro", metaEvt!!.metadata.name)
        assertEquals("A3048", metaEvt.metadata.modelNumber)
        assertEquals("QXNRHHYXP6", metaEvt.metadata.serialNumber)
        assertEquals("7A305", metaEvt.metadata.firmwareVersion)
    }

    @Test
    fun `malformed or truncated frames never throw`() {
        assertNull(AapProtocol.parseIncomingPacket(byteArrayOf()))
        assertNull(AapProtocol.parseIncomingPacket(byteArrayOf(0x04, 0x00, 0x04)))
        assertNull(AapProtocol.parseIncomingPacket(hexToBytes("04 00 04 00 04 00 03 02")))
    }
}
