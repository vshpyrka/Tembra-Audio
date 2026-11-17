package audio.tembra.core.curve

import kotlin.math.sqrt

/**
 * Smooth curves that pass exactly through a row of points (spec FR-040 b; contracts/curve-toolkit.md §A). A row is the
 * first `count` entries of two parallel arrays, `xs` and `ys`; the curve written `into` the caller's [MutableCurve]
 * replaces what it held and has one cubic segment between each two neighbours, so the row's points are the segments'
 * own end points. A row of one point is that point without a segment, an empty row an empty curve. Neither call
 * allocates once the target has grown to the row's size.
 */
object ThroughPoints {

    /**
     * A smooth curve through the row in any direction: at each point the curve runs parallel to the line between
     * that point's two neighbours (Catmull-Rom tangents, each converted to the two handles of a cubic segment), and
     * at the row's two ends along the line to the one neighbour.
     *
     * The curve may swing past its points, and where they are unevenly spaced it need not run from left to right;
     * [monotone] is the form for a row that is a graph.
     */
    fun smooth(xs: FloatArray, ys: FloatArray, count: Int, into: MutableCurve) {
        checkRow(xs, ys, count)
        into.reset()
        if (count == 0) return
        into.moveTo(xs[0], ys[0])
        val last = count - 1
        for (from in 0 until last) {
            val to = from + 1
            // The tangent at a point is half the step between its neighbours; a third of it places a handle.
            val before = if (from > 0) from - 1 else from
            val after = if (to < last) to + 1 else to
            val leaving = if (from > 0) SIXTH else THIRD
            val arriving = if (to < last) SIXTH else THIRD
            into.cubicTo(
                xs[from] + (xs[to] - xs[before]) * leaving,
                ys[from] + (ys[to] - ys[before]) * leaving,
                xs[to] - (xs[after] - xs[from]) * arriving,
                ys[to] - (ys[after] - ys[from]) * arriving,
                xs[to],
                ys[to],
            )
        }
    }

    /**
     * A smooth curve through a row whose [xs] increase, that never bulges past its points: between two neighbours
     * its height stays between theirs, so a falling row stays falling and a level stretch stays level
     * (Fritsch–Carlson tangents: the mean of the two slopes beside a point, level where they disagree in sign, then
     * shortened where a segment would overshoot). The horizontal position grows evenly along each segment, so the
     * curve runs from left to right and [Curve.yAt] reads it as a graph.
     */
    fun monotone(xs: FloatArray, ys: FloatArray, count: Int, into: MutableCurve) {
        checkRow(xs, ys, count)
        into.reset()
        if (count == 0) return
        into.moveTo(xs[0], ys[0])
        if (count == 1) return
        val last = count - 1
        val tangents = into.work(count)

        tangents[0] = slope(xs, ys, 0)
        tangents[last] = slope(xs, ys, last - 1)
        for (point in 1 until last) {
            val before = slope(xs, ys, point - 1)
            val after = slope(xs, ys, point)
            tangents[point] = if (before * after > 0f) (before + after) * 0.5f else 0f
        }
        for (from in 0 until last) {
            val steepness = slope(xs, ys, from)
            if (steepness == 0f) {
                tangents[from] = 0f
                tangents[from + 1] = 0f
                continue
            }
            // A segment stays between its ends while its two tangents, as multiples of its slope, lie inside the
            // circle of radius three; outside it both are shortened onto the circle.
            val leaving = tangents[from] / steepness
            val arriving = tangents[from + 1] / steepness
            val reach = leaving * leaving + arriving * arriving
            if (reach > 9f) {
                val shorten = 3f / sqrt(reach)
                tangents[from] = shorten * leaving * steepness
                tangents[from + 1] = shorten * arriving * steepness
            }
        }
        for (from in 0 until last) {
            val to = from + 1
            val third = (xs[to] - xs[from]) * THIRD
            into.cubicTo(
                xs[from] + third,
                ys[from] + tangents[from] * third,
                xs[to] - third,
                ys[to] - tangents[to] * third,
                xs[to],
                ys[to],
            )
        }
    }

    /** The slope of the straight line from point [from] to the next; level where the row does not step to the right. */
    private fun slope(xs: FloatArray, ys: FloatArray, from: Int): Float {
        val run = xs[from + 1] - xs[from]
        return if (run > 0f) (ys[from + 1] - ys[from]) / run else 0f
    }

    private fun checkRow(xs: FloatArray, ys: FloatArray, count: Int) {
        require(count >= 0 && count <= xs.size && count <= ys.size) {
            "A row of $count points needs as many positions: ${xs.size} and ${ys.size} given"
        }
    }

    private const val THIRD = 1f / 3f
    private const val SIXTH = 1f / 6f
}
