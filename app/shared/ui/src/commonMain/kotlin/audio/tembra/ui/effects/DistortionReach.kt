package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.effects.plot.DistortionPlot
import audio.tembra.engine.EffectLevels
import audio.tembra.ui.curve.writeTo
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.timeline.LevelHold

/**
 * The part of a distortion's curve the playing wave reaches, lit (feature 013, the owner's session of 2026-11-24; spec
 * FR-075, FR-076; contracts/effects-ui.md "The playing sound on the plots"): from the centre mark outward on both sides
 * to the sound's recent peak, drawn over the curve in the plot's brightest colour, so that it is seen at a glance
 * whether the sound reaches the bend.
 *
 * The peak is the engine's reading of the sound coming in for [slot]. It is taken at once when it rises and falls back
 * 20 dB a second, so the lit part does not flicker with every block and sinks away when the sound stops; it is gone
 * at once, and forgotten, when the effect no longer sounds in the engine. Under reduce motion it moves as always: it
 * is information, as the meters are.
 *
 * Read and drawn each frame through [tick] on a layer of its own over the plot and under the handles, so the plot is
 * not drawn again for it and nothing recomposes (Constitution II). The part is cut from the curve on screen, in the
 * middle of a glide too, through the curve toolkit (`MutableCurve.slice`, `writeTo`) into a curve and a path this layer
 * keeps: a frame allocates nothing. There is none without a slot, which a card has only while its effect sounds.
 *
 * [state] is the plot's, whose glide gives the curve on screen and whose canvas says where the unit square lies; the
 * caller sizes the layer to the plot through [modifier].
 */
@Composable
internal fun DistortionReach(
    state: PlotState,
    slot: Int,
    telemetry: EffectTelemetry,
    tick: LongState,
    style: PlotStyle,
    modifier: Modifier = Modifier,
) {
    val levels = remember { EffectLevels() }
    val peak = remember(slot) { LevelHold(holdNanos = 0L) }
    val part = remember { MutableCurve() }
    val path = remember { Path() }
    Box(
        modifier
            .graphicsLayer()
            .drawBehind {
                if (slot !in 0 until EffectLevels.SLOTS) return@drawBehind
                val frameNanos = tick.longValue
                telemetry.read(frameNanos, levels)
                val input = EffectLevelMirror.peakOf(levels, slot)
                if (input.isNaN()) {
                    peak.reset()
                    return@drawBehind
                }
                val reach = peak.advance(input, frameNanos)
                if (reach <= LevelHold.FLOOR_DB) return@drawBehind
                val frame = state.glide.frame()
                val curve = frame.curves[0]
                // A distortion's curve runs from left to right, in a glide too. Should the rounding of a blend ever cost a
                // frame that order, the frame goes unlit: the toolkit refuses to cut such a curve, and drawing never throws.
                if (frame.curveCount == 0 || !curve.isLeftToRight) return@drawBehind
                curve.slice(DistortionPlot.reachStart(reach), DistortionPlot.reachEnd(reach), part)
                part.writeTo(path, state.canvas.transform)
                drawPath(path, style.lit, style = style.curveStroke)
            },
    )
}
