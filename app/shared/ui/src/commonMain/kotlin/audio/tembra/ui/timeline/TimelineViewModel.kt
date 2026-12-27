package audio.tembra.ui.timeline

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.drums.PadsRequest
import audio.tembra.core.drums.PatternClip
import audio.tembra.core.drums.PatternClipSpan
import audio.tembra.core.drums.PatternMiniature
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.ClickSound
import audio.tembra.core.metronome.MetronomeSettings
import audio.tembra.core.metronome.MetronomeStyle
import audio.tembra.core.metronome.Subdivision
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AddDrumTrack
import audio.tembra.core.project.AddPatternClip
import audio.tembra.core.project.AddTrack
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.CountIn
import audio.tembra.core.project.DeleteClip
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.DuplicatePatternClip
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.GridSize
import audio.tembra.core.project.MoveClip
import audio.tembra.core.project.MoveDirection
import audio.tembra.core.project.MoveTrack
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Percent
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectChange
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.ProjectLimits
import audio.tembra.core.project.SetFollowsTempo
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetMasterVolume
import audio.tembra.core.project.SetMuted
import audio.tembra.core.project.SetPan
import audio.tembra.core.project.SetPatternClipLength
import audio.tembra.core.project.SetSoloed
import audio.tembra.core.project.SplitClip
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.ZoomLevel
import audio.tembra.core.project.audibleTracks
import audio.tembra.core.project.clipLengthBeats
import audio.tembra.core.project.findClip
import audio.tembra.core.project.findPatternClip
import audio.tembra.core.project.findTrack
import audio.tembra.core.project.hasDrums
import audio.tembra.core.project.isDrum
import audio.tembra.core.project.lengthBeats
import audio.tembra.core.project.lengthSeconds
import audio.tembra.core.project.spans
import audio.tembra.core.project.stepGrid
import audio.tembra.core.project.tempoMap
import audio.tembra.core.project.trackOf
import audio.tembra.core.recording.RecordingState
import audio.tembra.core.timeline.Snap
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.data.metronome.MetronomePreferences
import audio.tembra.data.projects.OverviewStatus
import audio.tembra.data.timeline.TimelinePreferences
import audio.tembra.engine.TransportSnapshot
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.automation.AutomationCallbacks
import audio.tembra.ui.automation.AutomationController
import audio.tembra.ui.automation.AutomationCopy
import audio.tembra.ui.automation.AutomationUiMapper
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.automation.PointGrid
import audio.tembra.ui.automation.ShowRequest
import audio.tembra.ui.drop.DropOutcome
import audio.tembra.ui.drop.DropPlan
import audio.tembra.ui.effects.EffectsCopy
import audio.tembra.ui.effects.RackMessage
import audio.tembra.ui.effects.RackViewStore
import audio.tembra.ui.mixer.MasterUi
import audio.tembra.ui.mixer.MixerAnchors
import audio.tembra.ui.mixer.MixerHeight
import audio.tembra.ui.mixer.MixerUi
import audio.tembra.ui.mixer.StripForm
import audio.tembra.ui.mixer.StripUi
import audio.tembra.ui.pads.PadsViewStore
import audio.tembra.ui.platform.AudioFilePicker
import audio.tembra.ui.platform.AudioPickRequest
import audio.tembra.ui.platform.AudioPickResult
import audio.tembra.ui.platform.WindowCapabilities
import audio.tembra.ui.platform.WindowControls
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.ImportTarget
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.session.MixTelemetry
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.SessionState
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.tracksettings.SettingsSection
import audio.tembra.ui.transport.MetronomeSheetController
import audio.tembra.ui.transport.RecordButtonState
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Timeline's state holder (contracts/timeline-screen.md; Constitution II): maps the session's project and the
 * view state it owns ([TimelineViewState]) to one [TimelineUiState], and turns every intent into a session call or a
 * view-state update. The playhead per frame is read in draw lambdas through [telemetry]; the 10 Hz mirror for
 * semantics comes from [pollPosition]. Named `viewModelScope` launches: [observeProject], [pollPosition],
 * `pickAudio`, `saveViewState`; all but the pickers are tied to the screen being visible ([screenVisible]).
 *
 * Recording (feature 010): the arm toggle, Record and the clip reset go to the session's controller; the recording
 * phase, the armed track, the growing take and the bar's width ([barWidthMeasured]) are mapped into the state, and the
 * intents spec FR-009 and FR-018 make unavailable while a count-in or a take runs are refused here as well as disabled.
 *
 * Drum tracks (feature 014, contracts/pads-ui.md §10): a drum track's pattern clips are mapped beside its (empty) audio
 * clips; a way into the sequencer leaves what Pads is to show in the [PadsViewStore] and asks the shell for the
 * destination ([padsRequests]); the handle at a pattern clip's end is view state until its release, which is one edit.
 * A drum track is never armed and takes no audio, and while a count-in or a take runs nothing of a pattern clip
 * changes and no way leads into the sequencer (spec FR-012, FR-013).
 */
