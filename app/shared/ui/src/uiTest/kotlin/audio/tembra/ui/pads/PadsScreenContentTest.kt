package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.transport.TransportCallbacks
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The sequencer as plain content at a phone's size, 360 × 740 dp (feature 014, T050; contracts/pads-ui.md §2, §4, §5;
 * spec FR-029, FR-032): the toolbar, the eight sound pads with the selected one marked, the overview, the selected
 * sound's sixteen steps in four lines of four, and Timeline's transport bar without Record; and every tag this story
 * builds. The content is pinned to the window's top left at its own size, so no device's window changes it.
 */
@OptIn(ExperimentalTestApi::class)
class PadsScreenContentTest {

    private var state by mutableStateOf<PadsUiState>(PadsFixtures.sequencer(PadsFixtures.pattern(0, 4, 8, 12)))
    private val asked = mutableListOf<String>()
    private val callbacks = PadsCallbacks(
        onSoundPress = { asked += "press ${it.wireName}" },
        onUndo = { asked += "undo" },
        onRedo = { asked += "redo" },
        onTempo = { asked += "tempo" },
        onStepTap = { sound, step -> asked += "tap ${sound.wireName} $step" },
    )
    private var plays = 0

    private fun ComposeUiTest.setScreen() {
        setContent {
            TembraTheme {
                Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)) {
                    PadsScreenContent(
                        state = state,
                        callbacks = callbacks,
                        transportCallbacks = TransportCallbacks.None.copy(onPlayPause = { plays++ }),
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        windowWidth = WindowWidth.Compact,
                        shortWindow = false,
                        modifier = Modifier.size(360.dp, 740.dp),
                    )
                }
            }
        }
    }

    @Test
    fun theToolbarNamesThePatternAndCarriesUndoRedoAndTheTempo() = runComposeUiTest {
        setScreen()
        onNodeWithTag(PadsTestTags.TOOLBAR).assertExists()
        onNodeWithTag(PadsTestTags.PICKER).assertContentDescriptionEquals("Pattern: Pattern 1")
        onNodeWithTag(PadsTestTags.UNDO).assertContentDescriptionEquals("Undo").assertIsNotEnabled()
        onNodeWithTag(PadsTestTags.REDO).assertContentDescriptionEquals("Redo").assertIsNotEnabled()
        onNodeWithTag(PadsTestTags.OVERFLOW).assertExists()
        // The pill at the toolbar's start, the actions at its end, whatever room lies between.
        val toolbar = boundsOf(PadsTestTags.TOOLBAR)
        val margin = with(density) { 8.dp.toPx() }
        assertTrue(boundsOf(PadsTestTags.PICKER).left - toolbar.left <= margin, "the pattern pill does not stand at the toolbar's start")
        assertTrue(toolbar.right - boundsOf(PadsTestTags.OVERFLOW).right <= margin, "the actions do not stand at the toolbar's end")
        onNodeWithTag(PadsTestTags.TEMPO).assertIsEnabled().performClick()
        state = PadsFixtures.sequencer(canUndo = true, canRedo = true, trackName = "Drums 2")
        onNodeWithTag(PadsTestTags.PICKER).assertContentDescriptionEquals("Pattern: Drums 2 · Pattern 1")
        onNodeWithTag(PadsTestTags.UNDO).assertIsEnabled().performClick()
        onNodeWithTag(PadsTestTags.REDO).assertIsEnabled().performClick()
        assertEquals(listOf("tempo", "undo", "redo"), asked)
    }

    @Test
    fun whileATakeRunsTheTempoCannotBeOpened() = runComposeUiTest {
        state = PadsFixtures.sequencer(editable = false)
        setScreen()
        onNodeWithTag(PadsTestTags.TEMPO).assertIsNotEnabled()
    }

    @Test
    fun theEightSoundPadsLieInTwoLinesOfFourWithTheSelectedOneMarked() = runComposeUiTest {
        state = PadsFixtures.sequencer(selected = DrumSound.Snare, muted = setOf(DrumSound.Clap))
        setScreen()
        onNodeWithTag(PadsTestTags.SOUNDS).assertExists()
        val names = listOf("Kick", "Snare", "Clap, muted", "Closed Hat", "Open Hat", "Low Tom", "High Tom", "Crash")
        for (sound in DrumSound.entries) {
            val pad = onNodeWithTag(PadsTestTags.sound(sound)).assertContentDescriptionEquals(names[sound.ordinal]).assertWidthIsAtLeast(44.dp).assertHeightIsAtLeast(44.dp)
            if (sound == DrumSound.Snare) pad.assertIsSelected() else pad.assertIsNotSelected()
        }
        val pads = DrumSound.entries.map { boundsOf(PadsTestTags.sound(it)) }
        for (index in pads.indices) {
            assertTrue(abs(pads[index].top - pads[index - index % 4].top) < 1f, "pad ${index + 1} is not on its line")
            assertTrue(abs(pads[index].left - pads[index % 4].left) < 1f, "pad ${index + 1} is not in its column")
        }
        assertTrue(pads[4].top >= pads[0].bottom, "the second line of pads overlaps the first")
        onNodeWithTag(PadsTestTags.SOUND_NAME).assertTextEquals("Snare")
        onNodeWithTag(PadsTestTags.sound(DrumSound.OpenHat)).performTouchInput { down(center) }
        assertEquals(listOf("press openHat"), asked, "a pad plays at the press")
        onNodeWithTag(PadsTestTags.sound(DrumSound.OpenHat)).performTouchInput { up() }
    }

    @Test
    fun theSelectedSoundsSixteenStepsLieInFourLinesOfFourUnderTheOverview() = runComposeUiTest {
        setScreen()
        onNodeWithTag(PadsTestTags.OVERVIEW).assertContentDescriptionEquals("Overview of bar 1")
        onNodeWithTag(PadsTestTags.STEPS).assertExists()
        val steps = (0 until 16).map { step ->
            onNodeWithTag(PadsTestTags.step(DrumSound.Kick, step)).assertExists().assertWidthIsAtLeast(44.dp).assertHeightIsAtLeast(44.dp)
            boundsOf(PadsTestTags.step(DrumSound.Kick, step))
        }
        for (index in steps.indices) {
            assertTrue(abs(steps[index].top - steps[index - index % 4].top) < 1f, "step ${index + 1} is not on its beat's line")
            assertTrue(abs(steps[index].left - steps[index % 4].left) < 1f, "step ${index + 1} is not in its column")
        }
        for (line in 1 until 4) assertTrue(steps[line * 4].top >= steps[(line - 1) * 4].bottom, "line ${line + 1} overlaps the line above")
        val overview = boundsOf(PadsTestTags.OVERVIEW)
        val pads = boundsOf(PadsTestTags.SOUNDS)
        val field = boundsOf(PadsTestTags.STEPS)
        assertTrue(pads.bottom <= overview.top && overview.bottom <= field.top, "pads, overview and steps are not in that order from the top")
        // Only the selected sound has steps in this form.
        onNodeWithTag(PadsTestTags.step(DrumSound.Snare, 0)).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.step(DrumSound.Kick, 6)).performClick()
        assertEquals(listOf("tap kick 6"), asked)
    }

    @Test
    fun theTransportBarLiesUnderTheSequencerWithoutRecord() = runComposeUiTest {
        setScreen()
        onNodeWithTag(PadsTestTags.ROOT).assertExists()
        val play = boundsOf(PerfAnchors.TRANSPORT_PLAY)
        assertTrue(play.top >= boundsOf(PadsTestTags.STEPS).bottom, "the transport bar is not under the steps")
        onNodeWithTag(PerfAnchors.TRANSPORT_RECORD).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).performClick()
        assertEquals(1, plays)
    }
}
