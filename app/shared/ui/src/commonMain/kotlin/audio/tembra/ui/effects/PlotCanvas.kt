package audio.tembra.ui.effects

import androidx.compose.ui.graphics.Path
import audio.tembra.ui.curve.PlotTransform

/**
 * What one plot keeps to draw with (feature 013, research R4): where its unit square lies on the screen, and one `Path`
 * for each curve and one for the equaliser's area, written again each frame (`rewind` keeps their storage). Remembered
 * by the plot and by the miniature, one each, so that drawing allocates nothing; used in the layout and draw phases of
 * the main thread only.
 */
internal class PlotCanvas {
    val transform = PlotTransform()
    val curve = Path()
    val second = Path()
    val area = Path()
}
