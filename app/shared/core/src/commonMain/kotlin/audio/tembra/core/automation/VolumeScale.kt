package audio.tembra.core.automation

import audio.tembra.core.effects.SettingUnit
import audio.tembra.core.project.FaderTaper
import audio.tembra.core.project.GainDb
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A track's volume (feature 015, data-model.md §1.5): a gain in dB from silence (negative infinity) to +6, on feature
 * 012's fader taper, so a straight stretch is an even move of the fader. The bottom of the throw is silence: a step
 * down from −60 dB falls silent and a step up from silence starts there, as on the fader itself.
 */
data object VolumeScale : SettingScale {
    override val range: ClosedFloatingPointRange<Float> = Float.NEGATIVE_INFINITY..GainDb.MAX
    override val default: Float = 0f
    override val law: TravelLaw = TravelLaw.Fader
    override val settlesOnDefault: Boolean = true
    override val centred: Boolean = false

    override fun travelOf(value: Float): Float = FaderTaper.throwOf(GainDb.clamped(value))

    override fun valueAt(travel: Float): Float = FaderTaper.dbOf(travel).value

    override fun step(value: Float, steps: Int): Float = moved(value, steps * FaderTaper.STEP_DB)

    override fun page(value: Float, pages: Int): Float = moved(value, pages * FaderTaper.PAGE_DB)

    override fun format(value: Float): String = GainDb.clamped(value).readout

    // Tenths of a decibel with their sign, as the readout rounds them; silence is a figure of its own.
    override fun shownAs(value: Float): Int {
        val held = GainDb.clamped(value).value
        if (held == Float.NEGATIVE_INFINITY) return Int.MIN_VALUE
        val tenths = (abs(held) * TENTHS).roundToInt()
        return if (held < 0f) -tenths else tenths
    }

    override fun words(value: Float): String = if (value == Float.NEGATIVE_INFINITY) SILENT else SettingUnit.Decibel.words(value)

    private fun moved(value: Float, by: Float): Float {
        if (value.isNaN()) return default
        // Silence, and anything below the throw's last figure, stands at the bottom of the throw.
        val silent = value < FaderTaper.FLOOR_DB
        if (silent && by <= 0f) return Float.NEGATIVE_INFINITY
        val to = (if (silent) FaderTaper.FLOOR_DB else value.coerceAtMost(GainDb.MAX)) + by
        return if (to < FaderTaper.FLOOR_DB) Float.NEGATIVE_INFINITY else to.coerceAtMost(GainDb.MAX)
    }

    private const val SILENT = "silent"
    private const val TENTHS = 10f
}
