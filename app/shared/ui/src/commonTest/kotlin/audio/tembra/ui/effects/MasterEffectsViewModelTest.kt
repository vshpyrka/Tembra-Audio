package audio.tembra.ui.effects

import androidx.compose.ui.unit.dp
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.Beats
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.rack
import audio.tembra.core.recording.MonitorState
import audio.tembra.engine.perf.AudioHealth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The master effects screen's state holder over the session and the fakes (feature 013, contracts/effects-session.md
 * "State holders"; spec FR-004, FR-005, FR-007, FR-015; T106): the master's rack, the transport bar shared with the
 * track settings screen, the history flags, and a screen that changes nothing of the recording by being shown or left.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MasterEffectsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val bed = RackTestSession(dispatcher)
    private val session = bed.session
    private val store = RackViewStore()
    private val drumsTrack = bed.project.tracks[0].id
    private lateinit var viewModel: MasterEffectsViewModel

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = MasterEffectsViewModel(session, store, FakeMetronomePreferences())
    }

    @AfterTest
    fun tearDown() {
        bed.close()
        Dispatchers.resetMain()
    }

    /** Opens the project with the screen on show; the screen is left before the test returns, so its position mirror ends. */
    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        bed.open(this)
        viewModel.screenVisible(true)
        try {
            block()
        } finally {
            viewModel.screenVisible(false)
            bed.close()  // a card left watched keeps the session reading, and `runTest` would wait for it for ever
        }
    }

    private fun TestScope.ui(): MasterEffectsUiState {
        runCurrent()
        return viewModel.uiState.value
    }

    private fun chain() = assertNotNull(session.state.value.project?.rack(RackTarget.Master)).chain

    @Test
    fun beforeAProjectIsReadTheRackIsTheMastersEmptyOne() {
        val state = MasterEffectsUiState()
        assertEquals(RackTarget.Master, state.rack.target)
        assertEquals("Master", state.rack.title)
        assertEquals("Master", state.rack.owner)
        assertEquals(emptyList(), state.rack.effects)
        assertFalse(state.transport.hasProject)
        assertEquals(state, viewModel.uiState.value.copy(transport = state.transport), "no project, no effects")
    }

    @Test
    fun theRackIsTheMastersTitledMasterAndFollowsTheProject() = test {
        assertEquals(RackTarget.Master, ui().rack.target)
        assertEquals("Master", ui().rack.title)
        assertEquals("Master", ui().rack.owner)
        assertEquals(emptyList(), ui().rack.effects)

        session.edit(AddEffect(RackTarget.Master, EffectType.Compressor))
        assertEquals(listOf("Compressor"), ui().rack.effects.map { it.name })

        viewModel.rackCallbacks.onAdd(EffectType.Reverb)
        assertEquals(listOf("Compressor", "Reverb"), ui().rack.effects.map { it.name })
        assertTrue(ui().rack.effects[1].open)
        assertEquals(listOf<EffectType?>(EffectType.Compressor, EffectType.Reverb), chain().map { it.type })
        assertEquals(listOf("createEffect(4)=2", "setRack(64,[1,2])"), bed.engine.calls.takeLast(2), "the master is the engine's target 64")
        assertEquals(emptyList(), session.state.value.project?.tracks?.flatMap { it.effects.chain }, "no track's rack is touched")
    }

    /** The transport bar's metronome button opens the Timeline's sheet here too: its state follows the session and its switch toggles the click. */
    @Test
    fun theMetronomeSheetsStateFollowsTheSessionAndItsSwitchTogglesTheClick() = test {
        runCurrent()
        assertEquals(false, viewModel.metronomeUi.value?.on)
        viewModel.metronome.toggle()
        runCurrent()
        assertEquals(true, viewModel.metronomeUi.value?.on)
        assertTrue(ui().transport.metronomeOn)
        viewModel.metronome.setTimeSignature(audio.tembra.core.metronome.TimeSignature.ThreeFour)
        runCurrent()
        assertEquals(audio.tembra.core.metronome.TimeSignature.ThreeFour, viewModel.metronomeUi.value?.signature)
    }

    @Test
    fun theTransportBarIsTheTrackSettingsScreens() = test {
        assertTrue(ui().transport.hasProject)
        assertEquals("00:00.00 / 00:30.96", ui().transport.readoutText)

        viewModel.playPause()
        assertEquals(PlaybackState.Playing, ui().transport.playback)
        viewModel.playPause()
        assertEquals(PlaybackState.Stopped(Beats.Zero), ui().transport.playback)

        viewModel.setMasterVolume(40)
        assertEquals(40, ui().transport.masterVolume)
        viewModel.toggleMetronome()
        assertTrue(ui().transport.metronomeOn)

        viewModel.stepBar(1)
        runCurrent()
        assertNotEquals(PlaybackState.Stopped(Beats.Zero), ui().transport.playback, "one bar on")
        viewModel.skipToStart()
        runCurrent()
        assertEquals(PlaybackState.Stopped(Beats.Zero), ui().transport.playback)
    }

    @Test
    fun theHistoryFlagsAreTheProjectsOneHistory() = test {
        assertFalse(ui().canUndo)
        assertFalse(ui().canRedo)

        viewModel.rackCallbacks.onAdd(EffectType.Distortion)
        val id = chain().single().id
        viewModel.rackCallbacks.onAdjust(id, DistortionSettings(drive = 0.6f))
        viewModel.rackCallbacks.onSettled()
        assertTrue(ui().canUndo)
        assertTrue(ui().rack.canUndo)
        assertFalse(ui().canRedo)

        viewModel.rackCallbacks.onUndo()
        assertEquals(DistortionSettings(), chain().single().settings)
        assertTrue(ui().canRedo)
        assertTrue(ui().rack.canRedo)
        viewModel.rackCallbacks.onRedo()
        assertEquals(DistortionSettings(drive = 0.6f), chain().single().settings)
        assertFalse(ui().canRedo)
    }

    /** 010 FR-001 and FR-022, which spec FR-005 gives this screen: the arm, the monitoring and a running take are the session's, not a screen's. */
    @Test
    fun openingAndLeavingTheScreenChangesNeitherTheArmTheMonitoringNorARunningTake() = runTest(dispatcher) {
        bed.open(this)
        bed.routes.plugHeadphones()
        runCurrent()
        session.arm(drumsTrack)
        runCurrent()
        session.toggleMonitor()
        runCurrent()
        assertEquals(drumsTrack, session.state.value.recording.armedTrack)
        assertEquals(MonitorState.On, session.state.value.recording.monitor)

        viewModel.screenVisible(true)
        runCurrent()
        viewModel.rackCallbacks.onAdd(EffectType.Reverb)
        viewModel.screenVisible(false)
        runCurrent()
        assertEquals(drumsTrack, session.state.value.recording.armedTrack)
        assertEquals(MonitorState.On, session.state.value.recording.monitor)

        viewModel.screenVisible(true)
        viewModel.record()
        runCurrent()
        advanceTimeBy(101)
        runCurrent()
        assertTrue(session.state.value.recording.takeRunning, "Record on the screen's bar starts the take: ${session.state.value.recording.phase}")
        assertFalse(viewModel.uiState.value.canUndo, "the history is closed while the take runs")
        assertFalse(viewModel.uiState.value.transport.seekEnabled)
        viewModel.screenVisible(false)
        runCurrent()

        val again = MasterEffectsViewModel(session, store, FakeMetronomePreferences())
        again.screenVisible(true)
        runCurrent()
        again.screenVisible(false)
        runCurrent()
        assertTrue(session.state.value.recording.takeRunning)
        assertEquals(drumsTrack, session.state.value.recording.armedTrack)
        assertEquals(MonitorState.On, session.state.value.recording.monitor)
        bed.close()
    }

    /** Every message the ViewModel hands the screen from here on, in order. */
    private fun TestScope.messages(): List<RackMessage> {
        val seen = mutableListOf<RackMessage>()
        backgroundScope.launch { viewModel.messages.collect { seen += it } }
        runCurrent()
        return seen
    }

    @Test
    fun theScreensMessagesAreTheRemovalWithItsUndoAndTheStepsThatAreNotTheMasters() = test {
        val seen = messages()
        viewModel.rackCallbacks.onAdd(EffectType.Reverb)
        viewModel.rackCallbacks.onRemove(chain().single().id)
        runCurrent()
        val removed = assertIs<RackMessage.Removed>(seen.single())
        assertEquals("Reverb removed", viewModel.messageText(removed))
        removed.undo()
        runCurrent()
        assertEquals(1, chain().size)
        assertEquals(1, seen.size, "the master's own steps are on show")

        session.edit(AddEffect(RackTarget.Track(drumsTrack), EffectType.Delay))
        viewModel.rackCallbacks.onUndo()
        runCurrent()
        assertEquals("Undone: Delay, Drums", viewModel.messageText(seen.last()))
        viewModel.rackCallbacks.onRedo()
        runCurrent()
        assertEquals("Redone: Delay, Drums", viewModel.messageText(seen.last()))
        assertEquals(3, seen.size)
    }

    @Test
    fun theOverloadNoticeReachesTheScreenInFrontAndIsShownOnce() = test {
        val seen = messages()
        viewModel.rackCallbacks.onAdd(EffectType.Compressor)
        fun health(underRuns: Int) = AudioHealth(callbacks = 1, lastMicros = 0, maxMicros = 0, overBudget = 0, xruns = underRuns, realtime = true)
        session.audioHealthRead(health(0))
        session.audioHealthRead(health(3))
        runCurrent()

        assertEquals(listOf<RackMessage>(RackMessage.Overloaded), seen)
        assertEquals(EffectsCopy.overload(hasDrums = false), viewModel.messageText(seen.single()))
        viewModel.overloadNoticeShown()
        runCurrent()
        assertFalse(session.state.value.effectsOverloaded)
        assertEquals(1, seen.size)
    }

    @Test
    fun theScreenOpenedAgainStartsWhereItsRackWasLastScrolledTo() = test {
        assertEquals(0, viewModel.rackScroll)
        viewModel.rackScrolled(512)
        viewModel.screenVisible(false)

        val again = MasterEffectsViewModel(session, store, FakeMetronomePreferences())
        assertEquals(512, again.rackScroll)
    }

    @Test
    fun theHostsLayoutAndACardsReadingSlotReachTheRack() = test {
        viewModel.rackLayout(RackLayout.from(width = 360.dp, height = 800.dp))
        viewModel.rackCallbacks.onAdd(EffectType.Delay)
        viewModel.rackCallbacks.onAdd(EffectType.Compressor)
        assertEquals(listOf(false, true), ui().rack.effects.map { it.open })

        val compressor = chain()[1].id
        viewModel.watchEffect(compressor)
        assertEquals(0, ui().rack.effects[1].watchSlot)
        viewModel.unwatchEffect(compressor)
        assertEquals(EffectUi.NO_WATCH, ui().rack.effects[1].watchSlot)
    }

    @Test
    fun leavingTheScreenEndsARunOfStepsAndTheRequestToShowACard() = test {
        viewModel.rackCallbacks.onAdd(EffectType.Distortion)
        val id = chain().single().id
        assertTrue(ui().rack.effects.single().reveal != 0)
        viewModel.rackCallbacks.onAdjust(id, DistortionSettings(drive = 0.5f))
        viewModel.rackCallbacks.onStepSettled()

        viewModel.screenVisible(false)
        assertEquals(0, ui().rack.effects.single().reveal)
        viewModel.rackCallbacks.onAdjust(id, DistortionSettings(drive = 0.6f))
        session.undo()
        assertEquals(DistortionSettings(drive = 0.5f), chain().single().settings, "the run ended with the screen")
    }
}
