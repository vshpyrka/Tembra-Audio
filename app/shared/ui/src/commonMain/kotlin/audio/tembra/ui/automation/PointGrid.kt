package audio.tembra.ui.automation

import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GridSize

/**
 * How a point is placed just now (feature 015, spec FR-018, FR-026; research R18): Timeline's Snap and its zoom, which
 * are view state of the screen and not of the project. [snap] is the grid a point rests on; [fourDp] is how many beats
 * 4 dp span at the present zoom, the distance a point keeps from a place two points already share while Snap is off.
 */
data class PointGrid(val snap: GridSize = GridSize.Off, val fourDp: Beats = Beats.Zero) {
    /** The grid step in beats under [signature]; null with Snap off. */
    fun step(signature: TimeSignature): Beats? = snap.beatsOf(signature)

    /** How far a point stays from a place two points share: the grid step with Snap on, else [fourDp]. */
    fun gap(signature: TimeSignature): Beats = step(signature) ?: fourDp
}
