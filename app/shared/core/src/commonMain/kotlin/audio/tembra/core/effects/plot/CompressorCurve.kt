package audio.tembra.core.effects.plot

import audio.tembra.core.effects.CompressorSettings

/**
 * The compressor's gain computer (feature 013, spec FR-029, FR-037; contracts/effect-dsp.md "Compressor"; research
 * R9): the level that leaves for a steady level that enters, in dB. The same formula as the engine's and the oracle's;
 * the plot draws it, and the marker of the sound coming in sits on it. Attack and Release change how fast that level
 * is reached, not the level. Pure, and none of it allocates.
 */
object CompressorCurve {

    /**
     * The level out for the level [inDb] in, both in dB, with [settings]' threshold `T`, ratio `R`, knee `W` and
     * make-up `M`: the input up to `T − W/2`, the parabola `x + (1/R − 1)·(x − T + W/2)² / (2W)` across the knee,
     * `T + (x − T)/R` above it, the whole lifted by `M`. A knee of 0 dB is a sharp corner.
     */
    fun outDb(inDb: Float, settings: CompressorSettings): Float = outDb(
        inDb.toDouble(),
        settings.thresholdDb.toDouble(),
        settings.ratio.toDouble(),
        settings.kneeDb.toDouble(),
        settings.makeupDb.toDouble(),
    ).toFloat()

    /** [outDb] on plain numbers in double precision, for the plot's own arithmetic. */
    internal fun outDb(inDb: Double, threshold: Double, ratio: Double, knee: Double, makeup: Double): Double {
        val shaped = when {
            inDb <= threshold - knee / 2.0 -> inDb
            inDb < threshold + knee / 2.0 -> {
                val into = inDb - threshold + knee / 2.0
                inDb + (1.0 / ratio - 1.0) * into * into / (2.0 * knee)
            }
            else -> threshold + (inDb - threshold) / ratio
        }
        return shaped + makeup
    }
}
