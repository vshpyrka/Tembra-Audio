package audio.tembra.ui.automation

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangedIgnoreConsumed
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.CurveNearest
import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.project.Beats
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.designsystem.dragByPointer
import audio.tembra.ui.pads.StepHaptics
import audio.tembra.ui.timeline.components.EDGE_SCROLL_PX
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * The lane's one pointer handler (feature 015, contracts/automation-ui.md §4, the touch column; spec FR-019 to FR-023;
 * research R23). It follows `viewportGestures`' protocol: it owns a gesture only by consuming, which it does for a tap,
 * for the drag of a selected point at the touch slop, before the timeline's own slop decides, and for what follows a
 * touch held still on a point; every other move is left as it came, so a one-finger drag anywhere else in the lane,
 * an unselected point included, scrolls the timeline or the track list and two fingers zoom (spec FR-021).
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
 * - **A touch held still within reach of an unselected point** for the long-press time selects that point
 *   (`onSelect`, spec FR-022), as a clip is lifted (feature 009 FR-031): while the finger is still down the point
 *   grows to its handle and its readout and its guide line appear, and the same touch's drag then moves it as a
 *   selected point's drag does. From the selection on every move of the finger is the lane's, so the timeline does
 *   not scroll under it, and the drag begins with the first move that leaves the touch's place by more than the touch
 *   slop: a finger that only trembles and lifts has selected the point and moved nothing. A touch that passes the
 *   slop before the time is the timeline's drag, as it is anywhere else.
 * - **One point let go by the default** of a setting whose scale settles (`SettingScale.settlesOnDefault`: volume,
 *   pan, an equaliser band's gain) rests on it (spec FR-022): when the finger lifts within [REST_TRAVEL] of the
 *   default's travel, one more `onMovePoints` puts the point on the default itself, at the place the finger left,
 *   before the `onSettle`, and a touch feels 014's light tick ([haptics]). Several selected points keep their shape
 *   and rest nowhere, and a drag that is taken away rests nowhere either.
 * - **While a take or a count-in runs** ([LaneUi.locked]), and while the pass that is being recorded has written the
 *   lane's setting ([LaneUi.written]: the line is the pass's until it ends), the handler adds, selects and moves
 *   nothing and leaves every event to the timeline.
 * - **Two fingers** are the timeline's: a gesture that has had a second finger down, for however short a time, adds,
 *   selects, clears and moves nothing.
 *
 * A touch that came down consumed (one that stops the track list's fling) starts nothing. [lane], [viewport],
 * [callbacks], [onScrollBy] and [haptics] are read at every event, so new ones never restart the handler.
 */
internal fun Modifier.laneGestures(
    frame: LaneFrame,
    lane: State<LaneUi>,
    viewport: State<TimelineViewport>,
    callbacks: State<AutomationCallbacks>,
    onScrollBy: State<(Double) -> Unit>,
    haptics: State<StepHaptics>,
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
            val selection = touched.selection.takeIf { touched.curve != null }
            touch.find(down.position.x, down.position.y, reach, selection)

            var moved = false
            if (selection != null && touch.held != LaneTouch.NONE) {
                // A selected point answers a drag: the move that passes the slop is the lane's, unless a second finger has come down.
                val start = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                    if (fingers > 1) moved = true else change.consume()
                }
                if (start != null) {
                    dragSelection(start, lane, touched, selection, touch.held, frame, viewport, callbacks, onScrollBy, haptics, edge)
                    return@awaitEachGesture
                }
            } else if (touch.point != LaneTouch.NONE) {
                // An unselected point leaves its drag to the timeline too, unless the touch is first held still for the
                // long-press time: the wait ends with the lift, with a move another handler took, or with the time.
                val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    awaitTouchSlopOrCancellation(down.id) { _, _ -> moved = true }
                    true
                }
                if (ended == null) {
                    // The time has passed under a finger that is still down. One that has moved or has company is the
                    // timeline's, and a take that has begun meanwhile locks the lane.
                    val later = lane.value
                    if (moved || fingers > 1 || later.locked || later.written) return@awaitEachGesture
                    // The point was found on the curve of the touch: when a point has come or gone since, its place may
                    // name another.
                    if (later.pointCount != touched.pointCount) return@awaitEachGesture
                    callbacks.value.onSelect(touched.target, touch.point, 1)
                    val start = awaitDragAfterHold(down.id, touch) { fingers }
                    if (start != null) {
                        val lifted = PointSelection(touched.target, touch.point)
                        dragSelection(start, lane, touched, lifted, touch.point, frame, viewport, callbacks, onScrollBy, haptics, edge)
                    }
                    return@awaitEachGesture
                }
            } else {
                // Anything else leaves its drag to the timeline: the slop only tells a tap from it.
                awaitTouchSlopOrCancellation(down.id) { _, _ -> moved = true }
            }
            val release = currentEvent.changes
            if (moved || fingers > 1 || release.any { it.pressed || it.isConsumed }) return@awaitEachGesture
            release.forEach { it.consume() }
            // A take or a pass that began while the finger was down locks the lane as it does at a touch.
            val lifted = lane.value
            if (lifted.locked || lifted.written) return@awaitEachGesture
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
 * What follows a touch that was held still on an unselected point until the point was selected (spec FR-022): every
 * move of the finger [pointer] is the lane's from here on, so that the timeline under it stays where it is, and the
 * first that leaves the touch's place by more than the touch slop is returned as the start of the point's drag.
 * Null when the finger lifts first, which leaves the point selected where it was (feature 009 FR-031, "a lifted long
 * press only selects"), when a second finger comes down, which makes the gesture the timeline's as anywhere else
 * ([fingers] is the most fingers down at once since the touch), and when the gesture is taken away.
 */
private suspend fun AwaitPointerEventScope.awaitDragAfterHold(pointer: PointerId, touch: LaneTouch, fingers: () -> Int): PointerInputChange? {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == pointer } ?: return null
        if (fingers() > 1 || change.isConsumed) return null
        if (change.changedToUpIgnoreConsumed()) {
            // The lift is the lane's as a tap's is: nothing under the lane makes a tap of it.
            change.consume()
            return null
        }
        if (change.positionChangedIgnoreConsumed()) {
            change.consume()
            if (touch.strayed(change.position.x, change.position.y) > viewConfiguration.touchSlop) return change
        }
    }
}

