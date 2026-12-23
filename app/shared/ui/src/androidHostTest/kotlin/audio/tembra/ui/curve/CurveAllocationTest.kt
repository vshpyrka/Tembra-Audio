package audio.tembra.ui.curve

import audio.tembra.core.curve.Bend
import audio.tembra.core.curve.BendPair
import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.CurveBounds
import audio.tembra.core.curve.CurveMorph
import audio.tembra.core.curve.CurveNearest
import audio.tembra.core.curve.HandleLimit
import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.curve.ThinPoints
import audio.tembra.core.curve.ThroughPoints
import java.lang.reflect.Method
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * No call of the curve toolkit that a plot makes every frame allocates (spec FR-039, FR-041; contracts/curve-toolkit.md
 * §A, Figures: "no per-frame call allocates"): 10 000 calls of every member that writes `into` a caller's scratch, and
 * of the members that change a curve in place, leave the thread's allocated bytes where they were.
 *
 * Runs on the JVM host only, where `com.sun.management.ThreadMXBean` counts the bytes a thread has allocated. The
 * Android class path this lane compiles against does not carry that interface, so it is reached by name. Each member
 * is called [WARM_UP] times first, so class loading and the compiler's own work are over, and the least of [ROUNDS]
 * measurements counts. The test uses the toolkit from another module, as the plots do, so it also holds the public
 * surface to what they need.
 */
class CurveAllocationTest {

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

    private val curve: Curve = MutableCurve().apply {
        moveTo(0f, 0.2f)
        lineTo(0.2f, 0.6f)
        cubicTo(0.3f, 0.8f, 0.45f, 0.1f, 0.6f, 0.3f)
        quadTo(0.8f, 0.9f, 1f, 0.4f)
    }.toCurve()

    /** The same shape at the size of a plot in pixels, where a tolerance of a quarter pixel means many pieces. */
    private val plotSized: Curve = MutableCurve().apply {
        moveTo(0f, 80f)
        lineTo(80f, 240f)
        cubicTo(120f, 320f, 180f, 40f, 240f, 120f)
        quadTo(320f, 360f, 400f, 160f)
    }.toCurve()

    private val knee: Curve = MutableCurve().apply {
        moveTo(0f, 0f)
        lineTo(0.4f, 0.4f)
        quadTo(0.5f, 0.5f, 0.6f, 0.55f)
        lineTo(1f, 0.65f)
    }.toCurve()

