package audio.tembra.core.curve

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * An immutable run of straight, quadratic and cubic Bézier segments joined end to end (spec FR-039 to FR-041;
 * contracts/curve-toolkit.md §A). It knows points, handles and curves and nothing about sound, effects or drawing.
 *
 * A curve is built by [MutableCurve.toCurve] and never changes. Two curves with the same segments and points are
 * equal. Its points are addressed by their index in the row of all points, handles included: the start point is 0,
 * [startPoint] and [endPoint] give a segment's ends and its handles lie between them. Every member that takes an
 * `into` argument writes its result there and allocates nothing, so it may run every frame.
 *
 * Methods after "A Primer on Bézier Curves" (Pomax).
 */
class Curve internal constructor(private val kinds: ByteArray, private val coords: FloatArray) {

    /** The index of each segment's start point, and of the curve's last point after them. */
    private val starts = IntArray(kinds.size + 1)

    /** Whether the curve runs from left to right: no point, handles included, lies to the left of the one before it. */
    val isLeftToRight: Boolean

    init {
        var point = 0
        for (segment in kinds.indices) {
            starts[segment] = point
            point += SegmentKind.of(kinds[segment]).pointCount
        }
        starts[kinds.size] = point
        var ordered = true
        var index = 2
        while (index < coords.size) {
            if (coords[index] < coords[index - 2]) ordered = false
            index += 2
        }
        isLeftToRight = ordered
    }

    /** The number of segments. */
    val segmentCount: Int get() = kinds.size

    /** The number of points, handles included: the start point and every segment's own points. */
    val pointCount: Int get() = coords.size / 2

    /** The kind of [segment]. */
    fun kind(segment: Int): SegmentKind = SegmentKind.of(kinds[segment])

    /** The horizontal position of [point]. */
    fun x(point: Int): Float = coords[point * 2]

    /** The vertical position of [point]. */
    fun y(point: Int): Float = coords[point * 2 + 1]

    /** The index of the point [segment] starts at; the end point of the segment before it. */
    fun startPoint(segment: Int): Int {
        checkSegment(segment)
        return starts[segment]
    }

    /** The index of the point [segment] ends at; its handles are the points between [startPoint] and this one. */
    fun endPoint(segment: Int): Int {
        checkSegment(segment)
        return starts[segment + 1]
    }

    /**
     * Writes the point at the fraction [t] of [segment] to `into[offset]` and `into[offset + 1]`, by de Casteljau's
     * repeated interpolation. A fraction outside `0..1` is held at the nearer end, and both ends are the segment's
     * own points exactly.
     */
    fun pointAt(segment: Int, t: Float, into: FloatArray, offset: Int = 0) {
        checkSegment(segment)
        into[offset] = valueAt(segment, t, X)
        into[offset + 1] = valueAt(segment, t, Y)
    }

    /** The point at the fraction [t] of [segment] as a value, for tests and tools; it allocates. */
    fun pointAt(segment: Int, t: Float): CurvePoint {
        checkSegment(segment)
        return CurvePoint(valueAt(segment, t, X), valueAt(segment, t, Y))
    }

    /**
     * The height of a curve that runs from left to right at the horizontal position [x]: the segment is found by
     * binary search on the segments' end points and the fraction by [BISECTION_STEPS] bisection steps on the
     * segment's `x`, which only grows. Left of the curve the height is that of its start and right of it that of its
     * end; at a vertical step it is the height before the step. A curve with no segments has the height of its one
     * point, an empty one `NaN`.
     *
     * @throws IllegalStateException when the curve does not run from left to right ([isLeftToRight])
     */
    fun yAt(x: Float): Float {
        check(isLeftToRight) { "The height at a position needs a curve that runs from left to right" }
        if (kinds.isEmpty()) return if (coords.isEmpty()) Float.NaN else coords[Y]
        val segment = segmentAt(x)
        return valueAt(segment, fractionAt(segment, x), Y)
    }

