package audio.tembra.ui.automation

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import audio.tembra.ui.designsystem.showOffer
import audio.tembra.ui.session.AutomationNotice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/**
 * Shows the session's notices about automation in this screen's snackbar for as long as it is collected (feature 015,
 * contracts/document-and-session.md §7; spec FR-036 d, FR-041, FR-044): the way a screen above the Timeline and the
 * mixer's window show "Recorded: Tone, Track 1" with "Show", "Automation off: Volume, Track 1" with "Turn on" and
 * "Automation cleared" with "Undo" while they are in front. A notice is shown only when [onShown] says it still
 * waited, so that of two screens that were handed it one shows it; its action is reported through [onAction]. A
 * message whose offer can pass (`AutomationMessage.passed`: the "Undo", good while the removal is the project's latest
 * step) is taken down as soon as it has, and then reports nothing.
 *
 * A notice takes the place of what the snackbar shows, a rack's message or an older notice, as a rack's newer message
 * does: [onShown] has taken it from the session, so it must not wait its turn behind another and go unseen when the
 * screen is left meanwhile.
 */
internal suspend fun SnackbarHostState.showAutomationNotices(
    notices: Flow<AutomationMessage>,
    onShown: (AutomationNotice) -> Boolean,
    onAction: (AutomationNotice) -> Unit,
) {
    notices.collectLatest { message ->
        if (!onShown(message.notice)) return@collectLatest
        currentSnackbarData?.dismiss()
        val action = message.action
        val result = if (action == null) {
            showSnackbar(message.words)
        } else {
            showOffer(message.words, actionLabel = action, passed = message.passed, duration = SnackbarDuration.Long, actionTag = AutomationTestTags.noticeAction(message.notice))
        }
        if (result == SnackbarResult.ActionPerformed) onAction(message.notice)
    }
}
