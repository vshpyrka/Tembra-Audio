package audio.tembra.core.project

/**
 * What a step did to one setting's curve (feature 015, data-model.md §1.9), as `ProjectChange.between` names it:
 * [Points] for a curve where none was or other points (a recorded pass too), [Switched] when only the switch
 * differs, [Cleared] for no curve where one was. Undo and redo word every kind alike (spec FR-030); the kind tells a
 * screen what to redraw.
 */
sealed interface AutomationChange {
    data object Points : AutomationChange

    /** The curve's switch, now [on]. */
    data class Switched(val on: Boolean) : AutomationChange

    data object Cleared : AutomationChange
}
