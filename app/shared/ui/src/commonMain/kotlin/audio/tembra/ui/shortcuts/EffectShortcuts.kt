package audio.tembra.ui.shortcuts

/**
 * What the keys of an effect's focused control do (feature 013, spec FR-065; contracts/effects-session.md "Keys"): the
 * target of the catalogue's `Effects` scope. The focused knob or curve handle is the target itself: it resolves its own
 * keys through the catalogue and dispatches them here, so the shortcut sheet lists exactly the keys the controls
 * answer. Each returns true when the control acted, which consumes the key; false leaves the key to what lies behind
 * (a handle that has no setting along the arrow's direction).
 */
interface EffectShortcuts {
    /**
     * One step (spec FR-019): [dx] 1 for Right and −1 for Left, [dy] 1 for Up and −1 for Down, the other 0. A knob has
     * one setting, which Up and Right raise and Down and Left lower; a handle steps its horizontal setting by [dx] and
     * its vertical one by [dy].
     */
    fun step(dx: Int, dy: Int): Boolean

    /** One page (6 dB, 10 %, an octave, a tenth of the travel): [direction] 1 for Page Up, −1 for Page Down. */
    fun page(direction: Int): Boolean

    /** Back to the default. */
    fun home(): Boolean
}
