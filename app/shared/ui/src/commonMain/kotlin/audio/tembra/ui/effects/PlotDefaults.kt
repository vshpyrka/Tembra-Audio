package audio.tembra.ui.effects

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The fixed sizes of an effect's plot (feature 013, contracts/effects-ui.md "Layout rules", "Design conformance"; spec
 * FR-017, FR-063). A plot is as wide as it is given; without a height from its card it is [Height] tall, and a card that
 * gives one gives at least [MinHeight].
 *
 * The plot's unit square lies inside the box by the theme's `spacing.lg` on the left and the right, `spacing.md` at the
 * top and `spacing.lg` at the bottom, where the grid's labels stand; a compressor's is [MeterWidth] narrower on the
 * right, where its gain-reduction meter stands inside the same box.
 */
internal object PlotDefaults {
    /** The least a card gives its plot (spec FR-063). */
    val MinHeight: Dp = 120.dp

    /** The plot's height where its card sets none. */
    val Height: Dp = 160.dp

    /**
     * The column of a compressor's gain-reduction meter at the right of its plot. Its bar is as wide as the mixer's
     * (`LevelMeterDefaults.BarWidth`), stands `spacing.sm` in from the column's right edge and is as tall as the unit
     * square, 0 dB at the top; its marks are [MeterTick] long beside it.
     */
    val MeterWidth: Dp = 44.dp
    val MeterTick: Dp = 3.dp

    /** The dot on a compressor's curve at the level of the sound coming in. */
    val MarkerRadius: Dp = 4.dp

    /** The curve, and the thinner second curve and reference lines. */
    val CurveStroke: Dp = 2.dp
    val SecondStroke: Dp = 1.dp

    /** The dashes of the diagonal and of a marker, and the gaps between them. */
    val Dash: Dp = 4.dp

    /**
     * The plain sound's bar and an echo's, and the bar of the level coming into a compressor, which lies along its input
     * axis `spacing.xs` under the unit square's bottom edge (spec FR-074).
     */
    val BarWidth: Dp = 3.dp

    /** From the middle of a mark that nothing drags (the distortion's centre) to the end of each of its four arms. */
    val MarkArm: Dp = 4.dp

    /**
     * How much of the curve's colour the fill of the live spectrum behind an equaliser's curve has (spec FR-073): faint,
     * a little over the tint of the area between the curve and the 0 dB line, so that the shape is seen where the two
     * overlap and the curve, the nodes and the grid stay what the eye goes to.
     */
    const val SpectrumAlpha: Float = 0.16f

    /** The small picture of a collapsed card's row (spec FR-017), the padding around its curve and its strokes. */
    val MiniatureWidth: Dp = 72.dp
    val MiniatureHeight: Dp = 24.dp
    val MiniaturePadding: Dp = 2.dp
    val MiniatureStroke: Dp = 1.5.dp
}
