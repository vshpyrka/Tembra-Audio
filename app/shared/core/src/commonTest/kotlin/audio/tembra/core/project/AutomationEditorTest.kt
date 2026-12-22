package audio.tembra.core.project

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationFixture
import audio.tembra.core.automation.AutomationFixture.compressor
import audio.tembra.core.automation.AutomationFixture.curve
import audio.tembra.core.automation.AutomationFixture.delay
import audio.tembra.core.automation.AutomationFixture.eq
import audio.tembra.core.automation.AutomationFixture.kept
import audio.tembra.core.automation.AutomationFixture.knob
import audio.tembra.core.automation.AutomationFixture.later
import audio.tembra.core.automation.AutomationFixture.master
import audio.tembra.core.automation.AutomationFixture.pan1
import audio.tembra.core.automation.AutomationFixture.point
import audio.tembra.core.automation.AutomationFixture.reverb
import audio.tembra.core.automation.AutomationFixture.track1
import audio.tembra.core.automation.AutomationFixture.track2
import audio.tembra.core.automation.AutomationFixture.volume1
import audio.tembra.core.automation.AutomationSplice
import audio.tembra.core.automation.EffectAutomation
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.AutomationWrite
import audio.tembra.core.automation.MasterAutomation
import audio.tembra.core.automation.PanScale
import audio.tembra.core.automation.TrackAutomation
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.hasAutomation
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The seven edits of a curve (feature 015, spec FR-019 to FR-030, FR-042, FR-044; data-model.md §1.7, §1.8): each
 * with its result, its undo and its redo through [EditHistory], and every refusal.
 */
class AutomationEditorTest {

    private val project = AutomationFixture.project()
    private val unknownTrack = TrackId("track-9")
    private val ratio = knob(compressor, "ratio")

    private fun applied(project: Project, edit: ProjectEdit): Project = assertIs<EditResult.Applied>(ProjectEditor.apply(project, edit), "$edit").project

    private fun rejection(project: Project, edit: ProjectEdit): EditRejection = assertIs<EditResult.Rejected>(ProjectEditor.apply(project, edit), "$edit").reason

    private fun points(vararg points: AutomationPoint) = points.toList().toPersistentList()

    /** The edit applies, undo gives the project back as it was and redo the result again. */
    private fun step(before: Project, edit: ProjectEdit): Project {
        val after = applied(before, edit)
        val history = EditHistory.start(before).push(after)
        assertEquals(before, history.undo().present, "undo of $edit")
        assertEquals(after, history.undo().redo().present, "redo of $edit")
        return after
    }

    private fun with(target: AutomationTarget, curve: AutomationCurve, project: Project = this.project): Project = project.withAutomation(target, curve)

    // --- AddAutomationPoint -----------------------------------------------------------------------------------------------

    @Test
    fun theFirstPointMakesACurveThatIsOnAtTheSettingsStoredValue() {
        val gained = applied(project, SetGain(track1, GainDb(-4.5f)))
        val after = step(gained, AddAutomationPoint(volume1, Beats(8.0)))
        assertEquals(curve(point(8.0, -4.5f)), after.automation(volume1))
        assertEquals(curve(point(0.0, 80f)), step(project, AddAutomationPoint(master, Beats.Zero)).automation(master))
        assertEquals(curve(point(2.0, 4f)), step(project, AddAutomationPoint(ratio, Beats(2.0))).automation(ratio))
        val time = knob(delay, "timeMs", rack = RackTarget.Track(track2))
        assertEquals(curve(point(2.0, 350f)), step(project, AddAutomationPoint(time, Beats(2.0))).automation(time), "a setting its effect is not using can still be given a curve")
    }