    private val morph = CurveMorph.prepare(curve, knee)
    private val limit = HandleLimit.box(0f, 0f, 1f, 1f)
        .then(HandleLimit.between(0.1f, 0.9f))
        .then(HandleLimit.snap(floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f), horizontal = false))
        .then(HandleLimit.axis(horizontal = true, at = 0.5f))
    private val xs = FloatArray(64) { it / 63f }
    private val ys = FloatArray(64) { (it * 37 % 64) / 63f }

    private val point = FloatArray(2)
    private val bounds = CurveBounds()
    private val nearest = CurveNearest()
    private val first = MutableCurve()
    private val second = MutableCurve()
    private var sum = 0f
    private var kept: Any? = null

    private fun allocatedBytes(): Long = allocatedBytesOfThisThread.invoke(threads) as Long

    /** A fraction from 0 to 1 that differs from call to call. */
    private fun fraction(call: Int): Float = (call % 101) / 100f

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

    private inline fun assertAllocatesNothing(member: String, call: (Int) -> Unit) {
        val allocated = allocatedBy(call)
        assertTrue(allocated <= METER_SLACK, "$member allocated $allocated bytes in $CALLS calls")
    }

    @Test
    fun theMeterSeesACallThatAllocates() {
        val allocated = allocatedBy { kept = curve.pointAt(1, fraction(it)) }

        assertTrue(allocated >= CALLS * SMALLEST_OBJECT, "a point per call came to $allocated bytes in $CALLS calls")
    }

    @Test
    fun readingACurveAllocatesNothing() {
        assertAllocatesNothing("Curve.pointAt") { curve.pointAt(it % 3, fraction(it), point) }
        assertAllocatesNothing("Curve.directionAt") { curve.directionAt(it % 3, fraction(it), point) }
        assertAllocatesNothing("Curve.yAt") { sum += curve.yAt(fraction(it)) }
        assertAllocatesNothing("Curve's points and kinds") {
            sum += curve.x(it % 7) + curve.y(it % 7) + curve.kind(it % 3).pointCount + curve.startPoint(it % 3) + curve.endPoint(it % 3)
        }
        assertAllocatesNothing("Curve.bounds") { curve.bounds(bounds) }
        assertAllocatesNothing("Curve.nearest") { curve.nearest(fraction(it), fraction(it * 7), nearest) }
    }

    @Test
    fun cuttingACurveAllocatesNothing() {
        assertAllocatesNothing("Curve.split") { curve.split(it % 3, fraction(it), first, second) }
        assertAllocatesNothing("Curve.slice") { curve.slice(fraction(it) * 0.5f, 0.5f + fraction(it * 3) * 0.5f, first) }
        assertAllocatesNothing("Curve.flatten") { plotSized.flatten(0.05f + fraction(it), first) }
    }

    @Test
    fun theCurveBetweenTwoCurvesAllocatesNothing() {
        assertAllocatesNothing("CurveMorph.at") { morph.at(fraction(it), first) }
    }

    @Test
    fun limitingAPositionAllocatesNothing() {
        assertAllocatesNothing("HandleLimit.apply") { limit.apply(fraction(it) * 2f - 0.5f, fraction(it * 3), point) }
        first.set(curve)
        assertAllocatesNothing("MutableCurve.movePoint") { first.movePoint(it % 7, fraction(it), fraction(it * 3), limit) }
    }

    @Test
    fun buildingAndChangingACurveAllocatesNothing() {
        assertAllocatesNothing("MutableCurve's segments") {
            first.reset()
            first.moveTo(0f, fraction(it))
            first.lineTo(0.2f, 0.6f)
            first.quadTo(0.3f, 0.8f, 0.5f, fraction(it))
            first.cubicTo(0.6f, 0.1f, 0.8f, 0.9f, 1f, 0.4f)
            sum += first.x(it % 7) + first.y(it % 7) + first.kind(it % 3).pointCount + first.endPoint(it % 3)
            if (first.isLeftToRight) sum += 1f
        }
        assertAllocatesNothing("MutableCurve.set") {
            first.set(curve)
            second.set(first)
        }
        assertAllocatesNothing("MutableCurve.smoothJoin") { first.smoothJoin(1 + it % 2) }
        assertAllocatesNothing("MutableCurve.mould") {
            first.set(curve)
            if (first.mould(1 + it % 2, 0.1f + fraction(it) * 0.8f, fraction(it * 3), fraction(it * 7))) sum += 1f
        }
    }

    /** Feature 015 (contracts/curve-toolkit-additions.md §1): a lane reads and cuts a stretch's bend in every frame of a drag. */
    @Test
    fun readingAndCuttingABendAllocatesNothing() {
        val bend = Bend(0.8f, 0.15f)
        val parts = BendPair()
        assertAllocatesNothing("Bend.at") { sum += bend.at(fraction(it)) + bend.handle }
        assertAllocatesNothing("Bend.split into a pair") {
            bend.split(fraction(it), parts)
            sum += parts.leftX + parts.rightY
        }
        first.reset()
        first.moveTo(0f, 0f)
        assertAllocatesNothing("MutableCurve.bendTo") {
            if (it % 64 == 0) {
                first.reset()
                first.moveTo(0f, 0f)
            }
            first.bendTo(1f + it % 64, fraction(it), bend)
        }
    }

    @Test
    fun aCurveThroughPointsAllocatesNothing() {
        assertAllocatesNothing("ThroughPoints.smooth") { ThroughPoints.smooth(xs, ys, 3 + it % 62, first) }
        assertAllocatesNothing("ThroughPoints.monotone") { ThroughPoints.monotone(xs, ys, 3 + it % 62, second) }
    }

    /** Feature 015 (contracts/curve-toolkit-additions.md §2): a run is thinned on the caller's arrays with a stack the thinning keeps. */
    @Test
    fun thinningARunAllocatesNothingAfterItsFirstUse() {
        val thin = ThinPoints()
        val keep = BooleanArray(xs.size)
        // The first use makes the stack for a run of this length; every later one, shorter or as long, reuses it.
        thin.within(xs, ys, xs.size, 0.009f, keep)
        assertAllocatesNothing("ThinPoints.within") { sum += thin.within(xs, ys, 3 + it % 62, 0.002f + fraction(it) * 0.05f, keep) }
        assertAllocatesNothing("ThinPoints.within a part") { sum += thin.within(xs, ys, 8, 40 + it % 24, 0.009f, keep) }
        assertAllocatesNothing("ThinPoints.atMost") { sum += thin.atMost(xs, ys, 0, 63, 0.009f, 16, keep) }
    }

    private companion object {
        const val CALLS = 10_000
        const val WARM_UP = 20_000
        const val ROUNDS = 5

        /** The least an object takes on the JVM, in bytes: what one allocation per call would add to every call. */
        const val SMALLEST_OBJECT = 16L

        /**
         * The bytes a measurement may differ by on account of the meter itself, whose boxed result the compiler may
         * or may not keep. One small object in ten thousand calls; an allocation per call comes to 160 000.
         */
        const val METER_SLACK = 64L
    }
}
