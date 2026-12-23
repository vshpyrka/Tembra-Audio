package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.TempoMap
import kotlin.math.floor

/**
 * What the readout beside a point says (feature 015, data-model.md §4.2; spec FR-023): the [value] in the setting's
 * own unit ("−6.0 dB") and the [place] as bar and beat ("9.1"), with the sixteenth when the point lies off the beat
 * ("9.1.3").
 */
@Immutable
data class PointReadout(val value: String, val place: String) {
    companion object {
        fun of(beats: Beats, value: Float, scale: SettingScale, signature: TimeSignature): PointReadout = PointReadout(scale.format(value), place(beats, signature))

        /** "9.1" on a beat, "9.1.3" in the third sixteenth of that beat; bars, beats and sixteenths count from 1. */
        fun place(beats: Beats, signature: TimeSignature): String {
            val map = TempoMap(Tempo.Default, signature)
            val bar = map.barOf(beats)
            val beat = map.beatInBar(beats)
            val within = beats.value - floor(beats.value + ON_THE_BEAT)
            if (within < ON_THE_BEAT) return "$bar.$beat"
            val sixteenth = floor(within * SIXTEENTHS_PER_BEAT + ON_THE_BEAT).toInt().coerceIn(0, SIXTEENTHS_PER_BEAT - 1) + 1
            return "$bar.$beat.$sixteenth"
        }

        private const val SIXTEENTHS_PER_BEAT = 4

        /** How near a beat a place counts as on it: the last-bit error of beat arithmetic, as [TempoMap] allows. */
        private const val ON_THE_BEAT = 1e-9
    }
}
