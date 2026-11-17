package audio.tembra.core.curve

import kotlin.math.ceil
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

    /** The larger side of the box around every point, handles included: the scale [nearest] searches at. */
    private val size: Float

    init {
        var point = 0
        for (segment in kinds.indices) {
            starts[segment] = point
            point += SegmentKind.of(kinds[segment]).pointCount
        }
        starts[kinds.size] = point
        var ordered = true
        var left = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        var index = 0
        while (index < coords.size) {
            if (index > 0 && coords[index] < coords[index - 2]) ordered = false
            left = min(left, coords[index + X])
            right = max(right, coords[index + X])
            top = min(top, coords[index + Y])
            bottom = max(bottom, coords[index + Y])
            index += 2
        }
        isLeftToRight = ordered
        size = if (coords.isEmpty()) 0f else max(right - left, bottom - top)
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

    /**
     * Writes the point of the curve nearest to ([x], [y]) to [into], with its segment, fraction and distance: what a
     * touch needs to know. Each segment whose box of points lies farther than the best found so far is skipped; the
     * others are searched as straight pieces close enough to the curve to tell its stretches apart, then the best
     * piece's neighbourhood is narrowed by comparing five fractions at a time until it spans less than
     * [REFINED_INTERVAL] of the segment. The point found is within a thousandth of the curve's size of the true
     * nearest. A curve with no segments gives its one point on segment `-1`, an empty one nothing at an infinite
     * distance.
     */
    fun nearest(x: Float, y: Float, into: CurveNearest) {
        into.clear()
        if (coords.isEmpty()) return
        if (kinds.isEmpty()) {
            into.set(CurveNearest.NO_SEGMENT, 0f, coords[X], coords[Y], hypot(x - coords[X], y - coords[Y]))
            return
        }
        for (segment in kinds.indices) nearestOn(segment, x, y, into)
    }

    /**
     * Writes the curve as straight pieces to [into], replacing what it held: a row of line segments from the curve's
     * start to its end that never leaves the curve, nor the curve it, by more than [tolerance] in the curve's own
     * units. Each curved segment is halved again and again until both handles of a part lie within the tolerance of
     * the part's chord, which bounds the whole part; a straight segment is one piece. The halving keeps its pending
     * parts in [into]'s own scratch storage, so a call allocates nothing once [into] has grown. A part is halved at
     * most [MAX_HALVINGS] times.
     *
     * @throws IllegalArgumentException when [tolerance] is not greater than zero
     */
    fun flatten(tolerance: Float, into: MutableCurve) {
        require(tolerance > 0f) { "A tolerance is a distance greater than zero: $tolerance" }
        into.reset()
        if (coords.isEmpty()) return
        into.moveTo(coords[X], coords[Y])
        val pending = into.work((MAX_HALVINGS + 1) * PENDING_PART)
        for (segment in kinds.indices) {
            val at = starts[segment] * 2
            when (val kind = SegmentKind.of(kinds[segment])) {
                SegmentKind.Line -> into.lineTo(coords[at + 2 + X], coords[at + 2 + Y])
                SegmentKind.Quad, SegmentKind.Cubic -> {
                    // Halving works on cubic parts; a quadratic segment is exactly a cubic one.
                    kind.raise(coords, at + X, pending, X)
                    kind.raise(coords, at + Y, pending, Y)
                    flattenPending(pending, tolerance * tolerance, into)
                }
            }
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

    /**
     * Writes this curve as cubic segments to [into], replacing what it held: the same shape, since a straight and a
     * quadratic segment are each exactly a cubic one.
     */
    internal fun raiseTo(into: MutableCurve) {
        into.reset()
        if (coords.isEmpty()) return
        into.moveTo(coords[X], coords[Y])
        for (segment in kinds.indices) into.appendRaised(SegmentKind.of(kinds[segment]), coords, starts[segment] * 2)
    }

    /**
     * Writes the curve the fraction [progress] of the way from this curve to [to] to [into]: every point moves along
     * the straight line to its counterpart. The two must have the same segments, kind for kind.
     */
    internal fun blend(to: Curve, progress: Float, into: MutableCurve) {
        check(coords.size == to.coords.size && kinds.size == to.kinds.size) { "The two curves differ in their segments" }
        into.assignBlend(kinds, coords, to.coords, progress)
    }

    /** One axis of the point at the fraction [t] of [segment], exact at both ends. */
    private fun valueAt(segment: Int, t: Float, axis: Int): Float = when {
        t <= 0f -> coords[starts[segment] * 2 + axis]
        t >= 1f -> coords[starts[segment + 1] * 2 + axis]
        else -> SegmentKind.of(kinds[segment]).valueAt(coords, starts[segment] * 2 + axis, t)
    }

    /** The first segment whose end lies at or to the right of [x], the last one when none does: a binary search. */
    internal fun segmentAt(x: Float): Int {
        var low = 0
        var high = kinds.size - 1
        while (low < high) {
            val middle = (low + high) ushr 1
            if (coords[starts[middle + 1] * 2] < x) low = middle + 1 else high = middle
        }
        return low
    }

    /** The fraction of [segment] at which its horizontal position is [x], by bisection; `0` or `1` outside it. */
    internal fun fractionAt(segment: Int, x: Float): Float {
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

    /** Offers the nearest point of [segment] to ([x], [y]) to [into], which keeps it when it beats what it holds. */
    private fun nearestOn(segment: Int, x: Float, y: Float, into: CurveNearest) {
        val kind = SegmentKind.of(kinds[segment])
        val at = starts[segment] * 2
        val end = starts[segment + 1] * 2

        // The fast reject: a segment lies inside the box around its points, so it cannot beat a nearer result.
        var left = coords[at + X]
        var right = left
        var top = coords[at + Y]
        var bottom = top
        var index = at + 2
        while (index <= end) {
            left = min(left, coords[index + X])
            right = max(right, coords[index + X])
            top = min(top, coords[index + Y])
            bottom = max(bottom, coords[index + Y])
            index += 2
        }
        val outsideX = max(max(left - x, x - right), 0f)
        val outsideY = max(max(top - y, y - bottom), 0f)
        if (outsideX * outsideX + outsideY * outsideY >= into.distance * into.distance) return

        if (kind == SegmentKind.Line) {
            offer(segment, fractionOnPiece(x, y, coords[at + X], coords[at + Y], coords[end + X], coords[end + Y]), x, y, into)
            return
        }

        // The coarse search: the nearest of the straight pieces between evenly spaced fractions.
        val pieces = pieceCount(kind, at)
        var bestPiece = 0
        var bestSquared = Float.POSITIVE_INFINITY
        var fromX = coords[at + X]
        var fromY = coords[at + Y]
        for (piece in 1..pieces) {
            val t = piece.toFloat() / pieces
            val toX = valueAt(segment, t, X)
            val toY = valueAt(segment, t, Y)
            val along = fractionOnPiece(x, y, fromX, fromY, toX, toY)
            val dx = x - lerp(fromX, toX, along)
            val dy = y - lerp(fromY, toY, along)
            val squared = dx * dx + dy * dy
            if (squared < bestSquared) {
                bestSquared = squared
                bestPiece = piece - 1
            }
            fromX = toX
            fromY = toY
        }

        // The refinement: five fractions across the interval, then the interval around the best of them.
        var low = max(0f, (bestPiece - 1).toFloat() / pieces)
        var high = min(1f, (bestPiece + 2).toFloat() / pieces)
        var step: Float
        var best: Float
        do {
            step = (high - low) * 0.25f
            var bestIndex = 0
            bestSquared = Float.POSITIVE_INFINITY
            for (fifth in 0..4) {
                val t = low + step * fifth
                val dx = x - valueAt(segment, t, X)
                val dy = y - valueAt(segment, t, Y)
                val squared = dx * dx + dy * dy
                if (squared < bestSquared) {
                    bestSquared = squared
                    bestIndex = fifth
                }
            }
            best = low + step * bestIndex
            val narrow = high - low < REFINED_INTERVAL
            low = max(low, best - step)
            high = min(high, best + step)
        } while (!narrow)

        // Between two fractions that close the curve is its chord: the nearest point of the two chords beside the best
        // fraction places the result inside the last interval instead of on one of its five fractions.
        offer(segment, best, x, y, into)
        offer(segment, fractionBetween(segment, max(0f, best - step), best, x, y), x, y, into)
        offer(segment, fractionBetween(segment, best, min(1f, best + step), x, y), x, y, into)
    }

    /** Keeps the point at the fraction [t] of [segment] in [into] when it is nearer to ([x], [y]) than what is there. */
    private fun offer(segment: Int, t: Float, x: Float, y: Float, into: CurveNearest) {
        val pointX = valueAt(segment, t, X)
        val pointY = valueAt(segment, t, Y)
        val distance = hypot(x - pointX, y - pointY)
        if (distance < into.distance) into.set(segment, t, pointX, pointY, distance)
    }

    /** The fraction between [from] and [to] of [segment] whose point on the chord between them is nearest ([x], [y]). */
    private fun fractionBetween(segment: Int, from: Float, to: Float, x: Float, y: Float): Float {
        val along = fractionOnPiece(
            x, y,
            valueAt(segment, from, X), valueAt(segment, from, Y),
            valueAt(segment, to, X), valueAt(segment, to, Y),
        )
        return lerp(from, to, along)
    }

    /**
     * How many straight pieces [nearest] searches a segment with. A chord across a step `h` of the fraction leaves
     * the curve by at most `h²/8` times the largest second derivative, which the second differences of the points
     * bound: the pieces are as many as keep that under [COARSE_SHARE] of the curve's size, so the nearest piece
     * belongs to the nearest stretch of the curve.
     */
    private fun pieceCount(kind: SegmentKind, at: Int): Int {
        val bend = when (kind) {
            SegmentKind.Line -> 0f
            SegmentKind.Quad -> 2f * secondDifference(at)
            SegmentKind.Cubic -> 6f * max(secondDifference(at), secondDifference(at + 2))
        }
        val pieces = ceil(sqrt(bend / (8f * COARSE_SHARE * size)))
        return when {
            pieces > MAX_PIECES -> MAX_PIECES
            pieces > MIN_PIECES -> pieces.toInt()
            else -> MIN_PIECES
        }
    }

    /** The length of the second difference of the three points whose coordinates begin at `coords[at]`. */
    private fun secondDifference(at: Int): Float = hypot(
        coords[at + X] - 2f * coords[at + 2 + X] + coords[at + 4 + X],
        coords[at + Y] - 2f * coords[at + 2 + Y] + coords[at + 4 + Y],
    )

    /**
     * Turns the cubic part at the bottom of [pending] into straight segments of [into]. [pending] is a stack of
     * parts still to do, [PENDING_PART] numbers each: four points and the number of halvings behind the part. A part
     * whose handles lie within the tolerance of its chord becomes one straight segment; any other is replaced by its
     * second half with its first half on top, so the pieces come out in order.
     */
    private fun flattenPending(pending: FloatArray, toleranceSquared: Float, into: MutableCurve) {
        pending[HALVINGS] = 0f
        var parts = 1
        while (parts > 0) {
            val part = (parts - 1) * PENDING_PART
            val x0 = pending[part]
            val y0 = pending[part + 1]
            val x1 = pending[part + 2]
            val y1 = pending[part + 3]
            val x2 = pending[part + 4]
            val y2 = pending[part + 5]
            val x3 = pending[part + 6]
            val y3 = pending[part + 7]
            val halvings = pending[part + HALVINGS]
            val flat = squaredDistanceToPiece(x1, y1, x0, y0, x3, y3) <= toleranceSquared &&
                squaredDistanceToPiece(x2, y2, x0, y0, x3, y3) <= toleranceSquared
            if (flat || halvings >= MAX_HALVINGS) {
                into.lineTo(x3, y3)
                parts -= 1
                continue
            }
            // de Casteljau at one half.
            val ax = lerp(x0, x1, 0.5f)
            val ay = lerp(y0, y1, 0.5f)
            val bx = lerp(x1, x2, 0.5f)
            val by = lerp(y1, y2, 0.5f)
            val cx = lerp(x2, x3, 0.5f)
            val cy = lerp(y2, y3, 0.5f)
            val dx = lerp(ax, bx, 0.5f)
            val dy = lerp(ay, by, 0.5f)
            val ex = lerp(bx, cx, 0.5f)
            val ey = lerp(by, cy, 0.5f)
            val middleX = lerp(dx, ex, 0.5f)
            val middleY = lerp(dy, ey, 0.5f)
            pending[part] = middleX
            pending[part + 1] = middleY
            pending[part + 2] = ex
            pending[part + 3] = ey
            pending[part + 4] = cx
            pending[part + 5] = cy
            pending[part + HALVINGS] = halvings + 1f
            val first = part + PENDING_PART
            pending[first] = x0
            pending[first + 1] = y0
            pending[first + 2] = ax
            pending[first + 3] = ay
            pending[first + 4] = dx
            pending[first + 5] = dy
            pending[first + 6] = middleX
            pending[first + 7] = middleY
            pending[first + HALVINGS] = halvings + 1f
            parts += 1
        }
    }

    /** How far along the straight piece from ([ax], [ay]) to ([bx], [by]), from 0 to 1, its nearest point to ([x], [y]) lies. */
    private fun fractionOnPiece(x: Float, y: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val alongX = bx - ax
        val alongY = by - ay
        val lengthSquared = alongX * alongX + alongY * alongY
        if (!(lengthSquared > 0f)) return 0f
        return (((x - ax) * alongX + (y - ay) * alongY) / lengthSquared).coerceIn(0f, 1f)
    }

    /** The squared distance from ([x], [y]) to the straight piece from ([ax], [ay]) to ([bx], [by]). */
    private fun squaredDistanceToPiece(x: Float, y: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val along = fractionOnPiece(x, y, ax, ay, bx, by)
        val dx = x - ax - (bx - ax) * along
        val dy = y - ay - (by - ay) * along
        return dx * dx + dy * dy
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

        /** [nearest] narrows its interval of the fraction until it is shorter than this. */
        const val REFINED_INTERVAL = 0.001f

        /**
         * The share of the curve's size the straight pieces of [nearest]'s coarse search may leave the curve by: a
         * quarter of the thousandth the result is held to, since picking the stretch by its piece costs it twice.
         */
        const val COARSE_SHARE = 0.00025f
        const val MIN_PIECES = 4
        const val MAX_PIECES = 256

        /** [flatten] halves a part at most this often: 65 536 pieces of one segment, beyond what a `Float` resolves. */
        const val MAX_HALVINGS = 16

        /** The numbers of one pending part of [flatten]: four points and, at [HALVINGS], the halvings behind it. */
        const val PENDING_PART = 9
        const val HALVINGS = 8
    }
}
