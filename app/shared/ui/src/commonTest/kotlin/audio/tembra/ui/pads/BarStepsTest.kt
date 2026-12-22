package audio.tembra.ui.pads

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.drums.StepGrid
import audio.tembra.core.metronome.TimeSignature
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * One bar of the pattern on show as the step field and the overview draw it (feature 014, data-model §4.2): compared
 * by content, so equal bars are one value to composition, which skips the field when its bar has not changed.
 */
class BarStepsTest {

    private val fourFour = StepGrid.of(TimeSignature.FourFour)
    private val threeFour = StepGrid.of(TimeSignature.ThreeFour)
    private val kickOnOne = StepAddress(DrumSound.Kick, 0, 0)

    @Test
    fun equalBarsAreOneValueAndHashAlike() {
        val one = BarSteps.of(Pattern.empty().with(kickOnOne, HitLevel.Accent), 0, fourFour)
        // Another pattern whose first bar holds the same hits: the second bar is not this bar's business.
        val same = BarSteps.of(Pattern.empty(2).with(kickOnOne, HitLevel.Accent).with(StepAddress(DrumSound.Snare, 1, 4), HitLevel.Normal), 0, fourFour)
        assertEquals(one, same)
        assertEquals(one.hashCode(), same.hashCode())
        assertNotEquals(one, BarSteps.of(Pattern.empty().with(kickOnOne, HitLevel.Soft), 0, fourFour), "another level")
        assertNotEquals(one, BarSteps.empty(16))
        assertNotEquals(BarSteps.empty(12), BarSteps.empty(16), "another signature's bar")
        assertEquals(BarSteps.empty(12), BarSteps.of(Pattern.empty(), 0, threeFour))
    }

    @Test
    fun itsTextNamesTheBarsLengthAndItsHits() {
        val bar = BarSteps.of(Pattern.empty().with(kickOnOne, HitLevel.Normal).with(StepAddress(DrumSound.ClosedHat, 0, 2), HitLevel.Soft), 0, fourFour)
        assertEquals("BarSteps(stepsPerBar=16, hits=2)", bar.toString())
    }
}
