package audio.tembra.ui.navigation

import androidx.navigation3.runtime.NavKey
import audio.tembra.core.project.TrackId
import audio.tembra.ui.effects.MasterEffectsKey
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.session.DialogRequest
import audio.tembra.ui.session.FakePlaybackGuard
import audio.tembra.ui.session.FakeSessionActivity
import audio.tembra.ui.tracksettings.TrackSettingsKey
import audio.tembra.ui.drop.FakeProjectFromAudio
import audio.tembra.ui.drop.NoOpenedFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The stop-and-leave guard around the shell's navigation (spec FR-008a, contracts/project-session.md). */
@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModelGuardTest {

    private val dispatcher = StandardTestDispatcher()
    private val windows = FakeWindowCapabilities()
    private lateinit var guard: FakePlaybackGuard
    private lateinit var viewModel: ShellViewModel

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        guard = FakePlaybackGuard(isPlaying = true)
        viewModel = ShellViewModel(guard, FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), windows)
    }

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun selectingAnotherDestinationWhilePlayingAsksAndNavigatesOnStopAndLeave() = runTest(dispatcher) {
        viewModel.select(Destination.Tuner)
        runCurrent()
        assertEquals(1, guard.asked)
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
        assertIs<DialogRequest.StopAndLeave>(viewModel.dialog.value)
        guard.answerLeave(true)
        runCurrent()
        assertEquals(Destination.Tuner, viewModel.uiState.value.selected)
        assertNull(viewModel.dialog.value)
    }

    /** A running take asks with the recording variant (feature 010, FR-022; T071); the guard itself cancels a pre-roll without a question. */
    @Test
    fun aRunningTakeAsksWithTheRecordingVariant() = runTest(dispatcher) {
        guard.recording = true
        viewModel.select(Destination.Tuner)
        runCurrent()
        val dialog = assertIs<DialogRequest.StopAndLeave>(viewModel.dialog.value)
        assertTrue(dialog.recording)
        guard.answerLeave(true)
        runCurrent()
        assertEquals(Destination.Tuner, viewModel.uiState.value.selected)
    }

    @Test
    fun aNewShellTellsTheSessionTheTimelineShows() = runTest(dispatcher) {
        // A new activity's shell starts on the Timeline: the session takes the device back from the standalone
        // metronome a previous window left it with, or Play cannot open the transport (desktop emulator, 2026-11-03).
        val fresh = FakePlaybackGuard(isPlaying = false)
        ShellViewModel(fresh, FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), FakeWindowCapabilities())
        assertEquals(listOf(true), fresh.hostVisibility)
    }

    /** Feature 014 (spec FR-004; contracts/pads-ui.md §1): between the two screens that carry the transport bar nothing stops and nothing is asked. */
    @Test
    fun noQuestionBetweenTheTimelineAndPadsWhilePlaying() = runTest(dispatcher) {
        viewModel.select(Destination.Pads)
        runCurrent()
        assertEquals(Destination.Pads, viewModel.uiState.value.selected)
        viewModel.select(Destination.Timeline)
        runCurrent()
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
        viewModel.select(Destination.Pads)
        assertTrue(viewModel.back())
        runCurrent()
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
        assertEquals(0, guard.asked)
        assertTrue(guard.isPlaying)
        assertTrue(guard.hostVisibility.all { it }, "the transport stays attached: ${guard.hostVisibility}")
    }

    @Test
    fun leavingPadsForADestinationWithoutTheTransportWhilePlayingAsks() = runTest(dispatcher) {
        for (target in listOf(Destination.Tuner, Destination.Metronome, Destination.Projects, Destination.Profile)) {
            val playing = FakePlaybackGuard(isPlaying = true)
            val shell = ShellViewModel(playing, FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), FakeWindowCapabilities())
            shell.select(Destination.Pads)
            shell.select(target)
            runCurrent()
            assertEquals(1, playing.asked, "$target")
            assertIs<DialogRequest.StopAndLeave>(shell.dialog.value)
            assertEquals(Destination.Pads, shell.uiState.value.selected, "$target: Pads stays until the answer")
            assertEquals(listOf(true), playing.padsVisibility, "$target: Pads has not left yet")
            playing.answerLeave(true)
            runCurrent()
            assertEquals(target, shell.uiState.value.selected)
            assertEquals(listOf(true, false), playing.padsVisibility, "$target")
            assertEquals(false, playing.hostVisibility.last(), "$target")
        }
    }

    @Test
    fun keepPlayingStaysOnPads() = runTest(dispatcher) {
        viewModel.select(Destination.Pads)
        viewModel.select(Destination.Projects)
        runCurrent()
        guard.answerLeave(false)
        runCurrent()
        assertEquals(Destination.Pads, viewModel.uiState.value.selected)
        assertEquals(listOf(true), guard.padsVisibility)
        assertTrue(guard.isPlaying)
    }

    /** Pads has no Record (spec FR-004): entering it while a count-in or a take runs asks, as every destination but the Timeline does. */
    @Test
    fun enteringPadsWhileATakeRunsAsksWithTheRecordingVariant() = runTest(dispatcher) {
        guard.recording = true
        viewModel.select(Destination.Pads)
        runCurrent()
        assertEquals(1, guard.asked)
        val dialog = assertIs<DialogRequest.StopAndLeave>(viewModel.dialog.value)
        assertTrue(dialog.recording)
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
        assertEquals(emptyList(), guard.padsVisibility)
        guard.answerLeave(false)
        runCurrent()
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)

        viewModel.openPads()
        runCurrent()
        assertEquals(2, guard.asked, "the Timeline's own way in asks the same question")
        guard.recording = false // "Stop and leave" ends the take
        guard.answerLeave(true)
        runCurrent()
        assertEquals(Destination.Pads, viewModel.uiState.value.selected)
        assertEquals(listOf(true), guard.padsVisibility)
        assertTrue(guard.hostVisibility.all { it }, "the transport stays with Pads")
    }

    /** A count-in is a take to this rule although nothing plays yet. */
    @Test
    fun enteringPadsDuringACountInAsksAlthoughNothingPlays() = runTest(dispatcher) {
        guard.isPlaying = false
        guard.recording = true
        viewModel.select(Destination.Pads)
        runCurrent()
        assertEquals(1, guard.asked)
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
        guard.answerLeave(true)
        runCurrent()
        assertEquals(Destination.Pads, viewModel.uiState.value.selected)
    }

    @Test
    fun keepPlayingStaysOnTheTimeline() = runTest(dispatcher) {
        viewModel.select(Destination.Tuner)
        runCurrent()
        guard.answerLeave(false)
        runCurrent()
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
        assertTrue(guard.isPlaying)
    }

    @Test
    fun noPromptWhenStopped() = runTest(dispatcher) {
        guard.isPlaying = false
        viewModel.select(Destination.Tuner)
        runCurrent()
        assertEquals(0, guard.asked)
        assertEquals(Destination.Tuner, viewModel.uiState.value.selected)
    }

    @Test
    fun noPromptBetweenTheTimelineAndItsTrackSettings() = runTest(dispatcher) {
        val track = TrackId("t1")
        viewModel.openTrackSettings(track)
        assertEquals(TrackSettingsKey(track), viewModel.uiState.value.trackSettings)
        assertTrue(viewModel.back())
        runCurrent()
        assertEquals(0, guard.asked)
        assertNull(viewModel.uiState.value.trackSettings)
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
    }

    /** Feature 013 (spec FR-005; T106): playback is neither interrupted nor questioned between the Timeline and the master effects screen. */
    @Test
    fun noPromptBetweenTheTimelineAndTheMasterEffects() = runTest(dispatcher) {
        viewModel.openMasterEffects()
        runCurrent()
        assertEquals<NavKey?>(MasterEffectsKey, viewModel.uiState.value.nested)
        assertTrue(viewModel.back())
        runCurrent()
        assertEquals(0, guard.asked)
        assertNull(viewModel.uiState.value.nested)
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
    }

    /**
     * Feature 013 (spec FR-005, User Story 5 scenario 6; T106): with either nested screen on top, choosing another
     * destination while the project plays asks feature 009's question; "Keep playing" leaves the nested screen where it
     * is, "Stop and leave" drops it with the Timeline.
     */
    @Test
    fun leavingFromEitherNestedScreenWhilePlayingAsksTheQuestion() = runTest(dispatcher) {
        for (open in listOf<() -> Unit>({ viewModel.openMasterEffects() }, { viewModel.openTrackSettings(TrackId("t1")) })) {
            open()
            val nested = viewModel.uiState.value.nested
            val asked = guard.asked
            viewModel.select(Destination.Tuner)
            runCurrent()
            assertEquals(asked + 1, guard.asked)
            assertIs<DialogRequest.StopAndLeave>(viewModel.dialog.value)
            assertEquals(nested, viewModel.uiState.value.nested, "the question changes nothing yet")
            guard.answerLeave(false)
            runCurrent()
            assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
            assertEquals(nested, viewModel.uiState.value.nested, "\"Keep playing\" keeps the screen")
            viewModel.select(Destination.Tuner)
            runCurrent()
            guard.answerLeave(true)
            runCurrent()
            assertEquals(Destination.Tuner, viewModel.uiState.value.selected)
            assertNull(viewModel.uiState.value.nested)
            // Back on the Timeline for the other screen, playing again.
            viewModel.select(Destination.Timeline)
            guard.isPlaying = true
            runCurrent()
        }
    }

    @Test
    fun backOnTheTimelineIsNotConsumedAndNeverPrompts() = runTest(dispatcher) {
        assertFalse(viewModel.back())
        runCurrent()
        assertEquals(0, guard.asked)
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
    }

    @Test
    fun backToTheTimelineNeverPrompts() = runTest(dispatcher) {
        guard.isPlaying = false
        viewModel.select(Destination.Tuner)
        guard.isPlaying = true
        assertTrue(viewModel.back())
        runCurrent()
        assertEquals(0, guard.asked)
        assertEquals(Destination.Timeline, viewModel.uiState.value.selected)
    }

    @Test
    fun aSecondRequestWhileOneIsPendingIsIgnored() = runTest(dispatcher) {
        viewModel.select(Destination.Tuner)
        runCurrent()
        viewModel.select(Destination.Metronome)
        runCurrent()
        assertEquals(1, guard.asked)
        guard.answerLeave(true)
        runCurrent()
        assertEquals(Destination.Tuner, viewModel.uiState.value.selected)
    }

    @Test
    fun theBackStackIsAListOfNavKeys() = runTest(dispatcher) {
        viewModel.openTrackSettings(TrackId("t2"))
        val stack = viewModel.uiState.value.backStack
        assertEquals(2, stack.size, "the Timeline is the start destination, so its settings sit right above it")
        assertIs<DestinationKey>(stack[0])
        assertIs<TrackSettingsKey>(stack[1])
        assertFalse(viewModel.uiState.value.backStack.isEmpty())
    }
}
