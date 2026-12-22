package audio.tembra.ui.pads

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import audio.tembra.core.project.TrackId
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.transport.TransportCallbacks
import audio.tembra.ui.transport.TransportUiState
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pads without a pattern to show (feature 014, T050; contracts/pads-ui.md §3; spec FR-006): for each of the three
 * cases one sentence and the one action that helps, no steps and no toolbar, and Timeline's transport bar in place
 * without Record. The plain content is rendered from a state; what an action does is the view model's to prove.
 */
@OptIn(ExperimentalTestApi::class)
class PadsEmptyStatesTest {

    private val asked = mutableListOf<String>()
    private val callbacks = PadsCallbacks(
        onOpenProjects = { asked += "projects" },
        onAddDrumTrack = { asked += "track" },
        onAddPattern = { asked += "pattern" },
    )
    private val actions = listOf(PadsTestTags.OPEN_PROJECTS, PadsTestTags.ADD_DRUM_TRACK, PadsTestTags.ADD_PATTERN)

    private fun ComposeUiTest.setScreen(state: PadsUiState) {
        setContent {
            TembraTheme {
                PadsScreenContent(
                    state = state,
                    callbacks = callbacks,
                    transportCallbacks = TransportCallbacks.None,
                    telemetry = ScriptedTransportTelemetry.stopped(0.0),
                    windowWidth = WindowWidth.Compact,
                    shortWindow = false,
                )
            }
        }
    }

    /** The case shows [sentence] and the action tagged [action] labelled [label], and nothing of the sequencer. */
    private fun ComposeUiTest.assertEmpty(sentence: String, action: String, label: String) {
        onNodeWithTag(PadsTestTags.ROOT).assertExists()
        onNodeWithTag(PadsTestTags.EMPTY).assertIsDisplayed()
        onNodeWithText(sentence).assertIsDisplayed()
        onNodeWithTag(action).assertIsDisplayed().assertTextEquals(label).assertHasClickAction()
        for (other in actions - action) onNodeWithTag(other).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.STEPS).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.SOUNDS).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.TOOLBAR).assertDoesNotExist()
        // Timeline's bar, and no Record at any width: capturing sound is Timeline's.
        onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).assertIsDisplayed()
        onNodeWithTag(PerfAnchors.TRANSPORT_RECORD).assertDoesNotExist()
    }

    @Test
    fun withoutAProjectPadsOffersTheProjects() = runComposeUiTest {
        setScreen(PadsUiState.NoProject(transport = TransportUiState()))
        assertEmpty("Open a project to make a beat.", PadsTestTags.OPEN_PROJECTS, "Open Projects")
        onNodeWithTag(PadsTestTags.OPEN_PROJECTS).performClick()
        assertEquals(listOf("projects"), asked)
    }

    @Test
    fun withoutADrumTrackPadsOffersToAddOne() = runComposeUiTest {
        setScreen(PadsUiState.NoDrumTrack(transport = PadsFixtures.transport))
        assertEmpty("This project has no drum track yet.", PadsTestTags.ADD_DRUM_TRACK, "Add drum track")
        onNodeWithTag(PadsTestTags.ADD_DRUM_TRACK).assertIsEnabled().performClick()
        assertEquals(listOf("track"), asked)
    }

    @Test
    fun aDrumTrackWithoutAPatternIsNamedAndOffersToAddOne() = runComposeUiTest {
        setScreen(PadsUiState.NoPattern(track = TrackId("drums-2"), trackName = "Drums 2", transport = PadsFixtures.transport))
        assertEmpty("Drums 2 has no pattern yet.", PadsTestTags.ADD_PATTERN, "Add pattern")
        onNodeWithTag(PadsTestTags.ADD_PATTERN).performClick()
        assertEquals(listOf("pattern"), asked)
    }

    @Test
    fun whileATakeRunsTheActionsThatChangeTheProjectAreUnavailable() = runComposeUiTest {
        setScreen(PadsUiState.NoDrumTrack(transport = PadsFixtures.transport, editable = false))
        onNodeWithTag(PadsTestTags.ADD_DRUM_TRACK).assertIsNotEnabled()
    }
}
