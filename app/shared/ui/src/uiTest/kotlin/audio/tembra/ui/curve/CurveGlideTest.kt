package audio.tembra.ui.curve

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.plot.PlotFrame
import audio.tembra.ui.theme.TembraMotion
import kotlin.math.abs
import kotlin.test.Test
import kotlin.concurrent.Volatile
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The glide of a plot from the shape on screen to a new one (feature 013, contracts/curve-toolkit.md §B; T094; spec
 * FR-043, FR-044, FR-048; research R4): with the clock frozen the frame in the middle of a glide lies between the two
 * shapes, every part of it the same share of the way; a new target during a glide starts from the frame then on screen;
 * `snapTo` shows its target on the next frame and a glide still running no longer moves it; under reduce motion
 * `glideTo` jumps. The motion token's easing is linear here, so the share of the time is the share of the way.
 *
 * The three shapes are made by hand, so every number of the frame in between is known: a flat line, a bend of two
 * segments with a second curve, a second bar and a middle line, and a higher flat line.
 */
@OptIn(ExperimentalTestApi::class)
class CurveGlideTest {

    private val glide = CurveGlide(TembraMotion(standardEasing = LinearEasing))
    private val target = mutableStateOf<PlotFrame?>(null)
    private val seen = PlotFrame()

    // Written where the plot is drawn, on the main thread, and read by the test.
    @Volatile
    private var draws = 0

    @Volatile
    private var drawnHeight = Float.NaN

    private val flat = PlotFrame().apply {
        curves[0].moveTo(0f, 0.2f)
        curves[0].lineTo(1f, 0.2f)
        curveCount = 1
        setPoint(0, 0.3f, 0.2f)
        pointCount = 1
        handleCount = 1
        setBar(0, 0f, 0f, 0.9f)
        // The second bar's place behind the count: a bar grows where it belongs.
        setBar(1, 0.4f, 0f, 0f)
        barCount = 1
        markers[0] = 0.1f
        markerCount = 1
    }

    private val bent = PlotFrame().apply {
        curves[0].moveTo(0f, 0.2f)
        curves[0].cubicTo(0.2f, 0.2f, 0.3f, 0.8f, 0.5f, 0.8f)
        curves[0].lineTo(1f, 0.6f)
        curves[1].moveTo(0f, 0f)
        curves[1].lineTo(1f, 1f)
        curveCount = 2
        setPoint(0, 0.7f, 0.8f)
        pointCount = 1
        handleCount = 1
        setBar(0, 0f, 0f, 0.5f)
        setBar(1, 0.4f, 0f, 0.6f)
        barCount = 2
        markers[0] = 0.3f
        markerCount = 1
        baseline = 0.5f
    }

    private val high = PlotFrame().apply {
        curves[0].moveTo(0f, 0.9f)
        curves[0].lineTo(1f, 0.9f)
        curveCount = 1
        setPoint(0, 0.5f, 0.9f)
        pointCount = 1
        handleCount = 1
        setBar(0, 0f, 0f, 0.1f)
        setBar(1, 0.4f, 0f, 0f)
        barCount = 1
        markers[0] = 0.6f
        markerCount = 1
    }

    private fun PlotFrame.setPoint(index: Int, x: Float, y: Float) {
        points[index * 2] = x
        points[index * 2 + 1] = y
    }

    private fun PlotFrame.setBar(index: Int, x: Float, base: Float, tip: Float) {
        bars[index * 3] = x
        bars[index * 3 + 1] = base
        bars[index * 3 + 2] = tip
    }

    /** A plot that glides to [target] whenever it changes and reads the glide's frame where a plot reads it: while drawing. */
    private fun ComposeUiTest.setPlot(from: PlotFrame = flat) {
        glide.snapTo(from)
        mainClock.autoAdvance = false
        setContent {
            val to = target.value
            LaunchedEffect(to) {
                if (to != null) glide.glideTo(to)
            }
            Box(
                Modifier.size(120.dp).drawBehind {
                    drawnHeight = glide.frame().pointY(0)
                    draws++
                },
            )
        }
        mainClock.advanceTimeByFrame()
    }

    private fun ComposeUiTest.glideTo(frame: PlotFrame) {
        runOnUiThread { target.value = frame }
    }

    /** Lets [millis] of the frozen clock pass, then copies the frame the glide shows into [seen]. */
    private fun ComposeUiTest.shownAfter(millis: Long): PlotFrame {
        if (millis > 0) mainClock.advanceTimeBy(millis)
        runOnUiThread { seen.set(glide.frame()) }
        return seen
    }

    /**
     * Waits until the plot has been drawn with its handle at [height]. A frame of the test's clock runs the glide and
     * invalidates the drawing; the drawing itself is the display's to ask for, which on a device happens on its next
     * frame, not inside the clock's step. Nothing here moves the frozen clock or composes anything.
     */
    private fun ComposeUiTest.awaitDrawn(height: Float, what: String) {
        try {
            waitUntil(timeoutMillis = DRAW_TIMEOUT_MILLIS) { abs(drawnHeight - height) <= TOLERANCE }
        } catch (timeout: ComposeTimeoutException) {
            fail("$what: the plot was not drawn with its handle at $height; it was last drawn with it at $drawnHeight")
        }
    }

