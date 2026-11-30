package audio.tembra.ui.devtools

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.CurveBounds
import audio.tembra.core.curve.CurveNearest
import audio.tembra.core.curve.HandleLimit
import audio.tembra.core.curve.MutableCurve
import audio.tembra.ui.curve.PlotTransform
import audio.tembra.ui.curve.writeTo
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The free curve of the curve gallery and everything the gallery shows of it (feature 013, contracts/curve-toolkit.md
 * §C; spec User Story 7, FR-040, FR-042): three cubic segments in the plot's unit square (`x` from the left, `y` from
 * the bottom) that the toolkit moves, measures and cuts into straight pieces. It knows points, handles and curves and
 * nothing of effects, projects or sound.
 *
 * **Points.** The curve's ten points are addressed as the toolkit addresses them: the four the curve passes through at
 * 0, 3, 6 and 9 ([isAnchor]) and each segment's two handles between them. [movePoint] moves one as a drag does. A point
 * the curve passes through takes its handles along, so the curve passes it the way it did; a handle is mirrored through
 * its point onto the handle across (`MutableCurve.smoothJoin`), so every join stays smooth and only the two segments
 * beside it bend; a handle of the curve's first or last point bends its own segment alone. No point leaves the unit
 * square, and a point stops where a handle that moves with it would. [mould] moves the point of the curve a touch took
 * hold of (`MutableCurve.mould`).
 *
 * **Measures.** They are taken of the curve as it lies on the screen, in dp, since a plot is not square: the bounding
 * box (`Curve.bounds`), the straight pieces within [tolerance] dp (`Curve.flatten`), and for a touch the nearest point
 * and its distance (`Curve.nearest`), which is marked when it lies within [REACH_DP]. The toolkit measures an immutable
 * `Curve`, so each change of the curve makes one, in the handler that changes it; nothing here allocates while the plot
 * is drawn.
 *
 * **Phases.** Everything that changes with a drag is read where it is used, never while composing: [position],
 * [writeCurve], [writePieces], [pieceEnd], the box, [mark] and [touch] read a change counter, so the draw and placement
 * lambdas that call them run again after every change and nothing is recomposed. Three things are composed again when
 * they change, a line of text each: the readout of the one point a finger holds ([readout]; the points that moved with
 * it follow when the gesture ends, [settle]), [pieceCount] and [distance].
 *
 * One per gallery, remembered in the composition, used from the main thread only.
 */
internal class FreeCurveState {

    /** Where the plot's unit square lies on the screen. [place] sets it when the plot is measured, before its handles are placed. */
    val transform = PlotTransform()

    private val shape = MutableCurve(SEGMENTS).apply {
        moveTo(StartX[0], StartY[0])
        for (segment in 0 until SEGMENTS) {
            val at = segment * POINTS_PER_SEGMENT
            cubicTo(StartX[at + 1], StartY[at + 1], StartX[at + 2], StartY[at + 2], StartX[at + 3], StartY[at + 3])
        }
        for (join in 1 until SEGMENTS) smoothJoin(join)
    }

    /** Where each point stands at first: where Home and a double tap return it to. */
    private val homeX = FloatArray(shape.pointCount) { shape.x(it) }
    private val homeY = FloatArray(shape.pointCount) { shape.y(it) }

    /** Counts the changes of what is drawn, so a draw or placement lambda that read it looks again. */
    private val revision = mutableIntStateOf(0)
    private val readouts = List(shape.pointCount) { mutableStateOf(CurveGalleryCopy.position(shape.x(it), shape.y(it))) }

    /** The unit square's size on the screen, in dp; 0 until the plot has been measured. */
    private var widthDp = 0f
    private var heightDp = 0f

    /** The curve as it lies on the screen, in dp from the unit square's lower left corner: scratch, and the copy the toolkit measures. */
    private val screen = MutableCurve(SEGMENTS)
    private var measured: Curve? = null
    private val box = CurveBounds()
    private val pieces = MutableCurve()
    private val nearest = CurveNearest()

    /** The handles a mould may move, as they were before it: x, y pairs. */
    private val kept = FloatArray(2 * MOULDED_HANDLES)
    private val held = FloatArray(2)

    private val toleranceState = mutableFloatStateOf(DEFAULT_TOLERANCE_DP)

    /** The same tolerance for the arithmetic: [measure] also runs while the plot is laid out, where it reads no snapshot state. */
    private var toleranceDp = DEFAULT_TOLERANCE_DP

    /** The last touch and what it found, in the unit square; plain fields, read after [revision]. */
    private var marked = false
    private var markX = 0f
    private var markY = 0f
    private var touchX = 0f
    private var touchY = 0f
    private var heldSegment = 0
    private var heldFraction = 0f

