package audio.tembra.core.effects.plot

import audio.tembra.core.effects.SettingUnit

/**
 * The words the plots' descriptions share (feature 013, spec FR-066): a plot is described to a screen reader by its
 * settings in words, "threshold −18 dB, ratio 4 to 1", where a readout beside a control would write "−18.0dB" and
 * "4:1". Percentages, pitches and times are said as their readouts are written.
 */
internal object PlotWords {

    /** What stands between the two values of a readout or of what a pointer reads: "3.2 kHz · +4.2dB". */
    const val SEPARATOR: String = " · "

    /** What stands between the two values of a handle's state as a screen reader says it: "3.2 kHz, +4.2 dB". */
    const val PAUSE: String = ", "

    /** A plain figure with at most one decimal, a zero decimal dropped, and the true minus: "−18", "4.2". */
    fun figure(value: Float): String = SettingUnit.Width.format(value)

    /** A level in words: "−18 dB", "6 dB". */
    fun decibels(value: Float): String = "${figure(value)} dB"

    /** A ratio in words: "4 to 1", "2.5 to 1". */
    fun ratio(value: Float): String = "${figure(value)} to 1"

    /** A time as its knob reads it, whichever of the two units suits: "350 ms" under a second, "1.2 s" from there. */
    fun time(seconds: Float): String =
        if (seconds < 1f) SettingUnit.Milliseconds.format(seconds * MILLISECONDS) else SettingUnit.Seconds.format(seconds)

    private const val MILLISECONDS = 1000f
}
