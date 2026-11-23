package audio.tembra.ui.effects

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import audio.tembra.ui.curve.PlotTransform
import audio.tembra.ui.curve.readoutPlace
import audio.tembra.ui.designsystem.testTagIfSet
import audio.tembra.ui.theme.TembraTheme

/**
 * A value written on a plot beside a place of it (feature 013, contracts/effects-ui.md "Design conformance"; spec FR-026,
 * FR-046): the selected band's readout beside its node, and what a hovering pointer reads beside the pointer. It looks
 * as a held handle's own readout does: `tabularParam` on `surfaceLevel4` with a `seam` border.
 *
 * [anchor] is the place, in the plot's own pixels, and is read when the readout is placed, never while composing, so a
 * place that moves each frame moves the readout without recomposing it; nothing is shown while it is unspecified. The
 * readout stands [reach] to the right of the place where the plot has room, otherwise to its left, its middle level
 * with the place; one too wide for either side (the largest font sizes) stands above or under the place, inside the
 * plot's width ([readoutPlace]). It takes no room in the plot (its parent lays it out from the plot's
 * top left corner), lies over the plot's handles and is kept from screen readers, which hear the same value from the
 * control it belongs to.
 */
@Composable
internal fun PlotReadout(
    text: String,
    anchor: () -> Offset,
    transform: PlotTransform,
    reach: Dp,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    val daw = TembraTheme.daw
    val spacing = TembraTheme.spacing
    val shape = TembraTheme.shapes.extraSmall
    Text(
        text = text,
        style = TembraTheme.typographyExtras.tabularParam,
        color = TembraTheme.colors.onSurface,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
            .zIndex(1f)
            .layout { measurable, _ ->
                val bubble = measurable.measure(Constraints())
                layout(0, 0) {
                    val at = anchor()
                    if (at.isSpecified) bubble.place(transform.readoutPlace(at.x, at.y, reach.toPx(), bubble.width, bubble.height))
                }
            }
            .testTagIfSet(testTag)
            .semantics { hideFromAccessibility() }
            .background(daw.surfaceLevel4, shape)
            .border(spacing.seam, daw.surfaceLevel2Border, shape)
            .padding(horizontal = spacing.sm, vertical = spacing.xs),
    )
}
