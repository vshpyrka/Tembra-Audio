package audio.tembra.engine

/**
 * One live effect of [FakeAudioEngine] (feature 013, data-model.md §2): what the engine would hold for the handle.
 * [values] is the handle's whole block of [EffectsAudio.MAX_PARAMS] settings, the first of them as last sent; the fake
 * knows no defaults, so a setting never sent reads 0.
 */
class FakeEffect internal constructor(
    /** The kind given to [EffectsAudio.createEffect]: 1 distortion, 2 equaliser, 3 compressor, 4 reverb, 5 delay. */
    val kind: Int,
    val values: FloatArray,
) {
    /** The effect's own switch; on from its create until [EffectsAudio.setEffectOn] says otherwise. */
    var on: Boolean = true
        internal set
}
