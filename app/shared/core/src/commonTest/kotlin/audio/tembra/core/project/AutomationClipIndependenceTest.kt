package audio.tembra.core.project

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationFixture
import audio.tembra.core.automation.AutomationFixture.compressor
import audio.tembra.core.automation.AutomationFixture.curve
import audio.tembra.core.automation.AutomationFixture.delay
import audio.tembra.core.automation.AutomationFixture.knob
import audio.tembra.core.automation.AutomationFixture.master
import audio.tembra.core.automation.AutomationFixture.pan1
import audio.tembra.core.automation.AutomationFixture.point
import audio.tembra.core.automation.AutomationFixture.track1
import audio.tembra.core.automation.AutomationFixture.track2
import audio.tembra.core.automation.AutomationFixture.volume1
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.automatedTargets
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A curve belongs to its setting and to places in the song, never to a clip (feature 015, spec FR-017; SC-011): no
 * edit of a clip touches a curve, and a change of tempo or of time signature leaves every point at its beats.
 */
class AutomationClipIndependenceTest {

    private val targets: List<AutomationTarget> = listOf(volume1, pan1, AutomationTarget.TrackVolume(track2), master, knob(compressor, "ratio"), knob(delay, "feedback", rack = RackTarget.Track(track2)))

    private fun automated(): Project {
        var project = AutomationFixture.project()
        project = project.copy(
            tracks = project.tracks.replacingAt(0, project.tracks[0].copy(clips = project.tracks[0].clips.adding(ProjectFixtures.clip(2, 64.0)).adding(ProjectFixtures.clip(3, 128.0))))
                .replacingAt(1, project.tracks[1].copy(clips = project.tracks[1].clips.adding(ProjectFixtures.clip(4, 0.0, assetId = ProjectFixtures.monoAssetId, length = 441_000)))),
        )
        for ((index, target) in targets.withIndex()) {
            project = project.withAutomation(target, curve(point(index.toDouble(), 0f, Bend(0.25f, 0.75f)), point(index + 7.5, 1f), point(100.0, 0.5f), on = index % 2 == 0))
        }
        return project
    }

    private fun curves(project: Project): List<AutomationCurve?> = targets.map { project.automation(it) }

    @Test
    fun oneHundredRandomClipEditsLeaveEveryCurveAsItWas() {
        val random = Random(15)
        var project = automated()
        val before = curves(project)
        var applied = 0
        var nextId = 100
        repeat(100) {
            val clips = project.tracks.flatMap { track -> track.clips.map { track to it } }
            val (track, clip) = clips[random.nextInt(clips.size)]
            val edit: ProjectEdit = when (random.nextInt(5)) {
                0 -> MoveClip(clip.id, project.tracks[random.nextInt(project.tracks.size)].id, Beats(random.nextInt(0, 400).toDouble()))
                1 -> SplitClip(clip.id, Beats(clip.startBeats.value + random.nextDouble(1.0, 8.0)), ClipId("clip-${nextId++}"), ClipId("clip-${nextId++}"))
                2 -> if (clips.size > 2) DeleteClip(clip.id) else SetFollowsTempo(clip.id, random.nextBoolean())
                3 -> SetFollowsTempo(clip.id, random.nextBoolean())
                else -> MoveClip(clip.id, track.id, Beats(clip.startBeats.value + random.nextInt(-8, 9)))
            }
            val result = ProjectEditor.apply(project, edit)
            if (result is EditResult.Applied) {
                if (result.project !== project) applied++
                project = result.project
            }
            for ((index, curve) in curves(project).withIndex()) assertSame(before[index], curve, "$edit touched the curve of ${targets[index]}")
        }
        assertTrue(applied >= 50, "only $applied of the clip edits changed the project: the test edits too little")
        assertEquals(targets.toSet(), project.automatedTargets.toSet())
    }

    @Test
    fun aChangeOfTempoOrSignatureLeavesEveryPointAtItsBeats() {
        var project = automated()
        val before = curves(project)
        val edits = listOf(SetTempo(Tempo(124)), SetTempo(Tempo(160)), SetTempo(Tempo(90)), SetTimeSignature(TimeSignature.ThreeFour), SetTimeSignature(TimeSignature.SixEight))
        for (edit in edits) {
            project = (ProjectEditor.apply(project, edit) as EditResult.Applied).project
            for ((index, curve) in curves(project).withIndex()) assertSame(before[index], curve, "$edit touched the curve of ${targets[index]}")
        }
        assertEquals(Tempo(90), project.tempo)
        assertEquals(TimeSignature.SixEight, project.timeSignature)
    }
}
