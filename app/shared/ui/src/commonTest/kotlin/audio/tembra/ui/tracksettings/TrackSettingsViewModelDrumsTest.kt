package audio.tembra.ui.tracksettings

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.Drums
import audio.tembra.core.drums.KitRef
import audio.tembra.core.drums.PadsRequest
import audio.tembra.core.project.TrackId
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.effects.RackViewStore
import audio.tembra.ui.pads.PadsViewStore
import audio.tembra.ui.session.DrumProjects
import audio.tembra.ui.session.DrumsTestSession
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/**
 * A drum track's settings (feature 014, T063; spec FR-011, FR-013; contracts/pads-ui.md §10): the row that names its
 * kit, the request it leaves for the sequencer, and what an audio track and a running take refuse.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrackSettingsViewModelDrumsTest {

    private val dispatcher = StandardTestDispatcher()
    private val store = PadsViewStore()
    private lateinit var viewModel: TrackSettingsViewModel

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun test(drums: Drums = Drums(patternClips = persistentListOf(DrumProjects.patternClip())), block: suspend TestScope.(DrumsTestSession) -> Unit) = runTest(dispatcher) {
        val project = DrumProjects.withDrums().let { it.copy(tracks = persistentListOf(it.tracks[0], DrumProjects.drumTrack(drums = drums))) }
        val bed = DrumsTestSession(dispatcher, project)
        bed.open(this, project)
        viewModel = TrackSettingsViewModel(bed.session, RackViewStore(), FakeMetronomePreferences(), store, AutomationViewStore())
        try {
            block(bed)
        } finally {
            viewModel.screenVisible(false)
            bed.close()
        }
    }

    private fun TestScope.open(track: TrackId): TrackSettingsUiState {
        viewModel.open(track)
        viewModel.screenVisible(true)
        runCurrent()
        return viewModel.uiState.value
    }

    @Test
    fun aDrumTracksSettingsNameItsKit() = test(Drums(kit = KitRef.of(DrumKit.Electro), patternClips = persistentListOf(DrumProjects.patternClip()))) {
        val state = open(DrumProjects.drumTrack)
        assertEquals("Electro", state.kitName)
        assertTrue(state.canOpenPads)
    }

    @Test
    fun aKitThisVersionDoesNotKnowIsNamedAsTheDocumentNamesIt() = test(Drums(kit = KitRef("tape"))) {
        assertEquals("Unknown kit: tape", open(DrumProjects.drumTrack).kitName)
    }

    @Test
    fun anAudioTracksSettingsNameNoKit() = test {
        assertNull(open(DrumProjects.audioTrack).kitName)
        assertFalse(viewModel.leaveForPads(), "an audio track has no way into the sequencer")
        assertNull(store.takeRequest())
    }

    @Test
    fun theKitRowLeavesTheTrackForTheSequencer() = test {
        open(DrumProjects.drumTrack)
        assertTrue(viewModel.leaveForPads())
        assertEquals(PadsRequest.Track(DrumProjects.drumTrack), store.takeRequest())
    }

    @Test
    fun whileATakeRunsTheKitRowOpensNothing() = test { bed ->
        open(DrumProjects.drumTrack)
        bed.startTake(this)
        runCurrent()
        assertFalse(viewModel.uiState.value.canOpenPads)
        assertFalse(viewModel.leaveForPads())
        assertNull(store.takeRequest())
    }
}
