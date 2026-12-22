package audio.tembra.core.automation

import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.serialization.json.JsonObject

/**
 * The master's own curve (feature 015, spec FR-002; data-model.md §1.2): its volume's, and [kept], the curve objects
 * of settings this version does not know, as they were read. A master has no pan, so none can be stored. A project
 * without anything here holds no holder at all (`Project.masterAutomation` is null): [orNull].
 */
data class MasterAutomation(
    val volume: AutomationCurve? = null,
    val kept: PersistentList<JsonObject> = persistentListOf(),
) {
    /** How many curves this version knows here. */
    val curveCount: Int get() = if (volume != null) 1 else 0

    /** This holder, or null when nothing is left in it: the form the document keeps. */
    fun orNull(): MasterAutomation? = takeUnless { volume == null && kept.isEmpty() }
}
