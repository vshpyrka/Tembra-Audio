package audio.tembra.ui.effects

import audio.tembra.core.project.Percent
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.SetMasterVolume
import audio.tembra.core.project.lengthSeconds
import audio.tembra.core.project.tempoMap
import audio.tembra.core.recording.RecordingState
import audio.tembra.engine.TransportSnapshot
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.SessionState
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.transport.RecordButtonState
import audio.tembra.ui.transport.TransportUiState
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
) {

    /** The 10 Hz mirror of the audible position while the project plays. */
    private val positionSeconds = MutableStateFlow(0.0)
    private val snapshot = TransportSnapshot()
    private var pollJob: Job? = null

    /** Draw-phase handle: the session reads the engine at most once per frame. */
    val telemetry: TransportTelemetry get() = session.transportTelemetry

    /** What the bar renders, following the session and the position mirror. Cold: each collector gets the bar as it is now, then every change. */
    val state: Flow<TransportUiState> = combine(session.state, positionSeconds, ::map)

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

    fun setMasterVolume(percent: Int) {
        session.edit(SetMasterVolume(Percent.clamped(percent)))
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
            masterVolume = project?.masterVolume?.value ?: TransportUiState().masterVolume,
            metronomeOn = state.metronomeOn,
            hasProject = project != null,
            record = record ?: when (state.recording.phase) {
                is RecordingState.PreRoll -> RecordButtonState.CountIn
                is RecordingState.Recording, is RecordingState.Finalising -> RecordButtonState.Recording
                RecordingState.Disarmed, is RecordingState.Arming, is RecordingState.Armed -> RecordButtonState.Idle
            },
            countInBeatsLeft = (state.recording.phase as? RecordingState.PreRoll)?.beatsLeft ?: -1,
            seekEnabled = !state.recording.takeRunning,
        )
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
