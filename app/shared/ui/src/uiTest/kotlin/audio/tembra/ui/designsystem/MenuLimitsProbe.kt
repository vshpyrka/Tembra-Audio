package audio.tembra.ui.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Where in its window a menu's list may lie, asked of the running composition itself (feature 011, spec FR-012).
 *
 * Material's position provider keeps a dropdown's list a margin (48 dp, a value it does not publish) away from the
 * top and the foot of what it is told the window is, and on Android it is told the height the system's bars leave,
 * counted from the window's own top. So the list ends 96 dp above the foot of a desktop window that reaches under the
 * taskbar and 136 dp above the foot of the fold's full screen, and comes right to the top of a desktop window's
 * content: none of it is a number a test should guess. The probe is a one-row [TembraMenu] of its own that a test opens
 * at the window's top left corner and at its bottom right; where those two lists come to rest is as near as any list
 * comes to those corners, and the box between them is where a list may lie.
 *
 * [Menu] goes first into a box that fills the window; [measure] is called before the test's own menus open.
 */
@OptIn(ExperimentalTestApi::class)
internal class MenuLimitsProbe {
    private var pointer by mutableStateOf<Offset?>(null)

    /** The probe's menu, with no button to see: nothing is on show until [measure] opens it. */
    @Composable
    fun Menu() {
        val at = pointer
        val offset = if (at == null) DpOffset.Zero else with(LocalDensity.current) { menuOffsetAt(at, 0) }
        TembraMenu(expanded = at != null, onDismiss = {}, items = Items, onSelect = {}, testTag = LIST, offset = offset) {
            Box(Modifier.size(0.dp).testTag(ANCHOR))
        }
    }

    /**
     * Where a list may lie in the window tagged [windowTag], on the screen in pixels. Fails when the probe does not
     * stand at the window's top left corner, or when what it finds is no box inside the window that leaves a list most
     * of the window.
     */
    fun measure(test: ComposeUiTest, windowTag: String): Rect {
        val window = test.onNodeWithTag(windowTag).fetchSemanticsNode()
        val frame = window.onScreen()
        val anchor = test.onNodeWithTag(ANCHOR).fetchSemanticsNode().positionOnScreen
        check(abs(anchor.x - frame.left) < 1f && abs(anchor.y - frame.top) < 1f) { "the probe's menu stands at $anchor, not at the window's top left corner ${frame.topLeft}" }
        val first = listAt(test, Offset.Zero)
        val last = listAt(test, Offset(frame.width, frame.height))
        val limits = Rect(first.left, first.top, last.right, last.bottom)
        check(limits.left >= frame.left - 1f && limits.top >= frame.top - 1f && limits.right <= frame.right + 1f && limits.bottom <= frame.bottom + 1f) {
            "a list may lie at $limits, outside the window $frame"
        }
        check(limits.width >= frame.width * MOST && limits.height >= frame.height * MOST) { "a list may lie at $limits only, a small part of the window $frame" }
        return limits
    }

    /** The probe's list as it rests when opened at [corner], a place in the window; closed again afterwards. */
    private fun listAt(test: ComposeUiTest, corner: Offset): Rect {
        pointer = corner
        test.waitForIdle()
        val list = test.onNodeWithTag(LIST).fetchSemanticsNode().onScreen()
        pointer = null
        test.waitForIdle()
        return list
    }

    private companion object {
        const val LIST = "test.menuLimits.list"
        const val ANCHOR = "test.menuLimits.anchor"
        val Items = listOf(MenuItemSpec("probe", "Probe"))

        /** The least share of the window, each way, that a list must be able to reach for the probe to be believed. */
        const val MOST = 0.6f
    }
}
