package audio.tembra.ui.shortcuts

/** What the Timeline's keys do (feature 009's FR-057, listed in feature 011's catalogue); each returns true when it acted. */
interface TimelineShortcuts {
    fun playPause(): Boolean

    fun skipToStart(): Boolean

    /** One grid step ([bar] false) or one bar, back ([direction] < 0) or forward. */
    fun step(direction: Int, bar: Boolean): Boolean

    fun split(): Boolean

    fun deleteClip(): Boolean

    fun undo(): Boolean

    fun redo(): Boolean

    fun zoom(steps: Int): Boolean

    fun toggleMute(): Boolean

    fun toggleSolo(): Boolean

    /** Feature 010 (FR-028): arm the selected track, record (or end the take, or cancel a count-in), toggle monitoring. */
    fun arm(): Boolean

    fun record(): Boolean

    fun toggleMonitor(): Boolean

    /** Feature 012 (FR-017, FR-029): open or close the mixer sheet. */
    fun toggleMixer(): Boolean

    /** Feature 013 (FR-057): the selected track's settings with its rack in view, as "Effects" in its menu opens them. */
    fun trackEffects(): Boolean

    /** Feature 014 (FR-018): the selected pattern clip's pattern on Pads; false without one, so the key goes on. */
    fun editPattern(): Boolean

    /** Feature 014 (FR-020): the selected pattern clip's end a bar later ([bars] 1) or earlier (−1); false without one. */
    fun resizePattern(bars: Int): Boolean

    /** Feature 014 (FR-023): a copy of the selected pattern clip after it; false without one. */
    fun duplicate(): Boolean
}
