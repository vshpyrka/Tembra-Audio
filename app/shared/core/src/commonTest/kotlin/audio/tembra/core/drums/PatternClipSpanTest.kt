package audio.tembra.core.drums

import audio.tembra.core.drums.DrumFixtures.patternClip
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A pattern clip's end on its own bar lines (spec FR-020, FR-030; contracts/document-and-session.md §2.3). */
class PatternClipSpanTest {

    private val fourFour = StepGrid.of(TimeSignature.FourFour)
    private val threeFour = StepGrid.of(TimeSignature.ThreeFour)

    private val clip = patternClip(1, start = 8.0, length = 8.0)

    private fun endFor(clip: PatternClip, wanted: Double, next: Double? = null, grid: StepGrid = fourFour): Double =
        PatternClipSpan.endFor(clip, Beats(wanted), next?.let(::Beats), grid).value

    @Test
    fun theHandlesEndSnapsToTheNearestBarLine() {
        assertEquals(20.0, endFor(clip, wanted = 21.9))
        assertEquals(24.0, endFor(clip, wanted = 22.1))
        assertEquals(16.0, endFor(clip, wanted = 16.0))
        assertEquals(40.0, endFor(clip, wanted = 39.0))
    }

    @Test
    fun itIsAtLeastOneBarAndAtMostTheNextClipsStart() {
        assertEquals(12.0, endFor(clip, wanted = 9.0))
        assertEquals(12.0, endFor(clip, wanted = -40.0))
        assertEquals(28.0, endFor(clip, wanted = 100.0, next = 28.0))
        // The next clip begins between two of this clip's bar lines: the last line before it.
        assertEquals(24.0, endFor(clip, wanted = 100.0, next = 27.0))
        assertEquals(16.0, endFor(clip, wanted = 100.0, next = 16.0))
    }

    @Test
    fun aClipThatStartsBetweenBarLinesCountsItsOwn() {
        // It began on a bar of 3/4 (beat 6); in 4/4 its lines are 10, 14, 18 and so on, not the project's 8, 12, 16.
        val off = patternClip(1, start = 6.0, length = 6.0)
        assertEquals(14.0, endFor(off, wanted = 12.5))
        assertEquals(10.0, endFor(off, wanted = 11.9))
        assertEquals(10.0, endFor(off, wanted = 7.0))
        assertEquals(18.0, endFor(off, wanted = 30.0, next = 20.0))
    }

    @Test
    fun withNoRoomForOneBarTheEndStaysWhereItIs() {
        // One bar of 3/4 is shorter than one of 4/4, and the next clip follows at once.
        val short = patternClip(1, start = 0.0, length = 3.0)
        assertEquals(3.0, endFor(short, wanted = 12.0, next = 3.0))
    }

    @Test
    fun nextAndPreviousEndAreOneBarFromAWholeBarLength() {
        assertEquals(Beats(20.0), PatternClipSpan.nextEnd(clip, null, fourFour))
        assertEquals(Beats(12.0), PatternClipSpan.previousEnd(clip, fourFour))
        assertEquals(Beats(20.0), PatternClipSpan.nextEnd(clip, Beats(20.0), fourFour))
        assertNull(PatternClipSpan.nextEnd(clip, Beats(18.0), fourFour))
        assertNull(PatternClipSpan.nextEnd(clip, Beats(16.0), fourFour))
        // One bar is the least.
        assertNull(PatternClipSpan.previousEnd(patternClip(1, start = 8.0, length = 4.0), fourFour))
        assertEquals(Beats(12.0), PatternClipSpan.nextEnd(patternClip(1, start = 3.0, length = 6.0), null, threeFour))
        assertEquals(Beats(6.0), PatternClipSpan.previousEnd(patternClip(1, start = 3.0, length = 6.0), threeFour))
    }

    @Test
    fun fromAnEndBetweenTwoLinesTheyGiveTheNextAndThePreviousLine() {
        // Two bars of 3/4 (six beats) in 4/4: the end lies between the clip's lines at 4 and 8.
        val between = patternClip(1, start = 0.0, length = 6.0)
        assertEquals(Beats(8.0), PatternClipSpan.nextEnd(between, null, fourFour))
        assertEquals(Beats(4.0), PatternClipSpan.previousEnd(between, fourFour))
        // One bar of 3/4 in 4/4: shorter than a bar, so there is no earlier line to go to.
        val short = patternClip(1, start = 0.0, length = 3.0)
        assertEquals(Beats(4.0), PatternClipSpan.nextEnd(short, null, fourFour))
        assertNull(PatternClipSpan.previousEnd(short, fourFour))
    }
}
