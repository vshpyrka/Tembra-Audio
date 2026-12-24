package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.ui.session.AutomationNotice

/**
 * The session's [notice] as a screen shows it (feature 015, contracts/document-and-session.md §7; spec FR-036 d,
 * FR-041, FR-044): its [words] ("Recorded: Tone, Track 1") and the [action] offered with them ("Show", "Turn on",
 * "Undo"), null for a notice that only says why.
 */
@Immutable
data class AutomationMessage(
    val notice: AutomationNotice,
    val words: String,
    val action: String?,
    /** Returns when the offer of [action] has passed (an "Undo" whose step is no longer the latest); null for an offer that stays good. */
    val passed: (suspend () -> Unit)? = null,
)
