package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.StepAddress
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import kotlinx.collections.immutable.toImmutableList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The step field's haptic (feature 014, T049; spec FR-042; contracts/pads-ui.md §6.3), read through a recording
 * `HapticFeedback`: one `SegmentFrequentTick` for each step a touch changes, and none for a mouse, for an action
 * without a pointer or for a hit that sounds.
 */
@OptIn(ExperimentalTestApi::class)
class PadsHapticsTest {

    private val ticks = mutableListOf<HapticFeedbackType>()
    private val recorder = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            ticks += hapticFeedbackType
        }
    }
    private var pattern by mutableStateOf(Pattern.empty())
    private var seconds = 0.0
    private val telemetry = PadsFixtures.playingAt { seconds }

    private fun set(sound: DrumSound, step: Int, level: HitLevel?) {
        val address = StepAddress(sound, 0, step)
        pattern = if (level != null) pattern.with(address, level) else pattern.without(address)
    }

    private val callbacks = PadsCallbacks(
        onStepTap = { sound, step -> set(sound, step, if (pattern[StepAddress(sound, 0, step)] == null) HitLevel.Normal else null) },
        onPaint = { sound, step, level, _ -> set(sound, step, level) },
    )

    private fun ComposeUiTest.setField(playing: Boolean = false) {
        if (playing) mainClock.autoAdvance = false // the frame tick is an animation that never ends
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                    val rows = remember { PadsFixtures.sounds().filter { it.sound == DrumSound.Kick }.toImmutableList() }
                    Box(Modifier.fillMaxSize()) {
                        StepField(
                            steps = BarSteps.of(pattern, 0, PadsFixtures.grid),
                            rows = rows,
                            grid = PadsFixtures.grid,
                            columns = 4,
                            bar = 0,
                            bars = 1,
                            timing = PadsFixtures.timing(pattern),
                            playing = playing,
                            telemetry = telemetry,
                            callbacks = callbacks,
                            modifier = Modifier.size(320.dp, 220.dp),
                        )
                    }
                }
            }
        }
    }

    private fun kick(step: Int) = PadsTestTags.step(DrumSound.Kick, step)

    @Test
    fun aTouchedStepTicksOnceWhetherItGainsOrLosesItsHit() = runComposeUiTest {
        setField()
        onNodeWithTag(kick(3)).performTouchInput { click() }
        assertEquals(listOf(HapticFeedbackType.SegmentFrequentTick), ticks)
        onNodeWithTag(kick(3)).performTouchInput { click() }
        assertEquals(listOf(HapticFeedbackType.SegmentFrequentTick, HapticFeedbackType.SegmentFrequentTick), ticks)
    }

    @Test
    fun aPaintTicksOnceForEachStepItChanges() = runComposeUiTest {
        pattern = PadsFixtures.pattern(2)
        setField()
        val centres = (0..3).map { stepCentre(it) }
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput {
            down(centres[0])
            for (step in 1..3) moveTo(centres[step])
            up()
        }
        // Steps 1, 2 and 4 gained a hit; the third held one already and is passed over.
        assertEquals(List(3) { HapticFeedbackType.SegmentFrequentTick }, ticks)
    }

    @Test
    fun aMouseNeverTicks() = runComposeUiTest {
        setField()
        val centres = (0..2).map { stepCentre(it) }
        val clicked = stepCentre(12)
        onNodeWithTag(PadsTestTags.STEPS).performMouseInput {
            moveTo(centres[0])
            press()
            moveTo(centres[1])
            moveTo(centres[2])
            release()
            moveTo(clicked)
            press()
            release()
        }
        assertEquals(setOf(0, 1, 2, 12), pattern.hits.keys.map { it.step }.toSet(), "the mouse changed the steps")
        assertTrue(ticks.isEmpty(), "a mouse ticked: $ticks")
    }

    @Test
    fun anActionWithoutAPointerNeverTicks() = runComposeUiTest {
        setField()
        onNodeWithTag(kick(6)).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(setOf(6), pattern.hits.keys.map { it.step }.toSet())
        assertTrue(ticks.isEmpty(), "an action without a pointer ticked: $ticks")
    }

    @Test
    fun aSoundingHitNeverTicks() = runComposeUiTest {
        pattern = PadsFixtures.pattern(0, 4, 8, 12)
        setField(playing = true)
        mainClock.autoAdvance = false
        repeat(64) { frame ->
            seconds = frame * PadsFixtures.STEP_SECONDS / 4
            mainClock.advanceTimeByFrame()
        }
        assertTrue(telemetry.reads > 0, "the field never read the transport")
        assertTrue(ticks.isEmpty(), "playback ticked: $ticks")
    }
}
