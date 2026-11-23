package audio.tembra.ui.curve

import androidx.compose.ui.unit.IntOffset
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Where a readout of [width] by [height] pixels stands beside the place ([x], [y]) of a plot, in the plot's own pixels
 * (feature 013, contracts/effects-ui.md "Design conformance"; spec FR-026, FR-046, FR-063): [reach] to the right of the
 * place where the plot has room, otherwise as far to its left, its middle level with the place. A readout too wide for
 * either side (the largest font sizes, a narrow plot) stands above the place, or under it where there is no room above,
 * and is held inside the plot's width, so it is never cut off at the plot's edge. In every case it is held inside the
 * plot's height. Allocates nothing: it runs while a readout is placed, each frame of a drag.
 */
internal fun PlotTransform.readoutPlace(x: Float, y: Float, reach: Float, width: Int, height: Int): IntOffset {
    val fitsRight = x + reach + width <= this.width
    val fitsLeft = x - reach - width >= 0f
    val left = when {
        fitsRight -> x + reach
        fitsLeft -> x - reach - width
        else -> (x - width / 2f).coerceIn(0f, max(0f, this.width - width))
    }
    val top = when {
        fitsRight || fitsLeft -> y - height / 2f
        y - reach - height >= 0f -> y - reach - height
        else -> y + reach
    }
    return IntOffset(left.wholePixel(), top.coerceIn(0f, max(0f, this.height - height)).wholePixel())
}

/** A pixel position as a whole pixel; one that is not a number (a point read from an empty curve) is the origin. */
private fun Float.wholePixel(): Int = if (isNaN()) 0 else roundToInt()
