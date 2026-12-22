package audio.tembra.ui.pads

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onKeyEvent
import audio.tembra.ui.designsystem.FocusMemory
import audio.tembra.ui.designsystem.focusRestoringRoot
import audio.tembra.ui.shortcuts.KeyInput
import audio.tembra.ui.shortcuts.LocalShortcutPlatform
import audio.tembra.ui.shortcuts.LocalTextInputFocus
import audio.tembra.ui.shortcuts.NestedTimelineShortcuts
import audio.tembra.ui.shortcuts.PadsShortcuts
import audio.tembra.ui.shortcuts.RegisterShortcuts
import audio.tembra.ui.shortcuts.ShortcutCatalogue
import audio.tembra.ui.shortcuts.ShortcutDispatcher
import audio.tembra.ui.shortcuts.ShortcutScope
import audio.tembra.ui.shortcuts.ShortcutTargets

/**
 * Pads' key map on its root (feature 014, spec FR-066; contracts/pads-ui.md §8; `compose-focus-navigation`: handle only
 * what is not a normal click or traversal, consume exactly the handled event). Keys bubble up from the focused control,
 * so the step field answers its own first and a button keeps its Space; what reaches the root is offered to the Pads
 * scope's [keys] (L, M and O) and then to the Timeline's scope through [timeline], which answers Space, Home, undo and
 * redo as on the Timeline and declines the rest. While a text field has focus, which the shell's text input report
 * says, the root acts on no key and each goes on.
 *
 * The root is the focus memory's root: the step field of another bar or form takes the focus back when the one that
 * had it leaves. It takes the keyboard focus when the screen appears, once, so that the keys work before anything on it
 * has been touched, and draws nothing for it. While the screen is composed [timeline] is also the registry's, for the
 * iPad's menu commands, which serve the ⌘ chords there.
 */
@Composable
internal fun Modifier.padsKeyHandling(keys: PadsShortcuts, timeline: NestedTimelineShortcuts): Modifier {
    val platform = LocalShortcutPlatform.current
    val typing = LocalTextInputFocus.current
    val memory = remember { FocusMemory() }
    val root = remember { FocusRequester() }
    LaunchedEffect(root) { root.requestFocus() }
    RegisterShortcuts(ShortcutTargets(timeline = timeline))
    return this
        .focusRestoringRoot(memory)
        .focusRequester(root)
        .focusable()
        .onKeyEvent { event ->
            if (typing?.focused == true) return@onKeyEvent false
            val input = KeyInput.of(event)
            val own = ShortcutCatalogue.match(input, ShortcutScope.Pads, platform)
            if (own != null && ShortcutDispatcher.dispatch(own, ShortcutTargets(pads = keys))) return@onKeyEvent true
            val action = ShortcutCatalogue.match(input, ShortcutScope.Timeline, platform) ?: return@onKeyEvent false
            ShortcutDispatcher.dispatch(action, ShortcutTargets(timeline = timeline))
        }
}
