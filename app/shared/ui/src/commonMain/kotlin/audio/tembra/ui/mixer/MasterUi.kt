package audio.tembra.ui.mixer

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.Project
import audio.tembra.core.project.effectCount
import audio.tembra.core.project.effectsSounding
import audio.tembra.ui.automation.AutomationUiMapper
import audio.tembra.ui.automation.AutomationViewState
import audio.tembra.ui.automation.ControlAutomationUi
import audio.tembra.ui.designsystem.FaderScale

/**
 * The master strip's state (feature 012, data-model.md §4): the master volume in whole percent, and, since feature 013
 * (spec FR-059), what the strip's "FX" button shows of the master's rack: how many [effects] it holds, which the
 * button reads when there are any, and whether any of them changes the sound now ([effectsSounding]), which lights it.
 *
 * [percent] is the volume on show (feature 015, spec FR-040): the project's own, and the curve's at the session's
 * place while the volume follows one. The transport bar's slider shows the same figure.
 */
@Immutable
data class MasterUi(
    val percent: Int = DEFAULT_PERCENT,
    val effects: Int = 0,
    val effectsSounding: Boolean = false,
    /** What the master's fader and the transport bar's slider need for their mark and their menu (feature 015, spec FR-008, FR-039). */
    val volume: ControlAutomationUi = ControlAutomationUi(AutomationTarget.MasterVolume),
) {
    companion object {
        /** Feature 009's default master volume (its spec FR-007), the master fader's home on a double tap. */
        const val DEFAULT_PERCENT = FaderScale.Percent.HOME_PERCENT

        /**
         * The master strip of [project]: its volume and its rack's counts. A volume that follows a curve is shown at the
         * curve's value at the session's [position], to the whole percent (feature 015, spec FR-039, FR-040);
         * [automation] is the store's view state, which says whether the volume is armed, and [pass] the working curves
         * of the settings the pass that is being recorded has written (`SessionState.passCurves`), as for a track's
         * strip (`StripUi.forProject`).
         */
        fun of(
            project: Project,
            automation: AutomationViewState = AutomationViewState(),
            position: Beats = Beats.Zero,
            pass: Map<AutomationTarget, AutomationCurve> = emptyMap(),
        ): MasterUi = MasterUi(
            percent = AutomationUiMapper.masterPercent(project, position, pass),
            effects = project.effectCount(RackTarget.Master),
            effectsSounding = project.effectsSounding(RackTarget.Master) > 0,
            volume = AutomationUiMapper.control(project, automation, AutomationTarget.MasterVolume, pass),
        )
    }
}
