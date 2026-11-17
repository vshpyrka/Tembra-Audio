package audio.tembra.core.curve

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.tan
import kotlin.random.Random

/**
 * The curves the toolkit's tests share (contracts/curve-toolkit.md, Figures). Their coordinates are literals, so an
 * expected value computed from them is the same number on the JVM and on the simulator.
 */
internal object CurveFixtures {

    /** The handle length of a quarter circle of radius one built from one cubic segment: `4/3·tan(π/8)`. */
    val QuarterCircleHandle: Float = (4.0 / 3.0 * tan(PI / 8.0)).toFloat()

    fun build(block: MutableCurve.() -> Unit): Curve = MutableCurve().apply(block).toCurve()

    fun line(): Curve = build {
        moveTo(0f, 0f)
        lineTo(1f, 0.5f)
    }

    fun quad(): Curve = build {
        moveTo(0f, 0f)
        quadTo(0.5f, 1f, 1f, 0f)
    }

    fun cubic(): Curve = build {
        moveTo(0f, 0f)
        cubicTo(0.25f, 1f, 0.75f, -0.5f, 1f, 0.5f)
    }

    /** A straight rise, a rounded knee and a gentler rise: the shape of a compressor's curve. */
    fun knee(): Curve = build {
        moveTo(0f, 0f)
        lineTo(0.4f, 0.4f)
        quadTo(0.5f, 0.5f, 0.6f, 0.55f)
        lineTo(1f, 0.65f)
    }

    /** One segment of each kind, from left to right. */
    fun mixed(): Curve = build {
        moveTo(0f, 0.2f)
        lineTo(0.2f, 0.6f)
        cubicTo(0.3f, 0.8f, 0.45f, 0.1f, 0.6f, 0.3f)
        quadTo(0.8f, 0.9f, 1f, 0.4f)
    }

    /** A cubic segment that crosses itself, so it does not run from left to right. */
    fun loop(): Curve = build {
        moveTo(0f, 0f)
        cubicTo(1.2f, 1f, -0.2f, 1f, 1f, 0f)
    }

    /** A quarter circle of [radius] around the origin, from the x axis to the y axis, as one cubic segment. */
    fun quarterCircle(radius: Float): Curve = build {
        val handle = QuarterCircleHandle * radius
        moveTo(radius, 0f)
        cubicTo(radius, handle, handle, radius, 0f, radius)
    }

    fun leftToRight(): List<Curve> = listOf(line(), quad(), cubic(), knee(), mixed())

    fun all(): List<Curve> = leftToRight() + loop() + quarterCircle(1f)

    /**
     * A curve of [segments] segments of random kinds with its points in the unit square. With [leftToRight] every
     * point lies to the right of the one before it.
     */
    fun random(random: Random, segments: Int, leftToRight: Boolean = false): Curve = build {
        var x = if (leftToRight) 0f else random.nextFloat()
        fun nextX(): Float {
            x = if (leftToRight) x + 0.02f + random.nextFloat() * 0.1f else random.nextFloat()
            return x
        }
        moveTo(x, random.nextFloat())
        repeat(segments) {
            when (SegmentKind.entries[random.nextInt(SegmentKind.entries.size)]) {
                SegmentKind.Line -> lineTo(nextX(), random.nextFloat())
                SegmentKind.Quad -> quadTo(nextX(), random.nextFloat(), nextX(), random.nextFloat())
                SegmentKind.Cubic ->
                    cubicTo(nextX(), random.nextFloat(), nextX(), random.nextFloat(), nextX(), random.nextFloat())
            }
        }
    }

    /** The larger side of the box around the curve's points: the "size" the figures' tolerances are fractions of. */
    fun sizeOf(curve: Curve): Float {
        var left = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        for (point in 0 until curve.pointCount) {
            left = minOf(left, curve.x(point))
            right = maxOf(right, curve.x(point))
            top = minOf(top, curve.y(point))
            bottom = maxOf(bottom, curve.y(point))
        }
        return max(right - left, bottom - top)
    }
}
