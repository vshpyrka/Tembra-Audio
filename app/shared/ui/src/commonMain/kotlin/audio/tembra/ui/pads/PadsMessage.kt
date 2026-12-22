package audio.tembra.ui.pads

import audio.tembra.core.project.ClipId

/**
 * What the sequencer's snackbar says (feature 014, data-model §4.2; contracts/document-and-session.md §3, §4.4). State,
 * not an event: it stays until the screen reports it dismissed or another one takes its place.
 */
sealed interface PadsMessage {
    /** The snackbar's sentence. */
    val text: String

    /** The label of the snackbar's one action, or null. */
    val action: String? get() = null

    /** "Pattern cleared", with "Undo" (spec FR-060). */
    data object PatternCleared : PadsMessage {
        override val text: String get() = PadsCopy.patternCleared
        override val action: String get() = PadsCopy.undo
    }

    /**
     * An undone or redone step that changed something not on show, named: "Undid a change on Timeline", "Undid: kit",
     * and "Undid a change to Pattern 2" with "Show", which shows the pattern of [show].
     */
    data class Step(override val text: String, val show: ClipId? = null) : PadsMessage {
        override val action: String? get() = if (show != null) PadsCopy.show else null
    }

    /** An edit the project refused, in the refusal's sentence: no room for one more bar, too many patterns (spec FR-014, FR-023). */
    data class Refused(override val text: String) : PadsMessage

    /** The device cannot keep up (spec FR-051): feature 013's notice in its sentence for a project with drums; shown once. */
    data class Overloaded(override val text: String) : PadsMessage

    /**
     * One of the session's own messages in its sentence, when Pads is the screen in front: playback that could not
     * start, a save that failed, a take that ended as Pads came on show.
     */
    data class Notice(override val text: String) : PadsMessage

    /** Some of the kits' sounds could not be loaded and are silent. */
    data class SoundsFailed(val count: Int) : PadsMessage {
        override val text: String get() = PadsCopy.soundsFailed(count)
    }
}
