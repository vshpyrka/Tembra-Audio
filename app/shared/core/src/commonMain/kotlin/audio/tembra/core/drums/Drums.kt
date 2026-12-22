package audio.tembra.core.drums

import audio.tembra.core.project.PersistentListSerializer
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What makes a track a drum track (feature 014, spec FR-007 to FR-009; data-model §1.2): its kit, its swing, the
 * settings of its eight sounds and its pattern clips in time order, which never overlap by editing. Field order is the
 * contract's wire order (contracts/document-and-session.md §1.1).
 */
@Serializable
data class Drums(
    @SerialName("kit") val kit: KitRef = KitRef.Default,
    @SerialName("swing") val swing: Swing = Swing.None,
    @SerialName("sounds") val sounds: SoundSettings = SoundSettings.Default,
    @SerialName("patternClips") @Serializable(with = PersistentListSerializer::class) val patternClips: PersistentList<PatternClip> = persistentListOf(),
)
