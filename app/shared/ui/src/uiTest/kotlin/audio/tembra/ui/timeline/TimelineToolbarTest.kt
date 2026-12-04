package audio.tembra.ui.timeline

import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.TrackId
import audio.tembra.core.recording.MonitorState
import audio.tembra.data.projects.OverviewStatus
import audio.tembra.ui.mixer.MixerCopy
import audio.tembra.ui.mixer.MixerTestTags
import audio.tembra.ui.mixer.MixerUi
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.TimelineToolbar
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The toolbar's monitoring entry (feature 010, spec FR-016; T067): the toggle after the scissors from 600 dp, the checked overflow row below. */
@OptIn(ExperimentalTestApi::class)
class TimelineToolbarTest {

    private val calls = mutableListOf<String>()

    private fun toolbar(state: TimelineUiState, layout: TimelineLayout) = runComposeUiTest {
        setContent {
            TembraTheme {
                TimelineToolbar(
                    state = state, layout = layout,
                    onAddTrack = {}, onAddAudio = {}, onAddAudioAsNewTrack = {}, onSplit = {}, onUndo = {}, onRedo = {}, onTempo = {},
                    onSnapSheet = {}, onOverviewStripShown = {},
                    onMonitorToggle = { calls += "monitor" }, onFullScreen = {},
                )
            }
        }
        when (layout) {
            TimelineLayout.Medium, TimelineLayout.Expanded -> {
                val scissors = onNodeWithTag(TimelineTestTags.SPLIT).getUnclippedBoundsInRoot()
                val toggle = onNodeWithTag(TimelineTestTags.MONITOR).getUnclippedBoundsInRoot()
                assertTrue(toggle.left >= scissors.right, "the toggle $toggle is not after the scissors $scissors")
                onNodeWithTag(TimelineTestTags.MONITOR).let { if (state.monitor == MonitorState.On) it.assertIsOn() else it.assertIsOff() }.performClick()
                assertEquals(listOf("monitor"), calls)
                // The overflow of the full row holds no monitor entry (opened last: an open menu would take the taps above).
                onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
                onNodeWithTag(TimelineTestTags.OVERFLOW_MONITOR).assertDoesNotExist()
            }
            TimelineLayout.Compact, TimelineLayout.Landscape -> {
                onNodeWithTag(TimelineTestTags.MONITOR).assertDoesNotExist()
                onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
                val row = onNodeWithTag(TimelineTestTags.OVERFLOW_MONITOR)
                val check = onNodeWithTag("${TimelineTestTags.OVERFLOW_MONITOR}.check", useUnmergedTree = true)
                if (state.monitor == MonitorState.Off) check.assertDoesNotExist() else check.assertExists()
                row.performClick()
                assertEquals(listOf("monitor"), calls)
            }
        }
    }

    @Test
    fun theFullRowHoldsTheToggleAfterTheScissors() = toolbar(TimelineUiState(loaded = true, monitor = MonitorState.Off), TimelineLayout.Expanded)

    @Test
    fun theMediumRowHoldsTheToggleCheckedWhenOn() = toolbar(TimelineUiState(loaded = true, monitor = MonitorState.On), TimelineLayout.Medium)

    @Test
    fun theCompactOverflowHoldsACheckedRow() = toolbar(TimelineUiState(loaded = true, monitor = MonitorState.On), TimelineLayout.Compact)

    @Test
    fun theCompactOverflowRowIsUncheckedWhileOff() = toolbar(TimelineUiState(loaded = true, monitor = MonitorState.Off), TimelineLayout.Compact)

