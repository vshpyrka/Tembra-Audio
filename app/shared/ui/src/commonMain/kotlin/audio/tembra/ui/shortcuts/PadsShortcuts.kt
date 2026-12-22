package audio.tembra.ui.shortcuts

import audio.tembra.core.drums.HitLevel

/**
 * What the drum sequencer's keys do (feature 014, spec FR-066; contracts/pads-ui.md §8), each returning true when it
 * took the key. Two targets serve them: the step field, which answers the cursor's keys and declines Loop, Mute and
 * Solo, and the screen's root, which answers those three and declines the rest, so a key the field does not take goes
 * on to the root and a cursor key pressed elsewhere moves nothing.
 */
interface PadsShortcuts {
    /** The cursor one step: [direction] −1 left, 1 right; it stops at the bar's ends. */
    fun moveCursor(direction: Int): Boolean

    /** The cursor to the bar's first step, or its [last]. */
    fun cursorToEnd(last: Boolean): Boolean

    /** The neighbouring sound selected: [direction] −1 the one above, 1 the one below; none past the ends. */
    fun neighbourSound(direction: Int): Boolean

    /** What a tap on the cursor's step does in the mode (spec FR-037, FR-039). */
    fun tap(): Boolean

    /** The cursor's hit at [level], added where there is none; null removes it. */
    fun setLevel(level: HitLevel?): Boolean

    /** The previous ([direction] −1) or the next bar on show. */
    fun turnBar(direction: Int): Boolean

    fun toggleLoop(): Boolean

    /** The selected sound muted or heard again. */
    fun toggleMute(): Boolean

    /** The selected sound soloed or not. */
    fun toggleSolo(): Boolean
}