/**
 * The drag of the points [selection] of [touched], the lane as it was at the touch, by the point [held] (its place on
 * the curve): from the move [start] that began it until the finger lifts or the gesture is taken away. One point that
 * the finger lets go by the default of a scale that settles rests on the default (spec FR-022), with a tick for a
 * touch; not one whose value is the default already, and not in a [lane] a take has locked since the touch.
 */
private suspend fun AwaitPointerEventScope.dragSelection(
    start: PointerInputChange,
    lane: State<LaneUi>,
    touched: LaneUi,
    selection: PointSelection,
    held: Int,
    frame: LaneFrame,
    viewport: State<TimelineViewport>,
    callbacks: State<AutomationCallbacks>,
    onScrollBy: State<(Double) -> Unit>,
    haptics: State<StepHaptics>,
    edge: Float,
) {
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
        val each = scale.travelOf(points[index].value)
        lowest = min(lowest, each)
        highest = max(highest, each)
    }
    val low = heldTravel - lowest
    val high = max(low, heldTravel + (1f - highest))
    // Where the last move left the held point: how far along the lane from its place at the touch, and at which travel.
    var shift = 0.0
    var travel = heldTravel

    fun move(change: PointerInputChange) {
        change.consume()
        val at = change.position
        shift = viewport.value.beatsAt(at.x.toDouble()).value - heldPoint.beats.value
        travel = frame.plot.unitY(at.y).coerceIn(low, high)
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
        val released = dragByPointer(start.id) { move(it) }
        val near = abs(travel - scale.travelOf(scale.default)) <= REST_TRAVEL
        // A value that is the default already has nowhere to go, and a lane a take has locked meanwhile takes no move:
        // neither is a rest, and neither ticks.
        if (released && count == 1 && scale.settlesOnDefault && near && scale.valueAt(travel) != scale.default && !lane.value.locked) {
            // The value rests on the default itself, at the place the finger left; the step it closes is the drag's own.
            val rest = AutomationPoint(Beats(heldPoint.beats.value + shift), scale.default, heldPoint.bend)
            callbacks.value.onMovePoints(touched.target, first, listOf(rest))
            // 014's rule for its tick: a touch feels it, a mouse does not.
            if (start.type != PointerType.Mouse) haptics.value.tick()
        }
    } finally {
        callbacks.value.onSettle()
    }
}

/** How near the default's travel a value that is let go rests on it: 2 % of the travel (spec FR-022). */
private const val REST_TRAVEL = 0.02f

/**
 * What a touch came down on (feature 015, contracts/automation-ui.md §4; spec FR-015, FR-020, FR-021), measured by the
 * curve toolkit alone: the touch is a curve of one point, and `Curve.nearest` gives its distance to each point in
 * view, the distance of the lane's line to it and, after a hold, how far the finger has strayed from it ([strayed]).
 * Kept by the lane's handler and filled at each touch; the two finished curves a touch makes are its only allocation.
 */
internal class LaneTouch(private val frame: LaneFrame) {
    private val nearest = CurveNearest()
    private val place = MutableCurve(0)

    /** The touch as it came down, a curve of one point; without a point before the first touch. */
    private var down: Curve = place.toCurve()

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
        down = touch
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

    /** How far the lane's pixel ([x], [y]) lies from the place the touch came down at, in pixels. */
    fun strayed(x: Float, y: Float): Float {
        down.nearest(x, y, nearest)
        return nearest.distance
    }

    companion object {
        const val NONE = -1
    }
}
