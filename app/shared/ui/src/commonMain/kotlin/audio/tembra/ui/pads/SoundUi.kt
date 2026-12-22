package audio.tembra.ui.pads

import androidx.compose.runtime.Immutable
import audio.tembra.core.drums.DrumSound

/**
 * One of a drum track's eight sounds as its pad and its controls show it (feature 014, data-model §4.2): its level in
 * decibels, its two switches and whether it is heard ([audible]: not muted, and soloed or no sound of the track is).
 */
@Immutable
data class SoundUi(
    val sound: DrumSound,
    val gainDb: Float,
    val muted: Boolean,
    val soloed: Boolean,
    val audible: Boolean,
) {
    val name: String get() = PadsCopy.sound(sound)
}
