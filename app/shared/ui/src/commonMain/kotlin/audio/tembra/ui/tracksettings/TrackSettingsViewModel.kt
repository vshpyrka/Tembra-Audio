package audio.tembra.ui.tracksettings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.drums.PadsRequest
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.Pan
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.ProjectNames
import audio.tembra.core.project.RenameTrack
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetLabel
import audio.tembra.core.project.SetMuted
import audio.tembra.core.project.SetPan
import audio.tembra.core.project.SetSoloed
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.findTrack
import audio.tembra.core.project.isDrum
import audio.tembra.data.metronome.MetronomePreferences
import audio.tembra.ui.automation.AutomationCallbacks
import audio.tembra.ui.automation.AutomationController
import audio.tembra.ui.automation.AutomationMessage
import audio.tembra.ui.automation.AutomationUiMapper
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.effects.EffectUi
import audio.tembra.ui.effects.EffectsCopy
import audio.tembra.ui.effects.NestedTransport
import audio.tembra.ui.effects.RackCallbacks
import audio.tembra.ui.effects.RackController
import audio.tembra.ui.effects.RackLayout
import audio.tembra.ui.effects.RackMessage
import audio.tembra.ui.effects.RackUi
import audio.tembra.ui.effects.RackViewStore
import audio.tembra.ui.pads.PadsCopy
import audio.tembra.ui.pads.PadsViewStore
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.SessionState
import audio.tembra.ui.session.SpectrumTelemetry
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.transport.MetronomeSheetController
import audio.tembra.ui.transport.MetronomeSheetUi
import audio.tembra.ui.transport.TransportUiState
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * The track-settings form's state holder (spec FR-041, FR-042; contracts/timeline-screen.md), shared by the nested
 * screen and the expanded layout's inline row, each in its own ViewModel store: [open] names the track, every field
 * change is one session edit, the name commits on focus loss (an empty name falls back to "Track N"), and the draft
 * travels through `ProjectSession.settingsDraft` when the window crosses 840 dp. The nested screen's transport bar
 * mirrors the session like the Timeline's, through the [NestedTransport] it shares with the master effects screen
 * (feature 013), whose `pollPosition` is the one launch while visible.
 */
