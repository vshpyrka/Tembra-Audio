package audio.tembra.ui.curve

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.MutableCurve
import audio.tembra.ui.designsystem.averageColorAt
import audio.tembra.ui.designsystem.isCloserTo
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The drawing half of the curve toolkit that needs no effect (feature 013, contracts/curve-toolkit.md §B; T078; spec
 * FR-039, research R4): [PlotTransform] maps the plot's unit square, `y` from the bottom, to the pixels inside a
 * padding and back within half a pixel; `writeTo` rewrites a caller's `Path` from a curve through that transform, so a
 * curve written twice has the same bounds, a second curve leaves nothing of the first, straight, quadratic and cubic
 * segments all arrive, and the stroke of a known cubic lies where the mathematics puts it.
 */
@OptIn(ExperimentalTestApi::class)
class CurvePathTest {

    private val transform = PlotTransform().apply { set(WIDTH, HEIGHT, PAD_LEFT, PAD_TOP, PAD_RIGHT, PAD_BOTTOM) }

    /** A cubic whose handles lie inside the box of its ends, so the path's bounds are the ends' on every platform. */
    private val cubic: Curve = MutableCurve().apply {
        moveTo(0.1f, 0.2f)
        cubicTo(0.4f, 0.2f, 0.6f, 0.8f, 0.9f, 0.8f)
    }.toCurve()

    private fun assertNear(expected: Float, actual: Float, tolerance: Float, what: String) {
        assertTrue(abs(expected - actual) <= tolerance, "$what: $actual is not $expected within $tolerance")
    }

    private fun assertRect(expected: Rect, actual: Rect, what: String) {
        assertNear(expected.left, actual.left, PIXEL, "$what, left")
        assertNear(expected.top, actual.top, PIXEL, "$what, top")
        assertNear(expected.right, actual.right, PIXEL, "$what, right")
        assertNear(expected.bottom, actual.bottom, PIXEL, "$what, bottom")
    }

    /** The length of [curve] on screen: the chords between [STEPS] points of each segment, mapped through [transform]. */
    private fun pixelLength(curve: Curve): Float {
        var length = 0f
        for (segment in 0 until curve.segmentCount) {
            var fromX = 0f
            var fromY = 0f
            for (step in 0..STEPS) {
                val point = curve.pointAt(segment, step / STEPS.toFloat())
                val x = transform.pixelX(point.x)
                val y = transform.pixelY(point.y)
                if (step > 0) length += hypot(x - fromX, y - fromY)
                fromX = x
                fromY = y
            }
        }
        return length
    }

    @Test
    fun theUnitSquareLiesInsideThePaddingWithItsHeightsFromTheBottom() {
        assertEquals(WIDTH, transform.width)
        assertEquals(HEIGHT, transform.height)
        assertEquals(PAD_LEFT, transform.left)
        assertEquals(PAD_TOP, transform.top)
        assertEquals(WIDTH - PAD_RIGHT, transform.right)
        assertEquals(HEIGHT - PAD_BOTTOM, transform.bottom)
        assertEquals(transform.left, transform.pixelX(0f), "x = 0 is the left edge")
        assertEquals(transform.right, transform.pixelX(1f), "x = 1 is the right edge")
        assertEquals(transform.bottom, transform.pixelY(0f), "y = 0 is the bottom edge")
        assertEquals(transform.top, transform.pixelY(1f), "y = 1 is the top edge")
        assertNear((transform.left + transform.right) / 2, transform.pixelX(0.5f), PIXEL, "the middle across")
        assertNear((transform.top + transform.bottom) / 2, transform.pixelY(0.5f), PIXEL, "the middle up")
        assertTrue(transform.pixelY(0.75f) < transform.pixelY(0.25f), "a larger y is not higher on the screen")
        assertEquals(0f, transform.unitX(transform.left))
        assertEquals(1f, transform.unitX(transform.right))
        assertEquals(0f, transform.unitY(transform.bottom))
        assertEquals(1f, transform.unitY(transform.top))
    }

