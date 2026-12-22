package audio.tembra.ui.pads

import audio.tembra.core.drums.HitLevel
import audio.tembra.ui.shortcuts.PadsShortcuts

/**
 * The keys Pads answers wherever the focus is on it (feature 014, spec FR-066; contracts/pads-ui.md §8), over its
 * [state] and [callbacks] now: L switches Loop, M and O mute and solo the selected sound. They need a pattern on show;
 * without one they decline. M and O take their key and do nothing while nothing is editable, as the sound's M and S do
 * nothing then. The step field's keys are the field's ([StepFieldKeys]): here they decline, and go on to the Timeline's.
 */
internal class PadsRootKeys(
    private val state: () -> PadsUiState,
    private val callbacks: () -> PadsCallbacks,
) : PadsShortcuts {
    override fun moveCursor(direction: Int) = false

    override fun cursorToEnd(last: Boolean) = false

    override fun neighbourSound(direction: Int) = false

    override fun tap() = false

    override fun setLevel(level: HitLevel?) = false

    override fun turnBar(direction: Int) = false

    override fun toggleLoop(): Boolean {
        val now = state() as? PadsUiState.Sequencer ?: return false
        callbacks().onLoop(!now.loop)
        return true
    }

    override fun toggleMute(): Boolean {
        val now = state() as? PadsUiState.Sequencer ?: return false
        if (now.editable) callbacks().onSoundMute(now.selectedSound)
        return true
    }

    override fun toggleSolo(): Boolean {
        val now = state() as? PadsUiState.Sequencer ?: return false
        if (now.editable) callbacks().onSoundSolo(now.selectedSound)
        return true
    }
}
