package audio.tembra.ui.timeline

import androidx.compose.runtime.Immutable
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.data.projects.OverviewStatus
import audio.tembra.data.projects.WaveformOverview

/**
 * One clip as the lane draws it (contracts/timeline-screen.md): its span in beats, the source
 * frames the waveform columns index, the overview (null while building or failed) and whether its audio is available.
 */
@Immutable
data class ClipUi(
    val id: ClipId,
    val assetId: AudioAssetId,
    val name: String,
    val startBeats: Beats,
    val lengthBeats: Beats,
    val offsetFrames: Long,
    val lengthFrames: Long,
    val sampleRate: Int,
    val overview: WaveformOverview?,
    val overviewStatus: OverviewStatus,
    val available: Boolean,
    val followsTempo: Boolean = true,
    /**
     * How long the clip plays on the timeline at the project's tempo, which is not its audio's length once it follows a
     * tempo other than its own.
     */
    val lengthSeconds: Double = lengthFrames.toDouble() / sampleRate,
) {
    val endBeats: Beats get() = startBeats + lengthBeats
}
