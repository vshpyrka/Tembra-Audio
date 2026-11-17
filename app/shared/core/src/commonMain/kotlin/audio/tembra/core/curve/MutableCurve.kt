package audio.tembra.core.curve

import kotlin.math.max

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

    override fun toString(): String = "Mutable${toCurve()}"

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
