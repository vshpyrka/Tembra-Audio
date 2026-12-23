package audio.tembra.ui.timeline

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import audio.tembra.ui.designsystem.showOffer

/**
 * Shows one of the Timeline's messages in its snackbar and returns what the snackbar returned, once it has gone
 * (contracts/timeline-screen.md; feature 013, research R22). A message with an action stays longer, never indefinitely:
 * the queue behind it must move (feature 010, FR-020). A removed effect's "Undo", forwarded from the inline settings,
 * is an offer that passes when another step becomes the project's latest (`TimelineMessage.passed`, spec FR-012): the
 * message is taken down then, and the toolbar's Undo serves.
 */
internal suspend fun SnackbarHostState.showTimelineMessage(message: TimelineMessage): SnackbarResult {
    val action = message.action ?: return showSnackbar(message.text)
    return showOffer(message.text, actionLabel = action, passed = message.passed, duration = SnackbarDuration.Long, actionTag = message.actionTag)
}
