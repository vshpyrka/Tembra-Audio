package audio.tembra.ui.pads

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import audio.tembra.ui.timeline.components.RulerPill

/**
 * "Clear pattern" (feature 014, contracts/pads-ui.md §4; spec FR-060): a button in the controls row's pill that asks
 * through [onClear] at once, without a question; the snackbar that follows ("Pattern cleared", "Undo") is the screen's.
 * While not [enabled] it takes nothing.
 */
@Composable
internal fun ClearPatternButton(onClear: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    RulerPill(
        text = PadsCopy.clearPattern,
        description = PadsCopy.clearPattern,
        onClick = onClear,
        modifier = modifier,
        enabled = enabled,
        testTag = PadsTestTags.CLEAR,
    )
}
