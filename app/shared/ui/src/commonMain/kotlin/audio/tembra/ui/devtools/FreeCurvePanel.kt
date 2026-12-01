package audio.tembra.ui.devtools

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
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
import audio.tembra.ui.curve.CurveHandle
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme

/**
 * The gallery's first panel (feature 013, contracts/curve-toolkit.md §C; spec User Story 7 scenarios 1 and 2, FR-042):
 * a free curve whose points and handles drag, each through the toolkit's `CurveHandle`, with what the toolkit measures
 * of it drawn around it.
 *
 * **Picture.** On the plot's ground, from below: the curve's bounding box, dashed; an arm from each point the curve
 * passes through to its handles; the curve's straight pieces at the slider's tolerance with a bead at each of their
 * ends, which show beside the curve where a piece cuts a bend short; the curve; and, after a touch within a finger's
 * width, a ring on the nearest point of the curve with a line to the touch. The two curves go through `CurvePath` into
 * one remembered `Path` each; everything else is lines. All of it is read from [state] in the draw phase, so a drag
 * draws the plot again and composes nothing but the held handle's readout.
 *
 * **Touch.** A handle's press and drag are the handle's. A finger that comes down beside the handles within a finger's
 * width of the curve marks the nearest point and holds the curve there: past the touch slop its moves are consumed and
 * the curve is moulded under it. A finger farther away marks nothing and consumes nothing, so the page scrolls.
 *
 * **Handles.** The points the curve passes through are solid, their handles rings. Each is named, says its position,
 * steps with the arrow keys and the wheel, pages up and down, and returns where it stood at first on Home and a double
 * tap; the plot is one focus group.
 */
