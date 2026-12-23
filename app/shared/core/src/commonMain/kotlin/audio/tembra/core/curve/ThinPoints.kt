package audio.tembra.core.curve

import kotlin.math.abs

/**
 * Thins a run of points to the ones a line through them needs (feature 015, contracts/curve-toolkit-additions.md §2;
 * research R17): Ramer, Douglas and Peucker's reduction with the distance measured along `y`, so the straight line
 * between two kept points never leaves a dropped point by more than the tolerance. The kept points are points of the
 * run itself, so none is earlier or later than it was. What a recorded move of a fader is thinned with before it
 * becomes a curve (spec FR-036, SC-004).
 *
 * It works on the caller's arrays and marks what it keeps in the caller's `keep`; the stack of spans still to look at
 * is its own and is kept between calls, so a call allocates nothing once a run of that length has been thinned. One
 * instance serves one thread at a time.
 */
class ThinPoints {
    /** The spans still to look at, as pairs of indices; grown to the longest run seen. */
    private var spans = IntArray(0)

    /**
     * Marks in [keep] which of the first [count] points ([xs], [ys]) to keep and returns how many: the first and the
     * last always, and between two kept points no dropped point lies further than [tolerance], measured along `y`,
     * from the straight line that joins them. [xs] never decrease. Of the points at one `x` the first and the last
     * count, the value the place is reached with and the one it is left with; those between them are never kept, so
     * no place keeps more than two. Where the two lie further apart than [tolerance] they are a sudden change and both
     * are kept. Where they do not, they are two points like any others and at most one of them is kept: a slow hand
     * on a control that moves in small steps leaves stairs of such pairs, and stairs that fit in the tolerance are a
     * line.
     */
    fun within(xs: FloatArray, ys: FloatArray, count: Int, tolerance: Float, keep: BooleanArray): Int =
        if (count <= 0) 0 else within(xs, ys, 0, count - 1, tolerance, keep)

    /**
     * [within] for the points from [first] to [last] alone, which are both kept: the marks of the points outside them
     * are left as they are. Returns how many of [first]..[last] are kept.
     */
    fun within(xs: FloatArray, ys: FloatArray, first: Int, last: Int, tolerance: Float, keep: BooleanArray): Int {
        require(first in 0..last && last < xs.size && last < ys.size && last < keep.size) { "No points $first..$last in arrays of ${xs.size}, ${ys.size} and ${keep.size}" }
        require(tolerance >= 0f) { "A tolerance is no less than 0, was $tolerance" }
        keep.fill(false, first, last + 1)
        keep[first] = true
        keep[last] = true
        if (last - first < 2) return last - first + 1
        // A sudden change keeps both of its points: the first and the last of the points at one place, where those lie
        // further apart than the tolerance. A smaller change is left to the spans below like any two points.
        var index = first + 1
        while (index <= last) {
            if (xs[index] == xs[index - 1]) {
                val reached = index - 1
                while (index < last && xs[index + 1] == xs[index]) index++
                if (abs(ys[index] - ys[reached]) > tolerance) {
                    keep[reached] = true
                    keep[index] = true
                }
            }
            index++
        }
        // Every span between two points kept so far is looked at; a span is split at its furthest point while that
        // point is further from the span's line than the tolerance. No more spans wait at once than there are points.
        if (spans.size < (last - first + 1) * 2) spans = IntArray((last - first + 1) * 2)
        var waiting = 0
        var kept = 0
        var from = first
        for (at in first..last) {
            if (!keep[at]) continue
            kept++
            // Between the two kept points of one place nothing is looked at: there is no line across it to measure from.
            if (at - from > 1 && xs[at] != xs[from]) {
                spans[waiting++] = from
                spans[waiting++] = at
            }
            from = at
        }
        while (waiting > 0) {
            val end = spans[--waiting]
            val start = spans[--waiting]
            val x0 = xs[start]
            val y0 = ys[start]
            val slope = (ys[end] - y0) / (xs[end] - x0)
            var furthest = -1
            var most = tolerance
            for (inner in start + 1 until end) {
                // A point between the first and the last of its place is never kept.
                if (xs[inner] == xs[inner - 1] && xs[inner] == xs[inner + 1]) continue
                val distance = abs(ys[inner] - (y0 + slope * (xs[inner] - x0)))
                if (distance > most) {
                    most = distance
                    furthest = inner
                }
            }
            if (furthest < 0) continue
            keep[furthest] = true
            kept++
            if (furthest - start > 1) {
                spans[waiting++] = start
                spans[waiting++] = furthest
            }
            if (end - furthest > 1) {
                spans[waiting++] = furthest
                spans[waiting++] = end
            }
        }
        return kept
    }

    /**
     * Thins the points from [first] to [last] with [tolerance] and, while more than [most] are kept, again with the
     * tolerance doubled (spec SC-004 as clarified: where a bar's moves cannot be kept within the tolerance in [most]
     * points, the count holds). A sudden change is one for the tolerance in force, so the doubling takes those in as
     * well. Returns how many are kept: no more than [most] and never fewer than the two ends.
     */
    fun atMost(xs: FloatArray, ys: FloatArray, first: Int, last: Int, tolerance: Float, most: Int, keep: BooleanArray): Int {
        require(most >= 2) { "A run keeps its two ends, so at least 2, was $most" }
        var allowed = tolerance
        var kept = within(xs, ys, first, last, allowed, keep)
        if (kept <= most) return kept
        // Past the whole height of the run no tolerance drops anything more.
        var low = ys[first]
        var high = ys[first]
        for (index in first + 1..last) {
            if (ys[index] < low) low = ys[index]
            if (ys[index] > high) high = ys[index]
        }
        val height = high - low
        if (allowed <= 0f) allowed = SMALLEST
        // A height that is no number of its own (a run with an endless value in it) ends the doubling with the largest tolerance there is.
        while (kept > most && allowed <= height && allowed < Float.MAX_VALUE) {
            allowed *= 2f
            kept = within(xs, ys, first, last, allowed, keep)
        }
        return kept
    }

    private companion object {
        /** Where the doubling starts from a tolerance of nothing. */
        const val SMALLEST = 1e-4f
    }
}
