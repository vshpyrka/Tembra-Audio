package audio.tembra.core.project

import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.RackTarget
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentSetOf

/**
 * Replaces an effect's settings in one step of its own (feature 013, spec FR-014, FR-062): a chip, a band's switch,
 * a preset, a reset. The session never merges it with another edit; a continuous gesture is [AdjustEffect]. Rejected
 * for settings of another type than the effect's or with a value outside its range.
 *
 * [moved] names the settings the hand changed (feature 015, spec FR-041, FR-061): for a preset and "Reset to default"
 * every setting whose value on show differs from the new one, for a double tap to the default that setting even when
 * the stored value is the default already. Each one's curve, when it is on, is switched off in the same result.
 */
data class SetEffectSettings(
    val target: RackTarget,
    val id: EffectId,
    val settings: EffectSettings,
    val moved: PersistentSet<SettingKey> = persistentSetOf(),
) : ProjectEdit