    @Test
    fun aPositionOutsideTheSquareMapsOutsideIt() {
        assertTrue(transform.unitX(0f) < 0f, "the left padding is inside the square")
        assertTrue(transform.unitX(WIDTH) > 1f, "the right padding is inside the square")
        assertTrue(transform.unitY(0f) > 1f, "the top padding is inside the square")
        assertTrue(transform.unitY(HEIGHT) < 0f, "the bottom padding is inside the square")
        assertNear(transform.left - (transform.right - transform.left), transform.pixelX(-1f), PIXEL, "a square's width to the left")
    }

    @Test
    fun unitToPixelsAndBackReturnsWithinHalfAPixel() {
        val sizes = listOf(
            floatArrayOf(360f, 160f, 0f, 0f, 0f, 0f),
            floatArrayOf(WIDTH, HEIGHT, PAD_LEFT, PAD_TOP, PAD_RIGHT, PAD_BOTTOM),
            floatArrayOf(2731.5f, 1023.25f, 36.5f, 12.25f, 48.75f, 60f),
            floatArrayOf(72f, 24f, 3f, 3f, 3f, 3f),
        )
        val plot = PlotTransform()
        for (size in sizes) {
            plot.set(size[0], size[1], size[2], size[3], size[4], size[5])
            val across = plot.right - plot.left
            val up = plot.bottom - plot.top
            for (step in 0..GRID) {
                val unit = step / GRID.toFloat()
                assertTrue(abs(plot.unitX(plot.pixelX(unit)) - unit) * across <= HALF_PIXEL, "x $unit of ${size.toList()} came back as ${plot.unitX(plot.pixelX(unit))}")
                assertTrue(abs(plot.unitY(plot.pixelY(unit)) - unit) * up <= HALF_PIXEL, "y $unit of ${size.toList()} came back as ${plot.unitY(plot.pixelY(unit))}")
            }
            var pixel = 0f
            while (pixel <= size[0]) {
                assertNear(pixel, plot.pixelX(plot.unitX(pixel)), HALF_PIXEL, "the pixel column $pixel of ${size.toList()}")
                pixel += 1f
            }
            pixel = 0f
            while (pixel <= size[1]) {
                assertNear(pixel, plot.pixelY(plot.unitY(pixel)), HALF_PIXEL, "the pixel row $pixel of ${size.toList()}")
                pixel += 1f
            }
        }
    }

    @Test
    fun aPlotWithNoRoomInsideItsPaddingHasASquareOfNoSizeAndDividesNothing() {
        val plot = PlotTransform()
        assertEquals(0f, plot.unitX(12f), "a transform that was never set")
        assertEquals(0f, plot.unitY(12f), "a transform that was never set")
        plot.set(20f, 10f, 16f, 8f, 16f, 8f)
        assertEquals(16f, plot.left)
        assertEquals(16f, plot.right, "the right edge crossed the left one")
        assertEquals(8f, plot.top)
        assertEquals(8f, plot.bottom, "the bottom edge crossed the top one")
        assertEquals(16f, plot.pixelX(0.5f))
        assertEquals(8f, plot.pixelY(0.5f))
        assertEquals(0f, plot.unitX(40f))
        assertEquals(0f, plot.unitY(40f))
    }

    @Test
    fun aCurveWrittenTwiceIntoTheSamePathHasTheSameBounds() {
        val path = Path()
        cubic.writeTo(path, transform)
        val first = path.getBounds()
        assertRect(
            Rect(transform.pixelX(0.1f), transform.pixelY(0.8f), transform.pixelX(0.9f), transform.pixelY(0.2f)),
            first,
            "the cubic's bounds",
        )
        val measure = PathMeasure()
        measure.setPath(path, false)
        val length = measure.length
        cubic.writeTo(path, transform)
        assertEquals(first, path.getBounds(), "the second writing changed the bounds")
        measure.setPath(path, false)
        assertNear(length, measure.length, PIXEL, "the length after the second writing")
    }

