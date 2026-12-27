package audio.tembra.ui.effects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget
import audio.tembra.ui.automation.AutomationCallbacks
import audio.tembra.ui.automation.AutomationController
import audio.tembra.ui.automation.AutomationMessage
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.session.SpectrumTelemetry
import audio.tembra.data.metronome.MetronomePreferences
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.SessionState
import audio.tembra.ui.transport.MetronomeSheetController
import audio.tembra.ui.transport.MetronomeSheetUi
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.transport.TransportUiState
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * The master effects screen's state holder (feature 013, contracts/effects-session.md "State holders"; spec FR-004,
 * FR-005): the master's rack through a [RackController] and the Timeline's transport bar through the
 * [NestedTransport] it shares with the track settings screen. Being shown or left changes neither the armed track, the
 * monitoring nor a running take, and never stops playback: the screen only mirrors the session.
 *
 * Since feature 015 (contracts/automation-ui.md §1, §10; spec FR-008, FR-039) the knobs of the master's rack and the
 * bar's master volume carry their automation as a track's do in its settings: the rack and the bar read the
 * application's one [AutomationViewStore], so what the Timeline armed is marked here, and an [AutomationController]
 * gives the controls' menus their commands and the screen in front the session's notices.
 *
 * `kotlin-concurrency-and-flow`: [uiState] is the one renderable state, shared eagerly so that its value is always
 * current. The launches are the two the parts own in this ViewModel's scope, each named: `pollPosition` while the
 * screen is visible ([screenVisible]) and `closeStepRun` after a key or wheel step. The automation controller's one
 * job, the wait that ends a run of a lane's steps, is never started here: the screen has no lane.
 */
