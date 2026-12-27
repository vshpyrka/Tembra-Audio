package audio.tembra.ui.automation

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.ui.designsystem.averageColorAt
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The point bar (feature 015, contracts/automation-ui.md §5; spec FR-011, FR-024; T077): "−" and "+" step the selected
 * points' value, "Earlier" and "Later" their place, Delete removes them, and the readout between "−" and "+" shows one
 * point's value and place or the number of several, as text a screen reader reads once. A held button goes on after
 * 400 ms and then every 80 ms, and its release steps no more; Delete does not. Every button has a touch area of 44 dp
 * and its name ("Lower", "Raise", "Earlier", "Later", "Delete point") for a screen reader, which is its tooltip too:
 * the hover state and the tooltip are driven through an injected interaction source on the bar's button, and the bar's
 * own five are hovered by `TooltipCoverageTest`. While a take or a count-in runs the bar is unavailable. In a room too
 * short for its words on one line the readout sets its value over its place, and in less it is left out; the buttons
 * keep their 44 dp and their places whatever the readout says.
 *
 * With several points selected (spec FR-024, FR-028; T103) the bar counts them, Delete says how many it removes, and
 * each press is reported once whatever their number: the command a press reaches acts on the whole selection.
 *
 * That a run of steps is one undo step is the controller's (`AutomationControllerTest`), and so is what the commands
 * do to several points: that all of them take a step or none, that the whole curve taken by "Select all" is a decibel
 * lower after two taps on "−" and stops together at the foot, and that Delete removes them as one undo step.
 */
@OptIn(ExperimentalTestApi::class)
class PointBarTest {

    private val steps = mutableListOf<Int>()
    private val nudges = mutableListOf<Int>()
    private var deletes = 0
    private var pixelDensity: Density = Density(1f)
    private var restColour = Color.Unspecified

    /** What the bar is told while a case changes it: its readout, whether it is available, and how wide it is made. */
    private var readout by mutableStateOf(ONE_POINT)
    private var enabled by mutableStateOf(true)
    private var barWidth by mutableStateOf<Dp?>(null)

    /** The reading order the bar is composed in. */
    private var direction = LayoutDirection.Ltr

    /** With it, what holds the bar takes every press before the bar has it, as the track list takes the one that stops its fling. */
    private var pressesTaken = false

