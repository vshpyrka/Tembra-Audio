package audio.tembra.ui.devtools

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import audio.tembra.core.curve.MutableCurve
import audio.tembra.ui.curve.CurveHandle
import audio.tembra.ui.curve.writeTo
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme

/**
 * The gallery's fifth panel (feature 015, contracts/curve-toolkit-additions.md §1; spec FR-019, FR-027): one stretch
 * between two points with its bend handle, and the two parts a tap cuts it into, which is what a lane's line goes
 * through when a point is added on a bent stretch.
 *
 * **Picture.** On the plot's ground the stretch's own unit square, dashed, which a bend never leaves, and the stretch
 * as the toolkit's one segment (`MutableCurve.bendTo`), from the square's lower left corner to its upper right one.
 * Once it is cut, the whole stretch lies underneath, wide and in the reference colour, and each part is drawn over it
 * from its own bend (`Bend.split`) in a colour of its own, with a bead on the cut: the parts cover the whole's middle
 * at every place and nowhere leave it. All of it is read from [state] in the draw phase, so a drag draws the plot
 * again and composes nothing but the handle's readout.
 *
 * **Touch.** The handle, the toolkit's `CurveHandle` as a ring, stands half way along the stretch, on it. It moves up
 * and down alone and bows the stretch as far as a bend goes; a double tap on it and Home make the stretch straight. A
 * press on the handle is the handle's, which has consumed it. A tap anywhere else on the plot cuts the stretch at the
 * tap's place along it, and a tap beside the square makes it whole again; a drag there is left to the page, which
 * scrolls.
 */
@Composable
internal fun BendPanel(state: BendState, modifier: Modifier = Modifier) {
    val colors = TembraTheme.colors
    val daw = TembraTheme.daw
    val density = LocalDensity.current
    val padding = TembraTheme.spacing.xl
    val ground = daw.canvasLevel0
    val curveColor = daw.lavenderPrimary
    val partColor = daw.rose
    val reference = colors.outline
    val markColor = colors.onSurface
    val stretch = remember { MutableCurve(1) }
    val wholePath = remember { Path() }
    val leftPath = remember { Path() }
    val rightPath = remember { Path() }
    GalleryPanel(heading = CurveGalleryCopy.bendHeading, hint = CurveGalleryCopy.bendHint, modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(CurveGalleryDefaults.BendPlotHeight)
                .testTag(CurveGalleryTestTags.BEND_PLOT)
                .semantics {
                    contentDescription = CurveGalleryCopy.bendPlot
                    stateDescription = cutWords(state.cut)
                }
                // The transform is set when the plot is measured, before its handle is placed.
                .onSizeChanged { state.place(it.width.toFloat(), it.height.toFloat(), with(density) { padding.toPx() }) }
                .pointerInput(state) { detectTapGestures(onTap = { state.cutAt(it.x) }) }
                .drawWithCache {
                    val dash = CurveGalleryDefaults.Dash.toPx()
                    val curveStroke = Stroke(CurveGalleryDefaults.CurveStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val wholeStroke = Stroke(CurveGalleryDefaults.WholeStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val dashed = Stroke(CurveGalleryDefaults.ThinStroke.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
                    val corner = CornerRadius(TembraShapes.default.toPx())
                    val bead = CurveGalleryDefaults.BeadRadius.toPx()
                    onDrawBehind {
                        val plot = state.transform
                        drawRoundRect(ground, cornerRadius = corner)
                        drawRect(
                            color = reference,
                            topLeft = Offset(plot.left, plot.top),
                            size = Size(plot.right - plot.left, plot.bottom - plot.top),
                            style = dashed,
                        )
                        val bend = state.bend
                        val cut = state.cut
                        stretch.moveTo(0f, 0f)
                        stretch.bendTo(1f, 1f, bend)
                        stretch.writeTo(wholePath, plot)
                        if (cut.isNaN()) {
                            drawPath(wholePath, curveColor, style = curveStroke)
                        } else {
                            // Where the whole stretch stands at the cut: the first part ends there and the second begins.
                            val height = bend.at(cut)
                            drawPath(wholePath, reference, style = wholeStroke)
                            stretch.moveTo(0f, 0f)
                            stretch.bendTo(cut, height, state.left)
                            stretch.writeTo(leftPath, plot)
                            drawPath(leftPath, curveColor, style = curveStroke)
                            stretch.moveTo(cut, height)
                            stretch.bendTo(1f, 1f, state.right)
                            stretch.writeTo(rightPath, plot)
                            drawPath(rightPath, partColor, style = curveStroke)
                            drawCircle(markColor, radius = bead, center = Offset(plot.pixelX(cut), plot.pixelY(height)))
                        }
                        // The stretch's two points, each in the colour of the line that reaches it.
                        drawCircle(curveColor, radius = bead, center = Offset(plot.left, plot.bottom))
                        drawCircle(if (cut.isNaN()) curveColor else partColor, radius = bead, center = Offset(plot.right, plot.top))
                    }
                },
            // The handle is laid out from the plot's top left corner, whichever way the text runs.
            contentAlignment = AbsoluteAlignment.TopLeft,
        ) {
            BendHandle(state)
        }
        CutReadout(state)
    }
}

/** The stretch's bend handle: the toolkit's handle as a ring at the middle of the stretch, moved up and down alone. */
@Composable
private fun BendHandle(state: BendState) {
    CurveHandle(
        position = { state.handle() },
        transform = state.transform,
        onDrag = { _, y -> state.mould(y) },
        onSettled = {},
        onStep = { _, dy -> state.step(dy) },
        onPage = { direction -> state.page(direction) },
        onHome = { state.straighten() },
        description = CurveGalleryCopy.bendHandle,
        // The one text that follows the held handle: read here, so only the handle is composed again with it.
        readout = CurveGalleryCopy.percent(state.bend.handle),
        horizontal = false,
        on = false,
        testTag = CurveGalleryTestTags.BEND_HANDLE,
    )
}

/** Whether the stretch is whole, or where it is cut. */
@Composable
private fun CutReadout(state: BendState) {
    Text(
        text = cutWords(state.cut),
        style = TembraTheme.typography.bodyMedium,
        color = TembraTheme.colors.onSurface,
        modifier = Modifier.testTag(CurveGalleryTestTags.BEND_CUT),
    )
}

/** What the plot says of the stretch cut at the share [cut] of its length; whole while that is not a number. */
private fun cutWords(cut: Float): String = if (cut.isNaN()) CurveGalleryCopy.bendWhole else CurveGalleryCopy.bendCut(cut)