    @Test
    fun aPointIsAddedWithTheLinesValueThere() {
        val line = with(pan1, curve(point(4.0, -40f), point(8.0, 40f), point(12.0, 40f), on = false))
        val at6 = assertNotNull(line.automation(pan1)).valueAt(Beats(6.0), PanScale)
        assertEquals(0f, at6, 0.001f)
        assertEquals(curve(point(4.0, -40f), point(6.0, at6), point(8.0, 40f), point(12.0, 40f), on = false), step(line, AddAutomationPoint(pan1, Beats(6.0))).automation(pan1), "the switch stays as it is")
        assertEquals(curve(point(1.0, -40f), point(4.0, -40f), point(8.0, 40f), point(12.0, 40f), on = false), step(line, AddAutomationPoint(pan1, Beats(1.0))).automation(pan1))
        assertEquals(curve(point(4.0, -40f), point(8.0, 40f), point(12.0, 40f), point(20.0, 40f), on = false), step(line, AddAutomationPoint(pan1, Beats(20.0))).automation(pan1))
        assertEquals(curve(point(4.0, -40f), point(8.0, 40f), point(10.0, 40f), point(12.0, 40f), on = false), step(line, AddAutomationPoint(pan1, Beats(10.0))).automation(pan1))
    }

    @Test
    fun aPointAddedOnABentStretchLeavesEveryValueUnchanged() {
        val bend = Bend(0.9f, 0.1f)
        val bent = with(pan1, curve(point(0.0, -100f, bend), point(16.0, 100f)))
        val before = assertNotNull(bent.automation(pan1))
        for (place in listOf(1.0, 4.0, 8.0, 13.5)) {
            val after = assertNotNull(step(bent, AddAutomationPoint(pan1, Beats(place))).automation(pan1))
            assertEquals(3, after.points.size)
            assertEquals(before.valueAt(Beats(place), PanScale), after.points[1].value)
            val (left, right) = bend.split((place / 16.0).toFloat())
            assertEquals(left, after.points[0].bend, "at $place")
            assertEquals(right, after.points[1].bend, "at $place")
            assertNull(after.points[2].bend)
            var at = 0.0
            while (at <= 16.0) {
                val was = before.valueAt(Beats(at), PanScale)
                val now = after.valueAt(Beats(at), PanScale)
                assertTrue(abs(was - now) < 0.02f, "a point at $place moved the value at $at from $was to $now")
                at += 0.125
            }
        }
    }

    @Test
    fun aPointAddedBesideAPointIsTheLaterOfTheTwo() {
        val bent = with(pan1, curve(point(0.0, -100f, Bend(0f, 1f)), point(8.0, 0f, Bend(1f, 0f)), point(16.0, 100f)))
        val after = assertNotNull(step(bent, AddAutomationPoint(pan1, Beats(8.0))).automation(pan1))
        assertEquals(curve(point(0.0, -100f, Bend(0f, 1f)), point(8.0, 0f), point(8.0, 0f, Bend(1f, 0f)), point(16.0, 100f)), after, "the stretch after the place keeps its bend")
        assertEquals(EditRejection.AutomationOutOfRange, rejection(with(pan1, after), AddAutomationPoint(pan1, Beats(8.0))), "a third point at one place")
    }

    @Test
    fun aFullCurveTakesNoMorePoints() {
        val full = with(pan1, AutomationCurve(true, List(AutomationCurve.MAX_POINTS) { point(it.toDouble(), 0f) }.toPersistentList()))
        assertEquals(EditRejection.AutomationPointLimit, rejection(full, AddAutomationPoint(pan1, Beats(0.5))))
        val almost = with(pan1, AutomationCurve(true, List(AutomationCurve.MAX_POINTS - 1) { point(it.toDouble(), 0f) }.toPersistentList()))
        assertEquals(AutomationCurve.MAX_POINTS, applied(almost, AddAutomationPoint(pan1, Beats(0.5))).automation(pan1)?.points?.size)
    }

    @Test
    fun aPointIsNotAddedBeforeTheStartOrNowhere() {
        for (place in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertEquals(EditRejection.AutomationOutOfRange, rejection(project, AddAutomationPoint(pan1, Beats(place))), "$place")
        }
    }

    // --- MoveAutomationPoints ---------------------------------------------------------------------------------------------

