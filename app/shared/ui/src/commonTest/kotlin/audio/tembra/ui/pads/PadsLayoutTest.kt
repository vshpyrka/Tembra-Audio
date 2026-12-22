package audio.tembra.ui.pads

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.StepGrid
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * [PadsLayout.from] as a table (feature 014, data-model §5; spec FR-031 to FR-036; T073): which form the sequencer's
 * own area gets in each of the six signatures, and the sizes of what the form holds. The widths and heights here are
 * those of the area between the controls and the bar chips, not the window's.
 */
class PadsLayoutTest {

    private val fourFour = StepGrid(beatsPerBar = 4, stepsPerBeat = 4)
    private val threeFour = StepGrid(beatsPerBar = 3, stepsPerBeat = 4)
    private val sixEight = StepGrid(beatsPerBar = 6, stepsPerBeat = 2)
    private val twoFour = StepGrid(beatsPerBar = 2, stepsPerBeat = 4)
    private val fiveFour = StepGrid(beatsPerBar = 5, stepsPerBeat = 4)
    private val sevenEight = StepGrid(beatsPerBar = 7, stepsPerBeat = 2)

    /** The six signatures with the width from which each bar fits in one row beside the sound column. */
    private val thresholds = listOf(fourFour to 1012, threeFour to 822, sixEight to 840, twoFour to 632, fiveFour to 1202, sevenEight to 938)

    private fun form(width: Int, height: Int, grid: StepGrid = fourFour, shortWindow: Boolean = false): PadsForm =
        PadsLayout.from(width.dp, height.dp, grid, shortWindow)

    private fun focus(width: Int, height: Int, grid: StepGrid = fourFour, shortWindow: Boolean = false): PadsForm.Focus =
        assertIs<PadsForm.Focus>(form(width, height, grid, shortWindow), "$width × $height, $grid")

    private fun grid(width: Int, height: Int, grid: StepGrid = fourFour): PadsForm.Grid = assertIs<PadsForm.Grid>(form(width, height, grid), "$width × $height, $grid")

    private fun assertDp(expected: Float, actual: Dp, message: String) = assertTrue(abs(expected - actual.value) < 0.01f, "$message: expected $expected dp, was $actual")

    // --- Which form (FR-031) -------------------------------------------------------------------------------------------

    @Test
    fun theGridBeginsExactlyWhereABarFitsInOneRow() {
        for ((signature, threshold) in thresholds) {
            assertIs<PadsForm.Grid>(form(threshold, 700, signature), "$signature at $threshold dp")
            assertIs<PadsForm.Focus>(form(threshold - 1, 700, signature), "$signature at ${threshold - 1} dp")
        }
    }

    @Test
    fun aShortWindowKeepsTheFocusFormAtEveryWidthAndInEverySignature() {
        for ((signature, threshold) in thresholds) {
            for (width in listOf(320, threshold - 1, threshold, threshold + 200, 1600)) {
                assertIs<PadsForm.Focus>(form(width, 300, signature, shortWindow = true), "$signature at $width dp in a short window")
            }
        }
        // A phone held sideways beside the rail: 2/4 would fit its bar in one row, and still takes the focus form.
        assertIs<PadsForm.Focus>(form(819, 208, twoFour, shortWindow = true))
    }

    @Test
    fun aThirteenInchTabletHeldUprightShowsTheFocusFormInFourFourAndTheGridInShorterBars() {
        assertIs<PadsForm.Focus>(form(936, 1100, fourFour))
        assertIs<PadsForm.Grid>(form(936, 1100, threeFour))
        assertIs<PadsForm.Grid>(form(936, 1100, sixEight))
        assertIs<PadsForm.Grid>(form(936, 1100, twoFour))
        assertIs<PadsForm.Focus>(form(936, 1100, fiveFour))
        assertIs<PadsForm.Focus>(form(936, 1100, sevenEight))
    }