    /** The bar as wide as it asks to be, or [barWidth] wide; under it the readout's words as the bar writes them, for their sizes alone. */
    private fun ComposeUiTest.setBar(count: Int = 1) {
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                restColour = TembraTheme.colors.onSurfaceVariant
                val style = TembraTheme.typographyExtras.tabularParam
                val taking = if (pressesTaken) {
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).consume() }
                    }
                } else {
                    Modifier
                }
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Column(Modifier.background(TembraTheme.colors.surface).then(taking)) {
                        PointBar(
                            readout = readout,
                            count = count,
                            onStep = { steps += it },
                            onNudge = { nudges += it },
                            onDelete = { deletes += 1 },
                            modifier = (barWidth?.let { Modifier.width(it) } ?: Modifier).testTag(BAR),
                            enabled = enabled,
                        )
                        Text(text = WORDS, style = style, maxLines = 1, softWrap = false, modifier = Modifier.testTag(WORDS_LINE))
                        Text(text = WORDS_VALUE, style = style, maxLines = 1, softWrap = false, modifier = Modifier.testTag(VALUE_LINE))
                        Text(text = WORDS_PLACE, style = style, maxLines = 1, softWrap = false, modifier = Modifier.testTag(PLACE_LINE))
                    }
                }
            }
        }
    }

    /** The bar under a clock the case advances, settled. */
    private fun ComposeUiTest.setHeldBar() {
        mainClock.autoAdvance = false
        setBar()
        mainClock.autoAdvance = false
        repeat(3) { mainClock.advanceTimeByFrame() }
    }

    private fun ComposeUiTest.setPart(part: @Composable () -> Unit) {
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                restColour = TembraTheme.colors.onSurfaceVariant
                Box(Modifier.background(TembraTheme.colors.surface)) { part() }
            }
        }
    }

    /** The colour [dx] and [dy] inside the node tagged [tag], from its top-left corner. */
    private fun ComposeUiTest.colourIn(tag: String, dx: Dp, dy: Dp): Color {
        val node = onNodeWithTag(tag)
        val bounds = node.getUnclippedBoundsInRoot()
        return node.averageColorAt(node.captureToImage(), DpOffset(bounds.left + dx, bounds.top + dy), pixelDensity, radius = 0)
    }

    private fun ComposeUiTest.boundsOf(tag: String): DpRect = onNodeWithTag(tag).getUnclippedBoundsInRoot()

    private fun ComposeUiTest.sizeOf(tag: String): IntSize = onNodeWithTag(tag).fetchSemanticsNode().size

    private fun ComposeUiTest.press(tag: String) {
        onNodeWithTag(tag).performTouchInput { down(center) }
    }

    private fun ComposeUiTest.release(tag: String) {
        onNodeWithTag(tag).performTouchInput { up() }
        mainClock.advanceTimeByFrame()
    }

    /** The five buttons stand from the leading edge in the contract's order, the readout between "−" and "+", and none over another. */
    private fun ComposeUiTest.assertTheBarsOrder() {
        val parts = listOf(AutomationTestTags.BAR_LOWER, AutomationTestTags.BAR_READOUT, AutomationTestTags.BAR_RAISE) + BUTTONS.drop(2)
        val bounds = parts.map { boundsOf(it) }
        for (index in 1 until parts.size) {
            val before = bounds[index - 1]
            val after = bounds[index]
            assertTrue(before.right <= after.left + EDGE, "${parts[index - 1]} (${before.right}) runs under ${parts[index]} (${after.left})")
        }
    }

    // --- What the buttons report (FR-024) -----------------------------------------------------------------------------

    @Test
    fun minusAndPlusStepTheValueDownAndUp() = runComposeUiTest {
        setBar()
        onNodeWithTag(AutomationTestTags.BAR_LOWER).performClick()
        onNodeWithTag(AutomationTestTags.BAR_RAISE).performClick()
        assertEquals(listOf(-1, 1), steps)
        assertTrue(nudges.isEmpty() && deletes == 0, "a step also moved or removed: $nudges, $deletes")
    }

    @Test
    fun earlierAndLaterMoveThePlaceOneStepEachWay() = runComposeUiTest {
        setBar()
        onNodeWithTag(AutomationTestTags.BAR_EARLIER).performClick()
        onNodeWithTag(AutomationTestTags.BAR_LATER).performClick()
        assertEquals(listOf(-1, 1), nudges)
        assertTrue(steps.isEmpty() && deletes == 0, "a move also stepped or removed: $steps, $deletes")
    }

    @Test
    fun deleteRemovesWhatIsSelected() = runComposeUiTest {
        setBar()
        onNodeWithTag(AutomationTestTags.BAR_DELETE).performClick()
        assertEquals(1, deletes)
        assertTrue(steps.isEmpty() && nudges.isEmpty(), "Delete also stepped or moved: $steps, $nudges")
    }

    // --- The readout (FR-023, FR-024) ---------------------------------------------------------------------------------

    @Test
    fun theReadoutShowsOnePointsValueAndItsPlaceBetweenMinusAndPlus() = runComposeUiTest {
        setBar()
        assertEquals("−6.0dB · 9.1", ONE_POINT, "the case's own ground: a point's value, then its place")
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals(ONE_POINT)
        assertTheBarsOrder()
        assertTrue(sizeOf(AutomationTestTags.BAR_READOUT).width > 0, "the readout is not on show")
    }

    /** One node holds the words, whichever way they are set: a screen reader reads them once, as text. */
    @Test
    fun theReadoutIsReadAsTextAndOnce() = runComposeUiTest {
        setBar()
        onAllNodesWithText(ONE_POINT, useUnmergedTree = true).assertCountEquals(1)
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals(ONE_POINT)
    }

    @Test
    fun forSeveralPointsTheReadoutCountsThemAndDeleteSaysHowMany() = runComposeUiTest {
        readout = AutomationCopy.points(4)
        setBar(count = 4)
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals("4 points")
        onNodeWithTag(AutomationTestTags.BAR_DELETE).assertContentDescriptionEquals("Delete 4 points")
        assertTheBarsOrder()
    }

    // --- Several points (FR-024, FR-028) --------------------------------------------------------------------------------

    /** The bar's buttons act on all the selected points: each press is one report, which the command it reaches applies to every one of them. */
    @Test
    fun withFourPointsSelectedEachButtonsPressIsReportedOnce() = runComposeUiTest {
        readout = AutomationCopy.points(4)
        setBar(count = 4)
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals("4 points")
        for (tag in BUTTONS) onNodeWithTag(tag).assertIsEnabled().assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)

        for (tag in BUTTONS.take(4)) onNodeWithTag(tag).performClick()
        assertEquals(listOf(-1, 1), steps)
        assertEquals(listOf(-1, 1), nudges)
        assertEquals(0, deletes, "a stepper removed")

        onNodeWithTag(AutomationTestTags.BAR_DELETE).assertContentDescriptionEquals("Delete 4 points").performClick()
        assertEquals(1, deletes, "Delete of four points is one removal, not four")
        assertEquals(listOf(-1, 1), steps, "Delete also stepped")
        assertEquals(listOf(-1, 1), nudges, "Delete also moved")
    }

    /**
     * Quickstart §10: with a whole curve selected, two taps on "−" are two steps down, reported one each; the readout
     * goes on counting the points, whose values it does not show, and no button moves or leaves.
     */
    @Test
    fun twoTapsOnMinusAreTwoStepsDownAndTheReadoutStillCountsThePoints() = runComposeUiTest {
        readout = AutomationCopy.points(4)
        setBar(count = 4)
        val places = BUTTONS.map { boundsOf(it) }

        repeat(2) { onNodeWithTag(AutomationTestTags.BAR_LOWER).performClick() }

        assertEquals(listOf(-1, -1), steps)
        assertTrue(nudges.isEmpty() && deletes == 0, "a step also moved or removed: $nudges, $deletes")
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals("4 points")
        onNodeWithTag(AutomationTestTags.BAR_DELETE).assertContentDescriptionEquals("Delete 4 points")
        assertEquals(places, BUTTONS.map { boundsOf(it) }, "a button moved while the selection was stepped")
    }

    // --- Names and sizes (FR-011, FR-024; constitution, Principle IV) --------------------------------------------------

    @Test
    fun everyButtonHasATouchAreaOfFortyFourDpAndItsNameForAScreenReader() = runComposeUiTest {
        setBar()
        val names = listOf("Lower", "Raise", "Earlier", "Later", "Delete point")
        for ((tag, name) in BUTTONS.zip(names)) {
            onNodeWithTag(tag)
                .assertWidthIsAtLeast(TARGET)
                .assertHeightIsAtLeast(TARGET)
                .assertContentDescriptionEquals(name)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .assertHasClickAction()
                .assertIsEnabled()
        }
    }

    // --- Hover and tooltips (FR-011), through an injected interaction source -------------------------------------------

    @Test
    fun aButtonHasAHoverStateAndATooltipWithItsName() = runComposeUiTest {
        val source = MutableInteractionSource()
        setPart { PointBarButton(icon = TembraIcon.Add, name = AutomationCopy.raise, onPress = {}, interactionSource = source, testTag = PART) }
        onNodeWithTag(PART).assertContentDescriptionEquals(AutomationCopy.raise)
        onNodeWithText(AutomationCopy.raise).assertDoesNotExist()
        // Above the glyph, inside the round target.
        val plain = colourIn(PART, 22.dp, 6.dp)
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithText(AutomationCopy.raise).assertExists()
        assertNotEquals(plain, colourIn(PART, 22.dp, 6.dp), "the hover state left the button as it was")
    }

    @Test
    fun deleteCarriesTheTooltipOfWhatItRemoves() = runComposeUiTest {
        val source = MutableInteractionSource()
        setPart { PointBarButton(icon = TembraIcon.Delete, name = AutomationCopy.deletePoints(4), onPress = {}, repeats = false, interactionSource = source, testTag = PART) }
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithText("Delete 4 points").assertExists()
    }

    @Test
    fun anUnavailableButtonStillNamesItselfOnHoverAndIsNotLifted() = runComposeUiTest {
        val source = MutableInteractionSource()
        setPart { PointBarButton(icon = TembraIcon.Remove, name = AutomationCopy.lower, onPress = {}, enabled = false, interactionSource = source, testTag = PART) }
        val plain = colourIn(PART, 22.dp, 6.dp)
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithText(AutomationCopy.lower).assertExists()
        assertEquals(plain, colourIn(PART, 22.dp, 6.dp), "an unavailable button answered the pointer as an available one")
    }

    // --- Holding a button (FR-024) ------------------------------------------------------------------------------------

    /** The first repeat comes 400 ms after the press and the next ones 80 ms apart; each count is taken between two of them, clear of both. */
    @Test
    fun holdingAButtonRepeatsItAfterFourHundredMillisecondsAndThenEveryEighty() = runComposeUiTest {
        setHeldBar()
        press(AutomationTestTags.BAR_RAISE)
        mainClock.advanceTimeBy(360)
        assertEquals(emptyList(), steps, "a held button stepped before 400 ms were over")
        mainClock.advanceTimeBy(80)
        assertEquals(listOf(1), steps, "440 ms into the press")
        mainClock.advanceTimeBy(80)
        assertEquals(listOf(1, 1), steps, "520 ms into the press")
        mainClock.advanceTimeBy(80)
        assertEquals(listOf(1, 1, 1), steps, "600 ms into the press")
        mainClock.advanceTimeBy(160)
        assertEquals(5, steps.size, "760 ms into the press: $steps")

        // A press that repeated does not also click when it ends, and nothing goes on after it.
        release(AutomationTestTags.BAR_RAISE)
        mainClock.advanceTimeBy(400)
        assertEquals(5, steps.size, "the release stepped once more, or the repeat went on: $steps")
    }

    @Test
    fun aPressShorterThanTheDelayIsOneStep() = runComposeUiTest {
        setHeldBar()
        press(AutomationTestTags.BAR_LOWER)
        mainClock.advanceTimeBy(200)
        assertEquals(emptyList(), steps)
        release(AutomationTestTags.BAR_LOWER)
        mainClock.advanceTimeBy(800)
        assertEquals(listOf(-1), steps)
    }

    /** The click a repeated press swallowed is that press's alone: the next short press steps as any other. */
    @Test
    fun afterAHeldPressAShortOneStepsAgain() = runComposeUiTest {
        setHeldBar()
        press(AutomationTestTags.BAR_RAISE)
        mainClock.advanceTimeBy(440)
        release(AutomationTestTags.BAR_RAISE)
        assertEquals(listOf(1), steps)
        onNodeWithTag(AutomationTestTags.BAR_RAISE).performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(listOf(1, 1), steps)
    }

    @Test
    fun eachOfTheFourSteppersRepeatsAndDeleteDoesNot() = runComposeUiTest {
        setHeldBar()
        // 440 ms: the one repeat at 400 ms, and no click at the release.
        for (tag in BUTTONS.take(4)) {
            press(tag)
            mainClock.advanceTimeBy(440)
            release(tag)
        }
        assertEquals(listOf(-1, 1), steps)
        assertEquals(listOf(-1, 1), nudges)

        press(AutomationTestTags.BAR_DELETE)
        mainClock.advanceTimeBy(1_000)
        assertEquals(0, deletes, "a held Delete removed before its release")
        release(AutomationTestTags.BAR_DELETE)
        assertEquals(1, deletes, "Delete removes once, at the release")
    }

    @Test
    fun aPressThatLeavesTheButtonStopsRepeatingAndDoesNotClick() = runComposeUiTest {
        setHeldBar()
        press(AutomationTestTags.BAR_RAISE)
        // Just past the first repeat, so that the move comes well before the second.
        mainClock.advanceTimeBy(410)
        assertEquals(listOf(1), steps)
        onNodeWithTag(AutomationTestTags.BAR_RAISE).performTouchInput { moveBy(Offset(0f, 120.dp.toPx())) }
        mainClock.advanceTimeBy(800)
        assertEquals(listOf(1), steps, "the repeat went on after the finger left the button")
        release(AutomationTestTags.BAR_RAISE)
        assertEquals(listOf(1), steps, "a press released away from the button stepped")
    }

    /** A touch that stops the track list's fling comes to the button consumed (spec FR-021): it is no press, held however long. */
    @Test
    fun aPressThatCameConsumedNeitherRepeatsNorClicks() = runComposeUiTest {
        pressesTaken = true
        setHeldBar()
        press(AutomationTestTags.BAR_RAISE)
        mainClock.advanceTimeBy(1_000)
        assertTrue(steps.isEmpty(), "a press that was taken before the button had it repeated: $steps")
        release(AutomationTestTags.BAR_RAISE)
        mainClock.advanceTimeBy(200)
        assertTrue(steps.isEmpty(), "and its release stepped: $steps")
    }

    // --- Where text runs from the right ---------------------------------------------------------------------------------

    /** The lane's time runs from the left whatever the reading order is, so "Earlier" keeps the left of "Later"; the rest of the row follows the reading order. */
    @Test
    fun whereTextRunsFromTheRightEarlierStillStandsToTheLeftOfLater() = runComposeUiTest {
        direction = LayoutDirection.Rtl
        setBar()
        val row = listOf(AutomationTestTags.BAR_DELETE, AutomationTestTags.BAR_EARLIER, AutomationTestTags.BAR_LATER, AutomationTestTags.BAR_RAISE, AutomationTestTags.BAR_READOUT, AutomationTestTags.BAR_LOWER)
        val bounds = row.map { boundsOf(it) }
        for (index in 1 until row.size) {
            assertTrue(bounds[index - 1].right <= bounds[index].left + EDGE, "${row[index - 1]} (${bounds[index - 1].right}) does not stand to the left of ${row[index]} (${bounds[index].left})")
        }
        onNodeWithTag(AutomationTestTags.BAR_EARLIER).performClick()
        onNodeWithTag(AutomationTestTags.BAR_LATER).performClick()
        assertEquals(listOf(-1, 1), nudges)
    }

    // --- While a take or a count-in runs (FR-024; 010 FR-018) -----------------------------------------------------------

    @Test
    fun whileATakeRunsTheBarIsUnavailable() = runComposeUiTest {
        enabled = false
        setBar()
        for (tag in BUTTONS) onNodeWithTag(tag).assertIsNotEnabled().assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET).performClick()
        assertTrue(steps.isEmpty() && nudges.isEmpty() && deletes == 0, "an unavailable bar reported: $steps, $nudges, $deletes")
        // The bar of "−" crosses its target's centre: dimmed, it is not the header's grey.
        assertTrue(colourIn(AutomationTestTags.BAR_LOWER, 22.dp, 22.dp).distanceTo(restColour) > PIXEL_TOLERANCE, "an unavailable button is drawn as an available one")
        // The readout stays on show, for the point is still selected.
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals(ONE_POINT)
    }

    @Test
    fun anAvailableButtonIsDrawnInTheHeadersGrey() = runComposeUiTest {
        setBar()
        assertTrue(colourIn(AutomationTestTags.BAR_LOWER, 22.dp, 22.dp).distanceTo(restColour) <= PIXEL_TOLERANCE, "\"−\" at rest is not the header's grey")
    }

    @Test
    fun aHeldButtonOfAnUnavailableBarRepeatsNothing() = runComposeUiTest {
        enabled = false
        setHeldBar()
        press(AutomationTestTags.BAR_RAISE)
        mainClock.advanceTimeBy(1_000)
        release(AutomationTestTags.BAR_RAISE)
        assertEquals(emptyList(), steps)
    }

    @Test
    fun aTakeThatStartsWhileAButtonIsHeldStopsTheRepeat() = runComposeUiTest {
        setHeldBar()
        press(AutomationTestTags.BAR_RAISE)
        // Just past the first repeat, so that the bar is told well before the second.
        mainClock.advanceTimeBy(410)
        assertEquals(listOf(1), steps)
        enabled = false
        repeat(2) { mainClock.advanceTimeByFrame() }
        mainClock.advanceTimeBy(800)
        release(AutomationTestTags.BAR_RAISE)
        assertEquals(listOf(1), steps, "the repeat went on, or the release stepped, after the bar became unavailable")
    }

    // --- The readout's room ---------------------------------------------------------------------------------------------

    @Test
    fun whereItsRoomHoldsItTheReadoutStandsOnOneLine() = runComposeUiTest {
        readout = WORDS
        barWidth = PHONE
        setBar()
        assertEquals(sizeOf(WORDS_LINE), sizeOf(AutomationTestTags.BAR_READOUT), "the readout is not its words on one line")
        assertTheBarsOrder()
        assertTrue(boundsOf(AutomationTestTags.BAR_DELETE).right <= boundsOf(BAR).right + EDGE, "Delete leaves the bar")
    }

    @Test
    fun whereTheRoomIsShortTheReadoutSetsItsValueOverItsPlace() = runComposeUiTest {
        readout = WORDS
        barWidth = PHONE
        setBar()
        val line = sizeOf(WORDS_LINE)
        val stacked = max(sizeOf(VALUE_LINE).width, sizeOf(PLACE_LINE).width)
        assertTrue(line.width > stacked + with(pixelDensity) { SLACK.roundToPx() }, "the case's own ground: the words on one line are no wider than in two")

        // Room for the two lines and their air, and not for the one.
        barWidth = FIVE_BUTTONS + with(pixelDensity) { stacked.toDp() } + AIR + SLACK
        waitForIdle()
        val shown = sizeOf(AutomationTestTags.BAR_READOUT)
        assertTrue(abs(shown.width - stacked) <= 1, "the readout is ${shown.width} px wide, its wider line $stacked")
        assertTrue(shown.height > line.height, "the readout is not in two lines: ${shown.height} px high, one line ${line.height}")
        assertTheBarsOrder()
        for (tag in BUTTONS) onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        assertTrue(boundsOf(AutomationTestTags.BAR_DELETE).right <= boundsOf(BAR).right + EDGE, "Delete leaves the bar")
        // Still one text, read once.
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals(WORDS)
    }

    @Test
    fun whereEvenThatDoesNotFitTheReadoutIsLeftOutAndTheButtonsStay() = runComposeUiTest {
        readout = WORDS
        barWidth = FIVE_BUTTONS + 16.dp
        setBar()
        assertEquals(0, sizeOf(AutomationTestTags.BAR_READOUT).width, "a readout that does not fit is on show")
        for (tag in BUTTONS) onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        assertTheBarsOrder()
        assertTrue(boundsOf(AutomationTestTags.BAR_DELETE).right <= boundsOf(BAR).right + EDGE, "Delete leaves the bar")
    }

    /** A point that is stepped changes the readout's words under the finger: the bar's width is its caller's, so no button moves. */
    @Test
    fun theButtonsKeepTheirPlacesWhileTheReadoutsWordsChange() = runComposeUiTest {
        barWidth = PHONE
        setBar()
        fun places() = BUTTONS.map { boundsOf(it) }
        val first = places()
        for (words in listOf(WORDS, "−∞ · 1.1", AutomationCopy.points(12), ONE_POINT)) {
            readout = words
            waitForIdle()
            onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals(words)
            assertEquals(first, places(), "the buttons' places with \"$words\" between them")
        }
    }

    private companion object {
        const val BAR = "bar"
        const val PART = "part"

        /** The bar's buttons from the leading edge. */
        val BUTTONS = listOf(
            AutomationTestTags.BAR_LOWER, AutomationTestTags.BAR_RAISE, AutomationTestTags.BAR_EARLIER, AutomationTestTags.BAR_LATER, AutomationTestTags.BAR_DELETE,
        )

        /** A point of a track's volume at bar 9, as the strip words it. */
        val ONE_POINT = AutomationCopy.pointReadout(PointReadout.of(Beats(32.0), -6f, VolumeScale, TimeSignature.FourFour))

        /** Longer words, a value and a place off the beat, with the two parts the bar sets one over the other. */
        const val WORDS_VALUE = "−12.5dB"
        const val WORDS_PLACE = "10.4.3"
        val WORDS = AutomationCopy.pointReadout(PointReadout(WORDS_VALUE, WORDS_PLACE))
        const val WORDS_LINE = "words.line"
        const val VALUE_LINE = "words.value"
        const val PLACE_LINE = "words.place"

        /** The narrowest phone among the targets. */
        val PHONE = 360.dp
        val TARGET = 44.dp
        val FIVE_BUTTONS = TARGET * 5

        /** The air the bar keeps on each side of its readout, both sides together, and what a case adds for the rounding to pixels. */
        val AIR = 8.dp
        val SLACK = 2.dp

        /** What a bound may be off by after the layout's rounding to whole pixels. */
        val EDGE = 0.5.dp

        /** Two captures of the same drawing agree to well within this distance in colour. */
        const val PIXEL_TOLERANCE = 0.1f
    }
}
