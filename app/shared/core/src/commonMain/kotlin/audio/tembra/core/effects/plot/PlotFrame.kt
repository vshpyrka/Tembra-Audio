package audio.tembra.core.effects.plot

import audio.tembra.core.curve.MutableCurve

/**
 * The picture of one effect's plot: what a plot builder's `fill` writes and what the plot draws (feature 013, spec
 * FR-022, FR-025, FR-029, FR-032, FR-035; data-model.md §1). One frame is kept per plot and filled in place, so
 * filling allocates nothing once its curves have grown; it is not safe for use from two threads at once.
 *
 * Every number is in the plot's unit square: `x` from the left edge 0 to the right edge 1, `y` from the bottom 0 to
 * the top 1. A position outside 0…1 lies outside the plot and is cut off by whoever draws it (an equaliser's cut far
 * below −18 dB, an echo later than the axis reaches). The arrays have the same size in every frame and keep it, and
 * each has a count of the entries that are drawn; [set] copies a frame, so two frames can be blended number by number.
 *
 * What each part holds, per effect:
 *
 * | | Distortion | Parametric EQ | Compressor | Reverb | Delay |
 * |---|---|---|---|---|---|
 * | `curves[0]`, the main curve | out against in, per side a line, a knee and a flat top | the level change against pitch; its area is this curve closed along [baseline] | level out against level in, cut at the top edge | the ring, falling from the pre-delay | the falling curve through the echoes' tops |
 * | `curves[1]`, the second curve | the dashed diagonal ("unchanged") | none | the dashed diagonal | the highs' fainter ring | with ping-pong the first curve's mirror below the middle line, otherwise none |
 * | [points] | the Drive handle on the curve, then the centre mark | a node per band, 1 to 4 | Threshold on the curve, then Ratio at the right edge | the ring's end on the baseline, the marker's handle at the top, the ring's start | the first echo's top, the second echo's top |
 * | [bars] | none | none | none | the plain sound at the left edge | the plain sound at the left edge, then the echoes 1 to 6 |
 * | [markers] | none | none | none | the pre-delay | none |
 * | [gridX] | none | 20 Hz, 100 Hz, 1 kHz, 10 kHz, 20 kHz | none | none | in time: the beats 1 to 8; free: 0.5, 1, 2, 4 and 8 s |
 * | [gridY] | none | −12, −6, 0, +6, +12 dB | none | none | none |
 * | [baseline] | 0 | 0.5, the 0 dB line | 0 | 0 | 0, or 0.5 with ping-pong: the middle line |
 *
 * The labels of the vertical grid lines are the builder's `gridLabels`, one for each entry of [gridX] in its order.
 * With ping-pong the middle line is marked "L" above it and "R" below it.
 */
class PlotFrame {

    /**
     * The plot's curves: the main one first, then the second, which is drawn fainter (the reverb's highs, ping-pong's
     * mirror) or dashed (the diagonal of the distortion and of the compressor). Both always exist; [curveCount] of
     * them are drawn and one beyond it is empty. A curve with one point and no segment (a delay with one echo) and an
     * empty one (no echo at all) draw nothing.
     */
    val curves: Array<MutableCurve> = Array(MAX_CURVES) { MutableCurve() }

    /** How many of [curves] are drawn, 0 to [MAX_CURVES]. */
    var curveCount: Int = 0

    /**
     * Handles, nodes and marks: `x` at `2·i` and `y` at `2·i + 1` ([pointX], [pointY]). The first [handleCount] are
     * the positions of the plot's handles in the order of its `handles`; those after them, up to [pointCount], are
     * marks that nothing drags (the distortion's centre). A handle that is not offered at the moment (the
     * compressor's Ratio while Threshold is above −3 dB) keeps its place behind the count.
     */
    val points: FloatArray = FloatArray(POINT_SIZE * MAX_POINTS)

    /** How many of [points] are drawn, 0 to [MAX_POINTS]. */
    var pointCount: Int = 0

    /** How many of the drawn [points], from the first, are handles. */
    var handleCount: Int = 0

    /**
     * Upright bars: `x` at `3·i`, the end a bar stands on at `3·i + 1` and its tip at `3·i + 2` ([barX], [barBase],
     * [barTip]); a bar is drawn from its base to its tip. Bar 0 is the plain sound at the left edge and the bars
     * after it a delay's echoes in order. A bar's base is [baseline], and its tip lies above it, except with
     * ping-pong: an odd echo stands on the middle line with its tip above it (left), an even echo hangs from it with
     * its tip below (right), a level of 1 reaching half the plot's height on its side, and the plain sound, which is
     * on both sides, spans the line from its base below to its tip above. An echo that is left out (under the floor)
     * keeps its place behind [barCount] with its tip on its base, so a bar can grow where it belongs.
     */
    val bars: FloatArray = FloatArray(BAR_SIZE * MAX_BARS)

    /** How many of [bars] are drawn, 0 to [MAX_BARS]. */
    var barCount: Int = 0

    /** The `x` of dashed upright lines over the whole height: the reverb's pre-delay, whose label is `ReverbPlot.markerLabel`. */
    val markers: FloatArray = FloatArray(MAX_MARKERS)

    /** How many of [markers] are drawn. */
    var markerCount: Int = 0

    /**
     * The `x` of the upright grid lines, from left to right; a line at 0 or at 1 lies on the plot's edge and is there
     * for its label. The builder's `gridLabels` has a label for each, in this order.
     */
    val gridX: FloatArray = FloatArray(MAX_GRID)

