package audio.tembra.ui.shortcuts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Timeline's keys on a screen nested above it (feature 013, spec FR-015; contracts/effects-session.md "Keys";
 * T120): undo, redo, play or pause and go to the start are handled, every other action of every scope is declined, so
 * its key stays with whatever else would take it.
 */
class NestedTimelineShortcutsTest {

    private val calls = mutableListOf<String>()
    private var available = NestedTimelineAvailability(canUndo = true, canRedo = true, seekEnabled = true)
    private val targets = ShortcutTargets(
        timeline = NestedTimelineShortcuts(
            state = { available },
            onPlayPause = { calls += "playPause" },
            onSkipToStart = { calls += "skipToStart" },
            onUndo = { calls += "undo" },
            onRedo = { calls += "redo" },
        ),
    )

    private val handled = mapOf(
        ShortcutAction.TimelineUndo to "undo",
        ShortcutAction.TimelineRedo to "redo",
        ShortcutAction.TimelinePlayPause to "playPause",
        ShortcutAction.TimelineSkipToStart to "skipToStart",
    )

    @Test
    fun undoRedoPlayAndSkipToStartAreHandled() {
        for ((action, call) in handled) {
            calls.clear()
            assertTrue(ShortcutDispatcher.dispatch(action, targets), "$action was declined")
            assertEquals(listOf(call), calls)
        }
    }

    @Test
    fun everyOtherActionIsDeclined() {
        for (action in ShortcutAction.entries - handled.keys) {
            assertFalse(ShortcutDispatcher.dispatch(action, targets), "$action was handled on a nested screen")
        }
        assertEquals(emptyList(), calls)
    }

    /** As on the Timeline: an action that is not available now keeps its key and does nothing. */
    @Test
    fun anUnavailableActionTakesItsKeyAndDoesNothing() {
        available = NestedTimelineAvailability(canUndo = false, canRedo = false, seekEnabled = false)
        for (action in listOf(ShortcutAction.TimelineUndo, ShortcutAction.TimelineRedo, ShortcutAction.TimelineSkipToStart)) {
            assertTrue(ShortcutDispatcher.dispatch(action, targets), "$action lost its key")
        }
        assertEquals(emptyList(), calls)
        assertTrue(ShortcutDispatcher.dispatch(ShortcutAction.TimelinePlayPause, targets))
        assertEquals(listOf("playPause"), calls, "play is never unavailable")
    }
}
