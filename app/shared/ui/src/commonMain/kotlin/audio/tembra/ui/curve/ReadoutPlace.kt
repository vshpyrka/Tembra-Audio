package audio.tembra.ui.curve

import androidx.compose.ui.unit.IntOffset
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where a readout of [width] by [height] pixels stands by the place ([x], [y]) of a plot, in the plot's own pixels
 * (feature 013, contracts/effects-ui.md "Design conformance"; spec FR-026, FR-046, FR-063, SC-010).
 *
 * Four places are tried, in this order: above the place, under it, to its right and to its left. Above and under, the
 * readout is centred on the place and stands [reach] from it; beside, it stands [reach] from it with its middle level
 * with it. Each is first held inside the plot, across and up and down. The readout takes the first of them in which it
 * covers nothing that has to stay on show: neither the place's own surroundings ([reach] to every side of it, where a
 * readout pushed back into the plot would lie on its own handle) nor the touch box, [box] pixels wide and tall, of any
 * of the plot's [others] handles, which could not be seen under it. Where every place covers something (a crowded plot,
 * the largest font sizes) it takes the one that covers least.
 *
 * Allocates nothing: it runs while a readout is placed, each frame of a drag.
 */
internal fun PlotTransform.readoutPlace(
    x: Float,
    y: Float,
    reach: Float,
    width: Int,
    height: Int,
    others: HandlePlaces = HandlePlaces.None,
    box: Float = 0f,
): IntOffset {
    val farthestLeft = max(0f, this.width - width)
    val farthestTop = max(0f, this.height - height)
    var bestLeft = 0f
    var bestTop = 0f
    var least = Float.POSITIVE_INFINITY
    for (place in 0 until PLACES) {
        val left = when (place) {
            ABOVE, UNDER -> x - width / 2f
            RIGHT -> x + reach
            else -> x - reach - width
        }.coerceIn(0f, farthestLeft)
        val top = when (place) {
            ABOVE -> y - reach - height
            UNDER -> y + reach
            else -> y - height / 2f
        }.coerceIn(0f, farthestTop)
        val covered = covered(left, top, width, height, x, y, reach, others, box)
        if (covered < least) {
            least = covered
            bestLeft = left
            bestTop = top
        }
        if (covered <= 0f) break
    }
    return IntOffset(bestLeft.wholePixel(), bestTop.wholePixel())
}

/**
 * How much of what has to stay on show a readout at ([left], [top]) covers, in square pixels: the surroundings of its
 * own place, [reach] to every side of ([x], [y]), and the [box] of each of the [others].
 */
private fun PlotTransform.covered(
    left: Float,
    top: Float,
    width: Int,
    height: Int,
    x: Float,
    y: Float,
    reach: Float,
    others: HandlePlaces,
    box: Float,
): Float {
    var area = shared(left, top, width, height, x, y, reach)
    val half = box / 2f
    if (half > 0f) {
        for (index in 0 until others.count) area += shared(left, top, width, height, pixelX(others.x(index)), pixelY(others.y(index)), half)
    }
    return area
}

/** The area a rectangle shares with the square [half] to every side of ([centreX], [centreY]); none where the two only touch. */
private fun shared(left: Float, top: Float, width: Int, height: Int, centreX: Float, centreY: Float, half: Float): Float {
    val across = min(left + width, centreX + half) - max(left, centreX - half)
    val down = min(top + height, centreY + half) - max(top, centreY - half)
    return if (across > TOUCHING && down > TOUCHING) across * down else 0f
}

/** A pixel position as a whole pixel; one that is not a number (a point read from an empty curve) is the origin. */
private fun Float.wholePixel(): Int = if (isNaN()) 0 else roundToInt()

/** The four places, in the order they are tried. */
private const val ABOVE = 0
private const val UNDER = 1
private const val RIGHT = 2
private const val PLACES = 4

/** Two edges this near, in pixels, touch: more than the sums leave between a readout and the place it stands `reach` from. */
private const val TOUCHING = 0.01f
