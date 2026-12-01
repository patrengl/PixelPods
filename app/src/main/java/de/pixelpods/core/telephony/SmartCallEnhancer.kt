package de.pixelpods.core.telephony

import de.pixelpods.core.bluetooth.AapProtocol
import de.pixelpods.core.model.CallEnhancerSettings
import de.pixelpods.core.model.NoiseControlMode

/**
 * Repräsentiert den aktuellen Telefonie-Zustand auf dem Pixel 8 Pro
 * (sowohl klassische Mobilfunktelefonie als auch VoIP wie WhatsApp, Signal, Meet, Teams).
 */
enum class PhoneCallPhase {
    IDLE,
    RINGING,
    ACTIVE_CALL
}

/**
 * Reine, vollständig testbare Steuerlogik für den "Smart Call Enhancer":
 *
 * 1. Klingelt das Pixel 8 Pro (`RINGING`) und Kopfgesten sind aktiv:
 *    -> Startet den 50-Hz-IMU-Stream (`0x0017`), damit Kopfnicken annimmt und Kopfschütteln ablehnt.
 * 2. Beginnt ein Gespräch (`ACTIVE_CALL` über Mobilfunk oder VoIP):
 *    -> Stoppt den IMU-Stream.
 *    -> Speichert den aktuellen Geräuschmodus (z. B. ANC) und Conversation-Awareness-Status.
 *    -> Wechselt automatisch auf Transparenz (natürliche Wahrnehmung der eigenen Stimme ohne Okklusion).
 *    -> Pausiert Conversation Awareness (verhindert, dass WhatsApp/Teams beim eigenen Sprechen leiser geregelt wird).
 *    -> Aktiviert H2-Sprachklarheit (Headphone Accommodations Phone-Flag) & gewünschtes Mikrofon.
 * 3. Endet das Gespräch (`IDLE`):
 *    -> Stellt den vorherigen Geräuschmodus und Conversation-Awareness-Status automatisch wieder her.
 */
class SmartCallSessionCoordinator {

    private var currentPhase: PhoneCallPhase = PhoneCallPhase.IDLE
    private var savedNoiseModeBeforeCall: NoiseControlMode? = null
    private var savedConversationAwarenessBeforeCall: Boolean? = null
    private var headTrackingActive: Boolean = false

    val phase: PhoneCallPhase get() = currentPhase
    val isHeadTrackingStreaming: Boolean get() = headTrackingActive

    /**
     * Berechnet die zu sendenden AAP-Befehle bei einer Änderung des Telefonie-/VoIP-Zustands.
     */
    fun onCallPhaseChanged(
        newPhase: PhoneCallPhase,
        currentNoiseMode: NoiseControlMode,
        currentConversationAwareness: Boolean,
        settings: CallEnhancerSettings
    ): List<ByteArray> {
        if (newPhase == currentPhase) return emptyList()

        val commands = mutableListOf<ByteArray>()
        val previousPhase = currentPhase
        currentPhase = newPhase

        when (newPhase) {
            PhoneCallPhase.RINGING -> {
                if (settings.headGesturesForCalls && !headTrackingActive) {
                    headTrackingActive = true
                    commands += AapProtocol.buildStartHeadTrackingCommand()
                }
            }

            PhoneCallPhase.ACTIVE_CALL -> {
                if (headTrackingActive) {
                    headTrackingActive = false
                    commands += AapProtocol.buildStopHeadTrackingCommand()
                }

                // Ursprünglichen Zustand nur beim ersten Eintritt in ein Gespräch sichern
                if (previousPhase != PhoneCallPhase.ACTIVE_CALL) {
                    savedNoiseModeBeforeCall = currentNoiseMode
                    savedConversationAwarenessBeforeCall = currentConversationAwareness
                }

                if (settings.autoTransparencyOnCall && currentNoiseMode != settings.callListeningMode) {
                    commands += AapProtocol.buildNoiseControlCommand(settings.callListeningMode)
                }

                if (settings.pauseConversationAwarenessInCall && currentConversationAwareness) {
                    commands += AapProtocol.buildConversationAwarenessCommand(false)
                }

                commands += AapProtocol.buildMicrophoneModeCommand(settings.preferredMicMode)
                commands += AapProtocol.buildCallControlsCommand(settings.singlePressMuteInCall)

                if (settings.enableCallVoiceBoost) {
                    commands += AapProtocol.buildHeadphoneCallAccommodationCommand(
                        enablePhoneVoiceClarity = true
                    )
                }
            }

            PhoneCallPhase.IDLE -> {
                if (headTrackingActive) {
                    headTrackingActive = false
                    commands += AapProtocol.buildStopHeadTrackingCommand()
                }

                savedNoiseModeBeforeCall?.let { priorMode ->
                    if (settings.autoTransparencyOnCall) {
                        commands += AapProtocol.buildNoiseControlCommand(priorMode)
                    }
                }
                savedConversationAwarenessBeforeCall?.let { priorCa ->
                    if (settings.pauseConversationAwarenessInCall && priorCa) {
                        commands += AapProtocol.buildConversationAwarenessCommand(true)
                    }
                }

                savedNoiseModeBeforeCall = null
                savedConversationAwarenessBeforeCall = null
            }
        }

        return commands
    }
}