    @Test
    fun thePointsFromFirstOnAreReplacedByAsManyGivenOnes() {
        val line = with(pan1, curve(point(0.0, 0f), point(4.0, 10f, Bend(0f, 1f)), point(8.0, 20f), point(12.0, 30f)))
        val moved = step(line, MoveAutomationPoints(pan1, first = 1, points = points(point(5.0, -10f, Bend(0f, 1f)), point(7.0, 25f))))
        assertEquals(curve(point(0.0, 0f), point(5.0, -10f, Bend(0f, 1f)), point(7.0, 25f), point(12.0, 30f)), moved.automation(pan1))
        val one = step(line, MoveAutomationPoints(pan1, first = 3, points = points(point(16.0, -30f))))
        assertEquals(curve(point(0.0, 0f), point(4.0, 10f, Bend(0f, 1f)), point(8.0, 20f), point(16.0, -30f)), one.automation(pan1))
        val onto = step(line, MoveAutomationPoints(pan1, first = 2, points = points(point(4.0, 20f))))
        assertEquals(listOf(0.0, 4.0, 4.0, 12.0), onto.automation(pan1)?.points?.map { it.beats.value }, "a point may rest on its neighbour's place")
    }

    @Test
    fun aMoveThatChangesNothingIsNoStep() {
        val line = with(pan1, curve(point(0.0, 0f), point(4.0, 10f)))
        assertSame(line, applied(line, MoveAutomationPoints(pan1, first = 1, points = points(point(4.0, 10f)))))
    }

    @Test
    fun aMovedPointKeepsTheCurvesRules() {
        val line = with(pan1, curve(point(0.0, 0f), point(4.0, 10f), point(4.0, 20f), point(12.0, 30f)))
        val refused = mapOf(
            "before its earlier neighbour" to MoveAutomationPoints(pan1, 3, points(point(3.0, 30f))),
            "after its later neighbour" to MoveAutomationPoints(pan1, 0, points(point(5.0, 0f))),
            "a third point at one place" to MoveAutomationPoints(pan1, 3, points(point(4.0, 30f))),
            "the given points out of order" to MoveAutomationPoints(pan1, 2, points(point(9.0, 20f), point(8.0, 30f))),
            "a value above the range" to MoveAutomationPoints(pan1, 3, points(point(12.0, 100.5f))),
            "a value that is no number" to MoveAutomationPoints(pan1, 3, points(point(12.0, Float.NaN))),
            "a place before the start" to MoveAutomationPoints(pan1, 0, points(point(-1.0, 0f))),
            "points the curve does not have" to MoveAutomationPoints(pan1, 3, points(point(12.0, 30f), point(13.0, 30f))),
            "a first point before the curve" to MoveAutomationPoints(pan1, -1, points(point(0.0, 0f))),
            "no points" to MoveAutomationPoints(pan1, 1, points()),
        )
        for ((what, edit) in refused) assertEquals(EditRejection.AutomationOutOfRange, rejection(line, edit), what)
    }

    @Test
    fun aMovedLastPointCarriesNoBendAndAStraightBendIsNotStored() {
        val line = with(pan1, curve(point(0.0, 0f), point(4.0, 10f)))
        val moved = applied(line, MoveAutomationPoints(pan1, 0, points(point(1.0, 5f, Bend.Straight), point(6.0, 20f, Bend(0f, 1f)))))
        assertEquals(curve(point(1.0, 5f), point(6.0, 20f)), moved.automation(pan1))
    }

    // --- RemoveAutomationPoints -------------------------------------------------------------------------------------------

    @Test
    fun removedPointsLeaveAStraightLineAcrossTheGap() {
        val line = with(pan1, curve(point(0.0, 0f, Bend(0f, 1f)), point(4.0, 10f, Bend(1f, 0f)), point(8.0, 20f, Bend(0f, 0f)), point(12.0, 30f)))
        assertEquals(curve(point(0.0, 0f), point(12.0, 30f)), step(line, RemoveAutomationPoints(pan1, first = 1, count = 2, at = Beats.Zero)).automation(pan1))
        assertEquals(curve(point(4.0, 10f, Bend(1f, 0f)), point(8.0, 20f, Bend(0f, 0f)), point(12.0, 30f)), step(line, RemoveAutomationPoints(pan1, 0, 1, Beats.Zero)).automation(pan1))
        assertEquals(curve(point(0.0, 0f, Bend(0f, 1f)), point(4.0, 10f, Bend(1f, 0f)), point(8.0, 20f)), step(line, RemoveAutomationPoints(pan1, 3, 1, Beats.Zero)).automation(pan1))
    }

