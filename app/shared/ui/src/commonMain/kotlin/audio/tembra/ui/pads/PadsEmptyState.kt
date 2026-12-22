package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import audio.tembra.ui.designsystem.EmptyState
import audio.tembra.ui.theme.TembraTheme

/**
 * Pads without a pattern to show (feature 014, contracts/pads-ui.md §3; spec FR-006): one [sentence] that says why, in
 * the design system's empty state, and the one [action] that helps, tagged [actionTag]. No step is shown. The action
 * is unavailable while [enabled] is false: a count-in or a take runs.
 */
@Composable
internal fun PadsEmptyState(
    sentence: String,
    action: String,
    actionTag: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val spacing = TembraTheme.spacing
    Column(
        modifier = modifier.padding(spacing.pageMargin).testTag(PadsTestTags.EMPTY),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        EmptyState(sentence)
        TextButton(onClick = onAction, enabled = enabled, modifier = Modifier.padding(top = spacing.sm).testTag(actionTag)) { Text(action) }
    }
}
