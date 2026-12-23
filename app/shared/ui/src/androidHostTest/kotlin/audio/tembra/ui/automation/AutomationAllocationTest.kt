package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.PanScale
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.curve.Bend
import audio.tembra.core.project.Beats
import audio.tembra.core.timeline.TimelineViewport
import java.lang.reflect.Method
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.collections.immutable.toPersistentList

/**
 * A lane frame and a drag frame allocate nothing (feature 015, contracts/automation-ui.md §3,
 * contracts/curve-toolkit-additions.md §4 "No allocation per frame"; spec FR-015, SC-006): what a lane's draw block
 * works out before it draws, [LaneFrame.write], run 10 000 times with a view that scrolls from call to call (a lane
 * frame while the timeline moves), with a point that moves from call to call (a drag frame), and with nothing changed
 * (a frame of a lane at rest), leaves the thread's allocated bytes where they were. The curve is the load project's
 * longest, 400 points (SC-006), half of its stretches bent.
 *
 * The drawing itself needs a canvas and is not measured here; it is `CurvePath.writeTo`, which `CurveAllocationTest`'s
 * toolkit already answers for, two `drawPath` calls and one call for the points. Two cases hold what is measured to
 * what a lane shows, so that the figures are a real frame's.
 *
 * The measuring is `CurveAllocationTest`'s: the JVM host only, `com.sun.management.ThreadMXBean` reached by name,
 * [WARM_UP] calls first (the frame's curves and places grow to their size on the first frames), the least of [ROUNDS]
 * measurements. Everything a frame is given is built before anything is measured.
 */
class AutomationAllocationTest {

