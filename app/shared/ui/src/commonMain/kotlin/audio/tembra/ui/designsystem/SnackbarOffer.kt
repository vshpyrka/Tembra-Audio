package audio.tembra.ui.designsystem

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Shows a snackbar whose action is an offer that can pass (feature 013, spec FR-012): [message] with [actionLabel],
 * for [duration] at most, taken down as soon as [passed] returns. "Undo" beside "Reverb removed" is such an offer: it
 * is good while the removal is the project's latest step, and once another step is, pressing it would take that other
 * step back. Returns what the snackbar returned, and `Dismissed` when the offer passed first, also when it passed
 * while the message still waited behind another one, which is then never shown.
 *
 * Only this message is taken down: the call that shows it is cancelled, so a snackbar of another caller on the same
 * host is left alone. With no [passed] this is `showSnackbar`.
 */
internal suspend fun SnackbarHostState.showOffer(
    message: String,
    actionLabel: String,
    passed: (suspend () -> Unit)?,
    duration: SnackbarDuration = SnackbarDuration.Long,
): SnackbarResult {
    if (passed == null) return showSnackbar(message, actionLabel = actionLabel, duration = duration)
    var result = SnackbarResult.Dismissed
    coroutineScope {
        val showing = launch { result = showSnackbar(message, actionLabel = actionLabel, duration = duration) }
        val watching = launch {
            passed()
            showing.cancel()
        }
        showing.join()
        watching.cancel()
    }
    return result
}