    /** How far the straight pieces may leave the curve, in dp on the screen. */
    val tolerance: Float get() = toleranceState.floatValue

    /** How many straight pieces the curve is drawn as at [tolerance]; 0 until the plot has been measured. */
    var pieceCount: Int by mutableIntStateOf(0)
        private set

    /** Whether the plot has been touched beside its handles at all. */
    var touched: Boolean by mutableStateOf(false)
        private set

    /**
     * How far the last touch is from the point of the curve it marked, in dp on the screen; not a number while nothing
     * is marked: before any touch, and after one farther than [REACH_DP] from the curve.
     */
    var distance: Float by mutableFloatStateOf(Float.NaN)
        private set

    /** The number of the curve's points, handles included. */
    val pointCount: Int get() = shape.pointCount

    /** Whether the plot has a size, so that the curve has measures. */
    val isMeasured: Boolean get() = measured != null

    /** The point of the curve the last touch marked, in the unit square; unspecified while nothing is marked. Read in the draw phase. */
    val mark: Offset
        get() {
            revision.intValue
            return if (marked) Offset(markX, markY) else Offset.Unspecified
        }

    /** Where the last touch is, in the unit square. Read in the draw phase, with [mark]. */
    val touch: Offset
        get() {
            revision.intValue
            return Offset(touchX, touchY)
        }

    /** The bounding box of the curve in the unit square: its left and right sides, its lower and its upper one. Read in the draw phase. */
    val boxLeft: Float get() = boxSide(box.left, widthDp)
    val boxRight: Float get() = boxSide(box.right, widthDp)
    val boxLow: Float get() = boxSide(box.top, heightDp)
    val boxHigh: Float get() = boxSide(box.bottom, heightDp)

    /** Whether the curve passes through [point]; the others are handles. */
    fun isAnchor(point: Int): Boolean = point % POINTS_PER_SEGMENT == 0

    /** The point the curve passes through that the handle [point] belongs to; [point] itself for such a point. */
    fun anchorOf(point: Int): Int = when (point % POINTS_PER_SEGMENT) {
        0 -> point
        1 -> point - 1
        else -> point + 1
    }

    /** Where [point] stands in the unit square. Read while the plot is placed and drawn. */
    fun position(point: Int): Offset {
        revision.intValue
        return Offset(shape.x(point), shape.y(point))
    }

    /** What the handle of [point] reads beside it and says as its state: "0.36 · 0.80". */
    fun readout(point: Int): String = readouts[point].value

    /** An immutable copy of the curve as it is now, in the unit square: for tests and tools, it allocates. */
    fun curve(): Curve = shape.toCurve()

    /**
     * The plot is [width] by [height] pixels with its unit square [padding] pixels in from every edge, at [density]
     * pixels a dp. Called when the plot is measured, before its handles are placed.
     */
    fun place(width: Float, height: Float, padding: Float, density: Float) {
        transform.set(width, height, padding, padding, padding, padding)
        val across = (transform.right - transform.left) / density
        val up = (transform.bottom - transform.top) / density
        if (across == widthDp && up == heightDp) return
        widthDp = across
        heightDp = up
        measure()
    }

    /**
     * Moves [point] to ([x], [y]) of the unit square, as far as the square and the points that move with it allow, and
     * keeps every join smooth: what a drag of its handle does. Its readout follows; those of the points that moved with
     * it follow with [settle]. What a touch marked on the curve as it was is forgotten.
     */
    fun movePoint(point: Int, x: Float, y: Float) {
        if (isAnchor(point)) moveAnchor(point, x, y) else moveHandle(point, x, y)
        marked = false
        touched = false
        distance = Float.NaN
        changed()
        showReadout(point)
    }

    /** [point] moved by [dx] steps of an arrow key or a wheel notch to the right and [dy] up, a hundredth of the square each. */
    fun stepPoint(point: Int, dx: Int, dy: Int) {
        movePoint(point, shape.x(point) + dx * STEP, shape.y(point) + dy * STEP)
    }

    /** [point] moved a page up for a positive [direction], down for a negative one: a tenth of the square. */
    fun pagePoint(point: Int, direction: Int) {
        movePoint(point, shape.x(point), shape.y(point) + direction * PAGE)
    }

    /** [point] back where it stood at first: Home and a double tap. */
    fun homePoint(point: Int) {
        movePoint(point, homeX[point], homeY[point])
    }

    /** A gesture ended: every point's readout is brought up to where it stands. */
    fun settle() {
        for (point in 0 until shape.pointCount) showReadout(point)
    }

    /** The straight pieces stay within [dp] of the curve from now on, held inside [ToleranceRange]. */
    fun flattenWithin(dp: Float) {
        toleranceDp = dp.coerceIn(ToleranceRange.start, ToleranceRange.endInclusive)
        toleranceState.floatValue = toleranceDp
        changed()
    }