    @Test
    fun aSecondCurveLeavesNothingOfTheFirst() {
        val path = Path()
        cubic.writeTo(path, transform)
        val small = MutableCurve().apply {
            moveTo(0.4f, 0.4f)
            lineTo(0.6f, 0.5f)
        }
        small.writeTo(path, transform)
        assertRect(
            Rect(transform.pixelX(0.4f), transform.pixelY(0.5f), transform.pixelX(0.6f), transform.pixelY(0.4f)),
            path.getBounds(),
            "the bounds after a smaller curve",
        )
        MutableCurve().writeTo(path, transform)
        assertTrue(path.isEmpty, "an empty curve left the path as it was")
    }

    @Test
    fun aMutableCurveWritesWhatItsCopyWrites() {
        val scratch = MutableCurve().apply {
            moveTo(0f, 0.5f)
            quadTo(0.25f, 1f, 0.5f, 0.5f)
            cubicTo(0.6f, 0.3f, 0.8f, 0.1f, 1f, 0.5f)
        }
        val fromScratch = Path()
        val fromCopy = Path()
        scratch.writeTo(fromScratch, transform)
        scratch.toCurve().writeTo(fromCopy, transform)
        assertEquals(fromCopy.getBounds(), fromScratch.getBounds())
        val scratchMeasure = PathMeasure().apply { setPath(fromScratch, false) }
        val copyMeasure = PathMeasure().apply { setPath(fromCopy, false) }
        assertEquals(copyMeasure.length, scratchMeasure.length)
        // The scratch curve is refilled and written again into the same path, as a plot does every frame.
        scratch.moveTo(0.2f, 0.2f)
        scratch.lineTo(0.3f, 0.7f)
        scratch.writeTo(fromScratch, transform)
        assertRect(
            Rect(transform.pixelX(0.2f), transform.pixelY(0.7f), transform.pixelX(0.3f), transform.pixelY(0.2f)),
            fromScratch.getBounds(),
            "the bounds of the refilled curve",
        )
    }

    /** Each kind of segment arrives as itself: the path is as long as the curve and ends where the curve ends. */
    @Test
    fun straightQuadraticAndCubicSegmentsAreWrittenAsTheyAre() {
        val builder = MutableCurve().apply {
            moveTo(0.05f, 0.1f)
            lineTo(0.3f, 0.9f)
            quadTo(0.45f, 0.2f, 0.6f, 0.05f)
            cubicTo(0.7f, 0.05f, 0.8f, 0.6f, 0.95f, 0.5f)
        }
        val curve = builder.toCurve()
        val expected = pixelLength(curve)
        for ((name, write) in listOf<Pair<String, (Path) -> Unit>>("Curve" to { curve.writeTo(it, transform) }, "MutableCurve" to { builder.writeTo(it, transform) })) {
            val path = Path()
            write(path)
            val measure = PathMeasure().apply { setPath(path, false) }
            assertNear(expected, measure.length, LENGTH_TOLERANCE, "the length of the path written from a $name")
            val start = measure.getPosition(0f)
            assertNear(transform.pixelX(0.05f), start.x, PIXEL, "the start of the $name's path, x")
            assertNear(transform.pixelY(0.1f), start.y, PIXEL, "the start of the $name's path, y")
            val end = measure.getPosition(measure.length)
            assertNear(transform.pixelX(0.95f), end.x, PIXEL, "the end of the $name's path, x")
            assertNear(transform.pixelY(0.5f), end.y, PIXEL, "the end of the $name's path, y")
            // The joins lie on the path: the end of the straight segment is as far along it as that segment is long.
            val join = measure.getPosition(hypot(transform.pixelX(0.3f) - transform.pixelX(0.05f), transform.pixelY(0.9f) - transform.pixelY(0.1f)))
            assertNear(transform.pixelX(0.3f), join.x, PIXEL, "the first join of the $name's path, x")
            assertNear(transform.pixelY(0.9f), join.y, PIXEL, "the first join of the $name's path, y")
        }
    }

