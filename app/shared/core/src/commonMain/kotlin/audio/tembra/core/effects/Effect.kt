package audio.tembra.core.effects

import audio.tembra.core.automation.EffectAutomation
import kotlinx.serialization.Serializable

/**
 * One effect of a rack (feature 013, spec FR-009, FR-013): a stable identity, its own switch and its settings, whose
 * class is its type. An effect that is off passes the sound unchanged and keeps its settings. Since feature 015 it
 * carries the curves of its knobs ([automation]), which leave with it and come back with its undo. Written to the
 * document as `{id, type, on, settings}`, with `automation` after them when it holds something, by [EffectSerializer].
 */
@Serializable(with = EffectSerializer::class)
data class Effect(
    val id: EffectId,
    val on: Boolean = true,
    val settings: EffectSettings,
    val automation: EffectAutomation = EffectAutomation.None,
) {
    /** The effect's type; null for one this version does not know (spec FR-038). */
    val type: EffectType? get() = settings.type
}
