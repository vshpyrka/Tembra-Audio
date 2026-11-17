package audio.tembra.core.curve

import kotlin.math.PI
import kotlin.math.hypot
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

    /** [curve] with every coordinate multiplied by [factor]: the unit fixtures at the size of a plot in pixels. */
    fun scaled(curve: Curve, factor: Float): Curve = build {
        moveTo(curve.x(0) * factor, curve.y(0) * factor)
        for (segment in 0 until curve.segmentCount) {
            val first = curve.startPoint(segment) + 1
            fun x(index: Int) = curve.x(first + index) * factor
            fun y(index: Int) = curve.y(first + index) * factor
            when (curve.kind(segment)) {
                SegmentKind.Line -> lineTo(x(0), y(0))
                SegmentKind.Quad -> quadTo(x(0), y(0), x(1), y(1))
                SegmentKind.Cubic -> cubicTo(x(0), y(0), x(1), y(1), x(2), y(2))
            }
        }
    }

    /**
     * The points of [curve] at [perSegment] + 1 evenly spaced fractions of every segment, as `x`, `y` pairs: the
     * curve itself as far as a test that measures distances to it is concerned.
     */
    fun sampled(curve: Curve, perSegment: Int): FloatArray {
        val points = FloatArray(curve.segmentCount * (perSegment + 1) * 2)
        for (segment in 0 until curve.segmentCount) {
            for (step in 0..perSegment) {
                curve.pointAt(segment, step.toFloat() / perSegment, points, (segment * (perSegment + 1) + step) * 2)
            }
        }
        return points
    }

    /** The distance from ([x], [y]) to the straight piece from ([ax], [ay]) to ([bx], [by]). */
    fun distanceToPiece(x: Float, y: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val vx = bx - ax
        val vy = by - ay
        val lengthSquared = vx * vx + vy * vy
        val along = if (lengthSquared > 0f) (((x - ax) * vx + (y - ay) * vy) / lengthSquared).coerceIn(0f, 1f) else 0f
        return hypot(x - (ax + vx * along), y - (ay + vy * along))
    }

    /** The distance from ([x], [y]) to the row of straight pieces through [points] (`x`, `y` pairs). */
    fun distanceToPieces(x: Float, y: Float, points: FloatArray): Float {
        var nearest = Float.POSITIVE_INFINITY
        var index = 0
        while (index + 3 < points.size) {
            nearest = minOf(nearest, distanceToPiece(x, y, points[index], points[index + 1], points[index + 2], points[index + 3]))
            index += 2
        }
        return nearest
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
