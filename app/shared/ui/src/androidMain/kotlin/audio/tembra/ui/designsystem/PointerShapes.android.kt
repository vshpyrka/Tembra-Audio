package audio.tembra.ui.designsystem

import androidx.compose.ui.input.pointer.PointerIcon

/** The system's grab, grabbing, wait and horizontal double-arrow shapes (feature 011, research R7, R19; feature 014). */
actual object PointerShapes {
    actual val grab: PointerIcon = PointerIcon(android.view.PointerIcon.TYPE_GRAB)
    actual val grabbing: PointerIcon = PointerIcon(android.view.PointerIcon.TYPE_GRABBING)
    actual val busy: PointerIcon = PointerIcon(android.view.PointerIcon.TYPE_WAIT)
    actual val resizeHorizontal: PointerIcon = PointerIcon(android.view.PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW)
}
