package de.pixelpods.core.media

import de.pixelpods.core.model.PodPlacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InEarMediaControllerTest {

    @Test
    fun `pauses when one bud leaves ear and resumes when reinserted`() {
        val controller = InEarMediaController()

        // Beide im Ohr während Musik läuft -> kein Event
        assertNull(
            controller.onPlacementChanged(
                primary = PodPlacement.IN_EAR,
                secondary = PodPlacement.IN_EAR,
                autoPauseEnabled = true,
                isMediaCurrentlyPlaying = true
            )
        )

        // Ein AirPod herausgenommen -> PAUSE
        assertEquals(
            MediaControlAction.PAUSE,
            controller.onPlacementChanged(
                primary = PodPlacement.IN_EAR,
                secondary = PodPlacement.OUT_OF_EAR,
                autoPauseEnabled = true,
                isMediaCurrentlyPlaying = true
            )
        )

        // Wieder eingesetzt -> RESUME
        assertEquals(
            MediaControlAction.RESUME,
            controller.onPlacementChanged(
                primary = PodPlacement.IN_EAR,
                secondary = PodPlacement.IN_EAR,
                autoPauseEnabled = true,
                isMediaCurrentlyPlaying = false
            )
        )
    }

    @Test
    fun `does not auto-resume if user had manually paused playback`() {
        val controller = InEarMediaController()

        controller.onPlacementChanged(
            primary = PodPlacement.IN_EAR,
            secondary = PodPlacement.IN_EAR,
            autoPauseEnabled = true,
            isMediaCurrentlyPlaying = false
        )

        // Herausnehmen bei bereits pausierter Musik -> kein PAUSE
        assertNull(
            controller.onPlacementChanged(
                primary = PodPlacement.IN_EAR,
                secondary = PodPlacement.OUT_OF_EAR,
                autoPauseEnabled = true,
                isMediaCurrentlyPlaying = false
            )
        )

        // Wiedereinsetzen -> kein ungewolltes RESUME
        assertNull(
            controller.onPlacementChanged(
                primary = PodPlacement.IN_EAR,
                secondary = PodPlacement.IN_EAR,
                autoPauseEnabled = true,
                isMediaCurrentlyPlaying = false
            )
        )
    }
}