    @Test
    fun theLastPointRemovedRemovesTheCurveAndTheSettingKeepsTheValueItHadAtThePlayhead() {
        val line = with(pan1, curve(point(0.0, -40f), point(8.0, 40f)))
        val after = step(line, RemoveAutomationPoints(pan1, 0, 2, at = Beats(6.0)))
        assertNull(after.automation(pan1))
        assertNull(after.tracks[0].automation, "no empty holder is left")
        assertEquals(Pan(20), after.tracks[0].pan)
        // A curve that was off played nothing: the stored value stays.
        val off = with(pan1, curve(point(0.0, -40f), point(8.0, 40f), on = false))
        assertEquals(Pan.Centre, step(off, RemoveAutomationPoints(pan1, 0, 2, at = Beats(6.0))).tracks[0].pan)
        // A gain and an effect's setting keep the number; a pan and the master volume take the nearest whole one.
        val fade = with(volume1, curve(point(0.0, -12f), point(8.0, 0f)))
        // An even move of the fader: between the taper's knots at −12 and 0 dB that is even in dB too.
        assertEquals(-2.25f, assertNotNull(step(fade, RemoveAutomationPoints(volume1, 0, 2, at = Beats(6.5))).plain(volume1)), 0.01f)
        val masterFade = with(master, curve(point(0.0, 80f), point(8.0, 75f)))
        assertEquals(Percent(77), step(masterFade, RemoveAutomationPoints(master, 0, 2, at = Beats(4.4))).masterVolume)
    }

    @Test
    fun pointsTheCurveDoesNotHaveAreNotRemoved() {
        val line = with(pan1, curve(point(0.0, 0f), point(4.0, 10f)))
        for (edit in listOf(RemoveAutomationPoints(pan1, 1, 2, Beats.Zero), RemoveAutomationPoints(pan1, -1, 1, Beats.Zero), RemoveAutomationPoints(pan1, 0, 0, Beats.Zero), RemoveAutomationPoints(pan1, 2, 1, Beats.Zero))) {
            assertEquals(EditRejection.AutomationOutOfRange, rejection(line, edit), "$edit")
        }
    }

    // --- SetAutomationBend ------------------------------------------------------------------------------------------------

    @Test
    fun aBendShapesTheStretchAfterItsPoint() {
        val line = with(pan1, curve(point(0.0, 0f), point(4.0, 10f), point(8.0, 20f)))
        val bent = step(line, SetAutomationBend(pan1, index = 1, bend = Bend(0.5f, 0.9f)))
        assertEquals(curve(point(0.0, 0f), point(4.0, 10f, Bend(0.5f, 0.9f)), point(8.0, 20f)), bent.automation(pan1))
        assertEquals(line, step(bent, SetAutomationBend(pan1, 1, null)), "\"Make straight\"")
        assertEquals(line, applied(bent, SetAutomationBend(pan1, 1, Bend.Straight)), "the straight bend is stored as none")
        assertSame(line, applied(line, SetAutomationBend(pan1, 0, Bend(0.5f, 0.5f))), "and changes nothing where there is none")
        assertSame(bent, applied(bent, SetAutomationBend(pan1, 1, Bend(0.5f, 0.9f))))
    }

    @Test
    fun onlyAStretchOfTheCurveCanBeBent() {
        val line = with(pan1, curve(point(0.0, 0f), point(4.0, 10f), point(8.0, 20f)))
        for (index in listOf(-1, 2, 3)) assertEquals(EditRejection.AutomationOutOfRange, rejection(line, SetAutomationBend(pan1, index, Bend(0f, 1f))), "index $index: the last point has no stretch after it")
        // A bend outside the unit square cannot be made at all: `Bend` refuses it (BendTest).
    }

    // --- SetAutomationOn, ClearAutomation -----------------------------------------------------------------------------------