    /** An S from the lower left to the upper right, drawn as a plot draws it: the transform set and the path rewritten in the draw scope. */
    @Test
    fun theStrokeOfAKnownCubicLiesWhereTheCurveIs() = runComposeUiTest {
        val rising = MutableCurve().apply {
            moveTo(0f, 0f)
            cubicTo(0.5f, 0f, 0.5f, 1f, 1f, 1f)
        }.toCurve()
        val plot = PlotTransform()
        val path = Path()
        var frames = 0
        setContent {
            Box(
                Modifier
                    .size(PLOT_WIDTH, PLOT_HEIGHT)
                    .testTag(PLOT)
                    .drawBehind {
                        frames++
                        val pad = PLOT_PADDING.toPx()
                        plot.set(size.width, size.height, pad, pad, pad, pad)
                        rising.writeTo(path, plot)
                        drawRect(Color.Black)
                        drawPath(path, Color.White, style = Stroke(width = STROKE.toPx()))
                    },
            )
        }
        // The clock stands still before the pixels are read.
        mainClock.autoAdvance = false
        val image = onNodeWithTag(PLOT).captureToImage()
        assertTrue(frames > 0, "the plot was never drawn")
        assertNear(image.width.toFloat(), plot.width, 1f, "the transform's width against the capture's")
        assertNear(image.height.toFloat(), plot.height, 1f, "the transform's height against the capture's")
        for (fraction in listOf(0.05f, 0.25f, 0.5f, 0.75f, 0.95f)) {
            val point = rising.pointAt(0, fraction)
            val x = plot.pixelX(point.x).roundToInt()
            val y = plot.pixelY(point.y).roundToInt()
            assertTrue(image.averageColorAt(x, y, radius = 0).isCloserTo(Color.White, Color.Black), "no stroke at the fraction $fraction of the cubic ($x, $y)")
            // The same heights read from the top instead would put the stroke here: nothing is drawn there.
            if (fraction != 0.5f) {
                val mirrored = (plot.height - plot.pixelY(point.y)).roundToInt()
                assertTrue(image.averageColorAt(x, mirrored, radius = 0).isCloserTo(Color.Black, Color.White), "a stroke at the mirror image of the fraction $fraction ($x, $mirrored)")
            }
        }
        // Clear of the curve: the two corners of the square it does not visit.
        val upperLeft = image.averageColorAt(plot.pixelX(0.1f).roundToInt(), plot.pixelY(0.9f).roundToInt(), radius = 0)
        val lowerRight = image.averageColorAt(plot.pixelX(0.9f).roundToInt(), plot.pixelY(0.1f).roundToInt(), radius = 0)
        assertTrue(upperLeft.isCloserTo(Color.Black, Color.White), "a stroke in the upper left corner")
        assertTrue(lowerRight.isCloserTo(Color.Black, Color.White), "a stroke in the lower right corner")
    }

    private companion object {
        const val PLOT = "plot"

        /** The transform of the plain tests: a plot of 300 by 200 pixels with a different padding on each side. */
        const val WIDTH = 300f
        const val HEIGHT = 200f
        const val PAD_LEFT = 10f
        const val PAD_TOP = 20f
        const val PAD_RIGHT = 30f
        const val PAD_BOTTOM = 40f

        /** Float arithmetic on a few hundred pixels: a hundredth of a pixel. */
        const val PIXEL = 0.01f

        /** T078: the unit square to pixels and back within half a pixel. */
        const val HALF_PIXEL = 0.5f

        /** The platform measures a path by its own straight pieces: half a pixel on a length of some six hundred. */
        const val LENGTH_TOLERANCE = 0.5f
        const val GRID = 997
        const val STEPS = 2_000

        val PLOT_WIDTH = 240.dp
        val PLOT_HEIGHT = 120.dp
        val PLOT_PADDING = 8.dp
        val STROKE = 4.dp
    }
}
