package audio.tembra.core.curve

/**
 * The bounding box of a curve, written by [Curve.bounds] (contracts/curve-toolkit.md §A). One instance is kept by the
 * caller and filled again each time, so reading a box allocates nothing. [top] is the smallest `y` and [bottom] the
 * largest, as on a screen.
 */
class CurveBounds {

    var left: Float = 0f
        internal set

    var top: Float = 0f
        internal set

    var right: Float = 0f
        internal set

    var bottom: Float = 0f
        internal set

    val width: Float get() = right - left

    val height: Float get() = bottom - top

    internal fun set(left: Float, top: Float, right: Float, bottom: Float) {
        this.left = left
        this.top = top
        this.right = right
        this.bottom = bottom
    }

    /** Widens the box to reach the horizontal position [x]. */
    internal fun includeX(x: Float) {
        if (x < left) left = x
        if (x > right) right = x
    }

    /** Widens the box to reach the vertical position [y]. */
    internal fun includeY(y: Float) {
        if (y < top) top = y
        if (y > bottom) bottom = y
    }
}
