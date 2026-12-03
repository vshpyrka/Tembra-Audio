package audio.tembra.ui.effects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.session.SpectrumTelemetry
import audio.tembra.data.metronome.MetronomePreferences
import audio.tembra.ui.session.ProjectSession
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
 * `kotlin-concurrency-and-flow`: [uiState] is the one renderable state, shared eagerly so that its value is always
 * current. The launches are the two the parts own in this ViewModel's scope, each named: `pollPosition` while the
 * screen is visible ([screenVisible]) and `closeStepRun` after a key or wheel step.
 */
@Inject
@ContributesIntoMap(AppScope::class)
@ViewModelKey
class MasterEffectsViewModel(private val session: ProjectSession, store: RackViewStore, preferences: MetronomePreferences) : ViewModel() {

    private val transport = NestedTransport(session, viewModelScope)

    /** The metronome settings sheet the transport bar's metronome button opens, the Timeline's own (shared controller). */
    val metronome = MetronomeSheetController(session, preferences, viewModelScope)
    val metronomeUi: StateFlow<MetronomeSheetUi?> = metronome.ui.stateIn(viewModelScope, SharingStarted.Eagerly, metronome.current)
    private val rack = RackController(session, store, viewModelScope, RackTarget.Master)

    val uiState: StateFlow<MasterEffectsUiState> = combine(transport.state, rack.ui, ::mapState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, mapState(transport.current, rack.current))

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

    private fun mapState(transport: TransportUiState, rack: RackUi?): MasterEffectsUiState {
        // The controller always has the master for its target; the state's own default stands in for the type's null.
        val shown = rack ?: MasterEffectsUiState().rack
        return MasterEffectsUiState(rack = shown, transport = transport, canUndo = shown.canUndo, canRedo = shown.canRedo)
    }
}