    /**
     * A finger came down on the plot's pixel ([pixelX], [pixelY]), beside the handles. The nearest point of the curve is
     * marked when it lies within [REACH_DP] of the finger, and the finger then holds the curve there ([mould]);
     * otherwise nothing is marked. Returns whether a point was marked.
     */
    fun touchDown(pixelX: Float, pixelY: Float): Boolean {
        val curve = measured ?: return false
        touchX = transform.unitX(pixelX)
        touchY = transform.unitY(pixelY)
        curve.nearest(touchX * widthDp, touchY * heightDp, nearest)
        marked = nearest.distance <= REACH_DP
        if (marked) {
            markX = nearest.x / widthDp
            markY = nearest.y / heightDp
            heldSegment = nearest.segment
            heldFraction = nearest.t
        }
        touched = true
        distance = if (marked) nearest.distance else Float.NaN
        revision.intValue++
        return marked
    }

    /**
     * The finger that holds the curve moved to the plot's pixel ([pixelX], [pixelY]): the held point of the curve goes
     * with it by the handles of its segment, the points the curve passes through stay, and the handles across the
     * segment's two joins are mirrored so the joins stay smooth. Where that would carry a handle out of the unit square
     * the curve stays as it is and the finger goes on alone. Nothing happens while no point is marked.
     */
    fun mould(pixelX: Float, pixelY: Float) {
        if (!marked || measured == null) return
        touchX = transform.unitX(pixelX).coerceIn(0f, 1f)
        touchY = transform.unitY(pixelY).coerceIn(0f, 1f)
        val leaving = heldSegment * POINTS_PER_SEGMENT + 1
        val arriving = leaving + 1
        val before = leaving - 2
        val after = arriving + 2
        val hasBefore = before >= 0
        val hasAfter = after < shape.pointCount
        keep(0, leaving)
        keep(1, arriving)
        if (hasBefore) keep(2, before)
        if (hasAfter) keep(3, after)
        if (shape.mould(heldSegment, heldFraction, touchX, touchY)) {
            if (hasBefore) shape.movePoint(before, 2f * shape.x(leaving - 1) - shape.x(leaving), 2f * shape.y(leaving - 1) - shape.y(leaving))
            if (hasAfter) shape.smoothJoin(heldSegment + 1)
            if (!(isInside(leaving) && isInside(arriving) && (!hasBefore || isInside(before)) && (!hasAfter || isInside(after)))) {
                restore(0, leaving)
                restore(1, arriving)
                if (hasBefore) restore(2, before)
                if (hasAfter) restore(3, after)
            }
        }
        changed()
        // The point the finger holds, where the curve has it now, and how far the finger is from it.
        val curve = measured ?: return
        curve.pointAt(heldSegment, heldFraction, held)
        markX = held[0] / widthDp
        markY = held[1] / heightDp
        distance = hypot(touchX * widthDp - held[0], touchY * heightDp - held[1])
    }

    /** Rewrites [path] as the curve on the screen. Draw phase. */
    fun writeCurve(path: Path) {
        revision.intValue
        shape.writeTo(path, transform)
    }

    /** Rewrites [path] as the curve's straight pieces on the screen. Draw phase. */
    fun writePieces(path: Path) {
        revision.intValue
        pieces.writeTo(path, transform)
    }

    /** Where the straight piece [index] begins in the unit square, from 0; [pieceCount] is where the last one ends. Draw phase. */
    fun pieceEnd(index: Int): Offset {
        revision.intValue
        return Offset(pieces.x(index), pieces.y(index))
    }

    /** A point the curve passes through goes to ([x], [y]) with the handles beside it. */
    private fun moveAnchor(point: Int, x: Float, y: Float) {
        val fromX = shape.x(point)
        val fromY = shape.y(point)
        // Its handles travel with it: it stops where one of them would leave the square.
        var minX = 0f
        var maxX = 1f
        var minY = 0f
        var maxY = 1f
        for (handle in point - 1..point + 1 step 2) {
            if (handle < 0 || handle >= shape.pointCount) continue
            minX = max(minX, fromX - shape.x(handle))
            maxX = min(maxX, 1f + fromX - shape.x(handle))
            minY = max(minY, fromY - shape.y(handle))
            maxY = min(maxY, 1f + fromY - shape.y(handle))
        }
        val toX = min(max(x, minX), maxX)
        val toY = min(max(y, minY), maxY)
        val arriving = point - 1
        val leaving = point + 1
        shape.movePoint(point, toX, toY)
        if (arriving >= 0) shape.movePoint(arriving, shape.x(arriving) + toX - fromX, shape.y(arriving) + toY - fromY)
        when {
            leaving >= shape.pointCount -> Unit
            // At a join the handle the curve leaves by is the mirror image of the one it arrives by.
            arriving >= 0 -> shape.smoothJoin(point / POINTS_PER_SEGMENT)
            else -> shape.movePoint(leaving, shape.x(leaving) + toX - fromX, shape.y(leaving) + toY - fromY)
        }
    }

