package audio.tembra.ui.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The knob of every continuous setting (feature 013, contracts/effects-ui.md "Knob"; T077; spec FR-006, FR-014, FR-018,
 * FR-020, FR-043, FR-064 to FR-066): a vertical drag turns the whole travel in 200 dp and settles once, a double tap
 * returns to the home with the pointer turning there over the standard time (at once under reduce motion), a jump from
 * outside turns the same way, a held knob follows the finger, the wheel and the seven keys step it, a step ends with
 * `onStepped` (which is `onSettled` unless given), a knob removed while held settles, the semantics work over the
 * travel, the centre origin lights the arc from the centre, hover and focus come through an injected interaction source
 * and a touch within the 44 dp area turns it whatever its drawn size. The motion token's easing is linear here, so the
 * middle of the time is the middle of the way.
 */
@OptIn(ExperimentalTestApi::class)
class KnobTest {

    private val travel = mutableFloatStateOf(0f)
    private val present = mutableStateOf(true)
    private val changes = mutableListOf<Float>()
    private val bubbled = mutableListOf<Key>()
    private var settled = 0
    private var stepped = 0
    private var singles = 0

    /** What the knob is answered when it asks whether another control holds its value. */
    private var heldElsewhere = false
    private var slopPx = 0f
    private var pixelDensity: Density = Density(1f)
    private var primary = Color.Unspecified
    private var unlit = Color.Unspecified