    private val threads: Any = checkNotNull(
        Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null),
    ) { "This JVM has no thread management bean" }
    private val allocatedBytesOfThisThread: Method =
        Class.forName("com.sun.management.ThreadMXBean").getMethod("getCurrentThreadAllocatedBytes")

    /** What two readings of the meter with nothing between them differ by: the meter's own boxed result. */
    private val meterCost: Long = run {
        repeat(WARM_UP) { allocatedBytes() }
        var least = Long.MAX_VALUE
        repeat(ROUNDS) {
            val before = allocatedBytes()
            least = minOf(least, allocatedBytes() - before)
        }
        least
    }

    /** A point on every beat, its volume swinging between the fader's lowest figure and its top, every second stretch bent. */
    private val volume = curveOf(POINTS) { index -> AutomationPoint(Beats(index.toDouble()), volumeAt(index), if (index % 2 == 0 && index < POINTS - 1) Bend(0.25f, 0.8f) else null) }

    /** The same curve with one point of the view in each of [VARIANTS] other places: what a drag shows frame after frame. */
    private val dragged = Array(VARIANTS) { variant ->
        curveOf(POINTS) { index ->
            val point = volume.points[index]
            if (index == DRAGGED) point.copy(beats = Beats(DRAGGED - 0.4 + 0.8 * variant / VARIANTS), value = -40f + 46f * variant / VARIANTS) else point
        }
    }

    /** A view of sixteen bars at a phone's width, a whole beat further on in each: the same number of points in view. */
    private val scrolled = Array(VARIANTS) { variant -> viewport(scrollBeats = 40.25 + variant) }

    private val frame = LaneFrame().apply { measure(WIDTH, HEIGHT, INSET, REACH) }
    private var kept: Any? = null

    /** How many of the measured frames were written and not passed over as unchanged. */
    private var written = 0

    @Test
    fun theMeterSeesACallThatAllocates() {
        val allocated = allocatedBy { kept = FloatArray(1 + it % 2) }

        assertTrue(allocated >= CALLS * SMALLEST_OBJECT, "an array per call came to $allocated bytes in $CALLS calls")
    }

    @Test
    fun aLaneFrameAllocatesNothing() {
        written = 0
        assertAllocatesNothing("a frame of a lane whose view scrolls") { if (frame.write(volume, 0f, VolumeScale, scrolled[it % VARIANTS])) written++ }
        assertEquals(FRAMES, written, "every frame of a view that scrolls is written")

        frame.write(volume, 0f, VolumeScale, scrolled[0])
        written = 0
        assertAllocatesNothing("a frame of a lane at rest") { if (frame.write(volume, 0f, VolumeScale, scrolled[0])) written++ }
        assertEquals(0, written, "a lane at rest is written again")
    }

    @Test
    fun aDragFrameAllocatesNothing() {
        val view = scrolled[0]
        written = 0
        assertAllocatesNothing("a frame of a lane whose point is dragged") { if (frame.write(dragged[it % VARIANTS], 0f, VolumeScale, view)) written++ }
        assertEquals(FRAMES, written, "every frame of a drag is written")
    }

    @Test
    fun aFrameOfASettingWithoutACurveAllocatesNothing() {
        val view = scrolled[0]
        written = 0
        assertAllocatesNothing("a frame of a lane without a curve") { if (frame.write(null, (it % 100) - 50f, PanScale, view)) written++ }
        assertEquals(FRAMES, written, "every frame of a setting whose value moves is written")
    }

    /** What is measured is the lane's line: the part in view runs through the curve's own values, edge to edge. */
    @Test
    fun theFrameMeasuredHoldsTheCurveThroughItsValues() {
        val view = scrolled[3]
        assertTrue(frame.write(dragged[5], 0f, VolumeScale, view))
        val line = frame.curve.toCurve()
        assertNear(0f, line.x(0), "the line starts at the lane's leading edge")
        assertNear(WIDTH, line.x(line.pointCount - 1), "the line ends at the lane's trailing edge")
        for (step in 0..200) {
            val x = WIDTH * step / 200f
            val beats = view.beatsAt(x.toDouble())
            val expected = frame.rowOf(VolumeScale.travelOf(dragged[5].valueAt(beats, VolumeScale)))
            val row = frame.flipped(line.yAt(x))
            assertNear(expected, row, "the line at $x px (beat ${beats.value}) against the curve's value there")
        }
    }

    /** The points in view are the curve's, where the view shows them, and the travel keeps its inset. */
    @Test
    fun theFrameMeasuredHoldsThePointsInViewAndTheInset() {
        val view = scrolled[0]
        frame.write(volume, 0f, VolumeScale, view)
        // 16 bars of four beats at 1080 px: 16.875 px a beat; the reach adds the points just beyond each edge.
        val first = volume.points.indexOfFirst { view.xOf(it.beats) >= -REACH }
        val last = volume.points.indexOfLast { view.xOf(it.beats) <= WIDTH + REACH }
        assertEquals(first, frame.firstPoint, "the first point in view")
        assertEquals(last - first + 1, frame.pointCount, "the points in view")
        for (index in 0 until frame.pointCount) {
            val point = volume.points[first + index]
            assertNear(view.xOf(point.beats).toFloat(), frame.pointX(index), "point ${first + index} across the lane")
            assertNear(frame.rowOf(VolumeScale.travelOf(point.value)), frame.pointY(index), "point ${first + index} up the lane")
        }
        for (scale in listOf<SettingScale>(VolumeScale, PanScale)) {
            assertNear(INSET, frame.rowOf(scale.travelOf(scale.range.endInclusive)), "the highest value of $scale lies the inset under the lane's top")
            assertNear(HEIGHT - INSET, frame.rowOf(scale.travelOf(scale.range.start)), "the lowest value of $scale lies the inset above the lane's foot")
        }
    }

    /** [actual] is within half a pixel of [expected]. */
    private fun assertNear(expected: Float, actual: Float, what: String) {
        assertTrue(abs(actual - expected) <= HALF_A_PIXEL, "$what: $actual, expected $expected")
    }

    private fun curveOf(count: Int, point: (Int) -> AutomationPoint): AutomationCurve = AutomationCurve(on = true, points = List(count, point).toPersistentList())

    /** From the fader's lowest figure to its top; never silence, whose travel the taper does not give back (its last 2 % are silent). */
    private fun volumeAt(index: Int): Float = when (index % 8) {
        0 -> -60f
        4 -> 6f
        else -> -48f + 6f * (index % 8)
    }

    private fun viewport(scrollBeats: Double): TimelineViewport =
        TimelineViewport(pixelsPerBeat = WIDTH / (VISIBLE_BEATS * DENSITY), scrollBeats = Beats(scrollBeats), widthPx = WIDTH.toDouble(), densityScale = DENSITY, projectLengthBeats = Beats(POINTS.toDouble()))

    private fun allocatedBytes(): Long = allocatedBytesOfThisThread.invoke(threads) as Long

    /** The bytes [CALLS] calls of [call] allocate on this thread, once it is warm, without the meter's own. */
    private inline fun allocatedBy(call: (Int) -> Unit): Long {
        for (index in 0 until WARM_UP) call(index)
        var least = Long.MAX_VALUE
        for (round in 0 until ROUNDS) {
            val before = allocatedBytes()
            for (index in 0 until CALLS) call(index)
            least = minOf(least, allocatedBytes() - before)
        }
        return least - meterCost
    }

    private inline fun assertAllocatesNothing(what: String, call: (Int) -> Unit) {
        val allocated = allocatedBy(call)
        assertTrue(allocated <= METER_SLACK, "$what allocated $allocated bytes in $CALLS calls")
    }

    private companion object {
        const val CALLS = 10_000
        const val WARM_UP = 20_000
        const val ROUNDS = 5

        /** Every call a measurement makes, the warm-up's among them. */
        const val FRAMES = WARM_UP + ROUNDS * CALLS

        /** The least an object takes on the JVM, in bytes: what one allocation per call would add to every call. */
        const val SMALLEST_OBJECT = 16L

        /** The bytes a measurement may differ by on account of the meter itself: one small object in ten thousand calls. */
        const val METER_SLACK = 64L

        /** The load project's longest curve (spec SC-006), and the point of it a drag moves, which is in every view here. */
        const val POINTS = 400
        const val DRAGGED = 70
        const val VARIANTS = 16

        /** A lane of 411 by 168 dp at a density of 2.625, with its inset of 12 dp and a touch's reach of 22 dp. */
        const val DENSITY = 2.625
        const val WIDTH = 1080f
        const val HEIGHT = 441f
        const val INSET = 31.5f
        const val REACH = 57.75f
        const val VISIBLE_BEATS = 64.0

        const val HALF_A_PIXEL = 0.5f
    }
}
