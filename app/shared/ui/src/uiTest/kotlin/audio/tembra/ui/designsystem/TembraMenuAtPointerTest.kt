package audio.tembra.ui.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Where a menu opened at a pointer stands (feature 011, spec FR-012; contracts/pointer-input.md): a corner of the list
 * is at the pointer. To the pointer's right and below it where there is room; where there is not, to its left or above
 * it, with that corner at the pointer just the same. On a phone the window is narrow enough for any pointer in its
 * right half to need the list on its left.
 *
 * A list does not come all the way to the window's top and foot: Material keeps it a margin away from them, inside
 * what the system's bars leave. A pointer in such a band can have no corner of the list at it; the list then rests
 * against that limit, as near the pointer as it may be.
 *
 * The window is the target's own, whatever its size and wherever it stands on the screen (a desktop window does not
 * begin at the screen's corner), and where a list may lie in it is asked of the composition ([MenuLimitsProbe]): the
 * pointers are placed from those limits.
 */
@OptIn(ExperimentalTestApi::class)
class TembraMenuAtPointerTest {

    private var offset by mutableStateOf(DpOffset.Zero)
    private var expanded by mutableStateOf(false)
    private val probe = MenuLimitsProbe()

    /** As many rows as a card's or a track's menu has. */
    private val items = listOf("presets", "up", "down", "reset", "remove").map { MenuItemSpec(it, it) }

    private fun ComposeUiTest.setMenu() {
        setContent {
            TembraTheme {
                Box(Modifier.fillMaxSize().testTag(WINDOW)) {
                    probe.Menu()
                    // The item's own ⋮ button, somewhere inside the item: the menu's anchor.
                    TembraMenu(expanded = expanded, onDismiss = {}, items = items, onSelect = {}, modifier = Modifier.padding(ANCHOR_AT), testTag = MENU, offset = offset) {
                        Box(Modifier.size(ANCHOR).testTag(BUTTON))
                    }
                }
            }
        }
        waitForIdle()
    }

    /** Opens the menu at [pointer], a place on the screen in pixels, as a secondary click on the item does; returns the list's place on screen. */
    private fun ComposeUiTest.openAt(pointer: Offset): Rect {
        expanded = false
        waitForIdle()
        val button = onNodeWithTag(BUTTON).fetchSemanticsNode()
        offset = density.menuOffsetAt(pointer - button.positionOnScreen, button.size.height)
        expanded = true
        waitForIdle()
        return onNodeWithTag(MENU).fetchSemanticsNode().onScreen()
    }

    private fun ComposeUiTest.px(dp: Float): Float = dp * density.density

    private fun near(one: Float, other: Float, tolerance: Float): Boolean = abs(one - other) <= tolerance

    /** Four pointers inside where a list may lie, one near each of its corners: the list has that corner at the pointer. */
    @Test
    fun aCornerOfTheListIsAtThePointerWhicheverWayItOpens() = runComposeUiTest {
        setMenu()
        val limits = probe.measure(this, WINDOW)
        val tolerance = px(TOLERANCE_DP)
        val inset = px(FROM_LIMIT_DP)
        // Which edges of the list are at the pointer: the left and the top where there is room, the others where not.
        val seen = mutableListOf<String>()
        for ((pointer, what) in listOf(
            Offset(limits.left + inset, limits.top + inset) to "with room to its right and below it",
            Offset(limits.right - inset, limits.top + inset) to "with no room to its right",
            Offset(limits.left + inset, limits.bottom - inset) to "with no room below it",
            Offset(limits.right - inset, limits.bottom - inset) to "with room neither to its right nor below it",
        )) {
            val list = openAt(pointer)
            assertTrue(limits.width >= 2 * list.width && limits.height >= 2 * list.height, "a list ($list) has not room on both sides of a pointer in $limits: the window is too small for this case")
            assertMenuAtPointer(list, pointer, limits, tolerance, "a pointer $what")
            seen += (if (near(list.left, pointer.x, tolerance)) "left" else if (near(list.right, pointer.x, tolerance)) "right" else "neither") + " " +
                (if (near(list.top, pointer.y, tolerance)) "top" else if (near(list.bottom, pointer.y, tolerance)) "bottom" else "neither")
        }
        assertEquals(listOf("left top", "right top", "left bottom", "right bottom"), seen, "the corner of the list at each of the four pointers")
    }

    /**
     * A pointer nearer an edge of the window than a list may come, halfway between the limit and that edge: the list
     * rests against the limit, and along the other way it is at the pointer as everywhere. A side without such a band
     * has nothing to check: on Android none has one to the left or the right (Material's `DropdownMenu` keeps no margin
     * there), and a desktop window has none at its top, where the list comes right to the content's edge. The foot
     * has one on both emulators: 96 dp in the desktop window above the taskbar, 136 dp on the fold.
     */
    @Test
    fun aPointerNearerTheWindowsEdgeThanAListMayComeHasTheListRestingAtThatLimit() = runComposeUiTest {
        setMenu()
        val window = onNodeWithTag(WINDOW).fetchSemanticsNode().onScreen()
        val limits = probe.measure(this, WINDOW)
        val tolerance = px(TOLERANCE_DP)
        val inset = px(FROM_LIMIT_DP)
        val bands = listOf(
            Triple("above the top limit", Offset(limits.left + inset, (window.top + limits.top) / 2), limits.top - window.top),
            Triple("below the bottom limit", Offset(limits.left + inset, (limits.bottom + window.bottom) / 2), window.bottom - limits.bottom),
            Triple("left of the left limit", Offset((window.left + limits.left) / 2, limits.top + inset), limits.left - window.left),
            Triple("right of the right limit", Offset((limits.right + window.right) / 2, limits.top + inset), window.right - limits.right),
        )
        for ((what, pointer, band) in bands) {
            // A band of a few pixels is the tolerance's, not a place for a pointer.
            if (band <= 4 * tolerance) continue
            val list = openAt(pointer)
            assertMenuAtPointer(list, pointer, limits, tolerance, "a pointer $what")
            val rests = when (what) {
                "above the top limit" -> near(list.top, limits.top, tolerance)
                "below the bottom limit" -> near(list.bottom, limits.bottom, tolerance)
                "left of the left limit" -> near(list.left, limits.left, tolerance)
                else -> near(list.right, limits.right, tolerance)
            }
            assertTrue(rests, "a pointer $what, at $pointer: the list ($list) does not rest against that limit ($limits)")
        }
    }

    /** Opened from its own button, without a pointer, the list drops from the button's bottom left corner as before. */
    @Test
    fun openedFromItsButtonTheListDropsFromTheButton() = runComposeUiTest {
        setMenu()
        expanded = true
        waitForIdle()
        val button = onNodeWithTag(BUTTON).fetchSemanticsNode().onScreen()
        val list = onNodeWithTag(MENU).fetchSemanticsNode().onScreen()
        val tolerance = px(TOLERANCE_DP)
        assertTrue(near(list.left, button.left, tolerance) && near(list.top, button.bottom, tolerance), "the list ($list) does not drop from its button ($button)")
    }

    private companion object {
        const val WINDOW = "window"
        const val MENU = "menu"
        const val BUTTON = "button"

        /** The ⋮ button's size, and where it stands in the window. */
        val ANCHOR = 44.dp
        val ANCHOR_AT = 120.dp

        /** How far inside the limits a pointer near one of them is: less than any list is wide or tall. */
        const val FROM_LIMIT_DP = 20f

        /** Rounding of the offset to whole pixels, twice. */
        const val TOLERANCE_DP = 1.5f
    }
}
