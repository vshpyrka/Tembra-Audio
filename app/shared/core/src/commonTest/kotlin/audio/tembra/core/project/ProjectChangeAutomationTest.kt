package audio.tembra.core.project

import audio.tembra.core.automation.AutomationFixture
import audio.tembra.core.automation.AutomationFixture.compressor
import audio.tembra.core.automation.AutomationFixture.curve
import audio.tembra.core.automation.AutomationFixture.delay
import audio.tembra.core.automation.AutomationFixture.drive
import audio.tembra.core.automation.AutomationFixture.eq
import audio.tembra.core.automation.AutomationFixture.knob
import audio.tembra.core.automation.AutomationFixture.master
import audio.tembra.core.automation.AutomationFixture.pan1
import audio.tembra.core.automation.AutomationFixture.point
import audio.tembra.core.automation.AutomationFixture.reverb
import audio.tembra.core.automation.AutomationFixture.track1
import audio.tembra.core.automation.AutomationFixture.track2
import audio.tembra.core.automation.AutomationFixture.volume1
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationWrite
import audio.tembra.core.automation.scale
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.Tempo
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * A step that changed a curve is named by its setting (feature 015, spec FR-030; data-model.md §1.9):
 * `ProjectChange.between` answers `AutomationChanged` before a rack's changes, in a fixed order, and never for a
 * curve that went with its track or its effect.
 */
class ProjectChangeAutomationTest {

    private val project = AutomationFixture.project()
    private val ratio = knob(compressor, "ratio")
    private val eqGain = knob(eq, "gain", 1)
    private val eqWidth = knob(eq, "width", 0)
    private val feedback = knob(delay, "feedback", rack = RackTarget.Track(track2))
    private val volume2 = AutomationTarget.TrackVolume(track2)
    private val reverbMix = knob(reverb, "mix", rack = RackTarget.Master)
    private val tone = knob(drive, "tone", rack = RackTarget.Master)

    /** A two-point curve inside the range of [target]'s setting. */
    private fun line(target: AutomationTarget): AutomationCurve {
        val scale = checkNotNull(project.scale(target))
        return curve(point(0.0, scale.valueAt(0.25f)), point(8.0, scale.valueAt(0.75f)))
    }

    private fun applied(project: Project, edit: ProjectEdit): Project = assertIs<EditResult.Applied>(ProjectEditor.apply(project, edit), "$edit").project

    private fun points(target: AutomationTarget) = ProjectChange.AutomationChanged(target, AutomationChange.Points)

    @Test
    fun aCurveWhereNoneWasOrOtherPointsIsPoints() {
        for (target in listOf(volume1, pan1, master, ratio, feedback, reverbMix)) {
            val added = applied(project, AddAutomationPoint(target, Beats(4.0)))
            assertEquals(points(target), ProjectChange.between(project, added), "the first point of $target")
            val second = applied(added, AddAutomationPoint(target, Beats(8.0)))
            assertEquals(points(target), ProjectChange.between(added, second), "another point of $target")
            val bent = applied(second, SetAutomationBend(target, 0, Bend(0f, 1f)))
            assertEquals(points(target), ProjectChange.between(second, bent), "a bend of $target")
            val removed = applied(bent, RemoveAutomationPoints(target, 1, 1, Beats.Zero))
            assertEquals(points(target), ProjectChange.between(bent, removed), "a point removed of $target")
        }
    }

    @Test
    fun aPassIsPointsEvenWhenItSwitchedTheCurveOn() {
        val off = project.withAutomation(pan1, line(pan1).copy(on = false))
        val pass = applied(off, RecordAutomation(persistentListOf(AutomationWrite(pan1, Beats(2.0), Beats(4.0), persistentListOf(point(2.0, 30f), point(4.0, -30f))))))
        assertEquals(points(pan1), ProjectChange.between(off, pass))
        assertEquals(points(pan1), ProjectChange.between(pass, off), "and its undo")
    }

    @Test
    fun onlyTheSwitchIsSwitched() {
        val on = project.withAutomation(volume1, curve(point(0.0, -6f), point(8.0, 0f)))
        val off = applied(on, SetAutomationOn(volume1, on = false, at = Beats.Zero))
        assertEquals(ProjectChange.AutomationChanged(volume1, AutomationChange.Switched(on = false)), ProjectChange.between(on, off))
        assertEquals(ProjectChange.AutomationChanged(volume1, AutomationChange.Switched(on = true)), ProjectChange.between(off, on), "undone, the curve is on again")
        // A hand-over is the switch too, and it is named before the value the hand set.
        val byHand = applied(on, SetGain(track1, GainDb(-12f)))
        assertEquals(ProjectChange.AutomationChanged(volume1, AutomationChange.Switched(on = false)), ProjectChange.between(on, byHand))
        val knobOn = project.withAutomation(ratio, curve(point(0.0, 2f), point(8.0, 8f)))
        val settings = checkNotNull(ratio.key.settingOf(EffectType.Compressor)).let { setting -> setting.withValue(knobOn.tracks[0].effects.chain.first { it.id == compressor }.settings, 12f) }
        val knobByHand = applied(knobOn, AdjustEffect(RackTarget.Track(track1), compressor, settings, persistentSetOf(ratio.key)))
        assertEquals(ProjectChange.AutomationChanged(ratio, AutomationChange.Switched(on = false)), ProjectChange.between(knobOn, knobByHand), "before the rack's own change")
    }

