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
 * The store holds the rule of one lane at a time (spec FR-005): the Timeline says through [takeOneLane] whether its
 * window is one that takes a single lane, and while it is, no write and no read leaves more than the lane opened
 * last. The window's size is the screen's to know; that it bounds what is open is the store's, so that every screen's
 * commands keep to it.
 *
 * Main thread only: [state], [update] and [takeOneLane] are called from ViewModels and their automation controllers.
 * The store launches nothing and knows nothing of the session; whoever reads it says which project is open. What is
 * armed is also read by the session's recorder, through [ArmedSettings], which ends it where a pass or a count-in does.
 */
@Inject
@SingleIn(AppScope::class)
class AutomationViewStore : ArmedSettings {
    /** The project [states] describes; null until the state is first asked for. */
    var projectId: ProjectId? = null
        private set

    /** True while the window takes one lane at a time; kept across projects, since it is the window's and not a project's. */
    private var oneLane = false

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
     * store here, so a track that comes back by an undo comes back with its lane closed. So is the setting a row's
     * lane showed once it names nothing (its effect left the rack): the lane is on the row's volume from this read on
     * (spec FR-012), and an undo that brings the effect back with its curves leaves it there, for the setting to be
     * chosen again. Where the window takes one lane at a time, at most the lane opened last is left ([takeOneLane]).
     *
     * [written] is what the pass that is being recorded has written so far, from a reader that follows the session's
     * state: a selection and a keys' point of such a setting are dropped too (`AutomationViewState.reconciled`).
     */
    fun state(project: Project, written: Set<AutomationTarget> = emptySet()): AutomationViewState {
        if (project.id != projectId) {
            projectId = project.id
            _states.value = AutomationViewState()
        }
        // `reconciled` and `held` give the state itself back when nothing of it goes, so nothing is emitted then.
        return _states.updateAndGet { held(it.reconciled(project, written)) }
    }

    /**
     * Replaces the open project's view state with [transform] of it. [transform] must be pure: a transition of
     * [AutomationViewState] or a `copy`. A result equal to the state it was given changes nothing. Where the window
     * takes one lane at a time, a write that leaves several open keeps the one opened last ([takeOneLane]): opening a
     * lane closes the others.
     */
    fun update(transform: (AutomationViewState) -> AutomationViewState) = _states.update { held(transform(it)) }

    /**
     * Whether the window takes one lane at a time (spec FR-005): it is narrower than 600 dp or shorter than 480 dp.
     * When it becomes true the lane opened last stays and the others close, each with its selection and the keys'
     * point; from then on every [update] and every [state] holds that. When it becomes false nothing opens again.
     * Called by the Timeline whenever its window is measured; a call that says what the store knows changes nothing.
     */
    fun takeOneLane(only: Boolean) {
        oneLane = only
        if (only) _states.update { it.onlyLastLane() }
    }

    /** [view] as the window lets it stand: with the lane opened last alone where the window takes one at a time. */
    private fun held(view: AutomationViewState): AutomationViewState = if (oneLane) view.onlyLastLane() else view

    // --- What the session's recorder asks (contracts/document-and-session.md §6) ---------------------------------------

    override fun isArmed(target: AutomationTarget): Boolean = target in _states.value.armed

    override fun disarm(targets: Collection<AutomationTarget>) = update { it.disarmed(targets) }

    override fun disarmAll() = update { it.disarmed(it.armed) }
}
