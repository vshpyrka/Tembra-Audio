package audio.tembra.ui.effects

import audio.tembra.core.project.ProjectChange
import kotlinx.coroutines.awaitCancellation

/**
 * One-shot messages a rack's owner hands to the screen in front, which shows each in its snackbar (feature 013,
 * data-model.md §4; spec FR-012, FR-015, FR-056). The wording is `EffectsCopy`'s.
 */
sealed interface RackMessage {
    /**
     * "<Effect> removed" with the "Undo" action (spec FR-012): [name] is the removed effect's and [undo] takes the
     * removal back, that step and no other. The offer stands while the removal is the latest step of the project's
     * history: [passed] returns as soon as an edit, an undo or a redo, from any screen, makes another step the latest,
     * and never before, so whoever shows the message takes it down then (the screen's own Undo serves from there);
     * [undo] used after that does nothing.
     */
    data class Removed(val name: String, val passed: suspend () -> Unit = { awaitCancellation() }, val undo: () -> Unit) : RackMessage

    /** "Undone: <step>" for a step that is not on show; [change] is what undoing it changed (spec FR-015). */
    data class Undone(val change: ProjectChange) : RackMessage

    /** "Redone: <step>" for a step that is not on show; [change] is what redoing it changed (spec FR-015). */
    data class Redone(val change: ProjectChange) : RackMessage

    /** The device cannot keep up with the effects: the notice shown once per opened project (spec FR-056). */
    data object Overloaded : RackMessage
}
