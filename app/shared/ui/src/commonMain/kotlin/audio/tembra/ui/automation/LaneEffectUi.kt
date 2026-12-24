package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.core.effects.EffectId
import kotlinx.collections.immutable.ImmutableList

/**
 * One effect of the row's rack in the list of a lane's settings, which opens to its settings (feature 015,
 * data-model.md §4.2; spec FR-012). Only an effect of a type this version knows has one: an unknown effect has no knob
 * to list.
 */
@Immutable
data class LaneEffectUi(
    val effect: EffectId,
    /** The effect's place in the rack, from 0: what its tag carries (`automation.list.effect.<index>`). */
    val index: Int,
    /** "Parametric EQ", a second one of the type "Parametric EQ 2" (`AutomationCopy.effect`). */
    val label: String,
    /** The effect's knobs of FR-002 in the order of `EffectSettings.settingsOf(type)`, each named by `AutomationCopy.title`. */
    val entries: ImmutableList<LaneEntryUi>,
)
