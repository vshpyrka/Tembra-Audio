package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.ui.session.AutomationNotice

/**
 * The session's [notice] as a screen shows it (feature 015, contracts/document-and-session.md §7; spec FR-036 d,
 * FR-041): its [words] ("Recorded: Tone, Track 1") and the [action] offered with them ("Show"), null for a notice
 * that only says why.
 */
@Immutable
data class AutomationMessage(val notice: AutomationNotice, val words: String, val action: String?)
