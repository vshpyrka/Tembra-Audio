package audio.tembra.ui.shortcuts

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onKeyEvent

/**
 * The key map of a screen nested above the Timeline, on its root (feature 013, spec FR-015; `compose-focus-navigation`:
 * handle only what is not a normal click or traversal, consume exactly the handled event): the catalogue's Timeline
 * scope served by [targets], which answer undo, redo, play or pause and go to the start, and decline the rest. Keys
 * bubble up from the focused control, so a text field keeps its characters, a button its Space and a knob its Home.
 *
 * The root takes the keyboard focus when the screen appears, once, so that the chords work before anything on it has
 * been touched; it draws nothing for it, as the Timeline's root does not. While the screen is composed its targets are
 * also the registry's, for the iPad's menu commands, which serve the ⌘ chords there.
 */
@Composable
internal fun Modifier.nestedTimelineKeyHandling(targets: NestedTimelineShortcuts): Modifier {
    val platform = LocalShortcutPlatform.current
    val root = remember { FocusRequester() }
    LaunchedEffect(root) { root.requestFocus() }
    RegisterShortcuts(ShortcutTargets(timeline = targets))
    return this
        .focusRequester(root)
        .focusable()
        .onKeyEvent { event ->
            val action = ShortcutCatalogue.match(KeyInput.of(event), ShortcutScope.Timeline, platform) ?: return@onKeyEvent false
            ShortcutDispatcher.dispatch(action, ShortcutTargets(timeline = targets))
        }
}