    private fun assertNear(expected: Float, actual: Float, what: String, tolerance: Float = TOLERANCE) {
        assertTrue(abs(expected - actual) <= tolerance, "$what: $actual is not $expected")
    }

    private fun between(from: Float, to: Float, share: Float): Float = from + (to - from) * share

    /** The height of [frame]'s curve [curve] at [x]. */
    private fun heightAt(frame: PlotFrame, curve: Int, x: Float): Float = frame.curves[curve].toCurve().yAt(x)

    private fun assertSameFrame(expected: PlotFrame, actual: PlotFrame, what: String) {
        assertEquals(expected.curveCount, actual.curveCount, "$what: the curves drawn")
        for (curve in 0 until PlotFrame.MAX_CURVES) {
            assertEquals(expected.curves[curve].toCurve(), actual.curves[curve].toCurve(), "$what: curve $curve")
        }
        assertEquals(expected.points.toList(), actual.points.toList(), "$what: the points")
        assertEquals(expected.pointCount, actual.pointCount, "$what: the points drawn")
        assertEquals(expected.handleCount, actual.handleCount, "$what: the handles")
        assertEquals(expected.bars.toList(), actual.bars.toList(), "$what: the bars")
        assertEquals(expected.barCount, actual.barCount, "$what: the bars drawn")
        assertEquals(expected.markers.toList(), actual.markers.toList(), "$what: the markers")
        assertEquals(expected.markerCount, actual.markerCount, "$what: the markers drawn")
        assertEquals(expected.baseline, actual.baseline, "$what: the baseline")
    }

    @Test
    fun aGlideRestsOnTheFrameItWasGiven() = runComposeUiTest {
        setPlot()
        assertSameFrame(flat, shownAfter(0), "before any glide")
        awaitDrawn(0.2f, "before any glide")
    }

    @Test
    fun withAFrozenClockTheMiddleFrameLiesBetweenTheTwoShapes() = runComposeUiTest {
        setPlot()
        glideTo(bent)
        val middle = shownAfter(DURATION_MILLIS / 2)
        // The handle's way across tells how far the glide has come; every other part is as far.
        val share = (middle.pointX(0) - 0.3f) / (0.7f - 0.3f)
        assertTrue(share > 0.3f && share < 0.7f, "half the standard time is not about half the way: $share")
        assertNear(between(0.2f, 0.8f, share), middle.pointY(0), "the handle's height")
        assertNear(between(0.9f, 0.5f, share), middle.barTip(0), "the first bar's tip")
        assertEquals(2, middle.barCount, "the bar that is arriving is drawn while it grows")
        assertNear(0.4f, middle.barX(1), "the arriving bar stands where it belongs")
        assertNear(between(0f, 0.6f, share), middle.barTip(1), "the arriving bar's tip")
        assertNear(between(0.1f, 0.3f, share), middle.markers[0], "the marker")
        assertNear(between(0f, 0.5f, share), middle.baseline, "the baseline")
        // The curve: where the bend has its join the frame in between has one too, as far up as the glide has come.
        assertNear(between(0.2f, 0.8f, share), heightAt(middle, 0, 0.5f), "the curve at the bend's join", tolerance = 0.002f)
        for (step in 1 until 10) {
            val x = step / 10f
            val lower = minOf(heightAt(flat, 0, x), heightAt(bent, 0, x))
            val upper = maxOf(heightAt(flat, 0, x), heightAt(bent, 0, x))
            val height = heightAt(middle, 0, x)
            assertTrue(height >= lower - TOLERANCE && height <= upper + TOLERANCE, "the curve at $x leaves the two shapes: $height outside $lower…$upper")
        }
        assertTrue(heightAt(middle, 0, 0.5f) > 0.3f && heightAt(middle, 0, 0.5f) < 0.7f, "the middle frame is one of the two shapes")
        // A curve the first shape lacks grows out of its starting point.
        assertEquals(2, middle.curveCount)
        val second = middle.curves[1]
        assertNear(share, second.x(second.pointCount - 1), "the arriving curve's end across")
        assertNear(share, second.y(second.pointCount - 1), "the arriving curve's end up")
        awaitDrawn(middle.pointY(0), "in the middle of the glide")
        assertSameFrame(bent, shownAfter(DURATION_MILLIS), "after the standard time")
        awaitDrawn(0.8f, "after the glide")
    }

