package audio.tembra.ui.platform

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType

internal actual fun PointerEvent.wheelDelta(): Offset? = when (type) {
    PointerEventType.PanMove, PointerEventType.PanEnd ->
        changes.fold(Offset.Zero) { sum, change -> sum + change.panOffset } * NOTCHES_PER_PIXEL
    // Only UI tests send it: their mouse still scrolls with `Scroll` events.
    PointerEventType.Scroll -> summedScrollDelta()
    else -> null
}

/** Compose 1.12's own factor from a pan's pixels to a wheel's notches on iOS. */
private const val NOTCHES_PER_PIXEL = 0.01f
