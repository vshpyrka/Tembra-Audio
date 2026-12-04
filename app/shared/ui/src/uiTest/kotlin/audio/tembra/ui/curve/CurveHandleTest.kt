package audio.tembra.ui.curve

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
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
import androidx.compose.ui.test.assertTextEquals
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
import audio.tembra.core.curve.HandleLimit
import audio.tembra.ui.designsystem.approximately
import audio.tembra.ui.designsystem.averageColorAt
import audio.tembra.ui.designsystem.isCloserTo
import audio.tembra.ui.designsystem.luminance
import audio.tembra.ui.designsystem.violetness
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The handle of a point on a plot (feature 013, contracts/curve-toolkit.md §B, contracts/effects-ui.md "Gestures",
 * "Keyboard", "Semantics and anchors"; T094; spec FR-006, FR-014, FR-020, FR-043, FR-046, FR-048, FR-064 to FR-066): a
 * 44 dp box centred on its point of the plot's unit square, which it follows; a drag in any direction past the touch
 * slop reports the finger's point in that square, under the caller's limit, and settles once, also when the handle
 * leaves under the finger; a drag that starts beside it is the host's; a double tap asks for the home; the wheel, the
 * arrows, the pages and Home step it, each consumed and ended with `onStepped`, the arrows of a direction it lacks left
 * to its parent; the semantics read and set its first direction and reach the second through two named actions; hover,
 * focus, press and drag come through an injected interaction source, and a pressed, dragged or focused handle is drawn
 * larger with the glow and shows its readout beside it. The motion token's easing is linear here.
 *
 * The plot is 240 by 160 dp with 20 dp of padding, so its unit square is 200 by 120 dp.
 */
@OptIn(ExperimentalTestApi::class)
class CurveHandleTest {

    private val point = mutableStateOf(Offset(0.5f, 0.5f))
    private val present = mutableStateOf(true)
    private val transform = PlotTransform()
    private val drags = mutableListOf<Offset>()
    private val steps = mutableListOf<Pair<Int, Int>>()
    private val pages = mutableListOf<Int>()
    private val bubbled = mutableListOf<Key>()
    private var homes = 0
    private var settled = 0
    private var stepped = 0
    private var staleCalls = 0
    private var slopPx = 0f
    private var pixelDensity: Density = Density(1f)
    private var lavender = Color.Unspecified
    private var centre = Color.Unspecified
    private var canvas = Color.Unspecified
    private var primary = Color.Unspecified

    /** What the tests need to know of the theme and the platform, read where the content is composed. */
    @Composable
    private fun ReadSurroundings() {
        slopPx = LocalViewConfiguration.current.touchSlop
        pixelDensity = LocalDensity.current
        lavender = TembraTheme.daw.lavenderPrimary
        centre = TembraTheme.colors.onSurface
        canvas = TembraTheme.daw.canvasLevel0
        primary = TembraTheme.colors.primary
    }

    /** The plot the handles lie over: it sets the transform when it is measured, before its handles are placed. */
    @Composable
    private fun Plot(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
        val padding = with(LocalDensity.current) { PLOT_PADDING.toPx() }
        Box(
            modifier
                .size(PLOT_WIDTH, PLOT_HEIGHT)
                .testTag(PLOT)
                .background(TembraTheme.daw.canvasLevel0)
                .onSizeChanged { transform.set(it.width.toFloat(), it.height.toFloat(), padding, padding, padding, padding) },
        ) {
            content()
        }
    }

    /**
     * One handle wired to the test's records. [ownSteps] gives it an `onStepped` of its own; [echo] off leaves the
     * reported point unapplied; [churn] hands it new callbacks, a new position reader and a new limit whenever the point
     * changes, as a caller whose lambdas capture the settings does.
     */
    @Composable
    private fun Handle(
        horizontal: Boolean = true,
        vertical: Boolean = true,
        limit: HandleLimit = HandleLimit.None,
        ownSteps: Boolean = false,
        echo: Boolean = true,
        churn: Boolean = false,
        raiseLabel: String? = null,
        lowerLabel: String? = null,
        number: Int? = null,
        on: Boolean = true,
        enabled: Boolean = true,
        source: MutableInteractionSource? = null,
        at: () -> Offset = { point.value },
        tag: String = TAG,
    ) {
        val shown = point.value
        // With churn every lambda captures the point it was composed with, so each report replaces them all.
        val composedWith = if (churn) shown else null
        val onDrag: (Float, Float) -> Unit = { x, y ->
            if (composedWith != null && composedWith != point.value) staleCalls++
            drags += Offset(x, y)
            if (echo) point.value = Offset(x, y)
        }
        val position: () -> Offset = if (composedWith == null) at else ({ composedWith.let { at() } })
        val held = if (churn) HandleLimit.box(-8f, -8f, 8f, 8f).then(limit) else limit
        if (ownSteps) {
            CurveHandle(
                position = position, transform = transform, onDrag = onDrag, onSettled = { settled++ },
                onStep = { dx, dy -> steps += dx to dy }, onPage = { pages += it }, onHome = { homes++ },
                description = DESCRIPTION, readout = readoutOf(shown), horizontal = horizontal, vertical = vertical, limit = held,
                onStepped = { stepped++ }, raiseLabel = raiseLabel, lowerLabel = lowerLabel, number = number, on = on,
                enabled = enabled, interactionSource = source, testTag = tag,
            )
        } else {
            CurveHandle(
                position = position, transform = transform, onDrag = onDrag, onSettled = { settled++ },
                onStep = { dx, dy -> steps += dx to dy }, onPage = { pages += it }, onHome = { homes++ },
                description = DESCRIPTION, readout = readoutOf(shown), horizontal = horizontal, vertical = vertical, limit = held,
                raiseLabel = raiseLabel, lowerLabel = lowerLabel, number = number, on = on,
                enabled = enabled, interactionSource = source, testTag = tag,
            )
        }
    }