    /**
     * Writes the direction of travel at the fraction [t] of [segment], a vector of length one, to `into[offset]` and
     * `into[offset + 1]`: the normalised derivative. Where the derivative vanishes because a handle lies on its
     * point, the direction is the one the curve has next to that fraction; a segment of no length has none and gives
     * zeros.
     */
    fun directionAt(segment: Int, t: Float, into: FloatArray, offset: Int = 0) {
        checkSegment(segment)
        val kind = SegmentKind.of(kinds[segment])
        val at = starts[segment] * 2
        val fraction = t.coerceIn(0f, 1f)
        var dx = kind.derivativeAt(coords, at + X, fraction)
        var dy = kind.derivativeAt(coords, at + Y, fraction)
        if (dx == 0f && dy == 0f) {
            // Next to a vanishing derivative the curve moves along its second derivative: forwards after the fraction,
            // and so backwards along it when the fraction is the segment's end.
            val sign = if (fraction >= 1f) -1f else 1f
            dx = sign * kind.secondDerivativeAt(coords, at + X, fraction)
            dy = sign * kind.secondDerivativeAt(coords, at + Y, fraction)
        }
        if (dx == 0f && dy == 0f) {
            val end = starts[segment + 1] * 2
            dx = coords[end + X] - coords[at + X]
            dy = coords[end + Y] - coords[at + Y]
        }
        val length = hypot(dx, dy)
        into[offset] = if (length > 0f) dx / length else 0f
        into[offset + 1] = if (length > 0f) dy / length else 0f
    }

    /**
     * Splits the curve at the fraction [t] of [segment] into two parts that together are the same shape: [left]
     * receives the curve up to the cut and [right] the curve from it, each replacing what it held. The cut segment
     * becomes two segments of its own kind (de Casteljau's construction), and [left] ends on the very point [right]
     * starts with. A fraction outside `0..1` is held at the nearer end, which leaves one part ending or starting
     * with a segment of no length.
     */
    fun split(segment: Int, t: Float, left: MutableCurve, right: MutableCurve) {
        checkSegment(segment)
        require(left !== right) { "The two parts need a curve each" }
        val kind = SegmentKind.of(kinds[segment])
        val at = starts[segment] * 2
        val fraction = t.coerceIn(0f, 1f)
        left.moveTo(coords[X], coords[Y])
        left.append(kinds, coords, 0, segment, 0, starts[segment])
        left.appendPart(kind, coords, at, 0f, fraction)
        right.moveTo(coords[at + X], coords[at + Y])
        right.appendPart(kind, coords, at, fraction, 1f)
        right.append(kinds, coords, segment + 1, kinds.size, starts[segment + 1], starts[kinds.size])
    }

    /**
     * Writes the part of a curve that runs from left to right between the horizontal positions [fromX] and [toX]
     * (in either order) to [into], replacing what it held: the same shape as that stretch, with the segments it
     * crosses kept and the two at its ends cut at the fractions [yAt] finds. A position outside the curve is held at
     * the curve's nearer end, so a span across the whole curve gives the curve itself.
     *
     * @throws IllegalStateException when the curve does not run from left to right ([isLeftToRight])
     */
    fun slice(fromX: Float, toX: Float, into: MutableCurve) {
        check(isLeftToRight) { "The part between two positions needs a curve that runs from left to right" }
        into.reset()
        if (coords.isEmpty()) return
        into.moveTo(coords[X], coords[Y])
        if (kinds.isEmpty()) return
        val first = segmentAt(min(fromX, toX))
        val last = segmentAt(max(fromX, toX))
        val firstFraction = fractionAt(first, min(fromX, toX))
        val lastFraction = fractionAt(last, max(fromX, toX))
        if (first == last) {
            into.appendPart(SegmentKind.of(kinds[first]), coords, starts[first] * 2, firstFraction, lastFraction)
        } else {
            into.appendPart(SegmentKind.of(kinds[first]), coords, starts[first] * 2, firstFraction, 1f)
            into.append(kinds, coords, first + 1, last, starts[first + 1], starts[last])
            into.appendPart(SegmentKind.of(kinds[last]), coords, starts[last] * 2, 0f, lastFraction)
        }
    }

    /**
     * Writes the curve's bounding box to [into]: its end points and the places where it turns, which are the roots of
     * each segment's derivative (one for a quadratic segment, the quadratic formula for a cubic one). The box is
     * tight: handles that lie outside the curve do not widen it. A curve with no segments has the box of its one
     * point, an empty one a box of zeros.
     */
    fun bounds(into: CurveBounds) {
        if (coords.isEmpty()) {
            into.set(0f, 0f, 0f, 0f)
            return
        }
        into.set(coords[X], coords[Y], coords[X], coords[Y])
        for (segment in kinds.indices) {
            val end = starts[segment + 1] * 2
            into.includeX(coords[end + X])
            into.includeY(coords[end + Y])
            includeTurns(segment, X, into)
            includeTurns(segment, Y, into)
        }
    }

    override fun equals(other: Any?): Boolean =
        this === other || other is Curve && kinds.contentEquals(other.kinds) && coords.contentEquals(other.coords)

    override fun hashCode(): Int = kinds.contentHashCode() * 31 + coords.contentHashCode()

