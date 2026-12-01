package de.pixelpods.core.media

import de.pixelpods.core.model.PodPlacement

enum class MediaControlAction {
    PAUSE,
    RESUME
}

/**
 * Zustandsmaschine für die automatische Wiedergabesteuerung bei Trageerkennung (In-Ear Detection).
 *
 * Regeln:
 * - Wird mindestens ein vorher getragener AirPod aus dem Ohr genommen -> genau 1x PAUSE senden.
 * - Wird der AirPod wieder eingesetzt -> nur dann RESUME senden, wenn zuvor durch Herausnehmen pausiert wurde.
 * - Werden beide AirPods ins Case gelegt -> kein doppeltes PAUSE-Event.
 */
class InEarMediaController {

    private var wasBothInEar: Boolean = false
    private var pausedByEarRemoval: Boolean = false

    fun reset() {
        wasBothInEar = false
        pausedByEarRemoval = false
    }

    fun onPlacementChanged(
        primary: PodPlacement,
        secondary: PodPlacement,
        autoPauseEnabled: Boolean,
        isMediaCurrentlyPlaying: Boolean
    ): MediaControlAction? {
        if (!autoPauseEnabled) {
            wasBothInEar = primary == PodPlacement.IN_EAR && secondary == PodPlacement.IN_EAR
            pausedByEarRemoval = false
            return null
        }

        val bothInEarNow = primary == PodPlacement.IN_EAR && secondary == PodPlacement.IN_EAR
        val bothInCaseNow = primary == PodPlacement.IN_CASE && secondary == PodPlacement.IN_CASE

        if (bothInCaseNow) {
            val shouldPause = (wasBothInEar || isMediaCurrentlyPlaying) && !pausedByEarRemoval
            wasBothInEar = false
            pausedByEarRemoval = false
            return if (shouldPause && isMediaCurrentlyPlaying) MediaControlAction.PAUSE else null
        }

        // Übergang: Beide im Ohr -> Mindestens einer herausgenommen
        if (wasBothInEar && !bothInEarNow) {
            wasBothInEar = false
            if (isMediaCurrentlyPlaying) {
                pausedByEarRemoval = true
                return MediaControlAction.PAUSE
            }
            return null
        }

        // Übergang: Zurück ins Ohr gesetzt
        if (!wasBothInEar && bothInEarNow) {
            wasBothInEar = true
            if (pausedByEarRemoval) {
                pausedByEarRemoval = false
                return MediaControlAction.RESUME
            }
        }

        return null
    }
}