    /** One handle on the plot with room around it, under a parent that records the keys it is left. */
    private fun ComposeUiTest.setHandle(
        initial: Offset = Offset(0.5f, 0.5f),
        horizontal: Boolean = true,
        vertical: Boolean = true,
        limit: HandleLimit = HandleLimit.None,
        ownSteps: Boolean = false,
        echo: Boolean = true,
        churn: Boolean = false,
        raiseLabel: String? = null,
        lowerLabel: String? = null,
        enabled: Boolean = true,
        source: MutableInteractionSource? = null,
        reduceMotion: Boolean = false,
        plot: Modifier = Modifier,
    ) {
        point.value = initial
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(standardEasing = LinearEasing, reduceMotion = reduceMotion)) {
                    ReadSurroundings()
                    Box(
                        Modifier.padding(ROOM).onKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) bubbled += event.key
                            false
                        },
                    ) {
                        Plot(plot) {
                            if (present.value) {
                                Handle(
                                    horizontal = horizontal, vertical = vertical, limit = limit, ownSteps = ownSteps, echo = echo, churn = churn,
                                    raiseLabel = raiseLabel, lowerLabel = lowerLabel, enabled = enabled, source = source,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun readoutOf(at: Offset): String = "${(at.x * 100).roundToInt()} · ${(at.y * 100).roundToInt()}"

    private fun dp(value: Dp): Float = with(pixelDensity) { value.toPx() }

    private fun assertNear(expected: Float, actual: Float, what: String) {
        assertTrue(abs(expected - actual) <= TOLERANCE, "$what: $actual is not $expected")
    }

    private fun assertPoint(x: Float, y: Float, actual: Offset, what: String) {
        assertNear(x, actual.x, "$what, x")
        assertNear(y, actual.y, "$what, y")
    }

    private fun assertDp(expected: Dp, actual: Dp, what: String) {
        assertTrue(abs((expected - actual).value) <= 1f, "$what: $actual is not $expected")
    }

    /** The handle's box is centred on the plot position ([x], [y]), heights from the bottom. */
    private fun ComposeUiTest.assertCentredOn(x: Float, y: Float, tag: String = TAG) {
        val plot = onNodeWithTag(PLOT).getBoundsInRoot()
        val box = onNodeWithTag(tag).getBoundsInRoot()
        assertDp(plot.left + PLOT_PADDING + SQUARE_WIDTH * x, (box.left + box.right) / 2, "the box's centre across")
        assertDp(plot.top + PLOT_PADDING + SQUARE_HEIGHT * (1f - y), (box.top + box.bottom) / 2, "the box's centre down")
    }

    /** The colour at a point given from the handle's own top left corner, averaged over [radius] pixels around it. */
    private fun ComposeUiTest.colorAt(x: Dp, y: Dp, tag: String = TAG, radius: Int = 0): Color {
        val node = onNodeWithTag(tag)
        val bounds = node.getBoundsInRoot()
        return node.averageColorAt(node.captureToImage(), DpOffset(bounds.left + x, bounds.top + y), pixelDensity, radius)
    }

    /** Whether the node's lavender is drawn [distance] to the right of the handle's centre. */
    private fun ComposeUiTest.isNodeAt(distance: Dp, tag: String = TAG): Boolean =
        colorAt(BOX / 2 + distance, BOX / 2, tag).isCloserTo(lavender, canvas)

    @Test
    fun itsFortyFourDpBoxIsCentredOnItsPointAndFollowsIt() = runComposeUiTest {
        setHandle(Offset(0.25f, 0.75f))
        assertEquals(44.dp, BOX)
        onNodeWithTag(TAG).assertWidthIsEqualTo(BOX).assertHeightIsEqualTo(BOX)
        assertCentredOn(0.25f, 0.75f)
        runOnUiThread { point.value = Offset(1f, 0f) }
        waitForIdle()
        onNodeWithTag(TAG).assertWidthIsEqualTo(BOX).assertHeightIsEqualTo(BOX)
        assertCentredOn(1f, 0f)
        runOnUiThread { point.value = Offset(0f, 1f) }
        waitForIdle()
        assertCentredOn(0f, 1f)
    }

    @Test
    fun aDragInAnyDirectionPastTheSlopReportsTheFingersPointAndSettlesOnce() = runComposeUiTest {
        setHandle(ownSteps = true)
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(slopPx / 2, 0f))
        }
        assertEquals(emptyList(), drags, "the handle moved inside the touch slop")
        onNodeWithTag(TAG).performTouchInput { moveBy(Offset(slopPx / 2 + dp(40.dp), 0f)) }
        assertPoint(0.7f, 0.5f, drags.last(), "40 dp to the right past the slop")
        onNodeWithTag(TAG).performTouchInput { moveBy(Offset(0f, -dp(30.dp))) }
        assertPoint(0.7f, 0.75f, drags.last(), "30 dp upward")
        onNodeWithTag(TAG).performTouchInput { moveBy(Offset(-dp(80.dp), dp(60.dp))) }
        assertPoint(0.3f, 0.25f, drags.last(), "80 dp to the left and 60 dp downward in one move")
        assertEquals(0, settled, "the handle settled while it was held")
        onNodeWithTag(TAG).performTouchInput { up() }
        assertEquals(1, settled, "one gesture settles once")
        assertEquals(0, stepped)
        assertEquals(0, homes)
        waitForIdle()
        assertCentredOn(0.3f, 0.25f)
    }

    @Test
    fun theSlopIsTakenInEveryDirection() = runComposeUiTest {
        setHandle()
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(0f, slopPx + dp(12.dp)))
            up()
        }
        assertPoint(0.5f, 0.4f, drags.last(), "12 dp downward past the slop")
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slopPx + dp(24.dp))))
            up()
        }
        assertPoint(0.5f, 0.6f, drags.last(), "24 dp upward past the slop")
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(-(slopPx + dp(20.dp)), 0f))
            up()
        }
        assertPoint(0.4f, 0.6f, drags.last(), "20 dp to the left past the slop")
        // Along a diagonal the slop is a circle: what the finger moved past it is counted on both directions.
        val way = slopPx + dp(30.dp)
        val past = way - slopPx / sqrt(2f)
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(way, way))
            up()
        }
        assertPoint(0.4f + past / dp(SQUARE_WIDTH), 0.6f - past / dp(SQUARE_HEIGHT), drags.last(), "down and to the right past the slop")
        assertEquals(4, settled)
    }

    /** Spec FR-043: the handle stands under the finger in the frame of the touch, also past the square when no limit holds it. */
    @Test
    fun aHeldHandleStandsUnderTheFingerInTheFrameOfTheTouch() = runComposeUiTest {
        setHandle()
        mainClock.autoAdvance = false
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(slopPx + dp(60.dp), 0f))
        }
        mainClock.advanceTimeByFrame()
        assertPoint(0.8f, 0.5f, drags.last(), "60 dp to the right")
        assertCentredOn(0.8f, 0.5f)
        onNodeWithTag(TAG).performTouchInput { moveBy(Offset(dp(80.dp), 0f)) }
        mainClock.advanceTimeByFrame()
        assertPoint(1.2f, 0.5f, drags.last(), "past the square's right edge with no limit")
        onNodeWithTag(TAG).performTouchInput {
            moveBy(Offset(-dp(140.dp), 0f))
            up()
        }
        assertPoint(0.5f, 0.5f, drags.last(), "the finger back where it began")
        assertEquals(1, settled)
    }

    /** A caller that holds the point somewhere else than the finger (a handle that rides its curve) is not fed back its own answer. */
    @Test
    fun theFingersWayIsCountedFromTheTouchNotFromThePointTheCallerShows() = runComposeUiTest {
        setHandle(echo = false)
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(slopPx + dp(20.dp), 0f))
            moveBy(Offset(dp(20.dp), 0f))
            moveBy(Offset(0f, -dp(12.dp)))
            up()
        }
        assertEquals(3, drags.size, "the reports $drags")
        assertPoint(0.6f, 0.5f, drags[0], "the first 20 dp")
        assertPoint(0.7f, 0.5f, drags[1], "the next 20 dp")
        assertPoint(0.7f, 0.6f, drags[2], "12 dp upward")
        waitForIdle()
        assertCentredOn(0.5f, 0.5f)
        assertEquals(1, settled)
    }

    /** Spec FR-020: a drag that starts on a handle never scrolls the rack under it; one on the empty plot does. */
    @Test
    fun aDragOnTheHandleIsItsOwnAndOneBesideItOnThePlotScrollsTheHost() = runComposeUiTest {
        val scroll = ScrollState(0)
        setContent {
            TembraTheme {
                ReadSurroundings()
                Column(Modifier.height(LIST_HEIGHT).verticalScroll(scroll)) {
                    Plot { Handle() }
                    Spacer(Modifier.fillMaxWidth().height(LIST_HEIGHT * 2))
                }
            }
        }
        // Along the host's own direction: every move after the slop is the handle's.
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slopPx + dp(12.dp))))
            repeat(3) { moveBy(Offset(0f, -dp(6.dp))) }
            up()
        }
        waitForIdle()
        assertPoint(0.5f, 0.75f, drags.last(), "the drag on the handle")
        assertEquals(0, scroll.value, "the host scrolled under a held handle")
        // The wheel over the handle is the handle's step (FR-064), not the host's scroll.
        onNodeWithTag(TAG).performMouseInput {
            moveTo(center)
            scroll(1f)
        }
        waitForIdle()
        assertEquals(listOf(0 to -1), steps, "a notch towards the user over the handle")
        assertEquals(0, scroll.value, "the wheel over the handle scrolled the host")
        val reports = drags.size
        // The handle now stands at (0.5, 0.75); the lower left of the plot is empty.
        onNodeWithTag(PLOT).performTouchInput {
            down(Offset(dp(30.dp), dp(130.dp)))
            moveBy(Offset(0f, -(slopPx + dp(60.dp))))
            up()
        }
        waitForIdle()
        assertTrue(scroll.value > 0, "a drag on the empty plot did not scroll the host")
        assertEquals(reports, drags.size, "a drag beside the handle moved it: $drags")
        assertEquals(2, settled, "the drag and the notch, nothing from the drag beside the handle")
    }

    @Test
    fun aLimitHoldsTheReportedPointWhileTheFingerGoesOn() = runComposeUiTest {
        setHandle(limit = HandleLimit.box(0.2f, 0.25f, 0.8f, 0.75f))
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(slopPx + dp(100.dp), 0f))
        }
        assertPoint(0.8f, 0.5f, drags.last(), "held at the box's right side, the finger at the square's edge")
        val reports = drags.size
        onNodeWithTag(TAG).performTouchInput { moveBy(Offset(-dp(20.dp), 0f)) }
        assertEquals(reports, drags.size, "a move that stays beyond the limit was reported again: $drags")
        onNodeWithTag(TAG).performTouchInput { moveBy(Offset(-dp(20.dp), -dp(60.dp))) }
        assertPoint(0.8f, 0.75f, drags.last(), "the finger at the edge again and at the top: held at the box's corner")
        onNodeWithTag(TAG).performTouchInput {
            moveBy(Offset(-dp(60.dp), dp(30.dp)))
            up()
        }
        assertPoint(0.5f, 0.75f, drags.last(), "the finger back inside across, at the box's upper side")
        assertTrue(drags.all { it.x in 0.2f..0.8f && it.y in 0.25f..0.75f }, "a point outside the limit was reported: $drags")
        assertEquals(1, settled)
    }

    @Test
    fun limitsInARowKeepTheHandleOnItsLineAndSnapIt() = runComposeUiTest {
        val line = HandleLimit.axis(horizontal = true, at = 0.5f).then(HandleLimit.snap(floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f), horizontal = true))
        setHandle(vertical = false, limit = line)
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(slopPx + dp(36.dp), -dp(40.dp)))
        }
        assertPoint(0.75f, 0.5f, drags.last(), "some 0.69 across snaps to three quarters, the height stays on the line")
        onNodeWithTag(TAG).performTouchInput {
            moveBy(Offset(-dp(100.dp), dp(90.dp)))
            up()
        }
        assertPoint(0.25f, 0.5f, drags.last(), "some 0.19 across snaps to a quarter")
        assertEquals(1, settled)
    }

    /** A caller's lambdas capture the settings they change, so every report hands the handle new ones: the drag goes on. */
    @Test
    fun aDragGoesOnWhileTheCallerHandsOverNewCallbacksAndLimits() = runComposeUiTest {
        setHandle(churn = true)
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(slopPx + dp(20.dp), 0f))
        }
        waitForIdle()
        onNodeWithTag(TAG).performTouchInput { moveBy(Offset(dp(20.dp), 0f)) }
        waitForIdle()
        onNodeWithTag(TAG).performTouchInput { moveBy(Offset(0f, -dp(30.dp))) }
        waitForIdle()
        assertEquals(0, settled, "the gesture ended when the callbacks changed")
        onNodeWithTag(TAG).performTouchInput { up() }
        assertEquals(3, drags.size, "the reports $drags")
        assertPoint(0.7f, 0.75f, drags.last(), "the end of the drag")
        assertEquals(0, staleCalls, "a callback from before the latest composition was called")
        assertEquals(1, settled)
    }

    /**
     * A finger that goes on by the same step, the handle following each step before the next: seen from the handle's own
     * box such a finger never moves, and a move that changes nothing for the controls under the finger is not delivered.
     * Here nothing else under the finger takes pointer input, and every step is still reported (spec FR-043, FR-049).
     */
    @Test
    fun aSteadyDragWhoseEveryStepTheHandleHasFollowedReportsEachStep() = runComposeUiTest {
        setHandle()
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(slopPx + dp(20.dp), 0f))
        }
        waitForIdle()
        repeat(3) {
            onNodeWithTag(TAG).performTouchInput { moveBy(Offset(dp(20.dp), 0f)) }
            waitForIdle()
        }
        onNodeWithTag(TAG).performTouchInput { up() }
        assertEquals(4, drags.size, "the reports $drags")
        listOf(0.6f, 0.7f, 0.8f, 0.9f).forEachIndexed { step, x -> assertPoint(x, 0.5f, drags[step], "step $step") }
        assertEquals(1, settled)
        waitForIdle()
        assertCentredOn(0.9f, 0.5f)
    }

    /** Two handles that lie over each other: the finger moves the upper one only. */
    @Test
    fun aTouchOnTwoHandlesThatOverlapMovesTheUpperOneOnly() = runComposeUiTest {
        setContent {
            TembraTheme {
                ReadSurroundings()
                Plot {
                    Handle(echo = false, at = { Offset(0.45f, 0.5f) }, tag = OFF)
                    Handle()
                }
            }
        }
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(slopPx + dp(40.dp), 0f))
            up()
        }
        waitForIdle()
        assertEquals(1, drags.size, "the reports $drags")
        assertPoint(0.7f, 0.5f, drags.last(), "the upper handle's point")
        assertEquals(1, settled, "both handles ended a gesture")
    }

    /** A handle that stands at the plot's top left corner, where every handle's place is counted from, answers as anywhere. */
    @Test
    fun aHandleAtThePlotsCornerAnswersUnderLaterHandles() = runComposeUiTest {
        point.value = Offset(-0.05f, 1.1f)
        setContent {
            TembraTheme {
                ReadSurroundings()
                Plot {
                    Handle()
                    Handle(echo = false, at = { Offset(0.8f, 0.3f) }, tag = OFF)
                    Handle(echo = false, at = { Offset(0.6f, 0.7f) }, tag = NUMBERED, number = 2)
                }
            }
        }
        assertCentredOn(-0.05f, 1.1f)
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(slopPx + dp(40.dp), 0f))
            up()
        }
        waitForIdle()
        assertEquals(1, drags.size, "the reports $drags")
        assertPoint(0.15f, 1.1f, drags.last(), "the corner handle's point")
        assertEquals(1, settled)
    }

    /** Spec FR-006: a handle that leaves the screen under the finger ends its gesture as a release, the value kept. */
    @Test
    fun aHandleRemovedWhileItIsHeldSettlesOnce() = runComposeUiTest {
        setHandle(ownSteps = true)
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(slopPx + dp(40.dp), 0f))
        }
        assertPoint(0.7f, 0.5f, drags.last(), "the point reached before the handle left")
        assertEquals(0, settled, "the handle settled while it was held")
        present.value = false
        waitForIdle()
        onNodeWithTag(TAG).assertDoesNotExist()
        assertEquals(1, settled, "the removed handle did not end its gesture")
        assertEquals(0, stepped)
        assertEquals(1, drags.size, "the removed handle changed its point: $drags")
    }

    @Test
    fun aHandleRemovedAtRestSettlesNothing() = runComposeUiTest {
        setHandle()
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(slopPx + dp(40.dp), 0f))
            up()
        }
        assertEquals(1, settled)
        present.value = false
        waitForIdle()
        onNodeWithTag(TAG).assertDoesNotExist()
        assertEquals(1, settled, "a handle at rest settled as it left")
    }

    @Test
    fun aPressThatNeverLeavesTheSlopChangesAndSettlesNothing() = runComposeUiTest {
        setHandle()
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(slopPx / 3, -slopPx / 3))
            up()
        }
        waitForIdle()
        assertEquals(emptyList(), drags)
        assertEquals(0, settled)
        assertEquals(0, homes)
    }

    @Test
    fun aDoubleTapAsksForTheHomeAndSettles() = runComposeUiTest {
        setHandle(ownSteps = true)
        onNodeWithTag(TAG).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(1, homes)
        assertEquals(1, settled, "a double tap is a settled gesture")
        assertEquals(0, stepped)
        assertEquals(emptyList(), drags)
    }

    @Test
    fun theArrowsStepAlongTheirDirectionsThePagesAndHomeAnswerAndNoOtherKeyIsTaken() = runComposeUiTest {
        setHandle(ownSteps = true)
        onNodeWithTag(TAG).requestFocus()
        onNodeWithTag(TAG).assertIsFocused()
        for (key in listOf(Key.DirectionRight, Key.DirectionLeft, Key.DirectionUp, Key.DirectionDown, Key.PageUp, Key.PageDown, Key.MoveHome)) {
            onNodeWithTag(TAG).performKeyInput { pressKey(key) }
        }
        assertEquals(listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1), steps)
        assertEquals(listOf(1, -1), pages)
        assertEquals(1, homes)
        assertEquals(7, stepped, "every key ends with onStepped")
        assertEquals(0, settled, "a key settled although the handle has an onStepped of its own")
        assertEquals(emptyList(), bubbled, "a key the handle answers went on to its parent")
        assertEquals(emptyList(), drags)
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.MoveEnd) }
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.A) }
        assertEquals(listOf(Key.MoveEnd, Key.A), bubbled, "a key the handle does not answer was taken")
        assertEquals(7, stepped)
    }

    @Test
    fun aHandleThatOnlyMovesSidewaysLeavesUpAndDownToItsParent() = runComposeUiTest {
        setHandle(vertical = false, ownSteps = true)
        for (key in listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionRight, Key.DirectionLeft, Key.PageUp, Key.MoveHome)) {
            // An arrow the handle leaves alone is the platform's to move the focus with: the handle is focused anew.
            onNodeWithTag(TAG).requestFocus()
            onNodeWithTag(TAG).performKeyInput { pressKey(key) }
        }
        assertEquals(listOf(Key.DirectionUp, Key.DirectionDown), bubbled, "the arrows of the direction the handle lacks")
        assertEquals(listOf(1 to 0, -1 to 0), steps)
        assertEquals(listOf(1), pages)
        assertEquals(1, homes)
        assertEquals(4, stepped)
    }

    @Test
    fun aHandleThatOnlyMovesUpAndDownLeavesLeftAndRightToItsParent() = runComposeUiTest {
        setHandle(horizontal = false, ownSteps = true)
        for (key in listOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.PageDown)) {
            onNodeWithTag(TAG).requestFocus()
            onNodeWithTag(TAG).performKeyInput { pressKey(key) }
        }
        assertEquals(listOf(Key.DirectionLeft, Key.DirectionRight), bubbled, "the arrows of the direction the handle lacks")
        assertEquals(listOf(0 to 1, 0 to -1), steps)
        assertEquals(listOf(-1), pages)
        assertEquals(3, stepped)
    }

    @Test
    fun aWheelNotchIsOneStepUpOrDown() = runComposeUiTest {
        setHandle(ownSteps = true)
        onNodeWithTag(TAG).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        onNodeWithTag(TAG).performMouseInput { scroll(1f) }
        onNodeWithTag(TAG).performMouseInput { scroll(1f) }
        assertEquals(listOf(0 to 1, 0 to -1, 0 to -1), steps)
        assertEquals(3, stepped, "every notch ends with onStepped")
        assertEquals(0, settled, "a notch settled although the handle has an onStepped of its own")
    }

    @Test
    fun theWheelOverAHandleThatOnlyMovesSidewaysStepsItSideways() = runComposeUiTest {
        setHandle(vertical = false, ownSteps = true)
        onNodeWithTag(TAG).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        onNodeWithTag(TAG).performMouseInput { scroll(1f) }
        assertEquals(listOf(1 to 0, -1 to 0), steps)
        assertEquals(2, stepped)
    }

    /** The equaliser's plot takes the wheel over a node for the band's width: a notch its host has consumed is not a step. */
    @Test
    fun aNotchItsHostHasTakenIsNotAStep() = runComposeUiTest {
        val takesTheWheel = Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Scroll) event.changes.forEach { it.consume() }
                }
            }
        }
        setHandle(ownSteps = true, plot = takesTheWheel)
        onNodeWithTag(TAG).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        waitForIdle()
        assertEquals(emptyList(), steps)
        assertEquals(0, stepped)
    }

    /** Without an `onStepped` of its own every key and notch is a settled gesture, as on the knob. */
    @Test
    fun withoutAnOnSteppedEveryStepSettles() = runComposeUiTest {
        setHandle()
        onNodeWithTag(TAG).requestFocus()
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.DirectionRight) }
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.PageUp) }
        onNodeWithTag(TAG).performKeyInput { pressKey(Key.MoveHome) }
        onNodeWithTag(TAG).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        assertEquals(listOf(1 to 0, 0 to 1), steps)
        assertEquals(listOf(1), pages)
        assertEquals(1, homes)
        assertEquals(4, settled)
    }

    @Test
    fun readsItsPlaceAcrossWithRangeSemanticsAndTheReadoutAsItsStateAndSetsIt() = runComposeUiTest {
        setHandle(Offset(0.35f, 0.6f), ownSteps = true)
        onNodeWithTag(TAG)
            .assertContentDescriptionEquals(DESCRIPTION)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "35 · 60"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.35f, 0f..1f, 0)))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
        onNodeWithTag(TAG).performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(0.8f) }
        onNodeWithTag(TAG).performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(1.4f) }
        assertEquals(2, drags.size, "the reports $drags")
        assertPoint(0.8f, 0.6f, drags[0], "set to 0.8 across, the height kept")
        assertPoint(1f, 0.6f, drags[1], "a value past the range is held at its end")
        assertEquals(2, settled, "a screen reader's set is a settled gesture")
        assertEquals(0, stepped)
        waitForIdle()
        onNodeWithTag(TAG)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "100 · 60"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(1f, 0f..1f, 0)))
    }

    @Test
    fun aHandleThatOnlyMovesUpAndDownReadsAndSetsItsHeight() = runComposeUiTest {
        setHandle(Offset(0.5f, 0.25f), horizontal = false, limit = HandleLimit.box(0f, 0f, 1f, 0.6f))
        onNodeWithTag(TAG).assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.25f, 0f..1f, 0)))
        onNodeWithTag(TAG).performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(0.5f) }
        onNodeWithTag(TAG).performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(0.9f) }
        assertEquals(2, drags.size, "the reports $drags")
        assertPoint(0.5f, 0.5f, drags[0], "set to half the height")
        assertPoint(0.5f, 0.6f, drags[1], "a set past the limit is held by it")
        assertEquals(2, settled)
    }

    /** Spec FR-066: a node's first direction is its progress; its second is reached through two actions the caller names. */
    @Test
    fun theSecondDirectionIsReachedThroughTheTwoNamedActions() = runComposeUiTest {
        setHandle(ownSteps = true, raiseLabel = RAISE, lowerLabel = LOWER)
        val actions = onNodeWithTag(TAG).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf(RAISE, LOWER), actions.map { it.label })
        runOnUiThread { assertTrue(actions[0].action()) }
        runOnUiThread { assertTrue(actions[1].action()) }
        runOnUiThread { assertTrue(actions[1].action()) }
        assertEquals(listOf(0 to 1, 0 to -1, 0 to -1), steps)
        assertEquals(3, stepped, "every action ends as a step does")
        assertEquals(0, settled)
    }

    @Test
    fun aHandleWithOneDirectionHasNoNamedActions() = runComposeUiTest {
        setHandle(vertical = false, raiseLabel = RAISE, lowerLabel = LOWER)
        onNodeWithTag(TAG).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
    }

    @Test
    fun hoverShowsTheTooltipAndTheHoverLayerAndNoReadout() = runComposeUiTest {
        val source = MutableInteractionSource()
        setHandle(source = source)
        onNodeWithText(DESCRIPTION).assertDoesNotExist()
        mainClock.autoAdvance = false
        // The top edge's middle: inside the 44 dp round hover area and clear of the node.
        val plain = colorAt(BOX / 2, 3.dp)
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        repeat(SETTLE_FRAMES) { mainClock.advanceTimeByFrame() }
        onNodeWithText(DESCRIPTION).assertExists()
        assertNotEquals(plain, colorAt(BOX / 2, 3.dp), "the hover layer left the handle's area unchanged")
        onNodeWithTag(READOUT).assertDoesNotExist()
        assertFalse(isNodeAt(GROWN), "a hovered handle is drawn larger")
    }

    @Test
    fun keyboardFocusDrawsTheRingGrowsTheNodeOverTheStandardTimeAndShowsTheReadout() = runComposeUiTest {
        val source = MutableInteractionSource()
        setHandle(source = source)
        mainClock.autoAdvance = false
        val plainEdge = colorAt(1.dp, BOX / 2)
        val plainGlow = colorAt(BOX / 2 + GLOW, BOX / 2)
        assertTrue(isNodeAt(RIM), "the node at rest")
        assertFalse(isNodeAt(GROWN), "the node at rest is as large as a marked one")
        onNodeWithTag(READOUT).assertDoesNotExist()
        onNodeWithTag(TAG).requestFocus()
        repeat(SETTLE_FRAMES) { mainClock.advanceTimeByFrame() }
        onNodeWithTag(TAG).assertIsFocused()
        onNodeWithTag(READOUT).assertTextEquals("50 · 50")
        // Focus names the handle as hover does: the tooltip follows the same source.
        onNodeWithText(DESCRIPTION).assertExists()
        val ring = colorAt(1.dp, BOX / 2)
        assertTrue(ring.approximately(primary, tolerance = 0.12f), "the focus ring reads $ring, not the primary $primary")
        assertFalse(plainEdge.approximately(primary, tolerance = 0.12f), "the ring's place reads the primary without focus")
        assertFalse(isNodeAt(GROWN), "the node jumped to its marked size")
        mainClock.advanceTimeBy(DURATION_MILLIS * 2)
        assertTrue(isNodeAt(GROWN), "a focused handle is not drawn larger")
        val glow = colorAt(BOX / 2 + GLOW, BOX / 2)
        assertFalse(glow.approximately(plainGlow), "a focused handle has no glow: $glow")
        assertTrue(glow.violetness() > plainGlow.violetness(), "the glow is not the lavender one: $glow over $plainGlow")
    }

    @Test
    fun aPressOrADragThroughTheSourceShowsTheReadoutForAsLong() = runComposeUiTest {
        val source = MutableInteractionSource()
        setHandle(source = source)
        val press = PressInteraction.Press(Offset.Zero)
        assertTrue(source.tryEmit(press))
        waitForIdle()
        onNodeWithTag(READOUT).assertTextEquals("50 · 50")
        assertTrue(isNodeAt(GROWN), "a pressed handle is not drawn larger")
        assertTrue(source.tryEmit(PressInteraction.Release(press)))
        waitForIdle()
        onNodeWithTag(READOUT).assertDoesNotExist()
        assertFalse(isNodeAt(GROWN), "a released handle stays large")
        val drag = DragInteraction.Start()
        assertTrue(source.tryEmit(drag))
        waitForIdle()
        onNodeWithTag(READOUT).assertExists()
        assertTrue(isNodeAt(GROWN), "a dragged handle is not drawn larger")
        assertTrue(source.tryEmit(DragInteraction.Stop(drag)))
        waitForIdle()
        onNodeWithTag(READOUT).assertDoesNotExist()
        // Neither named the handle: the tooltip is for hover and focus.
        onNodeWithText(DESCRIPTION).assertDoesNotExist()
    }

    /** The handle's own gesture tells the source: a finger on it marks it, the readout follows the drag and leaves with the finger. */
    @Test
    fun aFingerOnTheHandleShowsTheReadoutWhichFollowsTheDrag() = runComposeUiTest {
        setHandle()
        onNodeWithTag(TAG).performTouchInput { down(center) }
        waitForIdle()
        onNodeWithTag(READOUT).assertTextEquals("50 · 50")
        onNodeWithTag(TAG).performTouchInput { moveBy(Offset(slopPx + dp(40.dp), 0f)) }
        waitForIdle()
        onNodeWithTag(READOUT).assertTextEquals("70 · 50")
        assertTrue(isNodeAt(GROWN), "a dragged handle is not drawn larger")
        onNodeWithTag(TAG).performTouchInput { up() }
        waitForIdle()
        onNodeWithTag(READOUT).assertDoesNotExist()
    }

    @Test
    fun aPressedHandleGrowsOverTheStandardTime() = runComposeUiTest {
        val source = MutableInteractionSource()
        setHandle(source = source)
        mainClock.autoAdvance = false
        assertTrue(source.tryEmit(PressInteraction.Press(Offset.Zero)))
        repeat(SETTLE_FRAMES) { mainClock.advanceTimeByFrame() }
        onNodeWithTag(READOUT).assertExists()
        assertFalse(isNodeAt(GROWN), "the node jumped to its marked size")
        mainClock.advanceTimeBy(DURATION_MILLIS * 2)
        assertTrue(isNodeAt(GROWN), "the node did not reach its marked size")
    }

    /** Spec FR-048: under reduce motion the mark and its glow are shown at once. */
    @Test
    fun underReduceMotionTheMarkAndItsGlowAreShownAtOnce() = runComposeUiTest {
        val source = MutableInteractionSource()
        setHandle(source = source, reduceMotion = true)
        mainClock.autoAdvance = false
        val plainGlow = colorAt(BOX / 2 + GLOW, BOX / 2)
        assertTrue(source.tryEmit(PressInteraction.Press(Offset.Zero)))
        repeat(SETTLE_FRAMES) { mainClock.advanceTimeByFrame() }
        onNodeWithTag(READOUT).assertExists()
        assertTrue(isNodeAt(GROWN), "the mark was eased under reduce motion")
        assertFalse(colorAt(BOX / 2 + GLOW, BOX / 2).approximately(plainGlow), "the glow was left out or eased under reduce motion")
    }

    /**
     * Spec FR-046, SC-010: the readout stands by the handle, above its box where the plot has room and under it where
     * it has none, clear of the box and inside the plot. (Where it stands among a plot's other handles is
     * `ReadoutPlaceTest`'s and the plot tests'.)
     */
    @Test
    fun theReadoutStandsAboveTheHandleOrUnderItInsideThePlot() = runComposeUiTest {
        val source = MutableInteractionSource()
        setHandle(Offset(0.2f, 0.5f), source = source)
        assertTrue(source.tryEmit(PressInteraction.Press(Offset.Zero)))
        waitForIdle()
        val plot = onNodeWithTag(PLOT).getBoundsInRoot()
        var box = onNodeWithTag(TAG).getBoundsInRoot()
        var readout = onNodeWithTag(READOUT).getBoundsInRoot()
        assertTrue(readout.bottom <= box.top + 0.5.dp, "the readout ending at ${readout.bottom} is not above the box starting at ${box.top}")
        assertTrue(readout.top >= plot.top - 0.5.dp, "the readout leaves the plot at the top")
        assertDp((box.left + box.right) / 2, (readout.left + readout.right) / 2, "the readout's middle against the handle's")
        // Near the plot's right edge it is held inside the plot, still above the box.
        runOnUiThread { point.value = Offset(0.98f, 0.5f) }
        waitForIdle()
        box = onNodeWithTag(TAG).getBoundsInRoot()
        readout = onNodeWithTag(READOUT).getBoundsInRoot()
        assertTrue(readout.bottom <= box.top + 0.5.dp, "near the right edge the readout ending at ${readout.bottom} is not above the box starting at ${box.top}")
        assertTrue(readout.right <= plot.right + 0.5.dp, "the readout leaves the plot on the right")
        runOnUiThread { point.value = Offset(0.02f, 0.5f) }
        waitForIdle()
        readout = onNodeWithTag(READOUT).getBoundsInRoot()
        assertTrue(readout.left >= plot.left - 0.5.dp, "the readout leaves the plot on the left")
        // A point above the square, 2 dp under the plot's top edge: no room above, so the readout stands under the box.
        runOnUiThread { point.value = Offset(0.5f, 1.15f) }
        waitForIdle()
        box = onNodeWithTag(TAG).getBoundsInRoot()
        readout = onNodeWithTag(READOUT).getBoundsInRoot()
        assertTrue(readout.top >= box.bottom - 0.5.dp, "at the plot's top the readout starting at ${readout.top} is not under the box ending at ${box.bottom}")
        assertTrue(readout.bottom <= plot.bottom + 0.5.dp, "the readout leaves the plot at the bottom")
        // At the plot's bottom edge there is room above.
        runOnUiThread { point.value = Offset(0.5f, -0.15f) }
        waitForIdle()
        box = onNodeWithTag(TAG).getBoundsInRoot()
        readout = onNodeWithTag(READOUT).getBoundsInRoot()
        assertTrue(readout.bottom <= box.top + 0.5.dp, "at the plot's bottom the readout ending at ${readout.bottom} is not above the box starting at ${box.top}")
    }

    @Test
    fun theNodeIsLavenderWithAnOnSurfaceCentreHollowWhenItsSubjectIsOffAndCarriesItsNumber() = runComposeUiTest {
        setContent {
            TembraTheme {
                ReadSurroundings()
                Plot {
                    Handle(at = { Offset(0.2f, 0.5f) }, tag = TAG)
                    Handle(at = { Offset(0.5f, 0.5f) }, tag = OFF, on = false)
                    Handle(at = { Offset(0.8f, 0.5f) }, tag = NUMBERED, number = 3)
                }
            }
        }
        mainClock.autoAdvance = false
        val half = BOX / 2
        assertTrue(colorAt(half, half).approximately(centre, tolerance = 0.05f), "the centre of a node reads ${colorAt(half, half)}, not the onSurface $centre")
        assertTrue(isNodeAt(RIM), "the node's rim is not lavender")
        assertFalse(isNodeAt(GROWN), "the node at rest is as large as a marked one")
        assertTrue(colorAt(half, half, OFF).approximately(canvas, tolerance = 0.05f), "the centre of a node whose subject is off reads ${colorAt(half, half, OFF)}, not the plot's $canvas")
        assertTrue(isNodeAt(RIM, OFF), "the rim of a hollow node is not lavender")
        // The number is drawn dark in the light centre: the centre's middle reads darker than a plain node's.
        val block = (dp(NUMBER_BLOCK) / 2).roundToInt()
        val plain = colorAt(half, half, TAG, radius = block)
        val numbered = colorAt(half, half, NUMBERED, radius = block)
        assertTrue(numbered.luminance() < plain.luminance() - 0.05f, "no number in the node: $numbered against $plain")
        assertTrue(isNodeAt(RIM, NUMBERED), "the numbered node's rim is not lavender")
    }

    @Test
    fun aDisabledHandleSaysSoAnswersNothingAndStillNamesItself() = runComposeUiTest {
        val source = MutableInteractionSource()
        setHandle(Offset(0.35f, 0.6f), ownSteps = true, raiseLabel = RAISE, lowerLabel = LOWER, enabled = false, source = source)
        onNodeWithTag(TAG)
            .assertIsNotEnabled()
            .assertContentDescriptionEquals(DESCRIPTION)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "35 · 60"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.35f, 0f..1f, 0)))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetProgress))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.RequestFocus))
        onNodeWithTag(TAG).performTouchInput {
            down(center)
            moveBy(Offset(slopPx + dp(40.dp), 0f))
            up()
        }
        onNodeWithTag(TAG).performTouchInput { doubleClick() }
        onNodeWithTag(TAG).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        waitForIdle()
        assertEquals(emptyList(), drags)
        assertEquals(emptyList(), steps)
        assertEquals(0, homes)
        assertEquals(0, settled)
        assertEquals(0, stepped)
        assertTrue(source.tryEmit(PressInteraction.Press(Offset.Zero)))
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithTag(READOUT).assertDoesNotExist()
        onNodeWithText(DESCRIPTION).assertExists()
    }

    private companion object {
        const val TAG = "handle"
        const val READOUT = "handle.readout"
        const val OFF = "handle.off"
        const val NUMBERED = "handle.numbered"
        const val PLOT = "plot"
        const val DESCRIPTION = "Track 1, Parametric EQ, band 3"
        const val RAISE = "Raise gain"
        const val LOWER = "Lower gain"
        const val TOLERANCE = 0.002f

        /** Frames for an interaction to reach the composition and the tooltip to be placed, the clock frozen. */
        const val SETTLE_FRAMES = 5

        /** The motion token's standard time. */
        val DURATION_MILLIS = TembraMotion().standardDuration.toLong()

        /** Constitution IV and spec FR-064: the least touch area, the handle's box. */
        val BOX = 44.dp
        val PLOT_WIDTH = 240.dp
        val PLOT_HEIGHT = 160.dp
        val PLOT_PADDING = 20.dp
        val SQUARE_WIDTH = PLOT_WIDTH - PLOT_PADDING * 2
        val SQUARE_HEIGHT = PLOT_HEIGHT - PLOT_PADDING * 2
        val ROOM = 24.dp
        val LIST_HEIGHT = 240.dp

        /** From the centre: on the lavender rim of a node at rest; lavender only on a marked node; in the glow around one. */
        val RIM = 7.5.dp
        val GROWN = 11.dp
        val GLOW = 16.dp

        /** The square at a node's middle a number is looked for in. */
        val NUMBER_BLOCK = 6.dp
    }
}