    /** How many of [gridX] are drawn. */
    var gridXCount: Int = 0

    /** The `y` of the level grid lines, from the bottom up; they carry no label. */
    val gridY: FloatArray = FloatArray(MAX_GRID)

    /** How many of [gridY] are drawn. */
    var gridYCount: Int = 0

    /**
     * The height of the line the picture stands on: 0 for the plot's bottom edge, where nothing more is drawn, and
     * 0.5 for the equaliser's 0 dB line and ping-pong's middle line, which is drawn stronger than the grid. The
     * equaliser's tinted area is its curve closed along this line; with ping-pong "L" is written above it and "R"
     * below.
     */
    var baseline: Float = 0f

    private var rowXs = FloatArray(0)
    private var rowYs = FloatArray(0)
    private var eqSections: Array<Biquad>? = null

    /** The points the main curve has been given room for by [reserve]; 0 for a curve that grows as it is drawn. */
    private var curveRoom = 0

    /** The horizontal position of point [index]. */
    fun pointX(index: Int): Float = points[index * POINT_SIZE]

    /** The vertical position of point [index]. */
    fun pointY(index: Int): Float = points[index * POINT_SIZE + 1]

    /** The horizontal position of bar [index]. */
    fun barX(index: Int): Float = bars[index * BAR_SIZE]

    /** The height of the end bar [index] stands on. */
    fun barBase(index: Int): Float = bars[index * BAR_SIZE + 1]

    /** The height of the tip of bar [index]: above its base, or below it for an echo on ping-pong's right side. */
    fun barTip(index: Int): Float = bars[index * BAR_SIZE + 2]

    /** Empties the frame: no curve, point, bar, marker or grid line, every number 0. Its storage is kept. */
    fun reset() {
        for (curve in curves) curve.reset()
        points.fill(0f)
        bars.fill(0f)
        markers.fill(0f)
        gridX.fill(0f)
        gridY.fill(0f)
        curveCount = 0
        pointCount = 0
        handleCount = 0
        barCount = 0
        markerCount = 0
        gridXCount = 0
        gridYCount = 0
        baseline = 0f
    }

    /** Makes this frame a copy of [other]: its curves, every number of its arrays, also behind the counts, and the counts. */
    fun set(other: PlotFrame) {
        if (other === this) return
        reserve(other.curveRoom)
        for (index in curves.indices) curves[index].set(other.curves[index])
        other.points.copyInto(points)
        other.bars.copyInto(bars)
        other.markers.copyInto(markers)
        other.gridX.copyInto(gridX)
        other.gridY.copyInto(gridY)
        curveCount = other.curveCount
        pointCount = other.pointCount
        handleCount = other.handleCount
        barCount = other.barCount
        markerCount = other.markerCount
        gridXCount = other.gridXCount
        gridYCount = other.gridYCount
        baseline = other.baseline
    }

    /** Writes point [index]. */
    internal fun point(index: Int, x: Float, y: Float) {
        points[index * POINT_SIZE] = x
        points[index * POINT_SIZE + 1] = y
    }

    /** Writes bar [index]. */
    internal fun bar(index: Int, x: Float, base: Float, tip: Float) {
        bars[index * BAR_SIZE] = x
        bars[index * BAR_SIZE + 1] = base
        bars[index * BAR_SIZE + 2] = tip
    }

    /**
     * The horizontal positions of a row of at least [size] points on its way through `ThroughPoints`: scratch that
     * lives with the frame, allocated when first asked for and when more are needed. [rowY] is its other half.
     */
    internal fun rowX(size: Int): FloatArray {
        if (rowXs.size < size) rowXs = FloatArray(size)
        return rowXs
    }

    /** The heights of the row of [rowX]. */
    internal fun rowY(size: Int): FloatArray {
        if (rowYs.size < size) rowYs = FloatArray(size)
        return rowYs
    }

    /**
     * Makes room, once, for a main curve drawn through as many as [points] points, so that a plot whose number of
     * points changes with its settings never has to grow the frame while it is dragged. The main curve is emptied;
     * a frame that has the room already is left as it is. A frame that copies one with such room ([set]) takes the
     * same room first, so copying allocates nothing either once it has been done.
     */
    internal fun reserve(points: Int) {
        if (curveRoom >= points) return
        curveRoom = points
        val curve = curves[0]
        curve.moveTo(0f, 0f)
        repeat(points - 1) { curve.cubicTo(0f, 0f, 0f, 0f, 0f, 0f) }
        curve.work(points)
        curve.reset()
    }

    /** The sections of an equaliser being drawn: scratch that lives with the frame, made when first asked for. */
    internal fun sections(): Array<Biquad> = eqSections ?: Array(MAX_SECTIONS) { Biquad() }.also { eqSections = it }

    companion object {
        /** A frame has the main curve and one more. */
        const val MAX_CURVES: Int = 2

        /** The most points a plot has: the equaliser's four nodes. */
        const val MAX_POINTS: Int = 4

        /** The most bars a plot has: a delay's plain sound and six echoes. */
        const val MAX_BARS: Int = 7

        /** The most dashed markers a plot has: the reverb's pre-delay. */
        const val MAX_MARKERS: Int = 1

        /** The most grid lines a plot has in one direction: a delay's eight beats. */
        const val MAX_GRID: Int = 8

        private const val POINT_SIZE = 2
        private const val BAR_SIZE = 3

        /** Four bands of at most two sections each. */
        private const val MAX_SECTIONS = 4 * Biquad.MAX_SECTIONS_PER_BAND
    }
}
