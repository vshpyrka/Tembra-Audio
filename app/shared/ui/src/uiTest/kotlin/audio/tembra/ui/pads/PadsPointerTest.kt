package audio.tembra.ui.pads

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.transport.TransportCallbacks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pads with a mouse alone (feature 014, US8; contracts/pads-ui.md §6.2, §8; spec FR-065, FR-069): on the screen a click
 * toggles a step, a press that moves paints at once without a finger's slop, a secondary click on a hit opens its level
 * menu, and no tick is felt; the wheel scrolls the grid's rows; every icon-only control, and M, S, Loop and Follow,
 * shows a hover state and names itself in a tooltip. The step field's own pointer rules are `StepFieldGestureTest`'s.
 */
@OptIn(ExperimentalTestApi::class)
class PadsPointerTest {

    private val calls = mutableListOf<String>()
    private val ticks = mutableListOf<HapticFeedbackType>()
    private val recorder = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            ticks += hapticFeedbackType
        }
    }

    private val callbacks = PadsCallbacks(
        onStepTap = { sound, step -> calls += "tap(${sound.name},$step)" },
        onPaintStart = { calls += "paintStart" },
        onPaint = { sound, step, level, _ -> calls += "paint(${sound.name},$step,${level?.name})" },
        onPaintEnd = { calls += "paintEnd" },
    )

    private fun ComposeUiTest.setPads(sequencer: PadsUiState.Sequencer, at: DpSize, width: WindowWidth) {
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                    PadsHost(at) {
                        PadsScreenContent(
                            state = sequencer,
                            callbacks = callbacks,
                            transportCallbacks = TransportCallbacks.None,
                            telemetry = ScriptedTransportTelemetry.stopped(0.0),
                            windowWidth = width,
                            shortWindow = false,
                        )
                    }
                }
            }
        }
        waitForIdle()
    }

    /** A step's centre inside the step field, where the field's own pointer input reads it. */
    private fun ComposeUiTest.inField(step: Int): Offset = stepCentre(step)

    @Test
    fun aClickTogglesAPressThatMovesPaintsAtOnceAndASecondaryClickOpensTheLevelMenuWithoutATick() = runComposeUiTest {
        setPads(PadsFixtures.sequencer(PadsFixtures.pattern(8)), Wide, WindowWidth.Expanded)
        onNodeWithTag(PadsTestTags.STEPS).performMouseInput {
            moveTo(inField(2))
            press()
            release()
        }
        assertEquals(listOf("tap(Kick,2)"), calls)
        calls.clear()
        // Two pixels: well inside a finger's slop, which a mouse does not wait for.
        onNodeWithTag(PadsTestTags.STEPS).performMouseInput {
            moveTo(inField(4))
            press()
            moveBy(Offset(2f, 0f))
        }
        assertEquals(listOf("paintStart", "paint(Kick,4,Normal)"), calls, "the first move paints")
        onNodeWithTag(PadsTestTags.STEPS).performMouseInput {
            moveTo(inField(5))
            release()
        }
        assertEquals(listOf("paintStart", "paint(Kick,4,Normal)", "paint(Kick,5,Normal)", "paintEnd"), calls)
        onNodeWithTag(PadsTestTags.STEPS).performMouseInput { rightClick(inField(8)) }
        waitForIdle()
        onNodeWithTag(PadsTestTags.STEP_MENU).assertExists()
        assertTrue(ticks.isEmpty(), "a mouse ticked: $ticks")
    }

    @Test
    fun theWheelScrollsTheGridsRows() = runComposeUiTest {
        // 388 dp between the toolbar and the transport bar, as `PadsGridFormTest` has it: eight rows of 44 dp need 416.
        setPads(PadsFixtures.sequencer(), DpSize(1012.dp, 500.dp), WindowWidth.Expanded)
        onNodeWithTag(PadsTestTags.FORM_GRID).assertExists()
        fun scrolled(): Float = onNodeWithTag(PadsTestTags.GRID_ROWS).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        assertEquals(0f, scrolled())
        onNodeWithTag(PadsTestTags.GRID_ROWS).performMouseInput {
            moveTo(center)
            scroll(3f)
        }
        waitForIdle()
        assertTrue(scrolled() > 0f, "the wheel did not scroll the rows")
        assertTrue(calls.isEmpty(), "the wheel changed a step: $calls")
    }

    /**
     * Each control: hovered by the mouse, its drawing changes and its tooltip says its name; the mouse then leaves it.
     * A name that is also written on the screen (Follow's word) is counted, not looked for.
     */
    private fun ComposeUiTest.assertHoverAndTooltip(tag: String, name: String) {
        val before = onNodeWithTag(tag).captureToImage().toPixelMap()
        val shown = onAllNodes(hasText(name)).fetchSemanticsNodes().size
        onNodeWithTag(tag).performMouseInput { moveTo(center) }
        waitForIdle()
        val after = onNodeWithTag(tag).captureToImage().toPixelMap()
        var changed = 0
        for (y in 0 until minOf(before.height, after.height)) {
            for (x in 0 until minOf(before.width, after.width)) if (before[x, y].distanceTo(after[x, y]) > 0.02f) changed++
        }
        assertTrue(changed > 0, "$tag shows no hover state")
        assertEquals(shown + 1, onAllNodes(hasText(name)).fetchSemanticsNodes().size, "$tag shows no tooltip \"$name\"")
        // The tooltip is a second root: the mouse leaves through the control itself.
        onNodeWithTag(tag).performMouseInput { exit() }
        waitForIdle()
        assertEquals(shown, onAllNodes(hasText(name)).fetchSemanticsNodes().size, "$tag's tooltip stays after the mouse left")
    }

    @Test
    fun everyIconOnlyControlAndMSLoopAndFollowShowAHoverStateAndATooltip() = runComposeUiTest {
        val sequencer = PadsFixtures.sequencer(PadsFixtures.pattern(0, bars = 2), canUndo = true, canRedo = true)
        setPads(sequencer.copy(placement = sequencer.placement.copy(canShorten = true)), Wide, WindowWidth.Expanded)
        val controls = listOf(
            PadsTestTags.UNDO to PadsCopy.undo,
            PadsTestTags.REDO to PadsCopy.redo,
            PadsTestTags.PLACEMENT_SHORTER to PadsCopy.shorterByOneBar,
            PadsTestTags.PLACEMENT_LONGER to PadsCopy.longerByOneBar,
            PadsTestTags.LOOP to PadsCopy.loop,
            PadsTestTags.FOLLOW to PadsCopy.follow,
            PadsTestTags.soundMute(DrumSound.Kick) to PadsCopy.mute,
            PadsTestTags.soundSolo(DrumSound.Kick) to PadsCopy.solo,
            PadsTestTags.soundMenu(DrumSound.Kick) to PadsCopy.soundMenu,
        )
        for ((tag, name) in controls) assertHoverAndTooltip(tag, name)
    }

    @Test
    fun theToolbarsOverflowShowsAHoverStateAndATooltip() = runComposeUiTest {
        // Under 600 dp the overflow holds the controls the row leaves out, so it is available.
        setPads(PadsFixtures.sequencer(), DpSize(360.dp, 720.dp), WindowWidth.Compact)
        assertHoverAndTooltip(PadsTestTags.OVERFLOW, PadsCopy.overflow)
    }

    private companion object {
        val Wide = DpSize(1184.dp, 800.dp)
    }
}
