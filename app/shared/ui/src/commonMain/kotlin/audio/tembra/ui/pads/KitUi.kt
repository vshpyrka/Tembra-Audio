package audio.tembra.ui.pads

import androidx.compose.runtime.Immutable
import audio.tembra.core.drums.DrumKit

/**
 * A drum track's kit as the picker shows it (feature 014, spec FR-045, FR-063): [name] is one of the four names, or
 * "Unknown kit: tape" for a kit this version does not know, which is then shown disabled above the four ([known] is
 * false and [kit] null) while the track plays the first kit's sounds.
 */
@Immutable
data class KitUi(val name: String, val known: Boolean, val kit: DrumKit?)