    // --- The grid form's sizes (FR-033) ------------------------------------------------------------------------------------

    @Test
    fun theSoundColumnIs228dpAndTakesTheLevelFrom96dpMore() {
        for ((signature, threshold) in thresholds) {
            val narrow = grid(threshold + 95, 700, signature)
            assertDp(228f, narrow.columnWidth, "$signature at ${threshold + 95} dp")
            assertFalse(narrow.levelInRow)
            val wide = grid(threshold + 96, 700, signature)
            assertDp(324f, wide.columnWidth, "$signature at ${threshold + 96} dp")
            assertTrue(wide.levelInRow)
        }
    }

    @Test
    fun aGridStepIs44dpWideAtTheThresholdAndGrowsWithTheWidth() {
        for ((signature, threshold) in thresholds) {
            assertDp(44f, grid(threshold, 700, signature).stepWidth, "$signature at its threshold")
            // 95 dp more are the steps' alone; the 96th brings the level into the column.
            assertDp(44f + 95f / signature.stepsPerBar, grid(threshold + 95, 700, signature).stepWidth, "$signature 95 dp wider")
            assertDp(44f, grid(threshold + 96, 700, signature).stepWidth, "$signature with the level in the row")
        }
    }

    @Test
    fun aGridRowIs44To64dpTallAndTheRowsScrollWhereEightDoNotFit() {
        // Eight rows of 44 dp with seven 4 dp gaps under the 28 dp header and above the 8 dp foot: 416 dp.
        val least = grid(1012, 416)
        assertDp(44f, least.stepHeight, "at the least height")
        assertFalse(least.rowsScroll)
        val short = grid(1012, 415)
        assertDp(44f, short.stepHeight, "one dp shorter")
        assertTrue(short.rowsScroll, "eight rows of 44 dp do not fit in 415 dp")
        // Eight rows of 64 dp: 576 dp. From there the rows keep 64 dp.
        assertDp(54f, grid(1012, 496).stepHeight, "between the two")
        assertDp(64f, grid(1012, 576).stepHeight, "at the most")
        assertDp(64f, grid(1012, 900).stepHeight, "with room to spare")
        assertFalse(grid(1012, 900).rowsScroll)
    }

    // --- The focus form's arrangement (FR-032) ---------------------------------------------------------------------------------

    @Test
    fun onAPhoneHeldUprightThePadsStandFourByTwoAboveStepsInRowsOfFour() {
        val phone = focus(360, 520)
        assertEquals(PadsPlace.Above, phone.pads)
        assertEquals(4, phone.padColumns)
        assertEquals(4, phone.stepColumns)
        assertTrue(phone.overview)
        assertFalse(phone.scrolls)
        // 328 dp between the margins; seven lines (two of pads, the overview, four of steps) share the 84 dp to spare.
        assertDp(76f, phone.padSize.width, "pad width")
        assertDp(56f, phone.padSize.height, "pad height")
        assertDp(76f, phone.stepSize.width, "step width")
        assertDp(56f, phone.stepSize.height, "step height")
        assertDp(76f, phone.overviewHeight, "overview")
        assertDp(520f, phone.contentHeight, "the form fills its area")
    }

    @Test
    fun theStepsStandInRowsOfEightWhereTheirAreaIsWiderThanTallAndEightFit() {
        // A tablet held upright: 672 dp between the margins, 664 dp for the steps at the least.
        val wider = focus(704, 900)
        assertEquals(8, wider.stepColumns)
        assertEquals(PadsPlace.Above, wider.pads)
        assertEquals(4, wider.padColumns)
        // 100 dp taller, and the steps' area is taller than wide.
        assertEquals(4, focus(704, 1000).stepColumns)
        // Wider than tall, but eight steps of 44 dp need 408 dp between the margins.
        assertEquals(4, focus(439, 420).stepColumns)
        assertEquals(8, focus(600, 700).stepColumns)
    }

