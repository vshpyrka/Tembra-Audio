package audio.tembra.core.effects

import kotlin.math.cbrt
import kotlin.math.ln
import kotlin.math.pow

/**
 * How a knob's travel (0…1) maps to a setting's value (feature 013, spec FR-019; contracts/effect-dsp.md, the column
 * "Law"): in equal parts, with the same travel for every doubling (frequencies and times), or cubed so that the low
 * ratios are fine (`1 + 19·u³` over 1…20). The document stores the value, never the travel.
 */
enum class SettingLaw {
    Linear,
    Logarithmic,
    RatioCubic;

    /** The travel 0…1 of [value] in [range]; a value outside the range reads as the nearer end. */
    fun travelOf(value: Float, range: ClosedFloatingPointRange<Float>): Float = travelOf(value, range.start, range.endInclusive)

    /**
     * [travelOf] with the range's ends as plain numbers. Read through a `ClosedFloatingPointRange<Float>` each end
     * comes boxed, an object for every read; a caller that converts at display rate keeps the two numbers and calls
     * this (feature 015: a knob that follows a curve is converted for every frame).
     */
    fun travelOf(value: Float, lowest: Float, highest: Float): Float {
        val low = lowest.toDouble()
        val high = highest.toDouble()
        val held = value.toDouble().coerceIn(low, high)
        val travel = when (this) {
            Linear -> (held - low) / (high - low)
            Logarithmic -> ln(held / low) / ln(high / low)
            RatioCubic -> cbrt((held - low) / (high - low))
        }
        return travel.toFloat().coerceIn(0f, 1f)
    }

    /** The value in [range] at [travel], which is held inside 0…1. */
    fun valueAt(travel: Float, range: ClosedFloatingPointRange<Float>): Float = valueAt(travel, range.start, range.endInclusive)

    /** [valueAt] with the range's ends as plain numbers, for a caller that converts at display rate: see [travelOf]. */
    fun valueAt(travel: Float, lowest: Float, highest: Float): Float {
        val low = lowest.toDouble()
        val high = highest.toDouble()
        val held = travel.toDouble().coerceIn(0.0, 1.0)
        val value = when (this) {
            Linear -> low + held * (high - low)
            Logarithmic -> low * (high / low).pow(held)
            RatioCubic -> low + held * held * held * (high - low)
        }
        return value.toFloat().coerceIn(lowest, highest)
    }
}
