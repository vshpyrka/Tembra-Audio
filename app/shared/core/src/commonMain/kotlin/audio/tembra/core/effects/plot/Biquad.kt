package audio.tembra.core.effects.plot

import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSlope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One second-order section of the equaliser, `y[n] = b0·x[n] + b1·x[n−1] + b2·x[n−2] − a1·y[n−1] − a2·y[n−2]`, as the
 * plot needs it: its coefficients and the level it gives at a pitch (feature 013, spec FR-024, FR-037;
 * contracts/effect-dsp.md "Parametric EQ"; research R8). The coefficients are those of the Audio EQ Cookbook
 * (R. Bristow-Johnson) divided by its `a0`, the same formulas as the engine's `biquad.h` and the oracle's, so the
 * curve drawn from them is the sound.
 *
 * A section is set in place, so a plot that is redrawn every frame keeps the same few and allocates none: a new one
 * passes the sound unchanged, and the `set…` members make it one of the cookbook's filters. The companion's factories
 * build a section of its own for whoever reads one result.
 */
internal class Biquad {

    var b0: Double = 1.0
        private set

    var b1: Double = 0.0
        private set

    var b2: Double = 0.0
        private set

    var a1: Double = 0.0
        private set

    var a2: Double = 0.0
        private set

    /** The cookbook's high-pass: one section of a Low cut. */
    fun setLowCut(frequencyHz: Double, q: Double, rate: Double): Biquad {
        val omega = 2.0 * PI * frequencyHz / rate
        val cosine = cos(omega)
        val alpha = sin(omega) / (2.0 * q)
        return normalised((1.0 + cosine) / 2.0, -(1.0 + cosine), (1.0 + cosine) / 2.0, 1.0 + alpha, -2.0 * cosine, 1.0 - alpha)
    }

    /** The cookbook's low-pass: one section of a High cut. */
    fun setHighCut(frequencyHz: Double, q: Double, rate: Double): Biquad {
        val omega = 2.0 * PI * frequencyHz / rate
        val cosine = cos(omega)
        val alpha = sin(omega) / (2.0 * q)
        return normalised((1.0 - cosine) / 2.0, 1.0 - cosine, (1.0 - cosine) / 2.0, 1.0 + alpha, -2.0 * cosine, 1.0 - alpha)
    }

    /** The cookbook's notch. */
    fun setNotch(frequencyHz: Double, q: Double, rate: Double): Biquad {
        val omega = 2.0 * PI * frequencyHz / rate
        val cosine = cos(omega)
        val alpha = sin(omega) / (2.0 * q)
        return normalised(1.0, -2.0 * cosine, 1.0, 1.0 + alpha, -2.0 * cosine, 1.0 - alpha)
    }

    /** The cookbook's peaking filter: the Bell. */
    fun setBell(frequencyHz: Double, gainDb: Double, q: Double, rate: Double): Biquad {
        val amplitude = 10.0.pow(gainDb / 40.0)
        val omega = 2.0 * PI * frequencyHz / rate
        val cosine = cos(omega)
        val alpha = sin(omega) / (2.0 * q)
        return normalised(1.0 + alpha * amplitude, -2.0 * cosine, 1.0 - alpha * amplitude, 1.0 + alpha / amplitude, -2.0 * cosine, 1.0 - alpha / amplitude)
    }

    /** The cookbook's low shelf at shelf slope 1. */
    fun setLowShelf(frequencyHz: Double, gainDb: Double, rate: Double): Biquad {
        val amplitude = 10.0.pow(gainDb / 40.0)
        val omega = 2.0 * PI * frequencyHz / rate
        val cosine = cos(omega)
        val beta = 2.0 * sqrt(amplitude) * shelfAlpha(omega)
        return normalised(
            amplitude * ((amplitude + 1.0) - (amplitude - 1.0) * cosine + beta),
            2.0 * amplitude * ((amplitude - 1.0) - (amplitude + 1.0) * cosine),
            amplitude * ((amplitude + 1.0) - (amplitude - 1.0) * cosine - beta),
            (amplitude + 1.0) + (amplitude - 1.0) * cosine + beta,
            -2.0 * ((amplitude - 1.0) + (amplitude + 1.0) * cosine),
            (amplitude + 1.0) + (amplitude - 1.0) * cosine - beta,
        )
    }

