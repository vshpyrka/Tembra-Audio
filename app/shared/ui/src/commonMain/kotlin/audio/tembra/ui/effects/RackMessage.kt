package audio.tembra.ui.effects

import audio.tembra.core.project.ProjectChange

/**
 * One-shot messages a rack's owner hands to the screen in front, which shows each in its snackbar (feature 013,
 * data-model.md §4; spec FR-012, FR-015, FR-056). The wording is `EffectsCopy`'s.
 */
sealed interface RackMessage {
    /** "<Effect> removed" with the "Undo" action: [name] is the removed effect's, [undo] takes the removal back (spec FR-012). */
    data class Removed(val name: String, val undo: () -> Unit) : RackMessage

    /** "Undone: <step>" for a step that is not on show; [change] is what undoing it changed (spec FR-015). */
    data class Undone(val change: ProjectChange) : RackMessage

    /** "Redone: <step>" for a step that is not on show; [change] is what redoing it changed (spec FR-015). */
    data class Redone(val change: ProjectChange) : RackMessage

    /** The device cannot keep up with the effects: the notice shown once per opened project (spec FR-056). */
    data object Overloaded : RackMessage
}