    @Test
    fun aLastRowIsShorterWhereTheBarDoesNotDivide() {
        // The form says the columns; the lines follow from the bar: 12 steps in rows of eight are 8 and 4.
        val threeFourWide = focus(704, 760, threeFour)
        assertEquals(8, threeFourWide.stepColumns)
        val sevenEightPhone = focus(360, 600, sevenEight)
        assertEquals(4, sevenEightPhone.stepColumns)
        // 14 steps in rows of four are four lines, the last of two: the lines' height says four.
        val lines = 4
        val spare = 600f - (164f + 72f + lines * 44f + (lines - 1) * 8f)
        assertDp(44f + spare / (2 + 1 + lines), sevenEightPhone.stepSize.height, "four lines of steps")
        // 5/4 on a phone: twenty steps, five lines of four.
        val fiveFourPhone = focus(360, 640, fiveFour)
        val fiveLines = 5
        val fiveSpare = 640f - (164f + 72f + fiveLines * 44f + (fiveLines - 1) * 8f)
        assertDp(44f + fiveSpare / (2 + 1 + fiveLines), fiveFourPhone.stepSize.height, "five lines of steps")
    }

    @Test
    fun whereTheAreaIsWiderThanTallThePadsStandBesideTheSteps() {
        // A window of 840 × 600 beside the rail: the pads two by four at the left, a quarter of the width.
        val wide = focus(744, 430)
        assertEquals(PadsPlace.Beside, wide.pads)
        assertEquals(2, wide.padColumns)
        assertEquals(8, wide.stepColumns)
        assertTrue(wide.overview)
        assertFalse(wide.scrolls)
        assertDp(85f, wide.padSize.width, "pad width: (712 / 4 - 8) / 2")
        assertDp(99.5f, wide.padSize.height, "pad height: (430 - 8 - 24) / 4")
        assertDp((712f - 178f - 8f - 56f) / 8f, wide.stepSize.width, "step width")
    }

    @Test
    fun aPhoneHeldSidewaysHasItsPadsBesideTwoLinesOfEightStepsAndNoOverview() {
        val sideways = focus(740, 208, shortWindow = true)
        assertEquals(PadsPlace.Beside, sideways.pads)
        assertEquals(2, sideways.padColumns)
        assertEquals(8, sideways.stepColumns)
        assertFalse(sideways.overview, "a short window has no room for the picture")
        assertFalse(sideways.scrolls)
        assertDp(44f, sideways.padSize.height, "four pads of 44 dp fill 208 dp")
        assertDp(70f, sideways.stepSize.height, "two lines share what the sound's row leaves")
    }

    @Test
    fun theFocusFormsSoundRowTakesTheLevelWhereTheNameKeeps88dpBesideIt() {
        // The row holds the name, M, S and the menu (three controls of 44 dp) and, with 96 dp more, the level:
        // 88 + 132 + 96 = 316 dp. With the pads above, the row is the area between its margins of 16 dp.
        assertFalse(focus(347, 640).levelInRow, "315 dp")
        assertTrue(focus(348, 640).levelInRow, "316 dp")
        assertTrue(focus(360, 640).levelInRow, "a phone held upright")
        assertFalse(focus(320, 640).levelInRow, "the narrowest phone: the level is in the sound's menu")
        // With the pads beside, the row is what they leave: 712 - 178 - 8 = 526 dp at 744, 408 - 102 - 8 = 298 dp at 440.
        val wide = focus(744, 430)
        assertEquals(PadsPlace.Beside, wide.pads)
        assertTrue(wide.levelInRow)
        val narrow = focus(440, 300)
        assertEquals(PadsPlace.Beside, narrow.pads)
        assertFalse(narrow.levelInRow)
    }

