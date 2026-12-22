package audio.tembra.core.drums

import audio.tembra.core.drums.DrumFixtures.patternClip
import audio.tembra.core.metronome.TimeSignature
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The step that sounds at a beat (data-model §1.6; spec FR-041, FR-050): the closed form read backwards. */
class PatternClockTest {

    private val fourFour = StepGrid.of(TimeSignature.FourFour)
    private val sixEight = StepGrid.of(TimeSignature.SixEight)

    private fun at(beats: Double, clip: PatternClip, grid: StepGrid = fourFour, swing: Int = 0): Pair<Int, Int>? {
        val step = PatternClock.stepAt(beats, clip, grid, Swing(swing))
        return if (step.isNone) null else step.bar to step.step
    }

    private val oneBar = patternClip(1, start = 8.0, length = 16.0)

    @Test
    fun theBarAndStepInsideTheClipAndNoneOutside() {
        assertEquals(0 to 0, at(8.0, oneBar))
        assertEquals(0 to 0, at(8.24, oneBar))
        assertEquals(0 to 1, at(8.25, oneBar))
        assertEquals(0 to 7, at(9.9, oneBar))
        assertEquals(0 to 15, at(11.99, oneBar))
        assertEquals(null, at(7.99, oneBar))
        assertEquals(null, at(24.0, oneBar))
        assertEquals(null, at(-1.0, oneBar))
        assertTrue(PatternStep.None.isNone)
        assertFalse(PatternClock.stepAt(8.0, oneBar, fourFour, Swing.None).isNone)
    }

    @Test
    fun aRepetitionBeginsAgainAtTheFirstStep() {
        assertEquals(0 to 0, at(12.0, oneBar))
        assertEquals(0 to 4, at(17.0, oneBar))
        assertEquals(0 to 15, at(23.99, oneBar))
        val twoBars = patternClip(1, start = 8.0, length = 16.0, pattern = Pattern.empty(2))
        assertEquals(1 to 0, at(12.0, twoBars))
        assertEquals(1 to 15, at(15.9, twoBars))
        assertEquals(0 to 0, at(16.0, twoBars))
        assertEquals(1 to 2, at(20.5, twoBars))
    }

    @Test
    fun theOffsetNamesThePatternsBarAtTheClipsStart() {
        val offset = patternClip(1, start = 8.0, length = 16.0, offsetBars = 1, pattern = Pattern.empty(2))
        assertEquals(1 to 0, at(8.0, offset))
        assertEquals(0 to 0, at(12.0, offset))
        assertEquals(1 to 4, at(17.0, offset))
        val four = patternClip(1, start = 0.0, length = 8.0, offsetBars = 3, pattern = Pattern.empty(4))
        assertEquals(3 to 0, at(0.0, four))
        assertEquals(0 to 0, at(4.0, four))
    }

    @Test
    fun anOddStepBeginsLaterBySwing() {
        // Full swing: the second sixteenth of each pair waits a third of a step (0.25 / 3 beats).
        assertEquals(0 to 0, at(8.30, oneBar, swing = 100))
        assertEquals(0 to 1, at(8.34, oneBar, swing = 100))
        assertEquals(0 to 2, at(8.5, oneBar, swing = 100))
        assertEquals(0 to 2, at(8.8, oneBar, swing = 100))
        assertEquals(0 to 3, at(8.84, oneBar, swing = 100))
        // Half swing: 0.25 / 6 beats.
        assertEquals(0 to 0, at(8.28, oneBar, swing = 50))
        assertEquals(0 to 1, at(8.30, oneBar, swing = 50))
        // The last step of a bar waits too; the next bar's first step does not.
        assertEquals(0 to 14, at(11.80, oneBar, swing = 100))
        assertEquals(0 to 15, at(11.9, oneBar, swing = 100))
        assertEquals(0 to 0, at(12.0, oneBar, swing = 100))
    }

    @Test
    fun inSixEightAStepIsHalfABeat() {
        val clip = patternClip(1, start = 0.0, length = 12.0)
        assertEquals(0 to 0, at(0.4, clip, sixEight))
        assertEquals(0 to 1, at(0.6, clip, sixEight))
        assertEquals(0 to 11, at(5.9, clip, sixEight))
        assertEquals(0 to 0, at(6.2, clip, sixEight))
        assertEquals(0 to 0, at(0.6, clip, sixEight, swing = 100))
        assertEquals(0 to 1, at(0.7, clip, sixEight, swing = 100))
    }

    @Test
    fun theTimeIntoAStepCountsFromWhereThatStepBegins() {
        fun into(beats: Double, clip: PatternClip = oneBar, grid: StepGrid = fourFour, swing: Int = 0) = PatternClock.beatsIntoStep(beats, clip, grid, Swing(swing))
        assertEquals(0.0, into(8.0), 1e-9)
        assertEquals(0.24, into(8.24), 1e-9)
        assertEquals(0.0, into(8.25), 1e-9)
        assertEquals(0.15, into(9.9), 1e-9)
        // A repetition counts from its own bar line.
        assertEquals(0.1, into(12.1), 1e-9)
        // Full swing: an odd step begins a third of a step later, and the even one before it lasts that much longer.
        assertEquals(0.30, into(8.30, swing = 100), 1e-9)
        assertEquals(0.34 - (0.25 + 0.25 / 3), into(8.34, swing = 100), 1e-9)
        // Six-eight: a step is half a beat.
        assertEquals(0.1, into(0.6, patternClip(1, start = 0.0, length = 12.0), sixEight), 1e-9)
        // Outside the clip no step sounds.
        assertEquals(0.0, into(7.5), 0.0)
        assertEquals(0.0, into(24.0), 0.0)
    }

    @Test
    fun aClipThatStartsBetweenBarLinesCountsItsBarsFromItsStart() {
        val off = patternClip(1, start = 6.0, length = 8.0)
        assertEquals(0 to 0, at(6.0, off))
        assertEquals(0 to 8, at(8.0, off))
        assertEquals(0 to 0, at(10.0, off))
    }
}