    /** The cookbook's high shelf at shelf slope 1. */
    fun setHighShelf(frequencyHz: Double, gainDb: Double, rate: Double): Biquad {
        val amplitude = 10.0.pow(gainDb / 40.0)
        val omega = 2.0 * PI * frequencyHz / rate
        val cosine = cos(omega)
        val beta = 2.0 * sqrt(amplitude) * shelfAlpha(omega)
        return normalised(
            amplitude * ((amplitude + 1.0) + (amplitude - 1.0) * cosine + beta),
            -2.0 * amplitude * ((amplitude - 1.0) + (amplitude + 1.0) * cosine),
            amplitude * ((amplitude + 1.0) + (amplitude - 1.0) * cosine - beta),
            (amplitude + 1.0) - (amplitude - 1.0) * cosine + beta,
            2.0 * ((amplitude - 1.0) - (amplitude + 1.0) * cosine),
            (amplitude + 1.0) - (amplitude - 1.0) * cosine - beta,
        )
    }

    /** `|H|²` at [frequencyHz] for a filter that runs at [rate]: the square of what the section does to a tone's level. */
    fun power(frequencyHz: Double, rate: Double): Double {
        val half = sin(PI * frequencyHz / rate)
        return powerAt(half * half, sin(2.0 * PI * frequencyHz / rate))
    }

    /**
     * `|H|²` at the angular frequency `ω`, given `sin²(ω/2)` and `sin ω`, for a plot that keeps both for its pitches.
     *
     * The contract writes `|H|²` as a sum of products of the coefficients with `cos ω` and `cos 2ω`. That sum adds
     * terms near 6 to reach a result near 10⁻¹² where a narrow band sits at the bottom of the range, and loses up to
     * 0.14 dB there in double precision (the oracle's finding). Here the transfer function is turned by `e^{jω}`,
     * which leaves its magnitude alone: the numerator becomes `(b0 + b2)·cos ω + b1 + j·(b0 − b2)·sin ω`, and with
     * `cos ω = 1 − 2·sin²(ω/2)` its real part is `(b0 + b1 + b2) − 2·(b0 + b2)·sin²(ω/2)`. Nothing is squared before
     * the small differences are taken, so every digit the coefficients carry is kept.
     */
    fun powerAt(halfSineSquared: Double, sine: Double): Double {
        val numeratorReal = (b0 + b1 + b2) - 2.0 * (b0 + b2) * halfSineSquared
        val numeratorImaginary = (b0 - b2) * sine
        val denominatorReal = (1.0 + a1 + a2) - 2.0 * (1.0 + a2) * halfSineSquared
        val denominatorImaginary = (1.0 - a2) * sine
        return (numeratorReal * numeratorReal + numeratorImaginary * numeratorImaginary) /
            (denominatorReal * denominatorReal + denominatorImaginary * denominatorImaginary)
    }

    /** The level the section gives a tone at [frequencyHz], in dB, for a filter that runs at [rate]; never below [LEVEL_FLOOR_DB]. */
    fun magnitudeDb(frequencyHz: Double, rate: Double): Double = levelDb(power(frequencyHz, rate))

    private fun normalised(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double): Biquad {
        this.b0 = b0 / a0
        this.b1 = b1 / a0
        this.b2 = b2 / a0
        this.a1 = a1 / a0
        this.a2 = a2 / a0
        return this
    }

    /** The cookbook's `α` of a shelf at slope `S = 1`, where `sqrt((A + 1/A)·(1/S − 1) + 2)` is `sqrt(2)`. */
    private fun shelfAlpha(omega: Double): Double = sin(omega) / 2.0 * SQRT_TWO

