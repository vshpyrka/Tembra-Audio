package audio.tembra.core.effects

import audio.tembra.core.metronome.TimeSignature
import kotlinx.serialization.json.JsonObject

/**
 * An effect this version cannot read (feature 013, spec FR-038): a type it does not know, or a known type whose
 * settings hold a choice or a value it cannot read. [wireType] is the type the document names and [raw] the whole
 * effect object as it was read, which is what `EffectSerializer` writes back, so the project keeps the effect
 * unchanged. It has no values for the engine (the sound passes it), is always in range, and accepts only a move and
 * a remove from `ProjectEditor`.
 */
data class UnknownEffectSettings(val wireType: String, val raw: JsonObject) : EffectSettings {

    override val type: EffectType? get() = null

    override val inRange: Boolean get() = true

    override fun values(signature: TimeSignature): FloatArray = FloatArray(0)

    override fun clamped(): UnknownEffectSettings = this
}
