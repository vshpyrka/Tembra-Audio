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
import audio.tembra.core.effects.plot.EqSpectrumShape
import audio.tembra.engine.EffectLevels
import audio.tembra.ui.curve.writeTo
import audio.tembra.ui.session.SpectrumTelemetry

/**
 * The spectrum of the playing sound behind an equaliser's curve (feature 013, the owner's session of 2026-11-24; spec
 * FR-073, FR-076; contracts/effects-ui.md "The playing sound on the plots"): a faint filled shape from the unit
 * square's bottom edge up to a smooth line through the levels of the sound's pitch bands, on the plot's own pitch axis
 * from 20 Hz to 20 kHz.
 *
 * What it shows is the sound as it leaves the equaliser: the session's bands are the sound that enters ([spectrum],
 * for [slot]), and each band is lifted or lowered by what the curve on screen does at its pitch, in the middle of a
 * drag or a glide too, so a boost or a cut is seen on the sound as it is heard. The levels have a scale of their own,
 * −84 dB at the bottom edge to 0 dB at the top, and a tilt of 4.5 dB an octave about 1 kHz; a band rises at once and
 * falls 18 dB a second, and when the sound stops the shape sinks away and nothing is drawn ([EqSpectrumShape], which
 * holds the rules as plain numbers).
 *
 * **Where it is drawn.** The caller places it between the plot's ground and the plot's picture, so the curve, its
 * area, the nodes and the readouts lie over it. It is a layer of its own (`graphicsLayer`), and its draw lambda is the
 * only reader of [tick] and of the bands: a frame of sound invalidates this layer alone. The plot's ground and
 * picture, which share the card's layer with its header and its knobs, are not drawn again for it, and nothing is
 * composed or laid out (Constitution II). Had the shape been drawn in the plot's own draw lambda before the curve,
 * every frame would have drawn the whole card again.
 *
 * **What a frame costs.** One copy of the session's ninety-six levels (no engine call), one walk along the curve for
 * its height at the bands, the shape's line through the toolkit (`ThroughPoints` into a curve, `writeTo` into a path,
 * both kept here) and one filled path: nothing is allocated. Without a slot, which a card has only while its effect
 * sounds, nothing is read or drawn and the tick stands still; while the session holds no bands for the slot (the
 * transport is closed, the first reading is on its way) nothing is drawn and the shape is forgotten. It keeps moving
 * under reduce motion: it is information, as the meters are. It says nothing to a screen reader.
 *
 * [state] is the plot's, whose glide gives the curve on screen and whose canvas says where the unit square lies; the
 * caller sizes the layer to the plot through [modifier].
 */
@Composable
internal fun EqSpectrum(
    state: PlotState,
    slot: Int,
    spectrum: SpectrumTelemetry,
    tick: LongState,
    style: PlotStyle,
    modifier: Modifier = Modifier,
) {
    val entering = remember { FloatArray(SpectrumTelemetry.BANDS) }
    val heights = remember { FloatArray(SpectrumTelemetry.BANDS) }
    // Another slot is another sound: its shape starts from nothing.
    val shape = remember(slot) { EqSpectrumShape(FloatArray(SpectrumTelemetry.BANDS) { SpectrumTelemetry.bandCentreHz(it) }, SpectrumTelemetry.FLOOR_DB) }
    val line = remember { MutableCurve(SpectrumTelemetry.BANDS + 1) }
    val path = remember { Path() }
    Box(
        modifier
            .graphicsLayer()
            .drawBehind {
                if (slot !in 0 until EffectLevels.SLOTS) return@drawBehind
                val frameNanos = tick.longValue
                if (!spectrum.read(slot, entering)) {
                    shape.clear()
                    return@drawBehind
                }
                // What the curve on screen does at each band; a frame without a curve has no height there and changes nothing.
                state.glide.frame().curves[0].heightsAt(shape.positions, shape.bandCount, heights)
                shape.advance(entering, heights, frameNanos)
                if (!shape.isVisible) return@drawBehind
                val plot = state.canvas.transform
                shape.writeTo(line)
                line.writeTo(path, plot)
                // The line runs from the square's left edge to its right: closed along the bottom edge it is the shape.
                path.lineTo(plot.right, plot.bottom)
                path.lineTo(plot.left, plot.bottom)
                path.close()
                drawPath(path, style.spectrum)
            },
    )
}
