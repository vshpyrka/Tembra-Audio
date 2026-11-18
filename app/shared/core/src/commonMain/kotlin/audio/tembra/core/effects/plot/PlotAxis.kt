package audio.tembra.core.effects.plot

import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The axes of the effects' plots (feature 013, spec FR-019, FR-025, FR-029, FR-032, FR-035; contracts/effect-dsp.md
 * "Curve"): where a value falls between a plot's two edges, 0 at the left or the bottom and 1 at the right or the top,
 * and the value at a position. A value beyond an axis's ends falls beyond 0 or 1; nothing is held inside and nothing
 * throws. Pure, and none of it allocates.
 */
object PlotAxis {

    /** The equaliser's pitch axis begins at 20 Hz. */
    const val MIN_HZ: Float = 20f

    /** The equaliser's pitch axis ends at 20 kHz. */
    const val MAX_HZ: Float = 20_000f

    /** The bottom of the equaliser's plot, in dB. */
    const val EQ_LOW_DB: Float = -18f

    /** The top of the equaliser's plot, in dB. */
    const val EQ_HIGH_DB: Float = 18f

    /** The left and bottom edges of the compressor's plot, in dB. */
    const val LEVEL_LOW_DB: Float = -60f

    /** The right and top edges of the compressor's plot, in dB. */
    const val LEVEL_HIGH_DB: Float = 0f

    /** The time at the right edge of the reverb's plot and of a free delay's, in seconds. */
    const val TIME_SPAN_SECONDS: Float = 12f

    /** The beat at the right edge of the plot of a delay in time with the project. */
    const val BEATS_SPAN: Float = 8f

    /** The three decades from [MIN_HZ] to [MAX_HZ]. */
    private const val DECADES = 3.0

    /** The equaliser's pitch axis, `log10(hz / 20) / 3`: 20 Hz at 0, 20 kHz at 1 and the same width for every octave. */
    fun frequency(hz: Float): Float = (log10(hz.toDouble() / MIN_HZ) / DECADES).toFloat()

    /** The pitch at the position [x] of the pitch axis, in Hz. */
    fun frequencyAt(x: Float): Float = (MIN_HZ * 10.0.pow(DECADES * x)).toFloat()

    /**
     * A level axis that is linear in dB from [low] at 0 to [high] at 1: the equaliser's level change from −18 to
     * +18 dB, the compressor's two levels from −60 to 0 dB.
     */
    fun decibel(db: Float, low: Float, high: Float): Float = (db - low) / (high - low)

    /** The level in dB at [position] of a level axis from [low] to [high]. */
    fun decibelAt(position: Float, low: Float, high: Float): Float = low + position * (high - low)

    /**
     * The time axis of the reverb and of a free delay, `sqrt(seconds / span)`: it keeps a pre-delay of 20 ms apart
     * from the left edge and a ring of 10 s inside the plot (spec FR-032). A time before 0 sits at 0.
     */
    fun time(seconds: Float, span: Float = TIME_SPAN_SECONDS): Float = root(seconds, span)

    /** The time in seconds at the position [x] of the time axis. */
    fun timeAt(x: Float, span: Float = TIME_SPAN_SECONDS): Float = span * x * x

    /** The axis of a delay in time with the project, `sqrt(beats / span)`, in the project's beats. A beat before 0 sits at 0. */
    fun beats(beats: Float, span: Float = BEATS_SPAN): Float = root(beats, span)

    /** The beat at the position [x] of the beat axis. */
    fun beatsAt(x: Float, span: Float = BEATS_SPAN): Float = span * x * x

    /** Both axes of the distortion's plot, `(sample + 1) / 2`: the wave's whole swing from −1 at 0 to 1 at 1. */
    fun sample(value: Float): Float = (value + 1f) * 0.5f

    /** The sample at [position] of the distortion's axes. */
    fun sampleAt(position: Float): Float = position * 2f - 1f

    private fun root(value: Float, span: Float): Float = if (value > 0f) sqrt(value.toDouble() / span).toFloat() else 0f
}
