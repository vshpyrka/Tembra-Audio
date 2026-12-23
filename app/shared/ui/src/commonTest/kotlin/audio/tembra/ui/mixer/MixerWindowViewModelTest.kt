package audio.tembra.ui.mixer

import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.core.project.Pan
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetRackOn
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.DemoProjectIds
import audio.tembra.data.projects.FakeDrumKitSource
import audio.tembra.data.projects.FakeProjectRepository
import audio.tembra.data.projects.WaveformOverview
import audio.tembra.data.timeline.FakeTimelinePreferences
import audio.tembra.engine.FakeAudioEngine
import audio.tembra.ui.automation.AutomationMessage
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.automation.ControlAutomationUi
import audio.tembra.ui.platform.FakeAudioRouteMonitor
import audio.tembra.ui.platform.FakeBackgroundPlaybackHost
import audio.tembra.ui.platform.FakeMicrophonePermission
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.platform.MicrophonePermissionStatus
import audio.tembra.ui.session.AppStartup
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.RecordingController
import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/**
 * The mixer window's ViewModel over the same session the timeline edits (feature 012, spec FR-021a; T101): its strips
 * follow the session's project and an edit made in the window is the document's edit (one undo step per settled drag),
 * metering is held while it lives, and the state ends when the project is gone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MixerWindowViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val demo = DemoProject.build(DemoProjectIds.fixed())
    private val drums = demo.tracks[0].id
    private val overview = WaveformOverview(channels = 1, frames = 512, completedBaseBuckets = 2, levels = emptyList())
    private val engine = FakeAudioEngine()
    private val repository = FakeProjectRepository(initial = listOf(demo))
    private val capabilities = FakeWindowCapabilities(multipleWindows = true)
    private val automationStore = AutomationViewStore()
    private val session = ProjectSession(
        repository = repository,
        audio = engine,
        metronome = engine,
        effects = engine,
        drums = engine,
        automation = engine,
        kits = FakeDrumKitSource(),
        preferences = FakeMetronomePreferences(),
        host = FakeBackgroundPlaybackHost(),
        recording = RecordingController(
            audio = engine,
            permission = FakeMicrophonePermission(MicrophonePermissionStatus.Granted),
            routes = FakeAudioRouteMonitor(),
            host = FakeBackgroundPlaybackHost(),
            preferences = FakeTimelinePreferences(),
            repository = repository,
            scope = scope,
            clock = { 0L },
            tokens = { "take-1" },
            mirrorIntervalMs = 100,
        ),
        armed = automationStore,
        scope = scope,
        overviewReader = { overview },
        ioDispatcher = dispatcher,
        endWatchIntervalMs = Long.MAX_VALUE, // the end-of-project watcher would keep virtual time from running dry
    )

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        try {
            block()
        } finally {
            Dispatchers.resetMain()
            scope.cancel()
        }
    }

    private fun TestScope.openDemo(): MixerWindowViewModel {
        scope.launch { repository.setOpen(demo.id) }
        runCurrent()
        AppStartup(session, repository, scope).start()
        advanceUntilIdle()
        val viewModel = MixerWindowViewModel(session, capabilities, automationStore)
        runCurrent()
        return viewModel
    }

    @Test
    fun theStripsFollowTheSessionAndAnEditInTheWindowIsTheDocumentsEdit() = test {
        val viewModel = openDemo()
        val state = viewModel.uiState.value
        assertTrue(state.open)
        assertEquals(listOf("Drums", "Bass", "Keys", "Pad"), state.strips.map { it.name })
        assertEquals(80, state.master.percent)
        assertEquals("setMetering(true)", engine.calls.last(), "the window holds a metering count while it lives")
        viewModel.toggleMute(drums)
        runCurrent()
        assertTrue(viewModel.uiState.value.strips[0].muted)
        assertFalse(viewModel.uiState.value.strips[0].audible)
        assertTrue(session.state.value.project!!.tracks[0].muted, "the timeline's document is the one edited")
    }

    @Test
    fun aFaderDragInTheWindowIsOneUndoStep() = test {
        val viewModel = openDemo()
        for (db in listOf(-1f, -2f, -3f)) viewModel.setGain(drums, GainDb(db))
        viewModel.gestureSettled()
        runCurrent()
        assertEquals(GainDb(-3f), viewModel.uiState.value.strips[0].gainDb)
        session.undo()
        runCurrent()
        assertEquals(GainDb.Unity, viewModel.uiState.value.strips[0].gainDb)
        assertFalse(session.state.value.canUndo, "the whole drag was one step")
    }

    @Test
    fun theStateEndsWhenTheProjectIsGone() = test {
        val viewModel = openDemo()
        assertTrue(viewModel.uiState.value.open)
        session.open(ProjectId("missing"))
        runCurrent()
        assertFalse(viewModel.uiState.value.open)
        assertTrue(viewModel.uiState.value.strips.isEmpty())
    }

    /**
     * Feature 013 (spec FR-059; T111, T125): the window's master strip shows the master's rack as the sheet's does, and
     * its "FX" asks the platform to bring the main window forward on the master effects screen.
     */
    @Test
    fun theMasterStripCarriesTheRacksCountsAndFxAsksTheCapabilities() = test {
        val viewModel = openDemo()
        assertEquals(0, viewModel.uiState.value.master.effects)
        assertFalse(viewModel.uiState.value.master.effectsSounding)
        session.edit(AddEffect(RackTarget.Master, EffectType.Compressor))
        runCurrent()
        assertEquals(1, viewModel.uiState.value.master.effects)
        assertTrue(viewModel.uiState.value.master.effectsSounding)
        session.edit(SetRackOn(RackTarget.Master, false))
        runCurrent()
        assertEquals(1, viewModel.uiState.value.master.effects, "the count stays while the rack is off")
        assertFalse(viewModel.uiState.value.master.effectsSounding, "nothing sounds while the rack is off")
        viewModel.openMasterEffects()
        assertEquals(1, capabilities.masterEffectsOpens)
    }

    /**
     * Feature 015 (spec FR-039; contracts/automation-ui.md §10): a strip whose pan follows a curve shows the curve's value
     * where the listener is, ten times a second while the project plays, as Timeline's rows do. The window has no other
     * reason to map its state again while the project plays, so without its own tick the knob stood still.
     */
    @Test
    fun aStripsValueFollowsItsCurveWhileTheProjectPlays() = test {
        val viewModel = openDemo()
        val pan = AutomationTarget.TrackPan(drums)
        // The pan goes from the centre at the start to hard right at beat 8.
        session.edit(AddAutomationPoint(pan, Beats(0.0)))
        session.edit(AddAutomationPoint(pan, Beats(8.0)))
        session.edit(MoveAutomationPoints(pan, 1, persistentListOf(AutomationPoint(Beats(8.0), 100f))))
        session.closeEditGroup()
        runCurrent()
        assertEquals(Pan(0), viewModel.uiState.value.strips[0].pan, "stopped at the start")

        session.play()
        runCurrent()
        assertTrue(session.state.value.isPlaying)
        // 124 BPM: beat 4 is 60 / 124 * 4 seconds in, half way up the curve.
        engine.nextTransport.audiblePositionSeconds = 4 * 60.0 / 124
        advanceTimeBy(MixerWindowViewModel.POLL_MILLIS)
        runCurrent()
        assertEquals(Pan(50), viewModel.uiState.value.strips[0].pan, "a tenth of a second on, at beat 4")
        engine.nextTransport.audiblePositionSeconds = 6 * 60.0 / 124
        advanceTimeBy(MixerWindowViewModel.POLL_MILLIS)
        runCurrent()
        assertEquals(Pan(75), viewModel.uiState.value.strips[0].pan, "and at beat 6")

        session.pause()
        runCurrent()
        val reads = engine.readTransportCount
        advanceTimeBy(10 * MixerWindowViewModel.POLL_MILLIS)
        runCurrent()
        assertEquals(reads, engine.readTransportCount, "nothing asks the engine for the place once the project has stopped")
    }


    // --- Automation on the strips' controls (feature 015, spec FR-008, FR-038; T066) -----------------------------------

    @Test
    fun eachStripCarriesItsVolumesAndItsPansAutomationAndTheWindowsCommandsArmThem() = test {
        val viewModel = openDemo()
        val volume = AutomationTarget.TrackVolume(drums)
        val pan = AutomationTarget.TrackPan(drums)
        for (strip in viewModel.uiState.value.strips) {
            assertEquals(ControlAutomationUi(AutomationTarget.TrackVolume(strip.id)), strip.volume)
            assertEquals(ControlAutomationUi(AutomationTarget.TrackPan(strip.id)), strip.panAutomation)
        }

        // "Record moves" from a strip's own menu in this window: the store is told, and the strip is marked.
        viewModel.automation.onArm(pan, true)
        runCurrent()
        assertTrue(automationStore.isArmed(pan))
        assertTrue(viewModel.uiState.value.strips[0].panAutomation.armed, "the armed pan is not marked on its strip")
        assertFalse(viewModel.uiState.value.strips[0].volume.armed)
        assertFalse(viewModel.uiState.value.strips[1].panAutomation.armed, "another strip's pan is marked")

        // "Show automation" leaves its request with the store for the Timeline in the main window; this window stays.
        viewModel.automation.onShow(volume)
        runCurrent()
        assertEquals(volume, automationStore.states.value.request?.target)
        assertTrue(viewModel.uiState.value.open, "the window closed for a request it only passes on")
    }

    /**
     * Spec FR-036 d: the window is handed the notice of a recorded pass as the main window is, and the one that says
     * first that it shows it does; its "Show" leaves the request for the Timeline. While the pass holds the fader's
     * curve the strip is marked by it (FR-035).
     */
    @Test
    fun theWindowIsHandedTheNoticeOfARecordedPassAndShowsItOnce() = test {
        val viewModel = openDemo()
        val volume = AutomationTarget.TrackVolume(drums)
        val received = mutableListOf<AutomationMessage>()
        backgroundScope.launch { viewModel.automationNotices.collect { received += it } }
        viewModel.automation.onArm(volume, true)
        runCurrent()
        assertFalse(viewModel.uiState.value.strips[0].volume.hasCurve)

        at(1.0)
        session.play()
        runCurrent()
        session.grip(volume)
        assertNull(session.edit(SetGain(drums, GainDb(-12f))))
        at(2.0)
        session.release(volume)
        runCurrent()
        assertTrue(viewModel.uiState.value.strips[0].volume.hasCurve, "the strip is not marked by the curve the pass holds")

        session.pause()
        runCurrent()
        val message = received.single()
        assertIs<AutomationNotice.Recorded>(message.notice)
        assertTrue(message.words.startsWith("Recorded: Volume"), message.words)
        assertEquals("Show", message.action)
        assertTrue(viewModel.automationNoticeShown(message.notice), "the window shows it")
        assertFalse(viewModel.automationNoticeShown(message.notice), "and the main window has nothing left to show")

        viewModel.automation.onNoticeAction(message.notice)
        runCurrent()
        assertEquals(volume, automationStore.states.value.request?.target)
        assertTrue(viewModel.uiState.value.open, "the window stays as it is")
    }

    /** The scripted engine is rendering [beats]. */
    private fun at(beats: Double) {
        val bpm = checkNotNull(session.state.value.project).tempo.bpm
        val frames = round(beats * 60.0 / bpm * SAMPLE_RATE).toLong()
        engine.nextTransport.sampleRate = SAMPLE_RATE
        engine.nextTransport.positionFrames = frames
        engine.nextTransport.positionBeats = beats
        engine.nextTransport.audiblePositionSeconds = frames.toDouble() / SAMPLE_RATE
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
    }
}
