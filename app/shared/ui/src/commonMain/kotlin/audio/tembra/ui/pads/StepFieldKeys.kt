package audio.tembra.ui.pads

import audio.tembra.core.drums.HitLevel
import audio.tembra.ui.shortcuts.PadsShortcuts

/**
 * The step field's keys (feature 014, spec FR-066; contracts/pads-ui.md §8) over the sequencer's [state] and
 * [callbacks] now: the cursor and the selected sound move, the bar turns, and the cursor's step of the selected sound is
 * tapped, set to a level or cleared, as a tap and the level menu do it. While nothing is editable an edit asks for
 * nothing and its key is still the field's, as a tap on the field does nothing then. L, M and O are the screen's: the
 * field declines them and they go on to its root ([PadsRootKeys]).
 */
internal class StepFieldKeys(
    private val state: () -> PadsUiState.Sequencer,
    private val callbacks: () -> PadsCallbacks,
) : PadsShortcuts {
    override fun moveCursor(direction: Int) = true.also { callbacks().onCursorMove(direction) }

    override fun cursorToEnd(last: Boolean) = true.also { callbacks().onCursorEnd(last) }

    override fun neighbourSound(direction: Int) = true.also { callbacks().onNeighbourSound(direction) }

    override fun tap() = true.also {
        val now = state()
        if (now.editable) callbacks().onStepTap(now.selectedSound, cursorStep(now))
    }

    override fun setLevel(level: HitLevel?) = true.also {
        val now = state()
        if (now.editable) callbacks().onStepLevel(now.selectedSound, cursorStep(now), level)
    }

    /** The next or the previous bar; past the pattern's first or last there is none, and the key is still taken. */
    override fun turnBar(direction: Int) = true.also {
        val now = state()
        val bar = now.barOnShow + direction
        if (bar in 0 until now.bars) callbacks().onBar(bar)
    }

    override fun toggleLoop() = false

    override fun toggleMute() = false

    override fun toggleSolo() = false

    /** The step the keys act on: the cursor's, held inside the bar, or the bar's first while there is no cursor. */
    private fun cursorStep(now: PadsUiState.Sequencer): Int = (now.cursor?.step ?: 0).coerceIn(0, now.grid.stepsPerBar - 1)
}
