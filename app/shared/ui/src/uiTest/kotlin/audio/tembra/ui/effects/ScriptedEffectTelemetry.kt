package audio.tembra.ui.effects

import audio.tembra.engine.EffectLevels
import audio.tembra.ui.session.EffectTelemetry
import kotlin.concurrent.Volatile

/**
 * An [EffectTelemetry] fed by a script (feature 013, contracts/effects-ui.md "Tests"; T097; the pattern of
 * `ScriptedMixTelemetry`): [script] fills the readings the engine would publish for a frame time, so a compressor's
 * reduction meter and the marker on its curve can be driven frame by frame under a frozen clock. Every read is counted
 * and numbered as a block; [frames] counts the frame times that were read, which is what a session reads the engine for.
 * The counts are written where the readers run, on the main thread, and may be read by the test's own.
 */
class ScriptedEffectTelemetry(private val script: (frameNanos: Long, into: EffectLevels) -> Unit) : EffectTelemetry {
    @Volatile
    var reads: Int = 0
        private set

    @Volatile
    var frames: Int = 0
        private set

    @Volatile
    var lastFrameNanos: Long = Long.MIN_VALUE
        private set
    private var block = 0L

    override fun read(frameNanos: Long, into: EffectLevels) {
        reads++
        if (frameNanos != lastFrameNanos) frames++
        lastFrameNanos = frameNanos
        into.clear()
        script(frameNanos, into)
        into.block = ++block
    }

    companion object {
        /** Slot [slot]'s effect sounding with the reduction and the input level [reductionDb] and [inputDb] give when they are read. */
        fun sounding(slot: Int, reductionDb: () -> Float, inputDb: () -> Float): ScriptedEffectTelemetry = ScriptedEffectTelemetry { _, into ->
            into.reductionDb[slot] = reductionDb()
            into.inputDb[slot] = inputDb()
            into.activeMask = 1 shl slot
        }

        /** Every slot at rest: what the engine reads while nothing is watched. */
        fun silent(): ScriptedEffectTelemetry = ScriptedEffectTelemetry { _, _ -> }
    }
}
