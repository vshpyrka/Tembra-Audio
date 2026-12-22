package audio.tembra.ui.pads

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.Pattern
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.transport.TransportCallbacks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pads under reduce motion (feature 014, US8; contracts/pads-ui.md §5, §6; spec FR-068): the sounding step is still
 * outlined, but no hit and no pad pulses while its sound plays, and another bar or another form comes at once instead of
 * crossing the one that leaves. Each case first shows the motion that reduce motion takes away, so a probe that saw
 * nothing cannot pass for one that saw it gone.
 */
@OptIn(ExperimentalTestApi::class)
class PadsReduceMotionTest {

    private var reduce by mutableStateOf(false)
    private var state by mutableStateOf(PadsFixtures.sequencer())
    private var size by mutableStateOf(Narrow)
    private var colors: StepColors? = null
    private var dp = 1f
    private var seconds = 0.0

    private fun ComposeUiTest.setPads(sequencer: PadsUiState.Sequencer, at: DpSize, telemetry: TransportTelemetry) {
        // The frame tick of a playing screen is an animation that never ends: the clock is moved by hand.
        mainClock.autoAdvance = false
        state = sequencer
        size = at
        setContent {
            TembraTheme {
                colors = StepColors.of(TembraTheme.daw, TembraTheme.colors)
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = reduce)) {
                    PadsHost(size, onDensity = { dp = it }) {
                        PadsScreenContent(
                            state = state,
                            callbacks = PadsCallbacks(),
                            transportCallbacks = TransportCallbacks.None,
                            telemetry = telemetry,
                            windowWidth = if (size.width >= 840.dp) WindowWidth.Expanded else WindowWidth.Compact,
                            shortWindow = false,
                        )
                    }
                }
            }
        }
        frames()
    }

    private fun ComposeUiTest.frames(count: Int = 6) = repeat(count) { mainClock.advanceTimeByFrame() }

    private fun ComposeUiTest.count(tag: String): Int = onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    /** The colour of a hit's fill: low in its step, where a Normal hit fills it and no outline or number is drawn. */
    private fun ComposeUiTest.hitIn(image: ImageBitmap, step: Int): Color = colorIn(image, PadsTestTags.step(DrumSound.Kick, step), fx = 0.5f, fy = 0.85f)

    /** A pad's own colour: inside its left edge, half way down, clear of its glyph and its name. */
    private fun ComposeUiTest.padIn(image: ImageBitmap, sound: DrumSound): Color = colorIn(image, PadsTestTags.sound(sound), fx = 0.08f, fy = 0.5f)

    @Test
    fun theSoundingStepIsStillOutlinedButNoHitPulses() = runComposeUiTest {
        // Step 4 has just begun to sound: its hit is at the height of its pulse, every frame.
        seconds = 4 * PadsFixtures.STEP_SECONDS + 0.004
        setPads(PadsFixtures.sequencer(PadsFixtures.pattern(0, 4), playing = true), Narrow, PadsFixtures.playingAt { seconds })
        val sounding = checkNotNull(colors).sounding
        for (reduced in listOf(false, true)) {
            reduce = reduced
            frames()
            val image = onRoot().captureToImage()
            assertTrue(outlinedIn(image, PadsTestTags.step(DrumSound.Kick, 4), sounding, dp), "reduce motion $reduced: the sounding step is not outlined")
            val apart = hitIn(image, 4).distanceTo(hitIn(image, 0))
            if (reduced) {
                assertTrue(apart < 0.03f, "under reduce motion the sounding hit pulses: $apart from a hit at rest")
            } else {
                assertTrue(apart > 0.05f, "the sounding hit does not pulse without reduce motion either ($apart): the probe sees nothing")
            }
        }
    }

    @Test
    fun noPadPulsesWhileItsSoundPlays() = runComposeUiTest {
        seconds = 4 * PadsFixtures.STEP_SECONDS + 0.004
        val snareOnFour = PadsFixtures.pattern(4, sound = DrumSound.Snare)
        setPads(PadsFixtures.sequencer(snareOnFour, playing = true), Narrow, PadsFixtures.playingAt { seconds })
        for (reduced in listOf(false, true)) {
            reduce = reduced
            frames()
            val image = onRoot().captureToImage()
            // The Snare sounds; the Clap, neither selected nor sounding, is a pad at rest.
            val apart = padIn(image, DrumSound.Snare).distanceTo(padIn(image, DrumSound.Clap))
            if (reduced) {
                assertTrue(apart < 0.03f, "under reduce motion the Snare's pad pulses: $apart from a pad at rest")
            } else {
                assertTrue(apart > 0.05f, "the Snare's pad does not pulse without reduce motion either ($apart): the probe sees nothing")
            }
        }
    }

    @Test
    fun anotherBarComesAtOnce() = runComposeUiTest {
        val twoBars = PadsFixtures.pattern(0, bars = 2)
        setPads(PadsFixtures.sequencer(twoBars), Narrow, ScriptedTransportTelemetry.stopped(0.0))
        for ((reduced, bar) in listOf(false to 1, true to 0)) {
            reduce = reduced
            frames()
            state = state.copy(barOnShow = bar, steps = BarSteps.of(twoBars, bar, state.grid))
            frames(3)
            val fields = count(PadsTestTags.STEPS)
            if (reduced) {
                assertEquals(1, fields, "under reduce motion the bar that leaves is still on the screen three frames later")
            } else {
                assertEquals(2, fields, "without reduce motion the bars do not cross either: the probe sees nothing")
            }
            frames(40)
        }
    }

    @Test
    fun anotherFormComesAtOnce() = runComposeUiTest {
        setPads(PadsFixtures.sequencer(Pattern.empty()), Wide, ScriptedTransportTelemetry.stopped(0.0))
        for ((reduced, to) in listOf(false to FocusSize, true to Wide)) {
            reduce = reduced
            frames()
            size = to
            frames(3)
            val forms = count(PadsTestTags.FORM_GRID) + count(PadsTestTags.FORM_FOCUS)
            if (reduced) {
                assertEquals(1, forms, "under reduce motion the form that leaves is still on the screen three frames later")
            } else {
                assertEquals(2, forms, "without reduce motion the forms do not cross either: the probe sees nothing")
            }
            frames(40)
        }
    }

    private companion object {
        val Narrow = DpSize(360.dp, 720.dp)

        /** The grid form, and a window just under its width, as `PadsFormChangeTest` changes them. */
        val Wide = DpSize(1184.dp, 800.dp)
        val FocusSize = DpSize(1011.dp, 700.dp)
    }
}
