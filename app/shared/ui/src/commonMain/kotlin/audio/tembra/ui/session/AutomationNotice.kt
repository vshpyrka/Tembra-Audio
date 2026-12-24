package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.project.Beats
import kotlinx.collections.immutable.ImmutableList

/**
 * What the session has to say about automation (feature 015, data-model.md §4.3; contracts/document-and-session.md
 * §7): one notice at a time on `SessionState.automationNotice`, state that stays until the screen in front has shown
 * it, as the effects' overload notice is. `step` is the history's step at the time; it only tells two notices of the
 * same settings apart, as `serial` does for a full curve, which leaves no step behind.
 */
sealed interface AutomationNotice {
    /** Settings changed by hand whose curves were switched off (spec FR-041): "Automation off: Volume, Track 1", with "Turn on". */
    data class HandedOver(val targets: ImmutableList<AutomationTarget>, val step: Int) : AutomationNotice

    /** A recorded pass wrote [targets] between [from] and [to] (spec FR-036): "Recorded: Tone, Track 1", with "Show". */
    data class Recorded(val targets: ImmutableList<AutomationTarget>, val from: Beats, val to: Beats, val step: Int) : AutomationNotice

    /**
     * The curve of [target] holds its 4 000 points and took no more (spec FR-020). [serial] counts the session's
     * notices of this kind, so that a second one for the same setting is another notice to a screen that is still
     * showing the first; a screen's own report of a tap that added nothing carries none.
     */
    data class CurveFull(val target: AutomationTarget, val serial: Int = 0) : AutomationNotice

    /**
     * The curve of [target] was removed with "Clear automation" (spec FR-044): "Automation cleared", with "Undo", which
     * is good while the removal is the latest step of the history.
     */
    data class Cleared(val target: AutomationTarget, val step: Int) : AutomationNotice
}
