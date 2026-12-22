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

    /**
     * Feature 014 (contracts/pads-ui.md §1): Pads hosts the transport as the Timeline does, so the device never changes
     * hands between the two; the session learns that Pads shows after the transport is its own, and that Pads left
     * before the device goes to another screen.
     */
    @Test
    fun padsKeepsTheTransportAndTellsTheSessionWhenItShowsAndWhenItLeaves() = runTest {
        val guard = FakePlaybackGuard()
        val shell = ShellViewModel(guard, FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), windows)
        shell.select(Destination.Pads)
        assertEquals(Destination.Pads, shell.uiState.value.selected)
        assertEquals(listOf(DestinationKey(Destination.Timeline), DestinationKey(Destination.Pads)), shell.uiState.value.backStack)
        shell.select(Destination.Timeline)
        shell.select(Destination.Pads)
        shell.select(Destination.Tuner)
        shell.select(Destination.Pads)
        assertEquals(
            listOf(
                "host(true)", // the new shell's own start on the Timeline
                "host(true)", "pads(true)", // Timeline → Pads
                "pads(false)", "host(true)", // Pads → Timeline
                "host(true)", "pads(true)", // Timeline → Pads
                "pads(false)", "host(false)", // Pads → Tuner: the repeat ends while the transport is still open
                "host(true)", "pads(true)", // Tuner → Pads: the transport first, then the disarm and the kits
            ),
            guard.calls,
        )
        assertFalse(false in guard.hostVisibility.take(4), "the device never changes hands between the Timeline and Pads")
    }

    @Test
    fun backOnPadsSelectsTheTimelineAndIsConsumed() = runTest {
        val guard = FakePlaybackGuard()
        val shell = ShellViewModel(guard, FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), windows)
        shell.select(Destination.Pads)
        assertTrue(shell.back())
        assertEquals(Destination.Timeline, shell.uiState.value.selected)
        assertEquals(listOf(true, false), guard.padsVisibility)
        assertFalse(shell.back())
    }

    /** The Timeline's way in: a drum track's button, a pattern clip opened, "Drum track" in the "+ Track" menu. */
    @Test
    fun openPadsShowsPadsAlsoFromAScreenNestedAboveTheTimeline() = runTest {
        val guard = FakePlaybackGuard()
        val shell = ShellViewModel(guard, FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), windows)
        shell.openPads()
        assertEquals(Destination.Pads, shell.uiState.value.selected)
        assertEquals(listOf(true), guard.padsVisibility)
        shell.openPads()
        assertEquals(listOf(true), guard.padsVisibility, "Pads already shows: nothing changes")

        shell.select(Destination.Timeline)
        shell.openTrackSettings(TrackId("t1"))
        shell.openPads()
        assertEquals(Destination.Pads, shell.uiState.value.selected)
        assertNull(shell.uiState.value.nested)
        assertEquals(listOf(true, false, true), guard.padsVisibility)
    }

    /** Only navigation says that Pads shows: a shell that starts, or a selection of another screen, says nothing. */
    @Test
    fun noOtherNavigationSpeaksOfPads() = runTest {
        val guard = FakePlaybackGuard()
        val shell = ShellViewModel(guard, FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), windows)
        shell.select(Destination.Tuner)
        shell.select(Destination.Projects)
        shell.back()
        shell.openMasterEffects()
        shell.back()
        assertEquals(emptyList(), guard.padsVisibility)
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

    // --- Feature 013, spec FR-006 (T184): a window that grows past 840 dp while a track's settings screen is on top
    // moves the settings to the Timeline's inline form. The Timeline, which makes the hand-off the other way, is not
    // composed under the screen, so the shell closes the screen and tells the Timeline the track to expand. ---

    @Test
    fun aTracksSettingsLeaveTheirScreenForTheTimelinesInlineForm() = runTest {
        val track = TrackId("t2")
        viewModel.openTrackSettings(track, SettingsSection.Effects)

        viewModel.moveTrackSettingsInline()

        val moved = viewModel.uiState.value
        assertNull(moved.nested, "the settings screen closes")
        assertEquals(listOf<NavKey>(DestinationKey(Destination.Timeline)), moved.backStack, "the Timeline is on top again")
        assertEquals(track, moved.inlineTrackSettings, "the Timeline is told the track whose settings it shows inline")

        viewModel.inlineTrackSettingsTaken()

        assertEquals(ShellUiState(), viewModel.uiState.value, "once the Timeline has taken them nothing is left to hand over")
        val before = viewModel.uiState.value
        viewModel.inlineTrackSettingsTaken()
        assertSame(before, viewModel.uiState.value, "with nothing handed over there is nothing to take")
    }

    /** Spec FR-004: the master's effects are a screen at every window width. */
    @Test
    fun theMastersEffectsStayAScreenWhenTheWindowGrows() = runTest {
        viewModel.openMasterEffects()
        val before = viewModel.uiState.value

        viewModel.moveTrackSettingsInline()

        assertSame(before, viewModel.uiState.value)
        assertNull(viewModel.uiState.value.inlineTrackSettings)
    }

    @Test
    fun withNoSettingsScreenOpenNothingMovesInline() = runTest {
        val before = viewModel.uiState.value
        viewModel.moveTrackSettingsInline()
        assertSame(before, viewModel.uiState.value)
    }

    /** A hand-over the Timeline has not taken ends with whatever the shell shows next: it is never left to act later. */
    @Test
    fun aHandOverEndsWithTheNextScreenOrDestination() = runTest {
        val track = TrackId("t2")
        val other = TrackId("t3")
        fun handOver() {
            viewModel.openTrackSettings(track)
            viewModel.moveTrackSettingsInline()
            assertEquals(track, viewModel.uiState.value.inlineTrackSettings)
        }

        // The window shrank again on the way and the Timeline asks for the screen back, or another door opens one.
        handOver()
        viewModel.openTrackSettings(other)
        assertEquals(ShellUiState(nested = TrackSettingsKey(other)), viewModel.uiState.value)

        handOver()
        viewModel.openMasterEffects()
        assertEquals(ShellUiState(nested = MasterEffectsKey), viewModel.uiState.value)

        handOver()
        viewModel.select(Destination.Tuner)
        viewModel.select(Destination.Timeline)
        assertEquals(ShellUiState(), viewModel.uiState.value)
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
