package audio.tembra.core.effects

import audio.tembra.core.metronome.TimeSignature
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The reverb's settings (feature 013, spec FR-031; contracts/effect-dsp.md "Settings", kind 4): Decay 0.2…10 s (how
 * long the ring lasts), Pre-delay 0…200 ms (the gap before it), Damping 0…1 (how much sooner the high pitches die)
 * and Mix 0…1. Field order is the wire order and the ABI's.
 */
@Serializable
data class ReverbSettings(
    @SerialName("decay") val decaySeconds: Float = 1.8f,
    @SerialName("preDelay") val preDelayMs: Float = 20f,
    @SerialName("damping") val damping: Float = 0.4f,
    @SerialName("mix") val mix: Float = 0.25f,
) : EffectSettings {

    override val type: EffectType get() = EffectType.Reverb

    /** decay, pre-delay, damping, mix. */
    override fun values(signature: TimeSignature): FloatArray = floatArrayOf(decaySeconds, preDelayMs, damping, mix)

    override fun clamped(): ReverbSettings =
        copy(decaySeconds = Decay.clamp(decaySeconds), preDelayMs = PreDelay.clamp(preDelayMs), damping = Damping.clamp(damping), mix = Mix.clamp(mix))

    companion object {
        val Decay: EffectSetting = EffectSetting.of<ReverbSettings>(
            id = "decay", name = "Decay", range = 0.2f..10f, default = 1.8f, law = SettingLaw.Logarithmic, unit = SettingUnit.Seconds,
            read = { it.decaySeconds }, write = { settings, value -> settings.copy(decaySeconds = value) },
        )
        val PreDelay: EffectSetting = EffectSetting.of<ReverbSettings>(
            id = "preDelay", name = "Pre-delay", range = 0f..200f, default = 20f, law = SettingLaw.Linear, unit = SettingUnit.Milliseconds,
            read = { it.preDelayMs }, write = { settings, value -> settings.copy(preDelayMs = value) },
        )
        val Damping: EffectSetting = EffectSetting.of<ReverbSettings>(
            id = "damping", name = "Damping", range = 0f..1f, default = 0.4f, law = SettingLaw.Linear, unit = SettingUnit.Percent,
            read = { it.damping }, write = { settings, value -> settings.copy(damping = value) },
        )
        val Mix: EffectSetting = EffectSetting.of<ReverbSettings>(
            id = "mix", name = "Mix", range = 0f..1f, default = 0.25f, law = SettingLaw.Linear, unit = SettingUnit.Percent,
            read = { it.mix }, write = { settings, value -> settings.copy(mix = value) },
        )

        /** The four knobs in the contract's order. */
        val Settings: List<EffectSetting> = listOf(Decay, PreDelay, Damping, Mix)
    }
}
