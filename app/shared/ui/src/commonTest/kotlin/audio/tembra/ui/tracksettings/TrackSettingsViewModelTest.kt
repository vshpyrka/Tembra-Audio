package audio.tembra.ui.tracksettings

import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.scale
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.core.project.Pan
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.SetAutomationOn
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.rack
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.DemoProjectIds
import audio.tembra.data.projects.FakeDrumKitSource
import audio.tembra.data.projects.FakeProjectRepository
import audio.tembra.data.projects.WaveformOverview
import audio.tembra.data.timeline.FakeTimelinePreferences
import audio.tembra.engine.FakeAudioEngine
import audio.tembra.engine.perf.AudioHealth
import audio.tembra.ui.automation.AutomationController
import audio.tembra.ui.automation.AutomationCopy
import audio.tembra.ui.automation.AutomationMark
import audio.tembra.ui.automation.AutomationMessage
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.automation.ControlAutomationUi
import audio.tembra.ui.effects.EffectUi
import audio.tembra.ui.effects.EffectsCopy
import audio.tembra.ui.effects.RackLayout
import audio.tembra.ui.effects.RackMessage
import audio.tembra.ui.effects.RackUi
import audio.tembra.ui.effects.RackViewStore
import audio.tembra.ui.pads.PadsViewStore
import audio.tembra.ui.platform.FakeAudioRouteMonitor
import audio.tembra.ui.platform.FakeBackgroundPlaybackHost
import audio.tembra.ui.platform.FakeMicrophonePermission
import audio.tembra.ui.platform.MicrophonePermissionStatus
import audio.tembra.ui.session.AppStartup
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.RecordingController
import audio.tembra.ui.transport.RecordButtonState
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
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
 * The track-settings form over the session and the fakes (spec FR-020, FR-023 to FR-025, FR-041, FR-042; T091), and
 * since feature 013 the track's rack in its state, the history flags, the section asked into view and what the host
 * tells the rack (013 T081).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrackSettingsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val demo = DemoProject.build(DemoProjectIds.fixed())
    private val drumsTrack = demo.tracks[0].id
    private val overview = WaveformOverview(channels = 1, frames = 512, completedBaseBuckets = 2, levels = emptyList())
    private val engine = FakeAudioEngine()
    private val repository = FakeProjectRepository(initial = listOf(demo))
    /** The application's one automation store (feature 015): the session's armed settings and what the form's controls show. */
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
    private val store = RackViewStore()
    private val bassTrack = demo.tracks[1].id
    private val drumsRack = RackTarget.Track(drumsTrack)
    private val bassRack = RackTarget.Track(bassTrack)
    private lateinit var viewModel: TrackSettingsViewModel

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = TrackSettingsViewModel(session, store, FakeMetronomePreferences(), PadsViewStore(), automationStore)
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            viewModel.screenVisible(false)
        }
    }

    /** Recording tests cancel the session scope at the end: the controller's 10 Hz mirror never idles while a track is armed. */
    private fun recordingTest(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            viewModel.screenVisible(false)
            scope.cancel()
        }
    }

    private fun TestScope.ui(): TrackSettingsUiState {
        runCurrent()
        return viewModel.uiState.value
    }

    private fun TestScope.openDrums(trackId: TrackId = drumsTrack) {
        scope.launch { repository.setOpen(demo.id) }
        runCurrent()
        AppStartup(session, repository, scope).start()
        advanceUntilIdle()
        viewModel.open(trackId)
        viewModel.screenVisible(true)
        runCurrent()
    }

    private fun trackName(): String? = session.state.value.project?.tracks?.firstOrNull { it.id == drumsTrack }?.name

    @Test
    fun theTransportsRecordStateFollowsTheSessionsRecordingPhase() = recordingTest {
        openDrums()
        assertEquals(RecordButtonState.Idle, ui().transport.record)
        assertTrue(ui().transport.seekEnabled)
        assertEquals(-1, ui().transport.countInBeatsLeft)
        session.arm(drumsTrack)
        runCurrent()
        viewModel.record()
        runCurrent()
        advanceTimeBy(101)
        runCurrent()
        val transport = ui().transport
        assertTrue(session.state.value.recording.takeRunning, "a take should run: ${session.state.value.recording.phase}")
        assertFalse(transport.seekEnabled)
        assertTrue(transport.record == RecordButtonState.CountIn || transport.record == RecordButtonState.Recording, "record: ${transport.record}")
    }

    @Test
    fun theFieldsComeFromTheSessionsTrack() = test {
        openDrums()
        val state = ui()
        assertEquals(drumsTrack, state.trackId)
        assertEquals("Drums", state.name)
        assertEquals("Drums", state.nameField)
        assertEquals(InstrumentLabel.Drums, state.label)
        assertEquals(0, state.colorIndex)
        assertEquals(GainDb.Unity, state.gainDb)
        assertFalse(state.muted)
        assertFalse(state.soloed)
        assertFalse(state.closed)
        assertEquals("00:00.00 / 00:30.96", state.transport.readoutText)
        assertTrue(state.transport.hasProject)
    }

    @Test
    fun theNameCommitsAsOneEditAndBlankFallsBackToTrackN() = test {
        openDrums()
        viewModel.editName("Kick")
        assertEquals("Kick", ui().nameField, "the draft shows while typing")
        assertEquals("Drums", trackName(), "nothing is edited until the field commits")
        viewModel.commitName()
        assertEquals("Kick", trackName())
        assertNull(ui().nameDraft)
        assertTrue(session.state.value.canUndo)
        viewModel.editName("   ")
        viewModel.commitName()
        assertEquals("Track 1", trackName())
        viewModel.editName("x".repeat(60))
        assertEquals(40, ui().nameField.length, "the draft is cut at 40 characters")
    }

    @Test
    fun theDraftTravelsThroughTheSessionToTheOtherForm() = test {
        openDrums()
        viewModel.editName("Ki")
        assertEquals("Ki", session.settingsDraft.value?.name)
        val other = TrackSettingsViewModel(session, store, FakeMetronomePreferences(), PadsViewStore(), automationStore)
        other.open(drumsTrack)
        runCurrent()
        assertEquals("Ki", other.uiState.value.nameField, "the inline form takes over the typed name")
        other.commitName()
        assertEquals("Ki", trackName())
        assertNull(session.settingsDraft.value)
    }

    /** Feature 012 (spec FR-005, FR-007; T069): the slider's steps coalesce until the release, then a new step begins. */
    @Test
    fun panIsOneEditPerSliderGesture() = test {
        openDrums()
        assertEquals(Pan.Centre, ui().pan)
        viewModel.setPan(Pan(20))
        viewModel.setPan(Pan(40))
        assertEquals(Pan(40), ui().pan)
        assertEquals("setPan(0,0.4)", engine.calls.last())
        viewModel.panSettled()
        viewModel.setPan(Pan(50))
        session.undo()
        assertEquals(Pan(40), ui().pan, "the settled run stays as one step")
        session.undo()
        assertEquals(Pan.Centre, ui().pan)
    }

    @Test
    fun labelGainMuteAndSoloAreEachOneEdit() = test {
        openDrums()
        viewModel.setLabel(InstrumentLabel.Guitar)
        assertEquals(InstrumentLabel.Guitar, ui().label)
        viewModel.setLabel(null)
        assertNull(ui().label)
        assertEquals("None", ui().labelText)
        viewModel.setGain(GainDb(-6f))
        assertEquals(GainDb(-6f), ui().gainDb)
        assertEquals("setTrack(0,0.501,true)", engine.calls.last())
        viewModel.setMuted(true)
        assertTrue(ui().muted)
        viewModel.setSoloed(true)
        assertTrue(ui().soloed)
        session.undo()
        assertFalse(ui().soloed, "the solo was the last edit")
        session.undo()
        assertFalse(ui().muted)
    }

    @Test
    fun deleteAsksThenClosesTheForm() = test {
        openDrums()
        viewModel.requestDelete()
        assertTrue(ui().confirmDelete)
        viewModel.dismissDelete()
        assertFalse(ui().confirmDelete)
        assertEquals(4, session.state.value.project?.tracks?.size)
        viewModel.requestDelete()
        viewModel.confirmDelete()
        val state = ui()
        assertTrue(state.closed)
        assertFalse(state.confirmDelete)
        assertEquals(3, session.state.value.project?.tracks?.size)
    }

    @Test
    fun anUnknownTrackCloses() = test {
        openDrums(TrackId("gone"))
        assertTrue(ui().closed)
    }

    @Test
    fun theTransportBarWorksFromTheNestedScreen() = test {
        openDrums()
        viewModel.playPause()
        assertEquals(PlaybackState.Playing, ui().transport.playback)
        viewModel.playPause()
        assertEquals(PlaybackState.Stopped(audio.tembra.core.project.Beats.Zero), ui().transport.playback)
        viewModel.setMasterVolume(40)
        assertEquals(40, ui().transport.masterVolume)
        viewModel.toggleMetronome()
        assertTrue(ui().transport.metronomeOn)
    }

    /** The transport bar's metronome button opens the Timeline's sheet here too: its state follows the session and its switch toggles the click. */
    @Test
    fun theMetronomeSheetsStateFollowsTheSessionAndItsSwitchTogglesTheClick() = test {
        openDrums()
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

    // --- The rack (feature 013, contracts/effects-session.md "State holders"; T081) ------------------------------------

    private fun TestScope.rack(): RackUi = assertNotNull(ui().rack, "an open track has a rack")

    private fun chain(target: RackTarget = drumsRack) = assertNotNull(session.state.value.project?.rack(target)).chain

    @Test
    fun noTrackNoRack() = test {
        assertNull(ui().rack)
        assertNull(TrackSettingsUiState().rack)
        assertEquals(RackUi(drumsRack), TrackSettingsUiState(trackId = drumsTrack).rack, "a state built for a track starts with that track's empty rack")
    }

    @Test
    fun theRackFollowsTheProject() = test {
        openDrums()
        assertEquals(drumsRack, rack().target)
        assertEquals("Effects", rack().title)
        assertEquals("Drums", rack().owner)
        assertEquals(emptyList(), rack().effects)

        session.edit(AddEffect(drumsRack, EffectType.Distortion))
        assertEquals(listOf("Distortion"), rack().effects.map { it.name })
        assertFalse(rack().effects.single().open, "an effect that arrives from elsewhere is collapsed")

        viewModel.rackCallbacks.onAdd(EffectType.Delay)
        assertEquals(listOf("Distortion", "Delay"), rack().effects.map { it.name })
        assertTrue(rack().effects[1].open)
        assertEquals(listOf<EffectType?>(EffectType.Distortion, EffectType.Delay), chain().map { it.type })

        session.undo()
        assertEquals(listOf("Distortion"), rack().effects.map { it.name })
    }

    @Test
    fun theHistoryFlagsAreTheSessionsAndTheRacks() = test {
        openDrums()
        assertFalse(ui().canUndo)
        assertFalse(ui().canRedo)

        viewModel.rackCallbacks.onAdd(EffectType.Reverb)
        assertTrue(ui().canUndo)
        assertFalse(ui().canRedo)
        assertTrue(rack().canUndo)

        viewModel.rackCallbacks.onUndo()
        assertFalse(ui().canUndo)
        assertTrue(ui().canRedo)
        assertTrue(rack().canRedo)
        assertEquals(emptyList(), chain())
    }

    @Test
    fun theHistoryIsClosedWhileATakeRuns() = recordingTest {
        openDrums()
        viewModel.rackCallbacks.onAdd(EffectType.Reverb)
        viewModel.rackCallbacks.onAdd(EffectType.Delay)
        viewModel.rackCallbacks.onUndo()
        assertTrue(ui().canUndo)
        assertTrue(ui().canRedo)

        session.arm(drumsTrack)
        runCurrent()
        viewModel.record()
        runCurrent()
        advanceTimeBy(101)
        assertTrue(session.state.value.recording.takeRunning)
        assertFalse(ui().canUndo)
        assertFalse(ui().canRedo)
        viewModel.rackCallbacks.onUndo()
        viewModel.rackCallbacks.onRedo()
        assertEquals(1, chain().size)
    }

    @Test
    fun aKnobGestureIsOneUndoStep() = test {
        openDrums()
        viewModel.rackCallbacks.onAdd(EffectType.Distortion)
        val id = chain().single().id
        val callbacks = viewModel.rackCallbacks

        callbacks.onHeld(true)
        callbacks.onAdjust(id, DistortionSettings(drive = 0.4f))
        callbacks.onAdjust(id, DistortionSettings(drive = 0.5f))
        callbacks.onAdjust(id, DistortionSettings(drive = 0.6f))
        assertTrue(rack().effects.single().held)
        callbacks.onSettled()
        callbacks.onHeld(false)
        assertEquals(DistortionSettings(drive = 0.6f), rack().effects.single().settings)
        assertEquals("Custom", rack().effects.single().caption)
        assertFalse(rack().effects.single().held)

        callbacks.onUndo()
        assertEquals(DistortionSettings(), rack().effects.single().settings)
        callbacks.onUndo()
        assertEquals(emptyList(), rack().effects)
    }

    @Test
    fun openRePointsTheRackAtTheOtherTrack() = test {
        openDrums()
        viewModel.rackCallbacks.onAdd(EffectType.Distortion)

        viewModel.open(bassTrack)
        assertEquals(bassTrack, ui().trackId)
        assertEquals(bassRack, rack().target)
        assertEquals("Bass", rack().owner)
        assertEquals(emptyList(), rack().effects)

        viewModel.rackCallbacks.onAdd(EffectType.Compressor)
        assertEquals(listOf<EffectType?>(EffectType.Compressor), chain(bassRack).map { it.type })
        assertEquals(listOf<EffectType?>(EffectType.Distortion), chain(drumsRack).map { it.type })

        viewModel.open(drumsTrack)
        assertEquals(listOf("Distortion"), rack().effects.map { it.name })
        assertTrue(rack().effects.single().open, "the cards are as they were left")
    }

    @Test
    fun openedThroughTheEffectsDoorTheSectionIsAskedIntoViewOncePerOpening() = test {
        openDrums()
        assertEquals(0, ui().showSection, "the settings' own door asks for nothing")

        viewModel.open(drumsTrack, SettingsSection.Effects)
        val first = ui().showSection
        assertNotEquals(0, first)

        viewModel.open(drumsTrack)
        assertEquals(first, ui().showSection, "the top door leaves the last request as it is")

        viewModel.open(bassTrack, SettingsSection.Effects)
        assertNotEquals(first, ui().showSection)
        assertNotEquals(0, ui().showSection)
    }

    @Test
    fun theKeyOpensAtTheTopUnlessItNamesTheEffects() {
        assertEquals(SettingsSection.Top, TrackSettingsKey(drumsTrack).section)
        assertEquals(TrackSettingsKey(drumsTrack), TrackSettingsKey(drumsTrack, SettingsSection.Top))
        assertNotEquals(TrackSettingsKey(drumsTrack), TrackSettingsKey(drumsTrack, SettingsSection.Effects))
    }

    @Test
    fun theHostsLayoutDecidesHowManyCardsStayOpen() = test {
        openDrums()
        viewModel.rackLayout(RackLayout.from(width = 360.dp, height = 800.dp))
        viewModel.rackCallbacks.onAdd(EffectType.Distortion)
        viewModel.rackCallbacks.onAdd(EffectType.Delay)
        assertEquals(listOf(false, true), rack().effects.map { it.open })

        viewModel.open(bassTrack)
        viewModel.rackCallbacks.onAdd(EffectType.Reverb)
        viewModel.rackCallbacks.onAdd(EffectType.Compressor)
        assertEquals(listOf(false, true), rack().effects.map { it.open }, "the layout stays with the host when it opens another track")
    }

    @Test
    fun theScreensScrollOffsetIsKeptPerRackAndReachesTheOtherForm() = test {
        openDrums()
        assertEquals(0, viewModel.rackScroll)
        viewModel.rackScrolled(240)
        assertEquals(240, viewModel.rackScroll)

        val other = TrackSettingsViewModel(session, store, FakeMetronomePreferences(), PadsViewStore(), automationStore)
        other.open(drumsTrack)
        assertEquals(240, other.rackScroll, "the hand-off between the two forms keeps it")
        other.open(bassTrack)
        assertEquals(0, other.rackScroll)
    }

    @Test
    fun aCompressorsCardTakesAndGivesBackItsReadingSlotThroughTheViewModel() = test {
        openDrums()
        viewModel.rackCallbacks.onAdd(EffectType.Compressor)
        val id = chain().single().id
        assertEquals(EffectUi.NO_WATCH, rack().effects.single().watchSlot)

        viewModel.watchEffect(id)
        assertEquals(0, rack().effects.single().watchSlot)
        viewModel.unwatchEffect(id)
        assertEquals(EffectUi.NO_WATCH, rack().effects.single().watchSlot)
        assertEquals("watchEffect(0,0)", engine.calls.last())
    }

    @Test
    fun leavingTheScreenEndsTheRacksOpenStepAndItsRequestToShowACard() = test {
        openDrums()
        viewModel.rackCallbacks.onAdd(EffectType.Distortion)
        val id = chain().single().id
        assertNotEquals(0, rack().effects.single().reveal)
        viewModel.rackCallbacks.onAdjust(id, DistortionSettings(drive = 0.5f))
        viewModel.rackCallbacks.onStepSettled()

        viewModel.screenVisible(false)
        assertEquals(0, rack().effects.single().reveal)
        viewModel.rackCallbacks.onAdjust(id, DistortionSettings(drive = 0.6f))
        session.undo()
        assertEquals(DistortionSettings(drive = 0.5f), rack().effects.single().settings, "the run ended with the screen")
    }

    // --- Messages (feature 013, research R22; T117, T124) --------------------------------------------------------------

    /** Every message the ViewModel hands the screen from here on, in order. */
    private fun TestScope.messages(): List<RackMessage> {
        val seen = mutableListOf<RackMessage>()
        backgroundScope.launch { viewModel.messages.collect { seen += it } }
        runCurrent()
        return seen
    }

    @Test
    fun removingAnEffectTellsTheScreenWithAnUndo() = test {
        openDrums()
        val seen = messages()
        viewModel.rackCallbacks.onAdd(EffectType.Distortion)
        viewModel.rackCallbacks.onRemove(chain().single().id)
        runCurrent()

        val removed = assertIs<RackMessage.Removed>(seen.single())
        assertEquals("Distortion removed", viewModel.messageText(removed))
        removed.undo()
        runCurrent()
        assertEquals(listOf<EffectType?>(EffectType.Distortion), chain().map { it.type })
        assertEquals(1, seen.size)
    }

    @Test
    fun aStepThatIsNotTheRacksIsNamedWhenUndoneOrRedoneOnTheScreen() = test {
        openDrums()
        val seen = messages()
        viewModel.setGain(GainDb(-6f))
        viewModel.rackCallbacks.onAdd(EffectType.Delay)

        viewModel.rackCallbacks.onUndo()
        runCurrent()
        assertEquals(emptyList(), seen, "the rack's own step is on show")

        viewModel.rackCallbacks.onUndo()
        runCurrent()
        assertEquals("Undone: Gain, Drums", viewModel.messageText(seen.single()))

        viewModel.rackCallbacks.onRedo()
        runCurrent()
        assertEquals("Redone: Gain, Drums", viewModel.messageText(seen.last()))
        assertEquals(2, seen.size)
    }

    @Test
    fun theOverloadNoticeReachesTheScreenInFrontAndIsShownOnce() = test {
        openDrums()
        val seen = messages()
        viewModel.rackCallbacks.onAdd(EffectType.Reverb)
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
    fun aTrackThatIsGoneLeavesAnEmptyRackBehindTheClosedForm() = test {
        openDrums(TrackId("gone"))
        assertTrue(ui().closed)
        assertEquals(RackTarget.Track(TrackId("gone")), rack().target)
        assertEquals(emptyList(), rack().effects)
    }


    // --- Automation on the form's controls (feature 015, spec FR-008, FR-038, FR-039; T066) ---------------------------

    @Test
    fun theSlidersAndEachKnobOfTheRackCarryTheirAutomation() = test {
        assertNull(ui().volume, "a form without a track names no automation")
        assertNull(ui().panAutomation)
        openDrums()
        viewModel.rackCallbacks.onAdd(EffectType.Distortion)
        val id = chain().single().id
        val volume = AutomationTarget.TrackVolume(drumsTrack)
        val pan = AutomationTarget.TrackPan(drumsTrack)
        assertEquals(ControlAutomationUi(volume), ui().volume)
        assertEquals(ControlAutomationUi(pan), ui().panAutomation)
        val knobs = rack().effects.single().automation
        assertEquals(DistortionSettings.Settings.map { SettingKey.of(it) }.toSet(), knobs.keys, "one entry for each knob of the card")
        val tone = AutomationTarget.EffectKnob(drumsRack, id, SettingKey.of(DistortionSettings.Tone))
        assertEquals(ControlAutomationUi(tone), knobs[tone.key])

        // A curve on the volume marks its slider, and "Record moves" from the form's own menu marks the knob it was asked for.
        session.edit(AddAutomationPoint(volume, Beats(0.0)))
        session.closeEditGroup()
        viewModel.automation.onArm(tone, true)
        val marked = assertNotNull(ui().volume)
        assertTrue(marked.hasCurve && marked.on, "the volume's slider does not show its curve: $marked")
        assertEquals(AutomationMark.On, marked.mark)
        assertTrue(rack().effects.single().automation.getValue(tone.key).armed, "the armed knob is not marked")
        assertFalse(rack().effects.single().automation.getValue(SettingKey.of(DistortionSettings.Drive)).armed, "a knob that was not armed is marked")
        assertFalse(assertNotNull(ui().panAutomation).armed)
    }

    /** The store is the application's one (research R22): what Timeline armed is marked here without this form's doing. */
    @Test
    fun aSettingArmedOnAnotherScreenMarksTheFormsControl() = test {
        openDrums()
        val pan = AutomationTarget.TrackPan(drumsTrack)
        assertFalse(assertNotNull(ui().panAutomation).armed)
        AutomationController(session, automationStore, backgroundScope).arm(pan, true)
        assertTrue(assertNotNull(ui().panAutomation).armed, "the form did not follow the store")
        assertTrue(automationStore.isArmed(pan))
    }

    @Test
    fun theFormSaysWhetherTheProjectPlaysAndThatATakeLocksArming() = recordingTest {
        openDrums()
        assertFalse(ui().playing)
        assertFalse(ui().automationLocked)
        viewModel.playPause()
        assertTrue(ui().playing, "the form does not say that the project plays")
        viewModel.playPause()
        assertFalse(ui().playing)

        session.arm(drumsTrack)
        runCurrent()
        viewModel.record()
        runCurrent()
        advanceTimeBy(101)
        assertTrue(session.state.value.recording.takeRunning, "a take should run: ${session.state.value.recording.phase}")
        assertTrue(ui().automationLocked, "a count-in or a take does not lock arming on the form")
        val volume = AutomationTarget.TrackVolume(drumsTrack)
        viewModel.automation.onArm(volume, true)
        assertFalse(assertNotNull(ui().volume).armed, "a setting was armed while a take runs")
    }

    /** Spec FR-010: a request to show a setting waits in the application's store, and the screen above the Timeline steps back for it. */
    @Test
    fun aRequestToShowASettingTellsTheScreenToStepBack() = test {
        openDrums()
        assertFalse(ui().showRequested)

        viewModel.automation.onShow(AutomationTarget.TrackPan(drumsTrack))
        assertTrue(ui().showRequested, "the form does not say that a setting is to be shown")

        // The Timeline, in front again, has taken the request.
        automationStore.update { it.copy(request = null) }
        assertFalse(ui().showRequested)
    }

    /** Spec FR-035, FR-036 d: the slider is marked by the pass's working curve, and the screen in front is handed the pass's notice once. */
    @Test
    fun theFormShowsThePassesCurveOnItsControlAndIsHandedTheNoticeWithShow() = recordingTest {
        openDrums()
        val volume = AutomationTarget.TrackVolume(drumsTrack)
        val received = mutableListOf<AutomationMessage>()
        backgroundScope.launch { viewModel.automationNotices.collect { received += it } }
        viewModel.automation.onArm(volume, true)
        assertFalse(assertNotNull(ui().volume).hasCurve)

        at(1.0)
        session.play()
        runCurrent()
        session.grip(volume)
        assertNull(session.edit(SetGain(drumsTrack, GainDb(-12f))))
        at(2.0)
        session.release(volume)
        assertNull(session.state.value.project?.automation(volume), "the document has no curve until the pass ends")
        assertTrue(assertNotNull(ui().volume).hasCurve, "the slider is not marked by the curve the pass holds")
        assertTrue(received.isEmpty(), "nothing is said before the pass has ended")

        session.pause()
        runCurrent()
        val message = received.single()
        assertIs<AutomationNotice.Recorded>(message.notice)
        assertTrue(message.words.startsWith("Recorded: Volume"), message.words)
        assertEquals(AutomationCopy.show, message.action)
        assertTrue(viewModel.automationNoticeShown(message.notice), "the screen in front shows it")
        assertFalse(viewModel.automationNoticeShown(message.notice), "and the Timeline, in front next, does not")

        viewModel.automation.onNoticeAction(message.notice)
        assertEquals(volume, automationStore.states.value.request?.target)
        assertTrue(ui().showRequested, "\"Show\" steps back to the Timeline")
    }

    /**
     * The review's R2 of Phase 6 (spec FR-040; contracts/automation-ui.md §10): the form's sliders compose the value
     * on show, as Timeline's rows and the mixer's strips do. That is the curve's value at the stopped playhead while
     * the setting follows one; where the listener is, ten times a second, while the project plays; and the stored value
     * once the curve is off. Before, the form composed the stored value whatever the curve said, so the handle sprang
     * from the curve's value to the stored one at each pause, and a key's step and a screen reader began from it.
     */
    @Test
    fun theSlidersComposeTheCurvesValueAtThePlayheadAndTheStoredOneOnceTheCurveIsOff() = test {
        openDrums()
        val pan = AutomationTarget.TrackPan(drumsTrack)
        val volume = AutomationTarget.TrackVolume(drumsTrack)
        fun project() = checkNotNull(session.state.value.project)
        fun stored() = project().tracks.first { it.id == drumsTrack }
        val restPan = stored().pan
        // The pan ends hard right at beat 8; the volume ends 12 dB under where it rests.
        session.edit(AddAutomationPoint(pan, Beats(0.0)))
        session.edit(AddAutomationPoint(pan, Beats(8.0)))
        session.edit(MoveAutomationPoints(pan, 1, persistentListOf(AutomationPoint(Beats(8.0), 100f))))
        session.edit(AddAutomationPoint(volume, Beats(0.0)))
        session.edit(AddAutomationPoint(volume, Beats(8.0)))
        val start = checkNotNull(project().automation(volume)).points.first().value
        session.edit(MoveAutomationPoints(volume, 1, persistentListOf(AutomationPoint(Beats(8.0), start - 12f))))
        session.closeEditGroup()
        fun panAt(beats: Double) = Pan(checkNotNull(project().automation(pan)).valueAt(Beats(beats), checkNotNull(project().scale(pan))).roundToInt())
        fun gainAt(beats: Double) = checkNotNull(project().automation(volume)).valueAt(Beats(beats), checkNotNull(project().scale(volume)))
        assertEquals(restPan, stored().pan, "the case's own ground: drawing the curve changed the stored pan")
        assertTrue(panAt(4.0) != restPan && panAt(6.0) != panAt(4.0), "the case's own ground: the curve says the stored pan at beat 4 or 6")
        assertTrue(abs(gainAt(4.0) - stored().gainDb.value) > 1f, "the case's own ground: the volume curve says the stored gain at beat 4")

        session.seek(Beats(4.0))
        assertEquals(panAt(4.0), ui().pan, "stopped at beat 4, the pan slider composes the curve's value there")
        assertEquals(gainAt(4.0), ui().gainDb.value, 0.001f, "and the gain slider the volume curve's")

        at(6.0)
        session.play()
        runCurrent()
        advanceTimeBy(101)
        assertEquals(panAt(6.0), ui().pan, "playing, a tenth of a second on, where the listener is")
        assertEquals(gainAt(6.0), ui().gainDb.value, 0.001f)
        // The listener moves on and nothing else changes: the form maps again with the transport's mirror.
        at(7.0)
        advanceTimeBy(101)
        runCurrent()
        assertEquals(panAt(7.0), ui().pan, "and a tenth of a second later, where the listener is by then")
        assertEquals(gainAt(7.0), ui().gainDb.value, 0.001f)
        session.pause()
        runCurrent()

        // Off, the settings rest on their stored values again.
        session.edit(SetAutomationOn(pan, on = false, at = Beats(0.0)))
        session.edit(SetAutomationOn(volume, on = false, at = Beats(0.0)))
        session.closeEditGroup()
        assertEquals(stored().pan, ui().pan, "a pan whose curve is off shows its stored value")
        assertEquals(stored().gainDb, ui().gainDb, "and so does the gain")
    }

    // --- A hand on the form's sliders (feature 015, spec FR-041, FR-044; contracts/document-and-session.md §5 rule 6) ---

    private fun document() = checkNotNull(session.state.value.project)

    private fun storedDrums() = document().tracks.first { it.id == drumsTrack }

    /** Whether [target] has its curve and follows it. */
    private fun follows(target: AutomationTarget): Boolean = checkNotNull(document().automation(target)) { "$target has no curve" }.on

    /** The drums' volume on a curve that falls from where it rests at the start to 12 dB under unity at beat 4. */
    private fun volumeOnAFallingCurve(): AutomationTarget {
        val volume = AutomationTarget.TrackVolume(drumsTrack)
        session.edit(AddAutomationPoint(volume, Beats(0.0)))
        session.edit(AddAutomationPoint(volume, Beats(4.0)))
        session.edit(MoveAutomationPoints(volume, 1, persistentListOf(AutomationPoint(Beats(4.0), -12f))))
        session.closeEditGroup()
        return volume
    }

    /**
     * A touch that reports the gain the slider shows already is no edit (rule 6): no step of the history, nothing
     * switched off and nothing said, also where the gain on show is the curve's at the playhead and not the stored one.
     * The slider's smallest step from there is a move: it is stored and the volume is handed over.
     */
    @Test
    fun aGainTheSliderShowsAlreadyIsNoEditAndATenthOfADecibelFromItIsOne() = test {
        openDrums()
        val volume = volumeOnAFallingCurve()
        session.seek(Beats(4.0))
        assertEquals(GainDb(-12f), ui().gainDb, "the case's own ground: the slider does not show the curve's value at the playhead")
        assertEquals(GainDb.Unity, storedDrums().gainDb, "the case's own ground: the stored gain is the one on show")
        val step = session.state.value.historyStep

        viewModel.setGain(GainDb(-12f))
        runCurrent()
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
        assertTrue(follows(volume), "a touch that changed nothing switched the automation off")
        assertNull(session.state.value.automationNotice, "a touch that changed nothing was said to have switched the automation off")

        viewModel.setGain(GainDb(-11.9f))
        assertEquals(GainDb(-11.9f), ui().gainDb)
        assertEquals(GainDb(-11.9f), storedDrums().gainDb, "a tenth of a decibel, the slider's smallest step, was not stored")
        assertFalse(follows(volume), "the slider's move left the volume with its curve")
    }

    /**
     * The slider shows and reports tenths of a decibel, and a curve's value at the playhead is rarely one. A touch
     * that reports the tenth the slider stands on is no edit there either; the next tenth is a move.
     */
    @Test
    fun aGainTheSliderShowsRoundedToItsTenthIsNoEditAndTheNextTenthIsOne() = test {
        openDrums()
        val volume = volumeOnAFallingCurve()
        session.seek(Beats(3.3))
        runCurrent()
        val shown = ui().gainDb
        val onSlider = sliderGain(shown.value)
        assertNotEquals(shown, onSlider, "the case's own ground: the curve's value at the playhead is a whole tenth")
        val step = session.state.value.historyStep

        viewModel.setGain(onSlider)
        runCurrent()
        assertEquals(step, session.state.value.historyStep, "a touch on the tenth the slider shows was an edit")
        assertTrue(follows(volume), "a touch on the tenth the slider shows switched the automation off")

        viewModel.setGain(GainDb(onSlider.value + 0.1f))
        runCurrent()
        assertFalse(follows(volume), "the slider's move left the volume with its curve")
    }

    /**
     * The same for the pan, in the pan's own unit: the slider shows whole percent, so a touch is held against the
     * curve's value at the playhead as the slider shows it. One percent from there is a move.
     */
    @Test
    fun aPanTheSliderShowsAlreadyIsNoEditAndOnePercentFromItIsOne() = test {
        openDrums()
        val pan = AutomationTarget.TrackPan(drumsTrack)
        // The pan goes from the centre at the start to 40 % right at beat 4; the playhead stops halfway.
        session.edit(AddAutomationPoint(pan, Beats(0.0)))
        session.edit(AddAutomationPoint(pan, Beats(4.0)))
        session.edit(MoveAutomationPoints(pan, 1, persistentListOf(AutomationPoint(Beats(4.0), 40f))))
        session.closeEditGroup()
        session.seek(Beats(2.0))
        assertEquals(Pan(20), ui().pan, "the case's own ground: halfway up the curve the slider does not show 20 % right")
        assertEquals(Pan.Centre, storedDrums().pan, "the case's own ground: the stored pan is the one on show")
        val step = session.state.value.historyStep

        viewModel.setPan(Pan(20))
        viewModel.panSettled()
        runCurrent()
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
        assertTrue(follows(pan), "a touch that changed nothing switched the automation off")

        viewModel.setPan(Pan(21))
        viewModel.panSettled()
        assertEquals(Pan(21), ui().pan)
        assertEquals(Pan(21), storedDrums().pan, "one percent, the slider's smallest step, was not stored")
        assertFalse(follows(pan), "the slider's move left the pan with its curve")
    }

    /** Where no curve is followed the value on show is the stored one: the same gain and the same pan again are no step. */
    @Test
    fun theStoredGainAndPanAgainAreNoStepOfTheHistory() = test {
        openDrums()
        val step = session.state.value.historyStep
        viewModel.setGain(storedDrums().gainDb)
        viewModel.setPan(storedDrums().pan)
        viewModel.panSettled()
        runCurrent()
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
        assertFalse(session.state.value.canUndo, "a touch that changed nothing is a step of the history")
    }

    /**
     * Spec FR-041: a slider moved by hand hands its setting over, and the screen, in front, is handed the session's
     * notice of it as it is handed a recorded pass's. Its "Turn on" switches the automation on again, as a step of its
     * own that leaves the hand's value stored; undoing the hand's move brings the value and the switch back together.
     */
    @Test
    fun theFormIsHandedTheNoticeOfAHandedOverSettingAndItsTurnOnSwitchesTheAutomationOnAgain() = test {
        openDrums()
        val volume = volumeOnAFallingCurve()
        val received = mutableListOf<AutomationMessage>()
        backgroundScope.launch { viewModel.automationNotices.collect { received += it } }
        runCurrent()
        assertTrue(received.isEmpty(), "drawing a curve is not a hand on a control")

        viewModel.setGain(GainDb(-3f))
        runCurrent()
        assertFalse(follows(volume))
        val message = received.single()
        val notice = assertIs<AutomationNotice.HandedOver>(message.notice)
        assertEquals(listOf(volume), notice.targets.toList())
        assertEquals("Automation off: Volume, Drums", message.words)
        assertEquals(AutomationCopy.turnOnAction, message.action)
        assertTrue(viewModel.automationNoticeShown(notice), "the screen in front shows it")

        viewModel.automation.onNoticeAction(notice)
        assertTrue(follows(volume), "\"Turn on\" did not switch the automation on again")
        assertEquals(GainDb(-3f), storedDrums().gainDb, "\"Turn on\" took the hand's value back")
        runCurrent()
        assertEquals(1, received.size, "\"Turn on\" says nothing itself")

        session.undo()
        assertFalse(follows(volume), "\"Turn on\" was not a step of its own")
        assertEquals(GainDb(-3f), storedDrums().gainDb)
        session.undo()
        assertTrue(follows(volume), "undoing the hand's move did not bring the switch back")
        assertEquals(GainDb.Unity, storedDrums().gainDb, "undoing the hand's move did not bring the value back")
    }

    /**
     * Spec FR-044: "Clear automation" in a slider's menu removes the curve, and the screen is handed "Automation
     * cleared" with "Undo", which brings the curve back while the removal is the latest step and whose offer passes
     * with the next one.
     */
    @Test
    fun theFormIsHandedTheNoticeOfAClearedCurveAndItsUndoBringsTheCurveBack() = test {
        openDrums()
        val volume = volumeOnAFallingCurve()
        val curve = checkNotNull(document().automation(volume))
        val received = mutableListOf<AutomationMessage>()
        backgroundScope.launch { viewModel.automationNotices.collect { received += it } }
        runCurrent()

        viewModel.automation.onClear(volume)
        runCurrent()
        assertNull(document().automation(volume), "\"Clear automation\" left the curve")
        val message = received.single()
        val notice = assertIs<AutomationNotice.Cleared>(message.notice)
        assertEquals(volume, notice.target)
        assertEquals(AutomationCopy.cleared, message.words)
        assertEquals(AutomationCopy.undo, message.action)
        assertNotNull(message.passed, "an \"Undo\" that can pass says when it has")
        assertTrue(viewModel.automationNoticeShown(notice), "the screen in front shows it")

        viewModel.automation.onNoticeAction(notice)
        assertEquals(curve, document().automation(volume), "\"Undo\" did not bring the curve back")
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