@Inject
@ContributesIntoMap(AppScope::class)
@ViewModelKey
class MasterEffectsViewModel(
    private val session: ProjectSession,
    store: RackViewStore,
    preferences: MetronomePreferences,
    private val automationStore: AutomationViewStore,
) : ViewModel() {

    private val transport = NestedTransport(session, viewModelScope, automation = automationStore)

    /** The metronome settings sheet the transport bar's metronome button opens, the Timeline's own (shared controller). */
    val metronome = MetronomeSheetController(session, preferences, viewModelScope)
    val metronomeUi: StateFlow<MetronomeSheetUi?> = metronome.ui.stateIn(viewModelScope, SharingStarted.Eagerly, metronome.current)

    /** The store marks each knob of the master's rack with its curve and with "Record moves" (feature 015). */
    private val rack = RackController(session, store, viewModelScope, RackTarget.Master, automation = automationStore)

    /**
     * Automation's commands for the knobs of the master's rack and the bar's master volume (feature 015,
     * contracts/automation-ui.md §1, §9): what a control's own menu asks and the grips of an armed setting. The screen
     * has no timeline, so "Show automation" leaves its request with the store, and the screen steps back for the
     * Timeline to act on it ([MasterEffectsUiState.showRequested]).
     */
    private val automationController = AutomationController(session, automationStore, viewModelScope)

    /** The commands as the controls take them: one object for the ViewModel's life. */
    val automation: AutomationCallbacks get() = automationController.callbacks

    /** Draw-phase handle on the values the curves give their settings (feature 015, spec FR-040): a knob and the bar's slider read it once per frame. */
    val automationValues: AutomationTelemetry get() = session.automationValues

    /**
     * The session's notice about automation for this screen while it is in front (feature 015,
     * contracts/document-and-session.md §7): "Automation off: Threshold, Master" with "Turn on" after a hand on a knob
     * or on the bar's master volume (spec FR-041), "Recorded: Threshold, Master" with "Show" (spec FR-036),
     * "Automation cleared" with "Undo" (spec FR-044). The action of each is [automation]'s `onNoticeAction`. The
     * screen says it is showing one with [automationNoticeShown], and shows it only when that returns true.
     */
    val automationNotices: Flow<AutomationMessage> get() = automationController.notices

    /** The screen is about to show [notice]: true when it still waited, and is now taken down for every screen. */
    fun automationNoticeShown(notice: AutomationNotice): Boolean = automationController.noticeShown(notice)

    // The store's state rides along so that a request left in it maps the state again; the mapping reads the store itself.
    val uiState: StateFlow<MasterEffectsUiState> = combine(session.state, transport.state, rack.ui, automationStore.states) { state, transport, rack, _ ->
        mapState(state, transport, rack)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, mapState(session.state.value, transport.current, rack.current))

    /** Draw-phase handle on the transport: the bar's readout reads it once per frame. */
    val telemetry: TransportTelemetry get() = transport.telemetry

    /** Draw-phase handle on the effects' readings: a compressor card's meter and marker read it once per frame. */
    val effectTelemetry: EffectTelemetry get() = session.effectTelemetry

    /** Draw-phase handle on the bands of the sound entering a watched equaliser: its card's spectrum copies them once per frame. */
    val spectrumTelemetry: SpectrumTelemetry get() = session.spectrumTelemetry

    /** The rack's sixteen intents, built once. */
    val rackCallbacks: RackCallbacks get() = rack.callbacks

    /**
     * One-shot messages for the screen's snackbar, to its one collector (research R22): the removal of an effect with
     * its undo, a step undone or redone here that is not the master's rack's, and the overload notice, which the
     * screen answers with [overloadNoticeShown]. [messageText] gives each its words.
     */
    val messages: Flow<RackMessage> get() = rack.messages

    /** The screen showed [RackMessage.Overloaded]: no other screen shows it again for this project (spec FR-056). */
    fun overloadNoticeShown() = rack.overloadNoticeShown()

    /** What the snackbar of [message] reads, the tracks named as the open project names them: "Undone: Drive, Track 1". */
    fun messageText(message: RackMessage): String = EffectsCopy.message(message, session.state.value.project)

    /** The screen is shown or left: the position mirror runs while it is shown; leaving ends the rack's open undo step, never playback. */
    fun screenVisible(visible: Boolean) {
        transport.shown(visible)
        metronome.shown(visible)
        if (!visible) rack.hidden()
    }

    // --- The rack's host ---------------------------------------------------------------------------------------------

    /** The section's layout, told by the screen when it is first known and whenever it changes (spec FR-017). */
    fun rackLayout(layout: RackLayout) = rack.layout(layout)

    /** How far the screen was last scrolled, in pixels: where the screen opened again starts (spec FR-007). */
    val rackScroll: Int get() = rack.scroll

    /** The screen came to rest [offset] pixels down. */
    fun rackScrolled(offset: Int) = rack.scrolled(offset)

    /** A card came to show the playing sound (`EffectUi.showsPlayingSound`): it takes a reading slot, which its [EffectUi.watchSlot] then carries. */
    fun watchEffect(id: EffectId) = rack.watch(id)

    /** That card no longer shows it, or left composition: the slot is given back. */
    fun unwatchEffect(id: EffectId) = rack.unwatch(id)

    // --- Transport (the screen's bar) --------------------------------------------------------------------------------

    fun playPause() = transport.playPause()

    fun skipToStart() = transport.skipToStart()

    fun record() = transport.record()

    fun stepBar(delta: Int) = transport.stepBar(delta)

    fun setMasterVolume(percent: Int) = transport.setMasterVolume(percent)

    fun toggleMetronome() = transport.toggleMetronome()

    // --- Mapping -----------------------------------------------------------------------------------------------------

    private fun mapState(state: SessionState, transport: TransportUiState, rack: RackUi?): MasterEffectsUiState {
        // The controller always has the master for its target; the state's own default stands in for the type's null.
        val shown = rack ?: MasterEffectsUiState().rack
        return MasterEffectsUiState(
            rack = shown,
            transport = transport,
            canUndo = shown.canUndo,
            canRedo = shown.canRedo,
            automationLocked = state.recording.takeRunning,
            // Read through the store with the project, which drops a request for a setting the project no longer has.
            showRequested = state.project?.let { automationStore.state(it, state.passCurves.keys).request != null } ?: false,
        )
    }
}
