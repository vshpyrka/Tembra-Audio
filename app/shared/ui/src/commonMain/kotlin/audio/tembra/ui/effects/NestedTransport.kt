package audio.tembra.ui.effects

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.Percent
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.Project
import audio.tembra.core.project.SetMasterVolume
import audio.tembra.core.project.lengthSeconds
import audio.tembra.core.project.tempoMap
import audio.tembra.core.recording.RecordingState
import audio.tembra.engine.TransportSnapshot
import audio.tembra.ui.automation.AutomationUiMapper
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.SessionState
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.transport.RecordButtonState
import audio.tembra.ui.transport.TransportUiState
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The transport bar of a screen nested above the Timeline (feature 013, contracts/effects-session.md "State holders";
 * spec FR-005): the [TransportUiState] mapping and the transport intents the track settings' ViewModel had, taken out
 * unchanged so that the track settings screen and the master effects screen share them. A plain class built by a
 * ViewModel with that ViewModel's [scope]; it mirrors the session like the Timeline's bar and changes neither the
 * armed track, the monitoring nor a running take by being shown or left.
 *
 * Given the application's [automation] store (feature 015, spec FR-008, FR-039 to FR-041; contracts/automation-ui.md
 * §10), the bar's master volume is the volume's control as the mixer's master fader is: its state carries what the
 * slider needs for its mark and its menu, the volume on show is the curve's at the session's place while the volume
 * follows one, and a report of the volume on show is no edit. Without the store the bar is what it was before.
 *
 * `kotlin-concurrency-and-flow`: [state] is cold and collected by the ViewModel's own state; [current] is the same
 * value read now. The one launch is `pollPosition`, the 10 Hz mirror of the audible position for the readout's
 * semantics, started and stopped by [shown] and owned by [scope]; nothing is launched by the constructor.
 */
