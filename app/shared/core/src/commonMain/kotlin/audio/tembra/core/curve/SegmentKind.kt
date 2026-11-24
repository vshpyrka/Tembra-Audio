package audio.tembra.core.curve

/**
 * The kind of one segment of a curve (contracts/curve-toolkit.md §A). A segment starts where the one before it ends
 * (the first at the curve's start point) and adds [pointCount] points of its own: a straight segment its end, a
 * quadratic Bézier segment one handle and its end, a cubic one two handles and its end.
 *
 * The arithmetic of one segment lives here, one axis at a time: `coords[at]`, `coords[at + 2]`, … are the segment's
 * values on that axis, the start first, in the interleaved x, y layout of [Curve] and [MutableCurve].
 */
enum class SegmentKind(val pointCount: Int) {
    Line(1),
    Quad(2),
    Cubic(3),
    ;

    /** The byte a curve stores for a segment of this kind. */
    internal val code: Byte get() = ordinal.toByte()

    /** The value at the fraction [t] by de Casteljau's repeated interpolation. */
    internal fun valueAt(coords: FloatArray, at: Int, t: Float): Float = when (this) {
        Line -> lerp(coords[at], coords[at + 2], t)
        Quad -> {
            val a = lerp(coords[at], coords[at + 2], t)
            val b = lerp(coords[at + 2], coords[at + 4], t)
            lerp(a, b, t)
        }
        Cubic -> {
            val a = lerp(coords[at], coords[at + 2], t)
            val b = lerp(coords[at + 2], coords[at + 4], t)
            val c = lerp(coords[at + 4], coords[at + 6], t)
            lerp(lerp(a, b, t), lerp(b, c, t), t)
        }
    }

    /** The derivative with respect to the fraction at [t]: a Bézier of one order less over the points' differences. */
    internal fun derivativeAt(coords: FloatArray, at: Int, t: Float): Float = when (this) {
        Line -> coords[at + 2] - coords[at]
        Quad -> 2f * lerp(coords[at + 2] - coords[at], coords[at + 4] - coords[at + 2], t)
        Cubic -> {
            val a = coords[at + 2] - coords[at]
            val b = coords[at + 4] - coords[at + 2]
            val c = coords[at + 6] - coords[at + 4]
            3f * lerp(lerp(a, b, t), lerp(b, c, t), t)
        }
    }

    /** The second derivative with respect to the fraction at [t]. */
    internal fun secondDerivativeAt(coords: FloatArray, at: Int, t: Float): Float = when (this) {
        Line -> 0f
        Quad -> 2f * (coords[at] - 2f * coords[at + 2] + coords[at + 4])
        Cubic -> 6f * lerp(
            coords[at] - 2f * coords[at + 2] + coords[at + 4],
            coords[at + 2] - 2f * coords[at + 4] + coords[at + 6],
            t,
        )
    }

