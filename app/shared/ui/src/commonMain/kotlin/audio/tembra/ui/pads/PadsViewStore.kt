package audio.tembra.ui.pads

import audio.tembra.core.drums.PadsRequest
import audio.tembra.core.drums.PatternOnShow
import audio.tembra.core.project.ProjectId
import audio.tembra.data.projects.PadsViewState
import audio.tembra.ui.timeline.Selection
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The drum sequencer's view state between visits (feature 014, data-model §4.2, §7; spec FR-005, FR-061).
 * Application-scoped, because Pads' own ViewModel lives only while Pads is on show: the open project's saved
 * conveniences ([state]: the selected sound, the bar on show, Loop, Follow and the name of the pattern last on show),
 * that pattern with its track and its start ([lastShown], which is how the left half of a split is found again), and
 * two hand-overs between the two screens that carry the transport bar, each taken once by the other side and never
 * saved: what Timeline asks Pads to show ([request]) and what Pads leaves selected for Timeline ([timelineSelection]).
 *
 * Main thread only. The store launches nothing and knows nothing of the session, as the racks' store does: whoever
 * reads it says which project is open ([open]) and writes [state] to the project's `view.json` when it changed.
 * A hand-over is not cleared when another project opens; its taker holds it against the project it has, where a clip
 * or a track that is not there is simply no request and no selection.
 */
@Inject
@SingleIn(AppScope::class)
class PadsViewStore {
    /** The project [state] belongs to; null until a project was first seen. */
    var projectId: ProjectId? = null
        private set

    private val _state = MutableStateFlow(PadsViewState())

    /** The open project's saved conveniences. A `StateFlow`: always current, replayed to a new collector, equal values one emission. */
    val state: StateFlow<PadsViewState> = _state.asStateFlow()

    /** The pattern on show last in the open project; null until one was shown since the project opened. */
    var lastShown: PatternOnShow.Shown? = null
        private set

    /** What Timeline asked Pads to show and Pads has not taken yet. */
    var request: PadsRequest? = null
        private set

    /** What Pads left for Timeline to select and Timeline has not taken yet. */
    var timelineSelection: Selection? = null
        private set

    /**
     * The project [projectId] is the open one, and [saved] is what its `view.json` holds for Pads. When the store holds
     * another project, [saved] takes the place of its state and no pattern counts as shown last; the same project seen
     * again changes nothing, so what the user changed since stays.
     */
    fun open(projectId: ProjectId, saved: PadsViewState) {
        if (projectId == this.projectId) return
        this.projectId = projectId
        lastShown = null
        _state.value = saved
    }

    /** Replaces the state with [transform] of it; [transform] must be pure. A result equal to what it was given changes nothing. */
    fun update(transform: (PadsViewState) -> PadsViewState) = _state.update(transform)

    /** [shown] is on show: remembered, and named in the saved state; another pattern than the one named there starts at its first bar. */
    fun shown(shown: PatternOnShow.Shown) {
        lastShown = shown
        update { if (it.pattern == shown.clip) it else it.copy(pattern = shown.clip, bar = 0) }
    }

    /** Timeline asks for [request]; a later request replaces one not taken yet. */
    fun ask(request: PadsRequest) {
        this.request = request
    }

    /** Pads takes the request, once. */
    fun takeRequest(): PadsRequest? = request.also { request = null }

    /** Pads leaves [selection] for Timeline: the track or the clip it just added. */
    fun leaveForTimeline(selection: Selection) {
        timelineSelection = selection
    }

    /** Timeline takes the selection, once. */
    fun takeTimelineSelection(): Selection? = timelineSelection.also { timelineSelection = null }
}
