package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.GridSize
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Project
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.TrackId
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.session.AutomationProjects
import audio.tembra.ui.session.AutomationProjects.with
import audio.tembra.ui.session.DrumsTestSession
import audio.tembra.ui.timeline.TimelineMessage
import kotlin.math.abs
import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Automation's commands over the session and the store (feature 015, T046; contracts/automation-ui.md §11): the first
 * story's eight, on the fake engine. What a command changes is read from the project, the store and the engine's
 * calls: one edit is one `setAutomation` of that curve. The point bar's three (T078; §5, spec FR-024, FR-025) are read
 * the same way, and the half second that closes a run of steps on the test dispatcher's virtual time. The list's choice
 * (T089; §6, spec FR-012, FR-038, FR-062) is read from the store alone: it is no edit. "Clear automation" and the two
 * notices a hand leaves (T094; §11, spec FR-041, FR-044) are read from the project and from the messages the
 * controller hands its screen, whose actions are sent back to it as the screen sends them. What shapes the line (T103;
 * §4, §5, spec FR-025, FR-027, FR-028, FR-030) is read from the curve's points and their bends: a stretch's bend, the
 * double tap's removal, "Select all" and a selection moved, stepped and removed as one.
 *
 * The mix of [AutomationProjects.automated]: the drums are track 0, their volume runs from a quarter of the fader's
 * travel at beat 0 to three quarters at beat 8, their pan from the centre at beat 0 to the right at beat 4.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AutomationControllerTest {

    private val dispatcher = StandardTestDispatcher()
    private val volume = AutomationProjects.drumsVolume
    private val pan = AutomationProjects.drumsPan
    private val drums = AutomationProjects.drumsRack

    /** A second project of the library: the mix without a curve. */
    private val other = AutomationProjects.mix("other")
    private val store = AutomationViewStore()
    private val reported = mutableListOf<AutomationNotice>()
    private var grid = PointGrid()

    private class Bed(val t: DrumsTestSession, val controller: AutomationController, val store: AutomationViewStore) {
        fun project(): Project = checkNotNull(t.session.state.value.project)
        fun curve(target: AutomationTarget): AutomationCurve? = project().automation(target)
        fun places(target: AutomationTarget): List<Double> = curve(target)?.points.orEmpty().map { it.beats.value }

        /** The bend of each stretch of [target]'s curve, by the point it follows: null for a straight one, and for the last point. */
        fun bends(target: AutomationTarget): List<Bend?> = curve(target)?.points.orEmpty().map { it.bend }

        /** The run of [count] points of [target]'s curve from [first] as the controller selects it: on the curve as it is now. */
        fun selected(target: AutomationTarget, first: Int, count: Int = 1) = PointSelection(target, first, count, of = checkNotNull(curve(target)).points.size)

        /**
         * One move of a drag of the run of [target]'s curve from [first], as the lane makes it: in the open lane of the
         * setting's row, of the points it has selected. Only what is selected moves.
         */
        fun move(target: AutomationTarget, first: Int, points: List<AutomationPoint>) {
            if (target.owner !in store.state(project()).lanes) controller.openLane(target.owner)
            controller.select(target, first, points.size)
            controller.movePoints(target, first, points)
        }

        /** The automation calls the engine got from call number [from] on. */
        fun automationCalls(from: Int): List<String> = t.engine.calls.drop(from).filter { it.startsWith("setAutomation") }
    }

    /** [also] is a second project of the library, for the cases that open another one. */
    private fun test(project: Project = AutomationProjects.automated(), also: Project? = null, block: suspend TestScope.(Bed) -> Unit) = runTest(dispatcher) {
        val t = DrumsTestSession(dispatcher, *listOfNotNull(project, also).toTypedArray(), armed = store)
        try {
            t.open(this, project)
            // The controller's one job, the wait that closes a run of steps, ends with the test.
            block(Bed(t, AutomationController(t.session, store, backgroundScope, grid = { grid }, report = { reported += it }), store))
        } finally {
            t.close()
        }
    }

    // --- Lanes -------------------------------------------------------------------------------------------------------

    @Test
    fun aLaneOpensOnTheVolumeAndAgainOnTheSettingTheRowShowedLast() = test { bed ->
        bed.controller.openLane(drums)
        var view = store.state(bed.project())
        assertEquals(persistentListOf<RackTarget>(drums), view.lanes)
        assertEquals(volume, view.settingOf(drums))

        store.update { it.showing(drums, pan) }
        bed.controller.closeLane(drums)
        assertTrue(store.state(bed.project()).lanes.isEmpty())
        bed.controller.openLane(drums)
        view = store.state(bed.project())
        assertEquals(persistentListOf<RackTarget>(drums), view.lanes)
        assertEquals(pan, view.settingOf(drums))

        bed.controller.openLane(RackTarget.Master)
        assertEquals(AutomationTarget.MasterVolume, store.state(bed.project()).settingOf(RackTarget.Master))
    }

    @Test
    fun aLaneOfAnotherProjectIsNotCarriedOver() = test { bed ->
        store.state(AutomationProjects.mix("before"))
        store.update { it.opened(AutomationProjects.bassRack) }
        bed.controller.openLane(drums)
        assertEquals(persistentListOf<RackTarget>(drums), store.state(bed.project()).lanes)
    }

    @Test
    fun closingALaneEndsADragAsTheStepItIsAndDropsTheSelection() = test { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        bed.move(volume, 1, listOf(point(6.0, bed.valueOf(volume, 1))))
        bed.controller.closeLane(drums)
        assertNull(store.state(bed.project()).selection)
        // A drag in the lane once it is open again is a step of its own.
        bed.move(volume, 1, listOf(point(7.0, bed.valueOf(volume, 1))))
        bed.t.session.undo()
        assertEquals(listOf(0.0, 6.0), bed.places(volume))
    }

    // --- The list's choice (T089; contracts/automation-ui.md §6, §11; spec FR-012, FR-038, FR-062) -----------------------

    @Test
    fun aChosenSettingIsShownInTheRowsOpenLaneAndRememberedForTheRow() = test { bed ->
        bed.controller.openLane(drums)
        val before = bed.project()
        val from = bed.t.engine.calls.size

        bed.controller.chooseSetting(drums, pan)
        assertEquals(pan, store.state(bed.project()).settingOf(drums))
        assertEquals(persistentListOf<RackTarget>(drums), store.state(bed.project()).lanes, "in the lane that is open, which stays where it is")
        val lane = assertNotNull(AutomationUiMapper.lane(bed.project(), store.state(bed.project()), drums, Beats.Zero, locked = false))
        assertEquals(pan, lane.target)
        assertEquals("Pan", lane.title)
        assertEquals(bed.curve(pan), lane.curve)

        // A setting without a curve is chosen as any other: its lane draws the stored value.
        bed.controller.chooseSetting(drums, AutomationProjects.tone)
        assertEquals(AutomationProjects.tone, store.state(bed.project()).settingOf(drums))

        // Spec FR-062: closed and opened again, the lane is on the setting the row showed last.
        bed.controller.closeLane(drums)
        assertEquals(AutomationProjects.tone, store.state(bed.project()).settingOf(drums))
        bed.controller.openLane(drums)
        assertEquals(persistentListOf<RackTarget>(drums), store.state(bed.project()).lanes)
        assertEquals(AutomationProjects.tone, store.state(bed.project()).settingOf(drums))
        assertEquals(AutomationProjects.bassVolume, store.state(bed.project()).settingOf(AutomationProjects.bassRack), "each row remembers its own")

        assertSame(before, bed.project(), "choosing a setting is no edit")
        assertEquals(emptyList(), bed.t.engine.calls.drop(from), "and nothing of it reaches the engine")
    }

    /** A row whose lane is closed remembers the choice all the same: its lane opens on it. */
    @Test
    fun aSettingChosenForARowWhoseLaneIsClosedIsTheOneItsLaneOpensOn() = test { bed ->
        bed.controller.chooseSetting(drums, pan)
        assertTrue(store.state(bed.project()).lanes.isEmpty(), "the choice opens nothing")
        bed.controller.openLane(drums)
        assertEquals(pan, store.state(bed.project()).settingOf(drums))
    }

    /** Spec FR-038: choosing the setting a lane shows keeps working while a count-in or a take runs. */
    @Test
    fun aSettingIsChosenWhileATakeRuns() = test { bed ->
        bed.controller.openLane(drums)
        bed.startTake(this)

        bed.controller.chooseSetting(drums, pan)
        assertEquals(pan, store.state(bed.project()).settingOf(drums))
        bed.controller.chooseSetting(drums, AutomationProjects.drive)
        assertEquals(AutomationProjects.drive, store.state(bed.project()).settingOf(drums))
        assertEquals(persistentListOf<RackTarget>(drums), store.state(bed.project()).lanes)
    }

    @Test
    fun aSettingThatNamesNothingOrBelongsToAnotherRowIsNotChosen() = test { bed ->
        bed.controller.openLane(drums)
        bed.controller.chooseSetting(drums, pan)
        val shown = store.states.value

        // An effect the rack does not hold, and a choice of FR-003, which is no setting of its effect.
        bed.controller.chooseSetting(drums, AutomationTarget.EffectKnob(drums, EffectId("gone"), SettingKey("mix")))
        bed.controller.chooseSetting(drums, AutomationTarget.EffectKnob(drums, AutomationProjects.distortion, SettingKey("character")))
        // Another row's setting, the master's, and a row's own setting given to another row.
        bed.controller.chooseSetting(drums, AutomationProjects.bassVolume)
        bed.controller.chooseSetting(drums, AutomationProjects.delayTime)
        bed.controller.chooseSetting(drums, AutomationTarget.MasterVolume)
        bed.controller.chooseSetting(AutomationProjects.bassRack, pan)
        bed.controller.chooseSetting(RackTarget.Master, volume)
        // A row the project does not hold.
        val gone = TrackId("gone")
        bed.controller.chooseSetting(RackTarget.Track(gone), AutomationTarget.TrackVolume(gone))

        assertSame(shown, store.states.value, "nothing was written")
        val view = store.state(bed.project())
        assertEquals(pan, view.settingOf(drums))
        assertEquals(AutomationProjects.bassVolume, view.settingOf(AutomationProjects.bassRack))
        assertEquals(AutomationTarget.MasterVolume, view.settingOf(RackTarget.Master))
        assertTrue(RackTarget.Track(gone) !in view.shown)
    }

    @Test
    fun choosingAnotherSettingDropsTheSelectionOfTheOneShownBefore() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        store.update { it.copy(cursor = PointCursor(volume, 1)) }

        bed.controller.chooseSetting(drums, volume)
        assertEquals(bed.selected(volume, 1), store.state(bed.project()).selection, "the setting on show chosen again changes nothing")
        assertEquals(PointCursor(volume, 1), store.state(bed.project()).cursor)

        bed.controller.chooseSetting(drums, pan)
        assertNull(store.state(bed.project()).selection, "its points are no longer on show")
        assertNull(store.state(bed.project()).cursor)

        // Back on the volume nothing is selected again.
        bed.controller.chooseSetting(drums, volume)
        assertNull(store.state(bed.project()).selection)

        // A selection in another row's lane is not this row's choice to drop.
        bed.controller.openLane(AutomationProjects.bassRack)
        bed.controller.select(AutomationProjects.bassVolume, 0, 1)
        bed.controller.chooseSetting(drums, pan)
        assertEquals(bed.selected(AutomationProjects.bassVolume, 0), store.state(bed.project()).selection)
    }

    /** The points of a drag leave the lane with their setting: the drag ends as the step it is, as when the lane closes. */
    @Test
    fun choosingAnotherSettingEndsADragAsTheStepItIs() = test { bed ->
        bed.controller.openLane(drums)
        bed.move(volume, 1, listOf(point(6.0, bed.valueOf(volume, 1))))

        bed.controller.chooseSetting(drums, pan)
        bed.controller.chooseSetting(drums, volume)

        // A drag of the same point once its setting is on show again is a step of its own.
        bed.move(volume, 1, listOf(point(7.0, bed.valueOf(volume, 1))))
        bed.t.session.undo()
        assertEquals(listOf(0.0, 6.0), bed.places(volume))
    }

    // --- Adding a point ----------------------------------------------------------------------------------------------

    @Test
    fun aPointIsPlacedBySnapSentAsOneEditAndSelected() = test { bed ->
        bed.controller.openLane(drums)
        grid = PointGrid(snap = GridSize.Quarter, fourDp = Beats(0.05))
        val from = bed.t.mark()
        bed.controller.addPoint(volume, Beats(2.3))
        runCurrent()

        assertEquals(listOf(0.0, 2.0, 8.0), bed.places(volume))
        assertEquals(listOf("setAutomation(0,volume,0,0,n=3)"), bed.automationCalls(from), "one edit")
        assertEquals(bed.selected(volume, first = 1), store.state(bed.project()).selection)
        // The new point lies on the line: the curve sounds as it did.
        val scale = checkNotNull(bed.project().scale(volume))
        assertEquals(0.375f, scale.travelOf(checkNotNull(bed.curve(volume)).points[1].value), 1e-4f)

        // With Snap off a point stays where it is put.
        grid = PointGrid(snap = GridSize.Off, fourDp = Beats(0.05))
        bed.controller.addPoint(volume, Beats(5.3))
        assertEquals(listOf(0.0, 2.0, 5.3, 8.0), bed.places(volume))
        assertEquals(bed.selected(volume, first = 2), store.state(bed.project()).selection)
        assertTrue(reported.isEmpty())
    }

    @Test
    fun aSelectionIsMadeOnTheCurveAsItIsAndGoesWhenAPointComesOrGoesBehindIt() = test { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        assertEquals(PointSelection(volume, first = 1, of = 2), store.state(bed.project()).selection, "it says how many points its curve had")

        // A move keeps the number of points, and so does its undo: the same point is still the second.
        bed.move(volume, 1, listOf(point(7.0, bed.valueOf(volume, 1))))
        bed.controller.settle()
        assertEquals(listOf(0.0, 7.0), bed.places(volume))
        assertEquals(PointSelection(volume, first = 1, of = 2), store.state(bed.project()).selection)
        bed.t.session.undo()
        assertEquals(listOf(0.0, 8.0), bed.places(volume))
        assertEquals(PointSelection(volume, first = 1, of = 2), store.state(bed.project()).selection)

        // A point that is added is selected on the curve it made.
        bed.controller.addPoint(volume, Beats(3.0))
        assertEquals(listOf(0.0, 3.0, 8.0), bed.places(volume))
        assertEquals(PointSelection(volume, first = 1, of = 3), store.state(bed.project()).selection)

        // Its undo takes the point away: the second place names the old last point now, which nobody selected.
        bed.t.session.undo()
        assertEquals(listOf(0.0, 8.0), bed.places(volume))
        assertNull(store.state(bed.project()).selection)
        bed.t.session.redo()
        assertEquals(listOf(0.0, 3.0, 8.0), bed.places(volume))
        assertNull(store.state(bed.project()).selection, "and nothing is selected again by the redo")
    }

    @Test
    fun theFirstPointOfASettingMakesItsCurveAtTheValueItHas() = test { bed ->
        val keys = AutomationTarget.TrackVolume(AutomationProjects.keys)
        bed.controller.openLane(RackTarget.Track(AutomationProjects.keys))
        val from = bed.t.mark()
        bed.controller.addPoint(keys, Beats(3.0))
        runCurrent()
        val curve = assertNotNull(bed.curve(keys))
        assertTrue(curve.on)
        assertEquals(listOf(AutomationPoint(Beats(3.0), checkNotNull(AutomationProjects.automated().plain(keys)))), curve.points)
        assertEquals(listOf("setAutomation(2,volume,0,0,n=1)"), bed.automationCalls(from))
        assertEquals(bed.selected(keys, first = 0), store.state(bed.project()).selection)
    }

    @Test
    fun besideAPointTheNewOneIsTheLaterOfTheTwoAndAPlaceTwoShareTakesNone() = test { bed ->
        bed.controller.openLane(drums)
        bed.controller.addPoint(volume, Beats(8.0))
        assertEquals(listOf(0.0, 8.0, 8.0), bed.places(volume))
        assertEquals(bed.selected(volume, first = 2), store.state(bed.project()).selection)

        val from = bed.t.mark()
        val before = bed.project()
        bed.controller.addPoint(volume, Beats(8.0))
        runCurrent()
        assertSame(before, bed.project(), "nothing is sent that the editor would refuse")
        assertTrue(bed.automationCalls(from).isEmpty())
        assertEquals(bed.selected(volume, first = 2), store.state(bed.project()).selection)
    }

    @Test
    fun aCurveAtFourThousandPointsTakesNoneAndSaysSo() {
        val mix = AutomationProjects.mix("full")
        val value = checkNotNull(mix.plain(volume))
        val full = mix.withAutomation(volume, AutomationCurve(on = true, points = List(AutomationCurve.MAX_POINTS) { AutomationPoint(Beats(it.toDouble()), value) }.toPersistentList()))
        test(full) { bed ->
            val from = bed.t.mark()
            val before = bed.project()
            bed.controller.addPoint(volume, Beats(0.5))
            runCurrent()
            assertSame(before, bed.project())
            assertTrue(bed.automationCalls(from).isEmpty())
            assertEquals(listOf<AutomationNotice>(AutomationNotice.CurveFull(volume)), reported)
            assertEquals("A curve holds at most 4,000 points", AutomationCopy.notice(reported.single(), bed.project()))
            assertNull(store.state(bed.project()).selection)
        }
    }

    @Test
    fun aSettingThatNamesNothingTakesNoPoint() = test { bed ->
        val gone = AutomationTarget.EffectKnob(drums, EffectId("gone"), SettingKey("mix"))
        val before = bed.project()
        bed.controller.addPoint(gone, Beats(1.0))
        bed.controller.movePoints(gone, 0, listOf(point(1.0, 0f)))
        bed.controller.setOn(gone, false)
        assertSame(before, bed.project())
        assertTrue(reported.isEmpty())
    }

    // --- The selection -----------------------------------------------------------------------------------------------

    @Test
    fun aRunOfPointsIsSelectedAndClearedAndOneTheCurveDoesNotHaveSelectsNothing() = test { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 0, 2)
        assertEquals(bed.selected(volume, 0, 2), store.state(bed.project()).selection)

        bed.controller.select(volume, 1, 2)
        bed.controller.select(volume, -1, 1)
        bed.controller.select(volume, 0, 0)
        bed.controller.select(AutomationTarget.TrackPan(AutomationProjects.keys), 0, 1)
        assertEquals(bed.selected(volume, 0, 2), store.state(bed.project()).selection)

        bed.controller.clearSelection()
        assertNull(store.state(bed.project()).selection)
    }

    // --- Moving ------------------------------------------------------------------------------------------------------

    @Test
    fun aMoveIsPlacedBetweenItsNeighboursAndSentAsOneEditFollowedByOneCurve() = test(threePoints()) { bed ->
        val scale = checkNotNull(bed.project().scale(volume))
        val touched = checkNotNull(bed.curve(volume)).points[1]
        grid = PointGrid(snap = GridSize.Quarter, fourDp = Beats(0.05))

        var from = bed.t.mark()
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(5.4), value = scale.valueAt(0.6f))))
        runCurrent()
        assertEquals(listOf(0.0, 5.0, 8.0), bed.places(volume), "on the grid")
        assertEquals(scale.valueAt(0.6f), bed.valueOf(volume, 1))
        assertEquals(listOf("setAutomation(0,volume,0,0,n=3)"), bed.automationCalls(from))

        // Every move is made from the curve as it was at the touch: past the neighbour it stops at the neighbour's place.
        from = bed.t.mark()
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(9.5))))
        runCurrent()
        assertEquals(listOf(0.0, 8.0, 8.0), bed.places(volume))
        assertEquals(listOf("setAutomation(0,volume,0,0,n=3)"), bed.automationCalls(from))

        bed.move(volume, 1, listOf(touched.copy(beats = Beats(-3.0))))
        assertEquals(listOf(0.0, 0.0, 8.0), bed.places(volume))

        // A value beyond the setting's range is held at its end.
        bed.move(volume, 1, listOf(touched.copy(value = scale.range.endInclusive + 40f)))
        assertEquals(scale.range.endInclusive, bed.valueOf(volume, 1))
        bed.move(volume, 1, listOf(touched.copy(value = scale.range.start - 40f)))
        assertEquals(scale.range.start, bed.valueOf(volume, 1))
        bed.controller.settle()
    }

    @Test
    fun withSnapOffAPointStaysWhereItIsPutAndAGapShortOfAPlaceTwoShare() = test(threePoints().with(volume, 0.0 to 0.25f, 4.0 to 0.5f, 8.0 to 0.75f, 8.0 to 0.25f, 12.0 to 0.25f)) { bed ->
        grid = PointGrid(snap = GridSize.Off, fourDp = Beats(0.125))
        val touched = checkNotNull(bed.curve(volume)).points[1]
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(5.37))))
        assertEquals(5.37, bed.places(volume)[1])
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(9.0))))
        assertEquals(7.875, bed.places(volume)[1], "beat 8 already holds two points")
    }

    @Test
    fun withSnapOnAMovedPointStaysOneGridStepShortOfAPlaceTwoShare() = test(threePoints().with(volume, 0.0 to 0.25f, 4.0 to 0.5f, 8.0 to 0.75f, 8.0 to 0.25f, 12.0 to 0.25f)) { bed ->
        grid = PointGrid(snap = GridSize.Quarter, fourDp = Beats(0.05))
        val touched = checkNotNull(bed.curve(volume)).points[1]
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(9.0))))
        assertEquals(7.0, bed.places(volume)[1], "beat 8 already holds two points: the gap is the grid's step, not the 4 dp of Snap off")
    }

    /**
     * The lane names the points of a drag by their places at the touch. When one of them is removed under the drag
     * (Delete in the point bar under another finger), the next move must not move the point that has its place now.
     */
    @Test
    fun aDragWhosePointWasRemovedUnderItMovesNothingMore() = test(threePoints().with(volume, 0.0 to 0.25f, 2.0 to 0.5f, 4.0 to 0.75f, 8.0 to 0.25f)) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        val touched = checkNotNull(bed.curve(volume)).points[1]
        bed.controller.movePoints(volume, 1, listOf(touched.copy(beats = Beats(2.5))))
        assertEquals(listOf(0.0, 2.5, 4.0, 8.0), bed.places(volume))

        bed.controller.deleteSelection()
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume))
        val after = bed.project()
        val from = bed.t.mark()

        // The finger is still down and trembles.
        bed.controller.movePoints(volume, 1, listOf(touched.copy(beats = Beats(3.0))))
        bed.controller.settle()
        runCurrent()
        assertSame(after, bed.project(), "the point that has the removed one's place now was moved")
        assertTrue(bed.automationCalls(from).isEmpty())
    }

    @Test
    fun aMoveOfARunThatIsNotTheSelectionIsNotSent() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        val points = checkNotNull(bed.curve(volume)).points
        val before = bed.project()

        // Nothing is selected.
        bed.controller.movePoints(volume, 1, listOf(points[1].copy(beats = Beats(5.0))))
        assertSame(before, bed.project())

        // Another point is, and a run of another length.
        bed.controller.select(volume, 2, 1)
        bed.controller.movePoints(volume, 1, listOf(points[1].copy(beats = Beats(5.0))))
        bed.controller.select(volume, 1, 2)
        bed.controller.movePoints(volume, 1, listOf(points[1].copy(beats = Beats(5.0))))
        assertSame(before, bed.project())

        // The selected run moves.
        bed.controller.movePoints(volume, 1, listOf(points[1].copy(beats = Beats(5.0)), points[2].copy(beats = Beats(9.0))))
        assertEquals(listOf(0.0, 5.0, 9.0), bed.places(volume))
    }

    @Test
    fun nothingIsSelectedWhileATakeRuns() = test { bed ->
        bed.controller.openLane(drums)
        bed.startTake(this)
        bed.controller.select(volume, 1, 1)
        assertNull(store.state(bed.project()).selection)
    }

    @Test
    fun aRunMovesAsOneAndKeepsItsShape() = test(threePoints().with(volume, 0.0 to 0.25f, 2.0 to 0.5f, 3.0 to 0.75f, 8.0 to 0.25f)) { bed ->
        val points = checkNotNull(bed.curve(volume)).points
        val run = listOf(points[1].copy(beats = Beats(9.0)), points[2].copy(beats = Beats(10.0)))
        val from = bed.t.mark()
        bed.move(volume, 1, run)
        runCurrent()
        assertEquals(listOf(0.0, 7.0, 8.0, 8.0), bed.places(volume), "the run stops where its last point meets the neighbour")
        assertEquals(1, bed.automationCalls(from).size)
    }

    @Test
    fun aMoveTheCurveHasNoPointsForIsNotSent() = test { bed ->
        val before = bed.project()
        // The command itself, whatever is selected: a run the curve has no points for, and a setting with no curve.
        bed.controller.movePoints(volume, 1, listOf(point(1.0, 0f), point(2.0, 0f)))
        bed.controller.movePoints(volume, -1, listOf(point(1.0, 0f)))
        bed.controller.movePoints(volume, 0, emptyList())
        bed.controller.movePoints(AutomationTarget.TrackPan(AutomationProjects.keys), 0, listOf(point(1.0, 0f)))
        assertSame(before, bed.project())
    }

    @Test
    fun aWholeDragIsOneUndoStep() = test(threePoints()) { bed ->
        val touched = checkNotNull(bed.curve(volume)).points[1]
        for (beats in listOf(4.5, 5.0, 5.5, 6.0)) bed.move(volume, 1, listOf(touched.copy(beats = Beats(beats))))
        bed.controller.settle()

        // The next drag is a step of its own.
        val again = checkNotNull(bed.curve(volume)).points[1]
        for (beats in listOf(6.5, 7.0)) bed.move(volume, 1, listOf(again.copy(beats = Beats(beats))))
        bed.controller.settle()
        assertEquals(listOf(0.0, 7.0, 8.0), bed.places(volume))

        bed.t.session.undo()
        assertEquals(listOf(0.0, 6.0, 8.0), bed.places(volume))
        bed.t.session.undo()
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume))
    }

    // --- A drag given up (contracts/automation-ui.md §4, the pointer column; spec FR-056) -----------------------------------

    /**
     * Spec FR-056: a drag that is given up puts its points back where the drag found them, which the engine is told,
     * and leaves no step in the history: nothing of it can be done again, and an undo after it takes the step before
     * it. The points stay selected.
     */
    @Test
    fun aDragThatIsGivenUpPutsThePointsBackAndLeavesNoStep() = test(threePoints()) { bed ->
        // A drag that is released first: the step before the one that is given up.
        val touched = checkNotNull(bed.curve(volume)).points[1]
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(5.0))))
        bed.controller.settle()
        val found = checkNotNull(bed.curve(volume))

        for (beats in listOf(5.5, 6.0, 6.5)) bed.move(volume, 1, listOf(found.points[1].copy(beats = Beats(beats))))
        assertEquals(listOf(0.0, 6.5, 8.0), bed.places(volume))
        val from = bed.t.mark()
        bed.controller.cancelDrag(volume)
        assertEquals(found, bed.curve(volume), "the curve is as the drag found it")
        assertTrue(bed.automationCalls(from).isNotEmpty(), "the engine is not told that the points are back")
        assertEquals(bed.selected(volume, first = 1), store.state(bed.project()).selection, "the point stays selected")
        assertFalse(bed.t.session.state.value.canRedo, "a drag that was given up can be done again")
        // The pointer's release closes a step that is no longer there.
        bed.controller.settle()
        assertEquals(found, bed.curve(volume))

        bed.t.session.undo()
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume), "an undo takes the step before the drag")
    }

    /** Spec FR-056: a bend handle's drag that is given up leaves the stretch with the bend the drag found, and no step. */
    @Test
    fun aBendHandlesDragThatIsGivenUpLeavesTheBendItFound() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.setBend(volume, 0, BOWED)
        bed.controller.settle()

        for (y in listOf(0.7f, 0.4f)) bed.controller.setBend(volume, 0, Bend(0.5f, y))
        assertEquals(listOf(Bend(0.5f, 0.4f), null, null), bed.bends(volume))
        bed.controller.cancelDrag(volume)
        assertEquals(listOf(BOWED, null, null), bed.bends(volume), "the stretch has the bend the drag found")
        assertFalse(bed.t.session.state.value.canRedo, "a bend handle's drag that was given up can be done again")
        bed.controller.settle()

        bed.t.session.undo()
        assertEquals(listOf<Bend?>(null, null, null), bed.bends(volume), "an undo takes the drag before it")
    }

    /**
     * A drag is given up only while it is in the air: before it has moved anything, for another setting, after its
     * release and after another edit there is nothing to take back, and the project stays as it is.
     */
    @Test
    fun nothingIsTakenBackWhenNoDragOfTheSettingIsInTheAir() = test(threePoints()) { bed ->
        val touched = checkNotNull(bed.curve(volume)).points[1]
        var before = bed.project()
        bed.controller.cancelDrag(volume)
        assertSame(before, bed.project(), "nothing has been moved yet")

        // A drag of the volume's point is in the air: the pan has none.
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(5.0))))
        before = bed.project()
        bed.controller.cancelDrag(pan)
        assertSame(before, bed.project(), "the drag in the air is another setting's")

        bed.controller.settle()
        bed.controller.cancelDrag(volume)
        assertSame(before, bed.project(), "the drag was released")

        // A point added since the drag's last move: the last edit is not the drag's.
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(6.0))))
        bed.controller.addPoint(volume, Beats(2.0))
        before = bed.project()
        bed.controller.cancelDrag(volume)
        assertSame(before, bed.project(), "another edit was made since the drag's last move")
        assertEquals(listOf(0.0, 2.0, 6.0, 8.0), bed.places(volume))
    }

    /**
     * A run of steps of the point bar that still waits is no drag: a drag that begins within the run's half second and
     * is given up before it has changed anything leaves the steps where they are.
     */
    @Test
    fun aRunOfStepsThatStillWaitsIsNotTakenBackAsADrag() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        val start = bed.valueOf(volume, 1)
        bed.controller.step(1)
        bed.controller.step(1)
        val stepped = bed.project()

        bed.controller.cancelDrag(volume)
        assertSame(stepped, bed.project(), "the steps went with a drag that had changed nothing")
        assertEquals(start + 2 * HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE)

        // A bend handle's drag within the run's half second is taken back alone.
        bed.controller.setBend(volume, 0, BOWED)
        bed.controller.cancelDrag(volume)
        assertEquals(listOf<Bend?>(null, null, null), bed.bends(volume), "the bend handle's drag is taken back")
        assertEquals(start + 2 * HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE, "the steps before the drag stay")
        bed.controller.settle()
    }

    /** Contracts/document-and-session.md §9: while a count-in or a take runs no drag is given up, as no point is moved. */
    @Test
    fun whileATakeRunsNoDragIsGivenUp() = test(threePoints()) { bed ->
        val touched = checkNotNull(bed.curve(volume)).points[1]
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(5.0))))
        bed.startTake(this)

        val before = bed.project()
        bed.controller.cancelDrag(volume)
        assertSame(before, bed.project(), "a drag was given up during a take")
        assertEquals(listOf(0.0, 5.0, 8.0), bed.places(volume))
    }

    // --- The point bar: steps, nudges and Delete (T078; contracts/automation-ui.md §5, spec FR-024, FR-025) ----------------

    @Test
    fun aStepMovesTheSelectedPointsValueByTheScalesStepAsOneEdit() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        val start = bed.valueOf(volume, 1)

        val from = bed.t.mark()
        bed.controller.step(1)
        runCurrent()
        assertEquals(start + HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE, "a volume steps by 0.5 dB")
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume), "the point keeps its place")
        assertEquals(listOf("setAutomation(0,volume,0,0,n=3)"), bed.automationCalls(from), "one edit")
        assertEquals(bed.selected(volume, first = 1), store.state(bed.project()).selection, "and it stays selected")

        bed.controller.step(-1)
        bed.controller.step(-1)
        assertEquals(start - HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE)
        bed.controller.settle()
    }

    /** A step changes the value alone: a point that lies off the grid, as a recorded one does, is not placed again with Snap on. */
    @Test
    fun aStepKeepsThePlaceOfAPointThatLiesOffTheGrid() = test(threePoints().with(volume, 0.0 to 0.25f, 4.3 to 0.5f, 8.0 to 0.75f)) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        grid = PointGrid(snap = GridSize.Quarter, fourDp = Beats(0.05))
        val start = bed.valueOf(volume, 1)

        bed.controller.step(1)
        assertEquals(start + HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE)
        assertEquals(listOf(0.0, 4.3, 8.0), bed.places(volume), "the place is the point's own, between two grid lines")
        bed.controller.settle()
    }

    @Test
    fun aStepIsTheSettingsOwnAndAValueIsHeldInsideItsRange() = test(AutomationProjects.automated().with(volume, 0.0 to 0.25f, 8.0 to 0.99f)) { bed ->
        // The drums' pan ends at beat 4 on the right, the highest value a pan has.
        bed.controller.openLane(drums)
        store.update { it.showing(drums, pan) }
        bed.controller.select(pan, 1, 1)
        val right = checkNotNull(bed.project().scale(pan)).range.endInclusive
        assertEquals(right, bed.valueOf(pan, 1))

        val before = bed.project()
        bed.controller.step(1)
        assertSame(before, bed.project(), "a point at the end of the range stays there")
        bed.controller.step(-1)
        assertEquals(right - 1f, bed.valueOf(pan, 1), VALUE, "a pan steps by one")
        bed.controller.settle()

        // A volume less than a step under the top of its range goes to the top and no further.
        store.update { it.showing(drums, volume) }
        bed.controller.select(volume, 1, 1)
        val top = checkNotNull(bed.project().scale(volume)).range.endInclusive
        assertTrue(bed.valueOf(volume, 1) > top - HALF_A_DECIBEL && bed.valueOf(volume, 1) < top, "the fixture: ${bed.valueOf(volume, 1)} dB")
        bed.controller.step(1)
        assertEquals(top, bed.valueOf(volume, 1))
        bed.controller.settle()
    }

    /** Spec FR-028: selected points move together and stop together, so that the shape between them is kept. */
    @Test
    fun severalSelectedPointsStepTogetherAndStayWhereOneOfThemIsAtTheEndOfTheRange() = test(threePoints().with(volume, 0.0 to 0.25f, 2.0 to 0.5f, 3.0 to 1f, 8.0 to 0.25f)) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 2)
        val lower = bed.valueOf(volume, 1)
        val top = bed.valueOf(volume, 2)
        assertEquals(checkNotNull(bed.project().scale(volume)).range.endInclusive, top)

        val from = bed.t.mark()
        bed.controller.step(-1)
        runCurrent()
        assertEquals(lower - HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE)
        assertEquals(top - HALF_A_DECIBEL, bed.valueOf(volume, 2), VALUE)
        assertEquals(1, bed.automationCalls(from).size, "the selection is one edit")
        assertEquals(bed.selected(volume, 1, 2), store.state(bed.project()).selection)

        bed.controller.step(1)
        assertEquals(lower, bed.valueOf(volume, 1), VALUE)
        assertEquals(top, bed.valueOf(volume, 2), VALUE)

        // The higher point is at the top again: the lower one does not go on alone.
        val before = bed.project()
        bed.controller.step(1)
        assertSame(before, bed.project())
        bed.controller.settle()
    }

    @Test
    fun aNudgeMovesTheSelectedPointOneGridStepAndASixteenthNoteWithSnapOff() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        val value = bed.valueOf(volume, 1)
        grid = PointGrid(snap = GridSize.Quarter, fourDp = Beats(0.05))

        val from = bed.t.mark()
        bed.controller.nudge(1)
        runCurrent()
        assertEquals(listOf(0.0, 5.0, 8.0), bed.places(volume), "one grid step later")
        assertEquals(listOf("setAutomation(0,volume,0,0,n=3)"), bed.automationCalls(from), "one edit")
        assertEquals(value, bed.valueOf(volume, 1), "the value is kept")

        bed.controller.nudge(-1)
        bed.controller.nudge(-1)
        assertEquals(listOf(0.0, 3.0, 8.0), bed.places(volume))

        grid = PointGrid(snap = GridSize.Bar, fourDp = Beats(0.05))
        bed.controller.nudge(1)
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume), "the next bar line from beat 3")
        bed.controller.nudge(1)
        assertEquals(listOf(0.0, 8.0, 8.0), bed.places(volume), "a bar later, beside the point that is there")
        bed.controller.nudge(-1)
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume))

        // With Snap off a step is a sixteenth note, a quarter of a beat in 4/4, from wherever the point lies.
        grid = PointGrid(snap = GridSize.Off, fourDp = Beats(0.05))
        bed.move(volume, 1, listOf(point(4.1, value)))
        bed.controller.settle()
        bed.controller.nudge(1)
        assertEquals(4.35, bed.places(volume)[1], PLACE)
        bed.controller.nudge(-1)
        bed.controller.nudge(-1)
        assertEquals(3.85, bed.places(volume)[1], PLACE)
        assertEquals(bed.selected(volume, first = 1), store.state(bed.project()).selection)
        bed.controller.settle()
    }

    /** Spec FR-028: all or nothing means a whole step for each. A point less than a step from the end would be cut short and the shape would change. */
    @Test
    fun severalSelectedPointsStayWhereOneOfThemIsLessThanAStepFromTheEndOfTheRange() = test(
        AutomationProjects.automated().withAutomation(
            volume,
            AutomationCurve(on = true, points = persistentListOf(point(0.0, -20f), point(2.0, -10f), point(3.0, 5.8f), point(8.0, -20f))),
        ),
    ) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 2)
        val before = bed.project()
        bed.controller.step(1)
        assertSame(before, bed.project(), "the point at +5.8 dB has 0.2 dB of room: neither goes up")

        bed.controller.step(-1)
        assertEquals(-10.5f, bed.valueOf(volume, 1), VALUE)
        assertEquals(5.3f, bed.valueOf(volume, 2), VALUE)

        // One point alone reaches the end of the range.
        bed.controller.settle()
        bed.controller.select(volume, 2, 1)
        bed.controller.step(1)
        bed.controller.step(1)
        assertEquals(checkNotNull(bed.project().scale(volume)).range.endInclusive, bed.valueOf(volume, 2), VALUE)
    }

    /** Spec FR-024: with Snap on a stepper reaches the next grid line in its direction, also from a place between two, where a recorded point lies. */
    @Test
    fun withSnapOnANudgeFromBetweenTwoLinesGoesToTheNextLineAndPassesNone() = test(threePoints().with(volume, 0.0 to 0.25f, 4.3 to 0.5f, 8.0 to 0.75f)) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        grid = PointGrid(snap = GridSize.Quarter, fourDp = Beats(0.05))

        bed.controller.nudge(-1)
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume), "beat 4 is the line before 4.3")
        bed.controller.nudge(-1)
        assertEquals(listOf(0.0, 3.0, 8.0), bed.places(volume), "and from a line it is one step")
        bed.controller.settle()
        bed.t.session.undo()
        assertEquals(listOf(0.0, 4.3, 8.0), bed.places(volume))

        bed.controller.nudge(1)
        assertEquals(listOf(0.0, 5.0, 8.0), bed.places(volume), "beat 5 is the line after 4.3")
        bed.controller.nudge(1)
        assertEquals(listOf(0.0, 6.0, 8.0), bed.places(volume))
    }

    /** A nudge that moved nothing is no edit, so it starts no wait: the wait's end would close a step that is not the run's. */
    @Test
    fun aNudgeThatMovesNothingDoesNotCutADragElsewhereInTwo() = test(threePoints()) { bed ->
        val keys = AutomationProjects.keys
        val gain = bed.project().tracks.first { it.id == keys }.gainDb
        bed.controller.openLane(drums)
        bed.controller.select(volume, 0, 1)

        // A fader on another track under another finger: its drag is in the air.
        assertNull(bed.t.session.edit(SetGain(keys, GainDb(-3f))))
        val from = bed.t.mark()
        bed.controller.nudge(-1)
        runCurrent()
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume), "the first point lies at the project's start")
        assertTrue(bed.automationCalls(from).isEmpty())

        advanceTimeBy(STEP_RUN_MS + 1)
        runCurrent()
        assertNull(bed.t.session.edit(SetGain(keys, GainDb(-6f))))
        bed.t.session.closeEditGroup()
        bed.t.session.undo()
        assertEquals(gain, bed.project().tracks.first { it.id == keys }.gainDb, "the fader's drag was cut in two")
    }

    /** Spec FR-026: a point stops at its neighbour's place, where the two form a sudden change, and never passes it. */
    @Test
    fun aNudgeStopsAtANeighbourAndNeverPassesIt() = test(threePoints().with(volume, 0.0 to 0.25f, 4.0 to 0.5f, 4.6 to 0.75f, 8.0 to 0.25f)) { bed ->
        bed.controller.openLane(drums)
        grid = PointGrid(snap = GridSize.Quarter, fourDp = Beats(0.05))

        bed.controller.select(volume, 1, 1)
        bed.controller.nudge(1)
        assertEquals(listOf(0.0, 4.6, 4.6, 8.0), bed.places(volume), "the neighbour is nearer than the grid line beyond it")
        val stopped = bed.project()
        bed.controller.nudge(1)
        assertSame(stopped, bed.project(), "and the point does not pass it")
        bed.controller.settle()

        // Back again with Snap off, a sixteenth note at a time, until the curve's first point stops it.
        grid = PointGrid(snap = GridSize.Off, fourDp = Beats(0.05))
        bed.controller.nudge(-1)
        assertEquals(4.35, bed.places(volume)[1], PLACE)
        repeat(20) { bed.controller.nudge(-1) }
        assertEquals(listOf(0.0, 0.0, 4.6, 8.0), bed.places(volume))
        bed.controller.settle()
    }

    /** Spec FR-026: no more than two points share a place, so a third stops one grid step short of it. */
    @Test
    fun aNudgeStopsOneGridStepShortOfAPlaceTwoPointsShare() = test(threePoints().with(volume, 0.0 to 0.25f, 4.0 to 0.5f, 4.0 to 0.75f, 8.0 to 0.25f)) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 3, 1)
        grid = PointGrid(snap = GridSize.Quarter, fourDp = Beats(0.05))
        repeat(6) { bed.controller.nudge(-1) }
        assertEquals(listOf(0.0, 4.0, 4.0, 5.0), bed.places(volume))
        bed.controller.settle()
    }

    /** Spec FR-028: a selection is a run that moves as one; it stops as a whole where its first or last point meets a neighbour. */
    @Test
    fun severalSelectedPointsAreNudgedAsOneAndKeepTheirShape() = test(threePoints().with(volume, 0.0 to 0.25f, 2.0 to 0.5f, 3.0 to 0.75f, 8.0 to 0.25f)) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 2)
        val values = listOf(bed.valueOf(volume, 1), bed.valueOf(volume, 2))
        grid = PointGrid(snap = GridSize.Quarter, fourDp = Beats(0.05))

        val from = bed.t.mark()
        bed.controller.nudge(1)
        runCurrent()
        assertEquals(listOf(0.0, 3.0, 4.0, 8.0), bed.places(volume))
        assertEquals(1, bed.automationCalls(from).size, "the selection is one edit")

        repeat(8) { bed.controller.nudge(1) }
        assertEquals(listOf(0.0, 7.0, 8.0, 8.0), bed.places(volume), "the run stops where its last point meets the neighbour")
        repeat(8) { bed.controller.nudge(-1) }
        assertEquals(listOf(0.0, 0.0, 1.0, 8.0), bed.places(volume), "and where its first point does")
        assertEquals(values, listOf(bed.valueOf(volume, 1), bed.valueOf(volume, 2)), "no value has changed")
        assertEquals(bed.selected(volume, 1, 2), store.state(bed.project()).selection)
        bed.controller.settle()
    }

    /** Spec FR-030: one run of the point bar's steps on one selection is one step of the history. */
    @Test
    fun aRunOfStepsIsOneUndoStepClosedHalfASecondAfterTheLast() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        val start = bed.valueOf(volume, 1)
        grid = PointGrid(snap = GridSize.Quarter, fourDp = Beats(0.05))

        // Three steps, each just under half a second after the one before: one run.
        bed.controller.step(1)
        advanceTimeBy(STEP_RUN_MS - 1)
        runCurrent()
        bed.controller.nudge(1)
        advanceTimeBy(STEP_RUN_MS - 1)
        runCurrent()
        bed.controller.step(1)
        advanceTimeBy(STEP_RUN_MS - 1)
        runCurrent()
        assertEquals(listOf(0.0, 5.0, 8.0), bed.places(volume))
        assertEquals(start + 2 * HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE)

        // Half a second of rest ends the run: the next step is a step of its own.
        advanceTimeBy(1)
        runCurrent()
        bed.controller.step(1)
        assertEquals(start + 3 * HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE)

        bed.t.session.undo()
        assertEquals(start + 2 * HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE, "the last step alone")
        assertEquals(listOf(0.0, 5.0, 8.0), bed.places(volume))
        bed.t.session.undo()
        assertEquals(start, bed.valueOf(volume, 1), VALUE, "the run of three left together")
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume))
    }

    @Test
    fun settleClosesARunAtOnceAndItsWaitEndsNothingAfterwards() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        val start = bed.valueOf(volume, 1)
        bed.controller.step(1)
        bed.controller.step(1)
        advanceTimeBy(300)
        runCurrent()
        bed.controller.settle()

        // A drag that begins before the run's half second would have passed: the wait is gone and does not cut it in two.
        val touched = checkNotNull(bed.curve(volume)).points[1]
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(5.0))))
        advanceTimeBy(300)
        runCurrent()
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(6.0))))
        bed.controller.settle()
        assertEquals(listOf(0.0, 6.0, 8.0), bed.places(volume))

        bed.t.session.undo()
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume), "the whole drag")
        assertEquals(start + 2 * HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE)
        bed.t.session.undo()
        assertEquals(start, bed.valueOf(volume, 1), VALUE, "the two steps, which settle closed")
    }

    @Test
    fun aRunThatStillWaitsWhenItsOwnerGoesIsClosedThere() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        val start = bed.valueOf(volume, 1)
        bed.controller.step(1)
        advanceTimeBy(100)
        // The screen goes while the run waits: the wait ends with its scope and would have closed nothing.
        bed.controller.close()

        // The same point stepped again from the screen that comes next is a step of its own.
        val next = AutomationController(bed.t.session, store, backgroundScope, grid = { grid })
        next.step(1)
        next.settle()
        assertEquals(start + 2 * HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE)
        bed.t.session.undo()
        assertEquals(start + HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE, "the second step alone")

        // With no run waiting it closes nothing: a drag in the air stays one step.
        val touched = checkNotNull(bed.curve(volume)).points[1]
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(5.0))))
        bed.controller.close()
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(6.0))))
        bed.controller.settle()
        bed.t.session.undo()
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume), "the whole drag")
    }

    /** A run of steps and a drag are a step each (spec FR-030), also when the drag begins while the run still waits. */
    @Test
    fun aDragThatBeginsDuringARunOfStepsIsAStepOfItsOwn() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        val start = bed.valueOf(volume, 1)
        bed.controller.step(1)
        advanceTimeBy(100)
        runCurrent()

        val touched = checkNotNull(bed.curve(volume)).points[1]
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(5.0))))
        advanceTimeBy(STEP_RUN_MS)
        runCurrent()
        bed.move(volume, 1, listOf(touched.copy(beats = Beats(6.0))))
        bed.controller.settle()

        bed.t.session.undo()
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume), "the drag, whole")
        assertEquals(start + HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE, "the step before it stands")
        bed.t.session.undo()
        assertEquals(start, bed.valueOf(volume, 1), VALUE)
    }

    /**
     * Another edit ends a run by being made, since it does not join it. The run's wait then closes nothing: the edit
     * may be a drag still in the air, a fader's on another track, and its step is closed by its own release.
     */
    @Test
    fun theWaitOfARunThatAnotherEditEndedDoesNotCutThatEditsDragInTwo() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        val start = bed.valueOf(volume, 1)
        val keysGain = bed.project().tracks[2].gainDb
        bed.controller.step(1)
        advanceTimeBy(100)
        runCurrent()

        // The keys' fader, taken inside the run's half second and held for longer than it.
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.keys, GainDb(-3f))))
        advanceTimeBy(STEP_RUN_MS)
        runCurrent()
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.keys, GainDb(-6f))))
        bed.t.session.closeEditGroup()

        bed.t.session.undo()
        assertEquals(keysGain, bed.project().tracks[2].gainDb, "the fader's drag, whole")
        assertEquals(start + HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE, "the step before it stands")
        bed.t.session.undo()
        assertEquals(start, bed.valueOf(volume, 1), VALUE)
    }

    @Test
    fun deleteRemovesTheSelectedPointsAsOneEditAndClearsTheSelection() = test(threePoints().with(volume, 0.0 to 0.25f, 2.0 to 0.5f, 3.0 to 0.75f, 6.0 to 0.5f, 8.0 to 0.25f)) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 3, 1)
        var from = bed.t.mark()
        bed.controller.deleteSelection()
        runCurrent()
        assertEquals(listOf(0.0, 2.0, 3.0, 8.0), bed.places(volume))
        assertEquals(1, bed.automationCalls(from).size, "one edit")
        assertNull(store.state(bed.project()).selection, "the points that were selected are gone")

        // A run of several leaves as one step, and one undo brings it back.
        bed.controller.select(volume, 1, 2)
        from = bed.t.mark()
        bed.controller.deleteSelection()
        runCurrent()
        assertEquals(listOf(0.0, 8.0), bed.places(volume))
        assertEquals(1, bed.automationCalls(from).size)
        assertNull(store.state(bed.project()).selection)
        bed.t.session.undo()
        assertEquals(listOf(0.0, 2.0, 3.0, 8.0), bed.places(volume))
    }

    /** Spec FR-025: removing a curve's last point removes the curve, and the setting keeps the value it had at the playhead. */
    @Test
    fun removingTheLastPointsLeavesTheSettingAtTheCurvesValueAtThePlayheadWithoutACurve() = test { bed ->
        bed.controller.openLane(drums)
        store.update { it.showing(drums, pan) }
        bed.t.session.seek(Beats(1.0))
        runCurrent()
        bed.controller.select(pan, 0, 2)
        val stored = bed.project().tracks[0].pan

        bed.controller.deleteSelection()
        runCurrent()

        assertNull(bed.curve(pan))
        assertEquals(Pan(25), bed.project().tracks[0].pan, "a quarter of the way from the centre at beat 0 to the right at beat 4")
        assertEquals(AutomationMark.None, AutomationUiMapper.mark(bed.project(), pan), "its controls lose their mark")
        assertNull(store.state(bed.project()).selection)

        bed.t.session.undo()
        assertEquals(listOf(0.0, 4.0), bed.places(pan), "one step: the curve is back")
        assertEquals(stored, bed.project().tracks[0].pan, "and the pan is the stored one again")
    }

    @Test
    fun whileTheProjectPlaysDeleteUsesThePlaceThatIsHeard() = test { bed ->
        bed.controller.openLane(drums)
        store.update { it.showing(drums, pan) }
        bed.controller.select(pan, 0, 2)
        bed.t.session.play()
        runCurrent()
        bed.t.engine.nextTransport.audiblePositionSeconds = 1.0 // beat 2 at 120 BPM
        bed.t.engine.nextTransport.positionBeats = 2.4

        bed.controller.deleteSelection()
        runCurrent()

        assertNull(bed.curve(pan))
        assertEquals(Pan(50), bed.project().tracks[0].pan, "half way from the centre at beat 0 to the right at beat 4")
    }

    @Test
    fun withoutASelectionTheBarsCommandsDoNothing() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        val before = bed.project()
        val from = bed.t.mark()

        bed.controller.step(1)
        bed.controller.nudge(1)
        bed.controller.deleteSelection()
        advanceTimeBy(STEP_RUN_MS)
        runCurrent()

        assertSame(before, bed.project())
        assertTrue(bed.automationCalls(from).isEmpty())
        assertTrue(reported.isEmpty())
    }

    /** Contracts/automation-ui.md §5: the bar is unavailable while a take or a count-in runs, and its commands hold that themselves. */
    @Test
    fun whileATakeRunsTheSelectedPointsAreNotSteppedNudgedOrRemoved() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        bed.startTake(this)
        val before = bed.project()

        bed.controller.step(1)
        bed.controller.nudge(1)
        bed.controller.deleteSelection()

        assertSame(before, bed.project())
        assertEquals(bed.selected(volume, first = 1), store.state(bed.project()).selection, "nothing was removed, so the selection stands")
    }

    /** The line of a setting a pass has written is the pass's until it ends (data-model.md §4.2): the bar moves and removes none of its points. */
    @Test
    fun whileAPassHoldsASettingsCurveItsSelectedPointsAreNotSteppedNudgedOrRemoved() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 1)
        bed.controller.arm(volume, true)
        bed.at(1.0)
        bed.t.session.play()
        runCurrent()
        bed.t.session.grip(volume)
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.drums, GainDb(-12f))))
        bed.at(2.0)
        bed.t.session.release(volume)
        runCurrent()
        assertTrue(volume in bed.t.session.state.value.passCurves, "the pass holds the setting's working curve")
        assertEquals(bed.selected(volume, first = 1), store.state(bed.project()).selection, "the store still names the point")
        val before = bed.project()

        bed.controller.step(1)
        bed.controller.nudge(1)
        bed.controller.deleteSelection()
        runCurrent()

        assertSame(before, bed.project(), "the document is as it was")
        assertEquals(bed.selected(volume, first = 1), store.state(bed.project()).selection)
    }

    // --- Shaping the line (T103; contracts/automation-ui.md §4, §5, §11; spec FR-025, FR-027, FR-028, FR-030) -----------

    @Test
    fun aBendIsSetOnItsStretchAsOneEditAndAStraightStretchStoresNone() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        val from = bed.t.mark()
        bed.controller.setBend(volume, 0, BOWED)
        runCurrent()
        assertEquals(listOf(BOWED, null, null), bed.bends(volume), "the stretch after the first point, and no other")
        assertEquals(listOf("setAutomation(0,volume,0,0,n=3)"), bed.automationCalls(from), "one edit")
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume), "no point has moved")
        bed.controller.settle()

        // The straight line is no bend: a point stores none for it, whether it is asked for as the bend it is or as none.
        bed.controller.setBend(volume, 0, Bend.Straight)
        assertEquals(listOf<Bend?>(null, null, null), bed.bends(volume))
        bed.controller.settle()
        bed.controller.setBend(volume, 1, SAGGED)
        assertEquals(listOf(null, SAGGED, null), bed.bends(volume))
        bed.controller.setBend(volume, 1, null)
        assertEquals(listOf<Bend?>(null, null, null), bed.bends(volume))
    }

    /** Spec FR-030: one completed drag of a bend handle, from touch to release, is one step of the history. */
    @Test
    fun theMovesOfABendHandlesDragAreOneUndoStepAndTheNextDragIsAStepOfItsOwn() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        for (y in listOf(0.6f, 0.7f, 0.8f)) bed.controller.setBend(volume, 0, Bend(0.5f, y))
        bed.controller.setBend(volume, 0, BOWED)
        bed.controller.settle()
        assertEquals(listOf(BOWED, null, null), bed.bends(volume))

        // The same handle taken again: each move joins the one before it, and the release closed the first drag.
        for (y in listOf(0.7f, 0.4f)) bed.controller.setBend(volume, 0, Bend(0.5f, y))
        bed.controller.setBend(volume, 0, SAGGED)
        bed.controller.settle()
        assertEquals(listOf(SAGGED, null, null), bed.bends(volume))

        bed.t.session.undo()
        assertEquals(listOf(BOWED, null, null), bed.bends(volume), "the second drag alone")
        bed.t.session.undo()
        assertEquals(listOf<Bend?>(null, null, null), bed.bends(volume), "the first drag, whole")
    }

    /** A bend joins the bend before it on the same stretch only: another stretch's is a step of its own, also before any release. */
    @Test
    fun aBendOfAnotherStretchIsAStepOfItsOwn() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.setBend(volume, 0, BOWED)
        bed.controller.setBend(volume, 1, SAGGED)
        bed.controller.settle()
        assertEquals(listOf(BOWED, SAGGED, null), bed.bends(volume))

        bed.t.session.undo()
        assertEquals(listOf(BOWED, null, null), bed.bends(volume))
        bed.t.session.undo()
        assertEquals(listOf<Bend?>(null, null, null), bed.bends(volume))
    }

    /**
     * Spec FR-030: a bend made straight is a step of its own. A double tap is followed by no release, so the command
     * closes the step itself: the drag before it and the drag after it are each undone alone.
     */
    @Test
    fun aBendMadeStraightIsAStepOfItsOwn() = test(bowed()) { bed ->
        bed.controller.openLane(drums)
        assertEquals(listOf(BOWED, BOWED, null), bed.bends(volume), "the fixture")
        bed.controller.setBend(volume, 0, SAGGED)
        bed.controller.settle()

        // The double tap, and the handle taken again at once.
        val from = bed.t.mark()
        bed.controller.setBend(volume, 0, null)
        runCurrent()
        assertEquals(listOf(null, BOWED, null), bed.bends(volume))
        assertEquals(listOf("setAutomation(0,volume,0,0,n=3)"), bed.automationCalls(from), "one edit")
        bed.controller.setBend(volume, 0, Bend(0.5f, 0.6f))
        bed.controller.setBend(volume, 0, Bend(0.5f, 0.7f))
        bed.controller.settle()

        bed.t.session.undo()
        assertEquals(listOf(null, BOWED, null), bed.bends(volume), "the drag after the double tap alone")
        bed.t.session.undo()
        assertEquals(listOf(SAGGED, BOWED, null), bed.bends(volume), "the straightening alone")
        bed.t.session.undo()
        assertEquals(listOf(BOWED, BOWED, null), bed.bends(volume), "the drag before it")

        // Nor does it join a run of bends that nothing has closed yet.
        bed.controller.setBend(volume, 1, SAGGED)
        bed.controller.setBend(volume, 1, null)
        bed.t.session.undo()
        assertEquals(listOf(BOWED, SAGGED, null), bed.bends(volume))
    }

    @Test
    fun aBendIsNotSetWhereTheCurveHasNoStretchOrTheStretchNoHeight() = test(threePoints().with(volume, 0.0 to 0.25f, 4.0 to 0.5f, 6.0 to 0.5f, 8.0 to 0.75f, 10.0 to -70f, 12.0 to -65f)) { bed ->
        bed.controller.openLane(drums)
        val before = bed.project()
        val from = bed.t.mark()

        // No stretch follows the curve's last point, and none lies before its first or past its end.
        bed.controller.setBend(volume, 5, BOWED)
        bed.controller.setBend(volume, -1, BOWED)
        bed.controller.setBend(volume, 6, BOWED)
        // A stretch between two points of one value is flat whatever its bend (spec FR-027): it has none to set.
        bed.controller.setBend(volume, 1, BOWED)
        // And so is one between two values that stand at one place of the travel: the fader's throw has everything
        // under −60 dB at its foot, where the lane's line is level and shows no handle.
        bed.controller.setBend(volume, 4, BOWED)
        // A setting without a curve, and one that names nothing.
        bed.controller.setBend(AutomationTarget.TrackPan(AutomationProjects.keys), 0, BOWED)
        bed.controller.setBend(AutomationTarget.EffectKnob(drums, EffectId("gone"), SettingKey("mix")), 0, BOWED)
        runCurrent()

        assertSame(before, bed.project())
        assertTrue(bed.automationCalls(from).isEmpty())
        assertTrue(reported.isEmpty())
    }

    /** A bend the stretch has already is no edit and closes no step, a double tap on a straight stretch too: a drag in the air elsewhere stays whole. */
    @Test
    fun aBendThatChangesNothingDoesNotCutADragElsewhereInTwo() = test(threePoints()) { bed ->
        val keys = AutomationProjects.keys
        val gain = bed.project().tracks.first { it.id == keys }.gainDb
        bed.controller.openLane(drums)

        // A fader on another track under another finger: its drag is in the air.
        assertNull(bed.t.session.edit(SetGain(keys, GainDb(-3f))))
        val from = bed.t.mark()
        bed.controller.setBend(volume, 0, null)
        bed.controller.setBend(volume, 0, Bend.Straight)
        runCurrent()
        assertTrue(bed.automationCalls(from).isEmpty())

        assertNull(bed.t.session.edit(SetGain(keys, GainDb(-6f))))
        bed.t.session.closeEditGroup()
        bed.t.session.undo()
        assertEquals(gain, bed.project().tracks.first { it.id == keys }.gainDb, "the fader's drag was cut in two")
    }

    /** Spec FR-028: "Select all" takes every point of the curve, as the one run a selection is. */
    @Test
    fun selectAllSelectsEveryPointOfTheCurveAsOneRun() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        val before = bed.project()
        bed.controller.selectAll(volume)
        assertEquals(PointSelection(volume, first = 0, count = 3, of = 3), store.state(bed.project()).selection)
        assertSame(before, bed.project(), "selecting is no edit")

        // A selection made before gives way to the whole curve.
        bed.controller.select(volume, 1, 1)
        bed.controller.selectAll(volume)
        assertEquals(bed.selected(volume, 0, 3), store.state(bed.project()).selection)

        // A setting without a curve has no point to select, and neither has one that names nothing: what is selected stays.
        bed.controller.selectAll(AutomationTarget.TrackPan(AutomationProjects.keys))
        bed.controller.selectAll(AutomationTarget.EffectKnob(drums, EffectId("gone"), SettingKey("mix")))
        assertEquals(bed.selected(volume, 0, 3), store.state(bed.project()).selection)
    }

    /**
     * Spec FR-024, FR-028 (quickstart §10): after "Select all" two taps on "−" lower a ride by a decibel, every point by
     * the same amount, so the shape is kept; and the curve stops as a whole where its lowest point is at the foot.
     */
    @Test
    fun afterSelectAllTwoStepsDownLeaveEveryPointOfAVolumeCurveADecibelLowerAndTheCurveStopsAsAWholeAtTheFoot() = test(ride()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.selectAll(volume)
        val start = checkNotNull(bed.curve(volume)).points

        val from = bed.t.mark()
        bed.controller.step(-1)
        bed.controller.step(-1)
        runCurrent()
        val lowered = checkNotNull(bed.curve(volume)).points
        for (index in start.indices) assertEquals(start[index].value - 1f, lowered[index].value, VALUE, "point $index")
        assertEquals(start.map { it.beats }, lowered.map { it.beats }, "no point has moved in place")
        assertEquals(start.map { it.bend }, lowered.map { it.bend }, "the stretches keep their bends")
        assertEquals(2, bed.automationCalls(from).size, "each tap is one edit of the whole curve")
        assertEquals(bed.selected(volume, 0, start.size), store.state(bed.project()).selection, "and the curve stays selected")

        // The lowest point is at −60 dB now, the fader's last figure: a step further would silence it alone, so none goes.
        assertEquals(FOOT, lowered[2].value, VALUE, "the fixture")
        val foot = bed.project()
        bed.controller.step(-1)
        assertSame(foot, bed.project(), "the curve went on without its lowest point")
        bed.controller.settle()

        bed.t.session.undo()
        assertEquals(start, checkNotNull(bed.curve(volume)).points, "the two taps are one step")
    }

    /** Spec FR-024: with several points selected the bar's buttons act on all of them, and Delete removes them as one step. */
    @Test
    fun theBarsCommandsActOnEveryOneOfFourSelectedPoints() = test(sixPoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 4)
        val start = checkNotNull(bed.curve(volume)).points
        grid = PointGrid(snap = GridSize.Quarter, fourDp = Beats(0.05))

        bed.controller.step(1)
        bed.controller.settle()
        val raised = checkNotNull(bed.curve(volume)).points
        for (index in 1..4) assertEquals(start[index].value + HALF_A_DECIBEL, raised[index].value, VALUE, "point $index")
        assertEquals(listOf(start[0], start[5]), listOf(raised[0], raised[5]), "the points that are not selected stay")

        bed.controller.nudge(1)
        bed.controller.settle()
        assertEquals(listOf(0.0, 3.0, 4.0, 5.0, 6.0, 10.0), bed.places(volume), "the four a grid step later")

        val from = bed.t.mark()
        bed.controller.deleteSelection()
        runCurrent()
        assertEquals(listOf(0.0, 10.0), bed.places(volume))
        assertEquals(1, bed.automationCalls(from).size, "one edit")
        assertNull(store.state(bed.project()).selection)
        bed.t.session.undo()
        assertEquals(listOf(0.0, 3.0, 4.0, 5.0, 6.0, 10.0), bed.places(volume), "one step brings the four back")
    }

    /**
     * Spec FR-027, FR-028: a selection moves as one. Its points keep their order, and every stretch keeps its bend:
     * those inside the run and the two at its ends.
     */
    @Test
    fun aGroupsMoveKeepsThePointsOrderAndTheBendsOfTheirStretches() = test(bentFive()) { bed ->
        val points = checkNotNull(bed.curve(volume)).points
        val bends = bed.bends(volume)
        assertEquals(listOf(BOWED, SAGGED, BOWED, SAGGED, null), bends, "the fixture")

        // The second to the fourth point, as the lane moves them: half a beat later and a tenth of the travel up.
        bed.move(volume, 1, bed.dragged(volume, points, 1, 3, by = 0.5, lift = 0.1f))
        assertEquals(listOf(0.0, 2.5, 4.5, 6.5, 8.0), bed.places(volume))
        assertEquals(bends, bed.bends(volume), "a stretch lost or changed its bend")

        // Far past the neighbour after it the run stops as a whole, its last point at that neighbour's place: none passes another.
        bed.move(volume, 1, bed.dragged(volume, points, 1, 3, by = 5.0, lift = 0.1f))
        assertEquals(listOf(0.0, 4.0, 6.0, 8.0, 8.0), bed.places(volume))
        assertEquals(bends, bed.bends(volume))
        bed.controller.settle()
        bed.t.session.undo()
        assertEquals(points, checkNotNull(bed.curve(volume)).points, "the whole drag is one step")

        // The whole curve, taken by "Select all", moves as one too.
        bed.controller.selectAll(volume)
        bed.controller.movePoints(volume, 0, bed.dragged(volume, points, 0, 4, by = 1.5, lift = 0f))
        bed.controller.settle()
        assertEquals(listOf(1.5, 3.5, 5.5, 7.5, 9.5), bed.places(volume))
        assertEquals(bends, bed.bends(volume))
    }

    /** Spec FR-025, FR-027: a double tap removes the one point; the line runs straight across the gap, and the other stretches keep their bends. */
    @Test
    fun deletePointRemovesThatPointAsOneEditAndDropsTheBendOfTheStretchItLeaves() = test(bentFive()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 2, 1)
        val from = bed.t.mark()

        bed.controller.deletePoint(volume, 2)
        runCurrent()

        assertEquals(listOf(0.0, 2.0, 6.0, 8.0), bed.places(volume))
        assertEquals(listOf(BOWED, null, SAGGED, null), bed.bends(volume), "the stretch across the gap is straight, the others as they were")
        assertEquals(1, bed.automationCalls(from).size, "one edit")
        assertNull(store.state(bed.project()).selection, "the point that was selected is gone")

        bed.t.session.undo()
        assertEquals(listOf(0.0, 2.0, 4.0, 6.0, 8.0), bed.places(volume), "one step")
        assertEquals(listOf(BOWED, SAGGED, BOWED, SAGGED, null), bed.bends(volume), "and its undo brings the bends back")
    }

    /** The curve's first point has no stretch before it, and its last none after it: the stretches that remain are as they were. */
    @Test
    fun removingTheCurvesFirstOrLastPointLeavesTheOtherStretchesTheirBends() = test(bentFive()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.deletePoint(volume, 0)
        assertEquals(listOf(2.0, 4.0, 6.0, 8.0), bed.places(volume))
        assertEquals(listOf(SAGGED, BOWED, SAGGED, null), bed.bends(volume))
        bed.t.session.undo()

        // The point before the last is the last now, and has no stretch to bend.
        bed.controller.deletePoint(volume, 4)
        assertEquals(listOf(0.0, 2.0, 4.0, 6.0), bed.places(volume))
        assertEquals(listOf(BOWED, SAGGED, BOWED, null), bed.bends(volume))
    }

    @Test
    fun deletePointRemovesNothingTheCurveDoesNotHaveAndLeavesAnotherLanesSelection() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.openLane(AutomationProjects.bassRack)
        bed.controller.select(AutomationProjects.bassVolume, 0, 1)
        val before = bed.project()

        bed.controller.deletePoint(volume, 3)
        bed.controller.deletePoint(volume, -1)
        bed.controller.deletePoint(AutomationTarget.TrackPan(AutomationProjects.keys), 0)
        bed.controller.deletePoint(AutomationTarget.EffectKnob(drums, EffectId("gone"), SettingKey("mix")), 0)
        assertSame(before, bed.project())

        // The command names its point: one that is not selected is removed all the same, and what is selected in another row's lane stays.
        bed.controller.deletePoint(volume, 1)
        assertEquals(listOf(0.0, 8.0), bed.places(volume))
        assertEquals(bed.selected(AutomationProjects.bassVolume, 0), store.state(bed.project()).selection)
    }

    /** Spec FR-025: the double tap that removes a curve's only point removes the curve, and the setting keeps the value the curve had. */
    @Test
    fun deletePointOfACurvesOnlyPointRemovesTheCurveAndKeepsItsValue() = test(AutomationProjects.automated().with(pan, 0.0 to 0.75f)) { bed ->
        bed.controller.openLane(drums)
        store.update { it.showing(drums, pan) }
        bed.controller.select(pan, 0, 1)
        val stored = bed.project().tracks[0].pan

        bed.controller.deletePoint(pan, 0)
        runCurrent()

        assertNull(bed.curve(pan))
        assertEquals(Pan(50), bed.project().tracks[0].pan, "the one point's value, half way to the right")
        assertEquals(AutomationMark.None, AutomationUiMapper.mark(bed.project(), pan), "its controls lose their mark")
        assertNull(store.state(bed.project()).selection)

        bed.t.session.undo()
        assertEquals(listOf(0.0), bed.places(pan), "one step: the curve is back")
        assertEquals(stored, bed.project().tracks[0].pan, "and the pan is the stored one again")
    }

    /** Spec FR-027: the bend belongs to its stretch and is dropped when one of the stretch's points is removed. */
    @Test
    fun aGroupsDeleteDropsTheBendOfTheStretchTheRemovedPointsLeave() = test(bentFive()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.select(volume, 1, 2)
        bed.controller.deleteSelection()
        assertEquals(listOf(0.0, 6.0, 8.0), bed.places(volume))
        assertEquals(listOf(null, SAGGED, null), bed.bends(volume), "the line runs straight across the gap, and the stretch after it keeps its bend")
        bed.t.session.undo()
        assertEquals(listOf(BOWED, SAGGED, BOWED, SAGGED, null), bed.bends(volume))

        // A run that ends with the curve's last point: the point before it is the last now, and has no stretch to bend.
        bed.controller.select(volume, 3, 2)
        bed.controller.deleteSelection()
        assertEquals(listOf(0.0, 2.0, 4.0), bed.places(volume))
        assertEquals(listOf(BOWED, SAGGED, null), bed.bends(volume))
    }

    /** Contracts/document-and-session.md §9: while a count-in or a take runs no stretch is bent, no point is removed and none is selected. */
    @Test
    fun whileATakeRunsTheLineIsNotShaped() = test(bowed()) { bed ->
        bed.controller.openLane(drums)
        bed.startTake(this)
        val before = bed.project()

        bed.controller.setBend(volume, 0, SAGGED)
        bed.controller.setBend(volume, 0, null)
        bed.controller.deletePoint(volume, 1)
        bed.controller.selectAll(volume)

        assertSame(before, bed.project())
        assertNull(store.state(bed.project()).selection, "the curve was selected during a take")
    }

    /** The line of a setting a pass has written is the pass's until it ends (data-model.md §4.2): it is not bent, trimmed or selected meanwhile. */
    @Test
    fun whileAPassHoldsASettingsCurveItsLineIsNotShaped() = test(bowed()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.arm(volume, true)
        bed.at(1.0)
        bed.t.session.play()
        runCurrent()
        bed.t.session.grip(volume)
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.drums, GainDb(-12f))))
        bed.at(2.0)
        bed.t.session.release(volume)
        runCurrent()
        assertTrue(volume in bed.t.session.state.value.passCurves, "the pass holds the setting's working curve")
        val before = bed.project()

        bed.controller.setBend(volume, 0, SAGGED)
        bed.controller.setBend(volume, 0, null)
        bed.controller.deletePoint(volume, 1)
        bed.controller.selectAll(volume)
        runCurrent()

        assertSame(before, bed.project(), "the document is as it was")
        assertNull(store.state(bed.project()).selection)
    }

    // --- The switch --------------------------------------------------------------------------------------------------

    @Test
    fun switchedOffTheSettingTakesTheValueAtTheStoppedPlayheadAndTheEngineHearsItFirst() = test { bed ->
        bed.t.session.seek(Beats(4.0))
        runCurrent()
        val from = bed.t.mark()
        bed.controller.setOn(pan, false)
        runCurrent()
        assertEquals(false, bed.curve(pan)?.on)
        assertEquals(Pan(100), bed.project().tracks[0].pan, "the pan the curve had at beat 4")
        assertEquals(listOf("setPan(0,1.0)", "setAutomation(0,pan,0,0,n=0)"), bed.t.engine.calls.drop(from).filter { it.startsWith("setPan") || it.startsWith("setAutomation") })

        val back = bed.t.mark()
        bed.controller.setOn(pan, true)
        runCurrent()
        assertEquals(true, bed.curve(pan)?.on)
        assertEquals(listOf("setAutomation(0,pan,0,0,n=2)"), bed.automationCalls(back))
    }

    @Test
    fun whileTheProjectPlaysTheSwitchUsesThePlaceThatIsHeard() = test { bed ->
        bed.t.session.play()
        runCurrent()
        bed.t.engine.nextTransport.audiblePositionSeconds = 1.0 // beat 2 at 120 BPM
        bed.t.engine.nextTransport.positionBeats = 2.4
        bed.controller.setOn(pan, false)
        runCurrent()
        assertEquals(Pan(50), bed.project().tracks[0].pan, "half way from the centre at beat 0 to the right at beat 4")
    }

    @Test
    fun theSwitchDoesNothingWithoutACurveOrWhenItIsAlreadySo() = test { bed ->
        val before = bed.project()
        bed.controller.setOn(AutomationTarget.TrackPan(AutomationProjects.keys), false)
        bed.controller.setOn(AutomationTarget.TrackPan(AutomationProjects.keys), true)
        bed.controller.setOn(pan, true)
        bed.controller.setOn(AutomationProjects.bassVolume, false)
        assertSame(before, bed.project())
    }

    // --- A take ------------------------------------------------------------------------------------------------------

    @Test
    fun whileATakeRunsNoPointIsAddedOrMovedAndTheLanesAndTheSwitchStayAvailable() = test(threePoints()) { bed ->
        bed.startTake(this)

        val before = bed.project()
        bed.controller.addPoint(volume, Beats(2.0))
        bed.move(volume, 1, listOf(point(5.0, bed.valueOf(volume, 1))))
        assertSame(before, bed.project())
        assertTrue(reported.isEmpty())

        bed.controller.openLane(drums)
        assertEquals(persistentListOf<RackTarget>(drums), store.state(bed.project()).lanes)
        bed.controller.select(volume, 1, 1)
        assertNull(store.state(bed.project()).selection, "a point was selected during a take")
        bed.controller.setOn(pan, false)
        assertEquals(false, bed.curve(pan)?.on)
        bed.controller.closeLane(drums)
        assertTrue(store.state(bed.project()).lanes.isEmpty())
    }

    /** Spec FR-038, contracts/document-and-session.md §9: "Clear automation" is locked while a count-in or a take runs; the switch and the hand are not. */
    @Test
    fun whileATakeRunsNoCurveIsClearedAndTheSwitchAndTheHandStillWork() = test { bed ->
        val seen = messages(bed.controller)
        bed.startTake(this)
        val before = bed.project()

        bed.controller.clear(pan)
        bed.controller.callbacks.onClear(volume)
        runCurrent()
        assertSame(before, bed.project(), "a curve was cleared during a take")
        assertTrue(seen.isEmpty(), "nothing was cleared, so nothing is said")

        bed.controller.setOn(pan, false)
        assertEquals(false, bed.curve(pan)?.on)
        bed.controller.setOn(pan, true)
        assertEquals(true, bed.curve(pan)?.on)

        // A hand still takes a setting from its curve, says so, and "Turn on" gives it back.
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.drums, GainDb(-12f))))
        bed.t.session.closeEditGroup()
        runCurrent()
        val handed = assertIs<AutomationNotice.HandedOver>(seen.single().notice)
        assertEquals(false, bed.curve(volume)?.on)
        bed.controller.noticeAction(handed)
        assertEquals(true, bed.curve(volume)?.on)
    }

    // --- Clear automation (T094; contracts/automation-ui.md §5, §11; spec FR-044) -------------------------------------------

    @Test
    fun clearRemovesTheCurveAtOnceAtTheStoppedPlayheadAndTheEngineHearsTheValueFirst() = test { bed ->
        bed.t.session.seek(Beats(1.0))
        runCurrent()
        val stored = bed.project().tracks[0].pan
        val from = bed.t.mark()

        bed.controller.clear(pan)
        runCurrent()

        assertNull(bed.curve(pan), "at once, without a question")
        assertEquals(Pan(25), bed.project().tracks[0].pan, "a quarter of the way from the centre at beat 0 to the right at beat 4")
        assertEquals(listOf("setPan(0,0.25)", "setAutomation(0,pan,0,0,n=0)"), bed.t.engine.calls.drop(from).filter { it.startsWith("setPan") || it.startsWith("setAutomation") })
        assertEquals(AutomationMark.None, AutomationUiMapper.mark(bed.project(), pan), "its controls lose their mark")

        bed.t.session.undo()
        assertEquals(listOf(0.0, 4.0), bed.places(pan), "one step: the curve is back")
        assertEquals(stored, bed.project().tracks[0].pan, "and the pan is the stored one again")
    }

    @Test
    fun whileTheProjectPlaysClearUsesThePlaceThatIsHeard() = test { bed ->
        bed.t.session.play()
        runCurrent()
        bed.t.engine.nextTransport.audiblePositionSeconds = 1.0 // beat 2 at 120 BPM
        bed.t.engine.nextTransport.positionBeats = 2.4

        bed.controller.clear(pan)
        runCurrent()

        assertNull(bed.curve(pan))
        assertEquals(Pan(50), bed.project().tracks[0].pan, "half way from the centre at beat 0 to the right at beat 4")
    }

    @Test
    fun clearDoesNothingWithoutACurve() = test { bed ->
        val seen = messages(bed.controller)
        val before = bed.project()

        bed.controller.clear(AutomationTarget.TrackPan(AutomationProjects.keys))
        bed.controller.clear(AutomationTarget.EffectKnob(drums, EffectId("gone"), SettingKey("mix")))
        runCurrent()

        assertSame(before, bed.project())
        assertTrue(seen.isEmpty())
        assertTrue(reported.isEmpty())

        // A curve that is switched off is still a curve: it is cleared, and the setting keeps its stored value.
        val stored = bed.project().tracks[1].gainDb
        bed.controller.clear(AutomationProjects.bassVolume)
        assertNull(bed.curve(AutomationProjects.bassVolume))
        assertEquals(stored, bed.project().tracks[1].gainDb)
    }

    @Test
    fun aClearedCurveIsReportedAsAutomationClearedWithUndo() = test { bed ->
        val seen = messages(bed.controller)

        bed.controller.clear(pan)
        runCurrent()

        val message = seen.single()
        assertEquals(AutomationNotice.Cleared(pan, step = bed.t.session.state.value.historyStep), message.notice)
        assertEquals("Automation cleared", message.words)
        assertEquals("Undo", message.action)
        assertEquals(AutomationTestTags.NOTICE_UNDO, AutomationTestTags.noticeAction(message.notice))
        val passed = assertNotNull(message.passed, "an offered undo can pass")

        // The Timeline shows the same message in its own form, with the same wait.
        val shown = TimelineMessage.Automation(message.notice, message.words, posted = true, passed = passed)
        assertEquals("Automation cleared", shown.text)
        assertEquals("Undo", shown.action)
        assertEquals(AutomationTestTags.NOTICE_UNDO, shown.actionTag)
        assertSame(passed, shown.passed)
        assertNull(TimelineMessage.Automation(message.notice, message.words, posted = true).passed, "a message given no wait made one up")
    }

    @Test
    fun theUndoOfAClearedCurveBringsTheCurveAndTheStoredValueBack() = test { bed ->
        val seen = messages(bed.controller)
        bed.t.session.seek(Beats(1.0))
        runCurrent()
        val stored = bed.project().tracks[0].pan
        bed.controller.clear(pan)
        runCurrent()
        val message = seen.single()
        assertTrue(bed.controller.noticeShown(message.notice), "the screen in front shows it")
        val passed = passing(message)
        assertFalse(passed(), "the removal is the latest step")

        bed.controller.callbacks.onNoticeAction(message.notice)
        runCurrent()

        assertEquals(listOf(0.0, 4.0), bed.places(pan))
        assertEquals(stored, bed.project().tracks[0].pan)
        assertTrue(passed(), "the undo is a step: the offer is over")

        // Used again it does nothing: no step is left to take back, and a redo is not its to undo.
        bed.t.session.redo()
        assertNull(bed.curve(pan))
        bed.controller.noticeAction(message.notice)
        runCurrent()
        assertNull(bed.curve(pan), "a message that had passed acted again")
    }

    /**
     * Spec FR-044: the message's Undo is the removal's and no other step's. Another step, from any screen, makes that
     * step the latest: the message is withdrawn, and its action, used late, undoes nothing.
     */
    @Test
    fun theOfferOfAClearedCurvePassesWithTheNextStepAndItsUndoThenDoesNothing() = test { bed ->
        val seen = messages(bed.controller)
        bed.controller.clear(pan)
        runCurrent()
        val message = seen.single()
        assertTrue(bed.controller.noticeShown(message.notice))
        val passed = passing(message)

        // What is stored with the project without being a step leaves the removal the latest step.
        bed.t.session.setMetronome(!bed.t.session.state.value.metronomeOn)
        runCurrent()
        assertFalse(passed(), "the metronome toggle is no step")

        assertNull(bed.t.session.edit(SetGain(AutomationProjects.keys, GainDb(-6f))))
        bed.t.session.closeEditGroup()
        runCurrent()
        assertTrue(passed(), "the keys' fader is the latest step now")

        bed.controller.noticeAction(message.notice)
        runCurrent()
        assertEquals(GainDb(-6f), bed.project().tracks[2].gainDb, "the late action undid the fader's step")
        assertNull(bed.curve(pan), "the late action brought the curve back")
    }

    /** A count of steps says nothing in another project, where the count starts again. */
    @Test
    fun theOfferOfAClearedCurveIsOverInAnotherProjectWhateverItsCount() = test(also = other) { bed ->
        val seen = messages(bed.controller)
        bed.controller.clear(pan)
        runCurrent()
        val message = seen.single()
        assertTrue(bed.controller.noticeShown(message.notice))
        val passed = passing(message)

        bed.t.open(this, other)
        runCurrent()
        assertTrue(passed(), "another project is open")

        // As many steps there as the first project had taken with the removal.
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.keys, GainDb(-6f))))
        bed.t.session.closeEditGroup()
        assertEquals(assertIs<AutomationNotice.Cleared>(message.notice).step, bed.t.session.state.value.historyStep, "the fixture: the same count in both projects")

        bed.controller.noticeAction(message.notice)
        runCurrent()
        assertEquals(GainDb(-6f), bed.project().tracks[2].gainDb, "the late action undid a step of another project")
    }

    /** Contracts/document-and-session.md §9: undo is refused while a count-in or a take runs, the snackbar's as every other. */
    @Test
    fun theUndoOfAClearedCurveIsRefusedWhileATakeRuns() = test { bed ->
        val seen = messages(bed.controller)
        bed.controller.clear(pan)
        runCurrent()
        val message = seen.single()
        assertTrue(bed.controller.noticeShown(message.notice))
        bed.startTake(this)

        bed.controller.noticeAction(message.notice)
        runCurrent()

        assertNull(bed.curve(pan), "a step was undone during a take")
    }

    /** An "Undo" is the offer of a message the controller handed its screen: a notice it never handed out undoes nothing. */
    @Test
    fun theUndoOfARemovalTheScreenWasNotHandedDoesNothing() = test { bed ->
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.keys, GainDb(-6f))))
        bed.t.session.closeEditGroup()

        bed.controller.noticeAction(AutomationNotice.Cleared(pan, step = bed.t.session.state.value.historyStep))

        assertEquals(GainDb(-6f), bed.project().tracks[2].gainDb)
    }

    // --- A hand's notice (T094; contracts/automation-ui.md §11; spec FR-041) ------------------------------------------------

    @Test
    fun theActionOfAHandOversNoticeTurnsTheNamedSettingsOnAgainAlsoAfterAnotherEdit() = test { bed ->
        val seen = messages(bed.controller)
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.drums, GainDb(-12f))))
        bed.t.session.closeEditGroup()
        runCurrent()

        val message = seen.single()
        val handed = assertIs<AutomationNotice.HandedOver>(message.notice)
        assertEquals(listOf<AutomationTarget>(volume), handed.targets.toList())
        assertEquals("Automation off: Volume, Drums", message.words)
        assertEquals("Turn on", message.action)
        assertEquals(AutomationTestTags.NOTICE_TURN_ON, AutomationTestTags.noticeAction(handed))
        val passed = passing(message)
        assertTrue(bed.controller.noticeShown(handed))
        assertEquals(false, bed.curve(volume)?.on)

        // Another edit while the message is shown: the offer stands (spec FR-041 as clarified).
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.keys, GainDb(-3f))))
        bed.t.session.closeEditGroup()
        runCurrent()
        assertFalse(passed(), "\"Turn on\" stays good whatever is edited meanwhile")
        val from = bed.t.mark()

        bed.controller.callbacks.onNoticeAction(handed)
        runCurrent()

        assertEquals(true, bed.curve(volume)?.on)
        assertEquals(listOf("setAutomation(0,volume,0,0,n=2)"), bed.automationCalls(from), "the engine follows the curve again")
        assertEquals(GainDb(-12f), bed.project().tracks[0].gainDb, "the stored value is the hand's still")
        assertEquals(1, seen.size, "switching on again says nothing")

        bed.t.session.undo()
        assertEquals(false, bed.curve(volume)?.on, "one step of its own")
        assertEquals(GainDb(-3f), bed.project().tracks[2].gainDb, "the edit made meanwhile stands")
    }

    /** "Turn on" names settings of the project it was said in: the offer is over when another project is open. */
    @Test
    fun theOfferOfAHandOverIsOverWhenAnotherProjectOpens() = test(also = other) { bed ->
        val seen = messages(bed.controller)
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.drums, GainDb(-12f))))
        bed.t.session.closeEditGroup()
        runCurrent()
        val message = seen.single()
        assertIs<AutomationNotice.HandedOver>(message.notice)
        assertTrue(bed.controller.noticeShown(message.notice))
        val passed = passing(message)
        assertFalse(passed(), "the project it was said in is open")

        bed.t.open(this, other)
        runCurrent()
        assertTrue(passed(), "another project is open")
    }

    /** "Automation off" is on show only while it is so: an undo that gives the setting its curve back takes the message down. */
    @Test
    fun aHandOversMessageGoesWhenAnUndoGivesItsSettingTheCurveBack() = test { bed ->
        val seen = messages(bed.controller)
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.drums, GainDb(-12f))))
        bed.t.session.closeEditGroup()
        runCurrent()
        val message = seen.single()
        val handed = assertIs<AutomationNotice.HandedOver>(message.notice)
        assertTrue(bed.controller.noticeShown(handed))
        val passed = passing(message)
        assertFalse(passed(), "the volume's curve is off: there is something to turn on")

        bed.t.session.undo()
        runCurrent()

        assertEquals(true, bed.curve(volume)?.on)
        assertTrue(passed(), "\"Automation off\" stayed on show over a curve that is on again")
    }

    /** The lane's switch does what "Turn on" does, so the message has nothing left to offer after it. */
    @Test
    fun aHandOversMessageGoesWhenTheLanesSwitchTurnsItsSettingOn() = test { bed ->
        val seen = messages(bed.controller)
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.drums, GainDb(-12f))))
        bed.t.session.closeEditGroup()
        runCurrent()
        val message = seen.single()
        assertTrue(bed.controller.noticeShown(message.notice))
        val passed = passing(message)

        bed.controller.setOn(volume, true)
        runCurrent()

        assertEquals(true, bed.curve(volume)?.on)
        assertTrue(passed(), "\"Turn on\" was still offered for a setting that is on")
    }

    /** The message of a recorded pass has no wait: "Show" stays good. */
    @Test
    fun aRecordedPassesMessageHasNoOfferThatPasses() = test { bed ->
        val seen = messages(bed.controller)
        bed.recordAMove(this)
        assertNull(seen.single().passed)
    }

    // --- Arming, Show and the notice (T066; contracts/automation-ui.md §9 to §11) ---------------------------------------

    @Test
    fun aSettingIsArmedAndDisarmedInTheStoreAndOneTheProjectDoesNotHaveIsNot() = test { bed ->
        val before = bed.project()
        val from = bed.t.engine.calls.size

        bed.controller.arm(volume, true)
        bed.controller.arm(AutomationProjects.drive, true)
        assertEquals(persistentSetOf<AutomationTarget>(volume, AutomationProjects.drive), store.state(bed.project()).armed)
        assertTrue(store.isArmed(volume), "what the session's recorder reads")

        bed.controller.arm(volume, false)
        assertEquals(persistentSetOf<AutomationTarget>(AutomationProjects.drive), store.state(bed.project()).armed)

        bed.controller.arm(AutomationTarget.EffectKnob(drums, EffectId("gone"), SettingKey("mix")), true)
        assertEquals(persistentSetOf<AutomationTarget>(AutomationProjects.drive), store.state(bed.project()).armed)
        assertSame(before, bed.project(), "arming is no edit")
        assertEquals(emptyList(), bed.t.engine.calls.drop(from), "and nothing of it reaches the engine")
    }

    /** Spec FR-038, contracts/document-and-session.md §9: the start of a count-in disarms, and nothing is armed while it or a take runs. */
    @Test
    fun whileATakeRunsNoSettingIsArmed() = test { bed ->
        bed.controller.arm(volume, true)
        bed.controller.arm(pan, true)
        bed.startTake(this)

        assertTrue(store.state(bed.project()).armed.isEmpty(), "the count-in disarmed what was armed")
        bed.controller.arm(volume, true)
        assertTrue(store.state(bed.project()).armed.isEmpty(), "and \"Record moves\" is refused")
    }

    /** Spec FR-010: "Show automation" leaves a request for Timeline and touches neither the project nor playback. */
    @Test
    fun showLeavesARequestForTimeline() = test { bed ->
        val before = bed.project()
        val from = bed.t.engine.calls.size

        bed.controller.show(pan)

        assertEquals(ShowRequest(pan), store.state(bed.project()).request)
        assertSame(before, bed.project())
        assertEquals(emptyList(), bed.t.engine.calls.drop(from))
        assertTrue(store.state(bed.project()).lanes.isEmpty(), "Timeline opens the lane when it acts on the request")

        bed.controller.show(AutomationTarget.EffectKnob(drums, EffectId("gone"), SettingKey("mix")))
        assertEquals(ShowRequest(pan), store.state(bed.project()).request, "a setting the project does not have is not asked for")
    }

    @Test
    fun theActionOfARecordedNoticeAsksForItsFirstSettingWithTheWrittenStretch() = test { bed ->
        val recorded = AutomationNotice.Recorded(persistentListOf(AutomationProjects.drive, pan), Beats(2.0), Beats(6.5), step = 3)

        bed.controller.noticeAction(recorded)
        assertEquals(ShowRequest(AutomationProjects.drive, ShowRequest.Stretch(Beats(2.0), Beats(6.5))), store.state(bed.project()).request)

        store.update { it.copy(request = null) }
        bed.controller.noticeAction(AutomationNotice.CurveFull(volume))
        assertNull(store.state(bed.project()).request, "a full curve's notice has no action")
    }

    @Test
    fun aNoticeTheScreenHasShownIsAcknowledgedToTheSession() = test { bed ->
        // A pass the session records with the controller's own store: one move of the armed fader while the project plays.
        bed.controller.arm(volume, true)
        bed.t.engine.nextTransport.sampleRate = SAMPLE_RATE
        bed.t.session.play()
        runCurrent()
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.drums, GainDb(-12f))))
        bed.t.session.pause()
        runCurrent()
        val posted = assertIs<AutomationNotice.Recorded>(bed.t.session.state.value.automationNotice)
        assertFalse(store.isArmed(volume), "the pass disarmed what it wrote, in this store")

        assertTrue(bed.controller.noticeShown(posted))
        assertNull(bed.t.session.state.value.automationNotice)
    }

    /** Two screens are handed a notice; the first that says it shows it takes it down, and the other shows nothing. */
    @Test
    fun aNoticeIsHandedToEveryScreenAsItsWordsAndShownByTheFirstThatTakesIt() = test { bed ->
        val other = AutomationController(bed.t.session, store, backgroundScope)
        val mine = mutableListOf<AutomationMessage>()
        val theirs = mutableListOf<AutomationMessage>()
        backgroundScope.launch { bed.controller.notices.collect { mine += it } }
        backgroundScope.launch { other.notices.collect { theirs += it } }
        runCurrent()
        assertTrue(mine.isEmpty(), "nothing waits")

        bed.recordAMove(this)

        val message = mine.single()
        assertEquals(bed.t.session.state.value.automationNotice, message.notice)
        assertEquals(AutomationCopy.notice(message.notice, bed.project()), message.words)
        assertTrue(message.words.startsWith("Recorded: Volume"), message.words)
        assertEquals(AutomationCopy.show, message.action)
        assertEquals(listOf(message), theirs)

        assertTrue(bed.controller.noticeShown(message.notice), "the first screen shows it")
        assertFalse(other.noticeShown(message.notice), "the second does not")
        // Taken down: whatever the session publishes next, it is not handed out again.
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.keys, GainDb(-3f))))
        runCurrent()
        assertEquals(1, mine.size)
        assertEquals(1, theirs.size)
    }

    /** The line of a setting a pass has written is the pass's until it ends (data-model.md §4.2): no point of it is added, selected or moved. */
    @Test
    fun whileAPassHoldsASettingsCurveItsPointsAreNotTouched() = test(threePoints()) { bed ->
        bed.controller.openLane(drums)
        bed.controller.arm(volume, true)
        bed.at(1.0)
        bed.t.session.play()
        runCurrent()
        bed.t.session.grip(volume)
        assertNull(bed.t.session.edit(SetGain(AutomationProjects.drums, GainDb(-12f))))
        bed.at(2.0)
        bed.t.session.release(volume)
        runCurrent()
        assertTrue(volume in bed.t.session.state.value.passCurves, "the pass holds the setting's working curve")
        val before = bed.project()

        bed.controller.addPoint(volume, Beats(6.0))
        bed.controller.select(volume, 1, 1)
        bed.move(volume, 1, listOf(point(5.0, bed.valueOf(volume, 1))))
        runCurrent()

        assertSame(before, bed.project(), "the document is as it was")
        assertNull(store.state(bed.project()).selection)
        assertTrue(reported.isEmpty())

        // A setting the pass has not written is edited as ever, and the written one again once the pass has ended.
        bed.controller.addPoint(pan, Beats(6.0))
        assertTrue(bed.places(pan).any { abs(it - 6.0) < PLACE }, "a point on the pan at beat 6: ${bed.places(pan)}")
        bed.t.session.pause()
        runCurrent()
        assertTrue(bed.t.session.state.value.passCurves.isEmpty())
        bed.controller.addPoint(volume, Beats(6.0))
        assertTrue(bed.places(volume).any { abs(it - 6.0) < PLACE }, "a point at beat 6: ${bed.places(volume)}")
    }

    // --- The callbacks -----------------------------------------------------------------------------------------------

    @Test
    fun theCallbacksAreOneObjectThatReachesTheCommands() = test { bed ->
        val callbacks = bed.controller.callbacks
        assertSame(callbacks, bed.controller.callbacks)
        callbacks.onOpenLane(drums)
        callbacks.onAddPoint(volume, Beats(4.0))
        callbacks.onSelect(volume, 1, 1)
        assertEquals(bed.selected(volume, 1), store.state(bed.project()).selection)
        callbacks.onMovePoints(volume, 1, listOf(point(5.0, bed.valueOf(volume, 1))))
        callbacks.onSettle()
        assertEquals(listOf(0.0, 5.0, 8.0), bed.places(volume))
        callbacks.onMovePoints(volume, 1, listOf(point(6.0, bed.valueOf(volume, 1))))
        callbacks.onCancelDrag(volume)
        callbacks.onSettle()
        assertEquals(listOf(0.0, 5.0, 8.0), bed.places(volume), "a drag given up is taken back")
        callbacks.onSetOn(volume, false)
        assertEquals(false, bed.curve(volume)?.on)
        callbacks.onClearSelection()
        assertNull(store.state(bed.project()).selection)
        callbacks.onCloseLane(drums)
        assertTrue(store.state(bed.project()).lanes.isEmpty())
        callbacks.onArm(pan, true)
        assertTrue(store.isArmed(pan))
        callbacks.onShow(pan)
        assertEquals(ShowRequest(pan), store.state(bed.project()).request)
        callbacks.onNoticeAction(AutomationNotice.Recorded(persistentListOf(volume), Beats(1.0), Beats(2.0), step = 1))
        assertEquals(ShowRequest(volume, ShowRequest.Stretch(Beats(1.0), Beats(2.0))), store.state(bed.project()).request)
        callbacks.onClear(pan)
        assertNull(bed.curve(pan))
    }

    /** Contracts/automation-ui.md §11: the point bar's three commands are among the callbacks the strip is given. */
    @Test
    fun thePointBarsCallbacksReachTheCommands() = test(threePoints()) { bed ->
        val callbacks = bed.controller.callbacks
        callbacks.onOpenLane(drums)
        callbacks.onSelect(volume, 1, 1)
        val start = bed.valueOf(volume, 1)
        grid = PointGrid(snap = GridSize.Quarter, fourDp = Beats(0.05))

        callbacks.onStep(1)
        assertEquals(start + HALF_A_DECIBEL, bed.valueOf(volume, 1), VALUE)
        callbacks.onStep(-1)
        assertEquals(start, bed.valueOf(volume, 1), VALUE)
        callbacks.onNudge(1)
        assertEquals(listOf(0.0, 5.0, 8.0), bed.places(volume))
        callbacks.onNudge(-1)
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume))
        callbacks.onSettle()
        callbacks.onDeleteSelection()
        assertEquals(listOf(0.0, 8.0), bed.places(volume))
        assertNull(store.state(bed.project()).selection)
    }

    /** Contracts/automation-ui.md §11: the list's choice is among the callbacks the lane's header is given. */
    @Test
    fun theListsCallbackReachesTheCommand() = test { bed ->
        val callbacks = bed.controller.callbacks
        callbacks.onOpenLane(drums)

        callbacks.onChooseSetting(drums, pan)
        assertEquals(pan, store.state(bed.project()).settingOf(drums))
        callbacks.onChooseSetting(drums, AutomationProjects.bandGain)
        assertEquals(AutomationProjects.bandGain, store.state(bed.project()).settingOf(drums))
        // What the command refuses, the callback refuses.
        callbacks.onChooseSetting(drums, AutomationProjects.bassVolume)
        assertEquals(AutomationProjects.bandGain, store.state(bed.project()).settingOf(drums))
    }

    /** Contracts/automation-ui.md §11: the bend, the double tap's removal and "Select all" are among the callbacks the lane and its header are given. */
    @Test
    fun theCallbacksThatShapeTheLineReachTheCommands() = test(threePoints()) { bed ->
        val callbacks = bed.controller.callbacks
        callbacks.onOpenLane(drums)

        callbacks.onSetBend(volume, 0, BOWED)
        callbacks.onSettle()
        assertEquals(listOf(BOWED, null, null), bed.bends(volume))
        callbacks.onSetBend(volume, 0, null)
        assertEquals(listOf<Bend?>(null, null, null), bed.bends(volume))

        callbacks.onSelectAll(volume)
        assertEquals(bed.selected(volume, 0, 3), store.state(bed.project()).selection)

        callbacks.onDeletePoint(volume, 1)
        assertEquals(listOf(0.0, 8.0), bed.places(volume))
        assertNull(store.state(bed.project()).selection)
    }

    /** Arms the keys' track and presses Record: a count-in runs, which is a running take to every screen. */
    private fun Bed.startTake(test: TestScope) {
        t.session.arm(AutomationProjects.keys)
        test.runCurrent()
        t.session.record()
        test.runCurrent()
        test.advanceTimeBy(TAKE_STARTS_MS)
        test.runCurrent()
        assertTrue(t.session.state.value.recording.takeRunning)
    }

    private fun Bed.valueOf(target: AutomationTarget, index: Int): Float = checkNotNull(curve(target)).points[index].value

    /** The messages [controller] hands its screen from here on, as the screen's collector receives them. */
    private fun TestScope.messages(controller: AutomationController): List<AutomationMessage> {
        val seen = mutableListOf<AutomationMessage>()
        backgroundScope.launch { controller.notices.collect { seen += it } }
        runCurrent()
        return seen
    }

    /** Whether the offer of [message]'s action has passed: its `passed` has returned. Read after the next `runCurrent`. */
    private fun TestScope.passing(message: AutomationMessage): () -> Boolean {
        val wait = assertNotNull(message.passed, "the message's offer cannot pass")
        var passed = false
        backgroundScope.launch {
            wait()
            passed = true
        }
        runCurrent()
        return { passed }
    }

    /** The scripted engine is rendering [beats]. */
    private fun Bed.at(beats: Double) {
        val frames = round(beats * SECONDS_PER_MINUTE / project().tempo.bpm * SAMPLE_RATE).toLong()
        t.engine.nextTransport.sampleRate = SAMPLE_RATE
        t.engine.nextTransport.positionFrames = frames
        t.engine.nextTransport.positionBeats = beats
        t.engine.nextTransport.audiblePositionSeconds = frames.toDouble() / SAMPLE_RATE
    }

    /** A pass the session records with the controller's own store: one move of the armed fader from beat 1 to beat 2. */
    private fun Bed.recordAMove(test: TestScope) {
        controller.arm(volume, true)
        at(1.0)
        t.session.play()
        test.runCurrent()
        assertNull(t.session.edit(SetGain(AutomationProjects.drums, GainDb(-12f))))
        at(2.0)
        t.session.pause()
        test.runCurrent()
        assertIs<AutomationNotice.Recorded>(t.session.state.value.automationNotice)
    }

    private fun point(beats: Double, value: Float) = AutomationPoint(Beats(beats), value)

    /**
     * The run of [points], a curve of [target], from [first] to [last] as the lane's drag wants it: [by] beats later and
     * [lift] of the travel higher, each point with the bend it has.
     */
    private fun Bed.dragged(target: AutomationTarget, points: List<AutomationPoint>, first: Int, last: Int, by: Double, lift: Float): List<AutomationPoint> {
        val scale = checkNotNull(project().scale(target))
        return (first..last).map { index ->
            val point = points[index]
            point.copy(beats = Beats(point.beats.value + by), value = if (lift == 0f) point.value else scale.valueAt(scale.travelOf(point.value) + lift))
        }
    }

    /** [AutomationProjects.automated] with a third point on the drums' volume, half way up at beat 4. */
    private fun threePoints(): Project = AutomationProjects.automated().with(volume, 0.0 to 0.25f, 4.0 to 0.5f, 8.0 to 0.75f)

    /** [threePoints] with both stretches bent as [BOWED]. */
    private fun bowed(): Project = AutomationProjects.automated().with(volume, 0.0 to 0.25f, 4.0 to 0.5f, 8.0 to 0.75f, bend = BOWED)

    /** Five points on the drums' volume, a rise and a fall two beats apart, each of the four stretches with a bend: [BOWED], [SAGGED] and again. */
    private fun bentFive(): Project {
        val straight = AutomationProjects.automated().with(volume, 0.0 to 0.25f, 2.0 to 0.5f, 4.0 to 0.75f, 6.0 to 0.5f, 8.0 to 0.25f)
        val curve = checkNotNull(straight.automation(volume))
        val bends = listOf(BOWED, SAGGED, BOWED, SAGGED, null)
        return straight.withAutomation(volume, curve.copy(points = curve.points.mapIndexed { index, point -> point.copy(bend = bends[index]) }.toPersistentList()))
    }

    /** A ride of the drums' volume in decibels: its third point a decibel above the fader's last figure, its second stretch bent. */
    private fun ride(): Project = AutomationProjects.automated().withAutomation(
        volume,
        AutomationCurve(on = true, points = persistentListOf(point(0.0, -6f), AutomationPoint(Beats(2.0), -12f, BOWED), point(4.0, FOOT + 1f), point(8.0, -20f))),
    )

    /** Six points on the drums' volume in decibels, the four in the middle a beat apart. */
    private fun sixPoints(): Project = AutomationProjects.automated().withAutomation(
        volume,
        AutomationCurve(on = true, points = persistentListOf(point(0.0, -20f), point(2.0, -10f), point(3.0, -12f), point(4.0, -6f), point(5.0, -9f), point(10.0, -20f))),
    )

    private companion object {
        /** One tick of the recording mirror, after which the session's state carries the count-in. */
        const val TAKE_STARTS_MS = 101L
        const val SAMPLE_RATE = 48_000
        const val SECONDS_PER_MINUTE = 60.0

        /** How near a place counts as the place asked for, in beats. */
        const val PLACE = 1e-6

        /** How long after the last step of the point bar a run of them ends. */
        const val STEP_RUN_MS = 500L

        /** One step of a volume (spec FR-024), in dB. */
        const val HALF_A_DECIBEL = 0.5f

        /** How near a value counts as the value expected, in the setting's unit. */
        const val VALUE = 1e-4f

        /** The foot of a volume's range that still sounds: the fader's last figure, in dB. A step below it is silence. */
        const val FOOT = -60f

        /** A stretch that leaves its first point fast and comes to its second slowly, and one that does the reverse. */
        val BOWED = Bend(0.5f, 0.9f)
        val SAGGED = Bend(0.5f, 0.2f)
    }

    // --- The master's lane (contracts/automation-ui.md §9, §11; spec FR-005, FR-006, FR-009, FR-010) ----------------------

    /** The lanes the store holds open for the open project, in the order they were opened. */
    private fun Bed.lanes(): List<RackTarget> = store.state(project()).lanes

    /**
     * Spec FR-009: "Master automation" opens the master's lane, on the master volume the first time, and the same
     * command, which the overflow words "Hide master automation" by then, closes it. A track's lane that is open
     * beside it stays as it is, and neither opening nor closing is an edit.
     */
    @Test
    fun showMasterOpensTheMastersLaneAndClosesItWhenItIsOpen() = test { bed ->
        val before = bed.project()
        val from = bed.t.engine.calls.size

        bed.controller.showMaster()
        val view = store.state(bed.project())
        assertEquals(listOf<RackTarget>(RackTarget.Master), bed.lanes())
        assertEquals(AutomationTarget.MasterVolume, view.settingOf(RackTarget.Master))
        val lane = assertNotNull(AutomationUiMapper.lane(bed.project(), view, RackTarget.Master, Beats.Zero, locked = false), "the master's lane is not mapped while it is open")
        assertEquals(AutomationTarget.MasterVolume, lane.target)
        assertEquals("Master volume", lane.title)
        assertEquals("Master", lane.ownerName)
        assertEquals(bed.project().scale(AutomationTarget.MasterVolume), lane.scale)
        assertEquals(bed.curve(AutomationTarget.MasterVolume), lane.curve)

        bed.controller.showMaster()
        assertTrue(bed.lanes().isEmpty(), "the command did not close the lane it had opened")
        assertNull(AutomationUiMapper.lane(bed.project(), store.state(bed.project()), RackTarget.Master, Beats.Zero, locked = false))

        bed.controller.openLane(drums)
        bed.controller.showMaster()
        assertEquals(listOf(drums, RackTarget.Master), bed.lanes(), "beside a track's lane")
        bed.controller.showMaster()
        assertEquals(listOf<RackTarget>(drums), bed.lanes(), "the track's lane stays open")

        assertSame(before, bed.project(), "showing and hiding the master's lane is no edit")
        assertEquals(emptyList(), bed.t.engine.calls.drop(from), "and nothing of it reaches the engine")
    }

    /** Spec FR-009, FR-062: opened again, the master's lane is on the setting it showed last, as a track's is. */
    @Test
    fun theMastersLaneOpensAgainOnTheSettingItShowedLast() = test { bed ->
        bed.controller.showMaster()
        bed.controller.chooseSetting(RackTarget.Master, AutomationProjects.reverbMix)
        assertEquals(AutomationProjects.reverbMix, store.state(bed.project()).settingOf(RackTarget.Master))

        bed.controller.showMaster()
        assertTrue(bed.lanes().isEmpty())
        bed.controller.showMaster()

        assertEquals(listOf<RackTarget>(RackTarget.Master), bed.lanes())
        val lane = assertNotNull(AutomationUiMapper.lane(bed.project(), store.state(bed.project()), RackTarget.Master, Beats.Zero, locked = false))
        assertEquals(AutomationProjects.reverbMix, lane.target)
        assertEquals("Reverb · Mix", lane.title)
    }

    /** Spec FR-006: the master's lane is offered in a project without tracks. */
    @Test
    fun showMasterOpensTheMastersLaneInAProjectWithoutTracks() = test(AutomationProjects.mix("bare").copy(tracks = persistentListOf())) { bed ->
        assertTrue(bed.project().tracks.isEmpty(), "the case's own ground: the project holds a track")

        bed.controller.showMaster()

        assertEquals(listOf<RackTarget>(RackTarget.Master), bed.lanes())
        val lane = assertNotNull(AutomationUiMapper.lane(bed.project(), store.state(bed.project()), RackTarget.Master, Beats.Zero, locked = false))
        assertEquals(AutomationTarget.MasterVolume, lane.target)
        assertNull(lane.curve, "the master volume of a new mix has no curve")

        bed.controller.showMaster()
        assertTrue(bed.lanes().isEmpty())
    }

    /**
     * Spec FR-005: in a window that takes one lane at a time the master's lane is a lane as a track's is. Opening it
     * closes the track's, opening a track's closes it, and the command then finds it closed and opens it.
     */
    @Test
    fun inAWindowOfOneLaneTheMastersLaneAndATracksCloseEachOther() = test { bed ->
        store.takeOneLane(true)
        bed.controller.openLane(drums)

        bed.controller.showMaster()
        assertEquals(listOf<RackTarget>(RackTarget.Master), bed.lanes(), "the master's lane closed the track's")

        bed.controller.openLane(drums)
        assertEquals(listOf<RackTarget>(drums), bed.lanes(), "the track's lane closed the master's")

        bed.controller.showMaster()
        assertEquals(listOf<RackTarget>(RackTarget.Master), bed.lanes(), "the master's lane, which the window had closed, was not opened again")
    }

    /**
     * Spec FR-010: "Show automation" of the master's fader, of the transport bar's slider and of a knob of the
     * master's rack leaves a request whose row is the Master row. Timeline opens the lane when it acts on the request;
     * the command opens nothing and edits nothing.
     */
    @Test
    fun showOfAMastersSettingLeavesARequestForTheMasterRow() = test { bed ->
        val before = bed.project()
        val from = bed.t.engine.calls.size

        bed.controller.show(AutomationTarget.MasterVolume)
        val request = assertNotNull(store.state(bed.project()).request, "the master volume was not asked for")
        assertEquals(ShowRequest(AutomationTarget.MasterVolume), request)
        assertEquals(RackTarget.Master, request.target.owner)
        assertTrue(bed.lanes().isEmpty(), "Timeline opens the lane when it acts on the request")

        bed.controller.show(AutomationProjects.reverbMix)
        assertEquals(ShowRequest(AutomationProjects.reverbMix), store.state(bed.project()).request)
        assertEquals(RackTarget.Master, AutomationProjects.reverbMix.owner)

        assertSame(before, bed.project())
        assertEquals(emptyList(), bed.t.engine.calls.drop(from))
    }

    /** Contracts/automation-ui.md §11: the overflow's entry is given the command among the callbacks. */
    @Test
    fun theOverflowsCallbackReachesShowMaster() = test { bed ->
        bed.controller.callbacks.onShowMaster()
        assertEquals(listOf<RackTarget>(RackTarget.Master), bed.lanes())
        bed.controller.callbacks.onShowMaster()
        assertTrue(bed.lanes().isEmpty())
    }
}
