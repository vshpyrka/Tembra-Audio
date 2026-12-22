package audio.tembra.ui.pads

import androidx.compose.runtime.Immutable

/**
 * Where the pattern on show lies on Timeline (feature 014, spec FR-030): the project bar its clip starts in and the one
 * its last sixteenth lies in, both counted from 1, so a clip that a signature change left between bar lines names every
 * bar it touches. [canShorten] and [canLengthen] say whether the clip's end can move to its previous and next bar line.
 */
@Immutable
data class PlacementUi(val firstBar: Int, val lastBar: Int, val canShorten: Boolean, val canLengthen: Boolean) {
    /** "On Timeline: bars 9–16". */
    val text: String get() = PadsCopy.placement(firstBar, lastBar)
}
