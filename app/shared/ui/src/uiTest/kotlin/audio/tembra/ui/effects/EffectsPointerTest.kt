package audio.tembra.ui.effects

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseInjectionScope
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.plot.CompressorPlot
import audio.tembra.core.effects.plot.EqPlot
import audio.tembra.ui.curve.PlotTransform
import audio.tembra.ui.designsystem.MenuLimitsProbe
import audio.tembra.ui.designsystem.assertMenuAtPointer
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.designsystem.onScreen
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraSpacing
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A rack under a pointer (feature 013, contracts/effects-ui.md "Gestures", "Design conformance"; T140; spec FR-027,
 * FR-046, FR-064, User Story 9 scenario 4, SC-011): every control of a card shows a hover state, the controls that show
 * no words of their own name themselves in a tooltip, the wheel over a knob or a handle is one step and over an
 * equaliser's node its band's width, a secondary click anywhere on a card opens that card's menu at the pointer and
 * does nothing else, and each plot reads the values at a hovering pointer.
 *
 * The controls are the card's own, with interaction sources of their own, so the pointer is a mouse moved over the real
 * card, as `PointerAreaTest` moves it over the toggle; each control's states through an injected source are its own
 * test's (`KnobTest`, `CurveHandleTest`, `PointerAreaTest`, `TembraChipRowTest`).
 *
 * Task T140 asks for a tooltip on a switch and on a chip too. Spec FR-064, the rule of feature 011 behind it and task
 * T144 give a tooltip to icon-only controls: a chip carries its word and a switch stands in the row that names it, so
 * each shows its hover state and no tooltip that would repeat the row.
 */
@OptIn(ExperimentalTestApi::class)
class EffectsPointerTest {

    private val recorder = RackRecorder()
    private val shown = mutableStateOf(RackFixtures.rackOf())
    private val scroll = ScrollState(0)

    /** Where a menu's list may lie in the target's own window. */
    private val probe = MenuLimitsProbe()

