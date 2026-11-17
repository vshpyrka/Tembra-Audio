package audio.tembra.core.effects

import audio.tembra.core.project.PersistentListSerializer
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A track's or the master's rack (feature 013, spec FR-009, FR-013): its switch and at most [MAX] effects in the
 * order the sound passes them. A rack that is off keeps each effect's own switch, so switching it on restores exactly
 * the effects that were on. The limit is a rule of `ProjectEditor` (rejecting) and of the document's validator
 * (reporting), not of the constructor.
 */
@Serializable
data class EffectRack(
    @SerialName("on") val on: Boolean = true,
    @SerialName("chain") @Serializable(with = PersistentListSerializer::class) val chain: PersistentList<Effect> = persistentListOf(),
) {
    /** How many effects change the sound: those that are on and of a type this version knows, none while the rack is off. */
    val sounding: Int get() = if (on) chain.count { it.on && it.type != null } else 0

    companion object {
        /** A rack holds eight effects (spec FR-009). */
        const val MAX = 8

        /** The rack of a new track and of a new project's master. */
        val Empty: EffectRack = EffectRack()
    }
}
