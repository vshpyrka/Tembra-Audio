package audio.tembra.ui.mixer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import audio.tembra.engine.MixSnapshot
import audio.tembra.ui.designsystem.FaderDefaults
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.effects.EffectsTestTags
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.transport.TransportCopy
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The master strip (feature 012, spec FR-011, FR-012; contracts/mixer-ui.md "MasterStrip"; T076): the "Master" label,
 * the percent fader (0 … 100 in steps of 1, Page 10, home 80) under `mixer.master.fader` with the "80 percent" state and
 * the "80%" readout, the summed meter and its latch, and no knob or toggles.
 */
@OptIn(ExperimentalTestApi::class)
class MasterStripTest {

    private val calls = mutableListOf<String>()
    private val master = mutableStateOf(MasterUi(80))
    private val callbacks = TimelineCallbacks.None.copy(
        onMasterVolume = { percent ->
            calls += "master($percent)"
            master.value = MasterUi(percent)
        },
        onMasterSettled = { calls += "settled" },
        onResetMasterClip = { calls += "resetMaster" },
        onMasterEffects = { calls += "masterEffects" },
    )

    private fun ComposeUiTest.setStrip(capture: @Composable () -> Unit = {}) {
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = true)) {
                    capture()
                    val feed = MeterFeed(levels = MixSnapshot(), tick = rememberFrameTick(active = true), mirror = remember { MixerLevelMirror() }, inputTelemetry = InputTelemetry { _, _ -> })
                    Box(Modifier.height(400.dp)) {
                        MasterStrip(master = master.value, callbacks = callbacks, feed = feed)
                    }
                }
            }
        }
    }

    @Test
    fun theFrameHasTheLabelTheFaderTheMeterAndThePercentageAndNothingElse() = runComposeUiTest {
        setStrip()
        onNodeWithTag(MixerTestTags.MASTER).assertExists()
        onNodeWithText(MixerCopy.master).assertExists()
        val fader = onNodeWithTag(MixerTestTags.MASTER_FADER)
            .assertContentDescriptionEquals(MixerCopy.masterVolume)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, TransportCopy.masterVolumeState(80)))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(80f, 0f..100f, 0)))
            .getUnclippedBoundsInRoot()
        assertTrue(fader.height >= FaderDefaults.MinThrow, "the master fader's throw is ${fader.height}")
        val meter = onNodeWithTag(MixerTestTags.MASTER_METER).assertContentDescriptionEquals(MixerCopy.level).getUnclippedBoundsInRoot()
        assertTrue(meter.left >= fader.right, "the meter $meter is not beside the fader $fader")
        onNodeWithTag(MixerTestTags.MASTER_CLIP).assertContentDescriptionEquals(MixerCopy.clipIndicator).assertHasNoClickAction()
        onNodeWithText(TransportCopy.masterVolumePercent(80)).assertExists()
        // Feature 013 (spec FR-059): the row the track strips give to Solo and Mute holds the door to the master's rack,
        // and still no toggle and no knob.
        onNodeWithTag("mixer.master.fx").assertExists()
        onNodeWithContentDescription(MixerCopy.solo).assertDoesNotExist()
        onNodeWithContentDescription(MixerCopy.mute).assertDoesNotExist()
        onNodeWithContentDescription(MixerCopy.panDescription(MixerCopy.master)).assertDoesNotExist()
    }

    /**
     * Feature 013 (spec FR-059, FR-064; T106): the "FX" button stands in the 36 dp row between the label and the fader,
     * named "Master effects", with a touch target of at least 44 dp as the strips' Solo and Mute have, and reports the
     * door; the fader keeps its throw in the 400 dp box.
     */
    @Test
    fun theFxButtonStandsInTheTogglesRowAndOpensTheMastersEffects() = runComposeUiTest {
        setStrip()
        val label = onNodeWithText(MixerCopy.master).getUnclippedBoundsInRoot()
        val fader = onNodeWithTag(MixerTestTags.MASTER_FADER).getUnclippedBoundsInRoot()
        val button = onNodeWithTag(EffectsTestTags.MASTER_FX)
            .assertContentDescriptionEquals("Master effects")
            .assertHasClickAction()
            .assertTextEquals("FX")
            .getUnclippedBoundsInRoot()
        assertTrue(abs((button.height - 36.dp).value) <= 0.5f, "the button is ${button.height} tall")
        assertTrue(button.top >= label.bottom && button.bottom <= fader.top, "the button $button is not between the label $label and the fader $fader")
        assertTrue(fader.height >= FaderDefaults.MinThrow, "the master fader's throw is ${fader.height}")
        val touch = onNodeWithTag(EffectsTestTags.MASTER_FX).fetchSemanticsNode().touchBoundsInRoot
        val least = 44 * density.density - 0.5f
        assertTrue(touch.width >= least && touch.height >= least, "the touch target is ${touch.width} × ${touch.height} px, under 44 dp")
        onNodeWithTag(EffectsTestTags.MASTER_FX).performClick()
        assertEquals(listOf("masterEffects"), calls)
    }

    /** Spec FR-059 (T106): the button shows how many effects the master's rack holds, and is lit while one of them sounds. */
    @Test
    fun theFxButtonShowsTheCountAndIsLitWhileAnEffectSounds() = runComposeUiTest {
        var lavender = Color.Unspecified
        setStrip(capture = { lavender = TembraTheme.colors.primary })
        val dark = onNodeWithTag(EffectsTestTags.MASTER_FX).captureToImage().toPixelMap().let { it[2, it.height / 2] }
        master.value = MasterUi(percent = 80, effects = 2, effectsSounding = false)
        waitForIdle()
        onNodeWithTag(EffectsTestTags.MASTER_FX).assertTextEquals("FX", "2")
        val unlit = onNodeWithTag(EffectsTestTags.MASTER_FX).captureToImage().toPixelMap().let { it[2, it.height / 2] }
        assertTrue(abs(unlit.red - dark.red) < 0.05f && abs(unlit.blue - dark.blue) < 0.05f, "a rack whose effects are all off lit the button: $unlit")
        master.value = MasterUi(percent = 80, effects = 2, effectsSounding = true)
        waitForIdle()
        val lit = onNodeWithTag(EffectsTestTags.MASTER_FX).captureToImage().toPixelMap().let { it[2, it.height / 2] }
        assertTrue(abs(lit.red - lavender.red) < 0.1f && abs(lit.green - lavender.green) < 0.1f && abs(lit.blue - lavender.blue) < 0.1f, "the lit fill $lit is not the lavender $lavender")
        val fader = onNodeWithTag(MixerTestTags.MASTER_FADER).getUnclippedBoundsInRoot()
        assertTrue(fader.height >= FaderDefaults.MinThrow, "the master fader's throw is ${fader.height} with the count shown")
    }

    @Test
    fun theFaderStepsOnePercentPagesTenAndReturnsHomeAtEighty() = runComposeUiTest {
        setStrip()
        onNodeWithTag(MixerTestTags.MASTER_FADER).requestFocus()
        onNodeWithTag(MixerTestTags.MASTER_FADER).performKeyInput { pressKey(Key.DirectionUp) }
        onNodeWithTag(MixerTestTags.MASTER_FADER).performKeyInput { pressKey(Key.PageUp) }
        onNodeWithTag(MixerTestTags.MASTER_FADER).performKeyInput { pressKey(Key.PageUp) }
        onNodeWithTag(MixerTestTags.MASTER_FADER).performKeyInput { pressKey(Key.PageDown) }
        onNodeWithTag(MixerTestTags.MASTER_FADER).performKeyInput { pressKey(Key.MoveHome) }
        assertEquals(listOf("master(81)", "settled", "master(91)", "settled", "master(100)", "settled", "master(90)", "settled", "master(80)", "settled"), calls)
        onNodeWithText(TransportCopy.masterVolumePercent(80)).assertExists()
    }

    @Test
    fun aDragReachesTheCallbackWhileItLastsAndSettlesOnce() = runComposeUiTest {
        setStrip()
        onNodeWithTag(MixerTestTags.MASTER_FADER).performTouchInput { swipeUp() }
        waitForIdle()
        assertTrue(calls.count { it.startsWith("master(") } >= 1, "the drag reported no value: $calls")
        assertEquals(1, calls.count { it == "settled" }, "one gesture settles once: $calls")
        assertEquals("settled", calls.last())
        assertTrue(master.value.percent > 80, "an upward drag raised the master: ${master.value}")
    }
}
