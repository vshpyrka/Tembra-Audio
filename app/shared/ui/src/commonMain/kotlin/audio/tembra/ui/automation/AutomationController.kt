package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.PointPlacement
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.scale
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClearAutomation
import audio.tembra.core.project.GridSize
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.RemoveAutomationPoints
import audio.tembra.core.project.SetAutomationBend
import audio.tembra.core.project.SetAutomationOn
import audio.tembra.core.timeline.Snap
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.SessionState
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Automation's commands over the session and the store (feature 015, contracts/automation-ui.md §1, §11;
 * contracts/document-and-session.md §9): a plain class, as `RackController` is, built by the ViewModel of whichever
 * screen is in front, so Timeline, the mixer and the racks' screens share one implementation and each keeps one
 * ViewModel. What is remembered beside the document lives in the [store], which outlives this controller.
 *
 * Every command refuses what a running take locks and what the editor would refuse, so no edit is sent that comes back
 * rejected. [grid] is Timeline's Snap and zoom as they are now; a screen without a timeline leaves the default, which
 * places a point where it is put. [report] takes what the screen in front is to say ("A curve holds at most 4,000
 * points").
 *
 * `kotlin-concurrency-and-flow`: [notices] is cold and collected by the screen, so nothing is launched by the
 * constructor. The one launch is `closeStepRun`, the wait that ends a run of the point bar's steps ([step], [nudge]),
 * owned by [scope], which is the scope of the ViewModel that built the controller and is cancelled with it; each step
 * starts the wait again, [settle] and a drag's first move end it, and one that ends after another edit closes nothing.
 * The owner calls [close] when it goes, so a run its scope can no longer close is closed there. A message whose offer
 * can pass ("Undo" of a cleared curve) carries the wait for that as a suspending function: the screen's snackbar runs
 * it in its own coroutine and cancels it with the message, so the controller launches nothing for it. Main thread
 * only, like the session.
 */
class AutomationController(
    private val session: ProjectSession,
    private val store: AutomationViewStore,
    /** The owner's scope: the one job the controller has, the 500 ms that close a run of steps, runs in it. */
    private val scope: CoroutineScope,
    private val grid: () -> PointGrid = { PointGrid() },
    private val report: (AutomationNotice) -> Unit = {},
) {
    /** The wait that ends the run of steps in the air; null when no run waits. */
    private var stepRun: Job? = null

    /** The step of the history the last step of the run that waits left: while the history stands there, the run is what is open. */
    private var steppedAt = 0

    /** A removed curve's [notice] as this controller handed it to its screen, with the [project] the curve was removed in. */
    private class Offer(val notice: AutomationNotice.Cleared, val project: ProjectId?)

    /** The removal whose "Undo" this controller's screen was handed last ([message]); null before the first. */
    private var offered: Offer? = null

    /** The commands as the lane, its header and the controls take them: built once, the same object for the controller's life. */
    val callbacks: AutomationCallbacks = AutomationCallbacks.None.copy(
        onOpenLane = ::openLane,
        onCloseLane = ::closeLane,
        onShowMaster = ::showMaster,
        onChooseSetting = ::chooseSetting,
        onAddPoint = ::addPoint,
        onSelect = ::select,
        onClearSelection = ::clearSelection,
        onMovePoints = ::movePoints,
        onSettle = ::settle,
        onCancelDrag = ::cancelDrag,
        onStep = ::step,
        onNudge = ::nudge,
        onSetBend = ::setBend,
        onDeleteSelection = ::deleteSelection,
        onDeletePoint = ::deletePoint,
        onSelectAll = ::selectAll,
        onSetOn = ::setOn,
        onClear = ::clear,
        onShow = ::show,
        onArm = ::arm,
        onGrip = ::grip,
        onRelease = ::release,
        onNoticeAction = ::noticeAction,
    )

    /**
     * The session's notice as the screen in front words it ("Recorded: Tone, Track 1" with "Show", "Automation off:
     * Volume, Track 1" with "Turn on", "Automation cleared" with "Undo"): handed to a collector when one is posted,
     * and at once to a screen that comes in front while one waits. A screen says it is showing a notice with
     * [noticeShown], and shows it only when that returns true.
     */
    val notices: Flow<AutomationMessage> = session.state.map { it.automationNotice }.distinctUntilChanged().filterNotNull()
        .map { notice -> message(notice) }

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

    /** "Master automation" and "Hide master automation" (spec FR-009): opens the master's lane, or closes it when it is open. */
    fun showMaster() {
        val project = project() ?: return
        if (RackTarget.Master in store.state(project).lanes) closeLane(RackTarget.Master) else openLane(RackTarget.Master)
    }

    /**
     * Shows [target] in the lane of [owner]'s row (spec FR-012, FR-062); works during a take (FR-038). Refused for a
     * target that does not resolve or is not the row's. The store remembers the setting for the row, so the lane shows
     * it again when it is opened the next time; a row whose lane is closed is given it all the same, and nothing opens.
     * The points selected in the lane leave it with the setting they belong to: a drag of them in the air ends as the
     * step it is, as when the lane closes. The setting the lane shows already changes nothing.
     */
    fun chooseSetting(owner: RackTarget, target: AutomationTarget) {
        val project = project() ?: return
        if (target.owner != owner || project.scale(target) == null) return
        val view = store.state(project)
        if (view.settingOf(owner) == target) return
        if (view.selection?.target?.owner == owner) settle()
        store.update { it.showing(owner, target) }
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
        val points = project()?.automation(target)?.points ?: return
        val index = points.indexOfLast { it.beats == placed }
        if (index >= 0) store.update { it.copy(selection = PointSelection(target, index, of = points.size)) }
    }

    /**
     * Selects the run of [count] points of [target]'s curve from [first]; one that the curve does not have selects
     * nothing, and nothing is selected while a count-in or a take runs (a selection made before stays). The selection
     * is made on the curve as it is now ([PointSelection.of]): it goes when a point comes or goes behind it.
     */
    fun select(target: AutomationTarget, first: Int, count: Int) {
        if (locked() || written(target)) return
        val points = project()?.automation(target)?.points?.size ?: return
        if (count < 1 || first < 0 || first + count > points) return
        store.update { it.copy(selection = PointSelection(target, first, count, of = points)) }
    }

    /**
     * "Select all" of the lane's menu (spec FR-028): every point of [target]'s curve as one run, which a drag and the
     * point bar then move, step and remove together. Nothing for a setting without a curve, which has no point, and
     * nothing where [select] selects nothing: while a count-in or a take runs, and for a setting the pass has written.
     */
    fun selectAll(target: AutomationTarget) {
        val points = project()?.automation(target)?.points?.size ?: return
        select(target, 0, points)
    }

    fun clearSelection() = store.update { it.copy(selection = null) }

    /**
     * One move of a drag (spec FR-021, FR-026, FR-028): the run of [target]'s curve from [first] is wanted at [points],
     * which the lane makes from the curve as it was at the touch. The run moves as one and keeps its shape: it is
     * placed by `PointPlacement` between its neighbours, on the grid with Snap on, and every value is held inside the
     * setting's range. One edit, which the engine hears as one curve; the moves up to [settle] are one undo step.
     *
     * Only the selected run moves, which is what the lane drags. The lane names the points by their places as they
     * were at the touch, so when a point has come or gone since (Delete in the point bar under another finger, an
     * undo) the selection has gone with it, and the rest of the drag moves nothing rather than the points that have
     * those places now.
     */
    fun movePoints(target: AutomationTarget, first: Int, points: List<AutomationPoint>) {
        val project = project() ?: return
        if (locked() || written(target) || points.isEmpty()) return
        val scale = project.scale(target) ?: return
        val curve = project.automation(target) ?: return
        if (first < 0 || first + points.size - 1 > curve.points.lastIndex) return
        val selection = store.state(project).selection
        if (selection == null || selection.target != target || selection.first != first || selection.count != points.size) return
        // A drag that begins while a run of steps waits ends the run: the drag is a step of its own (spec FR-030), and
        // the wait cannot end in the middle of it.
        if (stepRun != null) settle()
        PerfTrace.section(PerfSection.AUTOMATION_POINT_DRAG) { place(project, target, first, points, curve, scale) }
    }

    /**
     * The bend of the stretch of [target]'s curve after the point at [index] (spec FR-027): one move of a bend
     * handle's drag, or with no [bend] the double tap that makes the stretch straight again. A point stores no bend
     * for a straight stretch, whether it is asked for as none or as [Bend.Straight], which a drag across the straight
     * line gives. Refused for a place that has no stretch to bend: the curve's last point, which none follows, and a
     * stretch whose two points stand at one place of the setting's travel, which is level in the lane whatever its
     * bend and shows no handle: two points of one value, and two of a fader's values under its foot.
     *
     * One edit, which the engine hears as one curve. The moves of a drag up to [settle] are one undo step. A bend made
     * straight is a step of its own (spec FR-030): no release follows a double tap, so the step is closed here, before
     * the edit and after it, and neither the drag before nor the drag after it is undone with it. A bend the stretch
     * has already is no edit and closes nothing, so that a drag in the air elsewhere stays one step.
     */
    fun setBend(target: AutomationTarget, index: Int, bend: Bend?) {
        if (locked() || written(target)) return
        val project = project() ?: return
        val points = project.automation(target)?.points ?: return
        val scale = project.scale(target) ?: return
        if (index < 0 || index >= points.lastIndex) return
        if (scale.travelOf(points[index].value) == scale.travelOf(points[index + 1].value)) return
        val stored = bend?.takeUnless { it == Bend.Straight }
        if (points[index].bend == stored) return
        if (bend == null) settle()
        session.edit(SetAutomationBend(target, index, stored))
        if (bend == null) settle()
    }

    /**
     * The selected points' value one step of the setting's scale down ([direction] -1) or up (1), the step of an arrow
     * key on the setting's own control (spec FR-024): 0.5 dB, 1 %, a semitone, a hundredth of the travel. Several
     * points take the step together or not at all: where one of them stands at the end of the range, or less than a
     * step from it, the selection stays, as a dragged one stops together, so that the shape between its points is
     * kept (spec FR-028). The places
     * are left as they are, so a point that lies off the grid, as a recorded one does, stays there with Snap on. One
     * edit; a run of steps is one undo step, which ends [STEP_RUN_MILLIS] after the last or at [settle].
     */
    fun step(direction: Int) {
        val project = project() ?: return
        val selection = selection(project) ?: return
        val scale = project.scale(selection.target) ?: return
        val curve = project.automation(selection.target) ?: return
        val run = curve.points.subList(selection.first, selection.last + 1)
        val stepped = run.map { it.copy(value = scale.step(it.value, direction)) }
        if (stepped.indices.any { stepped[it].value == run[it].value }) return
        // Among several, one that the end of the range cut short has not taken the step the others took: the step back
        // would not bring it home. One point alone may be cut short: it has reached the end.
        if (run.size > 1 && stepped.indices.any { abs(scale.travelOf(scale.step(stepped[it].value, -direction)) - scale.travelOf(run[it].value)) > WHOLE_STEP_TRAVEL }) return
        session.edit(MoveAutomationPoints(selection.target, selection.first, stepped.toPersistentList()))
        stepSettled()
    }

    /**
     * The selected points one grid step earlier ([direction] -1) or later (1), a sixteenth note with Snap off (spec
     * FR-024). With Snap on the run's first point goes to the next grid line in that direction: one step from a line,
     * and from a place between two lines, where a recorded point lies, the line before or after it, so that no line
     * is passed. They are placed as a drag's move is ([movePoints]): as one run that keeps its shape, stopping at a
     * neighbour's place and never passing it (spec FR-026). One edit; a run of steps is one undo step, as for [step].
     */
    fun nudge(direction: Int) {
        val project = project() ?: return
        val selection = selection(project) ?: return
        val scale = project.scale(selection.target) ?: return
        val curve = project.automation(selection.target) ?: return
        val signature = project.timeSignature
        val step = grid().step(signature)?.value?.takeIf { it > 0.0 }
        val by = if (step != null) {
            // The next line in the direction: one grid step from a line, less from a place between two.
            val lines = curve.points[selection.first].beats.value / step
            val next = if (direction < 0) ceil(lines - ON_A_LINE) - 1 else floor(lines + ON_A_LINE) + 1
            next * step - lines * step
        } else {
            (GridSize.Sixteenth.beatsOf(signature) ?: return).value * direction
        }
        val wanted = curve.points.subList(selection.first, selection.last + 1).map { it.copy(beats = Beats(it.beats.value + by)) }
        val before = session.state.value.historyStep
        place(project, selection.target, selection.first, wanted, curve, scale)
        // A nudge that a neighbour stopped where it stood is no edit and starts no wait: the wait's end would close a
        // step that is not this run's, a drag in the air elsewhere.
        if (session.state.value.historyStep != before) stepSettled()
    }

    /**
     * Removes the selected points at once (spec FR-025), as one edit and one undo step, and clears the selection: the
     * line then runs straight between the neighbours that remain. With a curve's last point the curve goes: the
     * setting keeps the value the curve had at the playhead's place, the place [setOn] reads, and its controls lose
     * their mark.
     */
    fun deleteSelection() {
        val project = project() ?: return
        val selection = selection(project) ?: return
        settle()
        if (session.edit(RemoveAutomationPoints(selection.target, selection.first, selection.count, session.audiblePosition())) != null) return
        store.update { it.copy(selection = null) }
    }

    /**
     * Removes the point at [index] of [target]'s curve at once (spec FR-025): what a double tap on a selected point
     * asks for, as one edit and one undo step, the way [deleteSelection] removes a run. The line then runs straight
     * across the gap: the stretch the point leaves has no bend (spec FR-027), and the other stretches keep theirs.
     * With a curve's only point the curve goes, and the setting keeps the value it had at the playhead's place. What
     * is selected on the curve goes with the point, since its places name other points now; a selection in another
     * lane stays. Nothing for a point the curve does not have, and refused where the bar's Delete is: while a
     * count-in or a take runs, and for a setting the pass has written.
     */
    fun deletePoint(target: AutomationTarget, index: Int) {
        val project = project() ?: return
        if (locked() || written(target)) return
        val points = project.automation(target)?.points ?: return
        if (index !in points.indices) return
        val selected = store.state(project).selection?.target == target
        settle()
        if (session.edit(RemoveAutomationPoints(target, index, 1, session.audiblePosition())) != null) return
        if (selected) store.update { it.copy(selection = null) }
    }

    /**
     * A drag released, or a run of steps over: the undo step closes, so the next move starts a new one (spec FR-029),
     * and the wait of a run of steps is ended with it.
     */
    fun settle() {
        stepRun?.cancel()
        stepRun = null
        session.closeEditGroup()
    }

    /**
     * A drag given up (spec FR-056: Escape during a drag puts the point back): what the drag of [target]'s points, or
     * of the bend handle of one of its stretches, has moved since it began is taken back, and the drag leaves no step
     * in the history, neither to undo nor to redo. The selection stays: the points are the ones that were selected,
     * back at their places. Nothing when no such drag has changed the curve, and refused where a move is: while a
     * count-in or a take runs, and for a setting the pass has written. The drag's own release still calls [settle].
     *
     * A run of steps of the point bar that still waits is no drag: a drag that has changed nothing since the run's
     * last step (a bend handle held where it stood, a move the selection no longer answers) takes nothing back, or
     * the steps would go in its place.
     */
    fun cancelDrag(target: AutomationTarget) {
        if (locked() || written(target)) return
        if (stepRun != null && session.state.value.historyStep == steppedAt) return
        session.cancelAutomationRun(target)
    }

    /**
     * The owner is going (its `onCleared`): a run of steps that still waits is closed now, since its wait ends with
     * the owner's scope and would close nothing, and the session, which outlives the owner, would count the next step
     * of the same points into this run. Nothing when no run waits: a drag in the air is not this controller's to end.
     */
    fun close() {
        if (stepRun != null) settle()
    }

    /**
     * The selected points as the point bar's commands may change them: null without a selection, while a count-in or a
     * take runs, and for a setting the pass that is being recorded has written. The store drops a selection whose
     * points the project no longer has, so the run it gives lies inside the curve.
     */
    private fun selection(project: Project): PointSelection? {
        if (locked()) return null
        return store.state(project).selection?.takeUnless { written(it.target) }
    }

    /**
     * The run of [curve], the curve of [target], from [first] placed where [points] want it and sent as one edit: what
     * a drag's move and a nudge share. The run keeps its shape: its first point is placed by `PointPlacement` between
     * the run's neighbours, the others follow at their distances, and every value is held inside [scale]'s range; a
     * value that is not a number keeps the point's own.
     */
    private fun place(project: Project, target: AutomationTarget, first: Int, points: List<AutomationPoint>, curve: AutomationCurve, scale: SettingScale) {
        val last = first + points.size - 1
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

    /**
     * A step or a nudge done: the undo step ends [STEP_RUN_MILLIS] after the last one, so a run of them, a held
     * button's repeats included, is one step of the history (spec FR-030). Each call starts the wait again. A wait
     * that ends after the history has changed again closes nothing: that edit did not join the run, which it ended by
     * being made, and it may be a drag still in the air, a fader's on another track, whose step its own release closes.
     */
    private fun stepSettled() {
        stepRun?.cancel()
        val latest = session.state.value.historyStep
        steppedAt = latest
        stepRun = scope.launch(CoroutineName("closeStepRun")) {
            delay(STEP_RUN_MILLIS)
            stepRun = null
            if (session.state.value.historyStep == latest) session.closeEditGroup()
        }
    }

    // --- The switch and "Clear automation" ---------------------------------------------------------------------------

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

    /**
     * "Clear automation" (spec FR-044): removes the curve of [target] at once, at the playhead's place, so that the
     * setting keeps the value it has there. Nothing without a curve; refused while a count-in or a take runs. The
     * session says "Automation cleared" to whichever screen is in front, and [noticeAction] is its "Undo".
     */
    fun clear(target: AutomationTarget) {
        if (locked() || project()?.automation(target) == null) return
        settle()
        session.edit(ClearAutomation(target, session.audiblePosition()))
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
     * stretch in view (spec FR-036 d). "Turn on" of a hand-over switches the named settings' automation on again as
     * one undo step, whatever was edited meanwhile (spec FR-041), also while a take runs, as the switch does. "Undo"
     * of a cleared curve takes the removal back while it is the latest step ([undoClear]). A full curve's notice has
     * none.
     */
    fun noticeAction(notice: AutomationNotice) {
        when (notice) {
            is AutomationNotice.Recorded -> notice.targets.firstOrNull()?.let { ask(ShowRequest(it, ShowRequest.Stretch(notice.from, notice.to))) }
            is AutomationNotice.HandedOver -> session.turnAutomationOn(notice)
            is AutomationNotice.Cleared -> undoClear(notice)
            is AutomationNotice.CurveFull -> Unit
        }
    }

    /**
     * The screen in front is showing [notice]: true only when it is still the one that waits, so that it is shown
     * once (another screen may have been handed it too).
     */
    fun noticeShown(notice: AutomationNotice): Boolean = session.automationNoticeShown(notice)

    /**
     * [notice] as this controller's screen is handed it: its words, its action and, for an offer that can pass, the
     * wait for that. "Undo" of a cleared curve is such an offer (spec FR-044): it is good while the removal is the
     * latest step of the project it was made in, and the removal is remembered with that project for [undoClear].
     * "Turn on" stays good whatever is edited meanwhile, for as long as there is something to turn on ([handedBack]).
     * "Show" stays good.
     */
    private fun message(notice: AutomationNotice): AutomationMessage {
        val passed = when (notice) {
            is AutomationNotice.Cleared -> passing(Offer(notice, project()?.id).also { offered = it })
            is AutomationNotice.HandedOver -> handedBack(notice, project()?.id)
            is AutomationNotice.Recorded, is AutomationNotice.CurveFull -> null
        }
        return AutomationMessage(notice, AutomationCopy.notice(notice, project()), AutomationCopy.action(notice), passed)
    }

    /** Returns when [offer] has passed: another step is the latest, an edit, an undo or a redo from any screen, or another project is open. */
    private fun passing(offer: Offer): suspend () -> Unit = { session.state.first { !stands(it, offer) } }

    /**
     * Returns when "Automation off" is no longer so and "Turn on" has nothing left to turn on: every setting [notice]
     * names follows its curve again or has lost it (an undo, the lane's switch, "Clear automation", from any screen),
     * or the project [id] is no longer the open one, where the settings it names are not this project's.
     */
    private fun handedBack(notice: AutomationNotice.HandedOver, id: ProjectId?): suspend () -> Unit = {
        session.state.first { state -> state.project?.id != id || notice.targets.none { state.project?.automation(it)?.on == false } }
    }

    /** The same count in the same project: no step since the removal of [offer]. Another project starts its count again. */
    private fun stands(state: SessionState, offer: Offer): Boolean = state.historyStep == offer.notice.step && state.project?.id == offer.project

    /**
     * "Undo" of a cleared curve (spec FR-044): one step back, which brings the curve and the stored value back, for as
     * long as the removal is the latest step of the project's history. Another step ends the offer, and the action
     * does nothing from then on, where it would have taken that other step back and left the curve removed. Nothing
     * for a removal this controller's screen was not handed, and nothing while a count-in or a take runs, when every
     * undo is refused (contracts/document-and-session.md §9).
     */
    private fun undoClear(notice: AutomationNotice.Cleared) {
        val offer = offered?.takeIf { it.notice == notice } ?: return
        if (locked()) return
        if (stands(session.state.value, offer)) session.undo()
    }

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

        /** How long after the last step of the point bar a run of them ends (spec FR-030; the racks' key steps wait as long). */
        const val STEP_RUN_MILLIS = 500L

        /** How near a grid line, in grid steps, a place counts as on it. */
        const val ON_A_LINE = 1e-6

        /** How far, in travel, a point may be from where the step back puts it and still have taken a whole step: the arithmetic's own error. */
        const val WHOLE_STEP_TRAVEL = 1e-4f
    }
}
