package audio.tembra.data.projects

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.project.ClipId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What the drum sequencer remembers of a project on the device (feature 014, spec FR-064; data-model §7): the pattern
 * last on show, the selected sound, the bar on show and the Loop and Follow switches. Part of `view.json`, never of
 * the document or the history. A missing object is these defaults; a clip the project no longer holds is ignored by
 * the reader (`PatternOnShow.resolve`). The Steps or Level mode is not kept.
 */
@Serializable
data class PadsViewState(
    @SerialName("pattern") val pattern: ClipId? = null,
    @SerialName("sound") @Serializable(with = SelectedSoundSerializer::class) val sound: DrumSound = DrumSound.Kick,
    @SerialName("bar") val bar: Int = 0,
    @SerialName("loop") val loop: Boolean = true,
    @SerialName("follow") val follow: Boolean = false,
)