    @Test
    fun goingOffTheStoredValueBecomesTheCurvesValueAtThePlayhead() {
        val line = with(pan1, curve(point(0.0, -40f), point(8.0, 40f)))
        val off = step(line, SetAutomationOn(pan1, on = false, at = Beats(2.0)))
        assertEquals(curve(point(0.0, -40f), point(8.0, 40f), on = false), off.automation(pan1), "the curve is kept")
        assertEquals(Pan(-20), off.tracks[0].pan)
        val on = step(off, SetAutomationOn(pan1, on = true, at = Beats(6.0)))
        assertEquals(curve(point(0.0, -40f), point(8.0, 40f)), on.automation(pan1))
        assertEquals(Pan(-20), on.tracks[0].pan, "going on leaves the stored value")
        assertSame(on, applied(on, SetAutomationOn(pan1, on = true, at = Beats.Zero)), "a switch that is there already is no step")
        val knob = with(ratio, curve(point(0.0, 2f), point(8.0, 2f, Bend(0f, 1f)), point(16.0, 10f)))
        assertEquals(2f, step(knob, SetAutomationOn(ratio, false, Beats(4.0))).plain(ratio))
    }

    @Test
    fun clearingRemovesTheCurveAndKeepsTheValueItHadAtThePlayhead() {
        val line = with(master, curve(point(0.0, 80f), point(8.0, 40f)))
        val cleared = step(line, ClearAutomation(master, at = Beats(2.0)))
        assertNull(cleared.masterAutomation)
        assertEquals(Percent(70), cleared.masterVolume)
        val off = with(master, curve(point(0.0, 80f), point(8.0, 40f), on = false))
        assertEquals(project, step(off, ClearAutomation(master, at = Beats(2.0))), "a curve that was off leaves the stored value")
        assertEquals(Percent(80), step(line, ClearAutomation(master, at = Beats(Double.NaN))).masterVolume, "a playhead that is no number reads as the start")
    }

    // --- RecordAutomation -------------------------------------------------------------------------------------------------

    @Test
    fun aPassSplicesEachWriteInOrderAndLeavesTheCurvesOn() {
        val before = with(pan1, curve(point(0.0, 0f), point(32.0, 0f), on = false))
        val pass = RecordAutomation(
            persistentListOf(
                AutomationWrite(pan1, Beats(8.0), Beats(12.0), points(point(8.0, 0f), point(10.0, 80f), point(12.0, 0f))),
                AutomationWrite(volume1, Beats(4.0), Beats(6.0), points(point(4.0, -3f), point(6.0, -9f))),
                AutomationWrite(pan1, Beats(9.0), Beats(11.0), points(point(9.0, 40f), point(10.0, -80f), point(11.0, 40f))),
            ),
        )
        val after = step(before, pass)
        val first = AutomationSplice.apply(before.automation(pan1), 0f, pass.writes[0], PanScale)
        val second = AutomationSplice.apply(first, 0f, pass.writes[2], PanScale)
        assertEquals(second, after.automation(pan1), "the second write on a setting is fitted into what the first left")
        assertEquals(listOf(0.0, 8.0, 9.0, 10.0, 11.0, 12.0, 32.0), after.automation(pan1)?.points?.map { it.beats.value }?.distinct())
        assertTrue(assertNotNull(after.automation(pan1)).on, "a written curve is on afterwards")
        assertEquals(curve(point(4.0, 0f), point(4.0, -3f), point(6.0, -9f)), after.automation(volume1), "a setting without a curve gains one that holds its stored value before the pass")
        assertSame(before, applied(before, RecordAutomation(persistentListOf())), "a pass that wrote nothing is no step")
    }

