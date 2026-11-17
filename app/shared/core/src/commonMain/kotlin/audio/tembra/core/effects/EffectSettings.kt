package audio.tembra.core.effects

import audio.tembra.core.metronome.TimeSignature

/**
 * An effect's settings as the project document holds them (feature 013, spec FR-068; data-model.md §1): values in the
 * units of contracts/effect-dsp.md, never knob travel. Closed: the five effects of this feature and
 * [UnknownEffectSettings] for an effect of a type this version does not know (spec FR-038), so every `when` over the
 * settings names all six. The classes hold plain values and never throw: a value's range is reported by the
 * document's validator and refused by `ProjectEditor` ([inRange]), and [clamped] is the constructor for live input.
 */
sealed interface EffectSettings {

    /** The effect these settings belong to; null for an effect of a type this version does not know. */
    val type: EffectType?

    /** True when every value is one the document may hold. */
    val inRange: Boolean get() = clamped() == this

    /**
     * The values the engine takes, in the ABI's parameter order (`EffectType.parameters`; contracts/effect-dsp.md
     * "Settings"), choices as whole numbers from 0. [signature] is the project's: the one value that depends on the
     * project is a delay's note value, which the engine takes in beats of the signature's unit. Empty for an effect
     * of an unknown type, which the engine never holds.
     */
    fun values(signature: TimeSignature): FloatArray

    /** These settings with every value held inside its range; a value that is not a number becomes its default. */
    fun clamped(): EffectSettings

    companion object {
        /** The continuous settings of [type] in the contract's order, one per knob; an equaliser's three for each band, band by band. */
        fun settingsOf(type: EffectType): List<EffectSetting> = when (type) {
            EffectType.Distortion -> DistortionSettings.Settings
            EffectType.ParametricEq -> EqSettings.Settings
            EffectType.Compressor -> CompressorSettings.Settings
            EffectType.Reverb -> ReverbSettings.Settings
            EffectType.Delay -> DelaySettings.Settings
        }

        /** The settings of a new effect of [type] (spec FR-011), which are also its preset "Default". */
        fun defaultOf(type: EffectType): EffectSettings = when (type) {
            EffectType.Distortion -> DistortionSettings()
            EffectType.ParametricEq -> EqSettings.Default
            EffectType.Compressor -> CompressorSettings()
            EffectType.Reverb -> ReverbSettings()
            EffectType.Delay -> DelaySettings()
        }
    }
}
