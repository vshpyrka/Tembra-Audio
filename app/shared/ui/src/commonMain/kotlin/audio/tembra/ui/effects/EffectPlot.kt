package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.theme.TembraTheme

/**
 * The plot of one effect's card (feature 013, contracts/effects-ui.md "Components", "Design conformance"; spec FR-022,
 * FR-025, FR-029, FR-032, FR-035, FR-066, FR-067; research R4): what the effect does to the sound as a curve, on the
 * plot's ground with its grid and labels. The picture is the frame the effect's plot mathematics fills from the
 * settings, drawn in the draw phase through one reused `Path` for each curve; the labels are measured once for the
 * lines they stand under. The handles, the glide and the live readings arrive with T102 and T103.
 *
 * The plot is as wide as it is given and [PlotDefaults.Height] tall where its card sets no height; a card that sets one
 * gives at least [PlotDefaults.MinHeight]. Its unit square lies inside the box as [PlotDefaults] says. An effect of a
 * type this version does not know has no picture and takes the caller's place with nothing in it.
 *
 * [owner] is whose rack the effect is in, in words (the track's name or "Master"), and [tempo] and [signature] are the
 * project's: the delay's plot draws its beat lines from them, and every handle's description starts with the owner.
 * [held] answers whether a knob of the same card is held right now; the card knows its knobs and the plot adds its own
 * handles. While either holds, a change of the settings is shown at once (FR-043); otherwise it glides (FR-044). It is
 * read in effects and in the draw phase, never in the composable body.
 */
@Composable
internal fun EffectPlot(
    effect: EffectUi,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    modifier: Modifier = Modifier,
    owner: String = "",
    tempo: Tempo = Tempo.Default,
    signature: TimeSignature = TimeSignature.Default,
    held: () -> Boolean = { false },
) {
    val settings = effect.settings
    val type = settings.type
    if (type == null) {
        Box(modifier)
        return
    }
    val style = rememberPlotStyle()
    val motion = TembraTheme.motion
    val state = remember(effect.id) { PlotState(motion) }
    // After the composition and before the layout and the drawing: the frame of this composition's settings is the one drawn.
    SideEffect {
        state.glide.motion = motion
        state.show(settings, tempo, signature)
    }

    val measurer = rememberTextMeasurer()
    val gridTexts = settings.plotGridLabels()
    val gridLabels = remember(gridTexts, style, measurer) { gridTexts.map { measurer.measure(it, style.labelStyle) } }
    val markerText = settings.plotMarkerLabel()
    val markerLabel = remember(markerText, style, measurer) { markerText?.let { measurer.measure(it, style.labelStyle) } }
    val sides = settings.plotHasSides()
    val above = remember(sides, style, measurer) { if (sides) measurer.measure(PlotCopy.left, style.labelStyle) else null }
    val below = remember(sides, style, measurer) { if (sides) measurer.measure(PlotCopy.right, style.labelStyle) else null }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(PlotDefaults.Height)
            .testTag(EffectsTestTags.plot(effect.index))
            .semantics { contentDescription = settings.describePlot() }
            .onSizeChanged {
                state.canvas.transform.set(it.width.toFloat(), it.height.toFloat(), style.paddingLeft, style.paddingTop, style.paddingRight, style.paddingBottom)
            }
            .drawBehind {
                val canvas = state.canvas
                canvas.transform.set(size.width, size.height, style.paddingLeft, style.paddingTop, style.paddingRight, style.paddingBottom)
                val frame = state.glide.frame()
                drawPlotGround(frame, canvas, style, gridLabels)
                drawPlotPicture(frame, type, canvas, style)
                drawPlotNotes(frame, canvas, style, markerLabel, above, below)
            },
    )
}
