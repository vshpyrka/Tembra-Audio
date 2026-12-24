package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import audio.tembra.core.effects.plot.PlotFrame
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature

/**
 * The small picture of an effect's curve in a collapsed card's row (feature 013, contracts/effects-ui.md "Components";
 * spec FR-017): the effect's curve at 72 × 24 dp through the same plot mathematics and the curve toolkit, with its bars
 * and the equaliser's area, and no handles, no grid, no ground and no words. It follows the settings at once: the frame
 * is filled and drawn in the draw phase, into storage the picture keeps. The settings are the ones on show
 * (`EffectUi.shown`; feature 015, spec FR-040): where a setting follows a curve, the curve's value as the card was last
 * mapped, ten times a second while the project plays. An effect of a type this version does not know leaves the place
 * empty. It says nothing to a screen reader: the card's header names the effect.
 *
 * [tempo] and [signature] are the project's, for a delay's echoes, and are required: a composable's default argument of
 * the type `Tempo`, a value class with a rule about its number, fails on iOS.
 */
@Composable
internal fun EffectMiniature(
    effect: EffectUi,
    tempo: Tempo,
    signature: TimeSignature,
    modifier: Modifier = Modifier,
) {
    val settings = effect.shown
    val type = settings.type
    val style = rememberPlotStyle()
    val canvas = remember { PlotCanvas() }
    val frame = remember { PlotFrame() }
    Box(
        modifier
            .size(PlotDefaults.MiniatureWidth, PlotDefaults.MiniatureHeight)
            .drawBehind {
                if (type == null) return@drawBehind
                val padding = style.miniaturePadding
                canvas.transform.set(size.width, size.height, padding, padding, padding, padding)
                settings.fillPlot(tempo, signature, frame)
                drawPlotMiniature(frame, type, canvas, style)
            },
    )
}
