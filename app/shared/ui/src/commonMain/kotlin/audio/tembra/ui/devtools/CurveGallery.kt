package audio.tembra.ui.devtools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import audio.tembra.ui.theme.TembraTheme

/**
 * The curve toolkit's gallery (feature 013, contracts/curve-toolkit.md §C; spec User Story 7, FR-042; research R24): the
 * toolkit shown apart from every effect and from sound, on one page of five panels.
 *
 * 1. [FreeCurvePanel]: a free curve whose points and handles drag, with its bounding box, the nearest point to a touch
 *    and its straight pieces at a slider's tolerance.
 * 2. [EffectShapesPanel]: the five effect shapes, each driven by a plain slider.
 * 3. [GlidePanel]: the curve between a sharp corner and a rounded one at a slider's progress.
 * 4. [ThinningPanel] (feature 015, contracts/curve-toolkit-additions.md §2): a drawn stroke and the points kept of it
 *    at a slider's tolerance.
 * 5. [BendPanel] (feature 015, contracts/curve-toolkit-additions.md §1): a stretch between two points with its bend
 *    handle, and the two parts a tap cuts it into, laid over the whole.
 *
 * It is built on the toolkit alone, the mathematics of `core.curve` and the drawing, handles and transform of
 * `ui.curve`, with the effects' plot mathematics of `core.effects.plot` for the second panel, drawn by the frame drawing
 * of an effect's plot. No session, no engine, no rack and no project stand behind it.
 *
 * A developer's view: reached only as [DeveloperView.CurveGallery] through the debug launch argument, hosted by
 * [DeveloperViewScreen], which scrolls it; a release build's shell never asks for it. [freeCurve] is the first panel's
 * state, [thinning] the fourth's and [bend] the fifth's, which a test hands in to read their numbers.
 */
@Composable
internal fun CurveGallery(
    modifier: Modifier = Modifier,
    freeCurve: FreeCurveState = remember { FreeCurveState() },
    thinning: ThinningState = remember { ThinningState() },
    bend: BendState = remember { BendState() },
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(TembraTheme.spacing.xl)) {
        FreeCurvePanel(freeCurve)
        EffectShapesPanel()
        GlidePanel()
        ThinningPanel(thinning)
        BendPanel(bend)
    }
}