    @Test
    fun aPassThatBreaksARuleIsRefusedWhole() {
        val good = AutomationWrite(volume1, Beats(4.0), Beats(6.0), points(point(4.0, -3f), point(6.0, -9f)))
        val outOfRange = AutomationWrite(pan1, Beats(4.0), Beats(6.0), points(point(4.0, 0f), point(6.0, 250f)))
        val outOfOrder = AutomationWrite(pan1, Beats(4.0), Beats(6.0), points(point(4.0, 0f), point(3.0, 20f)))
        assertEquals(EditRejection.AutomationOutOfRange, rejection(project, RecordAutomation(persistentListOf(good, outOfRange))))
        assertEquals(EditRejection.AutomationOutOfRange, rejection(project, RecordAutomation(persistentListOf(outOfOrder))))
        assertEquals(EditRejection.UnknownTrack(unknownTrack), rejection(project, RecordAutomation(persistentListOf(good, good.copy(target = AutomationTarget.TrackPan(unknownTrack))))))
        val nearlyFull = with(pan1, AutomationCurve(true, List(AutomationCurve.MAX_POINTS - 1) { point(it.toDouble(), 0f) }.toPersistentList()))
        val twoMore = AutomationWrite(pan1, Beats(0.25), Beats(0.75), points(point(0.25, 10f), point(0.75, 0f)))
        assertEquals(EditRejection.AutomationPointLimit, rejection(nearlyFull, RecordAutomation(persistentListOf(twoMore))))
        val oneMore = AutomationWrite(pan1, Beats(0.25), Beats(0.75), points(point(0.25, 0f)))
        assertEquals(AutomationCurve.MAX_POINTS, applied(nearlyFull, RecordAutomation(persistentListOf(oneMore))).automation(pan1)?.points?.size)
    }

    // --- Refusals every edit shares -----------------------------------------------------------------------------------------

    private fun everyEdit(target: AutomationTarget): List<ProjectEdit> = listOf(
        AddAutomationPoint(target, Beats(1.0)),
        MoveAutomationPoints(target, 0, points(point(1.0, 0f))),
        RemoveAutomationPoints(target, 0, 1, Beats.Zero),
        SetAutomationBend(target, 0, Bend(0f, 1f)),
        SetAutomationOn(target, false, Beats.Zero),
        ClearAutomation(target, Beats.Zero),
        RecordAutomation(persistentListOf(AutomationWrite(target, Beats(1.0), Beats(2.0), points(point(1.0, 0f))))),
    )

    @Test
    fun anUnknownTrackOrEffectIsRefusedAsAnyEditOfItIs() {
        for (edit in everyEdit(AutomationTarget.TrackVolume(unknownTrack)) + everyEdit(AutomationTarget.TrackPan(unknownTrack)) + everyEdit(knob(eq, "gain", 1, rack = RackTarget.Track(unknownTrack)))) {
            assertEquals(EditRejection.UnknownTrack(unknownTrack), rejection(project, edit), "$edit")
        }
        val gone = EffectId("fx-gone")
        for (edit in everyEdit(knob(gone, "gain", 1)) + everyEdit(knob(gone, "mix", rack = RackTarget.Master))) {
            assertEquals(EditRejection.UnknownEffect(gone), rejection(project, edit), "$edit")
        }
        for (edit in everyEdit(knob(eq, "gain", 1, rack = RackTarget.Master))) assertEquals(EditRejection.UnknownEffect(eq), rejection(project, edit), "the effect is in another rack")
    }

    @Test
    fun aSettingThatCannotFollowACurveIsRefused() {
        val notSettings = listOf(knob(eq, "gain"), knob(eq, "type", 1), knob(eq, "gain", 4), knob(compressor, "gain", 1), knob(compressor, "mix"), knob(later, "amount"), knob(reverb, "sync", rack = RackTarget.Master))
        for (target in notSettings) {
            for (edit in everyEdit(target)) assertEquals(EditRejection.UnknownAutomationSetting, rejection(project, edit), "$edit")
        }
    }

    @Test
    fun anEditOfACurveNeedsACurve() {
        for (target in listOf(volume1, pan1, master, ratio)) {
            for (edit in everyEdit(target).filterNot { it is AddAutomationPoint || it is RecordAutomation }) {
                assertEquals(EditRejection.NoAutomation, rejection(project, edit), "$edit")
            }
        }
    }

    // --- Holders ------------------------------------------------------------------------------------------------------------

