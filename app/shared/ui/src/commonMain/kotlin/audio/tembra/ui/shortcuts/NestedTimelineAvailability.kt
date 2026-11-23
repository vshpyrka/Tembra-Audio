package audio.tembra.ui.shortcuts

/**
 * What [NestedTimelineShortcuts] asks its screen before it acts (feature 013, spec FR-015): whether the project's
 * history has a step to undo or to redo (neither while a take runs), and whether the playhead may be moved (not during
 * a take, feature 010).
 */
data class NestedTimelineAvailability(
    val canUndo: Boolean,
    val canRedo: Boolean,
    val seekEnabled: Boolean,
)