@Inject
@ContributesIntoMap(AppScope::class)
@ViewModelKey
class TrackSettingsViewModel(
    private val session: ProjectSession,
    store: RackViewStore,
    preferences: MetronomePreferences,
    private val pads: PadsViewStore,
    private val automationStore: AutomationViewStore,
) : ViewModel() {

    private val view = MutableStateFlow(TrackSettingsViewState())
    // With the automation store: the bar's master volume carries its mark and its menu here too (feature 015, spec FR-008).
    private val transport = NestedTransport(session, viewModelScope, automation = automationStore)

    /** The metronome settings sheet the transport bar's metronome button opens, the Timeline's own (shared controller). */
    val metronome = MetronomeSheetController(session, preferences, viewModelScope)
    val metronomeUi: StateFlow<MetronomeSheetUi?> = metronome.ui.stateIn(viewModelScope, SharingStarted.Eagerly, metronome.current)

    /** The track's rack (feature 013): pointed at the track by [open], its cards' state in the store that outlives this ViewModel. */
    private val rack = RackController(session, store, viewModelScope, automation = automationStore)

    /**
     * Automation's commands for the form's controls (feature 015, contracts/automation-ui.md §1, §10): what a slider's or
     * a knob's own menu asks and the grips of an armed setting. The form has no timeline: "Show automation" leaves its
     * request with the store, which the Timeline answers once the form's host has stepped back to it. The scope is the
     * controller's for the wait that closes a run of a lane's steps; the form has no lane and so starts none.
     */
    private val automationController = AutomationController(session, automationStore, viewModelScope)

    /** The commands as the form's controls take them: one object for the ViewModel's life. */
    val automation: AutomationCallbacks get() = automationController.callbacks

    /** Draw-phase handle on the values the curves give their settings (feature 015, spec FR-040): a knob of the rack reads it once per frame. */
    val automationValues: AutomationTelemetry get() = session.automationValues

    /**
     * The session's notice about automation for the screen above the Timeline while it is in front (feature 015,
     * contracts/document-and-session.md §7): "Recorded: Tone, Track 1" with "Show"; "Automation off: Volume, Track 1"
     * with "Turn on" after a hand on a slider or a knob (spec FR-041); "Automation cleared" with "Undo" (spec FR-044).
     * The action of each is [automation]'s `onNoticeAction`. The screen says it is showing one with
     * [automationNoticeShown] and shows it only when that returns true; the inline form does not collect them, the
     * Timeline it stands in does.
     */
    val automationNotices: Flow<AutomationMessage> get() = automationController.notices

    /** The screen is about to show [notice]: true when it still waited, and is now taken down for every screen. */
    fun automationNoticeShown(notice: AutomationNotice): Boolean = automationController.noticeShown(notice)

    // The automation store's state only wakes the mapping, which reads the store itself: a setting armed on another
    // screen marks this form's control.
    val uiState: StateFlow<TrackSettingsUiState> = combine(session.state, view, transport.state, rack.ui, automationStore.states) { state, view, transport, rack, _ ->
        mapState(state, view, transport, rack)
    }
        .stateIn(viewModelScope, SharingStarted.Eagerly, mapState(session.state.value, view.value, transport.current, rack.current))

    val telemetry: TransportTelemetry get() = transport.telemetry

    /** Draw-phase handle on the effects' readings (feature 013): a compressor card's meter and marker read it once per frame. */
    val effectTelemetry: EffectTelemetry get() = session.effectTelemetry

    /** Draw-phase handle on the bands of the sound entering a watched equaliser (feature 013): its card's spectrum copies them once per frame. */
    val spectrumTelemetry: SpectrumTelemetry get() = session.spectrumTelemetry

    /** The rack's sixteen intents, built once: the `rack` of the form's [TrackSettingsCallbacks]. */
    val rackCallbacks: RackCallbacks get() = rack.callbacks

    /**
     * One-shot messages for the snackbar of the form's host, to its one collector (feature 013, research R22): the
     * removal of an effect with its undo, a step undone or redone here that is not this track's rack's, and the
     * overload notice, which the host answers with [overloadNoticeShown]. [messageText] gives each its words.
     */
    val messages: Flow<RackMessage> get() = rack.messages

    /** The host showed [RackMessage.Overloaded]: no other screen shows it again for this project (spec FR-056). */
    fun overloadNoticeShown() = rack.overloadNoticeShown()

    /** What the snackbar of [message] reads, the tracks named as the open project names them: "Undone: Drive, Track 1". */
    fun messageText(message: RackMessage): String = EffectsCopy.message(message, session.state.value.project)

    /**
     * Shows [trackId]'s fields and points the rack at that track; a draft left by the other form of the same track is
     * taken over (spec FR-042). Opened with [SettingsSection.Effects], the "Effects" section is asked into view: each
     * such call is one new request ([TrackSettingsUiState.showSection], spec FR-058).
     */
    fun open(trackId: TrackId, section: SettingsSection = SettingsSection.Top) {
        val carried = session.settingsDraft.value?.takeIf { it.trackId == trackId }
        rack.point(RackTarget.Track(trackId))
        view.update {
            TrackSettingsViewState(
                trackId = trackId,
                nameDraft = carried?.name,
                showSection = when (section) {
                    SettingsSection.Top -> it.showSection
                    SettingsSection.Effects -> it.showSection + 1
                },
            )
        }
    }

    fun screenVisible(visible: Boolean) {
        transport.shown(visible)
        metronome.shown(visible)
        if (!visible) {
            commitName()
            rack.hidden()
            session.closeEditGroup()
        }
    }

    // --- The rack's host (feature 013) -------------------------------------------------------------------------------

    /** The section's layout, told by the form's host when it is first known and whenever it changes (spec FR-017). */
    fun rackLayout(layout: RackLayout) = rack.layout(layout)

    /** How far the settings screen was last scrolled for this track's rack, in pixels: where a screen shown without a door starts (spec FR-007). */
    val rackScroll: Int get() = rack.scroll

    /** The settings screen came to rest [offset] pixels down. */
    fun rackScrolled(offset: Int) = rack.scrolled(offset)

    /** A card came to show the playing sound (`EffectUi.showsPlayingSound`): it takes a reading slot, which its [EffectUi.watchSlot] then carries. */
    fun watchEffect(id: EffectId) = rack.watch(id)

    /** That card no longer shows it, or left composition: the slot is given back. */
    fun unwatchEffect(id: EffectId) = rack.unwatch(id)

    // --- Fields ------------------------------------------------------------------------------------------------------

    fun editName(text: String) {
        val id = view.value.trackId ?: return
        val draft = text.take(ProjectNames.MAX_TRACK_NAME)
        view.update { it.copy(nameDraft = draft) }
        val track = session.state.value.project?.findTrack(id) ?: return
        session.settingsDraft.value = TrackSettingsDraft(id, draft, track.label, track.gainDb)
    }

    /** Applies the typed name; blank falls back to the next "Track N" (spec FR-020). */
    fun commitName() {
        val state = view.value
        val id = state.trackId ?: return
        val draft = state.nameDraft ?: return
        view.update { it.copy(nameDraft = null) }
        session.settingsDraft.value = null
        val project = session.state.value.project ?: return
        val others = project.tracks.filter { it.id != id }.map { it.name }
        val name = ProjectNames.trackNameOrDefault(draft, others)
        if (name != project.findTrack(id)?.name) session.edit(RenameTrack(id, name))
    }

    fun setLabel(label: InstrumentLabel?) = track { session.edit(SetLabel(it, label)) }

    /**
     * The gain slider. The gain the slider shows already is no edit (feature 015, spec FR-041;
     * contracts/document-and-session.md §5 rule 6): a touch that changes nothing is no step of the history and switches
     * no automation off. The slider shows and reports tenths of a decibel, so the gain on show, a curve's at the
     * playhead and rarely a whole tenth, is held against the report as the slider rounds it ([sliderGain]). Any other
     * gain is an edit, down to the slider's smallest step, and the session hands the volume over.
     */
    fun setGain(gainDb: GainDb) = track { id ->
        val shown = heldAgainst(AutomationTarget.TrackVolume(id))
        if (shown == null || sliderGain(shown) != gainDb) session.edit(SetGain(id, gainDb))
    }

    /**
     * Feature 012 (spec FR-007): the pan slider's steps coalesce into one undo step until [panSettled]. As [setGain],
     * the pan the slider shows already, a whole percent, is no edit.
     */
    fun setPan(pan: Pan) = track { id ->
        val shown = heldAgainst(AutomationTarget.TrackPan(id))
        if (shown == null || shown.roundToInt() != pan.percent) session.edit(SetPan(id, pan))
    }

    /** The pan slider released: the next step starts a new undo step (FR-005). */
    fun panSettled() = session.closeEditGroup()

    fun setMuted(muted: Boolean) = track { session.edit(SetMuted(it, muted)) }

    fun setSoloed(soloed: Boolean) = track { session.edit(SetSoloed(it, soloed)) }

    /**
     * A drum track's kit row (feature 014, spec FR-011): leaves the track for the sequencer to show. True when the
     * host should now show Pads; false for an audio track and while a count-in or a take runs (spec FR-013), when
     * nothing is left there.
     */
    fun leaveForPads(): Boolean {
        val id = view.value.trackId ?: return false
        val state = session.state.value
        if (state.recording.takeRunning || state.project?.findTrack(id)?.isDrum != true) return false
        pads.ask(PadsRequest.Track(id))
        return true
    }

    fun requestDelete() = view.update { it.copy(confirmDelete = true) }

    fun dismissDelete() = view.update { it.copy(confirmDelete = false) }

    /** Deletes the track; the state then reads [TrackSettingsUiState.closed] and the nested screen pops (spec FR-021). */
    fun confirmDelete() {
        // A take recording into this track prevents the deletion (feature 010, spec FR-018): the dialog just closes.
        val recording = session.state.value.recording
        if (recording.takeRunning && recording.armedTrack == view.value.trackId) {
            view.update { it.copy(confirmDelete = false) }
            return
        }
        view.update { it.copy(confirmDelete = false, nameDraft = null) }
        session.settingsDraft.value = null
        track { session.edit(DeleteTrack(it)) }
    }

    // --- Transport (the nested screen's bar) -----------------------------------------------------------------------

    fun playPause() = transport.playPause()

    fun skipToStart() = transport.skipToStart()

    fun record() = transport.record()

    fun stepBar(delta: Int) = transport.stepBar(delta)

    fun setMasterVolume(percent: Int) = transport.setMasterVolume(percent)

    fun toggleMetronome() = transport.toggleMetronome()

    // --- Mapping -----------------------------------------------------------------------------------------------------

    /**
     * The place the values on show are taken at (feature 015, research R24), as the rack takes it: the stopped playhead;
     * while the project plays, where the listener is when the form is mapped, ten times a second with the transport's
     * mirror, which serves a screen reader and a key's step, the sliders themselves drawing each frame's value from the
     * session's telemetry.
     */
    private fun placeOnShow(state: SessionState): Beats = when (val playback = state.playback) {
        is PlaybackState.Stopped -> playback.positionBeats
        is PlaybackState.Starting -> playback.positionBeats
        PlaybackState.Playing, PlaybackState.Pausing -> session.audiblePosition()
    }

    /**
     * The value a report of [target]'s slider is held against to know whether the hand moved it (feature 015,
     * contracts/document-and-session.md §5 rule 6): the one the slider shows now, in the setting's own unit, as
     * [mapState] composes it, which is the curve's at [placeOnShow] for a setting that follows one and else the stored
     * one. Null where a report is held against nothing and is always an edit: without a project, for a setting the
     * project does not have, and for a setting that is armed while the project plays, whose every report is a sample of
     * the pass (spec FR-032), also one of the value the slider showed before the hand came.
     */
    private fun heldAgainst(target: AutomationTarget): Float? {
        val state = session.state.value
        val project = state.project ?: return null
        if (state.isPlaying && automationStore.isArmed(target)) return null
        return AutomationUiMapper.shown(project, target, placeOnShow(state), state.passCurves)
    }

    private fun mapState(state: SessionState, view: TrackSettingsViewState, transport: TransportUiState, rack: RackUi?): TrackSettingsUiState {
        val project = state.project
        val track = view.trackId?.let { project?.findTrack(it) }
        val historyOpen = !state.recording.takeRunning
        val base = TrackSettingsUiState(
            trackId = view.trackId,
            transport = transport,
            canUndo = state.canUndo && historyOpen,
            canRedo = state.canRedo && historyOpen,
            showSection = view.showSection,
        )
        // The rack and the track shown change in two steps when another track opens: a rack of another track is never
        // paired with this track's fields, the track's empty rack (the state's default) stands in until its own arrives.
        val shown = if (rack != null && rack.target == base.rack?.target) base.copy(rack = rack) else base
        if (track == null || project == null) return shown.copy(closed = view.trackId != null && project != null)
        val automationView = automationStore.state(project, state.passCurves.keys)
        // The sliders compose the value on show, as Timeline's rows and the strips do (feature 015, spec FR-040;
        // contracts/automation-ui.md §10): the curve's at the place below while the setting follows one, the working
        // curve of a pass that writes it before the document's, and else the stored value.
        val place = placeOnShow(state)
        return shown.copy(
            name = track.name,
            label = track.label,
            colorIndex = track.colorIndex,
            gainDb = AutomationUiMapper.shown(project, AutomationTarget.TrackVolume(track.id), place, state.passCurves)?.let(GainDb::clamped) ?: track.gainDb,
            pan = AutomationUiMapper.shown(project, AutomationTarget.TrackPan(track.id), place, state.passCurves)?.let { Pan(it.roundToInt()) } ?: track.pan,
            muted = track.muted,
            soloed = track.soloed,
            nameDraft = view.nameDraft,
            confirmDelete = view.confirmDelete,
            kitName = track.drums?.let { PadsCopy.kitName(it.kit) },
            canOpenPads = historyOpen,
            volume = AutomationUiMapper.control(project, automationView, AutomationTarget.TrackVolume(track.id), state.passCurves),
            panAutomation = AutomationUiMapper.control(project, automationView, AutomationTarget.TrackPan(track.id), state.passCurves),
            playing = state.isPlaying,
            automationLocked = state.recording.takeRunning,
            showRequested = automationView.request != null,
        )
    }

    private inline fun track(action: (TrackId) -> Unit) {
        val id = view.value.trackId ?: return
        action(id)
    }
}
