package audio.tembra.core.curve

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A curve that is built and changed in place: the one scratch type of every path that runs each frame
 * (spec FR-039, FR-040 a; contracts/curve-toolkit.md §A). It holds the same two flat arrays as [Curve], a byte per
 * segment for its kind and the points' `x`, `y` pairs with the start point first, with room to spare, so refilling it
 * allocates nothing once it has grown to the size it needs. [capacity] is the number of segments it has room for at
 * first; it grows when more are added.
 *
 * Start with [moveTo], add segments with [lineTo], [quadTo] and [cubicTo], and take an immutable copy with [toCurve].
 * A point is addressed by its index in the row of all points, handles included: [startPoint] and [endPoint] give a
 * segment's ends and its handles lie between them. Not safe for use from two threads at once.
 */
class MutableCurve(capacity: Int = DEFAULT_CAPACITY) {

    private var kinds: ByteArray
    private var coords: FloatArray
    private var work = FloatArray(0)

    /** The number of segments. */
    var segmentCount: Int = 0
        private set

    /** The number of points, handles included: the start point and every segment's own points. */
    var pointCount: Int = 0
        private set

    init {
        require(capacity >= 0) { "A capacity cannot be negative: $capacity" }
        kinds = ByteArray(capacity)
        coords = FloatArray(2 * (1 + SegmentKind.Cubic.pointCount * capacity))
    }

    /** Whether the curve runs from left to right: no point, handles included, lies to the left of the one before it. */
    val isLeftToRight: Boolean
        get() {
            var index = 2
            val end = pointCount * 2
            while (index < end) {
                if (coords[index] < coords[index - 2]) return false
                index += 2
            }
            return true
        }

    /** The kind of [segment]. */
    fun kind(segment: Int): SegmentKind {
        checkSegment(segment)
        return SegmentKind.of(kinds[segment])
    }

    /** The horizontal position of [point]. */
    fun x(point: Int): Float {
        checkPoint(point)
        return coords[point * 2]
    }

    /** The vertical position of [point]. */
    fun y(point: Int): Float {
        checkPoint(point)
        return coords[point * 2 + 1]
    }

    /** The index of the point [segment] starts at; the end point of the segment before it. */
    fun startPoint(segment: Int): Int {
        checkSegment(segment)
        var point = 0
        for (before in 0 until segment) point += SegmentKind.of(kinds[before]).pointCount
        return point
    }

    /** The index of the point [segment] ends at; its handles are the points between [startPoint] and this one. */
    fun endPoint(segment: Int): Int = startPoint(segment) + SegmentKind.of(kinds[segment]).pointCount

    /** Empties the curve and keeps its storage. */
    fun reset() {
        segmentCount = 0
        pointCount = 0
    }

    /** Starts the curve at ([x], [y]); whatever it held before is dropped. */
    fun moveTo(x: Float, y: Float) {
        ensurePoints(1)
        coords[0] = x
        coords[1] = y
        segmentCount = 0
        pointCount = 1
    }

    /** Adds a straight segment to ([x], [y]). */
    fun lineTo(x: Float, y: Float) {
        val at = add(SegmentKind.Line)
        coords[at] = x
        coords[at + 1] = y
    }

    /** Adds a quadratic Bézier segment to ([x], [y]) with its handle at ([controlX], [controlY]). */
    fun quadTo(controlX: Float, controlY: Float, x: Float, y: Float) {
        val at = add(SegmentKind.Quad)
        coords[at] = controlX
        coords[at + 1] = controlY
        coords[at + 2] = x
        coords[at + 3] = y
    }

    /**
     * Adds a cubic Bézier segment to ([x], [y]) with the handle of its start at ([control1X], [control1Y]) and the
     * handle of its end at ([control2X], [control2Y]).
     */
    fun cubicTo(control1X: Float, control1Y: Float, control2X: Float, control2Y: Float, x: Float, y: Float) {
        val at = add(SegmentKind.Cubic)
        coords[at] = control1X
        coords[at + 1] = control1Y
        coords[at + 2] = control2X
        coords[at + 3] = control2Y
        coords[at + 4] = x
        coords[at + 5] = y
    }

