package audio.tembra.core.curve

import kotlin.math.sqrt
import kotlinx.serialization.Serializable

/**
 * The shape of one stretch between two points (feature 015, spec FR-027; research R3;
 * contracts/curve-toolkit-additions.md §1): a single quadratic Bézier segment from the stretch's start to its end,
 * given by its control point in the stretch's own unit square. [x] is a fraction of the stretch's length and [y] one of
 * its height, both in 0…1, so the stretch stays between its two values and never turns back. [Straight], the middle of
 * the square, is the straight line.
 *
 * The family is closed under cutting: the two parts of a stretch cut anywhere are bends again ([split]), which is what
 * lets a point be added on a bent stretch without changing a value.
 *
 * Written to the project document as `{"x": …, "y": …}` by [BendSerializer], which holds what it reads to the square.
 */
@Serializable(with = BendSerializer::class)
data class Bend(val x: Float, val y: Float) {

    init {
        require(x in 0f..1f && y in 0f..1f) { "A bend lies in its stretch's unit square: $x, $y" }
    }

    /** Where the bend handle stands: the height at the middle of the stretch's length. */
    val handle: Float get() = at(HALF)

    /**
     * The fraction of the stretch's height at the fraction [p] of its length: 0 at 0, 1 at 1 and never decreasing
     * between. A place outside the stretch is held at its nearer end.
     */
    fun at(p: Float): Float = height(parameter(p))

    /** The bends of the two parts of this stretch cut at the fraction [p] of its length: see [split] into a pair. */
    fun split(p: Float): Pair<Bend, Bend> {
        val pair = BendPair()
        split(p, pair)
        return pair.left to pair.right
    }

    /**
     * Writes the bends of the two parts of this stretch cut at the fraction [p] of its length to [into] and allocates
     * nothing: de Casteljau's construction at the segment's own parameter, each part's handle taken in that part's
     * unit square. The two parts give this stretch's height at every place. A part without length or without height
     * is straight.
     */
    fun split(p: Float, into: BendPair) {
        val t = parameter(p)
        val s = height(t)
        if (p <= 0f || s <= 0f) {
            into.leftX = HALF
            into.leftY = HALF
        } else {
            into.leftX = (t * x / p).coerceIn(0f, 1f)
            into.leftY = (t * y / s).coerceIn(0f, 1f)
        }
        if (p >= 1f || s >= 1f) {
            into.rightX = HALF
            into.rightY = HALF
        } else {
            into.rightX = (((1f - t) * x + t - p) / (1f - p)).coerceIn(0f, 1f)
            into.rightY = (((1f - t) * y + t - s) / (1f - s)).coerceIn(0f, 1f)
        }
    }

    /** This bend as a point stores it: nothing for the straight line (data-model.md §1.3). */
    internal fun stored(): Bend? = takeUnless { it == Straight }

    /**
     * The bend whose [handle] lies at [height], a fraction of the stretch's height: [x] is kept and [y] alone moves,
     * held in 0…1, so a height the square does not let the handle reach gives the nearest it can. A height that is not
     * a number leaves the bend as it is.
     */
    fun moulded(height: Float): Bend {
        if (height.isNaN()) return this
        val t = parameter(HALF)
        return Bend(x, ((height - t * t) / (2f * (1f - t) * t)).coerceIn(0f, 1f))
    }

    /**
     * The segment's own parameter at the fraction [p] of the stretch's length: the root of `2(1 − t)t·x + t² = p`,
     * in the form that divides by a sum of positive terms and so loses nothing near `x = 0.5`.
     */
    private fun parameter(p: Float): Float = when {
        p <= 0f -> 0f
        p >= 1f -> 1f
        else -> p / (x + sqrt(x * x + (1f - 2f * x) * p))
    }

    private fun height(t: Float): Float = 2f * (1f - t) * t * y + t * t

    companion object {
        private const val HALF = 0.5f

        /** The straight stretch: the handle in the middle of the square. A point stores no bend for it. */
        val Straight: Bend = Bend(HALF, HALF)
    }
}
