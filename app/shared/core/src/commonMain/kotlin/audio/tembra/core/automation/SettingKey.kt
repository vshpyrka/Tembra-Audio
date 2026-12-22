package audio.tembra.core.automation

import audio.tembra.core.effects.EffectSetting
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType

/**
 * Which knob of an effect a curve belongs to (feature 015, data-model.md §1.4): [name] is the setting's key in the
 * project document (013's `EffectSetting.id`: `"drive"`, `"frequency"`), [band] the equaliser band 0…3 for an
 * equaliser's settings and null for every other effect's.
 */
data class SettingKey(val name: String, val band: Int? = null) {

    /** The knob of an effect of [type] this key names; null when the type has none (a switch, a choice, another effect's). */
    fun settingOf(type: EffectType): EffectSetting? = EffectSettings.settingsOf(type).firstOrNull { it.id == name && it.band == band }

    companion object {
        /** The key of [setting]. */
        fun of(setting: EffectSetting): SettingKey = SettingKey(setting.id, setting.band)
    }
}
