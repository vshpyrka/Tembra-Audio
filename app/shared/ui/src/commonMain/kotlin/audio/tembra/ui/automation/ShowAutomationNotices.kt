package audio.tembra.ui.automation

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import audio.tembra.ui.designsystem.showOffer
import audio.tembra.ui.session.AutomationNotice
import kotlinx.coroutines.flow.Flow

/**
 * Shows the session's notices about automation in this screen's snackbar for as long as it is collected (feature 015,
 * contracts/document-and-session.md §7; spec FR-036 d): the way a screen above the Timeline and the mixer's window show
 * "Recorded: Tone, Track 1" with "Show" while they are in front. A notice is shown only when [onShown] says it still
 * waited, so that of two screens that were handed it one shows it; its action is reported through [onAction].
 */
internal suspend fun SnackbarHostState.showAutomationNotices(
    notices: Flow<AutomationMessage>,
    onShown: (AutomationNotice) -> Boolean,
    onAction: (AutomationNotice) -> Unit,
) {
    notices.collect { message ->
        if (!onShown(message.notice)) return@collect
        val action = message.action
        val result = if (action == null) {
            showSnackbar(message.words)
        } else {
            showOffer(message.words, actionLabel = action, passed = null, duration = SnackbarDuration.Long, actionTag = AutomationTestTags.noticeAction(message.notice))
        }
        if (result == SnackbarResult.ActionPerformed) onAction(message.notice)
    }
}