    /**
     * Adds the stretch from the curve's end to ([x], [y]) with the shape of [bend], as one quadratic segment whose
     * handle lies at the bend's place in the box the two ends span (feature 015, contracts/curve-toolkit-additions.md
     * §1). The map from a stretch's unit square to any plane is affine, so the segment drawn is the one
     * [Bend.at] evaluates.
     */
    fun bendTo(x: Float, y: Float, bend: Bend) {
        check(pointCount > 0) { "A curve starts with moveTo" }
        val fromX = coords[pointCount * 2 - 2]
        val fromY = coords[pointCount * 2 - 1]
        quadTo(fromX + (x - fromX) * bend.x, fromY + (y - fromY) * bend.y, x, y)
    }

    /** Makes this curve a copy of [other]. */
    fun set(other: Curve) {
        other.copyInto(this)
    }

    /** Makes this curve a copy of [other]. */
    fun set(other: MutableCurve) {
        if (other !== this) assign(other.kinds, other.coords, other.segmentCount, other.pointCount)
    }

    /** An immutable copy of the curve as it is now; later changes here do not reach it. */
    fun toCurve(): Curve = Curve(kinds.copyOf(segmentCount), coords.copyOf(pointCount * 2))

    /**
     * Writes the part of this curve between the horizontal positions [fromX] and [toX] (in either order) to [into],
     * replacing what it held: what [Curve.slice] writes for the finished curve, number for number, without a finished
     * copy being made. For a curve that is redrawn each frame (the one a plot has on screen, in the middle of a glide
     * too): it allocates nothing once [into] has grown.
     *
     * @throws IllegalStateException when the curve does not run from left to right ([isLeftToRight])
     * @throws IllegalArgumentException when [into] is this curve
     */
    fun slice(fromX: Float, toX: Float, into: MutableCurve) {
        require(into !== this) { "The part needs a curve of its own" }
        check(isLeftToRight) { "The part between two positions needs a curve that runs from left to right" }
        into.reset()
        if (pointCount == 0) return
        into.moveTo(coords[0], coords[1])
        if (segmentCount == 0) return
        val low = min(fromX, toX)
        val high = max(fromX, toX)
        val first = segmentAt(low)
        val last = segmentAt(high)
        val firstKind = SegmentKind.of(kinds[first])
        val firstAt = startPoint(first) * 2
        val firstFraction = firstKind.fractionAt(coords, firstAt, low)
        if (first == last) {
            into.appendPart(firstKind, coords, firstAt, firstFraction, firstKind.fractionAt(coords, firstAt, high))
            return
        }
        val lastKind = SegmentKind.of(kinds[last])
        val lastPoint = startPoint(last)
        into.appendPart(firstKind, coords, firstAt, firstFraction, 1f)
        into.append(kinds, coords, first + 1, last, endPoint(first), lastPoint)
        into.appendPart(lastKind, coords, lastPoint * 2, 0f, lastKind.fractionAt(coords, lastPoint * 2, high))
    }

    /**
     * Makes the join where segment [at] begins smooth: the handle that leaves the join becomes the mirror image,
     * through the join, of the point that arrives at it (the handle of the segment before, or the start of a straight
     * one). A straight segment leaving the join has no handle and stays as it is, so the join stays a corner.
     */
    fun smoothJoin(at: Int) {
        if (at < 1 || at >= segmentCount) {
            throw IndexOutOfBoundsException("No join $at between the $segmentCount segments of the curve")
        }
        if (SegmentKind.of(kinds[at]) == SegmentKind.Line) return
        val join = startPoint(at) * 2
        coords[join + 2] = 2f * coords[join] - coords[join - 2]
        coords[join + 3] = 2f * coords[join + 1] - coords[join - 1]
    }

    /**
     * Moves [point], an end point or a handle, to ([x], [y]) as far as [limit] allows: the position is passed through
     * the limit first. Only that point moves; the handles beside an end point stay where they are.
     */
    fun movePoint(point: Int, x: Float, y: Float, limit: HandleLimit = HandleLimit.None) {
        checkPoint(point)
        limit.apply(x, y, coords, point * 2)
    }

