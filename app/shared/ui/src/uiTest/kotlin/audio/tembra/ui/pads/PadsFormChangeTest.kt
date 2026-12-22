package audio.tembra.ui.pads

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.StepAddress
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.transport.TransportCallbacks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A change of form (feature 014, T075; contracts/pads-ui.md §5; spec FR-036): the width crossing the grid's line in
 * either direction, and the window becoming a short one at a grid's width, change how the sequencer is laid out and
 * nothing of what it shows: the pattern on show, the selected sound, the bar on show, the mode, a running playback
 * and an edit made just before all stay, and no intent is sent by the change itself.
 *
 * The screen plays a scripted position under a stopped clock (a frame tick never ends by itself), in the second bar
 * of a two-bar pattern with the Snare selected and the Level mode on.
 */
@OptIn(ExperimentalTestApi::class)
class PadsFormChangeTest {

    private val grid = PadsFixtures.grid
    private var pattern by mutableStateOf(Pattern.empty(bars = 2))
    private var size by mutableStateOf(DpSize(1012.dp, 700.dp))
    private var short by mutableStateOf(false)
    private var seconds = 0.0
    private val telemetry = PadsFixtures.playingAt { seconds }
    private val asked = mutableListOf<String>()
    private var plays = 0
    private var playhead = Color.Unspecified
    private var hostDensity = 1f

    private val callbacks = PadsCallbacks(
        onSoundPress = { asked += "press ${it.wireName}" },
        onStepTap = { sound, step -> asked += "tap ${sound.wireName} $step" },
        onStepLevel = { sound, step, level ->
            asked += "level ${sound.wireName} $step ${level?.name}"
            val address = StepAddress(sound, 1, step)
            pattern = if (level != null) pattern.with(address, level) else pattern.without(address)
        },
        onBar = { asked += "bar $it" },
        onMode = { asked += "mode $it" },
        onSelectPattern = { asked += "pattern" },
        onUndo = { asked += "undo" },
        onLoop = { asked += "loop $it" },
        onFollow = { asked += "follow $it" },
    )

