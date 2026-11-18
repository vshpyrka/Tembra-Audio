package audio.tembra.ui.session

import audio.tembra.engine.EffectLevels

/**
 * Draw-phase access to the engine's effect readings (feature 013, research R15; the pattern of [MixTelemetry]):
 * [read] fills [into] from the engine's seqlock at most once per distinct [frameNanos], so a compressor card's
 * reduction meter and the marker on its curve share one read with every other card of the frame. Entry `n` holds the
 * readings of the effect watched in slot `n` (`ProjectSession.watchEffect`). Hot and replay-free by nature: a value is
 * only ever what the engine says now.
 */
fun interface EffectTelemetry {
    fun read(frameNanos: Long, into: EffectLevels)
}
