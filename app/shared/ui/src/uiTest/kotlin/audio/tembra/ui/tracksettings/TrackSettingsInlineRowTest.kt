package audio.tembra.ui.tracksettings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.TrackId
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.effects.EffectsTestTags
import audio.tembra.ui.navigation.TestViewModelFactory
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.timeline.TimelineLayout
import audio.tembra.ui.timeline.TimelineScreenContent
import audio.tembra.ui.timeline.TimelineTestTags
import audio.tembra.ui.timeline.TimelineUiState
import audio.tembra.ui.timeline.TrackUi
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/** The expanded layout's inline settings (spec FR-041; T112, US6): the chevron expands under the header, the form sits inside, one row at a time. */
@OptIn(ExperimentalTestApi::class)
class TrackSettingsInlineRowTest {

    private class Owner : ViewModelStoreOwner {
        override val viewModelStore: ViewModelStore = ViewModelStore()
    }

    private val drums = TrackId("t1")
    private val bass = TrackId("t2")
    private val calls = mutableListOf<String>()

    private fun track(id: TrackId, name: String, colorIndex: Int) = TrackUi(
        id = id, name = name, label = InstrumentLabel.Drums, colorIndex = colorIndex, gainDb = GainDb.Unity,
        muted = false, soloed = false, audible = true, clips = persistentListOf(),
    )

    private fun state(expanded: TrackId?) = TimelineUiState(
        loaded = true, projectName = "Demo", tempo = Tempo(124), timeSignature = TimeSignature.FourFour,
        tracks = persistentListOf(track(drums, "Drums", 0), track(bass, "Bass", 1)), lengthBeats = Beats(64.0), lengthSeconds = 30.9677,
        viewport = TimelineViewport.fitted(800.0, 1.0, Beats(64.0), 4), isFirstContentReady = true, expandedTrack = expanded,
    )

    @Test
    fun theChevronOpensTheInlineRowUnderTheHeaderAndAnotherTrackReplacesIt() = runComposeUiTest {
        setContent {
            val owner = remember { Owner() }
            val factory = remember { TestViewModelFactory() }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalMetroViewModelFactory provides factory) {
                TembraTheme {
                    var expanded by remember { mutableStateOf<TrackId?>(null) }
                    TimelineScreenContent(
                        state = state(expanded),
                        callbacks = TimelineCallbacks.None.copy(onExpandTrack = { calls += "expand(${it?.value})"; expanded = it }),
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        layout = TimelineLayout.Expanded,
                        snackbarHostState = SnackbarHostState(),
                    )
                }
            }
        }
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.chevron(0)).performClick()
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        onNodeWithTag(TrackSettingsTestTags.FORM).assertExists()
        // On a phone-sized window the open form pushes the second header below the fold; a tap must land on screen.
        onNodeWithTag(TimelineTestTags.TRACK_LIST).performScrollToNode(hasTestTag(TimelineTestTags.chevron(1)))
        onNodeWithTag(TimelineTestTags.chevron(1)).performClick()
        assertEquals(listOf("expand(t1)", "expand(t2)"), calls)
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        onNodeWithTag(TrackSettingsTestTags.CLOSE).performClick()
        assertEquals(listOf("expand(t1)", "expand(t2)", "expand(null)"), calls)
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertDoesNotExist()
    }

    /** The Timeline in a window [height] tall, the given state on show; a test changes [shown] under it. */
    private var shown by mutableStateOf(state(null))

    private fun ComposeUiTest.setTimeline(height: Dp) {
        setContent {
            val owner = remember { Owner() }
            val factory = remember { TestViewModelFactory() }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalMetroViewModelFactory provides factory) {
                TembraTheme {
                    Box(Modifier.requiredHeight(height)) {
                        TimelineScreenContent(
                            state = shown,
                            callbacks = TimelineCallbacks.None,
                            telemetry = ScriptedTransportTelemetry.stopped(0.0),
                            layout = TimelineLayout.Expanded,
                            snackbarHostState = SnackbarHostState(),
                        )
                    }
                }
            }
        }
    }

    /** True when the section's header lies inside the track list's own bounds. */
    private fun ComposeUiTest.sectionInTheList(): Boolean {
        val list = onNodeWithTag(TimelineTestTags.TRACK_LIST).getUnclippedBoundsInRoot()
        val header = onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot()
        return header.top >= list.top - 1.dp && header.bottom <= list.bottom + 1.dp
    }

    /**
     * Feature 013 (spec FR-002, FR-003; T081): the inline form's "Effects" section is the track's rack, without the
     * history buttons, which are the Timeline toolbar's here.
     */
    @Test
    fun theInlineRowHoldsTheRackWithoutHistoryButtons() = runComposeUiTest {
        shown = state(drums)
        setTimeline(height = 900.dp)
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        onNodeWithTag(EffectsTestTags.SECTION).assertExists()
        onNodeWithTag(EffectsTestTags.ADD).assertExists()
        onNodeWithTag(EffectsTestTags.UNDO).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.REDO).assertDoesNotExist()
    }

    /** Spec FR-058 (T081): opened through "Effects", the inline form is scrolled so that its section is in the track list's view. */
    @Test
    fun openedThroughEffectsTheSectionIsBroughtIntoTheTrackListsView() = runComposeUiTest {
        // A window so short that the open form's section lies under the list's fold.
        shown = state(drums)
        setTimeline(height = 420.dp)
        waitForIdle()
        assertFalse(sectionInTheList(), "the section of a form opened at its top is already in view: the window is too tall for this test")
        shown = state(drums).copy(expandedSection = 1)
        waitForIdle()
        assertTrue(sectionInTheList(), "the section was not brought into the track list's view")
    }

    /** Spec FR-058 with FR-057 (T121): the door of a track whose row lies out of the list's view brings that row, then its section, into view. */
    @Test
    fun theDoorOfATrackOutOfViewBringsItsSectionIntoView() = runComposeUiTest {
        val many = (1..8).map { track(TrackId("t$it"), "Track $it", it % 4) }
        shown = state(null).copy(tracks = many.toPersistentList())
        setTimeline(height = 420.dp)
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertDoesNotExist()
        shown = shown.copy(expandedTrack = TrackId("t8"), expandedSection = 1)
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        assertTrue(sectionInTheList(), "the section of the last track was not brought into the track list's view")
    }
}