    @Test
    fun whereFourLinesOfPadsDoNotFitBesideTheStepsThePadsStandEightInOneLineAbove() {
        // 2/4 in a low wide area: one line of pads, the sound's row and one line of steps need 156 dp; beside, 208.
        val low = focus(740, 190, twoFour, shortWindow = true)
        assertEquals(PadsPlace.Above, low.pads)
        assertEquals(8, low.padColumns)
        assertEquals(8, low.stepColumns)
        assertFalse(low.scrolls)
    }

    @Test
    fun aNarrowAreaThatIsWiderThanTallKeepsThePadsAbove() {
        // 320 × 480: 288 dp between the margins hold neither eight pads in a line nor four steps beside two pads.
        val small = focus(320, 312)
        assertEquals(PadsPlace.Above, small.pads)
        assertEquals(4, small.padColumns)
        assertEquals(4, small.stepColumns)
    }

    // --- Too short (FR-036) ----------------------------------------------------------------------------------------------------

    @Test
    fun asTheHeightFallsTheOverviewGoesThenPadsAndStepsShrinkTo44dpThenTheFormScrolls() {
        // With the overview at its least: 436 dp for 4/4 on a phone.
        val least = focus(360, 436)
        assertTrue(least.overview)
        assertDp(44f, least.padSize.height, "pads at 436 dp")
        assertDp(44f, least.stepSize.height, "steps at 436 dp")
        assertDp(64f, least.overviewHeight, "overview at 436 dp")
        // One dp less: the overview gives way first, and its room goes to the pads and the steps.
        val without = focus(360, 435)
        assertFalse(without.overview)
        assertFalse(without.scrolls)
        assertTrue(without.padSize.height > 44.dp && without.stepSize.height > 44.dp, "the pads and steps take the overview's room: $without")
        // 364 dp hold the pads and the steps at 44 dp.
        val tight = focus(360, 364)
        assertFalse(tight.overview)
        assertFalse(tight.scrolls)
        assertDp(44f, tight.padSize.height, "pads at 364 dp")
        assertDp(44f, tight.stepSize.height, "steps at 364 dp")
        // Below that the form keeps 44 dp and scrolls.
        val scrolling = focus(360, 363)
        assertTrue(scrolling.scrolls)
        assertFalse(scrolling.overview)
        assertDp(44f, scrolling.padSize.height, "pads when scrolling")
        assertDp(44f, scrolling.stepSize.height, "steps when scrolling")
        assertDp(364f, scrolling.contentHeight, "what scrolls")
    }

    @Test
    fun noStepAndNoPadIsEverUnder44dp() {
        for ((signature, _) in thresholds) {
            for (short in listOf(false, true)) {
                for (width in 320..1400 step 20) {
                    for (height in 120..1100 step 35) {
                        when (val form = PadsLayout.from(width.dp, height.dp, signature, short)) {
                            is PadsForm.Focus -> {
                                val at = "$signature, $width × $height, short $short: $form"
                                assertTrue(form.padSize.width.value >= 43.99f && form.padSize.height.value >= 43.99f, "a pad under 44 dp at $at")
                                assertTrue(form.stepSize.width.value >= 43.99f && form.stepSize.height.value >= 43.99f, "a step under 44 dp at $at")
                                assertTrue(form.contentHeight.value >= height - 0.01f, "the form does not fill its area at $at")
                                assertEquals(form.contentHeight.value > height + 0.01f, form.scrolls, "scrolling at $at")
                                assertTrue(!form.scrolls || !form.overview, "the overview shown in a form that scrolls at $at")
                            }
                            is PadsForm.Grid -> {
                                val at = "$signature, $width × $height: $form"
                                assertFalse(short, "the grid in a short window at $at")
                                assertTrue(form.stepWidth.value >= 43.99f, "a step narrower than 44 dp at $at")
                                assertTrue(form.stepHeight.value in 43.99f..64.01f, "a row outside 44 to 64 dp at $at")
                            }
                        }
                    }
                }
            }
        }
    }
}