    /** The curve as a path reads: `Curve(M 0.0,0.0 L 1.0,0.5 Q 2.0,2.0 3.0,1.0)`. */
    override fun toString(): String = buildString {
        append("Curve(")
        if (coords.isNotEmpty()) append("M ").append(coords[X]).append(',').append(coords[Y])
        for (segment in kinds.indices) {
            val letter = when (SegmentKind.of(kinds[segment])) {
                SegmentKind.Line -> 'L'
                SegmentKind.Quad -> 'Q'
                SegmentKind.Cubic -> 'C'
            }
            append(' ').append(letter)
            for (point in starts[segment] + 1..starts[segment + 1]) {
                append(' ').append(coords[point * 2 + X]).append(',').append(coords[point * 2 + Y])
            }
        }
        append(')')
    }

    /** Makes [target] a copy of this curve. */
    internal fun copyInto(target: MutableCurve) {
        target.assign(kinds, coords, kinds.size, coords.size / 2)
    }

    /** One axis of the point at the fraction [t] of [segment], exact at both ends. */
    private fun valueAt(segment: Int, t: Float, axis: Int): Float = when {
        t <= 0f -> coords[starts[segment] * 2 + axis]
        t >= 1f -> coords[starts[segment + 1] * 2 + axis]
        else -> SegmentKind.of(kinds[segment]).valueAt(coords, starts[segment] * 2 + axis, t)
    }

    /** The first segment whose end lies at or to the right of [x], the last one when none does: a binary search. */
    private fun segmentAt(x: Float): Int {
        var low = 0
        var high = kinds.size - 1
        while (low < high) {
            val middle = (low + high) ushr 1
            if (coords[starts[middle + 1] * 2] < x) low = middle + 1 else high = middle
        }
        return low
    }

    /** The fraction of [segment] at which its horizontal position is [x], by bisection; `0` or `1` outside it. */
    private fun fractionAt(segment: Int, x: Float): Float {
        val at = starts[segment] * 2
        val startX = coords[at]
        val endX = coords[starts[segment + 1] * 2]
        if (x <= startX) return 0f
        if (x >= endX) return 1f
        val kind = SegmentKind.of(kinds[segment])
        if (kind == SegmentKind.Line) return (x - startX) / (endX - startX)
        var low = 0f
        var high = 1f
        repeat(BISECTION_STEPS) {
            val middle = (low + high) * 0.5f
            if (kind.valueAt(coords, at, middle) < x) low = middle else high = middle
        }
        return (low + high) * 0.5f
    }

    /** Widens [into] to the places inside [segment] where it turns on one axis: the roots of its derivative. */
    private fun includeTurns(segment: Int, axis: Int, into: CurveBounds) {
        val kind = SegmentKind.of(kinds[segment])
        val at = starts[segment] * 2 + axis
        when (kind) {
            SegmentKind.Line -> Unit
            SegmentKind.Quad -> {
                // The derivative is linear in the fraction: (p1 − p0) + t·(p0 − 2·p1 + p2).
                val turn = (coords[at] - coords[at + 2]) / (coords[at] - 2f * coords[at + 2] + coords[at + 4])
                includeTurn(kind, at, turn, axis, into)
            }
            SegmentKind.Cubic -> {
                // A third of the derivative is a·t² + b·t + c.
                val a = coords[at + 6] - coords[at] + 3f * (coords[at + 2] - coords[at + 4])
                val b = 2f * (coords[at] - 2f * coords[at + 2] + coords[at + 4])
                val c = coords[at + 2] - coords[at]
                val discriminant = b * b - 4f * a * c
                if (discriminant >= 0f) {
                    // The quadratic formula in the form that never subtracts two nearly equal numbers. When `a` is
                    // zero the first root is infinite or not a number and the second is the linear root; a root that
                    // is not inside the segment is dropped either way.
                    val q = -0.5f * (b + (if (b < 0f) -1f else 1f) * sqrt(discriminant))
                    includeTurn(kind, at, q / a, axis, into)
                    includeTurn(kind, at, c / q, axis, into)
                }
            }
        }
    }

    private fun includeTurn(kind: SegmentKind, at: Int, t: Float, axis: Int, into: CurveBounds) {
        if (t > 0f && t < 1f) {
            val value = kind.valueAt(coords, at, t)
            if (axis == X) into.includeX(value) else into.includeY(value)
        }
    }

    private fun checkSegment(segment: Int) {
        if (segment < 0 || segment >= kinds.size) {
            throw IndexOutOfBoundsException("No segment $segment in a curve of ${kinds.size}")
        }
    }

    private companion object {
        /** The offsets of a point's two coordinates in the interleaved array. */
        const val X = 0
        const val Y = 1

        /** Bisection steps of [yAt]: the fraction is found to 2⁻²⁴, the resolution of a `Float` in `0..1`. */
        const val BISECTION_STEPS = 24
    }
}
