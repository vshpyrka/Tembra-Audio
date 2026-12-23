package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.PointPlacement
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.scale
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.Beats
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.core.project.Project
import audio.tembra.core.project.SetAutomationOn
import audio.tembra.core.timeline.Snap
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.session.ProjectSession
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map

/**
 * Automation's commands over the session and the store (feature 015, contracts/automation-ui.md §1, §11;
 * contracts/document-and-session.md §9): a plain class, as `RackController` is, built by the ViewModel of whichever
 * screen is in front, so Timeline, the mixer and the racks' screens share one implementation and each keeps one
 * ViewModel. What is remembered beside the document lives in the [store], which outlives this controller.
 *
 * Every command refuses what a running take locks and what the editor would refuse, so no edit is sent that comes back
 * rejected. [grid] is Timeline's Snap and zoom as they are now; a screen without a timeline leaves the default, which
 * places a point where it is put. [report] takes what the screen in front is to say ("A curve holds at most 4,000
 * points"). Nothing is launched here; main thread only, like the session.
 */
class AutomationController(
    private val session: ProjectSession,
    private val store: AutomationViewStore,
    private val grid: () -> PointGrid = { PointGrid() },
    private val report: (AutomationNotice) -> Unit = {},
) {
    /** The commands as the lane, its header and the controls take them: built once, the same object for the controller's life. */
    val callbacks: AutomationCallbacks = AutomationCallbacks.None.copy(
        onOpenLane = ::openLane,
        onCloseLane = ::closeLane,
        onAddPoint = ::addPoint,
        onSelect = ::select,
        onClearSelection = ::clearSelection,
        onMovePoints = ::movePoints,
        onSettle = ::settle,
        onSetOn = ::setOn,
        onShow = ::show,
        onArm = ::arm,
        onGrip = ::grip,
        onRelease = ::release,
        onNoticeAction = ::noticeAction,
        onNoticeShown = { noticeShown() },
    )

    /**
     * The session's notice as the screen in front words it ("Recorded: Tone, Track 1" with "Show"): handed to a
     * collector when one is posted, and at once to a screen that comes in front while one waits. A screen says it is
     * showing a notice with [noticeShown], and shows it only when that returns true.
     */
    val notices: Flow<AutomationMessage> = session.state.map { it.automationNotice }.distinctUntilChanged().filterNotNull()
        .map { notice -> AutomationMessage(notice, AutomationCopy.notice(notice, project()), AutomationCopy.action(notice)) }

    // --- Lanes -------------------------------------------------------------------------------------------------------

    /** Opens the lane of [owner]'s row on the setting it showed last, else the volume (spec FR-004, FR-062). */
    fun openLane(owner: RackTarget) {
        val project = project() ?: return
        PerfTrace.section(PerfSection.AUTOMATION_LANE_OPEN) {
            store.state(project)
            store.update { it.opened(owner) }
        }
    }

    /** Closes the lane of [owner]'s row; a drag in the air ends as the step it is. */
    fun closeLane(owner: RackTarget) {
        settle()
        store.update { it.closed(owner) }
    }

    // --- Points ------------------------------------------------------------------------------------------------------

    /**
     * Adds a point on the line of [target] at [beats], placed by Snap, and selects it (spec FR-019, FR-020). A curve
     * that holds 4 000 points takes none and the screen says so; a place two points already share takes none either.
     */
    fun addPoint(target: AutomationTarget, beats: Beats) {
        val project = project() ?: return
        if (locked() || written(target) || project.scale(target) == null) return
        val curve = project.automation(target)
        if (curve != null && curve.points.size >= AutomationCurve.MAX_POINTS) {
            report(AutomationNotice.CurveFull(target))
            return
        }
        val placed = Snap.snap(beats, grid().snap, project.timeSignature)
        if (curve != null && curve.points.count { it.beats == placed } >= PLACE_HOLDS) return
        settle()
        PerfTrace.section(PerfSection.AUTOMATION_POINT_ADD) { session.edit(AddAutomationPoint(target, placed)) }
        // Beside a point at the same place the new one is the later of the two.
        val index = project()?.automation(target)?.points?.indexOfLast { it.beats == placed } ?: return
        if (index >= 0) store.update { it.copy(selection = PointSelection(target, index)) }
    }

    /** Selects the run of [count] points of [target]'s curve from [first]; one that the curve does not have selects nothing. */
    fun select(target: AutomationTarget, first: Int, count: Int) {
        if (written(target)) return
        val points = project()?.automation(target)?.points?.size ?: return
        if (count < 1 || first < 0 || first + count > points) return
        store.update { it.copy(selection = PointSelection(target, first, count)) }
    }

    fun clearSelection() = store.update { it.copy(selection = null) }

    /**
     * One move of a drag (spec FR-021, FR-026, FR-028): the run of [target]'s curve from [first] is wanted at [points],
     * which the lane makes from the curve as it was at the touch. The run moves as one and keeps its shape: it is
     * placed by `PointPlacement` between its neighbours, on the grid with Snap on, and every value is held inside the
     * setting's range. One edit, which the engine hears as one curve; the moves up to [settle] are one undo step.
     */
    fun movePoints(target: AutomationTarget, first: Int, points: List<AutomationPoint>) {
        val project = project() ?: return
        if (locked() || written(target) || points.isEmpty()) return
        val scale = project.scale(target) ?: return
        val curve = project.automation(target) ?: return
        val last = first + points.size - 1
        if (first < 0 || last > curve.points.lastIndex) return
        PerfTrace.section(PerfSection.AUTOMATION_POINT_DRAG) {
            val signature = project.timeSignature
            val now = grid()
            val (before, after) = PointPlacement.neighbours(curve.points, first, last)
            // A place holds two points: a run that begins or ends with two at one place leaves no room for a third.
            val earlier = before?.let { it.copy(full = it.full || points.size > 1 && points[1].beats == points[0].beats) }
            val later = after?.let { it.copy(full = it.full || points.size > 1 && points[points.lastIndex - 1].beats == points.last().beats) }
            // The run keeps its length: the room its first point has ends that much before the neighbour after it.
            val span = points.last().beats.value - points.first().beats.value
            val room = later?.let { PointPlacement.Neighbour(Beats(it.beats.value - span), it.full) }
            val start = PointPlacement.place(points.first().beats, earlier, room, now.step(signature), now.gap(signature))
            val shift = start.value - points.first().beats.value
            val low = scale.range.start
            val high = scale.range.endInclusive
            val placed = points.mapIndexed { index, point ->
                point.copy(
                    beats = if (index == 0) start else Beats(point.beats.value + shift),
                    value = if (point.value.isNaN()) curve.points[first + index].value else point.value.coerceIn(low, high),
                )
            }
            session.edit(MoveAutomationPoints(target, first, placed.toPersistentList()))
        }
    }

    /** A drag released: the undo step closes, so the next move starts a new one (spec FR-029). */
    fun settle() = session.closeEditGroup()

    // --- The switch --------------------------------------------------------------------------------------------------

    /**
     * Switches [target]'s automation on or off (spec FR-042), at the playhead's place: the audible position while the
     * project plays, the stopped playhead otherwise, so the value the setting takes on the way off is the one that
     * sounds. Nothing without a curve, and nothing when it is already so. Available during a take.
     */
    fun setOn(target: AutomationTarget, on: Boolean) {
        val curve = project()?.automation(target) ?: return
        if (curve.on == on) return
        settle()
        session.edit(SetAutomationOn(target, on, session.audiblePosition()))
    }

    // --- Recording moves, Show and the notice (contracts/automation-ui.md §9 to §11) --------------------------------------

    /**
     * "Record moves" for the setting at [target] (spec FR-031): while it is armed and the project plays, the moves of
     * its control are written into its curve by the session's recorder, which reads the store. Belongs to the setting,
     * not to a lane. Refused while a count-in or a take runs (spec FR-038) and for a setting the project does not have.
     */
    fun arm(target: AutomationTarget, armed: Boolean) {
        val project = project() ?: return
        if (locked() || project.scale(target) == null) return
        store.state(project)
        store.update { it.arming(target, armed) }
    }

    /**
     * The first finger or pointer went down on the control of [target]: the session's recorder begins to write its
     * moves when the setting is armed and the project plays, and does nothing otherwise.
     */
    fun grip(target: AutomationTarget) = session.grip(target)

    /** The last finger or pointer left the control of [target]. */
    fun release(target: AutomationTarget) = session.release(target)

    /**
     * "Show automation" (spec FR-010): a request Timeline acts on, opening the lane on [target] with its row and the
     * playhead's place in view. Neither the project nor playback is touched.
     */
    fun show(target: AutomationTarget) = ask(ShowRequest(target))

    /**
     * The action of [notice]'s message. "Show" of a recorded pass asks for the first setting it wrote with the written
     * stretch in view (spec FR-036 d). A full curve's notice has none.
     */
    fun noticeAction(notice: AutomationNotice) {
        when (notice) {
            is AutomationNotice.Recorded -> notice.targets.firstOrNull()?.let { ask(ShowRequest(it, notice.from, notice.to)) }
            // "Turn on" comes with the notice that offers it (spec FR-041).
            is AutomationNotice.HandedOver -> Unit
            is AutomationNotice.CurveFull -> Unit
        }
    }

    /**
     * The screen in front is showing the session's notice: with [notice], true only when it is still the one that
     * waits, so that it is shown once (another screen may have been handed it too); without one, whatever waits is
     * taken down.
     */
    fun noticeShown(notice: AutomationNotice? = null): Boolean = session.automationNoticeShown(notice)

    private fun ask(request: ShowRequest) {
        val project = project() ?: return
        if (project.scale(request.target) == null) return
        store.state(project)
        store.update { it.copy(request = request) }
    }

    private fun project(): Project? = session.state.value.project

    /** A count-in or a take runs: points are not added, moved or removed (contracts/document-and-session.md §9). */
    private fun locked(): Boolean = session.state.value.recording.takeRunning

    /**
     * The pass that is being recorded has written [target]: its lane shows the pass's working curve, whose points are
     * not the document's until the pass ends (contracts/document-and-session.md §6 rule 3), so none is added, selected
     * or moved meanwhile.
     */
    private fun written(target: AutomationTarget): Boolean = target in session.state.value.passCurves

    private companion object {
        /** How many points one place holds: two, which is a sudden change. */
        const val PLACE_HOLDS = 2
    }
}
