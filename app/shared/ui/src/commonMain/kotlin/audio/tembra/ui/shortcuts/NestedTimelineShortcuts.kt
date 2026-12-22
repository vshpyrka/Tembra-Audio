package audio.tembra.ui.shortcuts

/**
 * The Timeline's keys that still work on a screen nested above it, a track's settings and the master's effects (feature
 * 013, spec FR-015; contracts/effects-session.md "Keys"; research R22): undo, redo, play or pause and go to the start.
 * The Timeline's own targets are out of composition while a nested screen is on top, so that screen serves these four
 * as the catalogue's Timeline scope and declines every other action, which leaves those keys to whatever would have had
 * them (a text field, a button, nothing).
 *
 * The four callbacks are the screen's own intents. [state] reads the screen's state now: an action that is not
 * available (nothing to undo, a seek during a take) still takes its key, as on the Timeline, and does nothing.
 */
class NestedTimelineShortcuts(
    private val state: () -> NestedTimelineAvailability,
    private val onPlayPause: () -> Unit,
    private val onSkipToStart: () -> Unit,
    private val onUndo: () -> Unit,
    private val onRedo: () -> Unit,
) : TimelineShortcuts {
    override fun playPause() = true.also { onPlayPause() }

    override fun skipToStart() = true.also { if (state().seekEnabled) onSkipToStart() }

    override fun undo() = true.also { if (state().canUndo) onUndo() }

    override fun redo() = true.also { if (state().canRedo) onRedo() }

    override fun step(direction: Int, bar: Boolean) = false

    override fun split() = false

    override fun deleteClip() = false

    override fun zoom(steps: Int) = false

    override fun toggleMute() = false

    override fun toggleSolo() = false

    override fun arm() = false

    override fun record() = false

    override fun toggleMonitor() = false

    override fun toggleMixer() = false

    override fun trackEffects() = false

    override fun editPattern() = false

    override fun resizePattern(bars: Int) = false

    override fun duplicate() = false
}