    @Test
    fun noCurveWhereOneWasIsCleared() {
        for (target in listOf(volume1, pan1, master, ratio, tone)) {
            val with = project.withAutomation(target, line(target))
            val cleared = applied(with, ClearAutomation(target, Beats.Zero))
            assertEquals(ProjectChange.AutomationChanged(target, AutomationChange.Cleared), ProjectChange.between(with, cleared), "$target")
            val emptied = applied(with, RemoveAutomationPoints(target, 0, 2, Beats.Zero))
            assertEquals(ProjectChange.AutomationChanged(target, AutomationChange.Cleared), ProjectChange.between(with, emptied), "the last points of $target removed")
            assertEquals(points(target), ProjectChange.between(cleared, with), "undone, the curve is there again")
        }
    }

    @Test
    fun theOrderIsTracksInTheLaterDocumentsOrderThenTheMaster() {
        // Every setting gains a curve at once; taking the reported one away each time gives the order.
        val targets = listOf(reverbMix, master, feedback, tone, ratio, eqGain, volume2, pan1, eqWidth, volume1)
        var after = project
        for (target in targets) after = after.withAutomation(target, line(target))
        val reported = ArrayList<AutomationTarget>()
        var remaining = after
        while (true) {
            val change = ProjectChange.between(project, remaining) ?: break
            val target = assertIs<ProjectChange.AutomationChanged>(change).target
            reported += target
            remaining = remaining.withAutomation(target, null)
        }
        assertEquals(listOf(volume1, pan1, eqWidth, eqGain, ratio, volume2, feedback, master, reverbMix, tone), reported)

        // The later document's order of tracks and of effects decides.
        val moved = applied(applied(after, MoveTrack(track1, MoveDirection.Down)), MoveEffect(RackTarget.Track(track1), eq, MoveDirection.Down))
        val movedBefore = applied(applied(project, MoveTrack(track1, MoveDirection.Down)), MoveEffect(RackTarget.Track(track1), eq, MoveDirection.Down))
        val order = ArrayList<AutomationTarget>()
        remaining = moved
        while (true) {
            val change = ProjectChange.between(movedBefore, remaining) ?: break
            val target = assertIs<ProjectChange.AutomationChanged>(change).target
            order += target
            remaining = remaining.withAutomation(target, null)
        }
        assertEquals(listOf(volume2, feedback, volume1, pan1, ratio, eqWidth, eqGain, master, reverbMix, tone), order)
    }

    @Test
    fun aCurveIsReportedBeforeARacksChangeAndBeforeAnyOtherField() {
        val with = project.withAutomation(master, line(master))
        val both = applied(applied(with, SetEffectOn(RackTarget.Track(track1), eq, on = false)), SetTempo(Tempo(90)))
        assertEquals(points(master), ProjectChange.between(project, both))
        assertEquals(ProjectChange.EffectSwitched(RackTarget.Track(track1), EffectType.ParametricEq, on = false), ProjectChange.between(with, both))
    }

    @Test
    fun aCurveGoneWithItsTrackOrItsEffectIsNotReported() {
        var with = project
        for (target in listOf(volume1, pan1, ratio, eqGain, reverbMix)) with = with.withAutomation(target, line(target))
        val withoutTrack = applied(with, DeleteTrack(track1))
        assertEquals(ProjectChange.TracksChanged, ProjectChange.between(with, withoutTrack))
        assertEquals(ProjectChange.TracksChanged, ProjectChange.between(withoutTrack, with), "undone, the track brings its curves back")
        val withoutEffect = applied(with, RemoveEffect(RackTarget.Track(track1), compressor))
        assertEquals(ProjectChange.EffectRemoved(RackTarget.Track(track1), EffectType.Compressor), ProjectChange.between(with, withoutEffect))
        assertEquals(ProjectChange.EffectAdded(RackTarget.Track(track1), EffectType.Compressor), ProjectChange.between(withoutEffect, with))
        val withoutReverb = applied(with, RemoveEffect(RackTarget.Master, reverb))
        assertEquals(ProjectChange.EffectRemoved(RackTarget.Master, EffectType.Reverb), ProjectChange.between(with, withoutReverb))
    }

    @Test
    fun equalCurvesAreNoChange() {
        val with = project.withAutomation(volume1, line(volume1)).withAutomation(ratio, line(ratio))
        val same = project.withAutomation(volume1, line(volume1)).withAutomation(ratio, line(ratio))
        assertNull(ProjectChange.between(with, same))
        val moved = applied(with, MoveEffect(RackTarget.Track(track1), eq, MoveDirection.Down))
        assertEquals(ProjectChange.EffectMoved(RackTarget.Track(track1), EffectType.Compressor), ProjectChange.between(with, moved), "a moved effect keeps its curve: the move is the change")
    }
}
