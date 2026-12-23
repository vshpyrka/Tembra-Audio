package audio.tembra.ui.devtools

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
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
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme

/**
 * The gallery's fourth panel (feature 015, contracts/curve-toolkit-additions.md §2; research R17; spec FR-036): a
 * stroke and the points the toolkit's `ThinPoints` keeps of it at the tolerance a slider sets, which is what a recorded
 * move of a fader goes through before it becomes a curve.
 *
 * **Picture.** On the plot's ground the stroke as it was drawn, thin, in the reference colour; over it the straight
 * line through the kept points with a bead on each. Where the tolerance is wide the line cuts the stroke's bends short
 * and the stroke shows beside it. All of it is read from [state] in the draw phase.
 *
 * **Touch.** A drag across the plot draws a new stroke from where the finger came down: past the horizontal touch slop
 * its moves are consumed. A drag up or down is left to the page, which scrolls.
 */
@Composable
internal fun ThinningPanel(state: ThinningState, modifier: Modifier = Modifier) {
    val colors = TembraTheme.colors
    val daw = TembraTheme.daw
    val density = LocalDensity.current
    val padding = TembraTheme.spacing.xl
    val ground = daw.canvasLevel0
    val keptColor = daw.lavenderPrimary
    val reference = colors.outline
    val strokePath = remember { Path() }
    val keptPath = remember { Path() }
    GalleryPanel(heading = CurveGalleryCopy.thinningHeading, hint = CurveGalleryCopy.thinningHint, modifier = modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(CurveGalleryDefaults.ThinningPlotHeight)
                .testTag(CurveGalleryTestTags.THIN_PLOT)
                .semantics {
                    contentDescription = CurveGalleryCopy.thinningPlot
                    stateDescription = CurveGalleryCopy.keptPoints(state.kept, state.count)
                }
                .onSizeChanged { state.place(it.width.toFloat(), it.height.toFloat(), with(density) { padding.toPx() }) }
                .pointerInput(state) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                            ?: return@awaitEachGesture
                        state.begin(down.position.x, down.position.y)
                        state.extend(start.position.x, start.position.y)
                        drag(start.id) { change ->
                            state.extend(change.position.x, change.position.y)
                            change.consume()
                        }
                    }
                }
                .drawWithCache {
                    val thinStroke = Stroke(CurveGalleryDefaults.ThinStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val keptStroke = Stroke(CurveGalleryDefaults.CurveStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val corner = CornerRadius(TembraShapes.default.toPx())
                    val bead = CurveGalleryDefaults.BeadRadius.toPx()
                    onDrawBehind {
                        val plot = state.transform
                        drawRoundRect(ground, cornerRadius = corner)
                        val count = state.drawnCount()
                        if (count == 0) return@onDrawBehind
                        strokePath.rewind()
                        keptPath.rewind()
                        for (index in 0 until count) {
                            val x = plot.pixelX(state.x(index))
                            val y = plot.pixelY(state.y(index))
                            // The first sample is always kept, so both paths start there.
                            if (index == 0) {
                                strokePath.moveTo(x, y)
                                keptPath.moveTo(x, y)
                                continue
                            }
                            strokePath.lineTo(x, y)
                            if (state.isKept(index)) keptPath.lineTo(x, y)
                        }
                        drawPath(strokePath, reference, style = thinStroke)
                        drawPath(keptPath, keptColor, style = keptStroke)
                        for (index in 0 until count) {
                            if (state.isKept(index)) drawCircle(keptColor, radius = bead, center = Offset(plot.pixelX(state.x(index)), plot.pixelY(state.y(index))))
                        }
                    }
                },
        )
        KeptReadout(state)
        GallerySlider(
            label = CurveGalleryCopy.tolerance,
            value = { state.tolerance },
            onValueChange = { state.thinWithin(it) },
            valueRange = ThinningState.ToleranceRange,
            readout = { CurveGalleryCopy.travel(it) },
            testTag = CurveGalleryTestTags.THIN_TOLERANCE,
            name = CurveGalleryCopy.thinningTolerance,
        )
    }
}

/** How many of the stroke's samples are kept at the slider's tolerance. */
@Composable
private fun KeptReadout(state: ThinningState) {
    Text(
        text = CurveGalleryCopy.keptPoints(state.kept, state.count),
        style = TembraTheme.typography.bodyMedium,
        color = TembraTheme.colors.onSurface,
        modifier = Modifier.testTag(CurveGalleryTestTags.THIN_KEPT),
    )
}