    /** A handle goes to ([x], [y]), and the handle across its join to its mirror image. */
    private fun moveHandle(point: Int, x: Float, y: Float) {
        val anchor = anchorOf(point)
        val mirror = 2 * anchor - point
        if (mirror < 0 || mirror >= shape.pointCount) {
            shape.movePoint(point, x, y, UnitSquare)
            return
        }
        // It stops where its mirror image would leave the square.
        val joinX = shape.x(anchor)
        val joinY = shape.y(anchor)
        val toX = min(max(x, max(0f, 2f * joinX - 1f)), min(1f, 2f * joinX))
        val toY = min(max(y, max(0f, 2f * joinY - 1f)), min(1f, 2f * joinY))
        shape.movePoint(point, toX, toY)
        if (point < anchor) shape.smoothJoin(anchor / POINTS_PER_SEGMENT) else shape.movePoint(mirror, 2f * joinX - toX, 2f * joinY - toY)
    }

    /** The curve or its tolerance changed: what is drawn is drawn again, from new measures. */
    private fun changed() {
        revision.intValue++
        measure()
    }

    /**
     * Takes the curve's measures on the screen: the curve in dp, its bounding box and its straight pieces, which are
     * then put back into the unit square so that they are drawn through the plot's one transform.
     */
    private fun measure() {
        if (!(widthDp > 0f && heightDp > 0f)) return
        screen.set(shape)
        for (point in 0 until screen.pointCount) screen.movePoint(point, shape.x(point) * widthDp, shape.y(point) * heightDp)
        val curve = screen.toCurve()
        measured = curve
        curve.bounds(box)
        curve.flatten(toleranceDp, pieces)
        pieceCount = pieces.segmentCount
        for (point in 0 until pieces.pointCount) pieces.movePoint(point, pieces.x(point) / widthDp, pieces.y(point) / heightDp)
    }

    private fun showReadout(point: Int) {
        readouts[point].value = CurveGalleryCopy.position(shape.x(point), shape.y(point))
    }

    private fun boxSide(dp: Float, sizeDp: Float): Float {
        revision.intValue
        return if (sizeDp > 0f) dp / sizeDp else 0f
    }

    private fun keep(slot: Int, point: Int) {
        kept[2 * slot] = shape.x(point)
        kept[2 * slot + 1] = shape.y(point)
    }

    private fun restore(slot: Int, point: Int) {
        shape.movePoint(point, kept[2 * slot], kept[2 * slot + 1])
    }

    private fun isInside(point: Int): Boolean =
        shape.x(point) >= -EDGE && shape.x(point) <= 1f + EDGE && shape.y(point) >= -EDGE && shape.y(point) <= 1f + EDGE

    companion object {
        /** A finger's width: a touch marks the curve's nearest point when it is no farther from it, in dp (spec US7, scenario 2). */
        const val REACH_DP: Float = 22f

        /** The tolerance of the straight pieces at first, and the least and the most its slider sets, in dp. */
        const val DEFAULT_TOLERANCE_DP: Float = 2f
        val ToleranceRange: ClosedFloatingPointRange<Float> = 0.25f..12f

        /** One step of an arrow key or a wheel notch, and one page, in the unit square. */
        const val STEP: Float = 0.01f
        const val PAGE: Float = 0.1f

        /** No point leaves the plot's unit square: the limit every handle is dragged under. */
        val UnitSquare: HandleLimit = HandleLimit.box(0f, 0f, 1f, 1f)

        private const val SEGMENTS = 3
        private const val POINTS_PER_SEGMENT = 3

        /** A segment's own two handles and the two across its joins. */
        private const val MOULDED_HANDLES = 4

        /** A mirror image may leave the square by a float's rounding. */
        private const val EDGE = 1e-4f

        /**
         * The curve at first: a wave through four points, every handle at least a handle's box (44 dp) away from every
         * other point on a phone, where the unit square is 272 by 224 dp. The handles the curve leaves the two joins
         * by are placed by `smoothJoin`.
         */
        private val StartX = floatArrayOf(0.06f, 0.06f, 0.19f, 0.36f, 0.53f, 0.47f, 0.64f, 0.81f, 0.94f, 0.94f)
        private val StartY = floatArrayOf(0.25f, 0.58f, 0.80f, 0.80f, 0.80f, 0.20f, 0.20f, 0.20f, 0.42f, 0.75f)
    }
}
