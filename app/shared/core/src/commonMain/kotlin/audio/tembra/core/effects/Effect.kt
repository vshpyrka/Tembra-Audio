package audio.tembra.core.effects

import kotlinx.serialization.Serializable

/**
 * One effect of a rack (feature 013, spec FR-009, FR-013): a stable identity, its own switch and its settings, whose
 * class is its type. An effect that is off passes the sound unchanged and keeps its settings. Written to the document
 * as `{id, type, on, settings}` by [EffectSerializer].
 */
@Serializable(with = EffectSerializer::class)
data class Effect(
    val id: EffectId,
    val on: Boolean = true,
    val settings: EffectSettings,
) {
    /** The effect's type; null for one this version does not know (spec FR-038). */
    val type: EffectType? get() = settings.type
}