    companion object {
        /** No level is given below this, in dB: the centre of a notch is silence. */
        const val LEVEL_FLOOR_DB: Double = -120.0

        /** A band is one section, or two for a cut at 24 dB per octave. */
        const val MAX_SECTIONS_PER_BAND: Int = 2

        /** The Q of the one Butterworth section of a cut at 12 dB per octave, to the contract's four decimals. */
        private const val BUTTERWORTH_12 = 0.7071

        /** The Q of the two Butterworth sections of a cut at 24 dB per octave, in processing order. */
        private const val BUTTERWORTH_24_FIRST = 0.5412
        private const val BUTTERWORTH_24_SECOND = 1.3066

        private const val FLOOR_POWER = 1e-12
        private val SQRT_TWO = sqrt(2.0)

        fun lowCut(frequencyHz: Double, q: Double, rate: Double): Biquad = Biquad().setLowCut(frequencyHz, q, rate)

        fun lowShelf(frequencyHz: Double, gainDb: Double, rate: Double): Biquad = Biquad().setLowShelf(frequencyHz, gainDb, rate)

        fun bell(frequencyHz: Double, gainDb: Double, q: Double, rate: Double): Biquad = Biquad().setBell(frequencyHz, gainDb, q, rate)

        fun notch(frequencyHz: Double, q: Double, rate: Double): Biquad = Biquad().setNotch(frequencyHz, q, rate)

        fun highShelf(frequencyHz: Double, gainDb: Double, rate: Double): Biquad = Biquad().setHighShelf(frequencyHz, gainDb, rate)

        fun highCut(frequencyHz: Double, q: Double, rate: Double): Biquad = Biquad().setHighCut(frequencyHz, q, rate)

        /**
         * Sets the one or two sections of a band of [type] into [into] from the index [at] and returns how many it
         * set. Each type reads only its own settings (spec FR-024): [gainDb] is the shelves' and the Bell's, [q] the
         * Bell's and the Notch's, [slope] the cuts', whose sections are Butterworth.
         */
        fun fill(
            type: EqBandType,
            frequencyHz: Double,
            gainDb: Double,
            q: Double,
            slope: EqSlope,
            rate: Double,
            into: Array<Biquad>,
            at: Int,
        ): Int = when (type) {
            EqBandType.LowCut -> when (slope) {
                EqSlope.Db12 -> {
                    into[at].setLowCut(frequencyHz, BUTTERWORTH_12, rate)
                    1
                }
                EqSlope.Db24 -> {
                    into[at].setLowCut(frequencyHz, BUTTERWORTH_24_FIRST, rate)
                    into[at + 1].setLowCut(frequencyHz, BUTTERWORTH_24_SECOND, rate)
                    2
                }
            }
            EqBandType.HighCut -> when (slope) {
                EqSlope.Db12 -> {
                    into[at].setHighCut(frequencyHz, BUTTERWORTH_12, rate)
                    1
                }
                EqSlope.Db24 -> {
                    into[at].setHighCut(frequencyHz, BUTTERWORTH_24_FIRST, rate)
                    into[at + 1].setHighCut(frequencyHz, BUTTERWORTH_24_SECOND, rate)
                    2
                }
            }
            EqBandType.LowShelf -> {
                into[at].setLowShelf(frequencyHz, gainDb, rate)
                1
            }
            EqBandType.Bell -> {
                into[at].setBell(frequencyHz, gainDb, q, rate)
                1
            }
            EqBandType.Notch -> {
                into[at].setNotch(frequencyHz, q, rate)
                1
            }
            EqBandType.HighShelf -> {
                into[at].setHighShelf(frequencyHz, gainDb, rate)
                1
            }
        }

        /** The level in dB of sections whose `|H|²` multiply to [power]; never below [LEVEL_FLOOR_DB]. */
        fun levelDb(power: Double): Double = 10.0 * log10(max(power, FLOOR_POWER))
    }
}