    /**
     * Feature 012 (spec FR-017; contracts/mixer-ui.md): the Mixer button sits in the row at every width, a toggle whose state
     * shows; neither overflow mirrors it while the button is in the row.
     */
    private fun mixer(state: TimelineUiState, layout: TimelineLayout) = runComposeUiTest {
        setContent {
            TembraTheme {
                TimelineToolbar(
                    state = state, layout = layout,
                    onAddTrack = {}, onAddAudio = {}, onAddAudioAsNewTrack = {}, onSplit = {}, onUndo = {}, onRedo = {}, onTempo = {},
                    onSnapSheet = {}, onOverviewStripShown = {}, onFullScreen = {},
                    onMixerToggle = { calls += "mixer" },
                )
            }
        }
        val redo = onNodeWithTag(TimelineTestTags.REDO).getUnclippedBoundsInRoot()
        val button = onNodeWithTag(MixerTestTags.TOOLBAR_BUTTON).assertContentDescriptionEquals(MixerCopy.mixer).getUnclippedBoundsInRoot()
        assertTrue(button.left >= redo.right, "the Mixer button $button is not after redo $redo")
        // Semantics clicks: the full row is wider than a 360 dp phone's screen (where this layout never shows), and a
        // touch injected outside the screen is dropped (the OPPO CPH2239 lane, 2026-11-09).
        onNodeWithTag(MixerTestTags.TOOLBAR_BUTTON).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("mixer"), calls)
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performSemanticsAction(SemanticsActions.OnClick)
        when (layout) {
            TimelineLayout.Medium, TimelineLayout.Expanded -> onNodeWithTag(MixerTestTags.OVERFLOW_BUTTON).assertDoesNotExist()
            // The button is in the row, so the compact overflow has no second entry point for the mixer.
            TimelineLayout.Compact, TimelineLayout.Landscape -> onNodeWithTag(MixerTestTags.OVERFLOW_BUTTON).assertDoesNotExist()
        }
    }

    /** The compact tail leaves the Mixer button out when the row has no room: the overflow's checked row then serves. */
    @Test
    fun theCompactOverflowKeepsTheMixerRowWhenTheButtonHasNoRoom() = runComposeUiTest {
        setContent {
            TembraTheme {
                TimelineToolbar(
                    state = TimelineUiState(loaded = true, mixer = MixerUi(open = true)), layout = TimelineLayout.Compact,
                    onAddTrack = {}, onAddAudio = {}, onAddAudioAsNewTrack = {}, onSplit = {}, onUndo = {}, onRedo = {}, onTempo = {},
                    onSnapSheet = {}, onOverviewStripShown = {}, onFullScreen = {},
                    onMixerToggle = { calls += "mixer" },
                    modifier = Modifier.requiredWidth(200.dp),
                )
            }
        }
        // The compact tail composes the button to measure it and leaves it unplaced when the row has no room.
        assertTrue(
            onAllNodesWithTag(MixerTestTags.TOOLBAR_BUTTON).fetchSemanticsNodes().none { it.layoutInfo.isPlaced },
            "the Mixer button sits in a row that has no room for it",
        )
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performSemanticsAction(SemanticsActions.OnClick)
        onNodeWithTag("${MixerTestTags.OVERFLOW_BUTTON}.check", useUnmergedTree = true).assertExists()
        onNodeWithTag(MixerTestTags.OVERFLOW_BUTTON).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("mixer"), calls)
    }

    /** A clip's own menu needs a right-click, so the selected clip's "Follow tempo" is in the overflow too (spec FR-027a). */
    private fun followTempo(layout: TimelineLayout) = runComposeUiTest {
        val clip = ClipUi(ClipId("c1"), AudioAssetId("a".repeat(64)), "drums", Beats(0.0), Beats(8.0), 0, 48000, 48000, null, OverviewStatus.Ready, true)
        val track = TrackUi(TrackId("t1"), "Track 1", null, 0, GainDb.Unity, false, false, true, persistentListOf(clip))
        var state by mutableStateOf(TimelineUiState(loaded = true, tracks = persistentListOf(track)))
        setContent {
            TembraTheme {
                TimelineToolbar(
                    state = state, layout = layout,
                    onAddTrack = {}, onAddAudio = {}, onAddAudioAsNewTrack = {}, onSplit = {}, onUndo = {}, onRedo = {}, onTempo = {},
                    onSnapSheet = {}, onOverviewStripShown = {}, onFullScreen = {},
                    onToggleFollowsTempo = { calls += "followTempo" },
                )
            }
        }
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performSemanticsAction(SemanticsActions.OnClick)
        onNodeWithTag(TimelineTestTags.OVERFLOW_FOLLOW_TEMPO).assertDoesNotExist() // no clip is selected
        state = state.copy(selection = Selection.ClipSelected(track.id, clip.id))
        onNodeWithTag("${TimelineTestTags.OVERFLOW_FOLLOW_TEMPO}.check", useUnmergedTree = true).assertExists()
        onNodeWithTag(TimelineTestTags.OVERFLOW_FOLLOW_TEMPO).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("followTempo"), calls)
    }

    @Test
    fun theCompactOverflowHoldsTheSelectedClipsFollowTempo() = followTempo(TimelineLayout.Compact)

    @Test
    fun theExpandedOverflowHoldsTheSelectedClipsFollowTempo() = followTempo(TimelineLayout.Expanded)

    /** The full row's overflow opens with Snap (the pill is gone from the row), then the strip; no metronome entry anywhere. */
    private fun wideOverflow(layout: TimelineLayout) = runComposeUiTest {
        setContent {
            TembraTheme {
                TimelineToolbar(
                    state = TimelineUiState(loaded = true), layout = layout,
                    onAddTrack = {}, onAddAudio = {}, onAddAudioAsNewTrack = {}, onSplit = {}, onUndo = {}, onRedo = {}, onTempo = {},
                    onSnapSheet = { calls += "snapSheet" }, onOverviewStripShown = {}, onFullScreen = {},
                )
            }
        }
        onNodeWithTag("timeline.toolbar.grid").assertDoesNotExist()
        onNodeWithTag("timeline.toolbar.metronomeSettings").assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performSemanticsAction(SemanticsActions.OnClick)
        val snap = onNodeWithTag(TimelineTestTags.OVERFLOW_SNAP).assertTextEquals("Snap: 1/16").getUnclippedBoundsInRoot()
        val strip = onNodeWithTag(TimelineTestTags.OVERFLOW_OVERVIEW_STRIP).getUnclippedBoundsInRoot()
        assertTrue(snap.top < strip.top, "Snap $snap is not above the overview strip $strip")
        onNodeWithTag("${TimelineTestTags.OVERFLOW}.metronomeSettings").assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.OVERFLOW_SNAP).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("snapSheet"), calls)
    }

    @Test
    fun theExpandedOverflowHoldsSnapFirst() = wideOverflow(TimelineLayout.Expanded)

    @Test
    fun theMediumOverflowHoldsSnapFirst() = wideOverflow(TimelineLayout.Medium)

    @Test
    fun theMixerButtonIsInTheFullRowAndNotItsOverflow() = mixer(TimelineUiState(loaded = true), TimelineLayout.Expanded)

    @Test
    fun theCompactRowCarriesTheMixerButtonAndItsOverflowHasNoRow() = mixer(TimelineUiState(loaded = true, mixer = MixerUi(open = true)), TimelineLayout.Compact)
}
