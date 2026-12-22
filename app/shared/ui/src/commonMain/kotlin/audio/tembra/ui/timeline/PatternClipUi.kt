package audio.tembra.ui.timeline

import androidx.compose.runtime.Immutable
import audio.tembra.core.drums.PatternMiniature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId

/**
 * One pattern clip as a drum track's lane draws it (feature 014, spec FR-017, FR-019; data-model §4.3): its span in
 * beats, the [miniature] of its pattern and the two numbers its announcement reads, the bar it starts in ([startBar],
 * from 1) and how many bars it covers ([bars], a last partial one counted as one).
 */
@Immutable
data class PatternClipUi(
    val id: ClipId,
    val name: String,
    val startBeats: Beats,
    val lengthBeats: Beats,
    val miniature: PatternMiniature,
    val startBar: Int,
    val bars: Int,
) {
    val endBeats: Beats get() = startBeats + lengthBeats
}
