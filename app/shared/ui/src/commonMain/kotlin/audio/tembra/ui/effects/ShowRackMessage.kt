package audio.tembra.ui.effects

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult

/**
 * Shows one of a rack's messages in the snackbar of the screen in front and returns when it has gone (feature 013,
 * research R22; spec FR-012, FR-015, FR-056): [text] is what it reads. A removal stays longer and carries "Undo",
 * which takes the removal back; an undone or redone step is a plain line; the overload notice is reported through
 * [onOverloadShown] as it appears, so no other screen shows it again for the project. The caller collects its
 * ViewModel's messages with `collectLatest`, so a newer message takes the place of the one on show.
 */
internal suspend fun SnackbarHostState.showRackMessage(message: RackMessage, text: String, onOverloadShown: () -> Unit) {
    when (message) {
        is RackMessage.Removed -> {
            val result = showSnackbar(text, actionLabel = EffectsCopy.undo, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) message.undo()
        }
        is RackMessage.Undone, is RackMessage.Redone -> {
            showSnackbar(text)
        }
        RackMessage.Overloaded -> {
            onOverloadShown()
            showSnackbar(text, duration = SnackbarDuration.Long)
        }
    }
}