    /**
     * Moves the point that lies at the fraction [t] of [segment] to ([x], [y]) by moving the segment's handles, so
     * that the curve passes under a finger that took hold of it there; the segment's ends stay. A quadratic segment
     * gets the one handle that puts it through the target (the primer's projection identity); a cubic one has both
     * handles shifted by the same amount, the target's move divided by the weight the handles have at [t].
     *
     * Returns `false`, and changes nothing, where there is no handle to move the point with: on a straight segment
     * and at a segment's ends (`t ≤ 0` or `t ≥ 1`), which are points and move with [movePoint]. Close to an end the
     * handles have little weight and travel far.
     */
    fun mould(segment: Int, t: Float, x: Float, y: Float): Boolean {
        checkSegment(segment)
        val kind = SegmentKind.of(kinds[segment])
        if (kind == SegmentKind.Line || !(t > 0f && t < 1f)) return false
        val at = startPoint(segment) * 2
        mouldAxis(kind, at, t, x)
        mouldAxis(kind, at + 1, t, y)
        return true
    }

    override fun toString(): String = "Mutable${toCurve()}"

    /**
     * Scratch numbers that live with this curve, at least [size] of them: the pending parts of [Curve.flatten] and
     * the tangents of [ThroughPoints.monotone]. They are allocated when first asked for and when more are needed.
     */
    internal fun work(size: Int): FloatArray {
        if (work.size < size) work = FloatArray(size)
        return work
    }

    /** Takes the first [segments] kinds and [points] points of the given arrays as this curve's content. */
    internal fun assign(kinds: ByteArray, coords: FloatArray, segments: Int, points: Int) {
        ensureSegments(segments)
        ensurePoints(points)
        kinds.copyInto(this.kinds, 0, 0, segments)
        coords.copyInto(this.coords, 0, 0, points * 2)
        segmentCount = segments
        pointCount = points
    }

    /**
     * Appends whole segments of another curve's arrays: the segments [fromSegment] until [untilSegment], whose points
     * are those after [fromPoint] up to and including [untilPoint]. They must start where this curve ends.
     */
    internal fun append(kinds: ByteArray, coords: FloatArray, fromSegment: Int, untilSegment: Int, fromPoint: Int, untilPoint: Int) {
        val segments = untilSegment - fromSegment
        val points = untilPoint - fromPoint
        if (segments <= 0) return
        check(pointCount > 0) { "A curve starts with moveTo" }
        ensureSegments(segmentCount + segments)
        ensurePoints(pointCount + points)
        kinds.copyInto(this.kinds, segmentCount, fromSegment, untilSegment)
        coords.copyInto(this.coords, pointCount * 2, (fromPoint + 1) * 2, (untilPoint + 1) * 2)
        segmentCount += segments
        pointCount += points
    }

    /**
     * Appends the part between the fractions [from] and [to] of one segment of [kind] whose points begin at
     * `coords[at]`. The part's own start point takes the place of this curve's end point, which a caller that keeps
     * the curve in one piece has put at the same position.
     */
    internal fun appendPart(kind: SegmentKind, coords: FloatArray, at: Int, from: Float, to: Float) {
        check(pointCount > 0) { "A curve starts with moveTo" }
        ensureSegments(segmentCount + 1)
        ensurePoints(pointCount + kind.pointCount)
        val out = (pointCount - 1) * 2
        kind.part(coords, at, from, to, this.coords, out)
        kind.part(coords, at + 1, from, to, this.coords, out + 1)
        this.kinds[segmentCount] = kind.code
        segmentCount += 1
        pointCount += kind.pointCount
    }

    /**
     * Appends, as a cubic segment, the segment of [kind] whose points begin at `coords[at]`; it must start where this
     * curve ends.
     */
    internal fun appendRaised(kind: SegmentKind, coords: FloatArray, at: Int) {
        check(pointCount > 0) { "A curve starts with moveTo" }
        ensureSegments(segmentCount + 1)
        ensurePoints(pointCount + SegmentKind.Cubic.pointCount)
        val out = (pointCount - 1) * 2
        kind.raise(coords, at, this.coords, out)
        kind.raise(coords, at + 1, this.coords, out + 1)
        this.kinds[segmentCount] = SegmentKind.Cubic.code
        segmentCount += 1
        pointCount += SegmentKind.Cubic.pointCount
    }

