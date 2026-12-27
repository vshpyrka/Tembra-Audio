package audio.tembra.ui.mixer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Percent
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetMasterVolume
import audio.tembra.core.project.SetMuted
import audio.tembra.core.project.SetPan
import audio.tembra.core.project.SetSoloed
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.findTrack
import audio.tembra.ui.automation.AutomationCallbacks
import audio.tembra.ui.automation.AutomationController
import audio.tembra.ui.automation.AutomationMessage
import audio.tembra.ui.automation.AutomationUiMapper
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.platform.WindowCapabilities
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.session.MixTelemetry
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.SessionState
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * The mixer window's ViewModel (feature 012, spec FR-021a, research R10): a window is a destination of its own over the
 * same [ProjectSession] the timeline edits, so its strips follow the session's project and every edit it makes is the
 * timeline's edit (one undo history, one coalesced run per gesture until [gestureSettled], spec FR-005). It holds one
 * of the session's metering counts while it lives (spec FR-013). The state ends with the project: [MixerWindowUiState.open]
 * false closes the window.
 *
 * A fader or a pan knob whose setting follows a curve shows the curve's value at the place the listener is (feature
 * 015, spec FR-039), and the strips' marks come from the application's one automation store, so this window marks
 * what Timeline armed (research R22).
 */
