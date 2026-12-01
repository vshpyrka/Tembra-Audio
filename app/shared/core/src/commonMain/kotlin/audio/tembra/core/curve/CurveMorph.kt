package audio.tembra.core.curve

import kotlin.math.hypot
import kotlin.math.max

/**
 * The curve between two curves, for any progress from 0 to 1, also when the two differ in the number or kind of their
 * segments (spec FR-040 h, FR-041; contracts/curve-toolkit.md §A, "The curve between two curves").
 *
 * [prepare] does the work that needs memory, once per glide: both curves are raised to cubic segments and cut until
 * they have the same number of them, so that every point of one has a counterpart in the other. [at] then only moves
 * each point along the straight line to its counterpart and allocates nothing, so it may run every frame. A morph is
 * immutable and may be shared.
 */
class CurveMorph private constructor(
    /** The curve the glide starts from, as cubic segments that match [to]'s one for one: the same shape. */
    internal val from: Curve,
    /** The curve the glide ends on, as cubic segments that match [from]'s one for one: the same shape. */
    internal val to: Curve,
) {

    /**
     * Writes the curve at [progress] of the way from the first curve to the second to [into], replacing what it held.
     * At 0 (and before) it is the first curve's raised form and at 1 (and after) the second's, bit for bit; in
     * between every point lies that fraction of the way to its counterpart, so equal steps of the progress move a
     * point by equal amounts. Between two curves that run from left to right, every curve in between does too.
     */
    fun at(progress: Float, into: MutableCurve) {
        when {
            !(progress > 0f) -> into.set(from)
            progress >= 1f -> into.set(to)
            else -> from.blend(to, progress, into)
        }
    }

    companion object {
        /** Two joins closer than this share of a curve's width are one join: no sliver is cut between them. */
        private const val JOIN_TOLERANCE = 1e-5f

        /**
         * Prepares the glide from [from] to [to]; it allocates, once.
         *
         * Both curves are raised to cubic segments, which changes neither shape. When both run from left to right
         * across some width, each is cut at the other's joins, a join being placed as far along a curve's own width
         * as it lies along the other's, so two curves over the same span end up with the same joins. Whatever
         * difference in the number of segments is left (always, when a curve turns back) is made up by halving the
         * longest segment of the curve that has fewer. A curve with no segments takes part as a segment of no length
         * at its point, and an empty one at the other curve's start, so a curve can grow out of a point.
         */
        fun prepare(from: Curve, to: Curve): CurveMorph {
            val first = raised(from, to)
            val second = raised(to, from)
            if (isGraph(from) && isGraph(to)) {
                cutAtJoins(first, from, to)
                cutAtJoins(second, to, from)
            }
            while (first.segmentCount < second.segmentCount) halveLongest(first)
            while (second.segmentCount < first.segmentCount) halveLongest(second)
            return CurveMorph(first.toCurve(), second.toCurve())
        }

        /** [curve] as cubic segments; without segments one of no length at its point or, without that, at [other]'s start. */
        private fun raised(curve: Curve, other: Curve): MutableCurve {
            val raised = MutableCurve(max(curve.segmentCount, other.segmentCount))
            if (curve.segmentCount > 0) {
                curve.raiseTo(raised)
                return raised
            }
            val anchor = if (curve.pointCount > 0) curve else other
            if (anchor.pointCount == 0) return raised
            val x = anchor.x(0)
            val y = anchor.y(0)
            raised.moveTo(x, y)
            raised.cubicTo(x, y, x, y, x, y)
            return raised
        }

        /** Whether [curve] runs from left to right across some width, so that a position picks a place on it. */
        private fun isGraph(curve: Curve): Boolean =
            curve.isLeftToRight && curve.segmentCount > 0 && curve.x(curve.pointCount - 1) > curve.x(0)

        /**
         * Cuts [target], the raised form of [own], wherever a join of [other] falls inside one of its segments. The
         * joins are taken from right to left, so a cut never moves the segments still to be cut.
         */
        private fun cutAtJoins(target: MutableCurve, own: Curve, other: Curve) {
            val ownStart = own.x(0)
            val ownWidth = own.x(own.pointCount - 1) - ownStart
            val otherStart = other.x(0)
            val otherWidth = other.x(other.pointCount - 1) - otherStart
            val sameSpan = ownStart == otherStart && ownWidth == otherWidth
            val close = ownWidth * JOIN_TOLERANCE
            // The segment being cut, and how much of it the part left of the last cut still covers.
            var cutSegment = -1
            var uncutFraction = 1f
            var uncutX = 0f
            for (join in other.segmentCount - 2 downTo 0) {
                val joinX = other.x(other.endPoint(join))
                val x = if (sameSpan) joinX else ownStart + (joinX - otherStart) * (ownWidth / otherWidth)
                val segment = own.segmentAt(x)
                if (segment != cutSegment) {
                    cutSegment = segment
                    uncutFraction = 1f
                    uncutX = own.x(own.endPoint(segment))
                }
                if (x - own.x(own.startPoint(segment)) <= close || uncutX - x <= close) continue
                val fraction = own.fractionAt(segment, x)
                if (!(fraction > 0f && fraction < uncutFraction)) continue
                target.splitSegment(segment, fraction / uncutFraction)
                uncutFraction = fraction
                uncutX = x
            }
        }

        /** Cuts the longest segment of [curve], by the length of its frame of points, in half. Every segment is cubic. */
        private fun halveLongest(curve: MutableCurve) {
            var longest = 0
            var longestLength = -1f
            for (segment in 0 until curve.segmentCount) {
                val start = segment * SegmentKind.Cubic.pointCount
                var length = 0f
                for (point in start until start + SegmentKind.Cubic.pointCount) {
                    length += hypot(curve.x(point + 1) - curve.x(point), curve.y(point + 1) - curve.y(point))
                }
                if (length > longestLength) {
                    longest = segment
                    longestLength = length
                }
            }
            curve.splitSegment(longest, 0.5f)
        }
    }
}
