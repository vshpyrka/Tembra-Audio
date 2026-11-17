package audio.tembra.core.curve

import kotlin.math.abs

/**
 * The limits a caller states for a point or a handle that is being moved (spec FR-040 i; contracts/curve-toolkit.md
 * §A): inside a rectangle ([box]), along one line only ([axis]), between two neighbours so the left-to-right order is
 * kept ([between]), snapping to given values ([snap]). Limits combine with [then] and apply in the order given, so a
 * later limit has the last word.
 *
 * A limit is an immutable value, equal to another that states the same. [apply] is pure and allocates nothing.
 */
class HandleLimit private constructor(
    private val rules: Array<Rule>,
    /**
     * [NUMBERS_PER_RULE] numbers per rule: a box's left, top, right and bottom; an axis's held coordinate; a range's
     * two ends; for a snap the index of its first value in [values] and how many it has.
     */
    private val numbers: FloatArray,
    private val values: FloatArray,
) {

    private enum class Rule { Box, Horizontal, Vertical, Between, SnapX, SnapY }

    /** This limit, then [next] applied to what this limit gives. */
    fun then(next: HandleLimit): HandleLimit {
        if (rules.isEmpty()) return next
        if (next.rules.isEmpty()) return this
        val shifted = next.numbers.copyOf()
        for (rule in next.rules.indices) {
            when (next.rules[rule]) {
                Rule.SnapX, Rule.SnapY -> shifted[rule * NUMBERS_PER_RULE] += values.size
                Rule.Box, Rule.Horizontal, Rule.Vertical, Rule.Between -> Unit
            }
        }
        return HandleLimit(rules + next.rules, numbers + shifted, values + next.values)
    }

    /** Writes the position the limits allow for ([x], [y]) to `into[offset]` and `into[offset + 1]`. */
    fun apply(x: Float, y: Float, into: FloatArray, offset: Int = 0) {
        var limitedX = x
        var limitedY = y
        for (rule in rules.indices) {
            val at = rule * NUMBERS_PER_RULE
            when (rules[rule]) {
                Rule.Box -> {
                    limitedX = limitedX.coerceIn(numbers[at], numbers[at + 2])
                    limitedY = limitedY.coerceIn(numbers[at + 1], numbers[at + 3])
                }
                Rule.Horizontal -> limitedY = numbers[at]
                Rule.Vertical -> limitedX = numbers[at]
                Rule.Between -> limitedX = limitedX.coerceIn(numbers[at], numbers[at + 1])
                Rule.SnapX -> limitedX = nearestValue(limitedX, numbers[at].toInt(), numbers[at + 1].toInt())
                Rule.SnapY -> limitedY = nearestValue(limitedY, numbers[at].toInt(), numbers[at + 1].toInt())
            }
        }
        into[offset] = limitedX
        into[offset + 1] = limitedY
    }

    /** The position the limits allow for ([x], [y]) as a value, for tests and tools; it allocates. */
    fun apply(x: Float, y: Float): CurvePoint {
        val limited = FloatArray(2)
        apply(x, y, limited)
        return CurvePoint(limited[0], limited[1])
    }

    /** The nearest to [value] of the [count] values from [first]; the earlier of two equally near. */
    private fun nearestValue(value: Float, first: Int, count: Int): Float {
        var nearest = values[first]
        for (index in first + 1 until first + count) {
            if (abs(values[index] - value) < abs(nearest - value)) nearest = values[index]
        }
        return nearest
    }

    override fun equals(other: Any?): Boolean =
        this === other || other is HandleLimit && rules.contentEquals(other.rules) &&
            numbers.contentEquals(other.numbers) && values.contentEquals(other.values)

    override fun hashCode(): Int = (rules.contentHashCode() * 31 + numbers.contentHashCode()) * 31 + values.contentHashCode()

    override fun toString(): String = buildString {
        append("HandleLimit(")
        if (rules.isEmpty()) append("none")
        for (rule in rules.indices) {
            if (rule > 0) append("; ")
            val at = rule * NUMBERS_PER_RULE
            when (rules[rule]) {
                Rule.Box ->
                    append("box ").append(numbers[at]).append(',').append(numbers[at + 1])
                        .append(' ').append(numbers[at + 2]).append(',').append(numbers[at + 3])
                Rule.Horizontal -> append("horizontal at y ").append(numbers[at])
                Rule.Vertical -> append("vertical at x ").append(numbers[at])
                Rule.Between -> append("between x ").append(numbers[at]).append(' ').append(numbers[at + 1])
                Rule.SnapX -> append("snap x ").append(snapValues(at))
                Rule.SnapY -> append("snap y ").append(snapValues(at))
            }
        }
        append(')')
    }

    private fun snapValues(at: Int): List<Float> {
        val first = numbers[at].toInt()
        return values.slice(first until first + numbers[at + 1].toInt())
    }

    companion object {
        private const val NUMBERS_PER_RULE = 4

        /** No limit: every position is allowed. */
        val None: HandleLimit = HandleLimit(emptyArray(), FloatArray(0), FloatArray(0))

        /**
         * Inside the rectangle from ([left], [top]) to ([right], [bottom]); [top] is the smaller `y`, as on a screen.
         */
        fun box(left: Float, top: Float, right: Float, bottom: Float): HandleLimit {
            require(left <= right && top <= bottom) { "A box needs left ≤ right and top ≤ bottom: $left, $top, $right, $bottom" }
            return HandleLimit(arrayOf(Rule.Box), floatArrayOf(left, top, right, bottom), FloatArray(0))
        }

        /**
         * Along one line only: when [horizontal] the position moves left and right on the line `y = at`, otherwise up
         * and down on the line `x = at`.
         */
        fun axis(horizontal: Boolean, at: Float): HandleLimit =
            HandleLimit(arrayOf(if (horizontal) Rule.Horizontal else Rule.Vertical), floatArrayOf(at, 0f, 0f, 0f), FloatArray(0))

        /** Between two neighbours: `x` stays in `minX..maxX`, so a row of points keeps its left-to-right order. */
        fun between(minX: Float, maxX: Float): HandleLimit {
            require(minX <= maxX) { "A range needs minX ≤ maxX: $minX, $maxX" }
            return HandleLimit(arrayOf(Rule.Between), floatArrayOf(minX, maxX, 0f, 0f), FloatArray(0))
        }

        /**
         * Snapping to the nearest of [values] along one axis: `x` when [horizontal], otherwise `y`. The limit keeps
         * its own copy of [values].
         */
        fun snap(values: FloatArray, horizontal: Boolean): HandleLimit {
            require(values.isNotEmpty()) { "A snap needs at least one value" }
            return HandleLimit(
                arrayOf(if (horizontal) Rule.SnapX else Rule.SnapY),
                floatArrayOf(0f, values.size.toFloat(), 0f, 0f),
                values.copyOf(),
            )
        }
    }
}
