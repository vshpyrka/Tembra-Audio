package audio.tembra.ui.automation

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.curve.CurveNearest
import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.project.Beats
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.designsystem.dragByPointer
import audio.tembra.ui.timeline.components.EDGE_SCROLL_PX
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * The lane's one pointer handler (feature 015, contracts/automation-ui.md §4, the touch column; spec FR-019 to FR-023;
 * research R23). It follows `viewportGestures`' protocol: it owns a gesture only by consuming, which it does for a tap
 * and for the drag of a selected point at the touch slop, before the timeline's own slop decides; every other move is
 * left as it came, so a one-finger drag anywhere else in the lane, an unselected point included, scrolls the timeline
 * or the track list and two fingers zoom (spec FR-021).
 *
 * What a touch came down on is found once, at the touch, against the lane's line as [frame] writes it for the view of
 * that moment ([LaneTouch]): a point before the line, both within [reach].
 *
 * - **A tap** selects the nearest point within reach, selected or not (`onSelect`, spec FR-020); else, on the line, it
 *   adds a point at the tapped place in time (`onAddPoint`, which places it by Snap and selects it, spec FR-019); else
 *   it clears the selection (`onClearSelection`).
 * - **A drag that starts within reach of a selected point** moves the selection, also where an unselected point is
 *   nearer: every move is one `onMovePoints` made from the curve as it was at the touch, with the touched point under
 *   the finger in time and in value and the other selected points keeping their shape around it, and the gesture ends
 *   with one `onSettle`, however it ends. The place is never eased. Within [edge] of the lane's leading or trailing
 *   edge each move scrolls the timeline as a clip's drag does.
 * - **While a take or a count-in runs** ([LaneUi.locked]), and while the pass that is being recorded has written the
 *   lane's setting ([LaneUi.written]: the line is the pass's until it ends), the handler adds, selects and moves
 *   nothing and leaves every event to the timeline.
 * - **Two fingers** are the timeline's: a gesture that has had a second finger down, for however short a time, adds,
 *   selects, clears and moves nothing.
 *
 * A touch that came down consumed (one that stops the track list's fling) starts nothing. [lane], [viewport],
 * [callbacks] and [onScrollBy] are read at every event, so new ones never restart the handler.
 */
internal fun Modifier.laneGestures(
    frame: LaneFrame,
    lane: State<LaneUi>,
    viewport: State<TimelineViewport>,
    callbacks: State<AutomationCallbacks>,
    onScrollBy: State<(Double) -> Unit>,
    reach: Float,
    edge: Float,
): Modifier = pointerInput(frame, reach, edge) {
    val touch = LaneTouch(frame)
    // The most fingers down at once since the gesture began, counted on the pass before any handler has the event: a
    // second finger makes the gesture the timeline's and never a tap, also when it has lifted again before the first.
    var fingers = 0
    coroutineScope {
        launch(start = CoroutineStart.UNDISPATCHED) {
            awaitPointerEventScope {
                while (true) fingers = max(fingers, awaitPointerEvent(PointerEventPass.Initial).changes.count { it.pressed })
            }
        }
        awaitEachGesture {
            val down = awaitFirstDown()
            fingers = currentEvent.changes.count { it.pressed }
            val touched = lane.value
            // A secondary press is a menu's, which a later story opens.
            if (touched.locked || touched.written || currentEvent.buttons.isSecondaryPressed) return@awaitEachGesture
            val port = viewport.value
            frame.write(touched.curve, touched.plain, touched.scale, port)
            touch.find(down.position.x, down.position.y, reach, touched.selection.takeIf { touched.curve != null })

            var moved = false
            if (touch.held != LaneTouch.NONE) {
                // A selected point answers a drag: the move that passes the slop is the lane's, unless a second finger has come down.
                val start = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                    if (fingers > 1) moved = true else change.consume()
                }
                if (start != null) {
                    dragSelection(start, touched, touch.held, frame, viewport, callbacks, onScrollBy, edge)
                    return@awaitEachGesture
                }
            } else {
                // Anything else leaves its drag to the timeline: the slop only tells a tap from it.
                awaitTouchSlopOrCancellation(down.id) { _, _ -> moved = true }
            }
            val release = currentEvent.changes
            if (moved || fingers > 1 || release.any { it.pressed || it.isConsumed }) return@awaitEachGesture
            release.forEach { it.consume() }
            val now = callbacks.value
            when {
                touch.point != LaneTouch.NONE -> now.onSelect(touched.target, touch.point, 1)
                // Inside the lead-in there is no time before the project's start: the point goes to its start.
                touch.onLine -> now.onAddPoint(touched.target, port.beatsAt(down.position.x.toDouble()).coerceAtLeastZero())
                else -> now.onClearSelection()
            }
        }
    }
}

