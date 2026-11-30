package audio.tembra.engine

import kotlin.math.floor
import kotlin.math.ln

/**
 * The effect kinds and settings the device and simulator tests send through the real engine (feature 013), each array
 * in its kind's own order (specs/013-track-effects/contracts/effect-dsp.md "Settings" and "Presets"). Written out as
 * plain numbers taken from the contract: these tests prove the binding, not the document's settings classes.
 */
internal object TestEffects {
    const val DISTORTION = 1
    const val EQ = 2
    const val COMPRESSOR = 3
    const val REVERB = 4
    const val DELAY = 5

    /** The five kinds, `TEMBRA_EFFECT_DISTORTION` … `TEMBRA_EFFECT_DELAY`. */
    val KINDS: IntRange = DISTORTION..DELAY

    /** The reference chain's source: a 220 Hz tone at −12 dB (`10^(−12/20)` of full scale). */
    const val REFERENCE_TONE_HZ = 220.0
    const val REFERENCE_TONE_PEAK = 0.251188643

    /** [kind] at the defaults of the DSP contract. */
    fun defaults(kind: Int): FloatArray = when (kind) {
        // character Tube, drive, tone, mix, output
        DISTORTION -> floatArrayOf(0f, 0.35f, 8000f, 1f, 0f)
        // per band: on, type (1 low shelf, 2 bell, 4 high shelf), frequency, gain, width, slope
        EQ -> floatArrayOf(
            1f, 1f, 100f, 0f, 1f, 0f,
            1f, 2f, 400f, 0f, 1f, 0f,
            1f, 2f, 2500f, 0f, 1f, 0f,
            1f, 4f, 8000f, 0f, 1f, 0f,
        )
        COMPRESSOR -> compressor(thresholdDb = -18f)
        // decay, pre-delay, damping, mix
        REVERB -> floatArrayOf(1.8f, 20f, 0.4f, 0.25f)
        // sync, time in ms, time in beats (a quarter note in 4/4), feedback, damping, ping-pong, mix
        DELAY -> floatArrayOf(1f, 350f, 1f, 0.35f, 0.3f, 0f, 0.3f)
        else -> error("no effect of kind $kind")
    }

    /** A compressor at [thresholdDb], its other settings at their defaults: ratio 4, attack 10 ms, release 150 ms, knee 6 dB, no make-up. */
    fun compressor(thresholdDb: Float): FloatArray = floatArrayOf(thresholdDb, 4f, 10f, 150f, 6f, 0f)

    /**
     * The reference chain of the host's renderer test, first to last as kind and settings: one of each effect at the
     * presets Warm Tube, Vocal Presence, Punchy, Small Room and Slapback.
     */
    val referenceChain: List<Pair<Int, FloatArray>> = listOf(
        // Warm Tube: Tube, drive 25 %, tone 5 kHz, mix 80 %, output 0 dB
        DISTORTION to floatArrayOf(0f, 0.25f, 5000f, 0.8f, 0f),
        // Vocal Presence: low cut 90 Hz at 12 dB/oct; bell 300 Hz −2.5 dB Q 1.2; bell 3.5 kHz +3.5 dB Q 1; high shelf 10 kHz +2 dB
        EQ to floatArrayOf(
            1f, 0f, 90f, 0f, 1f, 0f,
            1f, 2f, 300f, -2.5f, 1.2f, 0f,
            1f, 2f, 3500f, 3.5f, 1f, 0f,
            1f, 4f, 10000f, 2f, 1f, 0f,
        ),
        // Punchy: threshold −18 dB, ratio 5:1, attack 30 ms, release 80 ms, knee 3 dB, make-up 4 dB
        COMPRESSOR to floatArrayOf(-18f, 5f, 30f, 80f, 3f, 4f),
        // Small Room: decay 0.5 s, pre-delay 5 ms, damping 55 %, mix 18 %
        REVERB to floatArrayOf(0.5f, 5f, 0.55f, 0.18f),
        // Slapback: free 110 ms (the unused time in beats left at a quarter note), no feedback, damping 20 %, ping-pong off, mix 35 %
        DELAY to floatArrayOf(0f, 110f, 1f, 0f, 0.2f, 0f, 0.35f),
    )

    /**
     * The delay of the monitored-input tests (T129): free, 250 ms, feedback 80 %, no damping, ping-pong off, mix 50 %.
     * Its echoes go on for seconds after what fed them has stopped.
     */
    val echoes: FloatArray = floatArrayOf(0f, 250f, 1f, 0.8f, 0f, 0f, 0.5f)

    /** The bands the equaliser's plot asks the spectrum for (ABI revision 10; `SpectrumTelemetry.BANDS` in the UI). */
    const val SPECTRUM_BANDS = 96

    /** The tone of the spectrum tests, and its amplitude: 1 kHz at half of full scale, −6 dB. */
    const val SPECTRUM_TONE_HZ = 1000.0
    const val SPECTRUM_TONE_DB = -6.02f

    /** The band of [bands] that holds [hz]: band `i` runs from `20·1000^(i/bands)` Hz to `20·1000^((i+1)/bands)` Hz. */
    fun spectrumBandOf(hz: Double, bands: Int = SPECTRUM_BANDS): Int = floor(bands * ln(hz / 20.0) / ln(1000.0)).toInt()

    /** The loudest band of a spectrum. */
    fun loudestBand(bands: FloatArray): Int = bands.indices.maxBy { bands[it] }
}
