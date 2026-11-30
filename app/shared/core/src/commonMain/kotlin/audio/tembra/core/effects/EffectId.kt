package audio.tembra.core.effects

import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable

/**
 * An effect's identity (feature 013, spec FR-068): a UUID string from `IdGenerator.effectId()`, unique across the
 * project's tracks, clips and effects and unchanged for the effect's life, so a move keeps the card it belongs to.
 */
@JvmInline
@Serializable
value class EffectId(val value: String)