    /** Spec FR-044: a new jump during a glide continues from the shape then on screen, never from an old one. */
    @Test
    fun aNewTargetDuringAGlideContinuesFromTheFrameThenOnScreen() = runComposeUiTest {
        setPlot()
        glideTo(bent)
        val heightBefore = shownAfter(DURATION_MILLIS / 2).pointY(0)
        assertTrue(heightBefore > 0.35f && heightBefore < 0.65f, "the glide is not in its middle: $heightBefore")
        glideTo(high)
        // The frame in which the new target arrives: the old glide draws once more and hands the picture over as it is.
        mainClock.advanceTimeByFrame()
        val onScreen = PlotFrame().apply { set(shownAfter(0)) }
        val heightOnScreen = onScreen.pointY(0)
        assertTrue(
            heightOnScreen >= heightBefore - TOLERANCE && heightOnScreen <= between(heightBefore, 0.9f, 0.2f),
            "the picture jumped when the new target arrived: $heightOnScreen after $heightBefore",
        )
        // The first frames of the new glide: it sets out from what is on screen and never goes back.
        var last = -TOLERANCE
        repeat(2) {
            mainClock.advanceTimeByFrame()
            val now = shownAfter(0)
            val share = (now.pointY(0) - heightOnScreen) / (0.9f - heightOnScreen)
            assertTrue(share >= last && share <= 0.2f, "the new glide did not set out from the frame on screen: ${now.pointY(0)} after $heightOnScreen")
            last = share
        }
        val later = shownAfter(DURATION_MILLIS / 2)
        val share = (later.pointY(0) - heightOnScreen) / (0.9f - heightOnScreen)
        assertTrue(share > 0.3f && share < 0.8f, "the new glide is not on its way: $share")
        assertNear(between(onScreen.pointX(0), 0.5f, share), later.pointX(0), "the handle across, from where it was")
        assertNear(between(onScreen.barTip(0), 0.1f, share), later.barTip(0), "the first bar's tip, from where it was")
        assertNear(between(onScreen.barTip(1), 0f, share), later.barTip(1), "the leaving bar's tip, from where it was")
        assertEquals(2, later.barCount, "the bar that is leaving is drawn while it shrinks")
        assertNear(between(onScreen.markers[0], 0.6f, share), later.markers[0], "the marker, from where it was")
        assertNear(between(onScreen.baseline, 0f, share), later.baseline, "the baseline, from where it was")
        assertNear(between(heightAt(onScreen, 0, 0.5f), 0.9f, share), heightAt(later, 0, 0.5f), "the curve at the old bend's join", tolerance = 0.002f)
        assertSameFrame(high, shownAfter(DURATION_MILLIS), "after the standard time")
    }

    /** Spec FR-043: direct manipulation is shown at once, and the glide it interrupts does not move the picture again. */
    @Test
    fun snapToShowsItsTargetOnTheNextFrameAndEndsAGlide() = runComposeUiTest {
        setPlot()
        glideTo(bent)
        shownAfter(DURATION_MILLIS / 2)
        runOnUiThread { glide.snapTo(high) }
        assertSameFrame(high, shownAfter(0), "at once")
        mainClock.advanceTimeByFrame()
        awaitDrawn(0.9f, "after the snap")
        // The glide that was running has its remaining frames still to come: none of them is shown.
        repeat(6) {
            mainClock.advanceTimeByFrame()
            assertSameFrame(high, shownAfter(0), "while the interrupted glide runs out")
        }
        assertSameFrame(high, shownAfter(DURATION_MILLIS), "after the interrupted glide's time")
        awaitDrawn(0.9f, "after the interrupted glide's time")
    }

    /**
     * A snap alone redraws the plot: no frame of the clock, no composition and no glide stand behind the drawing, only
     * the snapshot state the glide writes and the draw phase reads.
     */
    @Test
    fun snapToAtRestRedrawsThePlot() = runComposeUiTest {
        setPlot()
        awaitDrawn(0.2f, "at rest")
        val drawsAtRest = draws
        runOnUiThread { glide.snapTo(bent) }
        awaitDrawn(0.8f, "after the snap")
        assertTrue(draws > drawsAtRest, "the plot was not drawn again after the snap")
        assertSameFrame(bent, shownAfter(0), "after the snap")
    }

    /** Spec FR-048: under reduce motion the new shape is shown at once. */
    @Test
    fun underReduceMotionGlideToJumps() = runComposeUiTest {
        glide.motion = TembraMotion(standardEasing = LinearEasing, reduceMotion = true)
        setPlot()
        glideTo(bent)
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertSameFrame(bent, shownAfter(0), "two frames after the jump")
        awaitDrawn(0.8f, "two frames after the jump")
        assertSameFrame(bent, shownAfter(DURATION_MILLIS / 2), "half the standard time later")
    }

    /** The frame a caller hands over is copied: the caller's own may be filled again at once. */
    @Test
    fun theGlideKeepsItsOwnCopyOfTheTarget() = runComposeUiTest {
        val scratch = PlotFrame().apply { set(bent) }
        setPlot()
        runOnUiThread {
            glide.snapTo(scratch)
            scratch.set(high)
        }
        assertSameFrame(bent, shownAfter(0), "after the caller's frame was filled again")
    }

    private companion object {
        const val TOLERANCE = 1e-4f

        /** How long a drawing may take to follow what invalidated it: many frames of any display. */
        const val DRAW_TIMEOUT_MILLIS = 2_000L

        /** The motion token's standard time. */
        val DURATION_MILLIS = TembraMotion().standardDuration.toLong()
    }
}
