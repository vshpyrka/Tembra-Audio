package audio.tembra.ui.devtools

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import audio.tembra.core.curve.Bend
import audio.tembra.core.curve.BendPair
import audio.tembra.ui.curve.PlotTransform

/**
 * The state of the gallery's bend panel (feature 015, contracts/curve-toolkit-additions.md §1; spec FR-027): one
 * stretch between two points, from the lower left corner of the plot's unit square to its upper right one, so that the
 * plot's square is the stretch's own; the stretch's [bend]; and, once a tap has cut the stretch, the place of the cut
 * and the bends of its two parts (`Bend.split`). Nothing here knows of a lane, a project or the engine.
 *
 * All of it is snapshot state that changes in a handler and never while the plot is drawn: the plot reads it where it
 * draws, the handle where it is placed, and two lines of text where they are composed, the handle's readout and the
 * line under the plot.
 */
@Stable
internal class BendState {
    /** Where the unit square lies in the plot, set by [place] when the plot is measured, before the handle is placed. */
    val transform = PlotTransform()

    /** The stretch's shape. */
    var bend: Bend by mutableStateOf(Bend.Straight)
        private set

    /** Where the stretch is cut, a share of its length; not a number while it is whole. */
    var cut: Float by mutableFloatStateOf(Float.NaN)
        private set

    /** The bends of the part before the cut and of the part after it; straight while the stretch is whole. */
    var left: Bend by mutableStateOf(Bend.Straight)
        private set
    var right: Bend by mutableStateOf(Bend.Straight)
        private set

    /** Scratch for the two parts of a cut. */
    private val parts = BendPair()

    /** The plot's size in pixels and the room around its unit square. */
    fun place(width: Float, height: Float, padding: Float) {
        transform.set(width, height, padding, padding, padding, padding)
    }

    /** Where the bend handle stands in the unit square: half way along the stretch, on it. */
    fun handle(): Offset = Offset(HALF, bend.handle)

    /**
     * The handle was carried to [height] of the unit square: the stretch takes the bend that puts its handle there, or
     * as near as a bend goes, a quarter and three quarters of the way up (`Bend.moulded`). A cut stays where it is and
     * its two parts follow.
     */
    fun mould(height: Float) {
        bend = bend.moulded(height)
        divide()
    }

    /** One step of the handle up the plot, down it for a negative [direction]. */
    fun step(direction: Int) {
        mould(bend.handle + direction * STEP)
    }

    /** One page of the handle up the plot, down it for a negative [direction]. */
    fun page(direction: Int) {
        mould(bend.handle + direction * PAGE)
    }

    /** The straight stretch again: what Home and a double tap on the handle do. */
    fun straighten() {
        bend = Bend.Straight
        divide()
    }

    /**
     * A tap at the plot's pixel column [pixelX]: the stretch is cut there, at that share of its length. A tap beside
     * the stretch, in the room around its square, makes it whole again.
     */
    fun cutAt(pixelX: Float) {
        val share = transform.unitX(pixelX)
        cut = if (share > 0f && share < 1f) share else Float.NaN
        divide()
    }

    /** The bends of the two parts of the stretch as it is bent and cut now. */
    private fun divide() {
        val at = cut
        if (at.isNaN()) {
            left = Bend.Straight
            right = Bend.Straight
            return
        }
        bend.split(at, parts)
        left = parts.left
        right = parts.right
    }

    companion object {
        /** How far a key's step and a page move the handle, in the unit square. */
        const val STEP: Float = 0.01f
        const val PAGE: Float = 0.1f

        private const val HALF = 0.5f
    }
}
