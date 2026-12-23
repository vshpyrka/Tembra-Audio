package audio.tembra.core.effects

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What a setting's value measures, and how it reads (feature 013, spec FR-019): "450 Hz" and "3.2 kHz", "12 ms" and
 * "2.4 s", decibels as the gain readout of feature 009 ("+4.2dB", "−3.1dB" with the true minus), "4:1" and "2.5:1",
 * "64 %" as the master volume reads, and a width as its plain figure. A figure with one decimal drops a zero decimal
 * ("8 kHz", "2 s", "4:1"), so the same words label a plot's lines. [Percent] values are stored 0…1.
 */
enum class SettingUnit {
    Percent,
    Hertz,
    Decibel,
    Milliseconds,
    Seconds,
    Ratio,
    Width;

    /** The readout of [value]; a value that is not a number reads as a dash and never throws. */
    fun format(value: Float): String {
        if (value.isNaN()) return NOT_A_NUMBER
        return when (this) {
            Percent -> "${(value * PERCENT).roundToInt()} %"
            Hertz -> if (value.roundToInt() < KILO) "${value.roundToInt()} Hz" else "${oneDecimal(value / KILO)} kHz"
            Decibel -> decibels(value)
            Milliseconds -> if (tenths(value) < WHOLE_FROM_TENTHS) "${oneDecimal(value)} ms" else "${value.roundToInt()} ms"
            Seconds -> "${oneDecimal(value)} s"
            Ratio -> "${oneDecimal(value)}:1"
            Width -> oneDecimal(value)
        }
    }

    /**
     * A number that is the same for two values exactly when [format] writes them alike (feature 015): the value counted
     * in the readout's last figure, with the readouts that change their figure (hertz to kilohertz, tenths of a
     * millisecond to whole ones) counted apart. What a readout drawn at every frame compares before it writes again.
     */
    fun shownAs(value: Float): Int {
        if (value.isNaN()) return Int.MIN_VALUE
        return when (this) {
            Percent -> (value * PERCENT).roundToInt()
            Hertz -> if (value.roundToInt() < KILO) value.roundToInt() else OTHER_FIGURE + signedTenths(value / KILO)
            Milliseconds -> if (tenths(value) < WHOLE_FROM_TENTHS) signedTenths(value) else OTHER_FIGURE + value.roundToInt()
            Decibel, Seconds, Ratio, Width -> signedTenths(value)
        }
    }

    /**
     * [value] as it is said, for a screen reader (spec FR-066): a level with its sign and with its unit apart, "+4.2 dB",
     * "−18 dB" and "0 dB" where the readout writes "+4.2dB", "−18.0dB" and "+0.0dB"; a ratio as "4 to 1" where the
     * readout writes "4:1"; every other value as it reads. A value that is not a number is said as a dash.
     */
    fun words(value: Float): String {
        if (value.isNaN()) return NOT_A_NUMBER
        return when (this) {
            Decibel -> "${if (value > 0f && tenths(value) > 0) PLUS else ""}${oneDecimal(value)} dB"
            Ratio -> "${oneDecimal(value)} to 1"
            Percent, Hertz, Milliseconds, Seconds, Width -> format(value)
        }
    }

    private companion object {
        const val PERCENT = 100
        const val KILO = 1000

        /** Milliseconds read whole from ten on ("12 ms") and with a decimal below ("0.5 ms"). */
        const val WHOLE_FROM_TENTHS = 100
        const val MINUS = "−"
        const val PLUS = "+"
        const val NOT_A_NUMBER = "—"

        /** Where the numbers of a unit's second figure begin in [shownAs], clear of every number of its first. */
        const val OTHER_FIGURE = 1_000_000

        fun tenths(value: Float): Int = (abs(value) * 10f).roundToInt()

        /** [tenths] with the value's sign: what `oneDecimal` and `decibels` write, as a number. */
        fun signedTenths(value: Float): Int = if (value < 0f) -tenths(value) else tenths(value)

        /** One decimal, dropped when it is zero: "3.2", "8". */
        fun oneDecimal(value: Float): String {
            val tenths = tenths(value)
            val sign = if (value < 0f && tenths > 0) MINUS else ""
            return if (tenths % 10 == 0) "$sign${tenths / 10}" else "$sign${tenths / 10}.${tenths % 10}"
        }

        /** A sign, one decimal and "dB", as `GainDb.readout` writes it. */
        fun decibels(value: Float): String {
            val tenths = tenths(value)
            val sign = if (value < 0f && tenths > 0) MINUS else "+"
            return "$sign${tenths / 10}.${tenths % 10}dB"
        }
    }
}
