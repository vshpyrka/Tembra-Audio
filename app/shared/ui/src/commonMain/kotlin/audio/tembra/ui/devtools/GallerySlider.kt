package audio.tembra.ui.devtools

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import audio.tembra.ui.designsystem.TembraSlider
import audio.tembra.ui.designsystem.TembraSliderDefaults
import audio.tembra.ui.designsystem.TembraSliderThumb
import audio.tembra.ui.theme.TembraTheme

/**
 * A plain slider of the curve gallery (feature 013, contracts/curve-toolkit.md §C): the design system's slider under
 * its [label] and the value's [readout]. A screen reader hears it once, as [name] with the readout as its state; the
 * two words above it are the same for the eye.
 *
 * [value] is read here and nowhere above, so a drag composes this slider again and nothing around it: whatever draws
 * from the same value reads it in its own draw phase.
 */
@Composable
internal fun GallerySlider(
    label: String,
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    readout: (Float) -> String,
    testTag: String,
    modifier: Modifier = Modifier,
    name: String = label,
) {
    val colors = TembraTheme.colors
    val source = remember { MutableInteractionSource() }
    val current = value()
    val words = readout(current)
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().semantics { hideFromAccessibility() },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = label, style = TembraTheme.typography.labelLarge, color = colors.onSurface)
            Text(text = words, style = TembraTheme.typographyExtras.tabularParam, color = colors.onSurfaceVariant)
        }
        TembraSlider(
            tooltip = name,
            value = current,
            onValueChange = onValueChange,
            modifier = Modifier
                .testTag(testTag)
                .semantics {
                    contentDescription = name
                    stateDescription = words
                },
            valueRange = valueRange,
            interactionSource = source,
            thumb = { TembraSliderThumb(source) },
            track = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(TembraSliderDefaults.TrackHeight)
                        .background(colors.surfaceContainerHighest, CircleShape),
                )
            },
        )
    }
}
