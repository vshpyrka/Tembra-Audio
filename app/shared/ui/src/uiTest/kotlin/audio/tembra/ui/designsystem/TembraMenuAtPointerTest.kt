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
 * is at the pointer. To the pointer's right and below it where the window has the room; where it has not, to its left
 * or above it, with that corner at the pointer just the same; and always inside the window. On a phone the window is
 * narrow enough for any pointer in its right half to need the list on its left.
 *
 * The window is the target's own, whatever its size: the pointers are placed from its edges.
 */
@OptIn(ExperimentalTestApi::class)
class TembraMenuAtPointerTest {

    private var offset by mutableStateOf(DpOffset.Zero)
    private var expanded by mutableStateOf(false)

    /** As many rows as a card's or a track's menu has. */
    private val items = listOf("presets", "up", "down", "reset", "remove").map { MenuItemSpec(it, it) }

    private fun ComposeUiTest.setMenu() {
        setContent {
            TembraTheme {
                Box(Modifier.fillMaxSize().testTag(WINDOW)) {
                    // The item's own ⋮ button, somewhere inside the item: the menu's anchor.
                    TembraMenu(expanded = expanded, onDismiss = {}, items = items, onSelect = {}, modifier = Modifier.padding(ANCHOR_AT), testTag = MENU, offset = offset) {
                        Box(Modifier.size(ANCHOR).testTag(BUTTON))
                    }
                }
            }
        }
        waitForIdle()
    }

    /** Opens the menu at [pointer], a place in the window in pixels, as a secondary click on the item does; returns the list's place on screen. */
    private fun ComposeUiTest.openAt(pointer: Offset): Rect {
        expanded = false
        waitForIdle()
        val button = onNodeWithTag(BUTTON).fetchSemanticsNode()
        offset = density.menuOffsetAt(pointer - button.positionInRoot, button.size.height)
        expanded = true
        waitForIdle()
        return onNodeWithTag(MENU).fetchSemanticsNode().onScreen()
    }

    private fun ComposeUiTest.px(dp: Float): Float = dp * density.density

    private fun near(one: Float, other: Float, tolerance: Float): Boolean = abs(one - other) <= tolerance

    /** The four places of a pointer: with room on both sides, near the window's right edge, near its bottom, in its bottom right corner. */
    @Test
    fun aCornerOfTheListIsAtThePointerWhicheverWayItOpensAndTheListIsInsideTheWindow() = runComposeUiTest {
        setMenu()
        val window = onNodeWithTag(WINDOW).fetchSemanticsNode()
        val origin = window.positionOnScreen
        val width = window.size.width.toFloat()
        val height = window.size.height.toFloat()
        assertTrue(width >= px(MIN_WIDTH_DP) && height >= px(MIN_HEIGHT_DP), "the window ($width x $height px) has no room for the list on either side of a pointer")
        val tolerance = px(TOLERANCE_DP)
        val left = px(FROM_EDGE_DP * 2)
        val right = width - px(FROM_EDGE_DP)
        val top = px(FROM_EDGE_DP * 3)
        val bottom = height - px(FROM_EDGE_DP * 2)
        // Which edges of the list are at the pointer: the left and the top where there is room, the others where not.
        val seen = mutableListOf<String>()
        for ((pointer, what) in listOf(
            Offset(left, top) to "with room to its right and below it",
            Offset(right, top) to "near the window's right edge",
            Offset(left, bottom) to "near the window's bottom",
            Offset(right, bottom) to "in the window's bottom right corner",
        )) {
            val list = openAt(pointer)
            val at = origin + pointer
            assertMenuAtPointer(list, at, window.onScreen(), tolerance, "a pointer $what")
            seen += (if (near(list.left, at.x, tolerance)) "left" else "right") + " " + (if (near(list.top, at.y, tolerance)) "top" else "bottom")
        }
        assertEquals(listOf("left top", "right top", "left bottom", "right bottom"), seen, "the corner of the list at each of the four pointers")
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

        /** How far from the window's right edge a pointer near that edge is: less than any list is wide. */
        const val FROM_EDGE_DP = 30f

        /** Rounding of the offset to whole pixels, twice. */
        const val TOLERANCE_DP = 1.5f

        /** The least window the four pointers make sense in: the list beside a pointer near either edge, above one near the foot. */
        const val MIN_WIDTH_DP = 340f
        const val MIN_HEIGHT_DP = 600f
    }
}
