package audio.tembra.core.curve

/**
 * The point of a curve nearest to a position, written by [Curve.nearest] (contracts/curve-toolkit.md §A). One
 * instance is kept by the caller and filled again each time, so a search allocates nothing.
 *
 * [segment] and [t] say where on the curve the point lies, [x] and [y] where that is, and [distance] how far it is
 * from the position asked about. Before any search, and after one on an empty curve, [segment] is `-1`, the point is
 * `NaN` and the distance infinite.
 */
class CurveNearest {

    var segment: Int = NO_SEGMENT
        internal set

    var t: Float = 0f
        internal set

    var x: Float = Float.NaN
        internal set

    var y: Float = Float.NaN
        internal set

    var distance: Float = Float.POSITIVE_INFINITY
        internal set

    internal fun set(segment: Int, t: Float, x: Float, y: Float, distance: Float) {
        this.segment = segment
        this.t = t
        this.x = x
        this.y = y
        this.distance = distance
    }

    /** Forgets what was found, so that any point of a curve is nearer. */
    internal fun clear() {
        set(NO_SEGMENT, 0f, Float.NaN, Float.NaN, Float.POSITIVE_INFINITY)
    }

    internal companion object {
        /** The [segment] of a result that lies on no segment. */
        const val NO_SEGMENT = -1
    }
}
