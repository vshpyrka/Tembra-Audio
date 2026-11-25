package audio.tembra.ui.session

import audio.tembra.engine.EffectsAudio
import kotlin.math.pow

/**
 * Draw-phase access to the live spectrum of the sound that enters a watched equaliser (feature 013, spec FR-073 and
 * FR-076; contracts/engine-c-abi-v9.md "Revision 10"; beside [EffectTelemetry]). [read] copies the latest bands the
 * session holds for watch slot [slot] (`ProjectSession.watchEffect`) into [into] and makes no engine call: the engine
 * works a spectrum out on the thread that asks, so the session asks at most thirty times a second on a background
 * dispatcher while an equaliser is watched and the transport is open, and the draw phase only ever copies. Never
 * through `StateFlow` (Constitution II).
 *
 * [into] has [BANDS] levels in dB. Band `i` covers the pitches from [bandEdgeHz]`(i)` to [bandEdgeHz]`(i + 1)`, that
 * is `20·1000^(i/96)` Hz to `20·1000^((i+1)/96)` Hz: 20 Hz to 20 kHz by equal ratios, 32 bands to a decade, the
 * equaliser plot's own pitch axis. A level is that of the loudest pitch in the band, where a sine of full scale reads
 * 0 dB and silence reads [FLOOR_DB], the least a band ever reads. It is the sound before the equaliser, the mono sum
 * of the two sides, whatever the equaliser's switch: the card adds its own curve.
 *
 * Returns true when the session holds bands for the slot. Returns false, with [FLOOR_DB] in every element, when it
 * holds none: the slot's effect is not an equaliser, the slot is empty or outside the eight, the transport is closed,
 * or the first reading of a new watch has not arrived (a thirtieth of a second). Bands at the floor with `true` are
 * an equaliser no sound passes: the picture has sunk. A shorter [into] gets the first bands, a longer one the floor
 * above them.
 *
 * The session's thread only (the main thread: composition, layout and draw); it allocates nothing.
 */
fun interface SpectrumTelemetry {
    fun read(slot: Int, into: FloatArray): Boolean

    companion object {
        /** The bands the session asks the engine for and the equaliser's plot draws. */
        const val BANDS = 96

        /** Silence, and the least a band reads, in dB. */
        const val FLOOR_DB = EffectsAudio.SPECTRUM_FLOOR_DB

        /** The low end of band 0. */
        const val LOW_HZ = 20f

        /** The bands span three decades: 20 Hz to 20 kHz. */
        const val SPAN = 1000f

        /** Edge [edge] of the bands in Hz, 0…[BANDS]: band `i` runs from edge `i` (included) to edge `i + 1`. */
        fun bandEdgeHz(edge: Int): Float = LOW_HZ * SPAN.pow(edge.toFloat() / BANDS)

        /** The middle of band [band] on the pitch axis, in Hz: where its level belongs on a plot. */
        fun bandCentreHz(band: Int): Float = LOW_HZ * SPAN.pow((band + 0.5f) / BANDS)

        /** A session that holds no bands for any slot: what a host without a session hands its plots, which then draw no spectrum. */
        val None: SpectrumTelemetry = SpectrumTelemetry { _, into ->
            into.fill(FLOOR_DB)
            false
        }
    }
}
