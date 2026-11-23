package audio.tembra.ui.effects

import audio.tembra.core.effects.EffectSettings

/**
 * What the controls of one card know of one another while they are in use (feature 013, contracts/effects-ui.md
 * "Gestures"; spec FR-043, FR-044): how many of them a pointer holds, the card's knobs and the handles of its plot
 * alike, and what a single key or wheel step of a knob last asked the rack for. With it a knob shows in the same frame
 * what a held handle of the plot sets, the plot what a held knob sets, and the plot shows a knob's single step at once
 * where it lets every other change from outside glide.
 *
 * Plain fields, written by the controls' input handlers and read in effects and in the draw phase, never while
 * composing: a press or a step recomposes nothing by itself. One per card on screen, remembered by the card.
 * [onRackHeld] is told when the first control is pressed (true) and when the last is let go (false).
 */
internal class CardHold(private val onRackHeld: (Boolean) -> Unit) {
    private var holds = 0
    private var asked: EffectSettings? = null
    private var stepped: EffectSettings? = null

    /** Whether a knob or a handle of the card is held right now. */
    val held: () -> Boolean = { holds > 0 }

    /** A control of the card was pressed (true) or let go (false); the plot counts as one control while any of its handles is held. */
    val onHeld: (Boolean) -> Unit = { now ->
        val before = holds
        holds = (before + if (now) 1 else -1).coerceAtLeast(0)
        if (before == 0 && now) onRackHeld(true)
        if (before == 1 && !now) onRackHeld(false)
    }

    /** A knob of the card asked the rack for [settings], the effect standing at [from]; the same settings again are no change the plot will see. */
    fun asked(settings: EffectSettings, from: EffectSettings) {
        asked = settings.takeIf { it != from }
    }

    /**
     * What a knob asked for last was a single step, an arrow key or a wheel notch: the plot shows exactly that change
     * at once. Told after the knob's turn was reported, and only for a turn that was.
     */
    val onSingleStep: () -> Unit = {
        stepped = asked
        asked = null
    }

    /**
     * Whether [settings], as they reach the plot, are what a single step of a knob asked for. Answered once: the same
     * settings arriving again by another way (an undo, then a redo) are a jump like any other.
     */
    val takeStep: (EffectSettings) -> Boolean = { settings ->
        val single = stepped != null && settings == stepped
        if (single) stepped = null
        single
    }
}
