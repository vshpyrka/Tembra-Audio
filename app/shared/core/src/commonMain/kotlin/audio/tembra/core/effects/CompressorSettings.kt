package audio.tembra.core.effects

import audio.tembra.core.metronome.TimeSignature
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The compressor's settings (feature 013, spec FR-028; contracts/effect-dsp.md "Settings", kind 3): Threshold
 * −60…0 dB, Ratio 1:1…20:1, Attack 0.1…200 ms, Release 10 ms…2 s, Knee 0…24 dB (0 is a sharp corner) and Make-up
 * 0…+24 dB. Field order is the wire order and the ABI's.
 */
@Serializable
data class CompressorSettings(
    @SerialName("threshold") val thresholdDb: Float = -18f,
    @SerialName("ratio") val ratio: Float = 4f,
    @SerialName("attack") val attackMs: Float = 10f,
    @SerialName("release") val releaseMs: Float = 150f,
    @SerialName("knee") val kneeDb: Float = 6f,
    @SerialName("makeup") val makeupDb: Float = 0f,
) : EffectSettings {

    override val type: EffectType get() = EffectType.Compressor

    /** threshold, ratio, attack, release, knee, make-up. */
    override fun values(signature: TimeSignature): FloatArray = floatArrayOf(thresholdDb, ratio, attackMs, releaseMs, kneeDb, makeupDb)

    override fun clamped(): CompressorSettings = copy(
        thresholdDb = Threshold.clamp(thresholdDb),
        ratio = Ratio.clamp(ratio),
        attackMs = Attack.clamp(attackMs),
        releaseMs = Release.clamp(releaseMs),
        kneeDb = Knee.clamp(kneeDb),
        makeupDb = Makeup.clamp(makeupDb),
    )

    companion object {
        val Threshold: EffectSetting = EffectSetting.of<CompressorSettings>(
            id = "threshold", name = "Threshold", range = -60f..0f, default = -18f, law = SettingLaw.Linear, unit = SettingUnit.Decibel,
            read = { it.thresholdDb }, write = { settings, value -> settings.copy(thresholdDb = value) },
        )
        val Ratio: EffectSetting = EffectSetting.of<CompressorSettings>(
            id = "ratio", name = "Ratio", range = 1f..20f, default = 4f, law = SettingLaw.RatioCubic, unit = SettingUnit.Ratio,
            read = { it.ratio }, write = { settings, value -> settings.copy(ratio = value) },
        )
        val Attack: EffectSetting = EffectSetting.of<CompressorSettings>(
            id = "attack", name = "Attack", range = 0.1f..200f, default = 10f, law = SettingLaw.Logarithmic, unit = SettingUnit.Milliseconds,
            read = { it.attackMs }, write = { settings, value -> settings.copy(attackMs = value) },
        )
        val Release: EffectSetting = EffectSetting.of<CompressorSettings>(
            id = "release", name = "Release", range = 10f..2000f, default = 150f, law = SettingLaw.Logarithmic, unit = SettingUnit.Milliseconds,
            read = { it.releaseMs }, write = { settings, value -> settings.copy(releaseMs = value) },
        )
        val Knee: EffectSetting = EffectSetting.of<CompressorSettings>(
            id = "knee", name = "Knee", range = 0f..24f, default = 6f, law = SettingLaw.Linear, unit = SettingUnit.Decibel,
            read = { it.kneeDb }, write = { settings, value -> settings.copy(kneeDb = value) },
        )
        val Makeup: EffectSetting = EffectSetting.of<CompressorSettings>(
            id = "makeup", name = "Make-up", range = 0f..24f, default = 0f, law = SettingLaw.Linear, unit = SettingUnit.Decibel,
            read = { it.makeupDb }, write = { settings, value -> settings.copy(makeupDb = value) },
        )

        /** The six knobs in the contract's order. */
        val Settings: List<EffectSetting> = listOf(Threshold, Ratio, Attack, Release, Knee, Makeup)
    }
}