    private fun ComposeUiTest.setScreen() {
        // Stopped before composing: the playing screen's frame tick never comes to rest.
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                playhead = TembraTheme.daw.playhead
                PadsHost(size, onDensity = { hostDensity = it }) {
                    PadsScreenContent(
                        state = PadsFixtures.sequencer(pattern, selected = DrumSound.Snare, bar = 1, playing = true).copy(mode = PadsMode.Level),
                        callbacks = callbacks,
                        transportCallbacks = TransportCallbacks.None.copy(onPlayPause = { plays++ }, onSkipToStart = { plays++ }),
                        telemetry = telemetry,
                        windowWidth = WindowWidth.fromWidth(size.width),
                        shortWindow = short,
                    )
                }
            }
        }
        frames()
    }

    /** Enough frames for a change of form to end, the position standing at step [step] of the pattern's second bar. */
    private fun ComposeUiTest.frames(step: Int = 5) {
        seconds = 2.0 + step * PadsFixtures.STEP_SECONDS + 0.03
        mainClock.advanceTimeBy(1_000)
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
    }

    private fun snare(step: Int) = PadsTestTags.step(DrumSound.Snare, step)

    /** True when the Snare's step [step] carries the sounding step's outline ([outlinedIn]), at the density the host ended with. */
    private fun ComposeUiTest.outlined(step: Int): Boolean = outlinedIn(onRoot().captureToImage(), snare(step), playhead, hostDensity)

    private fun ComposeUiTest.assertForm(gridForm: Boolean) {
        onNodeWithTag(if (gridForm) PadsTestTags.FORM_GRID else PadsTestTags.FORM_FOCUS).assertExists()
        onNodeWithTag(if (gridForm) PadsTestTags.FORM_FOCUS else PadsTestTags.FORM_GRID).assertDoesNotExist()
    }

    /** Everything the screen showed before the change, shown still. */
    private fun ComposeUiTest.assertKept(edited: Int? = null) {
        onNodeWithTag(PadsTestTags.PICKER).assertContentDescriptionEquals("Pattern: Pattern 1")
        onNodeWithTag(PadsTestTags.sound(DrumSound.Snare)).assertIsSelected()
        // The bar on show is the second: every step names it.
        onNodeWithTag(snare(0)).assertContentDescriptionEquals(PadsCopy.stepNameInBar("Snare", 2, 1, 16))
        assertTrue(outlined(5), "the sounding step is not marked: the playback did not go on (a dp is $hostDensity px here)")
        assertTrue(!outlined(4) && !outlined(6), "a step beside the sounding one is marked")
        if (edited != null) onNodeWithTag(snare(edited)).assertIsOn()
        assertEquals(0, plays, "the change of form touched the transport")
    }

    @Test
    fun theWidthCrossingTheGridsLineInEitherDirectionKeepsWhatTheScreenShows() = runComposeUiTest {
        setScreen()
        assertForm(gridForm = true)
        assertKept()
        size = DpSize(1011.dp, 700.dp)
        frames()
        assertForm(gridForm = false)
        assertKept()
        size = DpSize(1012.dp, 700.dp)
        frames()
        assertForm(gridForm = true)
        assertKept()
        assertEquals(emptyList(), asked, "a change of form sent an intent")
    }

    @Test
    fun whileTheFormsCrossEachIsStillLaidOutAsItself() = runComposeUiTest {
        setScreen()
        assertForm(gridForm = true)
        size = DpSize(1011.dp, 700.dp)
        // A few frames into the change: the grid has not gone yet and the focus form is already there.
        repeat(3) { mainClock.advanceTimeByFrame() }
        onNodeWithTag(PadsTestTags.FORM_GRID).assertExists()
        onNodeWithTag(PadsTestTags.FORM_FOCUS).assertExists()
        // The form that leaves is the grid still, with all eight rows; the one that comes shows the selected sound's
        // steps alone. Neither took the other's layout.
        assertEquals(1, onAllNodes(hasTestTag(PadsTestTags.step(DrumSound.Crash, 0))).fetchSemanticsNodes().size, "the leaving grid lost its rows, or the focus form shows a second sound")
        assertEquals(2, onAllNodes(hasTestTag(snare(0))).fetchSemanticsNodes().size, "the selected sound's steps are not in both forms")
        assertEquals(1, onAllNodes(hasTestTag(PadsTestTags.GRID_HEADER)).fetchSemanticsNodes().size)
        assertEquals(1, onAllNodes(hasTestTag(PadsTestTags.OVERVIEW)).fetchSemanticsNodes().size)
        frames()
        assertForm(gridForm = false)
        assertKept()
        assertEquals(emptyList(), asked, "a change of form sent an intent")
    }

    @Test
    fun aWindowThatBecomesShortAtAGridsWidthTakesTheFocusFormAndKeepsWhatTheScreenShows() = runComposeUiTest {
        setScreen()
        assertForm(gridForm = true)
        size = DpSize(1012.dp, 440.dp)
        short = true
        frames()
        assertForm(gridForm = false)
        assertKept()
        size = DpSize(1012.dp, 700.dp)
        short = false
        frames()
        assertForm(gridForm = true)
        assertKept()
        assertEquals(emptyList(), asked, "a change of form sent an intent")
    }

    @Test
    fun anEditMadeJustBeforeTheChangeIsKept() = runComposeUiTest {
        pattern = pattern.with(StepAddress(DrumSound.Snare, 1, 9), HitLevel.Normal)
        setScreen()
        // The Level mode: a step's own action sets a level, as the session then answers.
        callbacks.onStepLevel(DrumSound.Snare, 3, HitLevel.Accent)
        size = DpSize(900.dp, 700.dp)
        frames()
        assertForm(gridForm = false)
        assertKept(edited = 3)
        onNodeWithTag(snare(9)).assertIsOn()
        size = DpSize(1100.dp, 700.dp)
        frames()
        assertForm(gridForm = true)
        assertKept(edited = 3)
        onNodeWithTag(snare(9)).assertIsOn()
        assertEquals(listOf("level snare 3 Accent"), asked)
    }

    @Test
    fun theFormFollowsTheSizeWhileTheClockRunsToo() = runComposeUiTest {
        // Without a playback the clock may run by itself: the change of form comes to rest without help.
        setContent {
            TembraTheme {
                PadsHost(size) {
                    PadsScreenContent(
                        state = PadsFixtures.sequencer(pattern, selected = DrumSound.Snare, bar = 1),
                        callbacks = callbacks,
                        transportCallbacks = TransportCallbacks.None,
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        windowWidth = WindowWidth.fromWidth(size.width),
                        shortWindow = short,
                    )
                }
            }
        }
        assertForm(gridForm = true)
        size = DpSize(700.dp, 700.dp)
        waitForIdle()
        assertForm(gridForm = false)
        onNodeWithTag(PadsTestTags.sound(DrumSound.Kick)).performClick()
        assertEquals(listOf("press kick"), asked)
    }
}
