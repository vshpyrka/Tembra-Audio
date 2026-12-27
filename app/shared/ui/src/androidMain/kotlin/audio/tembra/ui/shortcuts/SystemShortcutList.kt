package audio.tembra.ui.shortcuts

import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import androidx.compose.ui.input.key.nativeKeyCode

/**
 * The catalogue as Android's system shortcut list (feature 011, spec FR-022; research R6), which Meta+/ shows: one group
 * per scope, titled as on the shortcut sheet, each chord of each entry with its label; Ctrl stands for the primary
 * modifier. Returned to `Activity.onProvideKeyboardShortcuts`. Without the [drumSequencer] (release builds, 2026-12-25)
 * it lists what the sheet lists then: no Pads group, no "Open Pads", no "Edit pattern".
 */
fun systemShortcutGroups(drumSequencer: Boolean): List<KeyboardShortcutGroup> {
    val shown = ShortcutCatalogue.shown(drumSequencer)
    return ShortcutScope.entries.mapNotNull { scope ->
        val items = shown.filter { it.scope == scope }.flatMap { shortcut ->
            shortcut.chords.map { chord -> chord.info(shortcut.label) }
        }
        if (items.isEmpty()) null else KeyboardShortcutGroup(ShortcutCopy.scopeTitle(scope), items)
    }
}

private fun KeyChord.info(label: String): KeyboardShortcutInfo {
    val modifiers = (if (primary) KeyEvent.META_CTRL_ON else 0) or (if (shift) KeyEvent.META_SHIFT_ON else 0)
    return when (val key = key) {
        is ChordKey.Character -> KeyboardShortcutInfo(label, key.char, modifiers)
        is ChordKey.Named -> KeyboardShortcutInfo(label, key.key.nativeKeyCode, modifiers)
    }
}
