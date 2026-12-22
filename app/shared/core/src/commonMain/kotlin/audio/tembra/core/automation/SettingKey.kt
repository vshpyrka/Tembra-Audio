package audio.tembra.core.automation

/**
 * Which knob of an effect a curve belongs to (feature 015, data-model.md §1.4): [name] is the setting's key in the
 * project document (013's `EffectSetting.id`: `"drive"`, `"frequency"`), [band] the equaliser band 0…3 for an
 * equaliser's settings and null for every other effect's.
 */
data class SettingKey(val name: String, val band: Int? = null)
