package audio.tembra.ui.effects

import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.curve.SegmentKind

/**
 * The height at the horizontal position [x] of a scratch curve that runs from left to right, as it is on screen this
 * frame, also in the middle of a glide (feature 013, spec FR-030: the marker of the sound coming into a compressor sits
 * on the curve). The segment is the first that reaches [x], and the fraction along it is found by bisection on the
 * segment's `x`, which only grows. Beyond the curve's ends the height is that of the end; a curve with one point has
 * its height and an empty one none (not a number). Allocates nothing, so it may run each frame.
 *
 * The toolkit's finished `Curve` has the same as `yAt`; its scratch `MutableCurve`, which is what a plot's frame holds,
 * has not, and making a `Curve` of it each frame would allocate.
 */
internal fun MutableCurve.heightAt(x: Float): Float {
    if (pointCount == 0) return Float.NaN
    if (segmentCount == 0 || x <= x(0)) return y(0)
    var start = 0
    for (segment in 0 until segmentCount) {
        val kind = kind(segment)
        val end = start + kind.pointCount
        if (x < x(end)) return heightIn(kind, start, x)
        start = end
    }
    return y(pointCount - 1)
}

/**
 * The heights of the curve at the first [count] positions of [xs], which rise, written to the same places of [into]:
 * what [heightAt] reads at each, number for number, in one walk along the curve instead of one walk for each position
 * (spec FR-073: the spectrum behind an equaliser's curve reads the curve at ninety-six pitches each frame, and such a
 * curve has several hundred segments). Allocates nothing.
 */
internal fun MutableCurve.heightsAt(xs: FloatArray, count: Int, into: FloatArray) {
    if (pointCount == 0) {
        into.fill(Float.NaN, 0, count)
        return
    }
    // The segment the walk has come to, and its first point: neither goes back, as the positions do not.
    var segment = 0
    var start = 0
    for (index in 0 until count) {
        val x = xs[index]
        if (segmentCount == 0 || x <= x(0)) {
            into[index] = y(0)
            continue
        }
        while (segment < segmentCount) {
            val end = start + kind(segment).pointCount
            if (x < x(end)) break
            start = end
            segment++
        }
        into[index] = if (segment < segmentCount) heightIn(kind(segment), start, x) else y(pointCount - 1)
    }
}

/** The height at [x] inside the segment of [kind] whose first point is [start] and which reaches [x]. */
private fun MutableCurve.heightIn(kind: SegmentKind, start: Int, x: Float): Float {
    var low = 0f
    var high = 1f
    repeat(BISECTION_STEPS) {
        val middle = (low + high) / 2f
        if (along(kind, start, middle, vertical = false) < x) low = middle else high = middle
    }
    return along(kind, start, (low + high) / 2f, vertical = true)
}

/** One coordinate of the point at the fraction [t] of the segment of [kind] whose first point is [start]. */
private fun MutableCurve.along(kind: SegmentKind, start: Int, t: Float, vertical: Boolean): Float {
    val s = 1f - t
    return when (kind) {
        SegmentKind.Line -> s * at(start, vertical) + t * at(start + 1, vertical)
        SegmentKind.Quad -> s * s * at(start, vertical) + 2f * s * t * at(start + 1, vertical) + t * t * at(start + 2, vertical)
        SegmentKind.Cubic ->
            s * s * s * at(start, vertical) + 3f * s * s * t * at(start + 1, vertical) + 3f * s * t * t * at(start + 2, vertical) + t * t * t * at(start + 3, vertical)
    }
}

private fun MutableCurve.at(point: Int, vertical: Boolean): Float = if (vertical) y(point) else x(point)

/** Halving a segment this often places a position to a part in sixteen million of it. */
private const val BISECTION_STEPS = 24
