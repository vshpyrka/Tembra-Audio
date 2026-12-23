package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectId
import audio.tembra.ui.session.ArmedSettings
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/**
 * The open project's automation as the screens remember it beside the document (feature 015, data-model.md §4.1;
 * contracts/automation-ui.md §1; spec FR-054, FR-062): which rows have their lane open and on which setting, the
 * selected points, the keys' point, what is armed, and a request to show a curve. Application-scoped, so that a lane
 * outlives the row that shows it, a rotation, a fold, a resize and the screens above Timeline. Kept for one project at
 * a time and never saved: nothing of it is written to the project's view state or to the preferences, and a project
 * that is opened starts empty.
 *
 * Main thread only: [state] and [update] are called from ViewModels and their automation controllers. The store
 * launches nothing and knows nothing of the session; whoever reads it says which project is open. What is armed is
 * also read by the session's recorder, through [ArmedSettings], which ends it where a pass or a count-in does.
 */
@Inject
@SingleIn(AppScope::class)
class AutomationViewStore : ArmedSettings {
    /** The project [states] describes; null until the state is first asked for. */
    var projectId: ProjectId? = null
        private set

    private val _states = MutableStateFlow(AutomationViewState())

    /**
     * The view state as it was last written. A `StateFlow`: `value` is always current, a new collector gets it at
     * once, any number may collect, and equal states in a row are one emission. A reader that has the project asks
     * [state] instead, which is what empties the store for another project and drops what the project no longer has.
     */
    val states: StateFlow<AutomationViewState> = _states.asStateFlow()

    /**
     * The view state for the open [project]. When [project] is not the one the store holds, another project has
     * opened: the store starts empty and holds that project from then on. What [project] no longer has (the lane of a
     * removed track, a selection whose points are gone, an armed setting of a removed effect) is dropped from the
     * store here, so a track that comes back by an undo comes back with its lane closed.
     */
    fun state(project: Project): AutomationViewState {
        if (project.id != projectId) {
            projectId = project.id
            _states.value = AutomationViewState()
        }
        // `reconciled` gives the state itself back when the project still has all of it, so nothing is emitted then.
        return _states.updateAndGet { it.reconciled(project) }
    }

    /**
     * Replaces the open project's view state with [transform] of it. [transform] must be pure: a transition of
     * [AutomationViewState] or a `copy`. A result equal to the state it was given changes nothing.
     */
    fun update(transform: (AutomationViewState) -> AutomationViewState) = _states.update(transform)

    // --- What the session's recorder asks (contracts/document-and-session.md §6) ---------------------------------------

    override fun isArmed(target: AutomationTarget): Boolean = target in _states.value.armed

    override fun disarm(targets: Collection<AutomationTarget>) = update { it.disarmed(targets) }

    override fun disarmAll() = update { it.disarmed(it.armed) }
}
