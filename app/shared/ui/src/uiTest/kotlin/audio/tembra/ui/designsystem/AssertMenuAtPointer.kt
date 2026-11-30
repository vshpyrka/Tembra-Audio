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
 * at [pointer], within [tolerance], and lies inside [limits], where a list may lie in its window ([MenuLimitsProbe]).
 *
 * Across: the list's left edge is at the pointer where the list fits between the pointer and the right limit, its
 * right edge where it fits only on the pointer's left. Down: its top is at the pointer where it fits below, its bottom
 * where it fits only above. Where it fits neither way, because the pointer is nearer the window's edge than a list may
 * come (Material's margin and the system's bars: the foot of a window above a taskbar, its top under a status bar) or
 * because the window has not the room of two lists, the list is as near the pointer as it may be: against that limit,
 * or over the pointer. [where] begins the message of a failure.
 */
internal fun assertMenuAtPointer(list: Rect, pointer: Offset, limits: Rect, tolerance: Float, where: String) {
    val told = "$where: the list $list, the pointer $pointer, a list may lie at $limits"
    assertTrue(
        list.left >= limits.left - tolerance && list.top >= limits.top - tolerance && list.right <= limits.right + tolerance && list.bottom <= limits.bottom + tolerance,
        "$told: the list lies outside it",
    )
    assertAtPointerAlong(list.left, list.right, pointer.x, limits.left, limits.right, tolerance, "$told: across,")
    assertAtPointerAlong(list.top, list.bottom, pointer.y, limits.top, limits.bottom, tolerance, "$told: down,")
}

/** One way of the rule: the list runs from [start] to [end], the pointer is at [at], a list may lie from [from] to [to]. */
private fun assertAtPointerAlong(start: Float, end: Float, at: Float, from: Float, to: Float, tolerance: Float, told: String) {
    val size = end - start
    // Whether the list fits after the pointer (to its right, below it) and before it. The last pixels belong to either answer.
    val fitsAfter = at >= from - tolerance && at + size <= to + tolerance
    val surelyAfter = at >= from + tolerance && at + size <= to - tolerance
    val fitsBefore = at - size >= from - tolerance && at <= to + tolerance
    val surelyBefore = at - size >= from + tolerance && at <= to - tolerance
    val begins = abs(start - at) <= tolerance
    val ends = abs(end - at) <= tolerance
    // How far the list is from the pointer, and the least it could be inside the limits: nothing, unless the pointer is beyond one.
    val distance = maxOf(start - at, at - end, 0f)
    val least = maxOf(from - at, at - to, 0f)
    val rests = distance <= least + tolerance
    val expected = when {
        surelyAfter -> "the list fits after the pointer and does not begin at it"
        surelyBefore -> "the list fits only before the pointer and does not end at it"
        else -> "the list fits neither after the pointer nor before it and is $distance px from it where $least px is the least"
    }
    val holds = (fitsAfter && begins) || (fitsBefore && !surelyAfter && ends) || (!surelyAfter && !surelyBefore && rests)
    assertTrue(holds, "$told $expected")
}