    /**
     * One knob with room around it for the touches beside it. [ownSteps] gives it an `onStepped` of its own; [echo] off
     * leaves the reported travel unapplied, as a caller that has not answered yet.
     */
    private fun ComposeUiTest.setKnob(
        initial: Float,
        origin: KnobOrigin = KnobOrigin.Start,
        step: Float = KnobDefaults.Step,
        page: Float = KnobDefaults.Page,
        home: Float = origin.travel,
        ownSteps: Boolean = false,
        echo: Boolean = true,
        enabled: Boolean = true,
        source: MutableInteractionSource? = null,
        reduceMotion: Boolean = false,
        modifier: Modifier = Modifier,
    ) {
        travel.floatValue = initial
        val onTravel: (Float) -> Unit = {
            if (echo) travel.floatValue = it
            changes += it
        }
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(standardEasing = LinearEasing, reduceMotion = reduceMotion)) {
                    slopPx = LocalViewConfiguration.current.touchSlop
                    pixelDensity = LocalDensity.current
                    primary = TembraTheme.colors.primary
                    unlit = TembraTheme.colors.outlineVariant
                    Box(
                        Modifier.padding(ROOM).onKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) bubbled += event.key
                            false
                        },
                    ) {
                        when {
                            !present.value -> Unit
                            ownSteps -> Knob(
                                travel = travel.floatValue, onTravel = onTravel, onSettled = { settled++ }, description = DESCRIPTION,
                                readout = readoutOf(travel.floatValue), modifier = modifier, origin = origin, step = step, page = page, home = home,
                                onStepped = { stepped++ }, onSingleStep = { singles++ }, followsAtOnce = { heldElsewhere }, enabled = enabled,
                                interactionSource = source, testTag = TAG,
                            )
                            else -> Knob(
                                travel = travel.floatValue, onTravel = onTravel, onSettled = { settled++ }, description = DESCRIPTION,
                                readout = readoutOf(travel.floatValue), modifier = modifier, origin = origin, step = step, page = page, home = home,
                                followsAtOnce = { heldElsewhere }, enabled = enabled, interactionSource = source, testTag = TAG,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun readoutOf(travel: Float): String = "${(travel * 100).roundToInt()} %"

    /** The finger's way for [share] of a `Start` knob's travel, in pixels. */
    private fun travelPx(share: Float): Float = with(pixelDensity) { (KnobDefaults.DragDistance * share).toPx() }

    private fun dp(value: Dp): Float = with(pixelDensity) { value.toPx() }

    /** The colour at a point given from the knob's own top left corner. */
    private fun ComposeUiTest.colorAt(x: Dp, y: Dp, tag: String = TAG): Color {
        val node = onNodeWithTag(tag)
        val bounds = node.getBoundsInRoot()
        return node.averageColorAt(node.captureToImage(), DpOffset(bounds.left + x, bounds.top + y), pixelDensity, radius = 0)
    }

    /** Whether the arc is lit where a pointer at [travel] would end: a probe on the arc's centre line. */
    private fun ComposeUiTest.isLitAt(travel: Float, tag: String = TAG): Boolean {
        val size = onNodeWithTag(tag).getBoundsInRoot().let { minOf(it.right - it.left, it.bottom - it.top) }
        val radius = size / 2 - KnobDefaults.ArcStroke
        val angle = (ARC_START + ARC_SWEEP * travel) * PI / 180.0
        val colour = colorAt(size / 2 + radius * cos(angle).toFloat(), size / 2 + radius * sin(angle).toFloat(), tag)
        return colour.isCloserTo(primary, unlit)
    }

    private fun assertTravels(expected: List<Float>) {
        assertEquals(expected.size, changes.size, "the reported travels $changes are not $expected")
        expected.forEachIndexed { index, value -> assertNear(value, changes[index], "report $index of $changes") }
    }

    private fun assertNear(expected: Float, actual: Float, what: String) {
        assertTrue(abs(expected - actual) <= TOLERANCE, "$what: $actual is not $expected")
    }

    @Test
    fun readsItsTravelWithRangeSemanticsAndTheReadoutAsItsState() = runComposeUiTest {
        setKnob(0.35f, ownSteps = true)
        onNodeWithTag(TAG)
            .assertContentDescriptionEquals(DESCRIPTION)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "35 %"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.35f, 0f..1f, 0)))
        onNodeWithTag(TAG).performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(0.8f) }
        onNodeWithTag(TAG).performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(1.4f) }
        assertTravels(listOf(0.8f, 1f))
        assertEquals(2, settled, "a screen reader's set is a settled gesture")
        assertEquals(0, stepped)
        onNodeWithTag(TAG).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "100 %"))
    }

    @Test
    fun itsDialIsTheDesignSystemsFortyDp() = runComposeUiTest {
        setKnob(0f)
        onNodeWithTag(TAG).assertWidthIsEqualTo(KnobDefaults.Size).assertHeightIsEqualTo(KnobDefaults.Size)
        assertEquals(40.dp, KnobDefaults.Size)
        assertEquals(200.dp, KnobDefaults.DragDistance)
    }

    @Test
    fun aVerticalDragTurnsTheWholeTravelInTwoHundredDpAndSettlesOnce() = runComposeUiTest {
        setKnob(0f, ownSteps = true)
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(0f, -slopPx / 2))
        }
        assertEquals(emptyList(), changes, "the knob turned inside the touch slop")
        onNodeWithTag(TAG).performTouchInput { moveBy(Offset(0f, -(slopPx / 2 + travelPx(0.5f)))) }
        assertNear(0.5f, changes.last(), "half the travel for 100 dp upward past the slop")
        onNodeWithTag(TAG).performTouchInput {
            moveBy(Offset(200f, 0f))
            moveBy(Offset(0f, -travelPx(0.5f)))
        }
        assertNear(1f, changes.last(), "the whole travel for 200 dp, the finger off the dial")
        assertEquals(0, settled, "the knob settled while it was held")
        onNodeWithTag(TAG).performTouchInput {
            moveBy(Offset(0f, -travelPx(0.25f)))
            moveBy(Offset(0f, travelPx(0.5f)))
            up()
        }
        assertNear(0.75f, changes.last(), "the finger back at three quarters of its way, after 50 dp past the end of the travel")
        assertTrue(changes.all { it in 0f..1f }, "a travel outside 0…1 was reported: $changes")
        assertEquals(1, settled, "one gesture settles once")
        assertEquals(0, stepped)
    }

    /** The pan knob's 2 dp per percent: a knob that rests at its centre turns to either end in the same 200 dp. */
    @Test
    fun aCentreKnobTurnsFromItsCentreToAnEndInTwoHundredDp() = runComposeUiTest {
        setKnob(0.5f, origin = KnobOrigin.Centre)
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(0f, slopPx + travelPx(0.5f)))
        }
        assertNear(0.25f, changes.last(), "half the way to the start for 100 dp downward")
        onNodeWithTag(TAG).performTouchInput {
            moveBy(Offset(0f, travelPx(0.5f)))
            up()
        }
        assertNear(0f, changes.last(), "the start of the travel for 200 dp from the centre")
        assertEquals(1, settled)
    }

    /** Spec FR-020: a drag that starts on a knob never scrolls the rack under it; one that starts beside it does. */
    @Test
    fun aDragOnTheKnobIsItsOwnAndOneBesideItScrollsTheList() = runComposeUiTest {
        val scroll = ScrollState(0)
        setContent {
            TembraTheme {
                slopPx = LocalViewConfiguration.current.touchSlop
                pixelDensity = LocalDensity.current
                Column(Modifier.height(LIST_HEIGHT).verticalScroll(scroll)) {
                    Spacer(Modifier.fillMaxWidth().height(LIST_HEIGHT / 2).testTag(BESIDE))
                    Knob(
                        travel = travel.floatValue,
                        onTravel = {
                            travel.floatValue = it
                            changes += it
                        },
                        onSettled = { settled++ },
                        description = DESCRIPTION,
                        readout = readoutOf(travel.floatValue),
                        testTag = TAG,
                    )
                    Spacer(Modifier.fillMaxWidth().height(LIST_HEIGHT * 2))
                }
            }
        }
        // Every move after the slop is the knob's: a list that met one unconsumed move would take the drag over.
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slopPx + travelPx(0.05f))))
            repeat(3) { moveBy(Offset(0f, -travelPx(0.05f))) }
            up()
        }
        waitForIdle()
        assertNear(0.2f, changes.last(), "the drag on the knob")
        assertEquals(0, scroll.value, "the list scrolled under a held knob")
        // The wheel over the knob is the knob's step (FR-064), not the list's scroll.
        onNodeWithTag(TAG).performMouseInput {
            moveTo(center)
            scroll(1f)
        }
        waitForIdle()
        assertNear(0.19f, changes.last(), "a notch towards the user over the knob")
        assertEquals(0, scroll.value, "the wheel over the knob scrolled the list")
        val reports = changes.size
        onNodeWithTag(BESIDE).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slopPx + travelPx(0.2f))))
            up()
        }
        waitForIdle()
        assertTrue(scroll.value > 0, "a drag beside the knob did not scroll the list")
        assertEquals(reports, changes.size, "a drag beside the knob turned it: $changes")
        assertEquals(2, settled, "the drag and the notch, nothing from the drag beside the knob")
    }

    @Test
    fun aDoubleTapReportsTheHomeAtOnceAndTurnsThePointerThereOverTheStandardTime() = runComposeUiTest {
        setKnob(1f, home = 0.1f, ownSteps = true)
        mainClock.autoAdvance = false
        onNodeWithTag(TAG).performTouchInput { doubleClick() }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTravels(listOf(0.1f))
        assertEquals(1, settled, "a double tap is a settled gesture")
        assertEquals(0, stepped)
        assertTrue(isLitAt(0.75f), "the pointer jumped to the home")
        mainClock.advanceTimeBy(DURATION_MILLIS / 2)
        assertFalse(isLitAt(0.75f), "at the middle of the time the pointer has not left the old travel")
        assertTrue(isLitAt(0.25f), "at the middle of the time the pointer is already at the home")
        mainClock.advanceTimeBy(DURATION_MILLIS)
        assertFalse(isLitAt(0.25f), "the pointer did not arrive at the home")
        assertTrue(isLitAt(0.05f), "the pointer went past the home to the start of the travel")
    }

    @Test
    fun underReduceMotionTheDoubleTapJumps() = runComposeUiTest {
        setKnob(1f, home = 0f, reduceMotion = true)
        mainClock.autoAdvance = false
        onNodeWithTag(TAG).performTouchInput { doubleClick() }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTravels(listOf(0f))
        assertEquals(1, settled)
        assertFalse(isLitAt(0.75f), "the pointer was eased under reduce motion")
        assertFalse(isLitAt(0.25f), "the pointer was eased under reduce motion")
    }

    /** A preset, a reset, an undo: the travel changes under the knob and it reports nothing. */
    @Test
    fun aJumpFromOutsideTurnsThePointerOverTheStandardTimeAndReportsNothing() = runComposeUiTest {
        setKnob(1f)
        mainClock.autoAdvance = false
        runOnUiThread { travel.floatValue = 0f }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(isLitAt(0.75f), "the pointer jumped")
        mainClock.advanceTimeBy(DURATION_MILLIS / 2)
        assertFalse(isLitAt(0.75f), "at the middle of the time the pointer has not left the old travel")
        assertTrue(isLitAt(0.25f), "at the middle of the time the pointer is already at the new travel")
        // A second jump on the way continues from the frame on screen: back to the end, never from the start again.
        runOnUiThread { travel.floatValue = 1f }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(isLitAt(0.25f), "the interrupted turn restarted from the travel it was leaving for")
        assertFalse(isLitAt(0.9f), "the interrupted turn jumped to its new end")
        mainClock.advanceTimeBy(DURATION_MILLIS)
        assertTrue(isLitAt(0.9f), "the pointer did not arrive")
        assertEquals(emptyList(), changes)
        assertEquals(0, settled)
    }

    @Test
    fun underReduceMotionAJumpFromOutsideIsShownAtOnce() = runComposeUiTest {
        setKnob(1f, reduceMotion = true)
        mainClock.autoAdvance = false
        runOnUiThread { travel.floatValue = 0f }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertFalse(isLitAt(0.25f), "the pointer was eased under reduce motion")
    }

    /**
     * Spec FR-043: while another control holds the same value, a plot's handle dragged beside the knob, each change is
     * shown in the frame it arrives in, however far it goes; once that control is let go a change turns again.
     */
    @Test
    fun aChangeFromOutsideIsShownAtOnceWhileAnotherControlHoldsTheValue() = runComposeUiTest {
        setKnob(1f)
        mainClock.autoAdvance = false
        heldElsewhere = true
        runOnUiThread { travel.floatValue = 0.5f }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertFalse(isLitAt(0.75f), "the pointer trails the control that holds its value")
        assertTrue(isLitAt(0.25f), "the pointer is not where the held control put it")
        heldElsewhere = false
        runOnUiThread { travel.floatValue = 0f }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(isLitAt(0.25f), "a change nothing holds jumped")
        mainClock.advanceTimeBy(DURATION_MILLIS * 2)
        assertFalse(isLitAt(0.25f), "the pointer did not arrive")
        assertEquals(emptyList(), changes)
    }

    /** Spec FR-044: only an arrow key or a wheel notch that moved the knob is told as a single step; a page, a return home and a step at the end are not. */
    @Test
    fun onlyAnArrowOrANotchThatMovedTheKnobIsToldAsASingleStep() = runComposeUiTest {
        setKnob(0.5f, ownSteps = true)
        onNodeWithTag(TAG).requestFocus()
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.DirectionUp) }
        assertEquals(1, singles, "an arrow key")
        onNodeWithTag(TAG).performMouseInput {
            moveTo(center)
            scroll(1f)
        }
        assertEquals(2, singles, "a wheel notch")
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.PageUp) }
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.MoveHome) }
        assertEquals(2, singles, "a page or a return home was told as a single step")
        // At the start of the travel now: a step further down reports nothing.
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.DirectionDown) }
        assertEquals(2, singles, "a step at the end of the travel was told although nothing was reported")
        assertTravels(listOf(0.51f, 0.5f, 0.6f, 0f))
        assertEquals(5, stepped, "every key and notch ends with onStepped")
    }

    /** Spec FR-043: the picture never trails the finger, whatever the knob was doing and however late the value returns. */
    @Test
    fun aHeldKnobShowsTheFingersTravelInTheSameFrame() = runComposeUiTest {
        setKnob(1f)
        mainClock.autoAdvance = false
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(0f, slopPx + travelPx(0.5f)))
        }
        mainClock.advanceTimeByFrame()
        assertFalse(isLitAt(0.75f), "the pointer was eased behind the finger")
        assertTrue(isLitAt(0.25f), "the pointer is not where the finger is")
        onNodeWithTag(TAG).performTouchInput { up() }
        assertEquals(1, settled)
    }

    @Test
    fun aHeldKnobShowsTheFingerBeforeTheValueComesBackAndReturnsToTheValueOnRelease() = runComposeUiTest {
        setKnob(1f, echo = false)
        mainClock.autoAdvance = false
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(0f, slopPx + travelPx(0.5f)))
        }
        mainClock.advanceTimeByFrame()
        assertNear(0.5f, changes.last(), "the reported travel")
        assertFalse(isLitAt(0.75f), "the pointer waited for the value to come back")
        onNodeWithTag(TAG).performTouchInput { up() }
        mainClock.advanceTimeBy(DURATION_MILLIS * 2)
        assertTrue(isLitAt(0.75f), "the released pointer did not return to the travel it was given")
    }

    @Test
    fun aSingleStepFollowsAtOnceAndAPageTurnsOverTheStandardTime() = runComposeUiTest {
        setKnob(1f, step = 0.25f, page = 0.5f)
        mainClock.autoAdvance = false
        onNodeWithTag(TAG).requestFocus()
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.DirectionDown) }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTravels(listOf(0.75f))
        assertFalse(isLitAt(0.875f), "a single step was eased")
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.PageDown) }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTravels(listOf(0.75f, 0.25f))
        assertTrue(isLitAt(0.6f), "a page jumped")
        mainClock.advanceTimeBy(DURATION_MILLIS * 2)
        assertFalse(isLitAt(0.6f), "the pointer did not arrive after the page")
        assertTrue(isLitAt(0.125f), "the pointer went past the page's end")
    }

    @Test
    fun theWheelMovesOneStepPerNotch() = runComposeUiTest {
        setKnob(0.5f, ownSteps = true)
        onNodeWithTag(TAG).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        onNodeWithTag(TAG).performMouseInput { scroll(1f) }
        onNodeWithTag(TAG).performMouseInput { scroll(1f) }
        assertTravels(listOf(0.51f, 0.5f, 0.49f))
        assertEquals(3, stepped, "every notch ends with onStepped")
        assertEquals(0, settled, "a notch settled although the knob has an onStepped of its own")
    }

    @Test
    fun theSevenKeysTurnTheKnobAndNoOtherKeyIsTaken() = runComposeUiTest {
        setKnob(0.5f, home = 0.2f, ownSteps = true)
        onNodeWithTag(TAG).requestFocus()
        onNodeWithTag(TAG).assertIsFocused()
        for (key in listOf(Key.DirectionUp, Key.DirectionRight, Key.DirectionDown, Key.DirectionLeft, Key.PageUp, Key.PageDown, Key.MoveHome)) {
            onNodeWithTag(TAG).performKeyInput { pressKey(key) }
        }
        assertTravels(listOf(0.51f, 0.52f, 0.51f, 0.5f, 0.6f, 0.5f, 0.2f))
        assertEquals(7, stepped, "every key ends with onStepped")
        assertEquals(0, settled, "a key settled although the knob has an onStepped of its own")
        assertEquals(emptyList(), bubbled, "a key the knob answers went on to its parent")
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.MoveEnd) }
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.A) }
        assertEquals(listOf(Key.MoveEnd, Key.A), bubbled, "a key the knob does not answer was taken")
        assertEquals(7, changes.size)
    }

    @Test
    fun theEndsOfTheTravelHoldAStep() = runComposeUiTest {
        setKnob(0.95f, ownSteps = true)
        onNodeWithTag(TAG).requestFocus()
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.PageUp) }
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.PageUp) }
        assertTravels(listOf(1f))
        assertEquals(2, stepped, "a step at the end still ends its run")
    }

    /** `PanKnob` passes no `onStepped`: every key and notch stays a settled gesture of its own. */
    @Test
    fun withoutAnOnSteppedEveryStepSettles() = runComposeUiTest {
        setKnob(0.5f)
        onNodeWithTag(TAG).requestFocus()
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.DirectionUp) }
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.MoveHome) }
        onNodeWithTag(TAG).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        assertTravels(listOf(0.51f, 0f, 0.01f))
        assertEquals(3, settled)
    }

    /** Spec FR-006: a knob that leaves the screen under the finger ends its gesture as a release, the value kept. */
    @Test
    fun aKnobRemovedWhileItIsHeldSettlesOnce() = runComposeUiTest {
        setKnob(0f, ownSteps = true)
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slopPx + travelPx(0.2f))))
        }
        assertNear(0.2f, changes.last(), "the travel reached before the knob left")
        assertEquals(0, settled, "the knob settled while it was held")
        present.value = false
        waitForIdle()
        onNodeWithTag(TAG).assertDoesNotExist()
        assertEquals(1, settled, "the removed knob did not end its gesture")
        assertEquals(0, stepped)
        assertEquals(1, changes.size, "the removed knob changed its value: $changes")
    }

    @Test
    fun aKnobRemovedAtRestSettlesNothing() = runComposeUiTest {
        setKnob(0.4f)
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slopPx + travelPx(0.2f))))
            up()
        }
        assertEquals(1, settled)
        present.value = false
        waitForIdle()
        onNodeWithTag(TAG).assertDoesNotExist()
        assertEquals(1, settled, "a knob at rest settled as it left")
    }

    @Test
    fun theCentreOriginLightsTheArcFromTheCentreAndTheStartOriginFromTheStart() = runComposeUiTest {
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                primary = TembraTheme.colors.primary
                unlit = TembraTheme.colors.outlineVariant
                Row {
                    Knob(travel = 0.25f, onTravel = {}, onSettled = {}, description = DESCRIPTION, readout = "", testTag = TAG)
                    Knob(travel = 0.25f, onTravel = {}, onSettled = {}, description = DESCRIPTION, readout = "", origin = KnobOrigin.Centre, testTag = CENTRED)
                    Knob(travel = 0.75f, onTravel = {}, onSettled = {}, description = DESCRIPTION, readout = "", origin = KnobOrigin.Centre, testTag = CENTRED_RIGHT)
                }
            }
        }
        mainClock.autoAdvance = false
        assertTrue(isLitAt(0.125f, TAG), "a start knob is not lit from its start to the pointer")
        assertFalse(isLitAt(0.375f, TAG), "a start knob is lit past the pointer")
        assertFalse(isLitAt(0.125f, CENTRED), "a centre knob is lit from its start")
        assertTrue(isLitAt(0.375f, CENTRED), "a centre knob is not lit from the pointer to the centre")
        assertFalse(isLitAt(0.625f, CENTRED), "a centre knob turned left is lit on the right")
        assertTrue(isLitAt(0.625f, CENTRED_RIGHT), "a centre knob is not lit from the centre to the pointer")
        assertFalse(isLitAt(0.375f, CENTRED_RIGHT), "a centre knob turned right is lit on the left")
        assertFalse(isLitAt(0.875f, CENTRED_RIGHT), "a centre knob is lit past the pointer")
    }

    @Test
    fun hoverTintsTheDialAndShowsTheTooltipAndTheHoverLayer() = runComposeUiTest {
        val source = MutableInteractionSource()
        setKnob(0.5f, source = source)
        onNodeWithText(DESCRIPTION).assertDoesNotExist()
        mainClock.autoAdvance = false
        // A point on the dial's face, inside the arc and clear of the pointer at the top; and the bottom edge's middle,
        // which the arc leaves open: nothing of the knob is drawn there at rest.
        val half = KnobDefaults.Size / 2
        val plainFace = colorAt(half - 6.dp, half + 4.dp)
        val plainGap = colorAt(half, KnobDefaults.Size - 1.dp)
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        repeat(SETTLE_FRAMES) { mainClock.advanceTimeByFrame() }
        onNodeWithText(DESCRIPTION).assertExists()
        assertNotEquals(plainFace, colorAt(half - 6.dp, half + 4.dp), "the hover tint did not change the dial")
        assertNotEquals(plainGap, colorAt(half, KnobDefaults.Size - 1.dp), "the hover layer left the dial's gap unchanged")
    }

    @Test
    fun keyboardFocusDrawsTheRingThroughTheGivenSource() = runComposeUiTest {
        val source = MutableInteractionSource()
        setKnob(0.5f, source = source)
        mainClock.autoAdvance = false
        val plain = colorAt(1.dp, KnobDefaults.Size / 2)
        onNodeWithTag(TAG).requestFocus()
        repeat(SETTLE_FRAMES) { mainClock.advanceTimeByFrame() }
        onNodeWithTag(TAG).assertIsFocused()
        // Focus names the knob as hover does: the tooltip follows the same source.
        onNodeWithText(DESCRIPTION).assertExists()
        val ring = colorAt(1.dp, KnobDefaults.Size / 2)
        assertTrue(ring.approximately(primary, tolerance = 0.12f), "the focus ring reads $ring, not the primary $primary")
        assertFalse(plain.approximately(primary, tolerance = 0.12f), "the ring's place reads the primary without focus")
    }

    @Test
    fun aDisabledKnobSaysSoAnswersNothingAndStillNamesItself() = runComposeUiTest {
        val source = MutableInteractionSource()
        setKnob(0.5f, ownSteps = true, enabled = false, source = source)
        onNodeWithTag(TAG)
            .assertIsNotEnabled()
            .assertContentDescriptionEquals(DESCRIPTION)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "50 %"))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetProgress))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.RequestFocus))
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slopPx + travelPx(0.2f))))
            up()
        }
        onNodeWithTag(TAG).performTouchInput { doubleClick() }
        onNodeWithTag(TAG).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        assertEquals(emptyList(), changes)
        assertEquals(0, settled)
        assertEquals(0, stepped)
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithText(DESCRIPTION).assertExists()
    }

    /** Spec FR-018: the touch area is at least 44 dp, here 2 dp beyond the 40 dp dial on every side. */
    @Test
    fun aTouchBesideTheDialButInsideFortyFourDpTurnsIt() = runComposeUiTest {
        setKnob(0f)
        val reach = dp(TOUCH_AREA / 2 - 1.dp)
        onNodeWithTag(TAG).performTouchInput {
            down(Offset(center.x - reach, center.y))
            moveBy(Offset(0f, -(slopPx + travelPx(0.25f))))
            up()
        }
        assertNear(0.25f, changes.last(), "a drag from 21 dp left of the centre")
        assertEquals(1, settled)
        onNodeWithTag(TAG).performTouchInput { doubleClick(Offset(center.x, center.y + reach)) }
        assertNear(0f, changes.last(), "a double tap 21 dp under the centre")
        assertEquals(2, settled)
    }

    @Test
    fun aSmallerDialKeepsTheFortyFourDpTouchArea() = runComposeUiTest {
        setKnob(0f, modifier = Modifier.size(SMALL))
        onNodeWithTag(TAG).assertWidthIsEqualTo(SMALL).assertHeightIsEqualTo(SMALL)
        val reach = dp(TOUCH_AREA / 2 - 1.dp)
        onNodeWithTag(TAG).performTouchInput {
            down(Offset(center.x, center.y - reach))
            moveBy(Offset(0f, -(slopPx + travelPx(0.25f))))
            up()
        }
        assertNear(0.25f, changes.last(), "a drag from 21 dp above the centre of a 32 dp dial")
        assertEquals(1, settled)
    }

    private companion object {
        const val TAG = "knob"
        const val CENTRED = "knob.centred"
        const val CENTRED_RIGHT = "knob.centred.right"
        const val BESIDE = "beside"
        const val DESCRIPTION = "Track 1, Distortion, Drive"
        const val TOLERANCE = 0.002f

        /** The arc as `PanKnob` draws it: from the lower left over the top to the lower right, in Compose's degrees. */
        const val ARC_START = 135f
        const val ARC_SWEEP = 270f

        /** Frames for an interaction to reach the composition and the tooltip to be placed, the clock frozen. */
        const val SETTLE_FRAMES = 5

        /** The motion token's standard time. */
        val DURATION_MILLIS = TembraMotion().standardDuration.toLong()

        /** Constitution IV and spec FR-018: the least touch area. */
        val TOUCH_AREA = 44.dp
        val SMALL = 32.dp
        val ROOM = 24.dp
        val LIST_HEIGHT = 240.dp
    }
}
