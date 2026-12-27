package audio.tembra.ui.designsystem

import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * A snackbar's words with the tag its action answers to (feature 015, contracts/automation-ui.md §13): a journey and a
 * test press "Show" of "Recorded: Tone, Track 1" by `automation.notice.show`, whatever else the host has shown. Read
 * back by a host that draws its own action button; null leaves the host's own tag.
 */
internal class TaggedSnackbarVisuals(
    override val message: String,
    override val actionLabel: String?,
    override val duration: SnackbarDuration,
    val actionTag: String?,
) : SnackbarVisuals {
    override val withDismissAction: Boolean get() = false
}

/**
 * The room Material leaves around the snackbar a host draws from its data (`Snackbar(snackbarData)`). A host that
 * drew Material's own and now draws [TaggedSnackbar] in its place keeps it, so that its messages stand where they
 * stood.
 */
internal val SnackbarHostInset = 12.dp

/**
 * A snackbar as Material draws it, with its action a button that answers to a tag: the message's own
 * ([TaggedSnackbarVisuals]), else [actionTag], else none. The `snackbar` of a host whose messages' actions a journey
 * or a test presses by tag. [modifier] goes to the snackbar itself, once.
 */
@Composable
internal fun TaggedSnackbar(data: SnackbarData, modifier: Modifier = Modifier, actionTag: String? = null) {
    val label = data.visuals.actionLabel
    val tag = (data.visuals as? TaggedSnackbarVisuals)?.actionTag ?: actionTag
    Snackbar(
        modifier = modifier,
        action = label?.let {
            {
                TextButton(
                    onClick = data::performAction,
                    colors = ButtonDefaults.textButtonColors(contentColor = SnackbarDefaults.actionColor),
                    modifier = Modifier.testTagIfSet(tag),
                ) { Text(it) }
            }
        },
    ) { Text(data.visuals.message) }
}

/**
 * Shows a snackbar whose action is an offer that can pass (feature 013, spec FR-012): [message] with [actionLabel],
 * for [duration] at most, taken down as soon as [passed] returns. "Undo" beside "Reverb removed" is such an offer: it
 * is good while the removal is the project's latest step, and once another step is, pressing it would take that other
 * step back. Returns what the snackbar returned, and `Dismissed` when the offer passed first, also when it passed
 * while the message still waited behind another one, which is then never shown.
 *
 * Only this message is taken down: the call that shows it is cancelled, so a snackbar of another caller on the same
 * host is left alone. With no [passed] this is `showSnackbar`. [actionTag] is the tag a host that tags its action
 * button gives it for this message ([TaggedSnackbarVisuals]); a host that does not shows the snackbar as any other.
 */
internal suspend fun SnackbarHostState.showOffer(
    message: String,
    actionLabel: String,
    passed: (suspend () -> Unit)?,
    duration: SnackbarDuration = SnackbarDuration.Long,
    actionTag: String? = null,
): SnackbarResult {
    val visuals = TaggedSnackbarVisuals(message, actionLabel, duration, actionTag)
    if (passed == null) return showSnackbar(visuals)
    var result = SnackbarResult.Dismissed
    coroutineScope {
        val showing = launch { result = showSnackbar(visuals) }
        val watching = launch {
            passed()
            showing.cancel()
        }
        showing.join()
        watching.cancel()
    }
    return result
}
