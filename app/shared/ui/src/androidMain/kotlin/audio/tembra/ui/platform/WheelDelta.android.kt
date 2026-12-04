package audio.tembra.ui.platform

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType

internal actual fun PointerEvent.wheelDelta(): Offset? = if (type == PointerEventType.Scroll) summedScrollDelta() else null
