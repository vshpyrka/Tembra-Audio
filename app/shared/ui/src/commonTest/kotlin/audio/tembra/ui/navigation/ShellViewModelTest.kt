package audio.tembra.ui.navigation

import androidx.navigation3.runtime.NavKey
import audio.tembra.core.project.TrackId
import audio.tembra.ui.session.FakePlaybackGuard
import audio.tembra.ui.session.FakeSessionActivity
import audio.tembra.ui.drop.FakeProjectFromAudio
import audio.tembra.ui.drop.NoOpenedFiles
import audio.tembra.ui.effects.MasterEffectsKey
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.tracksettings.SettingsSection
import audio.tembra.ui.tracksettings.TrackSettingsKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Navigation state logic on the JVM host and the iOS simulator (spec FR-001, FR-008, FR-010, FR-020). */
@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModelTest {

    private val windows = FakeWindowCapabilities()
    private lateinit var viewModel: ShellViewModel

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        viewModel = ShellViewModel(FakePlaybackGuard(), FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), windows)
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
        val shell = ShellViewModel(guard, FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), windows)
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

    // --- Feature 013, User Story 3 (T106): the one nested slot above the Timeline holds a track's settings or the master's effects ---

    @Test
    fun nestedHoldsEitherKey() = runTest {
        val track = TrackId("t2")
        assertNull(viewModel.uiState.value.nested)
        viewModel.openTrackSettings(track)
        assertEquals<NavKey?>(TrackSettingsKey(track), viewModel.uiState.value.nested)
        viewModel.openMasterEffects()
        assertEquals<NavKey?>(MasterEffectsKey, viewModel.uiState.value.nested, "the one slot: the master's screen takes the settings' place")
        assertEquals(listOf(DestinationKey(Destination.Timeline), MasterEffectsKey), viewModel.uiState.value.backStack)
        assertNull(viewModel.uiState.value.trackSettings, "no track's settings to hand over to the inline form")
    }

    /** Spec FR-060: Back returns from the master effects screen to the Timeline, and only then leaves the Timeline to the platform. */
    @Test
    fun backPopsTheNestedScreenFirst() = runTest {
        viewModel.openMasterEffects()
        assertTrue(viewModel.back())
        assertNull(viewModel.uiState.value.nested)
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
        assertFalse(viewModel.back(), "on the Timeline itself Back is the platform's")
    }

    @Test
    fun selectDropsTheNestedScreen() = runTest {
        viewModel.openMasterEffects()
        viewModel.select(Destination.Tuner)
        assertEquals(Destination.Tuner, viewModel.uiState.value.selected)
        assertNull(viewModel.uiState.value.nested)
        viewModel.select(Destination.Timeline)
        assertNull(viewModel.uiState.value.nested, "returning to the Timeline shows the Timeline")
    }

    @Test
    fun openMasterEffectsIsIgnoredOffTheTimeline() = runTest {
        viewModel.select(Destination.Projects)
        val before = viewModel.uiState.value
        viewModel.openMasterEffects()
        assertSame(before, viewModel.uiState.value)
    }

    @Test
    fun closeNestedClosesWhicheverScreenIsOpen() = runTest {
        viewModel.openMasterEffects()
        viewModel.closeNested()
        assertNull(viewModel.uiState.value.nested)
        val before = viewModel.uiState.value
        viewModel.closeNested()
        assertSame(before, viewModel.uiState.value, "with nothing nested there is nothing to close")
    }

    /** Spec FR-059 (T125): the mixer window's "FX" reaches the shell as a request, which shows the master's screen on the Timeline whatever the window showed. */
    @Test
    fun aRequestFromTheMixerWindowShowsTheMasterEffectsOnTheTimeline() = runTest {
        viewModel.select(Destination.Projects)
        windows.openMasterEffects()
        viewModel.masterEffectsRequests.first()
        viewModel.showMasterEffects()
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
        assertEquals<NavKey?>(MasterEffectsKey, viewModel.uiState.value.nested)
    }
}
