package audio.tembra.core.automation

import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.serialization.json.JsonObject

/**
 * The curves of one effect's knobs (feature 015, spec FR-002; data-model.md §1.2): at most one for each knob setting
 * of the effect's type, and [kept], the curve objects of settings this version does not know for that type, as they
 * were read. An effect without automation holds [None]; the document then writes nothing for it.
 */
data class EffectAutomation(
    val curves: PersistentMap<SettingKey, AutomationCurve> = persistentMapOf(),
    val kept: PersistentList<JsonObject> = persistentListOf(),
) {
    /** True when the document writes nothing for it. */
    val isEmpty: Boolean get() = curves.isEmpty() && kept.isEmpty()

    companion object {
        val None: EffectAutomation = EffectAutomation()
    }
}