class NestedTransport(
    private val session: ProjectSession,
    private val scope: CoroutineScope,
    /**
     * The Record control's state whatever the recording does, or null to follow it (feature 014, spec FR-003): Pads
     * passes [RecordButtonState.Hidden], for its bar has no Record; the screens above the Timeline keep the mirror.
     */
    private val record: RecordButtonState? = null,
    /**
     * The application's automation view state, which says whether the master volume is armed (feature 015): the screens
     * above the Timeline pass it, and their bar offers the master volume's automation. Null on a bar that offers none
     * (Pads), whose master volume is the stored one and whose every report is an edit, as before.
     */
    private val automation: AutomationViewStore? = null,
) {

    /** The 10 Hz mirror of the audible position while the project plays. */
    private val positionSeconds = MutableStateFlow(0.0)
    private val snapshot = TransportSnapshot()
    private var pollJob: Job? = null

    /** Draw-phase handle: the session reads the engine at most once per frame. */
    val telemetry: TransportTelemetry get() = session.transportTelemetry

    /**
     * What the bar renders, following the session and the position mirror. Cold: each collector gets the bar as it is
     * now, then every change. With the store its state rides along, so that a volume armed on another screen maps the
     * bar again; the mapping reads the store itself.
     */
    val state: Flow<TransportUiState> = if (automation != null) {
        combine(session.state, positionSeconds, automation.states) { state, seconds, _ -> map(state, seconds) }
    } else {
        combine(session.state, positionSeconds, ::map)
    }

    /** [state] now: the first value of a ViewModel's state. */
    val current: TransportUiState get() = map(session.state.value, positionSeconds.value)

    /** The screen is shown ([visible]) or left: the position mirror runs only while it is shown. Leaving never stops playback. */
    fun shown(visible: Boolean) {
        if (visible) {
            if (pollJob == null) pollJob = scope.launch(CoroutineName("pollPosition")) { pollPosition() }
        } else {
            pollJob?.cancel()
            pollJob = null
        }
    }

    // --- Intents -----------------------------------------------------------------------------------------------------

    fun playPause() = if (session.isPlaying) session.pause() else session.play()

    fun skipToStart() = session.skipToStart()

    fun record() = session.record()

    fun stepBar(delta: Int) = session.stepBar(delta)

    /**
     * The bar's slider. The percent the slider shows already is no edit (feature 015, spec FR-041;
     * contracts/document-and-session.md §5 rule 6): a touch that changes nothing is no step of the history and switches
     * no automation off. Any other percent is one, down to the slider's smallest step, and the session hands the master
     * volume over.
     */
    fun setMasterVolume(percent: Int) {
        val asked = Percent.clamped(percent)
        val shown = heldAgainst()
        if (shown != null && shown.roundToInt() == asked.value) return
        session.edit(SetMasterVolume(asked))
    }

    fun toggleMetronome() = session.setMetronome(!session.state.value.metronomeOn)

    // --- Mapping -----------------------------------------------------------------------------------------------------

    private fun map(state: SessionState, mirroredSeconds: Double): TransportUiState {
        val project = state.project
        val playing = state.isPlaying
        val positionSeconds = when (val playback = state.playback) {
            is PlaybackState.Stopped -> project?.tempoMap?.beatsToSeconds(playback.positionBeats) ?: 0.0
            is PlaybackState.Starting -> project?.tempoMap?.beatsToSeconds(playback.positionBeats) ?: 0.0
            PlaybackState.Playing, PlaybackState.Pausing -> mirroredSeconds
        }
        return TransportUiState(
            playback = state.playback,
            positionSeconds = if (playing) mirroredSeconds else positionSeconds,
            lengthSeconds = project?.lengthSeconds ?: 0.0,
            masterVolume = if (project != null) volumeOnShow(project, state) else TransportUiState().masterVolume,
            metronomeOn = state.metronomeOn,
            hasProject = project != null,
            record = record ?: when (state.recording.phase) {
                is RecordingState.PreRoll -> RecordButtonState.CountIn
                is RecordingState.Recording, is RecordingState.Finalising -> RecordButtonState.Recording
                RecordingState.Disarmed, is RecordingState.Arming, is RecordingState.Armed -> RecordButtonState.Idle
            },
            countInBeatsLeft = (state.recording.phase as? RecordingState.PreRoll)?.beatsLeft ?: -1,
            seekEnabled = !state.recording.takeRunning,
            master = if (project != null && automation != null) {
                AutomationUiMapper.control(project, automation.state(project, state.passCurves.keys), AutomationTarget.MasterVolume, state.passCurves)
            } else {
                null
            },
        )
    }

    /**
     * The master volume the slider shows, in whole percent: the stored one, and on a bar that offers the volume's
     * automation the curve's at [placeOnShow] while the volume follows one (feature 015, spec FR-040), as the mixer's
     * master fader shows it.
     */
    private fun volumeOnShow(project: Project, state: SessionState): Int {
        if (automation == null) return project.masterVolume.value
        return AutomationUiMapper.masterPercent(project, placeOnShow(state), state.passCurves)
    }

    /**
     * The place the volume on show is taken at (feature 015, research R24), as the track's settings take theirs: the
     * stopped playhead; while the project plays, where the listener is when the bar is mapped, ten times a second with
     * the position mirror, which serves a screen reader and a key's step, the slider itself drawing each frame's value
     * from the session's telemetry.
     */
    private fun placeOnShow(state: SessionState): Beats = when (val playback = state.playback) {
        is PlaybackState.Stopped -> playback.positionBeats
        is PlaybackState.Starting -> playback.positionBeats
        PlaybackState.Playing, PlaybackState.Pausing -> session.audiblePosition()
    }

    /**
     * The value a report of the slider is held against to know whether the hand moved it (feature 015,
     * contracts/document-and-session.md §5 rule 6): the one the slider shows now, in percent, as [map] composes it. Null
     * where a report is held against nothing and is always an edit: on a bar that offers no automation, without a
     * project, and while the master volume is armed and the project plays, when every report is a sample of the pass
     * (spec FR-032), also one of the volume the slider showed before the hand came.
     */
    private fun heldAgainst(): Float? {
        val store = automation ?: return null
        val state = session.state.value
        val project = state.project ?: return null
        if (state.isPlaying && store.isArmed(AutomationTarget.MasterVolume)) return null
        return AutomationUiMapper.shown(project, AutomationTarget.MasterVolume, placeOnShow(state), state.passCurves)
    }

    private suspend fun pollPosition() {
        while (true) {
            if (session.isPlaying) {
                session.readTransport(snapshot)
                positionSeconds.value = snapshot.audiblePositionSeconds
            }
            delay(POLL_MILLIS)
        }
    }

    private companion object {
        const val POLL_MILLIS = 100L
    }
}
