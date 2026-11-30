package audio.tembra.ui.curve

import kotlin.math.max

/**
 * Where a plot's unit square lies on the screen (feature 013, contracts/curve-toolkit.md §B; spec FR-039, research R4):
 * the mapping between plot coordinates, `x` from 0 at the left to 1 at the right and `y` from 0 at the BOTTOM to 1 at
 * the top, and the pixels of a plot of a given size inside a padding, in both directions.
 *
 * A plain holder, not snapshot state: its owner calls [set] when the plot's size is known, in its layout (before the
 * handles laid over it are placed) and again in its draw scope, and reads it in the same phases. Nothing here allocates,
 * so every member may run each frame. A square with no room inside its padding has no size: every unit position maps to
 * its one pixel, and every pixel back to 0.
 */
internal class PlotTransform {

    /** The plot's whole width in pixels, padding included. */
    var width: Float = 0f
        private set

    /** The plot's whole height in pixels, padding included. */
    var height: Float = 0f
        private set

    /** The pixel column of `x = 0`. */
    var left: Float = 0f
        private set

    /** The pixel row of `y = 1`. */
    var top: Float = 0f
        private set

    /** The pixel column of `x = 1`. */
    var right: Float = 0f
        private set

    /** The pixel row of `y = 0`. */
    var bottom: Float = 0f
        private set

    /** Places the unit square inside a plot of [width] by [height] pixels, the four paddings in from its edges. */
    fun set(
        width: Float,
        height: Float,
        paddingLeft: Float = 0f,
        paddingTop: Float = 0f,
        paddingRight: Float = 0f,
        paddingBottom: Float = 0f,
    ) {
        this.width = width
        this.height = height
        left = paddingLeft
        top = paddingTop
        right = max(paddingLeft, width - paddingRight)
        bottom = max(paddingTop, height - paddingBottom)
    }

    /** The pixel column of the horizontal plot position [x]. */
    fun pixelX(x: Float): Float = left + x * (right - left)

    /** The pixel row of the vertical plot position [y]: a larger `y` is higher on the screen. */
    fun pixelY(y: Float): Float = bottom - y * (bottom - top)

    /** The horizontal plot position of the pixel column [pixelX]; outside `0..1` beside the square. */
    fun unitX(pixelX: Float): Float {
        val span = right - left
        return if (span > 0f) (pixelX - left) / span else 0f
    }

    /** The vertical plot position of the pixel row [pixelY]; outside `0..1` above and below the square. */
    fun unitY(pixelY: Float): Float {
        val span = bottom - top
        return if (span > 0f) (bottom - pixelY) / span else 0f
    }
}
