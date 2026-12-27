package audio.tembra.ui.devtools

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The fixed sizes of the curve gallery's own two plots (feature 013, contracts/curve-toolkit.md §C); an effect's shape
 * has the sizes of an effect's plot. A plot is as wide as it is given, and its unit square lies the theme's `spacing.xl`
 * in from every edge, which is more than half a handle's 44 dp box: a handle at the square's edge stays inside the plot.
 */
internal object CurveGalleryDefaults {
    /** The free curve's plot: room for ten handles that do not touch on a phone. */
    val FreePlotHeight: Dp = 280.dp

    /** The glide's plot. */
    val GlidePlotHeight: Dp = 200.dp

    /** The thinning's plot (feature 015). */
    val ThinningPlotHeight: Dp = 200.dp

    /** The bend's plot (feature 015). */
    val BendPlotHeight: Dp = 200.dp

    /** The curve, and the thinner lines beside it: the straight pieces, the bounding box, the handles' arms, the mark. */
    val CurveStroke: Dp = 2.dp
    val ThinStroke: Dp = 1.dp

    /** A whole stretch under the two parts it is cut into: wide enough to show on both sides of them. */
    val WholeStroke: Dp = 6.dp

    /** The dashes of the bounding box and of the glide's two end shapes, and the gaps between them. */
    val Dash: Dp = 4.dp

    /** The bead at each end of a straight piece, and the dot where the touch was. */
    val BeadRadius: Dp = 3.dp

    /** The ring around the marked point of the curve. */
    val MarkRadius: Dp = 6.dp
}
