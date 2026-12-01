package de.pixelpods.core.telephony

import de.pixelpods.core.bluetooth.AapProtocol
import de.pixelpods.core.bluetooth.AapProtocol.toHexString
import de.pixelpods.core.model.CallEnhancerSettings
import de.pixelpods.core.model.MicrophoneMode
import de.pixelpods.core.model.NoiseControlMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartCallEnhancerTest {

    @Test
    fun `switches from ANC to Transparency during call, pauses CA, and restores both after call`() {
        val coordinator = SmartCallSessionCoordinator()
        val settings = CallEnhancerSettings(
            autoTransparencyOnCall = true,
            callListeningMode = NoiseControlMode.TRANSPARENCY,
            pauseConversationAwarenessInCall = true,
            enableCallVoiceBoost = true,
            headGesturesForCalls = true,
            preferredMicMode = MicrophoneMode.ALWAYS_RIGHT,
            singlePressMuteInCall = true
        )

        // 1. Eingehender Anruf klingelt -> IMU Head Tracking startet
        val ringingCmds = coordinator.onCallPhaseChanged(
            newPhase = PhoneCallPhase.RINGING,
            currentNoiseMode = NoiseControlMode.ANC,
            currentConversationAwareness = true,
            settings = settings
        )
        assertTrue(coordinator.isHeadTrackingStreaming)
        assertEquals(1, ringingCmds.size)
        assertEquals(
            AapProtocol.buildStartHeadTrackingCommand().toHexString(),
            ringingCmds.first().toHexString()
        )

        // 2. Anruf angenommen -> IMU stoppt, Transparenz ein, CA aus, Mic Rechts, Voice Boost ein
        val activeCmds = coordinator.onCallPhaseChanged(
            newPhase = PhoneCallPhase.ACTIVE_CALL,
            currentNoiseMode = NoiseControlMode.ANC,
            currentConversationAwareness = true,
            settings = settings
        ).map { it.toHexString() }

        assertFalse(coordinator.isHeadTrackingStreaming)
        assertTrue(activeCmds.contains(AapProtocol.buildStopHeadTrackingCommand().toHexString()))
        assertTrue(
            activeCmds.contains(
                AapProtocol.buildNoiseControlCommand(NoiseControlMode.TRANSPARENCY).toHexString()
            )
        )
        assertTrue(
            activeCmds.contains(
                AapProtocol.buildConversationAwarenessCommand(false).toHexString()
            )
        )
        assertTrue(
            activeCmds.contains(
                AapProtocol.buildMicrophoneModeCommand(MicrophoneMode.ALWAYS_RIGHT).toHexString()
            )
        )

        // 3. Anruf beendet -> ANC und Conversation Awareness werden automatisch wiederhergestellt
        val endCmds = coordinator.onCallPhaseChanged(
            newPhase = PhoneCallPhase.IDLE,
            currentNoiseMode = NoiseControlMode.TRANSPARENCY,
            currentConversationAwareness = false,
            settings = settings
        ).map { it.toHexString() }

        assertTrue(
            endCmds.contains(
                AapProtocol.buildNoiseControlCommand(NoiseControlMode.ANC).toHexString()
            )
        )
        assertTrue(
            endCmds.contains(
                AapProtocol.buildConversationAwarenessCommand(true).toHexString()
            )
        )
    }
}
