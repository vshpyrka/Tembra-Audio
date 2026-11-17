package audio.tembra.engine

/**
 * Mutable mirror of `tembra_effect_levels` (feature 013, contracts/engine-c-abi-v9.md; data-model.md §2), one per
 * reader, filled by [EffectsAudio.readEffects] without allocation from the engine's seqlock. Read in draw lambdas (a
 * compressor card's reduction meter and the marker on its curve) and by the card's 10 Hz mirror; never through
 * `StateFlow`. Entry `n` holds the readings of the effect watched in slot `n` ([EffectsAudio.watchEffect]); an empty
 * slot reads zeros with its bit of [activeMask] clear, as every slot does while the transport is closed.
 */
class EffectLevels {
    /** The render block that wrote the record. */
    var block: Long = 0L

    /** Per slot, the block's deepest gain reduction in dB: 0 or below. */
    val reductionDb: FloatArray = FloatArray(SLOTS)

    /** Per slot, the block's input peak in dBFS; −120 at silence. */
    val inputDb: FloatArray = FloatArray(SLOTS)

    /** Bit `n` while slot `n`'s effect sounded in the block. */
    var activeMask: Int = 0

    fun copyFrom(other: EffectLevels) {
        block = other.block
        other.reductionDb.copyInto(reductionDb)
        other.inputDb.copyInto(inputDb)
        activeMask = other.activeMask
    }

    /** Everything back to zeros, what the engine reads while the transport is closed. */
    fun clear() {
        block = 0L
        reductionDb.fill(0f)
        inputDb.fill(0f)
        activeMask = 0
    }

    companion object {
        /** `TEMBRA_EFFECT_WATCH_SLOTS`. */
        const val SLOTS = 8
    }
}
