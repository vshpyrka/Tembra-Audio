package audio.tembra.ui.effects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import audio.tembra.ui.designsystem.LevelMeterDefaults
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.max
import kotlin.math.round

/**
 * Everything a plot's draw lambdas need of the theme (feature 013, contracts/effects-ui.md "Design conformance"; spec
 * FR-067), resolved once per theme and density so that a frame allocates nothing: the colours in their roles, the
 * strokes as objects, every size in pixels. Tokens only: the plot's ground is `canvasLevel0`, the grid the two grid
 * tints, the curve `lavenderPrimary`, the second curve and every reference `outline`, the equaliser's area the curve's
 * colour at the faint grid tint's opacity. The pictures of the playing sound (spec FR-030, FR-074, FR-075) take the
 * mixer's meter colours and `onSurface`, the handles' centre, and the spectrum behind an equaliser's curve (spec
 * FR-073) the curve's colour at [PlotDefaults.SpectrumAlpha]: no token is added for them.
 */
internal class PlotStyle(
    val background: Color,
    /** The grid's lines, and the stronger line the picture stands on (the equaliser's 0 dB, ping-pong's middle). */
    val grid: Color,
    val baseline: Color,
    val curve: Color,
    /** The second curve, the dashed diagonal, a marker, the plain sound's bar and a mark that nothing drags. */
    val reference: Color,
    val area: Color,
    /** The fill of the live spectrum behind an equaliser's curve (spec FR-073): the curve's colour, faint; a fill only, no line along its top. */
    val spectrum: Color,
    val label: Color,
    val corner: CornerRadius,
    val curveStroke: Stroke,
    /** The second curve where it is a curve of its own (the reverb's highs, ping-pong's mirror). */
    val secondStroke: Stroke,
    /** The second curve where it is the diagonal "unchanged". */
    val dashedStroke: Stroke,
    val dash: PathEffect,
    /** The grid's lines, the markers and the bars are whole pixels wide and stand on whole pixels: crisp at every density. */
    val lineWidth: Float,
    val barWidth: Float,
    val markArm: Float,
    /** From the box's edges to the unit square, before a compressor's meter takes its column. */
    val paddingLeft: Float,
    val paddingTop: Float,
    val paddingRight: Float,
    val paddingBottom: Float,
    /** Between a label and what it labels, and between two labels in a row. */
    val labelGap: Float,
    /** The labels on the picture: a fixed size at every font scale, as the picture itself (the settings' values scale with their knobs). */
    val labelStyle: TextStyle,
    val miniatureStroke: Stroke,
    val miniatureBarWidth: Float,
    val miniaturePadding: Float,
    /** The live readings (spec FR-030), in the mixer's meter colours: the bar's rail, its filled part to −12 dB and beyond, and a number that moves. */
    val meterTrack: Color,
    val meterBody: Color,
    val meterWarning: Color,
    val reading: Color,
    /** The part of a distortion's curve the playing wave reaches (spec FR-075): `onSurface`, the handles' bright centre, over the curve's lavender. */
    val lit: Color,
    val meterBarWidth: Float,
    /** From the meter's right edge to its bar, and the length of a mark beside the bar. */
    val meterInset: Float,
    val meterTick: Float,
    val markerRadius: Float,
    /** How wide the mark is that holds a compressor's recent input peak on its bar (spec FR-074): as thick as the mixer's hold marks. */
    val meterMark: Float,
)

/** The plot style of the current theme and density. */
@Composable
internal fun rememberPlotStyle(): PlotStyle {
    val colors = TembraTheme.colors
    val daw = TembraTheme.daw
    val spacing = TembraTheme.spacing
    val density = LocalDensity.current
    val labelStyle = TembraTheme.typographyExtras.tabularParam
    return remember(colors, daw, spacing, density, labelStyle) {
        with(density) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(PlotDefaults.Dash.toPx(), PlotDefaults.Dash.toPx()))
            PlotStyle(
                background = daw.canvasLevel0,
                grid = daw.gridOverlayFaint,
                baseline = daw.gridOverlay,
                curve = daw.lavenderPrimary,
                reference = colors.outline,
                area = daw.lavenderPrimary.copy(alpha = daw.gridOverlayFaint.alpha),
                spectrum = daw.lavenderPrimary.copy(alpha = PlotDefaults.SpectrumAlpha),
                label = colors.onSurfaceVariant,
                corner = CornerRadius(TembraShapes.default.toPx()),
                curveStroke = Stroke(PlotDefaults.CurveStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                secondStroke = Stroke(PlotDefaults.SecondStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                dashedStroke = Stroke(PlotDefaults.SecondStroke.toPx(), pathEffect = dash),
                dash = dash,
                lineWidth = wholePixels(spacing.seam.toPx()),
                barWidth = wholePixels(PlotDefaults.BarWidth.toPx()),
                markArm = PlotDefaults.MarkArm.toPx(),
                paddingLeft = spacing.lg.toPx(),
                paddingTop = spacing.md.toPx(),
                paddingRight = spacing.lg.toPx(),
                paddingBottom = spacing.lg.toPx(),
                labelGap = spacing.xs.toPx(),
                labelStyle = labelStyle.copy(fontSize = labelStyle.fontSize / fontScale, lineHeight = labelStyle.lineHeight / fontScale),
                miniatureStroke = Stroke(PlotDefaults.MiniatureStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                miniatureBarWidth = wholePixels(PlotDefaults.MiniatureStroke.toPx()),
                miniaturePadding = PlotDefaults.MiniaturePadding.toPx(),
                meterTrack = colors.surfaceContainerHighest,
                meterBody = daw.meterBody,
                meterWarning = daw.meterWarning,
                reading = colors.onSurface,
                lit = colors.onSurface,
                meterBarWidth = wholePixels(LevelMeterDefaults.BarWidth.toPx()),
                meterInset = spacing.sm.toPx(),
                meterTick = PlotDefaults.MeterTick.toPx(),
                markerRadius = PlotDefaults.MarkerRadius.toPx(),
                meterMark = wholePixels(LevelMeterDefaults.MarkHeight.toPx()),
            )
        }
    }
}

/** A width in whole pixels, at least one. */
private fun wholePixels(width: Float): Float = max(1f, round(width))
