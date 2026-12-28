package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.ui.session.AutomationNotice

/**
 * Automation's commands as plain functions (feature 015, contracts/automation-ui.md §11; Constitution II), built once
 * by an `AutomationController` and handed to the lane, its header, the point bar and the controls' menus; [None] for
 * previews and tests. Each refuses what a running take locks and what the editor would refuse.
 */
@Immutable
data class AutomationCallbacks(
    /** The lane of [owner]'s row, on the setting it showed last, else the volume. */
    val onOpenLane: (owner: RackTarget) -> Unit,
    val onCloseLane: (owner: RackTarget) -> Unit,
    /** "Show automation" of a control's menu: Timeline opens the lane on [target] and brings it into view. */
    val onShow: (target: AutomationTarget) -> Unit,
    /** "Master automation": the Master row with its lane. */
    val onShowMaster: () -> Unit,
    /** A setting chosen in the lane's list. */
    val onChooseSetting: (owner: RackTarget, target: AutomationTarget) -> Unit,
    /** A point on the line at [beats], placed by Snap, and selected: a tap on the line, and "Add point here" of the menu a secondary click on the lane opens. */
    val onAddPoint: (target: AutomationTarget, beats: Beats) -> Unit,
    val onAddPointAtPlayhead: (target: AutomationTarget) -> Unit,
    /** The run of [count] points from [first] selected. */
    val onSelect: (target: AutomationTarget, first: Int, count: Int) -> Unit,
    val onClearSelection: () -> Unit,
    /**
     * One move of a drag: the run from [first] is wanted at [points], made from the curve as it was at the touch. The
     * moves up to [onSettle] are one undo step.
     */
    val onMovePoints: (target: AutomationTarget, first: Int, points: List<AutomationPoint>) -> Unit,
    /** A drag released, or a run of steps over: the undo step closes. */
    val onSettle: () -> Unit,
    /**
     * A drag given up, by Escape: the points of [target] are put back where they were when the drag began, and the
     * drag leaves no undo step. The drag's [onSettle] still follows, when its pointer lifts.
     */
    val onCancelDrag: (target: AutomationTarget) -> Unit,
    /** The selected points' value one step of the scale down (-1) or up (1). */
    val onStep: (direction: Int) -> Unit,
    /** The selected points one grid step earlier (-1) or later (1). */
    val onNudge: (direction: Int) -> Unit,
    /** The bend of the stretch after the point at [index]; no bend makes the stretch straight. */
    val onSetBend: (target: AutomationTarget, index: Int, bend: Bend?) -> Unit,
    val onDeleteSelection: () -> Unit,
    /** The point at [index] removed: a double tap on a selected point, and "Delete" of the menu a secondary click on a point opens. */
    val onDeletePoint: (target: AutomationTarget, index: Int) -> Unit,
    /** "Select all" of the lane's menu: every point of the curve, as one run. */
    val onSelectAll: (target: AutomationTarget) -> Unit,
    /** The lane's switch and a control menu's "Turn automation on" and "off". */
    val onSetOn: (target: AutomationTarget, on: Boolean) -> Unit,
    val onClear: (target: AutomationTarget) -> Unit,
    /** "Record moves" for one setting. */
    val onArm: (target: AutomationTarget, armed: Boolean) -> Unit,
    /**
     * The first finger or pointer went down on the control of an armed setting, and the last one left it: what is
     * written between the two while the project plays (contracts/document-and-session.md §6).
     */
    val onGrip: (target: AutomationTarget) -> Unit,
    val onRelease: (target: AutomationTarget) -> Unit,
    /** The keys' point. */
    val onCursorTo: (target: AutomationTarget, index: Int) -> Unit,
    /** The action of a notice's snackbar: "Turn on", "Show", "Undo". */
    val onNoticeAction: (notice: AutomationNotice) -> Unit,
) {
    companion object {
        val None = AutomationCallbacks(
            onOpenLane = {}, onCloseLane = {}, onShow = {}, onShowMaster = {}, onChooseSetting = { _, _ -> },
            onAddPoint = { _, _ -> }, onAddPointAtPlayhead = {}, onSelect = { _, _, _ -> }, onClearSelection = {},
            onMovePoints = { _, _, _ -> }, onSettle = {}, onCancelDrag = {}, onStep = {}, onNudge = {}, onSetBend = { _, _, _ -> },
            onDeleteSelection = {}, onDeletePoint = { _, _ -> }, onSelectAll = {}, onSetOn = { _, _ -> }, onClear = {},
            onArm = { _, _ -> }, onGrip = {}, onRelease = {}, onCursorTo = { _, _ -> }, onNoticeAction = {},
        )
    }
}
