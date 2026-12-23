package audio.tembra.core.automation

import audio.tembra.core.effects.EffectSetting
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.SettingLaw

/**
 * The scale of one knob of an effect (feature 015, data-model.md §1.5): feature 013's [setting] itself, with its
 * range, its default, its law and its steps. Of all the effects' knobs only an equaliser band's gain swings to both
 * sides of its default and settles on it. There is one scale for each setting: [of] gives it.
 */
class EffectSettingScale private constructor(val setting: EffectSetting) : SettingScale {
    override val range: ClosedFloatingPointRange<Float> get() = setting.range
    override val default: Float get() = setting.default
    override val law: TravelLaw = when (setting.law) {
        SettingLaw.Linear -> TravelLaw.Linear
        SettingLaw.Logarithmic -> TravelLaw.Logarithmic
        SettingLaw.RatioCubic -> TravelLaw.RatioCubic
    }
    override val settlesOnDefault: Boolean = setting.band != null && setting.id == BAND_GAIN
    override val centred: Boolean get() = settlesOnDefault

    override fun travelOf(value: Float): Float = setting.travelOf(value)

    override fun valueAt(travel: Float): Float = setting.valueOf(travel)

    override fun step(value: Float, steps: Int): Float = setting.step(value, steps)

    override fun page(value: Float, pages: Int): Float = setting.page(value, pages)

    override fun format(value: Float): String = setting.format(value)

    override fun shownAs(value: Float): Int = setting.unit.shownAs(value)

    override fun words(value: Float): String = setting.words(value)

    override fun toString(): String = "EffectSettingScale($setting)"

    companion object {
        private const val BAND_GAIN = "gain"

        /** Built once: a setting is one object, so its scale is found by that object. */
        private val scales: Map<EffectSetting, EffectSettingScale> =
            EffectType.entries.flatMap { EffectSettings.settingsOf(it) }.associateWith { EffectSettingScale(it) }

        /** The scale of [setting]: every setting of every effect type has its one. */
        fun of(setting: EffectSetting): EffectSettingScale = scales.getValue(setting)
    }
}
