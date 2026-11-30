package audio.tembra.ui.effects

import audio.tembra.ui.session.SpectrumTelemetry
import kotlin.concurrent.Volatile

/**
 * A [SpectrumTelemetry] fed by a script (feature 013, T179; contracts/effects-ui.md "Tests"; beside
 * [ScriptedEffectTelemetry]): [script] writes the levels the session would hold for a watch slot, band by band in dB,
 * and answers whether it holds any, so an equaliser's spectrum can be driven frame by frame under a frozen clock. As
 * the session does, a read that holds no bands leaves the floor in every band. Every read is counted and the slot of
 * the last one kept; both are written where the plot reads, on the main thread, and may be read by the test's own.
 */
class ScriptedSpectrumTelemetry(private val script: (slot: Int, into: FloatArray) -> Boolean) : SpectrumTelemetry {
    @Volatile
    var reads: Int = 0
        private set

    @Volatile
    var lastSlot: Int = Int.MIN_VALUE
        private set

    override fun read(slot: Int, into: FloatArray): Boolean {
        reads++
        lastSlot = slot
        into.fill(SpectrumTelemetry.FLOOR_DB)
        val held = script(slot, into)
        if (!held) into.fill(SpectrumTelemetry.FLOOR_DB)
        return held
    }

    companion object {
        /** Slot [slot] holding bands, each at the level [levelDb] gives for it when it is read; no other slot holds any. */
        fun sounding(slot: Int, levelDb: (band: Int) -> Float): ScriptedSpectrumTelemetry = ScriptedSpectrumTelemetry { asked, into ->
            if (asked == slot) {
                for (band in into.indices) into[band] = levelDb(band)
            }
            asked == slot
        }

        /** No slot holds bands: what the session answers while no equaliser is watched or the transport is closed. */
        fun resting(): ScriptedSpectrumTelemetry = ScriptedSpectrumTelemetry { _, _ -> false }
    }
}
