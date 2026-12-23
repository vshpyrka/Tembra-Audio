package audio.tembra.ui.timeline.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import audio.tembra.core.project.ClipId
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.designsystem.dragByPointer

/**
 * The lift and move of a clip of either kind (spec FR-033; clarification 3): a mouse lifts it past the touch slop, a
 * finger after a long press, since a finger's plain drag is the lane's scroll. The move is reported as the beats and
 * the rows the pointer has gone ([onDrag]), a release as [onEnd], and a gesture that ends any other way as [onCancel]:
 * a consumed change, or the lane leaving composition or changing form under the drag (a window crossed a layout
 * class, feature 011 FR-007), so the clip returns and never stays half moved. Near the lane's edges, [edgePx] from
 * each, the view scrolls on under the pointer. [left] is the clip's left edge in lane pixels; [viewport],
 * [onScrollBy] and [rowsCrossed] are read at every move. [rowsCrossed] says how many rows a pointer has crossed that
 * went the given pixels down from where it lifted the clip (up is negative): the rows are of several heights since a
 * row can hold an open automation lane (feature 015), so the answer is the list's and not a division.
 */
internal fun Modifier.clipLift(
    clipId: ClipId,
    left: Double,
    rowsCrossed: State<(dyPx: Float) -> Int>,
    edgePx: Float,
    viewport: State<TimelineViewport>,
    onScrollBy: State<(Double) -> Unit>,
    onStart: (ClipId) -> Unit,
    onDrag: (ClipId, deltaBeats: Double, deltaTracks: Int) -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit,
): Modifier = pointerInput(clipId) {
    awaitEachGesture {
        var event = awaitPointerEvent()
        while (event.changes.none { it.changedToDown() }) event = awaitPointerEvent()
        val down = event.changes.first { it.changedToDown() }
        // Pointer: past the slop; touch: after the long press (a plain drag is the lane's scroll).
        val start = if (down.type == PointerType.Mouse) {
            awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
        } else {
            awaitLongPressOrCancellation(down.id)
        } ?: return@awaitEachGesture
        onStart(clipId)
        var total = Offset.Zero
        var settled = false
        try {
            val completed = dragByPointer(start.id) { change ->
                total += change.positionChange()
                change.consume()
                val port = viewport.value
                onDrag(clipId, total.x / port.devicePixelsPerBeat, rowsCrossed.value(total.y))
                // Auto-scroll when the finger nears the lane's edges.
                val laneX = left.toFloat() + change.position.x
                if (laneX < edgePx) onScrollBy.value(-EDGE_SCROLL_PX) else if (laneX > port.widthPx - edgePx) onScrollBy.value(EDGE_SCROLL_PX)
            }
            settled = true
            if (completed) onEnd() else onCancel()
        } finally {
            if (!settled) onCancel()
        }
    }
}

/** How near a lane's edge, in dp, a dragged pointer makes the view scroll on, and how far each of its moves scrolls it. */
internal const val EDGE_DP = 24
internal const val EDGE_SCROLL_PX = 12.0