@Inject
@ContributesIntoMap(AppScope::class)
@ViewModelKey
class MixerWindowViewModel(
    private val session: ProjectSession,
    private val windowCapabilities: WindowCapabilities,
    private val automationStore: AutomationViewStore,
) : ViewModel() {

    /**
     * One beat of this flow maps the strips again: once whenever playback starts or stops, and every [POLL_MILLIS]
     * while the project plays, which is when a value that follows a curve moves and nothing else tells the window so
     * (feature 015, spec FR-039; contracts/automation-ui.md §10). The faders' handles are drawn from the telemetry at
     * every frame; this is the rate of what is composed: the pan knobs, the words a screen reader is given and the
     * value a key steps from. `kotlin-concurrency-and-flow`: a cold flow inside the state's own pipeline, so it runs
     * while [uiState] is shared, and the loop of one playing is cancelled by the stop that follows it; nothing is
     * launched for it.
     */
    private val whilePlaying: Flow<Unit> = channelFlow {
        session.state.map { it.isPlaying }.distinctUntilChanged().collectLatest { playing ->
            send(Unit)
            while (playing) {
                delay(POLL_MILLIS)
                send(Unit)
            }
        }
    }

    // The store's state rides along so that a setting armed elsewhere maps the strips again; the mapping reads the store itself.
    val uiState: StateFlow<MixerWindowUiState> = combine(session.state, automationStore.states, whilePlaying) { state, _, _ -> mapState(state) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, mapState(session.state.value))

    val mixTelemetry: MixTelemetry get() = session.mixTelemetry

    /** The values of the settings that follow a curve, read where a strip's fader is drawn (feature 015, spec FR-040). */
    val automationValues: AutomationTelemetry get() = session.automationValues

    /**
     * Automation's commands for the strips' controls (feature 015, contracts/automation-ui.md §1, §9): what a fader's or
     * a knob's own menu asks and the grips of an armed setting. The window has no timeline, so "Show automation" leaves
     * its request with the store for the Timeline in the main window, and this window stays as it is. The scope is the
     * controller's for the wait that closes a run of a lane's steps; the window has no lane and so starts none.
     */
    private val automationController = AutomationController(session, automationStore, viewModelScope)

    /** The commands as the strips take them: one object for the ViewModel's life. */
    val automation: AutomationCallbacks get() = automationController.callbacks

    /**
     * The session's notice about automation for this window (feature 015, contracts/document-and-session.md §7):
     * "Recorded: Volume, Track 1" with "Show", whose request the Timeline in the main window answers; "Automation off:
     * Volume, Track 1" with "Turn on" after a hand on a strip's control (spec FR-041); "Automation cleared" with "Undo"
     * (spec FR-044). The action of each is [automation]'s `onNoticeAction`. The window says it is showing one with
     * [automationNoticeShown] and shows it only when that returns true, so the two windows do not both show it.
     */
    val automationNotices: Flow<AutomationMessage> get() = automationController.notices

    /** The window is about to show [notice]: true when it still waited, and is now taken down for every screen. */
    fun automationNoticeShown(notice: AutomationNotice): Boolean = automationController.noticeShown(notice)

    val inputTelemetry: InputTelemetry get() = session.inputTelemetry

    init {
        session.setMetering(true)
    }

    /**
     * A strip's fader. The gain the fader shows already is no edit (feature 015, spec FR-041;
     * contracts/document-and-session.md §5 rule 6): a touch that changes nothing is no step of the history and switches
     * no automation off. Any other gain is one, down to the fader's smallest step, and the session hands the volume over.
     */
    fun setGain(id: TrackId, gainDb: GainDb) {
        val shown = heldAgainst(AutomationTarget.TrackVolume(id))
        if (shown != null && GainDb.clamped(shown).value == gainDb.value) return
        session.edit(SetGain(id, gainDb))
    }

    /** A strip's pan knob: as [setGain], held against the whole percent the knob shows. */
    fun setPan(id: TrackId, pan: Pan) {
        val shown = heldAgainst(AutomationTarget.TrackPan(id))
        if (shown != null && shown.roundToInt() == pan.percent) return
        session.edit(SetPan(id, pan))
    }

    fun toggleMute(id: TrackId) {
        val track = session.state.value.project?.findTrack(id) ?: return
        session.edit(SetMuted(id, !track.muted))
    }

    fun toggleSolo(id: TrackId) {
        val track = session.state.value.project?.findTrack(id) ?: return
        session.edit(SetSoloed(id, !track.soloed))
    }

    /**
     * The master's fader: as [setGain], held against the whole percent the fader shows, which is the curve's where the
     * listener is while the master volume follows one (feature 015, spec FR-006, FR-041).
     */
    fun setMasterVolume(percent: Int) {
        val asked = Percent.clamped(percent)
        val shown = heldAgainst(AutomationTarget.MasterVolume)
        if (shown != null && shown.roundToInt() == asked.value) return
        session.edit(SetMasterVolume(asked))
    }

    /** A fader, knob or master drag released: the coalesced run closes, the next change starts a new undo step (spec FR-005). */
    fun gestureSettled() = session.closeEditGroup()

    fun resetTrackClip(id: TrackId) = session.resetTrackClip(id)

    fun resetMasterClip() = session.resetMasterClip()

    /**
     * The master strip's "FX" in this window (feature 013, spec FR-059): the window has no navigation of its own, so the
     * platform brings the main window to the front on the master effects screen.
     */
    fun openMasterEffects() = windowCapabilities.openMasterEffects()

    override fun onCleared() {
        session.setMetering(false)
    }

    /**
     * The value a report of [target]'s control is held against to know whether the hand moved it (feature 015,
     * contracts/document-and-session.md §5 rule 6): the one the control shows now, in the setting's own unit, as
     * [mapState] gives it to the strips and the master, which is the curve's where the listener is for a setting that
     * follows one and else the stored one. Null where a report is held against nothing and is always an edit: without a
     * project, for a setting the project does not have, and for a setting that is armed while the project plays, whose
     * every report is a sample of the pass (spec FR-032), also one of the value the strip showed before the hand came.
     */
    private fun heldAgainst(target: AutomationTarget): Float? {
        val state = session.state.value
        val project = state.project ?: return null
        if (state.isPlaying && automationStore.isArmed(target)) return null
        return AutomationUiMapper.shown(project, target, session.audiblePosition(), state.passCurves)
    }

    private fun mapState(state: SessionState): MixerWindowUiState {
        val project = state.project ?: return MixerWindowUiState()
        // Asked once for the strips and the master: the store's view of the project, and where the listener is.
        val view = automationStore.state(project, state.passCurves.keys)
        val position = session.audiblePosition()
        return MixerWindowUiState(
            open = true,
            strips = StripUi.forProject(project, state.recording.armedTrack, view, position, state.passCurves),
            master = MasterUi.of(project, view, position, state.passCurves),
            canReorder = !state.recording.takeRunning,
            playing = state.isPlaying,
        )
    }

    companion object {
        /** How often the strips' composed values follow their curves while the project plays: Timeline's rate. */
        const val POLL_MILLIS = 100L
    }
}
