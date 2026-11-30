package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import audio.tembra.core.effects.plot.PlotAxis
import audio.tembra.engine.EffectLevels
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.LevelHold
import audio.tembra.ui.tuner.LevelSmoother
import kotlin.math.max
import kotlin.math.round

/**
 * The level of the sound coming into a compressor, on its plot (feature 013; spec FR-030, FR-074, FR-076; contracts/
 * effects-ui.md "The playing sound on the plots"), so that the threshold can be set against the music:
 *
 * - along the input axis, under the unit square's bottom edge and on its scale (−60 dB at the left edge, 0 dB at the
 *   right), a thin bar from the left edge to the level, in the meter's colour;
 * - on that bar a mark that holds the highest level of the last two seconds and then falls back to the bar's end
 *   20 dB a second, in the bright colour of the mixer's hold marks;
 * - on the curve as it is on screen, over the bar's end, the marker: a dot in the meter's colour.
 *
 * All three are the engine's reading for [slot], read once and drawn each frame through [tick] on a layer of its own
 * over the plot and under the handles, so the plot itself is not drawn again for them and nothing recomposes
 * (Constitution II); a frame allocates nothing. The bar's end and the marker take the 30 ms smoothing of the mixer's
 * meters, dropped under reduce motion, where they stand at the level of the frame: they are information and keep
 * moving. There is none of them without a slot, while the effect does not sound and while no sound passes; the mark
 * remembers its peak through such a pause for the two seconds it holds.
 *
 * [state] is the plot's, whose glide gives the curve on screen and whose canvas says where the unit square lies; the
 * caller sizes the layer to the plot through [modifier].
 */
@Composable
internal fun CompressorInputLevel(
    state: PlotState,
    slot: Int,
    telemetry: EffectTelemetry,
    tick: LongState,
    style: PlotStyle,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = TembraTheme.motion.reduceMotion
    val levels = remember { EffectLevels() }
    val smoother = remember(slot) { LevelSmoother() }
    val hold = remember(slot) { LevelHold(holdNanos = MARK_HOLD_NANOS) }
    Box(
        modifier
            .graphicsLayer()
            .drawBehind {
                if (slot !in 0 until EffectLevels.SLOTS) return@drawBehind
                val frameNanos = tick.longValue
                telemetry.read(frameNanos, levels)
                val input = EffectLevelMirror.inputOf(levels, slot)
                if (input.isNaN()) return@drawBehind
                val level = if (reduceMotion) input else smoother.advance(input, frameNanos)
                val held = hold.advance(input, frameNanos)
                val plot = state.canvas.transform
                val x = PlotAxis.decibel(level, PlotAxis.LEVEL_LOW_DB, PlotAxis.LEVEL_HIGH_DB).coerceIn(0f, 1f)

                // The bar and its mark, a label's gap under the square's bottom edge.
                val top = round(plot.bottom + style.labelGap)
                val end = plot.pixelX(x)
                if (end > plot.left) {
                    drawRoundRect(
                        color = style.meterBody,
                        topLeft = Offset(plot.left, top),
                        size = Size(end - plot.left, style.barWidth),
                        cornerRadius = CornerRadius(style.barWidth / 2f),
                    )
                }
                val heldAt = plot.pixelX(PlotAxis.decibel(held, PlotAxis.LEVEL_LOW_DB, PlotAxis.LEVEL_HIGH_DB).coerceIn(0f, 1f))
                val markLeft = (heldAt - style.meterMark / 2f).coerceIn(plot.left, max(plot.left, plot.right - style.meterMark))
                drawRect(style.reading, topLeft = Offset(markLeft, top), size = Size(style.meterMark, style.barWidth))

                // The marker on the curve.
                val y = state.glide.frame().curves[0].heightAt(x)
                if (y.isNaN()) return@drawBehind
                val centre = Offset(end, plot.pixelY(y.coerceIn(0f, 1f)))
                // A rim of the plot's ground keeps the dot apart from the curve it sits on.
                drawCircle(style.background, radius = style.markerRadius + style.lineWidth, center = centre)
                drawCircle(style.meterBody, radius = style.markerRadius, center = centre)
            },
    )
}

/** The mark holds the highest level of the last two seconds (spec FR-074). */
private const val MARK_HOLD_NANOS = 2_000_000_000L
