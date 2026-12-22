package audio.tembra.core.drums

import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A clip on a drum track (feature 014, spec FR-014 to FR-016; data-model §1.3): a start and a length in beats, the
 * pattern's bar that sounds at the clip's start ([offsetBars]), a name and one pattern of its own, never shared. The
 * pattern repeats without a gap for as long as the clip lasts and is cut at its end. Field order is the contract's
 * wire order. The start, the length and the offset's range are rules of `ProjectEditor` and `ProjectValidator`, not
 * of the constructor, so a document with a bad clip can still be reported.
 */
@Serializable
data class PatternClip(
    @SerialName("id") val id: ClipId,
    @SerialName("startBeats") val startBeats: Beats,
    @SerialName("lengthBeats") val lengthBeats: Beats,
    @SerialName("offsetBars") val offsetBars: Int = 0,
    @SerialName("name") val name: String,
    @SerialName("pattern") val pattern: Pattern,
) {
    /** Where the clip ends. */
    val endBeats: Beats get() = startBeats + lengthBeats
}
