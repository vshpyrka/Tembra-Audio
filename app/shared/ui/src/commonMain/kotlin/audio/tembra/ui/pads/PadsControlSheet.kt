package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import audio.tembra.ui.perf.anchorRoot
import audio.tembra.ui.shortcuts.RegisterOverlay
import audio.tembra.ui.theme.TembraTheme

/**
 * The small sheet that holds one control of the sequencer which its place has no room for (feature 014,
 * contracts/pads-ui.md §4, §7; spec FR-033, FR-035): [title] and under it [content], the same composable that stands
 * in the row where there is room. A control of the controls row comes here from the toolbar's overflow, a sound's
 * level from the sound's menu. The sheet is tagged [testTag] and its title [titleTag]; Escape and a swipe close it
 * through [onDismiss].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PadsControlSheet(title: String, onDismiss: () -> Unit, testTag: String, titleTag: String, content: @Composable () -> Unit) {
    val spacing = TembraTheme.spacing
    val colors = TembraTheme.colors
    // Hidden until shown, then straight to expanded: the sheet holds one control, a half-open one would only hide it.
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    RegisterOverlay(onDismiss)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.anchorRoot().testTag(testTag),
        sheetState = sheetState,
        containerColor = colors.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.pageMargin).padding(bottom = spacing.lg).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Text(
                text = title,
                style = TembraTheme.typography.headlineSmall,
                color = colors.onSurface,
                modifier = Modifier.testTag(titleTag),
            )
            content()
        }
    }
}
