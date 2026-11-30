package audio.tembra.ui.devtools

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import audio.tembra.core.curve.CurveMorph
import audio.tembra.core.curve.MutableCurve
import audio.tembra.ui.curve.PlotTransform
import audio.tembra.ui.curve.writeTo
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme

/**
 * The gallery's third panel (feature 013, contracts/curve-toolkit.md §C; spec User Story 7 scenario 3, FR-042): the
 * curve between two shapes with different numbers and kinds of segments, a sharp corner and a rounded one
 * ([GlideShapes]), at the progress a slider sets. The toolkit's `CurveMorph` is prepared once and asked for the curve at
 * that progress each time the plot is drawn, into a scratch curve and a path the panel remembers: at 0 the curve is the
 * corner, at 1 the rounded one, and in between every point lies that share of the way. Both shapes stay behind it,
 * dashed.
 *
 * The progress is read where the curve is drawn and where the plot says it, and in the slider: a drag draws the plot
 * again and composes the slider alone.
 */
@Composable
internal fun GlidePanel(modifier: Modifier = Modifier) {
    val colors = TembraTheme.colors
    val daw = TembraTheme.daw
    val padding = TembraTheme.spacing.xl
    val ground = daw.canvasLevel0
    val curveColor = daw.lavenderPrimary
    val reference = colors.outline
    var progress by remember { mutableFloatStateOf(0f) }
    val morph = remember { CurveMorph.prepare(GlideShapes.Corner, GlideShapes.Rounded) }
    val between = remember { MutableCurve() }
    val transform = remember { PlotTransform() }
    val curvePath = remember { Path() }
    val cornerPath = remember { Path() }
    val roundedPath = remember { Path() }
    GalleryPanel(heading = CurveGalleryCopy.glideHeading, hint = CurveGalleryCopy.glideHint, modifier = modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(CurveGalleryDefaults.GlidePlotHeight)
                .testTag(CurveGalleryTestTags.GLIDE_PLOT)
                .semantics {
                    contentDescription = CurveGalleryCopy.glidePlot
                    stateDescription = CurveGalleryCopy.percent(progress)
                }
                .drawWithCache {
                    val thin = CurveGalleryDefaults.ThinStroke.toPx()
                    val dash = CurveGalleryDefaults.Dash.toPx()
                    val curveStroke = Stroke(CurveGalleryDefaults.CurveStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val dashed = Stroke(thin, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
                    val corner = CornerRadius(TembraShapes.default.toPx())
                    val inset = padding.toPx()
                    onDrawBehind {
                        transform.set(size.width, size.height, inset, inset, inset, inset)
                        drawRoundRect(ground, cornerRadius = corner)
                        GlideShapes.Corner.writeTo(cornerPath, transform)
                        drawPath(cornerPath, reference, style = dashed)
                        GlideShapes.Rounded.writeTo(roundedPath, transform)
                        drawPath(roundedPath, reference, style = dashed)
                        morph.at(progress, between)
                        between.writeTo(curvePath, transform)
                        drawPath(curvePath, curveColor, style = curveStroke)
                    }
                },
        )
        GallerySlider(
            label = CurveGalleryCopy.progress,
            value = { progress },
            onValueChange = { progress = it },
            valueRange = 0f..1f,
            readout = { CurveGalleryCopy.percent(it) },
            testTag = CurveGalleryTestTags.GLIDE_PROGRESS,
        )
    }
}
