package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.project.Beats

/**
 * A request to show [target]'s curve on Timeline (feature 015, data-model.md §4.1; spec FR-010): left in the store by
 * a control's "Show automation" or a notice's "Show", acted on by Timeline, which opens the lane on that setting,
 * brings its row and [stretch] into view (the playhead's place when there is none), and clears the request.
 */
@Immutable
data class ShowRequest(val target: AutomationTarget, val stretch: Stretch? = null) {
    /** What a pass wrote, from its first place to its last: the part of the timeline a notice's "Show" brings into view. */
    @Immutable
    data class Stretch(val from: Beats, val to: Beats)
}
