package audio.tembra.ui.designsystem

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsNode
import kotlin.math.abs
import kotlin.test.assertTrue

/** Where the node lies on the screen: a menu's list is a pop-up, a window of its own on Android. */
internal fun SemanticsNode.onScreen(): Rect = Rect(positionOnScreen, Size(size.width.toFloat(), size.height.toFloat()))

/**
 * The rule of a menu opened at a pointer (feature 011, spec FR-012), all on the screen in pixels: [list] has a corner
 * at [pointer], within [tolerance]. Its left edge where the list fits between the pointer and the right edge of
 * [window], its right edge where it does not; its top where it opens downward, its bottom where it opens upward. And
 * the list lies inside [window]. [where] begins the message of a failure.
 */
internal fun assertMenuAtPointer(list: Rect, pointer: Offset, window: Rect, tolerance: Float, where: String) {
    val fitsRight = pointer.x + list.width <= window.right
    assertTrue(
        abs((if (fitsRight) list.left else list.right) - pointer.x) <= tolerance,
        "$where: the list ($list) has neither its left edge at the pointer $pointer where it fits to the pointer's right, nor its right edge where it does not (window $window)",
    )
    assertTrue(
        abs(list.top - pointer.y) <= tolerance || abs(list.bottom - pointer.y) <= tolerance,
        "$where: the list ($list) has neither its top nor its bottom at the pointer $pointer (window $window)",
    )
    assertTrue(
        list.left >= window.left && list.top >= window.top && list.right <= window.right && list.bottom <= window.bottom,
        "$where: the list ($list) leaves the window ($window)",
    )
}
