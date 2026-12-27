package audio.tembra.ui.mixer

import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.automation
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
import audio.tembra.ui.automation.AutomationMark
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

    // --- A hand on a strip's control (feature 015, spec FR-041; contracts/document-and-session.md §5 rule 6) -----------

    private fun project() = checkNotNull(session.state.value.project)

    private fun storedDrums() = project().tracks.first { it.id == drums }

    /** Whether [target] has its curve and follows it. */
    private fun follows(target: AutomationTarget): Boolean = checkNotNull(project().automation(target)) { "$target has no curve" }.on

    /** The drums' volume on a curve that falls from where it rests at the start to 12 dB under unity at beat 4. */
    private fun TestScope.volumeOnAFallingCurve(): AutomationTarget {
        val volume = AutomationTarget.TrackVolume(drums)
        session.edit(AddAutomationPoint(volume, Beats(0.0)))
        session.edit(AddAutomationPoint(volume, Beats(4.0)))
        session.edit(MoveAutomationPoints(volume, 1, persistentListOf(AutomationPoint(Beats(4.0), -12f))))
        session.closeEditGroup()
        runCurrent()
        return volume
    }

    /**
     * A touch that reports the gain a strip's fader shows already is no edit (rule 6): no step of the history, nothing
     * switched off and nothing said, also where the gain on show is the curve's at the playhead and not the stored one.
     * The fader's smallest step from there is a move: it is stored and the volume is handed over.
     */
    @Test
    fun aGainTheFaderShowsAlreadyIsNoEditAndATenthOfADecibelFromItIsOne() = test {
        val viewModel = openDemo()
        val volume = volumeOnAFallingCurve()
        session.seek(Beats(4.0))
        runCurrent()
        assertEquals(GainDb(-12f), viewModel.uiState.value.strips[0].gainDb, "the case's own ground: the fader does not show the curve's value at the playhead")
        assertEquals(GainDb.Unity, storedDrums().gainDb, "the case's own ground: the stored gain is the one on show")
        val step = session.state.value.historyStep

        viewModel.setGain(drums, GainDb(-12f))
        viewModel.gestureSettled()
        runCurrent()
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
        assertTrue(follows(volume), "a touch that changed nothing switched the automation off")
        assertNull(session.state.value.automationNotice, "a touch that changed nothing was said to have switched the automation off")

        viewModel.setGain(drums, GainDb(-11.9f))
        viewModel.gestureSettled()
        runCurrent()
        assertEquals(GainDb(-11.9f), storedDrums().gainDb, "a tenth of a decibel, the fader's smallest step, was not stored")
        assertFalse(follows(volume), "the fader's move left the volume with its curve")
        assertEquals(GainDb(-11.9f), viewModel.uiState.value.strips[0].gainDb)
    }

    /**
     * The same for a strip's pan, in the pan's own unit: the knob shows whole percent, so a touch is held against the
     * curve's value at the playhead as the knob shows it. One percent from there is a move.
     */
    @Test
    fun aPanTheKnobShowsAlreadyIsNoEditAndOnePercentFromItIsOne() = test {
        val viewModel = openDemo()
        val pan = AutomationTarget.TrackPan(drums)
        // The pan goes from the centre at the start to 40 % right at beat 4; the playhead stops halfway.
        session.edit(AddAutomationPoint(pan, Beats(0.0)))
        session.edit(AddAutomationPoint(pan, Beats(4.0)))
        session.edit(MoveAutomationPoints(pan, 1, persistentListOf(AutomationPoint(Beats(4.0), 40f))))
        session.closeEditGroup()
        session.seek(Beats(2.0))
        runCurrent()
        assertEquals(Pan(20), viewModel.uiState.value.strips[0].pan, "the case's own ground: halfway up the curve the knob does not show 20 % right")
        assertEquals(Pan.Centre, storedDrums().pan, "the case's own ground: the stored pan is the one on show")
        val step = session.state.value.historyStep

        viewModel.setPan(drums, Pan(20))
        viewModel.gestureSettled()
        runCurrent()
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
        assertTrue(follows(pan), "a touch that changed nothing switched the automation off")

        viewModel.setPan(drums, Pan(21))
        viewModel.gestureSettled()
        runCurrent()
        assertEquals(Pan(21), storedDrums().pan, "one percent, the knob's smallest step, was not stored")
        assertFalse(follows(pan), "the knob's move left the pan with its curve")
    }

    /** Where no curve is followed the value on show is the stored one: the same gain and the same pan again are no step. */
    @Test
    fun theStoredGainAndPanAgainAreNoStepOfTheHistory() = test {
        val viewModel = openDemo()
        val step = session.state.value.historyStep
        viewModel.setGain(drums, storedDrums().gainDb)
        viewModel.setPan(drums, storedDrums().pan)
        viewModel.gestureSettled()
        runCurrent()
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
        assertFalse(session.state.value.canUndo, "a touch that changed nothing is a step of the history")
    }

    /**
     * Rule 6 is for a setting that is not being written (spec FR-041). While the project plays, every report of an
     * armed setting's control is a sample of the pass (spec FR-032), also the gain the strip showed before the hand
     * came, which it composes all through the stretch: a hand that takes the fader away and back to where it stood has
     * written both moves.
     */
    @Test
    fun everyReportOfAnArmedSettingsControlIsThePassesWhileTheProjectPlays() = test {
        val viewModel = openDemo()
        val volume = AutomationTarget.TrackVolume(drums)
        viewModel.automation.onArm(volume, true)
        runCurrent()
        at(1.0)
        session.play()
        runCurrent()
        session.grip(volume)
        at(1.5)
        viewModel.setGain(drums, GainDb(-12f))
        at(2.0)
        assertEquals(GainDb.Unity, storedDrums().gainDb, "the case's own ground: a move of the pass changed the stored gain")
        viewModel.setGain(drums, GainDb.Unity)
        at(3.0)
        session.release(volume)
        session.pause()
        runCurrent()

        val written = checkNotNull(project().automation(volume)) { "the pass wrote no curve" }.points
        assertTrue(written.any { it.value in -12.01f..-11.99f }, "the move away was not written: $written")
        assertEquals(0f, written.last().value, 0.01f, "the return to where the fader stood was not written: $written")
    }

    /**
     * Spec FR-041: a fader moved by hand hands its volume over, and the window, in front, is handed the session's
     * notice of it as it is handed a recorded pass's. Its "Turn on" switches the automation on again, as a step of its
     * own that leaves the hand's value stored; undoing the hand's move brings the value and the switch back together.
     */
    @Test
    fun theWindowIsHandedTheNoticeOfAHandedOverSettingAndItsTurnOnSwitchesTheAutomationOnAgain() = test {
        val viewModel = openDemo()
        val volume = volumeOnAFallingCurve()
        val received = mutableListOf<AutomationMessage>()
        backgroundScope.launch { viewModel.automationNotices.collect { received += it } }
        runCurrent()
        assertTrue(received.isEmpty(), "drawing a curve is not a hand on a control")

        viewModel.setGain(drums, GainDb(-3f))
        viewModel.gestureSettled()
        runCurrent()
        assertFalse(follows(volume))
        val message = received.single()
        val notice = assertIs<AutomationNotice.HandedOver>(message.notice)
        assertEquals(listOf(volume), notice.targets.toList())
        assertEquals("Automation off: Volume, Drums", message.words)
        assertEquals("Turn on", message.action)
        assertTrue(viewModel.automationNoticeShown(notice), "the window shows it")

        viewModel.automation.onNoticeAction(notice)
        runCurrent()
        assertTrue(follows(volume), "\"Turn on\" did not switch the automation on again")
        assertEquals(GainDb(-3f), storedDrums().gainDb, "\"Turn on\" took the hand's value back")
        assertEquals(1, received.size, "\"Turn on\" says nothing itself")

        session.undo()
        runCurrent()
        assertFalse(follows(volume), "\"Turn on\" was not a step of its own")
        assertEquals(GainDb(-3f), storedDrums().gainDb)
        session.undo()
        runCurrent()
        assertTrue(follows(volume), "undoing the hand's move did not bring the switch back")
        assertEquals(GainDb.Unity, storedDrums().gainDb, "undoing the hand's move did not bring the value back")
    }

    // --- The master's volume (feature 015, spec FR-006, FR-008, FR-039, FR-041) -------------------------------------------

    private val master = AutomationTarget.MasterVolume

    /** The master volume on a curve that falls from where it rests at the start, 80 %, to 40 % at beat 4. */
    private fun TestScope.masterOnAFallingCurve() {
        session.edit(AddAutomationPoint(master, Beats(0.0)))
        session.edit(AddAutomationPoint(master, Beats(4.0)))
        session.edit(MoveAutomationPoints(master, 1, persistentListOf(AutomationPoint(Beats(4.0), 40f))))
        session.closeEditGroup()
        runCurrent()
    }

    /**
     * Spec FR-008, FR-039: the master strip carries what its fader needs for its mark and its menu, from the same
     * store as the tracks' strips, and the window's commands arm the master volume, switch its curve and leave the
     * request to show it.
     */
    @Test
    fun theMasterStripCarriesItsVolumesAutomationAndTheWindowsCommandsArmAndSwitchIt() = test {
        val viewModel = openDemo()
        assertEquals(ControlAutomationUi(master), viewModel.uiState.value.master.volume)

        viewModel.automation.onArm(master, true)
        runCurrent()
        assertTrue(automationStore.isArmed(master))
        assertEquals(ControlAutomationUi(master, armed = true), viewModel.uiState.value.master.volume, "the armed master volume is not marked on its strip")
        assertFalse(viewModel.uiState.value.strips[0].volume.armed, "a track's volume is marked with the master's")
        viewModel.automation.onArm(master, false)
        runCurrent()

        masterOnAFallingCurve()
        assertEquals(ControlAutomationUi(master, mark = AutomationMark.On, hasCurve = true, on = true), viewModel.uiState.value.master.volume)
        viewModel.automation.onSetOn(master, false)
        runCurrent()
        assertEquals(ControlAutomationUi(master, mark = AutomationMark.Off, hasCurve = true, on = false), viewModel.uiState.value.master.volume)

        // "Show automation" from the master's fader leaves its request for the Timeline, as a strip's does.
        viewModel.automation.onShow(master)
        runCurrent()
        assertEquals(master, automationStore.states.value.request?.target)
        assertTrue(viewModel.uiState.value.open, "the window closed for a request it only passes on")
    }

    /**
     * Spec FR-039: the master's fader shows the curve's value where the listener is, as a strip's fader does, stopped
     * and ten times a second while the project plays; the stored volume stays what it was.
     */
    @Test
    fun theMasterFaderShowsItsCurvesValueAtThePlayheadAndFollowsItWhileTheProjectPlays() = test {
        val viewModel = openDemo()
        masterOnAFallingCurve()
        assertEquals(80, viewModel.uiState.value.master.percent, "stopped at the start")
        session.seek(Beats(4.0))
        runCurrent()
        assertEquals(40, viewModel.uiState.value.master.percent, "stopped where the curve ends")
        session.seek(Beats(0.0))
        runCurrent()

        session.play()
        runCurrent()
        assertTrue(session.state.value.isPlaying)
        // 124 BPM: beat 2 is 60 / 124 * 2 seconds in, half way down the curve.
        engine.nextTransport.audiblePositionSeconds = 2 * 60.0 / 124
        advanceTimeBy(MixerWindowViewModel.POLL_MILLIS)
        runCurrent()
        assertEquals(60, viewModel.uiState.value.master.percent, "a tenth of a second on, at beat 2")
        assertEquals(80, project().masterVolume.value, "the stored volume moved with the curve")

        session.pause()
        runCurrent()
    }

    /**
     * Rule 6 for the master's fader: the percent it shows already is no edit, also where it is the curve's at the
     * playhead and not the stored one. One percent from there, the fader's smallest step, is a move: it is stored and
     * the session hands the master volume over.
     */
    @Test
    fun aMasterVolumeTheFaderShowsAlreadyIsNoEditAndOnePercentFromItIsOne() = test {
        val viewModel = openDemo()
        masterOnAFallingCurve()
        session.seek(Beats(2.0))
        runCurrent()
        assertEquals(60, viewModel.uiState.value.master.percent, "the case's own ground: halfway down the curve the fader does not show 60 %")
        assertEquals(80, project().masterVolume.value, "the case's own ground: the stored volume is the one on show")
        val step = session.state.value.historyStep

        viewModel.setMasterVolume(60)
        viewModel.gestureSettled()
        runCurrent()
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
        assertTrue(follows(master), "a touch that changed nothing switched the automation off")
        assertNull(session.state.value.automationNotice, "a touch that changed nothing was said to have switched the automation off")

        viewModel.setMasterVolume(59)
        viewModel.gestureSettled()
        runCurrent()
        assertEquals(59, project().masterVolume.value, "one percent, the fader's smallest step, was not stored")
        assertFalse(follows(master), "the fader's move left the master volume with its curve")
        assertEquals(59, viewModel.uiState.value.master.percent)
        assertEquals(AutomationMark.Off, viewModel.uiState.value.master.volume.mark)
    }

    /**
     * Rule 6's deciding case for the master's fader: a report is held against the percent on show, never against the
     * stored one. The stored volume, reported while the fader shows the curve's other value at the playhead, is a move
     * of the hand although it changes nothing of what is stored: the session hands the master volume over, the stored
     * volume is the one reported, and the window is handed one notice of it.
     */
    @Test
    fun theStoredMasterVolumeReportedWhileTheFaderShowsTheCurvesHandsItOver() = test {
        val viewModel = openDemo()
        masterOnAFallingCurve()
        session.seek(Beats(2.0))
        runCurrent()
        assertEquals(60, viewModel.uiState.value.master.percent, "the case's own ground: halfway down the curve the fader does not show 60 %")
        assertEquals(80, project().masterVolume.value, "the case's own ground: the stored volume is the one on show")
        val received = mutableListOf<AutomationMessage>()
        backgroundScope.launch { viewModel.automationNotices.collect { received += it } }
        runCurrent()

        viewModel.setMasterVolume(80)
        viewModel.gestureSettled()
        runCurrent()
        assertFalse(follows(master), "the stored volume, reported while the curve's was on show, left the master volume with its curve")
        assertEquals(80, project().masterVolume.value, "the stored volume is not the one the hand reported")
        assertEquals(80, viewModel.uiState.value.master.percent, "the fader does not show the volume the hand reported")
        assertEquals(AutomationMark.Off, viewModel.uiState.value.master.volume.mark)
        val notice = assertIs<AutomationNotice.HandedOver>(received.single().notice)
        assertEquals(listOf<AutomationTarget>(master), notice.targets.toList())
    }

    /** Where the master volume follows no curve the value on show is the stored one: the same percent again is no step. */
    @Test
    fun theStoredMasterVolumeAgainIsNoStepOfTheHistory() = test {
        val viewModel = openDemo()
        val step = session.state.value.historyStep
        viewModel.setMasterVolume(project().masterVolume.value)
        viewModel.gestureSettled()
        runCurrent()
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
        assertFalse(session.state.value.canUndo, "a touch that changed nothing is a step of the history")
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
