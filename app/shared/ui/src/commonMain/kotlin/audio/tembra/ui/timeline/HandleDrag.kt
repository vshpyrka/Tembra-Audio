package audio.tembra.ui.timeline

import androidx.compose.runtime.Immutable
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId

/**
 * The drag of a pattern clip's handle in progress (feature 014, spec FR-020): the clip and the end the drag has it at,
 * already on one of the clip's bar lines. View state until the handle is released, when it becomes one edit.
 */
@Immutable
data class HandleDrag(val clipId: ClipId, val endBeats: Beats)
