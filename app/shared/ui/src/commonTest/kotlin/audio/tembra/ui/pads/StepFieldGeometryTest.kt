package audio.tembra.ui.pads

import audio.tembra.ui.pads.StepFieldGeometry.Companion.NONE
import audio.tembra.ui.pads.StepFieldGeometry.Companion.place
import kotlin.test.Test
import kotlin.test.assertEquals

/** Where the steps lie and which step is under a position (feature 014, contracts/pads-ui.md §6.2; data-model §5). */
class StepFieldGeometryTest {

    // One sound of a 4/4 bar in lines of four: 344 × 344 px with 8 px between the steps gives sixteen steps of 80 × 80.
    private val focus = StepFieldGeometry(rows = 1, stepsPerBar = 16, stepsPerBeat = 4, columns = 4, width = 344f, height = 344f, gap = 8f, beatGap = 8f, lineGap = 8f)

    // Eight sounds with the whole bar to a line: 16 × 44 + 12 × 2 + 3 × 8 = 752 px wide, 8 × 44 + 7 × 4 = 380 px tall.
    private val grid = StepFieldGeometry(rows = 8, stepsPerBar = 16, stepsPerBeat = 4, columns = 16, width = 752f, height = 380f, gap = 2f, beatGap = 8f, lineGap = 4f)

    @Test
    fun theFocusFormWrapsOneSoundsBarIntoLinesOfFour() {
        assertEquals(4, focus.lines)
        assertEquals(80f, focus.stepWidth)
        assertEquals(80f, focus.stepHeight)
        assertEquals(0f, focus.left(0))
        assertEquals(88f, focus.left(1))
        assertEquals(264f, focus.left(3))
        assertEquals(0f, focus.left(4))
        assertEquals(0f, focus.top(0, 3))
        assertEquals(88f, focus.top(0, 4))
        assertEquals(264f, focus.top(0, 15))
    }

    @Test
    fun aPositionFindsItsStepAndAGapBelongsToTheNearerStep() {
        assertEquals(place(0, 0), focus.at(10f, 10f))
        assertEquals(place(0, 5), focus.at(100f, 100f))
        assertEquals(place(0, 15), focus.at(343f, 343f))
        // The gap between the first two steps is 80 to 88: its left half is the first step's, its right half the second's.
        assertEquals(place(0, 0), focus.at(83f, 10f))
        assertEquals(place(0, 1), focus.at(85f, 10f))
        assertEquals(place(0, 0), focus.at(10f, 83f))
        assertEquals(place(0, 4), focus.at(10f, 85f))
        assertEquals(NONE, focus.at(-1f, 10f))
        assertEquals(NONE, focus.at(10f, 344f))
        assertEquals(NONE, focus.at(344f, 10f))
    }

    @Test
    fun aShortLastLineHasNoStepBeyondTheBar() {
        // 7/8: fourteen steps, two to a beat, in lines of four, so the fourth line holds two.
        val sevenEight = StepFieldGeometry(rows = 1, stepsPerBar = 14, stepsPerBeat = 2, columns = 4, width = 344f, height = 344f, gap = 8f, beatGap = 8f, lineGap = 8f)
        assertEquals(4, sevenEight.lines)
        assertEquals(place(0, 13), sevenEight.at(100f, 300f))
        assertEquals(NONE, sevenEight.at(200f, 300f))
        // A paint that runs past the last step stays on it.
        assertEquals(13, sevenEight.stepInRow(0, 340f, 300f))
    }

    @Test
    fun theGridFormGivesEverySoundOneLineAndSetsTheBeatsApart() {
        assertEquals(8, grid.lines)
        assertEquals(44f, grid.stepWidth)
        assertEquals(44f, grid.stepHeight)
        assertEquals(46f, grid.left(1))
        assertEquals(138f, grid.left(3))
        // The fifth step begins a beat: 4 × 44 + 3 × 2 + 8.
        assertEquals(190f, grid.left(4))
        assertEquals(48f, grid.top(1, 0))
        assertEquals(336f, grid.top(7, 15))
        assertEquals(place(2, 4), grid.at(200f, 100f))
        assertEquals(place(7, 15), grid.at(751f, 379f))
    }

    @Test
    fun aPaintNeverLeavesItsRow() {
        // The pointer has drifted two rows down, then past the right edge and above the field: still row 2.
        assertEquals(4, grid.stepInRow(2, 200f, 250f))
        assertEquals(15, grid.stepInRow(2, 900f, -20f))
        assertEquals(0, grid.stepInRow(2, -5f, 100f))
        // In the focus form every line is the same sound, so the pointer's line counts.
        assertEquals(9, focus.stepInRow(0, 100f, 200f))
        assertEquals(1, focus.line(4))
        assertEquals(0, grid.line(15))
    }

    @Test
    fun aPlaceIsItsRowAndItsStep() {
        val place = place(5, 19)
        assertEquals(5, StepFieldGeometry.rowOf(place))
        assertEquals(19, StepFieldGeometry.stepOf(place))
    }
}
