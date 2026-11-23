package audio.tembra.ui.devtools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import audio.tembra.ui.theme.TembraTheme

/**
 * One panel of the curve gallery (feature 013, contracts/curve-toolkit.md §C): its [heading], which a screen reader
 * finds as a heading, a sentence on what to try ([hint]) and the panel's own [content] under them.
 */
@Composable
internal fun GalleryPanel(
    heading: String,
    hint: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(TembraTheme.spacing.md)) {
        Text(text = heading, style = TembraTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Text(text = hint, style = TembraTheme.typography.bodyMedium, color = TembraTheme.colors.onSurfaceVariant)
        content()
    }
}
