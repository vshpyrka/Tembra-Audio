package audio.tembra.ui.effects

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * An effect card's fixed sizes (feature 013, contracts/effects-ui.md "Layout rules"; spec FR-017, FR-063): the 56 dp
 * row of its header, which is all of a collapsed card; the plot, 160 dp tall above the knobs and never under 120 dp
 * beside them; the 72 × 24 dp picture of the curve in a collapsed row.
 */
internal object EffectCardDefaults {
    /** The header row, and a collapsed card. */
    val RowHeight: Dp = 56.dp

    /** The plot above the knobs, and the body of the form that puts it beside them when the host names no height. */
    val PlotHeight: Dp = 160.dp

    /** The least a plot is tall in any form. */
    val PlotMinHeight: Dp = 120.dp

    val MiniatureWidth: Dp = 72.dp
    val MiniatureHeight: Dp = 24.dp

    /** The opacity of a card whose effect does not sound, as feature 012 dims a strip that is not heard. */
    const val DimmedAlpha: Float = 0.4f
}
