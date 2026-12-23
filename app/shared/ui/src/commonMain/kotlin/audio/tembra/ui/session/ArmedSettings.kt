package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationTarget

/**
 * The settings "Record moves" is on for, as the session's recorder asks (feature 015, spec FR-031; data-model.md
 * §4.1). Arming is view state: the screens' store holds it, never the document, and the session only reads it and
 * ends it where the specification says a pass or a count-in does. Main thread only.
 */
interface ArmedSettings {
    /** True while the moves of the control of [target] are to be written. */
    fun isArmed(target: AutomationTarget): Boolean

    /** A pass has written [targets]: each is armed no longer (spec FR-036 c). */
    fun disarm(targets: Collection<AutomationTarget>)

    /** A count-in starts: nothing stays armed (spec FR-038). */
    fun disarmAll()
}
