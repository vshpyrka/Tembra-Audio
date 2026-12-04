package audio.tembra.ui.designsystem

import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChangedIgnoreConsumed

/**
 * Foundation's `drag` for an element that moves during the drag: [onDrag] hears of every move of the pointer and of
 * nothing else; true when the drag ended with a release. Since Compose 1.13 `drag` on iOS compares the pointer's places
 * inside the element instead, so it misses the moves the element has followed and reports a still pointer under which
 * the element moved.
 */
internal suspend fun AwaitPointerEventScope.dragByPointer(pointerId: PointerId, onDrag: (PointerInputChange) -> Unit): Boolean {
    if (currentEvent.changes.none { it.id == pointerId && it.pressed }) return false
    var pointer = pointerId
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == pointer } ?: return false
        if (change.changedToUpIgnoreConsumed()) {
            // Another finger that is still down takes the drag over.
            pointer = event.changes.firstOrNull { it.pressed }?.id ?: return !change.isConsumed
        } else if (change.positionChangedIgnoreConsumed()) {
            if (change.isConsumed) return false
            onDrag(change)
        }
    }
}
