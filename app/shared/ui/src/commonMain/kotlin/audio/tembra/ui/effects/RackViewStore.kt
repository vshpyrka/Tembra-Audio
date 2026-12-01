package audio.tembra.ui.effects

import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.ProjectId
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The view state of every rack of the open project (feature 013, research R2; contracts/effects-session.md "State
 * holders"; spec FR-007): the open cards, the selected bands and the scroll offset per [RackTarget]. Application-scoped
 * so that the state outlives the inline row, which is disposed when it scrolls out of the track list, and the hand-off
 * between the settings screen and the inline form at 840 dp (spec FR-006). Kept for one project at a time and never
 * saved: asking for another project's rack clears everything.
 *
 * Main thread only: [state] and [update] are called from ViewModels and their rack controllers. The store launches
 * nothing and knows nothing of the session; whoever reads it says which project is open.
 */
@Inject
@SingleIn(AppScope::class)
class RackViewStore {

    /** The project whose racks [states] describes; null until a rack is first asked for. */
    var projectId: ProjectId? = null
        private set

    private val _states = MutableStateFlow<PersistentMap<RackTarget, RackViewState>>(persistentMapOf())

    /**
     * The state of each rack of the open project that has been changed; a rack without an entry is at
     * `RackViewState()`. A `StateFlow`: `value` is always current, a new collector gets it at once, any number may
     * collect, and equal maps in a row are one emission.
     */
    val states: StateFlow<PersistentMap<RackTarget, RackViewState>> = _states.asStateFlow()

    /**
     * The view state of [target]'s rack in the open project [projectId]. When [projectId] is not the project the store
     * holds, another project has opened: every state is cleared first and the store holds that project from then on.
     */
    fun state(projectId: ProjectId, target: RackTarget): RackViewState {
        if (projectId != this.projectId) {
            this.projectId = projectId
            _states.value = persistentMapOf()
        }
        return _states.value[target] ?: RackViewState()
    }

    /**
     * Replaces the state of [target]'s rack in the open project with [transform] of it. [transform] must be pure: a
     * transition of [RackViewState] or a `copy`. A result equal to the state it was given changes nothing.
     */
    fun update(target: RackTarget, transform: (RackViewState) -> RackViewState) {
        _states.update { states ->
            val current = states[target] ?: RackViewState()
            val next = transform(current)
            if (next == current) states else states.putting(target, next)
        }
    }
}
