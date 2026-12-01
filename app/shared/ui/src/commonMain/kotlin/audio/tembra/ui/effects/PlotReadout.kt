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
import audio.tembra.ui.curve.HandlePlaces
import audio.tembra.ui.curve.PlotTransform
import audio.tembra.ui.curve.readoutPlace
import audio.tembra.ui.designsystem.testTagIfSet
import audio.tembra.ui.theme.TembraTheme

/**
 * A value written on a plot by a place of it (feature 013, contracts/effects-ui.md "Design conformance"; spec FR-026,
 * FR-046, SC-010): the selected band's readout by its node, and what a hovering pointer reads by the pointer. It looks
 * as a held handle's own readout does: `tabularParam` on `surfaceLevel4` with a `seam` border.
 *
 * [anchor] is the place, in the plot's own pixels, and is read when the readout is placed, never while composing, so a
 * place that moves each frame moves the readout without recomposing it; nothing is shown while it is unspecified. The
 * readout stands [reach] from the place: above it, or under it, or beside it, the first of these that lies inside the
 * plot and over none of the plot's [others] handles, which could not be seen under it ([readoutPlace]). It takes no
 * room in the plot (its parent lays it out from the plot's top left corner), takes no pointer either, so a handle that a
 * crowded plot leaves under it is still the one a finger meets, and is kept from screen readers, which hear the same
 * value from the control it belongs to.
 */
@Composable
internal fun PlotReadout(
    text: String,
    anchor: () -> Offset,
    transform: PlotTransform,
    reach: Dp,
    modifier: Modifier = Modifier,
    others: HandlePlaces = HandlePlaces.None,
    testTag: String? = null,
) {
    val daw = TembraTheme.daw
    val spacing = TembraTheme.spacing
    val shape = TembraTheme.shapes.extraSmall
    val handleBox = spacing.touchTargetMin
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
                    if (at.isSpecified) bubble.place(transform.readoutPlace(at.x, at.y, reach.toPx(), bubble.width, bubble.height, others, handleBox.toPx()))
                }
            }
            .testTagIfSet(testTag)
            .semantics { hideFromAccessibility() }
            .background(daw.surfaceLevel4, shape)
            .border(spacing.seam, daw.surfaceLevel2Border, shape)
            .padding(horizontal = spacing.sm, vertical = spacing.xs),
    )
}
