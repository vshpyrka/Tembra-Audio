package audio.tembra.ui.navigation

import audio.tembra.core.project.TrackId
import audio.tembra.ui.session.FakePlaybackGuard
import audio.tembra.ui.session.FakeSessionActivity
import audio.tembra.ui.drop.FakeProjectFromAudio
import audio.tembra.ui.drop.NoOpenedFiles
import audio.tembra.ui.tracksettings.SettingsSection
import audio.tembra.ui.tracksettings.TrackSettingsKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Navigation state logic on the JVM host and the iOS simulator (spec FR-001, FR-008, FR-010, FR-020). */
@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModelTest {

    private lateinit var viewModel: ShellViewModel

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        viewModel = ShellViewModel(FakePlaybackGuard(), FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio())
    }

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun startsOnTimeline() = runTest {
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
    }

    /** The device changes hands with the destination: away from the Timeline before the new screen shows, back on return. */
    @Test
    fun leavingTheTimelineHandsTheTransportOverAndReturningTakesItBack() = runTest {
        val guard = FakePlaybackGuard()
        val shell = ShellViewModel(guard, FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio())
        shell.select(Destination.Tuner)
        shell.select(Destination.Metronome)
        shell.select(Destination.Timeline)
        // The first `true` is the new shell's own start on the Timeline (feature 011).
        assertEquals(listOf(true, false, false, true), guard.hostVisibility)
    }

    @Test
    fun selectShowsTheDestination() = runTest {
        viewModel.select(Destination.Tuner)
        assertEquals(Destination.Tuner, viewModel.uiState.value.selected)
    }

    @Test
    fun reselectingTheActiveDestinationEmitsNothing() = runTest {
        viewModel.select(Destination.Tuner)
        val before = viewModel.uiState.value
        viewModel.select(Destination.Tuner)
        assertSame(before, viewModel.uiState.value)
    }

    @Test
    fun backFromADestinationReturnsToTimelineAndIsConsumed() = runTest {
        viewModel.select(Destination.Tuner)
        assertTrue(viewModel.back())
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
    }

    @Test
    fun backOnTimelineIsNotConsumedAndChangesNothing() = runTest {
        val before = viewModel.uiState.value
        assertFalse(viewModel.back())
        assertSame(before, viewModel.uiState.value)
    }

    @Test
    fun theLastSelectionWins() = runTest {
        viewModel.select(Destination.Tuner)
        viewModel.select(Destination.Profile)
        assertEquals(Destination.Profile, viewModel.uiState.value.selected)
    }

    /** Feature 013 (spec FR-058; T082): the settings' key carries the door they were opened through, to the top of the back stack. */
    @Test
    fun theTrackSettingsKeyCarriesItsSection() = runTest {
        val track = TrackId("t2")
        viewModel.openTrackSettings(track, SettingsSection.Effects)
        assertEquals(TrackSettingsKey(track, SettingsSection.Effects), viewModel.uiState.value.backStack.last())
        viewModel.openTrackSettings(track, SettingsSection.Top)
        assertEquals(TrackSettingsKey(track), viewModel.uiState.value.backStack.last())
    }
}
