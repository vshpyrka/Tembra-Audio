package audio.tembra.ui.effects

import androidx.compose.ui.unit.dp
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automation
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.Beats
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.rack
import audio.tembra.core.recording.MonitorState
import audio.tembra.engine.perf.AudioHealth
import audio.tembra.ui.automation.AutomationController
import audio.tembra.ui.automation.AutomationCopy
import audio.tembra.ui.automation.AutomationMark
import audio.tembra.ui.automation.AutomationMessage
import audio.tembra.ui.automation.ControlAutomationUi
import audio.tembra.ui.session.AutomationNotice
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
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.round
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

/**
 * The master effects screen's state holder over the session and the fakes (feature 013, contracts/effects-session.md
 * "State holders"; spec FR-004, FR-005, FR-007, FR-015; T106): the master's rack, the transport bar shared with the
 * track settings screen, the history flags, and a screen that changes nothing of the recording by being shown or left.
 * Since feature 015 (contracts/automation-ui.md §10; spec FR-008, FR-010, FR-038, FR-039, FR-041) the knobs of the
 * master's rack and the bar's master volume carry their automation, the screen in front is handed the session's
 * notices, and a request to show a setting tells the screen to step back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MasterEffectsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val bed = RackTestSession(dispatcher)
    private val session = bed.session
    private val store = RackViewStore()

    /** The application's one automation store (feature 015): the session's armed settings and what the screen's controls show. */
    private val automationStore = bed.automation
    private val drumsTrack = bed.project.tracks[0].id
    private lateinit var viewModel: MasterEffectsViewModel

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = MasterEffectsViewModel(session, store, FakeMetronomePreferences(), automationStore)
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

        val again = MasterEffectsViewModel(session, store, FakeMetronomePreferences(), automationStore)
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

        val again = MasterEffectsViewModel(session, store, FakeMetronomePreferences(), automationStore)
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

    // --- Automation on the master's knobs and on the screen's bar (feature 015; contracts/automation-ui.md §10) -------

    /** A compressor on the master's rack, added through the screen: the address of its threshold. */
    private fun thresholdOfACompressor(): AutomationTarget.EffectKnob {
        viewModel.rackCallbacks.onAdd(EffectType.Compressor)
        return AutomationTarget.EffectKnob(RackTarget.Master, chain().last().id, SettingKey.of(CompressorSettings.Threshold))
    }

    /** [target] on a curve of one point at the start, which stands at the value the setting holds. */
    private fun onACurve(target: AutomationTarget) {
        assertNull(session.edit(AddAutomationPoint(target, Beats.Zero)), "the point was refused")
        session.closeEditGroup()
    }

    /** What the knob of [target] on its card is given for its mark and its menu. */
    private fun TestScope.knob(target: AutomationTarget.EffectKnob): ControlAutomationUi =
        ui().rack.effects.first { it.id == target.effect }.automation.getValue(target.key)

    /** Whether [target] has its curve and follows it. */
    private fun follows(target: AutomationTarget): Boolean = checkNotNull(session.state.value.project?.automation(target)) { "$target has no curve" }.on

    /** Every notice about automation the ViewModel hands the screen from here on, in order. */
    private fun TestScope.notices(): List<AutomationMessage> {
        val received = mutableListOf<AutomationMessage>()
        backgroundScope.launch { viewModel.automationNotices.collect { received += it } }
        runCurrent()
        return received
    }

    /** The scripted engine is rendering [beats]. */
    private fun at(beats: Double) {
        val bpm = checkNotNull(session.state.value.project).tempo.bpm
        val frames = round(beats * 60.0 / bpm * SAMPLE_RATE).toLong()
        bed.engine.nextTransport.sampleRate = SAMPLE_RATE
        bed.engine.nextTransport.positionFrames = frames
        bed.engine.nextTransport.positionBeats = beats
        bed.engine.nextTransport.audiblePositionSeconds = frames.toDouble() / SAMPLE_RATE
    }

    /** Spec FR-008, FR-039: every knob of a card names its setting's automation, and its mark follows the project and the store. */
    @Test
    fun eachKnobOfTheMastersRackCarriesItsAutomation() = test {
        val threshold = thresholdOfACompressor()
        val knobs = ui().rack.effects.single().automation
        assertEquals(CompressorSettings.Settings.map { SettingKey.of(it) }.toSet(), knobs.keys, "one entry for each knob of the card")
        assertEquals(ControlAutomationUi(threshold), knobs[threshold.key])

        // A curve marks the knob as following it; switched off, the curve is kept and the mark says so.
        onACurve(threshold)
        assertEquals(ControlAutomationUi(threshold, AutomationMark.On, hasCurve = true, on = true), knob(threshold))
        viewModel.automation.onSetOn(threshold, false)
        assertEquals(ControlAutomationUi(threshold, AutomationMark.Off, hasCurve = true, on = false), knob(threshold))

        // "Clear automation" takes the mark away with the curve.
        viewModel.automation.onClear(threshold)
        assertEquals(ControlAutomationUi(threshold), knob(threshold))

        // "Record moves" from the knob's own menu marks the knob it was asked for and no other.
        viewModel.automation.onArm(threshold, true)
        assertEquals(ControlAutomationUi(threshold, armed = true), knob(threshold), "the armed knob is not marked")
        val ratio = threshold.copy(key = SettingKey.of(CompressorSettings.Ratio))
        assertEquals(ControlAutomationUi(ratio), knob(ratio), "a knob that was neither drawn nor armed is marked")
    }

    /** The store is the application's one (research R22): what the Timeline armed is marked here without this screen's doing. */
    @Test
    fun aKnobArmedOnAnotherScreenIsMarkedOnTheMastersCard() = test {
        val threshold = thresholdOfACompressor()
        assertFalse(knob(threshold).armed)
        AutomationController(session, automationStore, backgroundScope).arm(threshold, true)
        assertTrue(knob(threshold).armed, "the screen did not follow the store")
        assertTrue(automationStore.isArmed(threshold))
    }

    /** Spec FR-038: while a count-in or a take runs no setting is armed, and the screen says so to its controls. */
    @Test
    fun aTakeLocksArmingOnTheScreen() = test {
        val threshold = thresholdOfACompressor()
        assertFalse(ui().automationLocked)

        bed.startTake(this)
        assertTrue(session.state.value.recording.takeRunning, "a take should run: ${session.state.value.recording.phase}")
        assertTrue(ui().automationLocked, "a count-in or a take does not lock arming on the screen")
        viewModel.automation.onArm(threshold, true)
        assertFalse(knob(threshold).armed, "a setting was armed while a take runs")
    }

    /**
     * Spec FR-008, FR-039: the screen's bar is the Timeline's, so its master volume carries its mark and what its menu
     * needs here too, from the project's curve and the application's store.
     */
    @Test
    fun theBarsMasterVolumeCarriesItsAutomation() = test {
        val volume = AutomationTarget.MasterVolume
        assertEquals(ControlAutomationUi(volume), ui().transport.master)

        onACurve(volume)
        assertEquals(ControlAutomationUi(volume, AutomationMark.On, hasCurve = true, on = true), ui().transport.master)
        viewModel.automation.onArm(volume, true)
        assertEquals(ControlAutomationUi(volume, AutomationMark.On, armed = true, hasCurve = true, on = true), ui().transport.master, "the bar did not follow the store")
    }

    /**
     * Spec FR-041 and contracts/document-and-session.md §5 rule 6 on the screen's bar: a touch that reports the master
     * volume the slider shows already is no edit and switches nothing off; a move is the hand's, which the volume is
     * handed over to, and the screen in front is handed the notice of it.
     */
    @Test
    fun aHandOnTheBarsMasterVolumeHandsItOverAndATouchThatChangesNothingDoesNot() = test {
        val volume = AutomationTarget.MasterVolume
        onACurve(volume)
        val received = notices()
        val step = session.state.value.historyStep

        viewModel.setMasterVolume(ui().transport.masterVolume)
        assertEquals(step, session.state.value.historyStep, "a touch that changes nothing was a step of the history")
        assertTrue(follows(volume), "a touch that changes nothing switched the automation off")

        viewModel.setMasterVolume(40)
        runCurrent()
        assertFalse(follows(volume), "the hand's move left the master volume with its curve")
        assertEquals(40, ui().transport.masterVolume)
        assertEquals(AutomationMark.Off, ui().transport.master?.mark)
        val message = received.single()
        assertIs<AutomationNotice.HandedOver>(message.notice)
        assertEquals("Automation off: Master volume, Master", message.words)
        assertEquals(AutomationCopy.turnOnAction, message.action)
    }

    /**
     * Rule 6's deciding case on the screen's bar: a report is held against the volume on show, never against the stored
     * one. On a curve that falls from the stored volume the bar shows another volume at the playhead than is stored;
     * the stored one, reported then, is a move of the hand although it changes nothing of what is stored. The volume
     * is handed over, the stored volume is the one reported, and the screen in front is handed one notice of it.
     */
    @Test
    fun theStoredMasterVolumeReportedWhileTheBarShowsTheCurvesHandsItOver() = test {
        val volume = AutomationTarget.MasterVolume
        // A curve that falls from where the volume rests at the start, 80 %, to 40 % at beat 4: 60 % halfway down.
        assertNull(session.edit(AddAutomationPoint(volume, Beats.Zero)), "the point was refused")
        assertNull(session.edit(AddAutomationPoint(volume, Beats(4.0))), "the point was refused")
        assertNull(session.edit(MoveAutomationPoints(volume, 1, persistentListOf(AutomationPoint(Beats(4.0), 40f)))), "the move was refused")
        session.closeEditGroup()
        session.seek(Beats(2.0))
        assertEquals(60, ui().transport.masterVolume, "the case's own ground: halfway down the curve the bar does not show 60 %")
        assertEquals(80, session.state.value.project?.masterVolume?.value, "the case's own ground: the stored volume is the one on show")
        val received = notices()

        viewModel.setMasterVolume(80)
        runCurrent()
        assertFalse(follows(volume), "the stored volume, reported while the curve's was on show, left the master volume with its curve")
        assertEquals(80, session.state.value.project?.masterVolume?.value, "the stored volume is not the one the hand reported")
        assertEquals(80, ui().transport.masterVolume, "the bar does not show the volume the hand reported")
        assertEquals(AutomationMark.Off, ui().transport.master?.mark)
        val message = received.single()
        val notice = assertIs<AutomationNotice.HandedOver>(message.notice)
        assertEquals(listOf<AutomationTarget>(volume), notice.targets.toList())
        assertEquals("Automation off: Master volume, Master", message.words)
    }

    /**
     * Spec FR-041: a hand on a knob whose setting follows a curve hands the setting over, and the screen in front is
     * handed the notice of it, once. Its "Turn on" gives the setting back to its curve and leaves the hand's value
     * stored.
     */
    @Test
    fun theScreenInFrontIsHandedTheNoticeOfAKnobHandedOverAndItsTurnOnSwitchesTheAutomationOnAgain() = test {
        val threshold = thresholdOfACompressor()
        onACurve(threshold)
        val received = notices()
        assertTrue(received.isEmpty(), "drawing a curve is not a hand on a control")

        viewModel.rackCallbacks.onAdjust(threshold.effect, CompressorSettings(thresholdDb = -30f))
        viewModel.rackCallbacks.onSettled()
        runCurrent()
        assertFalse(follows(threshold), "the hand's turn left the threshold with its curve")
        val message = received.single()
        val notice = assertIs<AutomationNotice.HandedOver>(message.notice)
        assertEquals(listOf<AutomationTarget>(threshold), notice.targets.toList())
        assertEquals("Automation off: Threshold, Master", message.words)
        assertEquals(AutomationCopy.turnOnAction, message.action)
        assertTrue(viewModel.automationNoticeShown(notice), "the screen in front shows it")
        assertFalse(viewModel.automationNoticeShown(notice), "and the Timeline, in front next, does not")

        viewModel.automation.onNoticeAction(notice)
        assertTrue(follows(threshold), "\"Turn on\" did not switch the automation on again")
        assertEquals(CompressorSettings(thresholdDb = -30f), chain().single().settings, "\"Turn on\" took the hand's value back")
        runCurrent()
        assertEquals(1, received.size, "\"Turn on\" says nothing itself")
    }

    /**
     * Spec FR-035, FR-036 d: a knob whose moves a pass writes is marked by the pass's working curve, and when the pass
     * ends the screen in front is handed "Recorded" with "Show", once, whose request tells the screen to step back.
     */
    @Test
    fun theScreenInFrontIsHandedTheNoticeOfARecordedPassAndItsShowStepsBack() = test {
        val threshold = thresholdOfACompressor()
        val received = notices()
        viewModel.automation.onArm(threshold, true)
        assertFalse(knob(threshold).hasCurve)

        at(1.0)
        session.play()
        runCurrent()
        try {
            viewModel.automation.onGrip(threshold)
            at(1.5)
            viewModel.rackCallbacks.onAdjust(threshold.effect, CompressorSettings(thresholdDb = -30f))
            at(2.0)
            viewModel.automation.onRelease(threshold)
            assertNull(session.state.value.project?.automation(threshold), "the document has no curve until the pass ends")
            assertTrue(knob(threshold).hasCurve, "the knob is not marked by the curve the pass holds")
            assertTrue(received.isEmpty(), "nothing is said before the pass has ended")
        } finally {
            // Also when a line above fails: a rack that follows a playing project is mapped ten times a second for ever.
            session.pause()
            runCurrent()
        }

        val message = received.single()
        assertIs<AutomationNotice.Recorded>(message.notice)
        assertEquals("Recorded: Threshold, Master", message.words)
        assertEquals(AutomationCopy.show, message.action)
        assertTrue(viewModel.automationNoticeShown(message.notice), "the screen in front shows it")
        assertFalse(viewModel.automationNoticeShown(message.notice), "and the Timeline, in front next, does not")
        assertFalse(ui().showRequested, "a notice that is only shown asks for nothing")

        viewModel.automation.onNoticeAction(message.notice)
        assertEquals(threshold, automationStore.states.value.request?.target)
        assertTrue(ui().showRequested, "\"Show\" does not step back to the Timeline")
    }

    /**
     * Spec FR-010: "Show automation" on a knob of the master's rack or on the bar's master volume leaves a request in
     * the application's store, and the screen above the Timeline steps back for it; so does the "Show" of a notice.
     * Once the Timeline has taken the request the screen is asked for nothing.
     */
    @Test
    fun aRequestToShowASettingTellsTheScreenToStepBack() = test {
        val threshold = thresholdOfACompressor()
        assertFalse(ui().showRequested)

        viewModel.automation.onShow(threshold)
        assertEquals(threshold, automationStore.states.value.request?.target)
        assertTrue(ui().showRequested, "the screen does not say that a knob's setting is to be shown")
        // The Timeline, in front again, has taken the request.
        automationStore.update { it.copy(request = null) }
        assertFalse(ui().showRequested)

        viewModel.automation.onShow(AutomationTarget.MasterVolume)
        assertEquals(AutomationTarget.MasterVolume, automationStore.states.value.request?.target)
        assertTrue(ui().showRequested, "the screen does not say that the master volume is to be shown")
        automationStore.update { it.copy(request = null) }
        assertFalse(ui().showRequested)

        // A pass that another screen recorded: its "Show", pressed here, asks for the first setting it wrote.
        viewModel.automation.onNoticeAction(AutomationNotice.Recorded(persistentListOf(threshold), Beats(1.0), Beats(2.0), step = 1))
        assertEquals(threshold, automationStore.states.value.request?.target)
        assertTrue(ui().showRequested, "a notice's \"Show\" does not step back to the Timeline")
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
    }
}