/**
 * The drag of the selected points of [touched], the lane as it was at the touch, by the point [held] (its place on
 * the curve): from the move [start] that passed the slop until the finger lifts or the gesture is taken away.
 */
private suspend fun AwaitPointerEventScope.dragSelection(
    start: PointerInputChange,
    touched: LaneUi,
    held: Int,
    frame: LaneFrame,
    viewport: State<TimelineViewport>,
    callbacks: State<AutomationCallbacks>,
    onScrollBy: State<(Double) -> Unit>,
    edge: Float,
) {
    val selection = touched.selection ?: return
    val points = touched.curve?.points ?: return
    // A selection the curve no longer has moves nothing.
    if (selection.first < 0 || selection.last > points.lastIndex) return
    val scale = touched.scale
    val first = selection.first
    val count = selection.count
    val heldPoint = points[held]
    val heldTravel = scale.travelOf(heldPoint.value)
    // How far the run can go up and down as a whole: until its highest point is at the top, its lowest at the foot.
    var lowest = heldTravel
    var highest = heldTravel
    for (index in first..selection.last) {
        val travel = scale.travelOf(points[index].value)
        lowest = min(lowest, travel)
        highest = max(highest, travel)
    }
    val low = heldTravel - lowest
    val high = max(low, heldTravel + (1f - highest))

    fun move(change: PointerInputChange) {
        change.consume()
        val at = change.position
        val shift = viewport.value.beatsAt(at.x.toDouble()).value - heldPoint.beats.value
        val travel = frame.plot.unitY(at.y).coerceIn(low, high)
        val lift = travel - heldTravel
        val wanted = List(count) { place ->
            val point = points[first + place]
            val value = when {
                first + place == held -> scale.valueAt(travel)
                lift == 0f -> point.value
                else -> scale.valueAt(scale.travelOf(point.value) + lift)
            }
            AutomationPoint(Beats(point.beats.value + shift), value, point.bend)
        }
        callbacks.value.onMovePoints(touched.target, first, wanted)
        // Near an edge the view scrolls on under the finger, as under a clip that is dragged.
        if (at.x < edge) onScrollBy.value(-EDGE_SCROLL_PX) else if (at.x > size.width - edge) onScrollBy.value(EDGE_SCROLL_PX)
    }

    try {
        move(start)
        dragByPointer(start.id) { move(it) }
    } finally {
        callbacks.value.onSettle()
    }
}

/**
 * What a touch came down on (feature 015, contracts/automation-ui.md §4; spec FR-015, FR-020, FR-021), measured by the
 * curve toolkit alone: the touch is a curve of one point, and `Curve.nearest` gives its distance to each point in
 * view and the distance of the lane's line to it. Kept by the lane's handler and filled at each touch; the two
 * finished curves a touch makes are its only allocation.
 */
internal class LaneTouch(private val frame: LaneFrame) {
    private val nearest = CurveNearest()
    private val place = MutableCurve(0)

    /** The place on the curve of the nearest point within reach, selected or not; [NONE] when there is none. */
    var point: Int = NONE
        private set

    /** The place on the curve of the nearest selected point within reach, which a drag holds; [NONE] when there is none. */
    var held: Int = NONE
        private set

    /** Whether the line passes within reach. */
    var onLine: Boolean = false
        private set

    /** Measures the touch at the lane's pixel ([x], [y]) against [frame] as it is written, [reach] pixels around. */
    fun find(x: Float, y: Float, reach: Float, selection: PointSelection?) {
        place.reset()
        place.moveTo(x, y)
        val touch = place.toCurve()
        point = NONE
        held = NONE
        var pointAt = reach
        var heldAt = reach
        for (index in 0 until frame.pointCount) {
            touch.nearest(frame.pointX(index), frame.pointY(index), nearest)
            val onCurve = frame.firstPoint + index
            // Of two points at one place on the screen the later is taken, as the value there is its.
            if (nearest.distance <= pointAt) {
                pointAt = nearest.distance
                point = onCurve
            }
            if (selection != null && onCurve in selection && nearest.distance <= heldAt) {
                heldAt = nearest.distance
                held = onCurve
            }
        }
        frame.curve.toCurve().nearest(x, frame.flipped(y), nearest)
        onLine = nearest.distance <= reach
    }

    companion object {
        const val NONE = -1
    }
}
