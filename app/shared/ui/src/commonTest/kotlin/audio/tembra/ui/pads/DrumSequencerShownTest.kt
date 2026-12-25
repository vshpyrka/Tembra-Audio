package audio.tembra.ui.pads

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which builds show the drum sequencer (the owner's decision of 2026-12-25: hidden from release builds while it is
 * tested by hand): debug builds, whose UI tests drive it, and measurement builds, whose journeys and baseline profile go
 * through Pads, show it; a release build does not.
 */
class DrumSequencerShownTest {

    @Test
    fun aDebugBuildShowsTheDrumSequencer() {
        assertTrue(drumSequencerShown(debugBuild = true, measurementBuild = false))
    }

    @Test
    fun aMeasurementBuildShowsTheDrumSequencer() {
        assertTrue(drumSequencerShown(debugBuild = false, measurementBuild = true))
    }

    @Test
    fun aReleaseBuildHidesTheDrumSequencer() {
        assertFalse(drumSequencerShown(debugBuild = false, measurementBuild = false))
    }
}
