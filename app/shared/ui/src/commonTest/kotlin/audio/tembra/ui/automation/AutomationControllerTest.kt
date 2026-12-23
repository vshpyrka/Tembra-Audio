package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.GridSize
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Project
import audio.tembra.core.project.SetGain
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.session.AutomationProjects
import audio.tembra.ui.session.AutomationProjects.with
import audio.tembra.ui.session.DrumsTestSession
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
 * calls: one edit is one `setAutomation` of that curve.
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
    private val store = AutomationViewStore()
    private val reported = mutableListOf<AutomationNotice>()
    private var grid = PointGrid()

    private class Bed(val t: DrumsTestSession, val controller: AutomationController) {
        fun project(): Project = checkNotNull(t.session.state.value.project)
        fun curve(target: AutomationTarget): AutomationCurve? = project().automation(target)
        fun places(target: AutomationTarget): List<Double> = curve(target)?.points.orEmpty().map { it.beats.value }

        /** The automation calls the engine got from call number [from] on. */
        fun automationCalls(from: Int): List<String> = t.engine.calls.drop(from).filter { it.startsWith("setAutomation") }
    }

    private fun test(project: Project = AutomationProjects.automated(), block: suspend TestScope.(Bed) -> Unit) = runTest(dispatcher) {
        val t = DrumsTestSession(dispatcher, project, armed = store)
        try {
            t.open(this, project)
            block(Bed(t, AutomationController(t.session, store, grid = { grid }, report = { reported += it })))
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
        bed.controller.movePoints(volume, 1, listOf(point(6.0, bed.valueOf(volume, 1))))
        bed.controller.closeLane(drums)
        assertNull(store.state(bed.project()).selection)
        // A move after the lane closed is a step of its own.
        bed.controller.movePoints(volume, 1, listOf(point(7.0, bed.valueOf(volume, 1))))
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
        assertEquals(PointSelection(volume, first = 1), store.state(bed.project()).selection)
        // The new point lies on the line: the curve sounds as it did.
        val scale = checkNotNull(bed.project().scale(volume))
        assertEquals(0.375f, scale.travelOf(checkNotNull(bed.curve(volume)).points[1].value), 1e-4f)

        // With Snap off a point stays where it is put.
        grid = PointGrid(snap = GridSize.Off, fourDp = Beats(0.05))
        bed.controller.addPoint(volume, Beats(5.3))
        assertEquals(listOf(0.0, 2.0, 5.3, 8.0), bed.places(volume))
        assertEquals(PointSelection(volume, first = 2), store.state(bed.project()).selection)
        assertTrue(reported.isEmpty())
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
        assertEquals(PointSelection(keys, first = 0), store.state(bed.project()).selection)
    }

    @Test
    fun besideAPointTheNewOneIsTheLaterOfTheTwoAndAPlaceTwoShareTakesNone() = test { bed ->
        bed.controller.openLane(drums)
        bed.controller.addPoint(volume, Beats(8.0))
        assertEquals(listOf(0.0, 8.0, 8.0), bed.places(volume))
        assertEquals(PointSelection(volume, first = 2), store.state(bed.project()).selection)

        val from = bed.t.mark()
        val before = bed.project()
        bed.controller.addPoint(volume, Beats(8.0))
        runCurrent()
        assertSame(before, bed.project(), "nothing is sent that the editor would refuse")
        assertTrue(bed.automationCalls(from).isEmpty())
        assertEquals(PointSelection(volume, first = 2), store.state(bed.project()).selection)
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
        assertEquals(PointSelection(volume, 0, 2), store.state(bed.project()).selection)

        bed.controller.select(volume, 1, 2)
        bed.controller.select(volume, -1, 1)
        bed.controller.select(volume, 0, 0)
        bed.controller.select(AutomationTarget.TrackPan(AutomationProjects.keys), 0, 1)
        assertEquals(PointSelection(volume, 0, 2), store.state(bed.project()).selection)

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
        bed.controller.movePoints(volume, 1, listOf(touched.copy(beats = Beats(5.4), value = scale.valueAt(0.6f))))
        runCurrent()
        assertEquals(listOf(0.0, 5.0, 8.0), bed.places(volume), "on the grid")
        assertEquals(scale.valueAt(0.6f), bed.valueOf(volume, 1))
        assertEquals(listOf("setAutomation(0,volume,0,0,n=3)"), bed.automationCalls(from))

        // Every move is made from the curve as it was at the touch: past the neighbour it stops at the neighbour's place.
        from = bed.t.mark()
        bed.controller.movePoints(volume, 1, listOf(touched.copy(beats = Beats(9.5))))
        runCurrent()
        assertEquals(listOf(0.0, 8.0, 8.0), bed.places(volume))
        assertEquals(listOf("setAutomation(0,volume,0,0,n=3)"), bed.automationCalls(from))

        bed.controller.movePoints(volume, 1, listOf(touched.copy(beats = Beats(-3.0))))
        assertEquals(listOf(0.0, 0.0, 8.0), bed.places(volume))

        // A value beyond the setting's range is held at its end.
        bed.controller.movePoints(volume, 1, listOf(touched.copy(value = scale.range.endInclusive + 40f)))
        assertEquals(scale.range.endInclusive, bed.valueOf(volume, 1))
        bed.controller.movePoints(volume, 1, listOf(touched.copy(value = scale.range.start - 40f)))
        assertEquals(scale.range.start, bed.valueOf(volume, 1))
        bed.controller.settle()
    }

    @Test
    fun withSnapOffAPointStaysWhereItIsPutAndAGapShortOfAPlaceTwoShare() = test(threePoints().with(volume, 0.0 to 0.25f, 4.0 to 0.5f, 8.0 to 0.75f, 8.0 to 0.25f, 12.0 to 0.25f)) { bed ->
        grid = PointGrid(snap = GridSize.Off, fourDp = Beats(0.125))
        val touched = checkNotNull(bed.curve(volume)).points[1]
        bed.controller.movePoints(volume, 1, listOf(touched.copy(beats = Beats(5.37))))
        assertEquals(5.37, bed.places(volume)[1])
        bed.controller.movePoints(volume, 1, listOf(touched.copy(beats = Beats(9.0))))
        assertEquals(7.875, bed.places(volume)[1], "beat 8 already holds two points")
    }

    @Test
    fun aRunMovesAsOneAndKeepsItsShape() = test(threePoints().with(volume, 0.0 to 0.25f, 2.0 to 0.5f, 3.0 to 0.75f, 8.0 to 0.25f)) { bed ->
        val points = checkNotNull(bed.curve(volume)).points
        val run = listOf(points[1].copy(beats = Beats(9.0)), points[2].copy(beats = Beats(10.0)))
        val from = bed.t.mark()
        bed.controller.movePoints(volume, 1, run)
        runCurrent()
        assertEquals(listOf(0.0, 7.0, 8.0, 8.0), bed.places(volume), "the run stops where its last point meets the neighbour")
        assertEquals(1, bed.automationCalls(from).size)
    }

    @Test
    fun aMoveTheCurveHasNoPointsForIsNotSent() = test { bed ->
        val before = bed.project()
        bed.controller.movePoints(volume, 1, listOf(point(1.0, 0f), point(2.0, 0f)))
        bed.controller.movePoints(volume, -1, listOf(point(1.0, 0f)))
        bed.controller.movePoints(volume, 0, emptyList())
        bed.controller.movePoints(AutomationTarget.TrackPan(AutomationProjects.keys), 0, listOf(point(1.0, 0f)))
        assertSame(before, bed.project())
    }

    @Test
    fun aWholeDragIsOneUndoStep() = test(threePoints()) { bed ->
        val touched = checkNotNull(bed.curve(volume)).points[1]
        for (beats in listOf(4.5, 5.0, 5.5, 6.0)) bed.controller.movePoints(volume, 1, listOf(touched.copy(beats = Beats(beats))))
        bed.controller.settle()

        // The next drag is a step of its own.
        val again = checkNotNull(bed.curve(volume)).points[1]
        for (beats in listOf(6.5, 7.0)) bed.controller.movePoints(volume, 1, listOf(again.copy(beats = Beats(beats))))
        bed.controller.settle()
        assertEquals(listOf(0.0, 7.0, 8.0), bed.places(volume))

        bed.t.session.undo()
        assertEquals(listOf(0.0, 6.0, 8.0), bed.places(volume))
        bed.t.session.undo()
        assertEquals(listOf(0.0, 4.0, 8.0), bed.places(volume))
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
        bed.controller.movePoints(volume, 1, listOf(point(5.0, bed.valueOf(volume, 1))))
        assertSame(before, bed.project())
        assertTrue(reported.isEmpty())

        bed.controller.openLane(drums)
        assertEquals(persistentListOf<RackTarget>(drums), store.state(bed.project()).lanes)
        bed.controller.select(volume, 1, 1)
        assertEquals(PointSelection(volume, 1), store.state(bed.project()).selection)
        bed.controller.setOn(pan, false)
        assertEquals(false, bed.curve(pan)?.on)
        bed.controller.closeLane(drums)
        assertTrue(store.state(bed.project()).lanes.isEmpty())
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
        assertEquals(ShowRequest(AutomationProjects.drive, Beats(2.0), Beats(6.5)), store.state(bed.project()).request)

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
        assertIs<AutomationNotice.Recorded>(bed.t.session.state.value.automationNotice)
        assertFalse(store.isArmed(volume), "the pass disarmed what it wrote, in this store")

        bed.controller.noticeShown()
        assertNull(bed.t.session.state.value.automationNotice)
    }

    /** Two screens are handed a notice; the first that says it shows it takes it down, and the other shows nothing. */
    @Test
    fun aNoticeIsHandedToEveryScreenAsItsWordsAndShownByTheFirstThatTakesIt() = test { bed ->
        val other = AutomationController(bed.t.session, store)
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
        bed.controller.movePoints(volume, 1, listOf(point(5.0, bed.valueOf(volume, 1))))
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
        callbacks.onSelect(volume, 0, 1)
        assertEquals(PointSelection(volume, 0), store.state(bed.project()).selection)
        callbacks.onMovePoints(volume, 1, listOf(point(5.0, bed.valueOf(volume, 1))))
        callbacks.onSettle()
        assertEquals(listOf(0.0, 5.0, 8.0), bed.places(volume))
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
        assertEquals(ShowRequest(volume, Beats(1.0), Beats(2.0)), store.state(bed.project()).request)
        callbacks.onNoticeShown()
        assertNull(bed.t.session.state.value.automationNotice)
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

    /** [AutomationProjects.automated] with a third point on the drums' volume, half way up at beat 4. */
    private fun threePoints(): Project = AutomationProjects.automated().with(volume, 0.0 to 0.25f, 4.0 to 0.5f, 8.0 to 0.75f)

    private companion object {
        /** One tick of the recording mirror, after which the session's state carries the count-in. */
        const val TAKE_STARTS_MS = 101L
        const val SAMPLE_RATE = 48_000
        const val SECONDS_PER_MINUTE = 60.0

        /** How near a place counts as the place asked for, in beats. */
        const val PLACE = 1e-6
    }
}