@Inject
@ContributesIntoMap(AppScope::class)
@ViewModelKey
class TimelineViewModel(
    private val session: ProjectSession,
    private val picker: AudioFilePicker,
    private val preferences: MetronomePreferences,
    private val timelinePreferences: TimelinePreferences,
    private val windowControls: WindowControls,
    private val windowCapabilities: WindowCapabilities,
    private val racks: RackViewStore,
    private val pads: PadsViewStore,
    private val automationStore: AutomationViewStore,
) : ViewModel() {

    private val view = MutableStateFlow(TimelineViewState())

    /** How many times the inline settings were asked to show their "Effects" section: the next request's token (feature 013). */
    private var sectionRequests = 0

    /** Whether this device shows the overview strip (spec FR-015; T151): outside [view], so opening another project keeps it. */
    private val overviewStripShown = MutableStateFlow(true)

    /**
     * The metronome settings sheet's intents and the last global settings the preferences emitted (outside [view] for
     * the same reason, T147), shared with the other screens whose transport bar opens the sheet.
     */
    private val metronome = MetronomeSheetController(session, preferences, viewModelScope) { rejection ->
        val message = TimelineMessage.EditRejected(rejection)
        if (message.text.isNotEmpty()) local.trySend(message)
    }
    private val metronomeSettings: StateFlow<MetronomeSettings> get() = metronome.settings

    /** The transport bar's width (feature 010, spec FR-007): decides where Record and the monitor toggle sit. */
    private val barWidth = MutableStateFlow(0.dp)

    /** The menu's full-screen row from the platform's window controls (feature 011, spec FR-010a). */
    private val fullScreenItem = combine(windowControls.fullScreenAvailable, windowControls.isFullScreen, ::fullScreenItemOf)

    /** The lanes box as the screen measured it (feature 012, spec FR-016, FR-021): the mixer's anchors and strip form follow it. */
    private val lanes = MutableStateFlow(LanesBox())

    /**
     * The window's chrome: the bar's width, the full-screen row and the lanes box, grouped so the state combines five
     * flows. The automation store's state rides with it (feature 015): a lane that opens or a point that is selected
     * maps the state again, and the mapping reads the store itself, which is what drops what the project no longer has.
     */
    private val chrome = combine(barWidth, fullScreenItem, lanes, automationStore.states) { width, fullScreen, lanes, _ -> Triple(width, fullScreen, lanes) }

    val uiState: StateFlow<TimelineUiState> = combine(session.state, view, overviewStripShown, metronomeSettings, chrome) { state, view, strip, metronome, (width, fullScreen, lanes) ->
        mapState(state, view, strip, metronome, width, fullScreen, lanes)
    }
        .stateIn(viewModelScope, SharingStarted.Eagerly, currentUi())

    /**
     * Automation's commands for what the Timeline shows of it (feature 015, contracts/automation-ui.md §1, §11): the
     * lanes, their headers and the controls' menus. A point is placed by the Timeline's Snap at its present zoom, and
     * what a command has to say ("A curve holds at most 4,000 points") joins the Timeline's own messages. Its one job,
     * the wait that closes a run of the point bar's steps, runs in `viewModelScope` and ends with it.
     */
    private val automationController = AutomationController(session, automationStore, viewModelScope, grid = ::pointGrid) { notice ->
        local.trySend(TimelineMessage.Automation(notice, AutomationCopy.notice(notice, session.state.value.project)))
    }

    /**
     * The commands as the lanes and the controls take them: one object for the ViewModel's life. They are the
     * controller's but for "Master automation", which on the Timeline also moves the mixer's sheet out of the row's way.
     */
    val automation: AutomationCallbacks = automationController.callbacks.copy(onShowMaster = ::showMasterAutomation)

    /** Draw-phase handle on the values the curves give their settings (feature 015): a lane's header and a control read it once per frame. */
    val automationValues: AutomationTelemetry get() = session.automationValues

    /** One-shot snackbar messages: the session's, mapped, merged with the ViewModel's own, to the one collector. */
    private val local = Channel<TimelineMessage>(Channel.BUFFERED)

    /**
     * The overload notice (feature 013, spec FR-056) follows the session's flag instead of a channel, because whichever
     * screen is in front shows it: the Timeline's collector is handed it when the flag goes up, or at once when it
     * starts collecting while the flag is up, and says it was shown through [messageShown].
     */
    private val overloaded: Flow<TimelineMessage> = session.state.map { it.effectsOverloaded }.distinctUntilChanged().filter { it }
        .map { TimelineMessage.Rack(RackMessage.Overloaded, EffectsCopy.overload(session.state.value.project?.hasDrums == true)) }

    /**
     * The session's notice about automation (feature 015, contracts/document-and-session.md §7) is state, as the
     * overload notice is, and for the same reason: whichever screen is in front shows it, once ([messageShown]). A
     * notice whose offer can pass, the "Undo" of a cleared curve (spec FR-044), brings the wait for that with it, and
     * the snackbar takes the message down by it as it does a removed effect's.
     */
    private val noticed: Flow<TimelineMessage> =
        automationController.notices.map { TimelineMessage.Automation(it.notice, it.words, posted = true, passed = it.passed) }

    val messages: Flow<TimelineMessage> = merge(session.messages.map(TimelineMessage::of), local.receiveAsFlow(), overloaded, noticed)

    /**
     * One-shot requests to the shell for a screen above the Timeline (feature 013, research R21), to the one collector,
     * the screen's wiring. A buffered channel: each request is handed over once, and one made while nobody collects
     * waits for the collector, so a door is never lost and never opens twice.
     */
    private val nested = Channel<NestedScreenRequest>(Channel.BUFFERED)
    val nestedRequests: Flow<NestedScreenRequest> = nested.receiveAsFlow()

    /**
     * One-shot requests to the shell for the Pads destination (feature 014, spec FR-010, FR-018), to the one collector,
     * the screen's wiring; what Pads is to show waits in the [PadsViewStore]. A buffered channel for the reason
     * [nested] is one.
     */
    private val padsDoor = Channel<Unit>(Channel.BUFFERED)
    val padsRequests: Flow<Unit> = padsDoor.receiveAsFlow()

    /** Draw-phase handle: the session reads the engine at most once per frame. */
    val telemetry: TransportTelemetry get() = session.transportTelemetry

    /** Draw-phase handle on the input (feature 010): the meter and the growing take read it once per frame. */
    val inputTelemetry: InputTelemetry get() = session.inputTelemetry

    /** Draw-phase handle on the mixer's meters (feature 012): the sheet reads it once per frame. */
    val mixTelemetry: MixTelemetry get() = session.mixTelemetry

    private val snapshot = TransportSnapshot()
    private var observeProjectJob: Job? = null
    private var observePreferencesJob: Job? = null
    private val tempoEditor = TempoEditor(
        scope = viewModelScope,
        editable = { !takeRunning() },
        edit = { edit(it) },
        closeEditGroup = session::closeEditGroup,
        onCaption = { caption -> view.update { it.copy(tapCaption = caption) } },
    )
    private var pollJob: Job? = null
    private var saveViewStateJob: Job? = null
    private var resumeAfterScrub = false

    // --- Visibility --------------------------------------------------------------------------------------------------

    /** The Timeline is shown or left; leaving ends the gain-drag undo group and the playhead poll, never playback. */
    fun screenVisible(visible: Boolean) {
        if (visible) {
            // What Pads left selected, the track or the clip it added (feature 014, spec FR-024), taken once.
            pads.takeTimelineSelection()?.let { left -> view.update { it.copy(selection = left) } }
            if (observeProjectJob == null) observeProjectJob = viewModelScope.launch(CoroutineName("observeProject")) { observeProject() }
            if (pollJob == null) pollJob = viewModelScope.launch(CoroutineName("pollPosition")) { pollPosition() }
            if (observePreferencesJob == null) observePreferencesJob = viewModelScope.launch(CoroutineName("observePreferences")) { observePreferences() }
        } else {
            observeProjectJob?.cancel()
            observeProjectJob = null
            observePreferencesJob?.cancel()
            observePreferencesJob = null
            pollJob?.cancel()
            pollJob = null
            session.closeEditGroup()
        }
    }

    fun flushSave() = session.flushSave()

    // --- Transport ---------------------------------------------------------------------------------------------------

    fun playPause() {
        if (session.isPlaying) {
            session.pause()
        } else {
            view.update { it.copy(following = true) }
            session.play()
        }
    }

    fun skipToStart() {
        if (takeRunning()) return
        view.update { it.copy(following = true, positionBeats = Beats.Zero, positionSeconds = 0.0, viewport = it.viewport.scrollToStart()) }
        session.skipToStart()
    }

    fun stepBar(delta: Int) {
        if (takeRunning()) return
        session.stepBar(delta)
    }

    /** A ruler tap: snapped to the grid, and the view follows the playhead again (spec FR-012); ignored during a take (010 FR-009). */
    fun seek(beats: Beats) {
        if (takeRunning()) return
        val target = snapped(beats)
        view.update { it.copy(following = true, positionBeats = target, viewport = it.viewport.follow(target)) }
        session.seek(target)
    }

    /** A ruler drag (clarification 4): playback pauses for the drag and resumes from the release point. */
    fun scrubStart() {
        if (takeRunning()) return
        resumeAfterScrub = session.isPlaying
        if (resumeAfterScrub) session.pause()
    }

    /** The marker under the finger, snapped to the grid when it is on (spec FR-011, D1). */
    fun scrub(beats: Beats) {
        if (takeRunning()) return
        val target = snapped(beats)
        view.update { it.copy(positionBeats = target) }
        session.seek(target)
    }

    /** The release point, snapped like the drag; playback resumes from it if the drag paused it. */
    fun scrubEnd(beats: Beats) {
        if (takeRunning()) return
        val target = snapped(beats)
        view.update { it.copy(positionBeats = target, following = true) }
        session.seek(target)
        if (resumeAfterScrub) {
            resumeAfterScrub = false
            session.play()
        }
    }

    /**
     * The transport bar's slider or the mixer's master fader. As [setGain], the volume the control shows already, a
     * whole percent, is no edit (feature 015, spec FR-041; contracts/document-and-session.md §5 rule 6): a touch that
     * changes nothing is no step of the history and switches the master volume's automation off no more than it does
     * a track's.
     */
    fun setMasterVolume(percent: Int) {
        val asked = Percent.clamped(percent)
        val shown = heldAgainst(AutomationTarget.MasterVolume)
        if (shown != null && shown.roundToInt() == asked.value) return
        edit(SetMasterVolume(asked))
    }

    fun toggleMetronome() = metronome.toggle()

    // --- Viewport ----------------------------------------------------------------------------------------------------

    /** The lane area's width in pixels and the density; the first measure fits the project or restores the stored zoom. */
    fun viewportMeasured(widthPx: Double, densityScale: Double, leadInPx: Double = 0.0) {
        if (widthPx <= 0.0) return
        view.update { current ->
            val port = current.viewport
            if (port.widthPx == widthPx && port.densityScale == densityScale && port.leadInPx == leadInPx) return@update current
            val next = if (port.widthPx <= 0.0) {
                initialZoom(port.copy(widthPx = widthPx, densityScale = densityScale, leadInPx = leadInPx))
            } else {
                port.remeasured(widthPx, densityScale, leadInPx)
            }
            current.copy(viewport = next)
        }
    }

    fun zoomAround(centreX: Double, factor: Double) {
        updateViewport { it.zoomAround(centreX, factor) }
        scheduleViewStateSave()
    }

    /** One step is a factor of √2; two steps double the zoom. */
    fun zoomStep(steps: Int) {
        updateViewport { it.zoomAround(it.widthPx / 2, STEP_FACTOR.pow(steps)) }
        scheduleViewStateSave()
    }

    fun fitProject() {
        updateViewport { it.fit() }
        scheduleViewStateSave()
    }

    /** A manual scroll suspends following until play, skip-to-start or a ruler tap (spec FR-012). */
    fun scrollBy(px: Double) {
        view.update { it.copy(following = false, viewport = it.viewport.scrollBy(px)) }
    }

    /** The overview strip's window dragged (spec FR-015, D1): [beats] at the left edge, a manual scroll like [scrollBy]. */
    fun scrollTo(beats: Beats) {
        view.update { it.copy(following = false, viewport = it.viewport.scrollTo(beats)) }
    }

    /**
     * The overview strip zoomed (spec FR-015): the span from [startBeats] to [endBeats] fills the lanes, the zoom clamped to
     * the widest and closest levels and [startBeats] at the left edge, held at the lead-in at the earliest; following stops
     * and an empty span is ignored.
     */
    fun zoomTo(startBeats: Beats, endBeats: Beats) {
        val span = endBeats.value - startBeats.value
        if (span <= 0.0) return
        view.update { it.copy(following = false) }
        updateViewport { port -> port.zoomToVisible(startBeats, span) }
        scheduleViewStateSave()
    }

    fun setGrid(grid: GridSize) {
        view.update { it.copy(grid = grid) }
        scheduleViewStateSave()
    }

    /** The overflow menu's "Overview strip" entry (spec FR-015; T151): shown or hidden at once, remembered on the device. */
    /** The menu's "Full screen" (true) or "Exit full screen" (false): the platform resizes the window (feature 011). */
    fun setFullScreen(fullScreen: Boolean) {
        if (fullScreen) windowControls.enterFullScreen() else windowControls.exitFullScreen()
    }

    fun setOverviewStripShown(shown: Boolean) {
        overviewStripShown.value = shown
        viewModelScope.launch(CoroutineName("setOverviewStripShown")) { timelinePreferences.setOverviewStripShown(shown) }
    }

    // --- Tracks ------------------------------------------------------------------------------------------------------

    /**
     * "+ Track", "Audio track": a new track at the bottom, selected so the next "Add audio…" lands on it (spec FR-019;
     * feature 014, FR-007); refused during a take (010 FR-018).
     */
    fun addAudioTrack() {
        if (takeRunning()) return
        addTrackSelected()
    }

    /**
     * "+ Track", "Drum track" (feature 014, spec FR-008): a drum track at the bottom with one pattern clip from the
     * bar the playhead is in, as one undo step; the track is selected and Pads opens on the new pattern.
     */
    fun addDrumTrack() {
        if (takeRunning()) return
        val add = AddDrumTrack(atBeats = currentUi().positionBeats)
        if (!edit(add)) return
        view.update { it.copy(selection = Selection.TrackSelected(add.trackId)) }
        leaveForPads(PadsRequest.Clip(add.clipId))
    }

    /** A drum track's Pads button and its menu's "Drum sequencer" (feature 014, spec FR-010): Pads opens on that track. */
    fun openPads(id: TrackId) {
        if (takeRunning()) return
        if (session.state.value.project?.findTrack(id)?.isDrum != true) return
        leaveForPads(PadsRequest.Track(id))
    }

    /** A second tap, a double click, Enter or "Edit pattern" (feature 014, spec FR-018): the clip is selected and Pads opens on it. */
    fun openPattern(clipId: ClipId) {
        if (takeRunning()) return
        val project = session.state.value.project ?: return
        if (project.findPatternClip(clipId) == null) return
        val track = project.trackOf(clipId) ?: return
        view.update { it.copy(selection = Selection.ClipSelected(track.id, clipId)) }
        leaveForPads(PadsRequest.Clip(clipId))
    }

    /**
     * "Add pattern" in a drum track's menu (feature 014, spec FR-024): a pattern clip from the first free bar at or
     * after the playhead, selected. Timeline stays on show; the sequencer shows the new pattern when it is opened.
     */
    fun addPattern(id: TrackId) {
        if (takeRunning()) return
        val add = AddPatternClip(id, currentUi().positionBeats)
        if (edit(add)) view.update { it.copy(selection = Selection.ClipSelected(id, add.clipId)) }
    }

    /** What Pads is to show goes to the store, then the shell is asked for the destination. */
    private fun leaveForPads(request: PadsRequest) {
        pads.ask(request)
        padsDoor.trySend(Unit)
    }

    /** "+ Track": the new track, selected; its id, or null when the session refused the edit. */
    private fun addTrackSelected(): TrackId? {
        val add = AddTrack()
        if (!edit(add)) return null
        view.update { it.copy(selection = Selection.TrackSelected(add.id)) }
        return add.id
    }

    fun selectTrack(id: TrackId) = view.update { it.copy(selection = Selection.TrackSelected(id)) }

    fun toggleMute(id: TrackId) {
        val track = session.state.value.project?.findTrack(id) ?: return
        edit(SetMuted(id, !track.muted))
    }

    fun toggleSolo(id: TrackId) {
        val track = session.state.value.project?.findTrack(id) ?: return
        edit(SetSoloed(id, !track.soloed))
    }

    /**
     * The strip's fader or the header's readout. The gain the control shows already is no edit (feature 015, spec
     * FR-041; contracts/document-and-session.md §5 rule 6): a touch that changes nothing is no step of the history and
     * switches no automation off. Any other gain is one, down to the control's smallest step, and the session hands the
     * volume over.
     */
    fun setGain(id: TrackId, gainDb: GainDb) {
        val shown = heldAgainst(AutomationTarget.TrackVolume(id))
        if (shown != null && GainDb.clamped(shown).value == gainDb.value) return
        edit(SetGain(id, gainDb))
    }

    /**
     * The strip's knob or the header's readout (feature 012, spec FR-007): one coalesced run per track until
     * [gestureSettled]. As [setGain], the pan the control shows already, a whole percent, is no edit.
     */
    fun setPan(id: TrackId, pan: Pan) {
        val shown = heldAgainst(AutomationTarget.TrackPan(id))
        if (shown != null && shown.roundToInt() == pan.percent) return
        edit(SetPan(id, pan))
    }

    fun moveTrack(id: TrackId, delta: Int) {
        if (delta == 0 || takeRunning()) return
        edit(MoveTrack(id, if (delta < 0) MoveDirection.Up else MoveDirection.Down))
    }

    fun requestDeleteTrack(id: TrackId) {
        if (takeRunning()) return
        view.update { it.copy(confirmDelete = id) }
    }

    fun confirmDeleteTrack() {
        val id = view.value.confirmDelete ?: return
        if (takeRunning()) return
        view.update { it.copy(confirmDelete = null, selection = if (it.selection.trackIdOrNull == id) Selection.None else it.selection, expandedTrack = it.expandedTrack.takeUnless { track -> track == id }) }
        edit(DeleteTrack(id))
    }

    fun dismissDeleteTrack() = view.update { it.copy(confirmDelete = null) }

    /**
     * The expanded layout's inline settings row: open for [id] at its top, closed for null (spec FR-041). The header's
     * chevron, the row's own collapse control and the hand-off across 840 dp; no section is asked into view.
     */
    fun expandTrack(id: TrackId?) = view.update { it.copy(expandedTrack = id, expandedSection = 0) }

    /**
     * "Track settings" in a track's menu (spec FR-041; feature 013, FR-058): the settings at their top, inline from
     * 840 dp and as the shell's screen under it. The screen opens at its top wherever its rack's screen was left: the
     * offset the racks' store keeps is for a screen shown again without a door (FR-007), so this door forgets it.
     */
    fun openTrackSettings(id: TrackId) {
        if (inlineSettings) {
            openInline(id, section = 0)
        } else {
            forgetRackScroll(id)
            nested.trySend(NestedScreenRequest.TrackSettings(id, SettingsSection.Top))
        }
    }

    /**
     * "Effects" in a track's menu and the key "E" (feature 013, spec FR-057, FR-058): [id] becomes the selected track
     * and its settings open with the "Effects" section in view, in the form the window asks for: inline from 840 dp,
     * each call a new request ([TimelineUiState.expandedSection]); under it the shell is asked for the settings screen
     * at that section. A track the project does not hold opens nothing.
     */
    fun openTrackEffects(id: TrackId) {
        if (session.state.value.project?.findTrack(id) == null) return
        selectTrack(id)
        if (inlineSettings) {
            sectionRequests += 1
            openInline(id, section = sectionRequests)
        } else {
            nested.trySend(NestedScreenRequest.TrackSettings(id, SettingsSection.Effects))
        }
    }

    /**
     * The "FX" button of the mixer's master strip (feature 013, spec FR-004, FR-059): asks the shell for the master
     * effects screen, at every window width. The mixer sheet stays as it is, so Back finds it open (FR-060).
     */
    fun openMasterEffects() {
        nested.trySend(NestedScreenRequest.MasterEffects)
    }

    /** The lanes box was last measured under the expanded layout: a track's settings open inline (spec FR-041). */
    private val inlineSettings: Boolean get() = lanes.value.layout.inlineSettings

    /**
     * Opens [id]'s inline settings through one of the menu's doors. The inline form and the mixer sheet use the same
     * lanes' area, so an open sheet closes and gives its metering back (feature 013, spec FR-058).
     */
    private fun openInline(id: TrackId, section: Int) {
        if (view.value.mixer.open) closeMixerSheet()
        view.update { it.copy(expandedTrack = id, expandedSection = section) }
    }

    /** Forgets how far the screen of [id]'s rack was scrolled; nothing while no project is open. */
    private fun forgetRackScroll(id: TrackId) {
        val project = session.state.value.project ?: return
        val target = RackTarget.Track(id)
        // Asked for first, so that the store holds this project's racks and no other's before it is written.
        racks.state(project.id, target)
        racks.update(target) { it.copy(scroll = 0) }
    }

    /**
     * One file onto [trackId] or the selected track; with no selection the toolbar's entry behaves as "as new track"
     * (spec FR-043), and so it does for a drum track, which holds no audio (feature 014, spec FR-012).
     */
    fun addAudio(trackId: TrackId?) {
        if (takeRunning()) return
        val target = (trackId ?: currentUi().selection.trackIdOrNull)?.takeUnless(::isDrumTrack)
        pickAudio(if (target == null) ImportTarget.NewTracks(insertionPoint()) else ImportTarget.Track(target, insertionPoint()))
    }

    fun addAudioAsNewTrack() {
        if (takeRunning()) return
        pickAudio(ImportTarget.NewTracks(insertionPoint()))
    }

    // --- Recording (feature 010) --------------------------------------------------------------------------------------

    /** The transport bar's width from the screen's constraints: Record and the monitor toggle move with it (spec FR-007, FR-026). */
    fun barWidthMeasured(width: Dp) {
        barWidth.value = width
    }

    // --- The mixer (feature 012, contracts/mixer-ui.md, mixer-session.md) ------------------------------------------------

    /**
     * The Mixer button and the X key (spec FR-017, FR-018): opens the sheet at its half height and starts the meters (the
     * sheet holds one of the session's metering counts), or closes it and releases them. Never touches the transport
     * (FR-024); the close is the `timeline.mixerClose` section.
     */
    fun toggleMixer() {
        // While the mixer has a window of its own, the button and X bring that window to the front (spec FR-021a).
        if (windowCapabilities.mixerWindowOpen.value) {
            windowCapabilities.openMixerWindow()
            return
        }
        if (view.value.mixer.open) {
            closeMixerSheet()
        } else {
            view.update { it.copy(mixer = it.mixer.copy(open = true, height = MixerHeight.Half)) }
            session.setMetering(true)
        }
    }

    /** Closes the open sheet and releases its metering count: the `timeline.mixerClose` section. */
    private fun closeMixerSheet() {
        PerfTrace.section(PerfSection.TIMELINE_MIXER_CLOSE) {
            view.update { it.copy(mixer = it.mixer.copy(open = false)) }
            session.setMetering(false)
        }
    }

    /**
     * The handle's "Open in a window" (spec FR-021a): the sheet closes (its metering count goes with it; the window holds
     * its own) and the platform opens the mixer's window over the same session.
     */
    fun openMixerWindow() {
        if (view.value.mixer.open) toggleMixer()
        windowCapabilities.openMixerWindow()
    }

    /** The height a settled drag or the handle asked for (spec FR-018); landscape's single anchor overrides it when mapped. */
    fun setMixerHeight(height: MixerHeight) = view.update { it.copy(mixer = it.mixer.copy(height = height)) }

    /** A fader, knob or master drag released: the coalesced run closes, the next change starts a new undo step (spec FR-005). */
    fun gestureSettled() = session.closeEditGroup()

    /** A strip's clip square tapped: clears that track's latch at the engine's next block (spec FR-012). */
    fun resetTrackClip(id: TrackId) = session.resetTrackClip(id)

    /** The master's clip square tapped: clears the master latch (spec FR-012). */
    fun resetMasterClip() = session.resetMasterClip()

    // --- Automation (feature 015, contracts/automation-ui.md §9) --------------------------------------------------------

    /**
     * Acts on [request], which a control's "Show automation" or a notice's "Show" left in the store (spec FR-010,
     * FR-036 d): the row's lane opens on the setting, the track list is asked to bring the row into view, the
     * playhead's place, or the stretch a pass wrote, comes into view, and what stands over the lanes steps back: the
     * row's own inline settings close, and the mixer sheet drops to its half height or, where it has one height only,
     * closes. The request is taken down. Playback is not touched. Called by the screen when it is in front, so a
     * request made on a screen above waits until that screen has stepped back; one that is no longer the store's (it
     * was acted on, or its setting is gone) does nothing.
     */
    fun showAutomation(request: ShowRequest) {
        val state = session.state.value
        val project = state.project ?: return
        if (automationStore.state(project).request != request) return
        val owner = request.target.owner
        automationController.openLane(owner)
        automationStore.update { it.showing(owner, request.target).copy(request = null) }
        val stretch = request.stretch
        val place = positionOnShow(state, view.value)
        view.update { current ->
            current.copy(
                revealRow = owner,
                expandedTrack = current.expandedTrack?.takeUnless { RackTarget.Track(it) == owner },
                // A stretch is looked at where it lies; the playhead's place is followed, as after a tap on the ruler.
                following = stretch == null,
                viewport = if (stretch != null) current.viewport.showing(stretch.from, stretch.to) else current.viewport.follow(place),
            )
        }
        mixerStepsBack()
        scheduleViewStateSave()
    }

    /**
     * "Master automation" in the toolbar's menu (spec FR-009): the Master row opens, or closes when it is open. A row
     * that opens is to be in view (FR-006), and the menu is reached with the mixer's sheet over the lanes: the sheet
     * steps back as it does for "Show automation", so that the row does not open behind it.
     */
    private fun showMasterAutomation() {
        automationController.showMaster()
        val project = session.state.value.project ?: return
        if (RackTarget.Master in automationStore.state(project).lanes) mixerStepsBack()
    }

    /** The mixer's sheet out of a shown lane's way (spec FR-010): down to its half height, or closed where it has one height only. */
    private fun mixerStepsBack() {
        val mixer = view.value.mixer
        if (!mixer.open) return
        if (MixerAnchors.of(lanes.value.layout, lanes.value.height).singleAnchor) closeMixerSheet() else if (mixer.height != MixerHeight.Half) setMixerHeight(MixerHeight.Half)
    }

    /** The track list has brought the row it was asked for into view. */
    fun rowRevealed() = view.update { if (it.revealRow == null) it else it.copy(revealRow = null) }

    /**
     * The lanes box measured under [layout] (spec FR-016, FR-021, FR-022): the anchors and the strip form derive from
     * it. The automation store hears the window's layout here too (feature 015, spec FR-005): in a window that takes
     * one lane at a time the lane opened last stays open and the others close, now and for as long as the window is so.
     */
    fun lanesMeasured(layout: TimelineLayout, height: Dp) {
        lanes.value = LanesBox(layout, height)
        automationStore.takeOneLane(layout.oneLaneAtATime)
    }

    override fun onCleared() {
        // The sheet dies with the ViewModel: its metering count is released so the engine stops measuring (FR-013).
        if (view.value.mixer.open) session.setMetering(false)
        // A run of the point bar's steps that still waits is one undo step now: its wait goes with this scope (feature 015).
        automationController.close()
    }

    /**
     * The arm toggle (spec FR-001, FR-005): arms [id], disarms it when it is the armed one; nothing during a take
     * (FR-018), and nothing for a drum track, which is never recorded onto (feature 014, spec FR-012).
     */
    fun arm(id: TrackId) {
        val recording = session.state.value.recording
        if (recording.takeRunning || isDrumTrack(id)) return
        if (recording.armedTrack == id) session.disarm() else session.arm(id)
    }

    /**
     * Record (spec FR-008, FR-009): ends a running take, cancels a count-in, starts a take on the armed track, or arms
     * first: the selected track, or a track added as "+ Track"'s "Audio track" does when nothing is selected or the
     * selected track is a drum track (feature 014, spec FR-012).
     */
    fun record() {
        when (session.state.value.recording.phase) {
            is RecordingState.Recording -> session.stopRecording()
            is RecordingState.PreRoll -> session.cancelRecording()
            is RecordingState.Finalising -> Unit
            is RecordingState.Arming, is RecordingState.Armed -> session.record()
            RecordingState.Disarmed -> {
                val target = currentUi().selection.trackIdOrNull?.takeUnless(::isDrumTrack) ?: addTrackSelected() ?: return
                session.record(armFirst = target)
            }
        }
    }

    /** Ends the running take and keeps it (spec FR-009); nothing otherwise. */
    fun stopRecording() = session.stopRecording()

    /** The meter's clip square tapped: the latch clears (spec FR-006). */
    fun resetClip() = session.resetClip()

    fun toggleMonitor() = session.toggleMonitor()

    /** The metronome sheet's count-in (spec FR-015): a project setting, read-only during a take (FR-018). */
    fun setCountIn(countIn: CountIn) {
        metronome.setCountIn(countIn)
    }

    /** The denied snackbar's action (spec FR-020): the system settings, or the prompt again. */
    fun requestMicrophone() = session.requestMicrophone()

    private fun takeRunning(): Boolean = session.state.value.recording.takeRunning

    private fun isDrumTrack(id: TrackId): Boolean = session.state.value.project?.findTrack(id)?.isDrum == true

    /**
     * Files dropped on the timeline (feature 011, spec FR-026): the planned target goes to the session, which names the
     * items the drop left out in its refusal message; with no audio at all, a message says so. Projects' plan never
     * reaches the timeline. A file aimed at a drum track becomes a new track, as one dropped on empty space does
     * (feature 014, spec FR-012).
     */
    fun drop(outcome: DropOutcome) {
        when (val plan = outcome.plan) {
            is DropPlan.AddToTrack -> {
                val target = if (isDrumTrack(plan.trackId)) ImportTarget.NewTracks(plan.atBeats) else ImportTarget.Track(plan.trackId, plan.atBeats)
                session.importAudio(listOf(plan.file), target, outcome.skipped)
            }
            is DropPlan.NewTracks -> session.importAudio(plan.files, ImportTarget.NewTracks(plan.atBeats), outcome.skipped)
            is DropPlan.NewProject -> session.importAudio(plan.files, ImportTarget.NewTracks(insertionPoint()), outcome.skipped)
            DropPlan.Nothing -> local.trySend(TimelineMessage.NoAudioFound(outcome.skipped))
        }
    }

    // --- Clips -------------------------------------------------------------------------------------------------------

    fun selectClip(trackId: TrackId, clipId: ClipId) = view.update { it.copy(selection = Selection.ClipSelected(trackId, clipId)) }

    fun clearSelection() = view.update { it.copy(selection = Selection.None) }

    /**
     * Splits the selected clip at the playhead (spec FR-032); the new right half becomes the selection. An audio clip
     * is cut at the playhead on the grid; a pattern clip at its bar line nearest the playhead, whatever Snap says
     * (feature 014, spec FR-019), which the editor finds.
     */
    fun split() {
        val state = currentUi()
        val trackId = state.selection.trackIdOrNull ?: return
        if (!state.canSplit || takeRunning()) return
        val split = state.selectedClip?.let { SplitClip(it.id, Snap.snap(state.positionBeats, state.grid, state.timeSignature)) }
            ?: state.selectedPatternClip?.let { SplitClip(it.id, state.positionBeats) }
            ?: return
        PerfTrace.section(PerfSection.TIMELINE_CLIP_SPLIT) {
            if (edit(split)) view.update { it.copy(selection = Selection.ClipSelected(trackId, split.rightId)) }
        }
    }

    /**
     * A clip to [toTrack] at [startBeats] on the grid; a pattern clip's start rests on a bar line whatever Snap says
     * (feature 014, spec FR-021). A lane of the other kind refuses it, and the message says why (spec FR-012).
     */
    fun moveClip(clipId: ClipId, toTrack: TrackId, startBeats: Beats) {
        if (takeRunning()) return
        val state = currentUi()
        val grid = if (session.state.value.project?.findPatternClip(clipId) != null) GridSize.Bar else state.grid
        val target = Snap.snap(startBeats, grid, state.timeSignature)
        if (edit(MoveClip(clipId, toTrack, target))) view.update { it.copy(selection = Selection.ClipSelected(toTrack, clipId)) }
    }

    /** A long press (touch) or a press past the slop (pointer) lifts the clip; it is selected and follows the finger (spec FR-033). */
    fun clipDragStart(clipId: ClipId) {
        if (takeRunning()) return
        val project = session.state.value.project ?: return
        val track = project.trackOf(clipId) ?: return
        val start = project.findClip(clipId)?.startBeats ?: project.findPatternClip(clipId)?.startBeats ?: return
        session.closeEditGroup()
        view.update { it.copy(selection = Selection.ClipSelected(track.id, clipId), drag = ClipDragState(clipId, track.id, start)) }
    }

    fun clipDrag(clipId: ClipId, deltaBeats: Double, deltaTracks: Int) {
        view.update { current ->
            val drag = current.drag
            if (drag == null || drag.clipId != clipId) current else current.copy(drag = drag.copy(deltaBeats = deltaBeats, deltaTracks = deltaTracks))
        }
    }

    /** Release: one MoveClip with the snapped start and the target track; an unchanged or refused drop leaves the clip where it was. */
    fun clipDragEnd() {
        val drag = view.value.drag ?: return
        view.update { it.copy(drag = null) }
        val project = session.state.value.project ?: return
        val target = dropTarget(project, drag) ?: return
        if (target.first == drag.originTrack && target.second == drag.originStart) return
        moveClip(drag.clipId, target.first, target.second)
    }

    fun clipDragCancel() = view.update { it.copy(drag = null) }

    /**
     * A pattern clip's "Duplicate", from its menu or the toolbar's overflow (feature 014, spec FR-019, FR-023): a copy
     * on the clip's track at the first free bar after it, as long as the clip where the room allows, selected. Where
     * there is not a bar of room the message says so and the selection stays.
     */
    fun duplicateClip(clipId: ClipId) {
        if (takeRunning()) return
        val project = session.state.value.project ?: return
        if (project.findPatternClip(clipId) == null) return
        val track = project.trackOf(clipId) ?: return
        val duplicate = DuplicatePatternClip(clipId)
        if (edit(duplicate)) view.update { it.copy(selection = Selection.ClipSelected(track.id, duplicate.newId)) }
    }

    fun deleteClip(clipId: ClipId) {
        if (takeRunning()) return
        if (edit(DeleteClip(clipId))) view.update { current -> current.copy(selection = current.selection.takeUnless { it is Selection.ClipSelected && it.clipId == clipId } ?: Selection.None) }
    }

    // --- A pattern clip's end (feature 014, spec FR-020) ------------------------------------------------------------------

    /** The handle at a pattern clip's end is taken: the clip is selected and its end follows the drag as view state. */
    fun handleDragStart(clipId: ClipId) {
        if (takeRunning()) return
        val project = session.state.value.project ?: return
        val clip = project.findPatternClip(clipId) ?: return
        val track = project.trackOf(clipId) ?: return
        session.closeEditGroup()
        view.update { it.copy(selection = Selection.ClipSelected(track.id, clipId), handleDrag = HandleDrag(clipId, clip.endBeats)) }
    }

    /**
     * The pointer asks for [wantedEnd]: the end shown goes to the nearest of the clip's bar lines, at least one bar
     * after its start and never into the next clip on the track. Nothing is edited until the release.
     */
    fun handleDrag(clipId: ClipId, wantedEnd: Beats) {
        val project = session.state.value.project ?: return
        val clip = project.findPatternClip(clipId) ?: return
        val end = PatternClipSpan.endFor(clip, wantedEnd, nextStart(project, clip), project.stepGrid)
        view.update { current -> if (current.handleDrag?.clipId == clipId) current.copy(handleDrag = HandleDrag(clipId, end)) else current }
    }

    /** Release: one `SetPatternClipLength`, one undo step; a handle released where it was is no edit. */
    fun handleDragEnd() {
        val drag = view.value.handleDrag ?: return
        view.update { it.copy(handleDrag = null) }
        if (takeRunning()) return
        val clip = session.state.value.project?.findPatternClip(drag.clipId) ?: return
        if (drag.endBeats != clip.endBeats) edit(SetPatternClipLength(drag.clipId, drag.endBeats - clip.startBeats))
    }

    fun handleDragCancel() = view.update { it.copy(handleDrag = null) }

    /** `]` and "Longer by one bar": the selected pattern clip's end goes to its next bar line, unless the next clip begins before it. */
    fun clipLonger() = resizeSelected { project, clip -> PatternClipSpan.nextEnd(clip, nextStart(project, clip), project.stepGrid) }

    /** `[` and "Shorter by one bar": the end goes to the clip's last bar line before it, never leaving less than one bar. */
    fun clipShorter() = resizeSelected { project, clip -> PatternClipSpan.previousEnd(clip, project.stepGrid) }

    /** The selected pattern clip to the end [newEnd] names, as one undo step; nothing without one or while a take runs. */
    private fun resizeSelected(newEnd: (Project, PatternClip) -> Beats?) {
        if (takeRunning()) return
        val project = session.state.value.project ?: return
        val selected = view.value.selection as? Selection.ClipSelected ?: return
        val clip = project.findPatternClip(selected.clipId) ?: return
        val end = newEnd(project, clip) ?: return
        edit(SetPatternClipLength(clip.id, end - clip.startBeats))
    }

    /** Where the next clip on [clip]'s track begins; null when [clip] is the last. */
    private fun nextStart(project: Project, clip: PatternClip): Beats? {
        val track = project.trackOf(clip.id) ?: return null
        return project.spans(track).firstOrNull { it.startBeats.value > clip.startBeats.value }?.startBeats
    }

    /** The clip's "Follow tempo" switch (contracts/clip-tempo.md): one undo step, refused while a take runs. */
    fun setFollowsTempo(clipId: ClipId, follows: Boolean) {
        if (takeRunning()) return
        edit(SetFollowsTempo(clipId, follows))
    }

    /**
     * One step back in the project's history; refused while a take runs. A step the Timeline does not show, an effect's
     * while its rack is not open in the inline settings, is named in a message ("Undone: Drive, Track 1"; feature 013,
     * spec FR-015).
     */
    fun undo() {
        if (takeRunning()) return
        val change = session.undo() ?: return
        if (!onShow(change)) rackMessage(RackMessage.Undone(change))
    }

    /** One step forward again; refused while a take runs. A step the Timeline does not show is named ("Redone: …"). */
    fun redo() {
        if (takeRunning()) return
        val change = session.redo() ?: return
        if (!onShow(change)) rackMessage(RackMessage.Redone(change))
    }

    /**
     * True when the Timeline shows [change] as it happens: every step of its own (clips, tracks, a track's fields, the
     * project's), and a rack's step while that rack is the one open in the inline settings. The master's rack is never
     * on show here: its screen is another. A pattern's hits and a drum track's kit, swing and sounds are the sequencer's
     * (feature 014): Timeline draws a pattern only as a miniature, so their steps are named ("Undid a change to
     * Pattern 2", "Undid: kit").
     */
    private fun onShow(change: ProjectChange): Boolean = when (change) {
        is ProjectChange.EffectAdded -> rackOnShow(change.target)
        is ProjectChange.EffectRemoved -> rackOnShow(change.target)
        is ProjectChange.EffectMoved -> rackOnShow(change.target)
        is ProjectChange.EffectSwitched -> rackOnShow(change.target)
        is ProjectChange.RackSwitched -> rackOnShow(change.target)
        is ProjectChange.EffectSettingChanged -> rackOnShow(change.target)
        ProjectChange.ClipsChanged, ProjectChange.TracksChanged, is ProjectChange.TrackChanged, is ProjectChange.ProjectFieldChanged -> true
        is ProjectChange.PatternChanged, is ProjectChange.DrumSettingChanged -> false
        // Feature 015 (spec FR-030): a curve's step is on show while its row's lane is open on that setting; elsewhere
        // it is named ("Undone: Volume automation, Track 1").
        is ProjectChange.AutomationChanged -> laneOnShow(change.target)
    }

    private fun laneOnShow(target: AutomationTarget): Boolean {
        val project = session.state.value.project ?: return false
        val view = automationStore.state(project)
        return target.owner in view.lanes && view.settingOf(target.owner) == target
    }

    private fun rackOnShow(target: RackTarget): Boolean = when (target) {
        is RackTarget.Track -> inlineSettings && view.value.expandedTrack == target.id
        RackTarget.Master -> false
    }

    // --- Tempo, signature, sheets ------------------------------------------------------------------------------------

    fun openSheet(sheet: TimelineSheet?) = view.update { it.copy(sheet = sheet) }

    /** The tempo dialog's live drag: the project follows at once so the ruler and the click show it (spec FR-035). */
    fun tempoDragging(tempo: Tempo) = tempoEditor.dragging(tempo)

    fun tempoCommit(tempo: Tempo) = tempoEditor.commit(tempo)

    fun setTimeSignature(signature: TimeSignature) = metronome.setTimeSignature(signature)

    /** A tap in the tempo dialog: the run's average becomes the tempo at once; the run ends two seconds after the last tap, as one undo step. */
    fun tapTempo(atNanos: Long) = tempoEditor.tap(atNanos)

    // --- Metronome settings sheet: the global metronome's preferences (spec FR-038, FR-039) ----------------------------

    fun selectClickSound(sound: ClickSound) = metronome.selectClickSound(sound)

    fun selectSubdivision(subdivision: Subdivision) = metronome.selectSubdivision(subdivision)

    /** Cycles one accent cell of the pattern laid over the project's signature; a hand-edited pattern has no named style. */
    fun cycleBeat(index: Int) = metronome.cycleBeat(index)

    fun selectStyle(style: MetronomeStyle) = metronome.selectStyle(style)

    fun importCustomSound() {
        local.trySend(TimelineMessage.CustomSoundFromMetronome)
    }

    // --- Messages ----------------------------------------------------------------------------------------------------

    /**
     * A message of the inline settings' rack (feature 013, research R22): the Timeline's own snackbar shows it, in line
     * with its other messages, since the inline row has no host of its own.
     */
    fun rackMessage(message: RackMessage) {
        local.trySend(TimelineMessage.Rack(message, EffectsCopy.message(message, session.state.value.project)))
    }

    /**
     * The screen is about to show [message]; false when it is not to be shown any more. The overload notice counts as
     * shown for the open project from this moment, so no other screen shows it again (feature 013, spec FR-056). A
     * notice the session holds about automation (feature 015) is taken down, and is not shown here when another screen
     * has shown it meanwhile or a newer one has taken its place. Every other message is shown.
     */
    fun messageShown(message: TimelineMessage): Boolean {
        if (message is TimelineMessage.Rack && message.message == RackMessage.Overloaded) session.overloadNoticeShown()
        return if (message is TimelineMessage.Automation && message.posted) automationController.noticeShown(message.notice) else true
    }

    /**
     * The action of [message]'s snackbar was pressed: the microphone's prompt or settings, the undo of a removed effect,
     * or what a notice about automation offers ("Show", "Turn on", "Undo").
     */
    fun messageAction(message: TimelineMessage) {
        when (message) {
            is TimelineMessage.MicrophoneDenied -> requestMicrophone()
            is TimelineMessage.Rack -> when (val rack = message.message) {
                is RackMessage.Removed -> rack.undo()
                is RackMessage.Undone, is RackMessage.Redone, RackMessage.Overloaded -> Unit
            }
            is TimelineMessage.Automation -> automation.onNoticeAction(message.notice)
            is TimelineMessage.ImportRefused, TimelineMessage.StartFailed, is TimelineMessage.DocumentUnavailable, is TimelineMessage.AssetsMissing,
            TimelineMessage.SaveFailed, TimelineMessage.ProjectTooLarge, is TimelineMessage.EditRejected, TimelineMessage.PickFailed,
            is TimelineMessage.NoAudioFound, TimelineMessage.CustomSoundFromMetronome, TimelineMessage.MonitorNeedsHeadphones,
            TimelineMessage.RecordRefused, is TimelineMessage.TakeEnded, TimelineMessage.NoMicrophone, is TimelineMessage.DrumSoundsFailed -> Unit
        }
    }

    // --- Mapping -----------------------------------------------------------------------------------------------------

    private fun mapState(
        state: SessionState,
        view: TimelineViewState,
        overviewStripShown: Boolean,
        metronomeSettings: MetronomeSettings,
        barWidth: Dp,
        fullScreenItem: FullScreenItem,
        lanes: LanesBox,
    ): TimelineUiState {
        val project = state.project ?: return TimelineUiState(
            loaded = state.unavailable != null,
            playback = state.playback,
            overviewStripShown = overviewStripShown,
            fullScreenItem = fullScreenItem,
            metronomeSettings = metronomeSettings,
            barWidth = barWidth,
        )
        val tempoMap = project.tempoMap
        val audible = project.audibleTracks
        val recording = state.recording
        val armedTrack = recording.armedTrack
        val recordInBar = barWidth >= RecordInBarFrom
        val takeRunning = recording.takeRunning
        val stepGrid = project.stepGrid
        val positionBeats = positionOnShow(state, view)
        // What the pass that is being recorded has written so far: its settings show their working curves, and a
        // selection of their points goes, since the pass replaces what it runs over (feature 015).
        val pass = state.passCurves
        val automationView = automationStore.state(project, pass.keys)
        val tracks = project.tracks.map { track ->
            val owner = RackTarget.Track(track.id)
            TrackUi(
                id = track.id,
                name = track.name,
                label = track.label,
                colorIndex = track.colorIndex,
                gainDb = AutomationUiMapper.shown(project, AutomationTarget.TrackVolume(track.id), positionBeats, pass)?.let(GainDb::clamped) ?: track.gainDb,
                muted = track.muted,
                soloed = track.soloed,
                audible = track.id in audible,
                armed = track.id == armedTrack,
                recordHere = track.id == armedTrack && !recordInBar,
                pan = AutomationUiMapper.shown(project, AutomationTarget.TrackPan(track.id), positionBeats, pass)?.let { Pan(it.roundToInt()) } ?: track.pan,
                effectCount = track.effects.chain.size,
                drum = track.isDrum,
                automationCount = AutomationUiMapper.count(project, owner),
                lane = AutomationUiMapper.lane(project, automationView, owner, positionBeats, locked = takeRunning, pass = pass),
                volume = AutomationUiMapper.control(project, automationView, AutomationTarget.TrackVolume(track.id), pass),
                patternClips = track.drums?.patternClips.orEmpty().map { clip ->
                    PatternClipUi(
                        id = clip.id,
                        name = clip.name,
                        startBeats = clip.startBeats,
                        lengthBeats = clip.lengthBeats,
                        miniature = PatternMiniature.of(clip, stepGrid),
                        startBar = floor(clip.startBeats.value / stepGrid.barBeats + BAR_EPSILON).toInt() + 1,
                        bars = ceil(clip.lengthBeats.value / stepGrid.barBeats - BAR_EPSILON).toInt().coerceAtLeast(1),
                    )
                }.toPersistentList(),
                clips = track.clips.map { clip ->
                    val asset = project.assets[clip.assetId]
                    val available = asset?.isAvailable == true && clip.assetId !in state.missingAssets
                    ClipUi(
                        id = clip.id,
                        assetId = clip.assetId,
                        name = clip.name,
                        startBeats = clip.startBeats,
                        lengthBeats = project.clipLengthBeats(clip),
                        offsetFrames = clip.offsetFrames,
                        lengthFrames = clip.lengthFrames,
                        sampleRate = asset?.sampleRate ?: DEFAULT_SAMPLE_RATE,
                        overview = state.overviews[clip.assetId],
                        overviewStatus = state.assetsReady[clip.assetId] ?: if (available) OverviewStatus.Building(0f) else OverviewStatus.Failed,
                        available = available,
                        followsTempo = clip.followsTempo,
                        lengthSeconds = tempoMap.beatsToSeconds(project.clipLengthBeats(clip)),
                    )
                }.toPersistentList(),
            )
        }.toPersistentList()
        // The readout's length and the strip grow with the take once it passes the project's end (spec FR-010).
        val liveTake = recording.liveTake
        val takeEndBeats = liveTake?.let { it.startBeats + tempoMap.secondsToBeats(it.lengthSeconds) }
        val lengthBeats = if (takeEndBeats != null && takeEndBeats > project.lengthBeats) takeEndBeats else project.lengthBeats
        val lengthSeconds = max(project.lengthSeconds, takeEndBeats?.let(tempoMap::beatsToSeconds) ?: 0.0)
        val viewport = view.viewport.copy(projectLengthBeats = lengthBeats, beatsPerBar = project.timeSignature.beats)
        val playing = state.isPlaying
        val positionSeconds = if (playing) view.positionSeconds else tempoMap.beatsToSeconds(positionBeats)
        // A clip under an open automation lane is not selected (feature 015, spec FR-017): its track is, until the lane
        // closes and the clip is the selection again.
        val selection = view.selection.validated(project).let { current ->
            if (current is Selection.ClipSelected && RackTarget.Track(current.trackId) in automationView.lanes) Selection.TrackSelected(current.trackId) else current
        }
        val selectedClip = (selection as? Selection.ClipSelected)?.let { project.findClip(it.clipId) }
        val grid = view.grid ?: state.viewState.grid
        val selectedPattern = (selection as? Selection.ClipSelected)?.let { project.findPatternClip(it.clipId) }
        val canSplit = !takeRunning && when {
            // The scissors cut an audio clip at the playhead snapped to the grid (spec FR-032), so availability asks about that point.
            selectedClip != null -> {
                val start = tempoMap.beatsToSeconds(selectedClip.startBeats)
                val end = tempoMap.beatsToSeconds(selectedClip.startBeats + project.clipLengthBeats(selectedClip))
                val at = tempoMap.beatsToSeconds(Snap.snap(positionBeats, grid, project.timeSignature))
                at - start > ProjectLimits.MIN_SPLIT_EDGE_SECONDS && end - at > ProjectLimits.MIN_SPLIT_EDGE_SECONDS
            }
            // A pattern clip at its bar line nearest the playhead (feature 014, spec FR-019): the playhead inside the
            // clip, and a bar line inside it, so a clip of one bar has none.
            selectedPattern != null ->
                positionBeats.value > selectedPattern.startBeats.value &&
                    positionBeats.value < selectedPattern.endBeats.value &&
                    selectedPattern.lengthBeats.value - project.stepGrid.barBeats > BAR_EPSILON
            else -> false
        }
        val ready = tracks.all { track -> track.clips.all { !it.available || it.overviewStatus !is OverviewStatus.Building } }
        // The mixer (feature 012, data-model.md §4, §5): one strip per track, the heights from the lanes box, landscape's one anchor.
        val anchors = MixerAnchors.of(lanes.layout, lanes.height)
        val mixerHeight = if (anchors.singleAnchor) MixerHeight.Full else view.mixer.height
        // The master strip with the master volume as it is on show and what its fader needs for its automation
        // (feature 015, spec FR-008, FR-040); the transport bar's slider is given the same.
        val master = MasterUi.of(project, automationView, positionBeats, pass)
        val mixer = MixerUi(
            open = view.mixer.open,
            height = mixerHeight,
            form = StripForm.of(mixerHeight, anchors.heightOf(mixerHeight).value),
            anchors = anchors,
            strips = StripUi.forProject(project, armedTrack, automationView, positionBeats, pass),
            master = master,
            selectedIndex = selection.trackIdOrNull?.let { id -> tracks.indexOfFirst { it.id == id }.takeIf { it >= 0 } },
            canReorder = !takeRunning,
            windowAvailable = windowCapabilities.multipleWindows,
        )
        return TimelineUiState(
            loaded = true,
            projectName = project.name,
            tempo = project.tempo,
            timeSignature = project.timeSignature,
            tracks = tracks,
            lengthBeats = lengthBeats,
            lengthSeconds = lengthSeconds,
            selection = selection,
            viewport = viewport,
            grid = grid,
            overviewStripShown = overviewStripShown,
            fullScreenItem = fullScreenItem,
            following = view.following,
            playback = state.playback,
            positionBeats = positionBeats,
            positionSeconds = positionSeconds,
            metronomeOn = state.metronomeOn,
            masterVolume = master.percent,
            canUndo = state.canUndo && !takeRunning,
            canRedo = state.canRedo && !takeRunning,
            canSplit = canSplit,
            expandedTrack = view.expandedTrack?.takeIf { project.findTrack(it) != null },
            expandedSection = view.expandedSection,
            showRequest = automationView.request,
            revealRow = view.revealRow,
            masterLane = AutomationUiMapper.lane(project, automationView, RackTarget.Master, positionBeats, locked = takeRunning, pass = pass),
            masterAutomationCount = AutomationUiMapper.count(project, RackTarget.Master),
            sheet = view.sheet,
            isFirstContentReady = ready,
            missingAssets = state.missingAssets.size,
            confirmDelete = view.confirmDelete?.takeIf { project.findTrack(it) != null },
            metronomeSettings = metronomeSettings,
            tapCaption = view.tapCaption,
            drag = view.drag?.let { drag ->
                val target = dropTarget(project, drag) ?: return@let null
                val clip = project.findClip(drag.clipId)
                if (clip != null) {
                    ClipDragUi(drag.clipId, drag.originTrack, target.first, target.second, project.clipLengthBeats(clip), clip.name)
                } else {
                    // A lifted pattern clip carries its miniature, so the lane under it draws the pattern (feature 014).
                    val pattern = project.findPatternClip(drag.clipId) ?: return@let null
                    ClipDragUi(
                        drag.clipId, drag.originTrack, target.first, target.second, pattern.lengthBeats, pattern.name, PatternMiniature.of(pattern, stepGrid),
                    )
                }
            },
            handleDrag = view.handleDrag?.takeIf { !takeRunning && project.findPatternClip(it.clipId) != null },
            takeRunning = takeRunning,
            recordPhase = when (recording.phase) {
                RecordingState.Disarmed, is RecordingState.Arming, is RecordingState.Armed -> RecordButtonState.Idle
                is RecordingState.PreRoll -> RecordButtonState.CountIn
                is RecordingState.Recording, is RecordingState.Finalising -> RecordButtonState.Recording
            },
            countInBeatsLeft = (recording.phase as? RecordingState.PreRoll)?.beatsLeft ?: -1,
            monitor = recording.monitor,
            countIn = project.countIn,
            liveTake = liveTake,
            permission = recording.permission,
            barWidth = barWidth,
            mixer = mixer,
        )
    }

    /**
     * Where a drag would drop: the row offset clamped to the tracks, the start snapped to the grid and never before
     * zero. A pattern clip's start rests on a bar line whatever Snap says (feature 014, spec FR-021).
     */
    private fun dropTarget(project: Project, drag: ClipDragState): Pair<TrackId, Beats>? {
        val originIndex = project.tracks.indexOfFirst { it.id == drag.originTrack }
        if (originIndex < 0) return null
        val track = project.tracks[(originIndex + drag.deltaTracks).coerceIn(0, project.tracks.lastIndex)]
        val grid = if (project.findPatternClip(drag.clipId) != null) GridSize.Bar else view.value.grid ?: session.state.value.viewState.grid
        val start = Snap.snap(Beats(drag.originStart.value + drag.deltaBeats).coerceAtLeastZero(), grid, project.timeSignature)
        return track.id to start
    }

    private fun Selection.validated(project: Project): Selection = when (this) {
        Selection.None -> this
        is Selection.TrackSelected -> if (project.findTrack(trackId) != null) this else Selection.None
        is Selection.ClipSelected -> if (project.trackOf(clipId)?.id == trackId) this else Selection.None
    }

    // --- Helpers -----------------------------------------------------------------------------------------------------

    /** The state an intent acts on, mapped now from the sources of truth: [uiState] is derived asynchronously. */
    private fun currentUi(): TimelineUiState = mapState(
        session.state.value,
        view.value,
        overviewStripShown.value,
        metronomeSettings.value,
        barWidth.value,
        fullScreenItemOf(windowControls.fullScreenAvailable.value, windowControls.isFullScreen.value),
        lanes.value,
    )

    /**
     * How a point is placed just now (feature 015, spec FR-018, FR-026): the Timeline's Snap, and the beats 4 dp span
     * at the present zoom, which is how far a point stays from a place two points share while Snap is off.
     */
    private fun pointGrid(): PointGrid {
        val current = view.value
        // The viewport's zoom is in dp for a beat, so the gap needs no density.
        val zoom = current.viewport.pixelsPerBeat
        val gap = if (zoom > 0.0 && zoom.isFinite()) POINT_GAP_DP / zoom else 0.0
        return PointGrid(snap = current.grid ?: session.state.value.viewState.grid, fourDp = Beats(gap))
    }

    private fun fullScreenItemOf(available: Boolean, fullScreen: Boolean): FullScreenItem = when {
        !available -> FullScreenItem.Hidden
        fullScreen -> FullScreenItem.Exit
        else -> FullScreenItem.Enter
    }

    /** Applies [edit] through the session; a refusal with a reason the user can act on becomes a message. True when applied. */
    private fun edit(edit: ProjectEdit): Boolean {
        val rejection = session.edit(edit) ?: return true
        val message = TimelineMessage.EditRejected(rejection)
        if (message.text.isNotEmpty()) local.trySend(message)
        return false
    }

    private fun updateViewport(transform: (TimelineViewport) -> TimelineViewport) {
        view.update { current ->
            val state = session.state.value.project
            val port = current.viewport.copy(
                projectLengthBeats = state?.lengthBeats ?: Beats.Zero,
                beatsPerBar = state?.timeSignature?.beats ?: current.viewport.beatsPerBar,
            )
            current.copy(viewport = transform(port))
        }
    }

    private fun initialZoom(measured: TimelineViewport): TimelineViewport {
        val stored = session.state.value.viewState.zoom
        val fitted = measured.fit()
        return if (stored == null) fitted else fitted.withZoom(stored)
    }

    private suspend fun observePreferences() = coroutineScope {
        launch(CoroutineName("observeOverviewStrip")) { timelinePreferences.overviewStripShown.collect { overviewStripShown.value = it } }
        metronome.observe()
    }

    private fun scheduleViewStateSave() {
        saveViewStateJob?.cancel()
        saveViewStateJob = viewModelScope.launch(CoroutineName("saveViewState")) {
            delay(VIEW_STATE_SAVE_DELAY_MILLIS)
            val current = view.value
            // A copy: the state also holds what Pads keeps for the project (feature 014), which this screen never writes.
            val saved = session.state.value.viewState
            session.saveViewState(saved.copy(zoom = current.viewport.zoom, grid = current.grid ?: saved.grid))
        }
    }

    /** Where imported audio lands: the playhead, snapped to the grid. */
    private fun insertionPoint(): Beats = snapped(currentUi().positionBeats)

    /**
     * [beats] on the nearest line of the current grid (the beats themselves when it is off), never before zero. Reads
     * the grid and the signature directly rather than through [currentUi]: a scrub calls it once per pointer move.
     */
    private fun snapped(beats: Beats): Beats {
        val current = session.state.value
        val grid = view.value.grid ?: current.viewState.grid
        val signature = current.project?.timeSignature ?: TimeSignature.Default
        return Snap.snap(beats, grid, signature)
    }

    private fun pickAudio(target: ImportTarget) {
        viewModelScope.launch(CoroutineName("pickAudio")) {
            val picked = when (target) {
                is ImportTarget.Track -> picker.pickOne(AudioPickRequest.timelineAudio)
                is ImportTarget.NewTracks -> picker.pickMany(AudioPickRequest.timelineAudio)
            }
            when (val result = picked) {
                is AudioPickResult.Picked -> session.importAudio(result.files, target)
                AudioPickResult.Cancelled -> Unit
                is AudioPickResult.Failed -> local.trySend(TimelineMessage.PickFailed)
            }
        }
    }

    /** A newly opened project resets the view: fresh selection, no sheet, the stored or fitted zoom. */
    private suspend fun observeProject() {
        session.state.map { it.project?.id }.distinctUntilChanged().collect { id ->
            view.update { current ->
                if (current.projectId == id) return@update current
                val port = current.viewport
                // The mixer sheet stays as it was (feature 012, spec FR-022): its metering count belongs to the sheet, not the project.
                val fresh = TimelineViewState(projectId = id, viewport = port.copy(scrollBeats = Beats.Zero), mixer = current.mixer)
                if (port.widthPx > 0.0) {
                    val project = session.state.value.project
                    val measured = port.copy(scrollBeats = Beats.Zero, projectLengthBeats = project?.lengthBeats ?: Beats.Zero, beatsPerBar = project?.timeSignature?.beats ?: port.beatsPerBar)
                    fresh.copy(viewport = initialZoom(measured))
                } else {
                    fresh
                }
            }
        }
    }

    /** The 10 Hz mirror of the audible position while playing, and the paging that follows the playhead (spec FR-012). */
    private suspend fun pollPosition() {
        while (true) {
            if (session.isPlaying) {
                session.readTransport(snapshot)
                val beats = Beats(snapshot.positionBeats).coerceAtLeastZero()
                val seconds = snapshot.audiblePositionSeconds
                view.update { current ->
                    current.copy(
                        positionBeats = beats,
                        positionSeconds = seconds,
                        viewport = if (current.following) current.viewport.follow(beats) else current.viewport,
                    )
                }
            }
            delay(POLL_MILLIS)
        }
    }

    /**
     * The place the values on show are taken at (feature 015, research R24): the stopped playhead, or the 10 Hz mirror
     * of the playing one, which serves the semantics while the controls draw the live value per frame.
     */
    private fun positionOnShow(state: SessionState, view: TimelineViewState): Beats = when (val playback = state.playback) {
        is PlaybackState.Stopped -> playback.positionBeats
        is PlaybackState.Starting -> playback.positionBeats
        PlaybackState.Playing, PlaybackState.Pausing -> view.positionBeats
    }

    /**
     * The value a report of [target]'s control is held against to know whether the hand moved it (feature 015,
     * contracts/document-and-session.md §5 rule 6): the one the control shows now, in the setting's own unit, as the
     * rows and the strips are given it, which is the curve's at [positionOnShow] for a setting that follows one and
     * else the stored one. Null where a report is held against nothing and is always an edit: without a project, for a
     * setting the project does not have, and for a setting that is armed while the project plays, whose every report
     * is a sample of the pass (spec FR-032), also one of the value the control showed before the hand came.
     */
    private fun heldAgainst(target: AutomationTarget): Float? {
        val state = session.state.value
        val project = state.project ?: return null
        if (state.isPlaying && automationStore.isArmed(target)) return null
        return AutomationUiMapper.shown(project, target, positionOnShow(state, view.value), state.passCurves)
    }

    /**
     * The stretch from [from] to [to] in view (feature 015, spec FR-036 d): as it is when it lies in view already;
     * scrolled to, at the present zoom, when it fits the width, with the room before it that a followed playhead has;
     * else zoomed out until it fits with a tenth of its length on either side.
     */
    private fun TimelineViewport.showing(from: Beats, to: Beats): TimelineViewport {
        val span = to.value - from.value
        if (widthPx <= 0.0 || span <= 0.0) return follow(from)
        if (from.value >= scrollBeats.value && to.value <= endBeats.value) return this
        val before = leadInPx / devicePixelsPerBeat
        if (span + before <= visibleBeats) return scrollTo(Beats(from.value - before))
        return zoomToVisible(Beats(from.value - span * STRETCH_MARGIN), span * (1.0 + 2.0 * STRETCH_MARGIN))
    }

    /** Pages so [beats] is visible: when it leaves the view the playhead lands just past the left edge, by the lead-in. */
    private fun TimelineViewport.follow(beats: Beats): TimelineViewport {
        if (widthPx <= 0.0) return this
        val inView = beats.value >= scrollBeats.value && beats.value < endBeats.value
        return if (inView) this else scrollTo(Beats(beats.value - leadInPx / devicePixelsPerBeat))
    }

    private companion object {
        const val POLL_MILLIS = 100L
        const val VIEW_STATE_SAVE_DELAY_MILLIS = 500L
        /** For a clip whose asset entry is gone (never in a valid document); the lane still needs a rate to draw. */
        const val DEFAULT_SAMPLE_RATE = 48_000
        /** Absorbs the last-bit error of beat arithmetic where a pattern clip's bars are counted. */
        const val BAR_EPSILON = 1e-9
        /** The room a shown stretch is given on either side when the view is zoomed out for it, as a part of its length (feature 015). */
        const val STRETCH_MARGIN = 0.1
        /** How far, in dp, a point stays from a place two points already share while Snap is off (feature 015, research R18). */
        const val POINT_GAP_DP = 4.0
        val STEP_FACTOR = 2.0.pow(0.5)
    }
}