    /**
     * Cuts [segment] in two at the fraction [t], in place: the curve keeps its shape and has one segment more, of the
     * cut segment's kind. Uses the scratch numbers of [work].
     */
    internal fun splitSegment(segment: Int, t: Float) {
        checkSegment(segment)
        val kind = SegmentKind.of(kinds[segment])
        val added = kind.pointCount
        val at = startPoint(segment) * 2
        val after = at + (added + 1) * 2
        ensureSegments(segmentCount + 1)
        ensurePoints(pointCount + added)
        val whole = work(after - at)
        coords.copyInto(whole, 0, at, after)
        coords.copyInto(coords, after + added * 2, after, pointCount * 2)
        kinds.copyInto(kinds, segment + 2, segment + 1, segmentCount)
        kinds[segment + 1] = kind.code
        for (axis in 0..1) {
            kind.part(whole, axis, 0f, t, coords, at + axis)
            kind.part(whole, axis, t, 1f, coords, at + added * 2 + axis)
        }
        segmentCount += 1
        pointCount += added
    }

    /**
     * Takes as this curve's content the segments of [kinds] with every coordinate the fraction [progress] of the way
     * from its value in [from] to its value in [to].
     */
    internal fun assignBlend(kinds: ByteArray, from: FloatArray, to: FloatArray, progress: Float) {
        ensureSegments(kinds.size)
        ensurePoints(from.size / 2)
        kinds.copyInto(this.kinds, 0, 0, kinds.size)
        for (index in from.indices) coords[index] = lerp(from[index], to[index], progress)
        segmentCount = kinds.size
        pointCount = from.size / 2
    }

    /** The first segment whose end lies at or to the right of [x], the last one when none does: as the finished curve finds it. */
    private fun segmentAt(x: Float): Int {
        var end = 0
        for (segment in 0 until segmentCount - 1) {
            end += SegmentKind.of(kinds[segment]).pointCount
            if (coords[end * 2] >= x) return segment
        }
        return segmentCount - 1
    }

    /** Makes room for a segment of [kind] and returns the index in [coords] of the first of its own points. */
    private fun add(kind: SegmentKind): Int {
        check(pointCount > 0) { "A curve starts with moveTo" }
        ensureSegments(segmentCount + 1)
        ensurePoints(pointCount + kind.pointCount)
        kinds[segmentCount] = kind.code
        segmentCount += 1
        val at = pointCount * 2
        pointCount += kind.pointCount
        return at
    }

    /**
     * One axis of [mould]. With `C` the point of the chord the fraction projects to and `A` the point of the hull
     * above it, the point `B` of the curve divides `A`–`C` in a ratio that depends on the fraction alone (the primer's
     * projection identity), so the target gives the `A` the curve needs: for a quadratic segment `A` is the handle
     * itself, for a cubic one it lies between the two handles and both are shifted by what `A` has to move.
     */
    private fun mouldAxis(kind: SegmentKind, at: Int, t: Float, target: Float) {
        val rest = 1f - t
        val startWeight: Float
        val endWeight: Float
        when (kind) {
            SegmentKind.Line -> return
            SegmentKind.Quad -> {
                startWeight = rest * rest
                endWeight = t * t
            }
            SegmentKind.Cubic -> {
                startWeight = rest * rest * rest
                endWeight = t * t * t
            }
        }
        val ends = startWeight + endWeight
        val ratio = abs((ends - 1f) / ends)
        val end = at + kind.pointCount * 2
        val onChord = (startWeight * coords[at] + endWeight * coords[end]) / ends
        val onHull = target + (target - onChord) / ratio
        when (kind) {
            SegmentKind.Line -> Unit
            SegmentKind.Quad -> coords[at + 2] = onHull
            SegmentKind.Cubic -> {
                val shift = onHull - lerp(coords[at + 2], coords[at + 4], t)
                coords[at + 2] += shift
                coords[at + 4] += shift
            }
        }
    }

    private fun ensureSegments(count: Int) {
        if (count > kinds.size) kinds = kinds.copyOf(max(count, kinds.size * 2))
    }

    private fun ensurePoints(count: Int) {
        if (count * 2 > coords.size) coords = coords.copyOf(max(count * 2, coords.size * 2))
    }

    private fun checkSegment(segment: Int) {
        if (segment < 0 || segment >= segmentCount) {
            throw IndexOutOfBoundsException("No segment $segment in a curve of $segmentCount")
        }
    }

    private fun checkPoint(point: Int) {
        if (point < 0 || point >= pointCount) {
            throw IndexOutOfBoundsException("No point $point in a curve of $pointCount")
        }
    }

    private companion object {
        const val DEFAULT_CAPACITY = 16
    }
}
