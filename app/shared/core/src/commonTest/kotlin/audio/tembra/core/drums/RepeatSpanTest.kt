package audio.tembra.core.drums

import audio.tembra.core.drums.DrumFixtures.patternClip
import audio.tembra.core.metronome.TimeSignature
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The repetition a beat lies in, cut by its clip (spec FR-054; contracts/drum-sounds-and-timing.md §6): the cases the
 * engine's `repeat_span_test` holds for its rule 13, in beats.
 */
class RepeatSpanTest {

    private val fourFour = StepGrid.of(TimeSignature.FourFour)
    private val threeFour = StepGrid.of(TimeSignature.ThreeFour)
    private val sevenEight = StepGrid.of(TimeSignature.SevenEight)

    private fun at(beats: Double, clip: PatternClip, grid: StepGrid = fourFour): Pair<Double, Double>? =
        RepeatSpan.at(beats, clip, grid)?.let { it.startBeats to it.endBeats }

    @Test
    fun theFirstAMiddleAndTheLastRepetition() {
        val clip = patternClip(1, start = 8.0, length = 16.0, pattern = Pattern.empty(2))
        assertEquals(8.0 to 16.0, at(8.0, clip))
        assertEquals(8.0 to 16.0, at(15.999, clip))
        assertEquals(16.0 to 24.0, at(16.0, clip))
        assertEquals(16.0 to 24.0, at(23.999, clip))
        val oneBar = patternClip(1, start = 8.0, length = 16.0)
        assertEquals(8.0 to 12.0, at(8.0, oneBar))
        assertEquals(12.0 to 16.0, at(13.5, oneBar))
        assertEquals(20.0 to 24.0, at(23.0, oneBar))
    }

    @Test
    fun theLastRepetitionIsCutByTheClip() {
        // Two bars of pattern in a clip of five: the third repetition is the clip's last bar alone.
        val clip = patternClip(1, start = 4.0, length = 20.0, pattern = Pattern.empty(2))
        assertEquals(4.0 to 12.0, at(4.0, clip))
        assertEquals(12.0 to 20.0, at(19.0, clip))
        assertEquals(20.0 to 24.0, at(20.0, clip))
        assertEquals(20.0 to 24.0, at(23.9, clip))
        assertEquals(4.0, RepeatSpan.at(23.9, clip, fourFour)?.lengthBeats)
    }

    @Test
    fun noSpanOutsideTheClip() {
        val clip = patternClip(1, start = 8.0, length = 16.0)
        assertNull(at(7.999, clip))
        assertNull(at(24.0, clip))
        assertNull(at(-4.0, clip))
        assertNull(at(100.0, clip))
    }

    @Test
    fun anOffsetCutsTheFirstRepetition() {
        // The clip begins in the pattern's second bar of four: its first repetition is three bars long.
        val clip = patternClip(1, start = 8.0, length = 32.0, offsetBars = 1, pattern = Pattern.empty(4))
        assertEquals(8.0 to 20.0, at(8.0, clip))
        assertEquals(8.0 to 20.0, at(19.9, clip))
        assertEquals(20.0 to 36.0, at(20.0, clip))
        assertEquals(36.0 to 40.0, at(39.0, clip))
        assertEquals(16.0, RepeatSpan.periodBeats(clip, fourFour))
        assertEquals(4.0, RepeatSpan.offsetBeats(clip, fourFour))
    }

    @Test
    fun theBarIsTheSignatures() {
        // 3/4: a bar is three beats. 7/8: seven, the beat being the eighth note.
        val waltz = patternClip(1, start = 6.0, length = 12.0, pattern = Pattern.empty(2))
        assertEquals(6.0 to 12.0, at(6.0, waltz, threeFour))
        assertEquals(12.0 to 18.0, at(17.5, waltz, threeFour))
        assertEquals(6.0, RepeatSpan.periodBeats(waltz, threeFour))
        val seven = patternClip(1, start = 14.0, length = 21.0, offsetBars = 1, pattern = Pattern.empty(2))
        assertEquals(14.0 to 21.0, at(14.0, seven, sevenEight))
        assertEquals(21.0 to 35.0, at(21.0, seven, sevenEight))
        assertEquals(21.0 to 35.0, at(34.9, seven, sevenEight))
        assertEquals(14.0, RepeatSpan.periodBeats(seven, sevenEight))
        assertEquals(7.0, RepeatSpan.offsetBeats(seven, sevenEight))
    }

    @Test
    fun aClipThatASignatureChangeLeftBetweenBarLinesStillRepeatsFromItsStart() {
        // The repetitions are counted from the clip's start, wherever the project's bar lines are.
        val clip = patternClip(1, start = 5.0, length = 9.0)
        assertEquals(5.0 to 9.0, at(5.0, clip))
        assertEquals(9.0 to 13.0, at(12.9, clip))
        assertEquals(13.0 to 14.0, at(13.5, clip))
    }

    @Test
    fun anOffsetBeyondThePatternIsTakenInsideIt() {
        // The engine refuses an offset outside the period: the rule's offset is the bar the pattern is in at the clip's start.
        val clip = patternClip(1, start = 0.0, length = 16.0, offsetBars = 3, pattern = Pattern.empty(2))
        assertEquals(4.0, RepeatSpan.offsetBeats(clip, fourFour))
        assertEquals(0.0 to 4.0, at(0.0, clip))
        assertEquals(4.0 to 12.0, at(4.0, clip))
    }
}