    /**
     * Writes the part of the segment between the fractions [from] and [to] as a segment of the same kind:
     * `pointCount + 1` values at `out[outAt]`, `out[outAt + 2]`, …. The part is the same shape as the stretch it is
     * cut from. Every value is read before the first is written, so [out] may be [coords] itself. An end that is not
     * cut (`from ≤ 0`, `to ≥ 1`) keeps its value exactly, and the part up to a fraction ends on the bits the part
     * from that fraction starts with.
     */
    internal fun part(coords: FloatArray, at: Int, from: Float, to: Float, out: FloatArray, outAt: Int) {
        if (to <= 0f || from >= 1f) {
            // Nothing of the segment is left: a part of no length at the end it was cut down to.
            val end = if (to <= 0f) coords[at] else coords[at + pointCount * 2]
            for (index in 0..pointCount) out[outAt + index * 2] = end
            return
        }
        // Cut at `to` and keep the left part, then cut what is left at `from` and keep the right part.
        val second = if (to < 1f) minOf(from / to, 1f) else from
        when (this) {
            Line -> {
                val p0 = coords[at]
                val p1 = coords[at + 2]
                out[outAt] = if (from > 0f) lerp(p0, p1, from) else p0
                out[outAt + 2] = if (to < 1f) lerp(p0, p1, to) else p1
            }
            Quad -> {
                var p0 = coords[at]
                var p1 = coords[at + 2]
                var p2 = coords[at + 4]
                if (to < 1f) {
                    val a = lerp(p0, p1, to)
                    p2 = lerp(a, lerp(p1, p2, to), to)
                    p1 = a
                }
                if (from > 0f) {
                    val b = lerp(p1, p2, second)
                    p0 = lerp(lerp(p0, p1, second), b, second)
                    p1 = b
                }
                out[outAt] = p0
                out[outAt + 2] = p1
                out[outAt + 4] = p2
            }
            Cubic -> {
                var p0 = coords[at]
                var p1 = coords[at + 2]
                var p2 = coords[at + 4]
                var p3 = coords[at + 6]
                if (to < 1f) {
                    val a = lerp(p0, p1, to)
                    val b = lerp(p1, p2, to)
                    val d = lerp(a, b, to)
                    p3 = lerp(d, lerp(b, lerp(p2, p3, to), to), to)
                    p2 = d
                    p1 = a
                }
                if (from > 0f) {
                    val b = lerp(p1, p2, second)
                    val c = lerp(p2, p3, second)
                    val e = lerp(b, c, second)
                    p0 = lerp(lerp(lerp(p0, p1, second), b, second), e, second)
                    p1 = e
                    p2 = c
                }
                out[outAt] = p0
                out[outAt + 2] = p1
                out[outAt + 4] = p2
                out[outAt + 6] = p3
            }
        }
    }

    /**
     * Writes the cubic segment that is exactly this segment: four values at `out[outAt]`, `out[outAt + 2]`, …. A
     * straight segment's handles lie a third of the way from each end, a quadratic one's two thirds of the way from
     * each end to its handle (order elevation). Every value is read before the first is written.
     */
    internal fun raise(coords: FloatArray, at: Int, out: FloatArray, outAt: Int) {
        val p0 = coords[at]
        when (this) {
            Line -> {
                val p1 = coords[at + 2]
                val third = (p1 - p0) / 3f
                out[outAt + 2] = p0 + third
                out[outAt + 4] = p1 - third
                out[outAt + 6] = p1
            }
            Quad -> {
                val handle = coords[at + 2]
                val p2 = coords[at + 4]
                out[outAt + 2] = p0 + (handle - p0) * 2f / 3f
                out[outAt + 4] = p2 + (handle - p2) * 2f / 3f
                out[outAt + 6] = p2
            }
            Cubic -> {
                val p1 = coords[at + 2]
                val p2 = coords[at + 4]
                val p3 = coords[at + 6]
                out[outAt + 2] = p1
                out[outAt + 4] = p2
                out[outAt + 6] = p3
            }
        }
        out[outAt] = p0
    }

    /**
     * The fraction at which the horizontal position of a segment whose `x` only grows is [x]; `coords[at]` is the
     * segment's start `x`. Exact for a straight segment, by [BISECTION_STEPS] halvings for a curved one; `0` at or
     * before the segment's start and `1` at or after its end.
     */
    internal fun fractionAt(coords: FloatArray, at: Int, x: Float): Float {
        val startX = coords[at]
        val endX = coords[at + pointCount * 2]
        if (x <= startX) return 0f
        if (x >= endX) return 1f
        if (this == Line) return (x - startX) / (endX - startX)
        var low = 0f
        var high = 1f
        repeat(BISECTION_STEPS) {
            val middle = (low + high) * 0.5f
            if (valueAt(coords, at, middle) < x) low = middle else high = middle
        }
        return (low + high) * 0.5f
    }

    internal companion object {
        /** Bisection steps of [fractionAt]: the fraction is found to 2⁻²⁴, the resolution of a `Float` in `0..1`. */
        const val BISECTION_STEPS = 24

        /** The kind a curve's byte stands for. */
        fun of(code: Byte): SegmentKind = entries[code.toInt()]
    }
}

/** The value the fraction [t] of the way from [a] to [b]. */
internal fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
