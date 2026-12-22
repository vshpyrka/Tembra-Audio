package audio.tembra.ui.tracksettings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import audio.tembra.core.drums.PadsRequest
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.isDrum
import audio.tembra.core.project.ProjectNames
import audio.tembra.core.project.RenameTrack
import audio.tembra.core.project.Pan
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetPan
import audio.tembra.core.project.SetLabel
import audio.tembra.core.project.SetMuted
import audio.tembra.core.project.SetSoloed
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.findTrack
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
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.session.SpectrumTelemetry
import audio.tembra.data.metronome.MetronomePreferences
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.transport.MetronomeSheetController
import audio.tembra.ui.transport.MetronomeSheetUi
import audio.tembra.ui.session.SessionState
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.transport.TransportUiState
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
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
) : ViewModel() {

    private val view = MutableStateFlow(TrackSettingsViewState())
    private val transport = NestedTransport(session, viewModelScope)

    /** The metronome settings sheet the transport bar's metronome button opens, the Timeline's own (shared controller). */
    val metronome = MetronomeSheetController(session, preferences, viewModelScope)
    val metronomeUi: StateFlow<MetronomeSheetUi?> = metronome.ui.stateIn(viewModelScope, SharingStarted.Eagerly, metronome.current)

    /** The track's rack (feature 013): pointed at the track by [open], its cards' state in the store that outlives this ViewModel. */
    private val rack = RackController(session, store, viewModelScope)

    val uiState: StateFlow<TrackSettingsUiState> = combine(session.state, view, transport.state, rack.ui, ::mapState)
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

    fun setGain(gainDb: GainDb) = track { session.edit(SetGain(it, gainDb)) }

    /** Feature 012 (spec FR-007): the pan slider's steps coalesce into one undo step until [panSettled]. */
    fun setPan(pan: Pan) = track { session.edit(SetPan(it, pan)) }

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
        if (track == null) return shown.copy(closed = view.trackId != null && project != null)
        return shown.copy(
            name = track.name,
            label = track.label,
            colorIndex = track.colorIndex,
            gainDb = track.gainDb,
            pan = track.pan,
            muted = track.muted,
            soloed = track.soloed,
            nameDraft = view.nameDraft,
            confirmDelete = view.confirmDelete,
            kitName = track.drums?.let { PadsCopy.kitName(it.kit) },
            canOpenPads = historyOpen,
        )
    }

    private inline fun track(action: (TrackId) -> Unit) {
        val id = view.value.trackId ?: return
        action(id)
    }
}