    @Test
    fun aHolderIsNeverEmptyAndKeptObjectsAreNeverChanged() {
        val objects = persistentListOf(kept("width"), kept("air"))
        val held = project.copy(
            masterAutomation = MasterAutomation(kept = objects),
            tracks = project.tracks.replacingAt(0, project.tracks[0].copy(automation = TrackAutomation(kept = objects)))
                .replacingAt(1, project.tracks[1].let { track -> track.copy(effects = track.effects.copy(chain = track.effects.chain.replacingAt(0, track.effects.chain[0].copy(automation = EffectAutomation(kept = objects))))) }),
        )
        val time = knob(delay, "timeMs", rack = RackTarget.Track(track2))
        var edited = held
        for (target in listOf(volume1, pan1, master, time)) {
            edited = applied(edited, AddAutomationPoint(target, Beats(4.0)))
            edited = applied(edited, AddAutomationPoint(target, Beats(8.0)))
            edited = applied(edited, SetAutomationOn(target, false, Beats.Zero))
        }
        assertEquals(objects, edited.tracks[0].automation?.kept)
        assertEquals(objects, edited.masterAutomation?.kept)
        assertEquals(objects, edited.tracks[1].effects.chain[0].automation.kept)
        for (target in listOf(volume1, pan1, master, time)) edited = applied(edited, ClearAutomation(target, Beats.Zero))
        assertEquals(held, edited, "the kept objects stay and nothing else does")

        var emptied = project
        for (target in listOf(volume1, pan1, master, time, ratio)) emptied = applied(applied(emptied, AddAutomationPoint(target, Beats(4.0))), RemoveAutomationPoints(target, 0, 1, Beats.Zero))
        assertEquals(project, emptied)
        assertFalse(emptied.hasAutomation)
        assertNull(emptied.tracks[0].automation)
        assertNull(emptied.masterAutomation)
        assertTrue(emptied.tracks[0].effects.chain.all { it.automation === EffectAutomation.None })
    }

    // --- What other edits do to curves --------------------------------------------------------------------------------------

    private fun automated(): Project {
        var filled = project
        for (target in listOf(volume1, pan1, master, ratio, knob(eq, "gain", 2), knob(delay, "feedback", rack = RackTarget.Track(track2)), knob(reverb, "mix", rack = RackTarget.Master))) {
            filled = applied(applied(filled, AddAutomationPoint(target, Beats(2.0))), AddAutomationPoint(target, Beats(6.0)))
        }
        return filled
    }

    @Test
    fun aDeletedTrackAndARemovedEffectTakeTheirCurvesAndUndoBringsThemBack() {
        val filled = automated()
        val without = step(filled, DeleteTrack(track1))
        assertNull(without.automation(volume1))
        assertNull(without.automation(ratio))
        assertNotNull(without.automation(master), "the other curves stay")
        assertNotNull(without.automation(knob(delay, "feedback", rack = RackTarget.Track(track2))))
        val removed = step(filled, RemoveEffect(RackTarget.Track(track1), compressor))
        assertNull(removed.automation(ratio))
        assertEquals(filled.automation(knob(eq, "gain", 2)), removed.automation(knob(eq, "gain", 2)))
        assertEquals(filled.automation(volume1), removed.automation(volume1))
        val masterRemoved = step(filled, RemoveEffect(RackTarget.Master, reverb))
        assertNull(masterRemoved.automation(knob(reverb, "mix", rack = RackTarget.Master)))
        assertEquals(filled.automation(master), masterRemoved.automation(master))
    }

    @Test
    fun movesAndSwitchesLeaveEveryCurveAsItIs() {
        val filled = automated()
        val edits = listOf(
            MoveEffect(RackTarget.Track(track1), eq, MoveDirection.Down),
            SetEffectOn(RackTarget.Track(track1), compressor, on = false),
            SetRackOn(RackTarget.Track(track1), on = false),
            SetRackOn(RackTarget.Master, on = false),
            SetMuted(track1, true),
            SetSoloed(track2, true),
            MoveTrack(track1, MoveDirection.Down),
            RenameTrack(track1, "Lead"),
        )
        val targets = listOf(volume1, pan1, master, ratio, knob(eq, "gain", 2), knob(delay, "feedback", rack = RackTarget.Track(track2)), knob(reverb, "mix", rack = RackTarget.Master))
        for (edit in edits) {
            val after = step(filled, edit)
            for (target in targets) assertSame(filled.automation(target), after.automation(target), "$edit changed $target")
        }
    }
}
