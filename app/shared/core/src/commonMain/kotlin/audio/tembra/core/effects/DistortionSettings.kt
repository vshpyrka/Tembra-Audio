package audio.tembra.core.effects

import audio.tembra.core.metronome.TimeSignature
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The distortion's settings (feature 013, spec FR-021; contracts/effect-dsp.md "Settings", kind 1): a character,
 * Drive 0…1 (shown as a percentage), Tone 500 Hz…20 kHz (at 20 kHz nothing is removed), Mix 0…1 and Output
 * −24…+12 dB. Field order is the wire order.
 */
@Serializable
data class DistortionSettings(
    @SerialName("character") val character: DistortionCharacter = DistortionCharacter.Tube,
    @SerialName("drive") val drive: Float = 0.35f,
    @SerialName("tone") val toneHz: Float = 8000f,
    @SerialName("mix") val mix: Float = 1f,
    @SerialName("output") val outputDb: Float = 0f,
) : EffectSettings {

    override val type: EffectType get() = EffectType.Distortion

    /** character, drive, tone, mix, output. */
    override fun values(signature: TimeSignature): FloatArray = floatArrayOf(character.ordinal.toFloat(), drive, toneHz, mix, outputDb)

    override fun clamped(): DistortionSettings =
        copy(drive = Drive.clamp(drive), toneHz = Tone.clamp(toneHz), mix = Mix.clamp(mix), outputDb = Output.clamp(outputDb))

    companion object {
        val Drive: EffectSetting = EffectSetting.of<DistortionSettings>(
            id = "drive", name = "Drive", range = 0f..1f, default = 0.35f, law = SettingLaw.Linear, unit = SettingUnit.Percent,
            read = { it.drive }, write = { settings, value -> settings.copy(drive = value) },
        )
        val Tone: EffectSetting = EffectSetting.of<DistortionSettings>(
            id = "tone", name = "Tone", range = 500f..20_000f, default = 8000f, law = SettingLaw.Logarithmic, unit = SettingUnit.Hertz,
            read = { it.toneHz }, write = { settings, value -> settings.copy(toneHz = value) },
        )
        val Mix: EffectSetting = EffectSetting.of<DistortionSettings>(
            id = "mix", name = "Mix", range = 0f..1f, default = 1f, law = SettingLaw.Linear, unit = SettingUnit.Percent,
            read = { it.mix }, write = { settings, value -> settings.copy(mix = value) },
        )
        val Output: EffectSetting = EffectSetting.of<DistortionSettings>(
            id = "output", name = "Output", range = -24f..12f, default = 0f, law = SettingLaw.Linear, unit = SettingUnit.Decibel,
            read = { it.outputDb }, write = { settings, value -> settings.copy(outputDb = value) },
        )

        /** The four knobs in the contract's order. */
        val Settings: List<EffectSetting> = listOf(Drive, Tone, Mix, Output)
    }
}
