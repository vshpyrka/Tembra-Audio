package audio.tembra.ui.mixer

import androidx.compose.runtime.Immutable
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Project
import audio.tembra.core.project.effectCount
import audio.tembra.core.project.effectsSounding
import audio.tembra.ui.designsystem.FaderScale

/**
 * The master strip's state (feature 012, data-model.md §4): the project's master volume in whole percent, and, since
 * feature 013 (spec FR-059), what the strip's "FX" button shows of the master's rack: how many [effects] it holds,
 * which the button reads when there are any, and whether any of them changes the sound now ([effectsSounding]), which
 * lights it.
 */
@Immutable
data class MasterUi(
    val percent: Int = DEFAULT_PERCENT,
    val effects: Int = 0,
    val effectsSounding: Boolean = false,
) {
    companion object {
        /** Feature 009's default master volume (its spec FR-007), the master fader's home on a double tap. */
        const val DEFAULT_PERCENT = FaderScale.Percent.HOME_PERCENT

        /** The master strip of [project]: its volume and its rack's counts. */
        fun of(project: Project): MasterUi = MasterUi(
            percent = project.masterVolume.value,
            effects = project.effectCount(RackTarget.Master),
            effectsSounding = project.effectsSounding(RackTarget.Master) > 0,
        )
    }
}
