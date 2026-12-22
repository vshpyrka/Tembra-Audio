package audio.tembra.core.drums

import audio.tembra.core.drums.DrumFixtures.drumTrack
import audio.tembra.core.drums.DrumFixtures.patternClip
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.Track
import kotlin.test.Test
import kotlin.test.assertEquals

/** Where a new pattern clip lies (spec FR-015; contracts/document-and-session.md §2.2). */
class PatternPlacementTest {

    private val fourFour = StepGrid.of(TimeSignature.FourFour)
    private val threeFour = StepGrid.of(TimeSignature.ThreeFour)
    private val sevenEight = StepGrid.of(TimeSignature.SevenEight)

    private fun place(track: Track, at: Double, projectEnd: Double = 0.0, grid: StepGrid = fourFour): Pair<Double, Double> {
        val placement = PatternPlacement.forNew(track, Beats(at), Beats(projectEnd), grid)
        assertEquals(placement.endBeats.value - placement.startBeats.value, placement.lengthBeats.value)
        return placement.startBeats.value to placement.endBeats.value
    }

    @Test
    fun itStartsAtTheBarLineAtOrBeforeThePlayheadAndLastsFourBars() {
        assertEquals(0.0 to 16.0, place(drumTrack(1), at = 0.0))
        assertEquals(4.0 to 20.0, place(drumTrack(1), at = 5.3))
        assertEquals(8.0 to 24.0, place(drumTrack(1), at = 8.0))
        assertEquals(0.0 to 16.0, place(drumTrack(1), at = -3.0))
    }

    @Test
    fun itEndsAtTheProjectsEndRoundedUpToABarWhenThatIsAtLeastFourBarsAway() {
        assertEquals(0.0 to 40.0, place(drumTrack(1), at = 0.0, projectEnd = 40.0))
        assertEquals(0.0 to 40.0, place(drumTrack(1), at = 0.0, projectEnd = 37.2))
        assertEquals(0.0 to 16.0, place(drumTrack(1), at = 0.0, projectEnd = 16.0))
        // Less than four bars to the end: four bars.
        assertEquals(0.0 to 16.0, place(drumTrack(1), at = 0.0, projectEnd = 12.0))
        assertEquals(32.0 to 48.0, place(drumTrack(1), at = 33.0, projectEnd = 40.0))
        // Behind the project's end: four bars from the playhead's bar.
        assertEquals(64.0 to 80.0, place(drumTrack(1), at = 64.0, projectEnd = 40.0))
    }

    @Test
    fun aTakenBarSendsItToTheFirstBarLineFromWhichAWholeBarIsFree() {
        val track = drumTrack(1, patternClip(1, start = 0.0, length = 8.0))
        assertEquals(8.0 to 24.0, place(track, at = 2.0))
        assertEquals(8.0 to 24.0, place(track, at = 7.9))
        val two = drumTrack(1, patternClip(1, start = 0.0, length = 8.0), patternClip(2, start = 8.0, length = 4.0), patternClip(3, start = 16.0, length = 4.0))
        assertEquals(12.0 to 16.0, place(two, at = 0.0))
        assertEquals(20.0 to 36.0, place(two, at = 16.0))
    }

    @Test
    fun itNeverRunsIntoTheNextClipAndIsNeverUnderOneBar() {
        val track = drumTrack(1, patternClip(1, start = 0.0, length = 4.0), patternClip(2, start = 12.0, length = 4.0))
        assertEquals(4.0 to 12.0, place(track, at = 5.0))
        val tight = drumTrack(1, patternClip(1, start = 0.0, length = 4.0), patternClip(2, start = 8.0, length = 8.0))
        assertEquals(4.0 to 8.0, place(tight, at = 4.5))
        // The project's end lies beyond the next clip: the next clip still wins.
        assertEquals(4.0 to 8.0, place(tight, at = 4.5, projectEnd = 64.0))
    }

    @Test
    fun aClipASignatureChangeLeftBetweenBarLinesCoversPartOfABar() {
        // The clip lay on bars of 3/4 (beats 6 to 9); in 4/4 it covers part of bar 2 and part of bar 3.
        val track = drumTrack(1, patternClip(1, start = 6.0, length = 3.0))
        assertEquals(0.0 to 6.0, place(track, at = 1.0))
        assertEquals(12.0 to 28.0, place(track, at = 5.0))
        assertEquals(12.0 to 28.0, place(track, at = 9.5))
        // A free bar before a clip that begins between bar lines: it ends where that clip begins.
        val later = drumTrack(1, patternClip(1, start = 9.0, length = 2.0))
        assertEquals(4.0 to 9.0, place(later, at = 4.0))
    }

    @Test
    fun inThreeFourAndSevenEightTheBarIsTheSignatures() {
        assertEquals(6.0 to 18.0, place(drumTrack(1), at = 7.0, grid = threeFour))
        assertEquals(6.0 to 21.0, place(drumTrack(1), at = 7.0, projectEnd = 19.5, grid = threeFour))
        assertEquals(7.0 to 35.0, place(drumTrack(1), at = 10.0, grid = sevenEight))
        assertEquals(7.0 to 56.0, place(drumTrack(1), at = 10.0, projectEnd = 50.0, grid = sevenEight))
        val taken = drumTrack(1, patternClip(1, start = 7.0, length = 14.0))
        assertEquals(21.0 to 49.0, place(taken, at = 8.0, grid = sevenEight))
    }
}