    /** The section as a phone's settings screen holds it, 328 dp wide in a column that scrolls, without motion. */
    private fun ComposeUiTest.setSection(rack: RackUi, layout: RackLayout = PHONE, width: Dp = SECTION_WIDTH) {
        shown.value = rack
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = true)) {
                    // The target's own window, which a menu is placed in, around the section at its top left.
                    Box(Modifier.fillMaxSize().testTag(WINDOW)) {
                        probe.Menu()
                        Column(Modifier.requiredWidth(width).height(VIEWPORT).verticalScroll(scroll).testTag(HOST)) {
                            EffectRackSection(rack = shown.value, callbacks = recorder.callbacks, telemetry = RackFixtures.NoTelemetry, spectrum = RackFixtures.NoSpectrum, layout = layout, showHistory = true)
                            Spacer(Modifier.height(VIEWPORT))
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun open(vararg effects: EffectUi): RackUi = RackFixtures.rack(effects.toList(), canUndo = true, canRedo = true)

    private fun count(call: String): Int = recorder.calls.count { it == call }

    private fun ComposeUiTest.picture(tag: String): ImageBitmap = onNodeWithTag(tag, useUnmergedTree = true).captureToImage()

    /**
     * The pointer leaves for the section's own corner, where its title stands, as a mouse does: by more than one event.
     *
     * One event is not enough on Android (androidx.compose.ui 1.12.1). When the layout changes under a resting pointer,
     * as it does when a tooltip appears, the view sends the pointer's place again; that event moves nothing, is not
     * dispatched, and leaves what the pointer rests on marked as under it (`HitPathTracker.dispatchChanges` returns
     * before its clean-up). The next event, wherever it is, then reaches that control as a move, and only the one after
     * it as the exit. A mouse sends many on its way, so nobody sees it; a test that sent one would find the hover state
     * and the tooltip still up. Seen on the emulator with a bare `hoverable` box and no tooltip at all.
     */
    private fun MouseInjectionScope.leave() {
        moveTo(Offset(AWAY_PX + AWAY_STEP_PX, AWAY_PX + AWAY_STEP_PX))
        moveTo(Offset(AWAY_PX, AWAY_PX))
    }

    /** Moves the pointer off every control and lets the screen settle. */
    private fun ComposeUiTest.pointerAway() {
        onNodeWithTag(HOST).performMouseInput { leave() }
        mainClock.advanceTimeBy(SETTLE_MILLIS)
    }

    private fun ComposeUiTest.pointerOver(tag: String) {
        onNodeWithTag(tag).performMouseInput { moveTo(center) }
        mainClock.advanceTimeBy(SETTLE_MILLIS)
    }

    /** How many pixels of [tag]'s own drawing a pointer over it changes, the clock frozen around both pictures. */
    private fun ComposeUiTest.changedByHover(tag: String): Int {
        // The screen scrolls to the control by an animation: the clock runs for it and is frozen again for the pictures.
        mainClock.autoAdvance = true
        onNodeWithTag(tag).performScrollTo()
        waitForIdle()
        mainClock.autoAdvance = false
        pointerAway()
        val rest = picture(tag)
        pointerOver(tag)
        return changedBetween(rest, picture(tag))
    }

    /** How many pixels differ between two pictures of the same control. */
    private fun changedBetween(one: ImageBitmap, other: ImageBitmap): Int {
        val first = one.toPixelMap()
        val second = other.toPixelMap()
        var changed = 0
        for (y in 0 until minOf(first.height, second.height)) for (x in 0 until minOf(first.width, second.width)) {
            if (first[x, y].distanceTo(second[x, y]) > CHANGED) changed++
        }
        return changed
    }

    private fun ComposeUiTest.assertHoverState(tag: String) {
        val changed = changedByHover(tag)
        assertTrue(changed > MIN_CHANGED, "a pointer over $tag changes $changed pixels of it: no hover state")
    }

    /**
     * Spec FR-064: a knob, a handle and the menu button show a hover state and name themselves in a tooltip; so do Undo
     * and Redo. Each tooltip leaves with the pointer.
     */
    @Test
    fun theControlsWithoutWordsShowAHoverStateAndATooltip() = runComposeUiTest {
        setSection(open(RackFixtures.effect(0, EffectType.Compressor)))
        mainClock.autoAdvance = false
        val named = listOf(
            EffectsTestTags.knob(0, "attack") to "Track 1, Compressor, Attack",
            EffectsTestTags.handle(0, CompressorPlot.THRESHOLD) to "Track 1, Compressor, Threshold",
            EffectsTestTags.handle(0, CompressorPlot.RATIO) to "Track 1, Compressor, Ratio",
            EffectsTestTags.cardMenu(0) to "Compressor menu",
            EffectsTestTags.UNDO to "Undo",
            EffectsTestTags.REDO to "Redo",
        )
        for ((tag, name) in named) {
            pointerAway()
            onNodeWithText(name).assertDoesNotExist()
            assertHoverState(tag)
            onNodeWithText(name).assertExists()
            // The tooltip leaves with the pointer, and so does the hover state: the control is drawn as it was at rest.
            val hovered = picture(tag)
            pointerAway()
            onNodeWithText(name).assertDoesNotExist()
            assertTrue(changedBetween(hovered, picture(tag)) > MIN_CHANGED, "$tag is still drawn as under the pointer after the pointer left")
        }
    }

    /** Spec FR-064: the switches, the chips, an equaliser's rows, a card's header and "Add effect" show a hover state. */
    @Test
    fun theControlsWithWordsShowAHoverState() = runComposeUiTest {
        setSection(open(RackFixtures.effect(0, EffectType.ParametricEq, selectedBand = 2)))
        mainClock.autoAdvance = false
        for (tag in listOf(
            EffectsTestTags.RACK_ON, EffectsTestTags.cardHeader(0), EffectsTestTags.cardOn(0),
            EffectsTestTags.band(0, 0), EffectsTestTags.bandOn(0, 0), EffectsTestTags.chip(0, "notch"), EffectsTestTags.chip(0, "bell"), EffectsTestTags.ADD,
        )) {
            assertHoverState(tag)
        }
        // The delay's two modes are chips of the card's own.
        shown.value = open(RackFixtures.effect(0, EffectType.Delay))
        mainClock.advanceTimeBy(SETTLE_MILLIS)
        assertHoverState(EffectsTestTags.chip(0, "sync"))
        assertHoverState(EffectsTestTags.chip(0, "pingPong"))
    }

    /** Spec FR-064, Constitution IV: every target of a card measures 44 dp or more (a knob's 40 dp dial answers within 44 dp, `KnobTest`). */
    @Test
    fun everyTargetOfACardMeasuresFortyFourDp() = runComposeUiTest {
        setSection(open(RackFixtures.effect(0, EffectType.ParametricEq, selectedBand = 2), RackFixtures.effect(1, EffectType.Delay, open = false)))
        val targets = listOf(
            EffectsTestTags.RACK_ON, EffectsTestTags.UNDO, EffectsTestTags.REDO, EffectsTestTags.cardHeader(0), EffectsTestTags.cardOn(0), EffectsTestTags.cardMenu(0),
            EffectsTestTags.handle(0, EqPlot.nodeId(0)), EffectsTestTags.band(0, 3), EffectsTestTags.bandOn(0, 3), EffectsTestTags.chip(0, "lowCut"),
            EffectsTestTags.cardHeader(1), EffectsTestTags.cardOn(1), EffectsTestTags.cardMenu(1), EffectsTestTags.ADD,
        )
        for (tag in targets) onNodeWithTag(tag).assertWidthIsAtLeast(44.dp).assertHeightIsAtLeast(44.dp)
        shown.value = open(RackFixtures.effect(0, EffectType.Delay))
        waitForIdle()
        for (tag in listOf(EffectsTestTags.chip(0, "sync"), EffectsTestTags.chip(0, "pingPong"), EffectsTestTags.handle(0, "time"), EffectsTestTags.handle(0, "feedback"))) {
            onNodeWithTag(tag).assertWidthIsAtLeast(44.dp).assertHeightIsAtLeast(44.dp)
        }
    }

    /** Spec FR-064 (011 FR-014): one wheel notch over a knob or over a handle is one step of it, closed as a run of steps, and the screen does not scroll. */
    @Test
    fun theWheelOverAKnobOrAHandleIsOneStepAndDoesNotScrollTheScreen() = runComposeUiTest {
        setSection(open(RackFixtures.effect(0, EffectType.Compressor)))
        fun compressor() = recorder.adjusted.last().second as CompressorSettings
        onNodeWithTag(EffectsTestTags.knob(0, "threshold")).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        assertNear(-17.5f, compressor().thresholdDb, "one notch away from the user on the Threshold knob")
        onNodeWithTag(EffectsTestTags.knob(0, "threshold")).performMouseInput { scroll(1f) }
        assertNear(-18.5f, compressor().thresholdDb, "one notch towards the user")
        // Threshold's handle moves sideways only: the notch is a step along that way. Ratio's moves up and down.
        onNodeWithTag(EffectsTestTags.handle(0, CompressorPlot.THRESHOLD)).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        assertNear(-17.5f, compressor().thresholdDb, "one notch on the Threshold handle")
        onNodeWithTag(EffectsTestTags.handle(0, CompressorPlot.RATIO)).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        // The curve's right end rises as the ratio falls.
        assertNear(CompressorSettings.Ratio.step(4f, -1), compressor().ratio, "one notch on the Ratio handle")
        waitForIdle()
        assertEquals(4, count("adjust(e0)"), "a notch is one step: ${recorder.calls}")
        assertEquals(4, count("stepSettled"), "every notch ends with the rack's step settle: ${recorder.calls}")
        assertEquals(0, count("settled"))
        assertEquals(0, scroll.value, "the wheel over a control scrolled the screen")
        // Beside the controls the wheel is the screen's.
        onNodeWithTag(EffectsTestTags.SECTION).performMouseInput {
            moveTo(Offset(4f, center.y))
            scroll(3f)
        }
        waitForIdle()
        assertTrue(scroll.value > 0, "the wheel beside the controls did not scroll the screen")
        assertEquals(4, count("adjust(e0)"), "the wheel beside the controls changed a setting")
    }

    /** Spec FR-027: the wheel over an equaliser's node sets its band's width, a twelfth of the travel a notch, and a cut's slope; never the node's own place. */
    @Test
    fun theWheelOverAnEqualisersNodeIsItsBandsWidth() = runComposeUiTest {
        val settings = EqSettings.Default.withBand(0) { it.copy(type = EqBandType.LowCut) }
        setSection(open(RackFixtures.effect(0, EffectType.ParametricEq, settings = settings, selectedBand = 0)))
        val width = EqSettings.width(2)
        val before = settings.bands[2]
        onNodeWithTag(EffectsTestTags.handle(0, EqPlot.nodeId(2))).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        waitForIdle()
        val after = (recorder.adjusted.single().second as EqSettings).bands[2]
        assertNear(width.travelOf(before.width) + 1f / 12f, width.travelOf(after.width), "a twelfth of the width's travel", tolerance = 0.002f)
        assertEquals(before.copy(width = after.width), after, "the notch moved the node")
        assertEquals(listOf("adjust(e0)", "stepSettled", "selectBand(e0,2)"), recorder.calls, "the notch is one step of the width, and the band becomes the selected one")
        // A cut has a slope where the others have a width: a notch is its other value, an undo step by itself.
        recorder.calls.clear()
        onNodeWithTag(EffectsTestTags.handle(0, EqPlot.nodeId(0))).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        waitForIdle()
        assertEquals(EqSlope.Db24, (recorder.chosen.single().second as EqSettings).bands[0].slope)
        assertEquals(listOf("choose(e0)"), recorder.calls)
        assertEquals(0, scroll.value, "the wheel over a node scrolled the screen")
    }

    /**
     * Spec FR-064 (011 FR-012): a secondary click anywhere on a card, its controls included, opens that card's menu at
     * the pointer and does nothing else: no knob is held, no node selected, no card toggled. (On Android a secondary
     * press is a first down for a gesture detector as a primary one is, which is why the knob, its field and the handle
     * step aside for it themselves.)
     *
     * "At the pointer" is a corner of the list at the pointer, whichever way the window leaves it room to open, inside
     * where a list may lie in the window; a pointer nearer the window's edge than that has the list resting against the
     * limit (`assertMenuAtPointer`). Which way that is depends on the target: a phone's window is narrower than the
     * card's switch and the list together. `EffectsNarrowWindowTest` makes every target that phone.
     */
    @Test
    fun aSecondaryClickAnywhereOnACardOpensItsMenuAtThePointerAndDoesNothingElse() = runComposeUiTest {
        setSection(open(RackFixtures.effect(0, EffectType.Reverb, open = false), RackFixtures.effect(1, EffectType.ParametricEq, selectedBand = 0)))
        val remove = EffectsTestTags.menuEntry(1, EffectsTestTags.ENTRY_REMOVE)
        val limits = probe.measure(this, WINDOW)
        for (place in listOf(
            EffectsTestTags.knob(1, "frequency"), EffectsTestTags.handle(1, EqPlot.nodeId(2)), EffectsTestTags.plot(1),
            EffectsTestTags.cardHeader(1), EffectsTestTags.cardOn(1), EffectsTestTags.band(1, 3), EffectsTestTags.chip(1, "notch"),
        )) {
            onNodeWithTag(remove).assertDoesNotExist()
            // The pointer goes to the middle of what the screen shows of the place.
            val target = onNodeWithTag(place).performScrollTo().fetchSemanticsNode()
            val click = target.positionOnScreen - target.positionInRoot + target.boundsInRoot.center
            onNodeWithTag(place).performMouseInput { rightClick() }
            waitForIdle()
            // The second card's menu, not the first's, with a corner at the pointer. The list shares its tag with its button.
            onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_REMOVE)).assertDoesNotExist()
            val list = onAllNodesWithTag(EffectsTestTags.cardMenu(1)).fetchSemanticsNodes().maxBy { it.size.height }.onScreen()
            assertMenuAtPointer(list, click, limits, px(MENU_TOLERANCE), "after a secondary click on $place")
            assertEquals(emptyList(), recorder.calls, "the secondary click on $place did something besides opening the menu")
            // "Move up" closes the menu; the second card may move.
            onNodeWithTag(EffectsTestTags.menuEntry(1, EffectsTestTags.ENTRY_MOVE_UP)).performClick()
            waitForIdle()
            assertEquals(listOf("move(e1,Up)"), recorder.calls)
            recorder.calls.clear()
        }
    }

    /** Spec FR-046: under a hovering pointer each plot reads the values at the pointer; over a handle the handle names itself instead; nothing once the pointer leaves. */
    @Test
    fun underAHoveringPointerEachPlotReadsTheValuesAtThePointer() = runComposeUiTest {
        setSection(open(RackFixtures.effect(0, EffectType.Distortion)))
        // A place of each plot's unit square clear of its handles, and what its values are made of.
        val places = listOf(
            Triple(EffectType.Distortion, Offset(0.25f, 0.75f), Regex("In −?\\d+ % · Out −?\\d+ %")),
            Triple(EffectType.ParametricEq, Offset(0.5f, 0.9f), Regex("[\\d.]+ k?Hz · [+−][\\d.]+dB")),
            Triple(EffectType.Compressor, Offset(0.2f, 0.85f), Regex("In [+−][\\d.]+dB · Out [+−][\\d.]+dB")),
            Triple(EffectType.Reverb, Offset(0.6f, 0.6f), Regex("[\\d.]+ m?s · \\d+ %")),
            Triple(EffectType.Delay, Offset(0.9f, 0.9f), Regex("[\\d.]+ beats? · \\d+ %")),
        )
        val plot = EffectsTestTags.plot(0)
        val hover = "$plot.hover"
        val spacing = TembraSpacing()
        for ((type, unit, shape) in places) {
            shown.value = open(RackFixtures.effect(0, type))
            waitForIdle()
            onNodeWithTag(hover).assertDoesNotExist()
            val size = onNodeWithTag(plot).fetchSemanticsNode().size
            // The unit square lies inside the box as the plot places it; a compressor's ends before its meter.
            val meter = if (type == EffectType.Compressor) PlotDefaults.MeterWidth else 0.dp
            val square = PlotTransform().apply {
                set(size.width.toFloat(), size.height.toFloat(), px(spacing.lg), px(spacing.md), px(spacing.lg + meter), px(spacing.lg))
            }
            val at = Offset(square.pixelX(unit.x), square.pixelY(unit.y))
            onNodeWithTag(plot).performMouseInput { moveTo(at) }
            waitForIdle()
            val expected = shown.value.effects[0].settings.hoverReadout(square.unitX(at.x), square.unitY(at.y))
            assertTrue(shape.matches(expected), "what the ${type.wire} plot reads at $unit, \"$expected\", is not its two values")
            onNodeWithTag(hover).assertTextEquals(expected)
            // Elsewhere in the square it reads that place.
            val other = Offset(square.pixelX(unit.x * 0.8f), square.pixelY(unit.y * 0.9f))
            onNodeWithTag(plot).performMouseInput { moveTo(other) }
            waitForIdle()
            onNodeWithTag(hover).assertTextEquals(shown.value.effects[0].settings.hoverReadout(square.unitX(other.x), square.unitY(other.y)))
            onNodeWithTag(HOST).performMouseInput { leave() }
            waitForIdle()
            onNodeWithTag(hover).assertDoesNotExist()
        }
        // Over a handle the plot reads nothing: the handle names itself.
        onNodeWithTag(EffectsTestTags.handle(0, "feedback")).performMouseInput { moveTo(center) }
        waitForIdle()
        onNodeWithTag(hover).assertDoesNotExist()
        onNodeWithText("Track 1, Delay, Feedback").assertExists()
    }

    /** A drag of the distortion's Drive knob after the plot's values were read: the pointer that presses reads nothing. */
    @Test
    fun aPressedPointerReadsNothing() = runComposeUiTest {
        setSection(open(RackFixtures.effect(0, EffectType.Distortion, settings = DistortionSettings(drive = 0.5f))))
        val plot = EffectsTestTags.plot(0)
        onNodeWithTag(plot).performMouseInput { moveTo(Offset(width * 0.3f, height * 0.4f)) }
        waitForIdle()
        onNodeWithTag("$plot.hover").assertExists()
        onNodeWithTag(plot).performMouseInput { press() }
        waitForIdle()
        onNodeWithTag("$plot.hover").assertDoesNotExist()
        onNodeWithTag(plot).performMouseInput { release() }
        assertEquals(emptyList(), recorder.calls, "a click on the empty part of a plot changed something")
    }

    private fun ComposeUiTest.px(value: Dp): Float = with(density) { value.toPx() }

    private fun assertNear(expected: Float, actual: Float, what: String, tolerance: Float = 0.01f) {
        assertTrue(abs(expected - actual) <= tolerance, "$what: $actual is not $expected")
    }

    private companion object {
        const val HOST = "test.host"
        const val WINDOW = "test.window"

        /** Where the pointer rests off every control, from the host's corner in pixels, and how far before it the event before the last lands. */
        const val AWAY_PX = 2f
        const val AWAY_STEP_PX = 4f

        /** A 360 dp window less the settings form's 16 dp margins. */
        val SECTION_WIDTH = 328.dp
        val VIEWPORT = 640.dp
        val PHONE = RackLayout.from(360.dp, 800.dp)

        /** A corner of a menu's list at the pointer: the offset is rounded to whole pixels on its way. */
        val MENU_TOLERANCE = 2.dp

        /** Long enough for a hover to reach the composition and a tooltip to be placed, the clock frozen. */
        const val SETTLE_MILLIS = 500L

        /** A pixel whose colour moved by more than this has changed; fewer changed pixels than [MIN_CHANGED] is no hover state. */
        const val CHANGED = 0.02f
        const val MIN_CHANGED = 20
    }
}