@Composable
internal fun FreeCurvePanel(state: FreeCurveState, modifier: Modifier = Modifier) {
    val colors = TembraTheme.colors
    val daw = TembraTheme.daw
    val density = LocalDensity.current
    val padding = TembraTheme.spacing.xl
    val ground = daw.canvasLevel0
    val curveColor = daw.lavenderPrimary
    val pieceColor = daw.rose
    val reference = colors.outline
    val markColor = colors.onSurface
    val curvePath = remember { Path() }
    val piecesPath = remember { Path() }
    GalleryPanel(heading = CurveGalleryCopy.freeHeading, hint = CurveGalleryCopy.freeHint, modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(CurveGalleryDefaults.FreePlotHeight)
                .testTag(CurveGalleryTestTags.FREE_PLOT)
                .semantics { contentDescription = CurveGalleryCopy.freePlot }
                .focusGroup()
                // The transform is set when the plot is measured, before its handles are placed.
                .onSizeChanged { state.place(it.width.toFloat(), it.height.toFloat(), with(density) { padding.toPx() }, density.density) }
                .pointerInput(state) {
                    awaitEachGesture {
                        // A press on a handle is the handle's, which has consumed it; one far from the curve is the page's.
                        val down = awaitFirstDown()
                        if (!state.touchDown(down.position.x, down.position.y)) return@awaitEachGesture
                        val start = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                            change.consume()
                            state.mould(change.position.x, change.position.y)
                        }
                        if (start != null) {
                            drag(start.id) { change ->
                                change.consume()
                                state.mould(change.position.x, change.position.y)
                            }
                        }
                        state.settle()
                    }
                }
                .drawWithCache {
                    val thin = CurveGalleryDefaults.ThinStroke.toPx()
                    val dash = CurveGalleryDefaults.Dash.toPx()
                    val curveStroke = Stroke(CurveGalleryDefaults.CurveStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val pieceStroke = Stroke(thin, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val dashed = Stroke(thin, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
                    val ringStroke = Stroke(thin)
                    val corner = CornerRadius(TembraShapes.default.toPx())
                    val bead = CurveGalleryDefaults.BeadRadius.toPx()
                    val ring = CurveGalleryDefaults.MarkRadius.toPx()
                    onDrawBehind {
                        val plot = state.transform
                        drawRoundRect(ground, cornerRadius = corner)
                        if (!state.isMeasured) return@onDrawBehind
                        val left = plot.pixelX(state.boxLeft)
                        val top = plot.pixelY(state.boxHigh)
                        drawRect(
                            color = reference,
                            topLeft = Offset(left, top),
                            size = Size(plot.pixelX(state.boxRight) - left, plot.pixelY(state.boxLow) - top),
                            style = dashed,
                        )
                        for (point in 0 until state.pointCount) {
                            if (state.isAnchor(point)) continue
                            val from = state.position(state.anchorOf(point))
                            val to = state.position(point)
                            drawLine(reference, Offset(plot.pixelX(from.x), plot.pixelY(from.y)), Offset(plot.pixelX(to.x), plot.pixelY(to.y)), thin)
                        }
                        state.writePieces(piecesPath)
                        drawPath(piecesPath, pieceColor, style = pieceStroke)
                        for (end in 0..state.pieceCount) {
                            val at = state.pieceEnd(end)
                            drawCircle(pieceColor, radius = bead, center = Offset(plot.pixelX(at.x), plot.pixelY(at.y)))
                        }
                        state.writeCurve(curvePath)
                        drawPath(curvePath, curveColor, style = curveStroke)
                        val mark = state.mark
                        if (mark.isSpecified) {
                            val touch = state.touch
                            val on = Offset(plot.pixelX(mark.x), plot.pixelY(mark.y))
                            val finger = Offset(plot.pixelX(touch.x), plot.pixelY(touch.y))
                            drawLine(markColor, finger, on, thin)
                            drawCircle(markColor, radius = bead, center = finger)
                            drawCircle(markColor, radius = ring, center = on, style = ringStroke)
                        }
                    }
                },
            // The handles are laid out from the plot's top left corner, whichever way the text runs.
            contentAlignment = AbsoluteAlignment.TopLeft,
        ) {
            for (point in 0 until state.pointCount) {
                key(point) { FreeCurveHandle(state, point) }
            }
        }
        NearestReadout(state)
        PiecesReadout(state)
        GallerySlider(
            label = CurveGalleryCopy.tolerance,
            value = { state.tolerance },
            onValueChange = { state.flattenWithin(it) },
            valueRange = FreeCurveState.ToleranceRange,
            readout = { CurveGalleryCopy.dp(it) },
            testTag = CurveGalleryTestTags.FREE_TOLERANCE,
        )
    }
}

/** The handle of one point of the free curve: the toolkit's handle at the point's place, wired to the curve's moves. */
@Composable
private fun FreeCurveHandle(state: FreeCurveState, point: Int) {
    CurveHandle(
        position = { state.position(point) },
        transform = state.transform,
        onDrag = { x, y -> state.movePoint(point, x, y) },
        onSettled = { state.settle() },
        onStep = { dx, dy -> state.stepPoint(point, dx, dy) },
        onPage = { direction -> state.pagePoint(point, direction) },
        onHome = { state.homePoint(point) },
        description = remember(point) { CurveGalleryCopy.point(point) },
        // The one text that follows a held point: read here, so only this handle is composed again with it.
        readout = state.readout(point),
        limit = FreeCurveState.UnitSquare,
        raiseLabel = CurveGalleryCopy.moveUp,
        lowerLabel = CurveGalleryCopy.moveDown,
        on = state.isAnchor(point),
        testTag = remember(point) { CurveGalleryTestTags.point(point) },
    )
}

/** What the last touch found: the distance to the nearest point of the curve, or that none is within a finger's width. */
@Composable
private fun NearestReadout(state: FreeCurveState) {
    val distance = state.distance
    val words = when {
        !state.touched -> CurveGalleryCopy.touchHint
        distance.isNaN() -> CurveGalleryCopy.nothingNear
        else -> CurveGalleryCopy.nearest(distance)
    }
    Text(
        text = words,
        style = TembraTheme.typography.bodyMedium,
        color = TembraTheme.colors.onSurface,
        modifier = Modifier.testTag(CurveGalleryTestTags.FREE_NEAREST),
    )
}

/** How many straight pieces the curve is drawn as at the slider's tolerance. */
@Composable
private fun PiecesReadout(state: FreeCurveState) {
    Text(
        text = CurveGalleryCopy.pieces(state.pieceCount),
        style = TembraTheme.typography.bodyMedium,
        color = TembraTheme.colors.onSurface,
        modifier = Modifier.testTag(CurveGalleryTestTags.FREE_PIECES),
    )
}
