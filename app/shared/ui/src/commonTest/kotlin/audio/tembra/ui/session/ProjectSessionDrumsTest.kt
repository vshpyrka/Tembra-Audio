package audio.tembra.ui.session

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.drums.Swing
import audio.tembra.core.project.AddDrumTrack
import audio.tembra.core.project.AddPatternClip
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.PaintHit
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.SetHit
import audio.tembra.core.project.SetKit
import audio.tembra.core.project.SetPatternLength
import audio.tembra.core.project.SetSoundGain
import audio.tembra.core.project.SetSoundMuted
import audio.tembra.core.project.SetSwing
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.findPatternClip
import audio.tembra.core.drums.KitRef
import audio.tembra.core.drums.DrumKit
import audio.tembra.engine.perf.AudioHealth
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The session's rules for the drums (feature 014, T020; contracts/document-and-session.md §3, §4.2, §4.4): taps and
 * auditions, what is one step of the history and what is none, Play waiting for the kits, the disarm on entering
 * Pads, the refusal of the drum edits while a take runs and the overload notice for a project whose only load is a
 * drum track. Against the fake engine, on virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectSessionDrumsTest {

    private val dispatcher = StandardTestDispatcher()
    private val plain = DrumProjects.plain()
    private val beat = DrumProjects.withDrums()
    private val clip = DrumProjects.pattern
    private val track = DrumProjects.drumTrack
    private var harness: DrumsTestSession? = null

    @AfterTest
    fun tearDown() {
        harness?.close()
    }

    private fun harness(vararg projects: Project): DrumsTestSession = DrumsTestSession(dispatcher, *projects).also { harness = it }

    /**
     * The session is closed inside the test also when an assertion fails: a take or a kit load left running would keep
     * virtual time moving and the test would never end instead of failing.
     */
    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            harness?.close()
        }
    }

    private fun DrumsTestSession.project(): Project = assertNotNull(session.state.value.project)

    private fun DrumsTestSession.hits(): Map<StepAddress, HitLevel> = assertNotNull(project().findPatternClip(clip)).pattern.hits

    private fun DrumsTestSession.saves(): Int = repository.calls.count { it.startsWith("save(") }

    private fun health(xruns: Int) = AudioHealth(callbacks = 1, lastMicros = 1, maxMicros = 1, overBudget = 0, xruns = xruns, realtime = true)

    // --- Taps and auditions (§4.2) -----------------------------------------------------------------------------------

    @Test
    fun aTapPlaysTheSoundOfTheDrumTrackAtItsArrangementIndex() = test {
        val t = harness(beat)
        t.open(this, beat)
        val from = t.mark()
        t.session.triggerSound(track, DrumSound.Snare, HitLevel.Normal)
        t.session.triggerSound(DrumProjects.audioTrack, DrumSound.Kick, HitLevel.Normal)
        t.session.triggerSound(TrackId("gone"), DrumSound.Kick, HitLevel.Normal)
        assertEquals(listOf("triggerDrum(1,snare,normal)"), t.drumCalls(from), "an audio track and an unknown one have no pads")
    }

    @Test
    fun aTapSoundsWhilePlayingAndAnAuditionOnlyWhileStopped() = test {
        val t = harness(beat)
        t.open(this, beat)
        var from = t.mark()
        t.session.auditionHit(track, DrumSound.Kick, HitLevel.Accent)
        assertEquals(listOf("triggerDrum(1,kick,accent)"), t.drumCalls(from))

        t.session.play()
        runCurrent()
        assertEquals(PlaybackState.Playing, t.session.state.value.playback)
        from = t.mark()
        t.session.auditionHit(track, DrumSound.Kick, HitLevel.Accent)
        assertEquals(emptyList(), t.drumCalls(from), "the pattern itself plays the hit")
        t.session.triggerSound(track, DrumSound.Kick, HitLevel.Normal)
        assertEquals(listOf("triggerDrum(1,kick,normal)"), t.drumCalls(from))
        t.session.pause()
        runCurrent()
    }

    @Test
    fun nothingIsAskedOfTheEngineBeforeTheKitsAreReady() = test {
        val t = harness(beat)
        val gate = CompletableDeferred<Unit>()
        t.engine.drumSoundGate = gate
        t.open(this, beat)
        assertFalse(t.session.state.value.kitsReady)
        val from = t.mark()
        t.session.triggerSound(track, DrumSound.Kick, HitLevel.Normal)
        t.session.auditionHit(track, DrumSound.Kick, HitLevel.Normal)
        assertEquals(emptyList(), t.drumCalls(from))
        gate.complete(Unit)
        runCurrent()
        t.session.triggerSound(track, DrumSound.Kick, HitLevel.Normal)
        assertEquals(listOf("triggerDrum(1,kick,normal)"), t.drumCalls(from))
    }

    // --- History (§3) ------------------------------------------------------------------------------------------------

    @Test
    fun aPaintIsOneStepAlsoAcrossTwoSoundsAndATapBetweenThem() = test {
        val t = harness(beat)
        t.open(this, beat)
        val before = t.project()
        val paints: List<ProjectEdit> = listOf(
            PaintHit(clip, DrumSound.ClosedHat, bar = 0, step = 2, level = HitLevel.Normal),
            PaintHit(clip, DrumSound.ClosedHat, bar = 0, step = 3, level = HitLevel.Normal),
            PaintHit(clip, DrumSound.Snare, bar = 0, step = 4, level = HitLevel.Normal), // a second finger, on another sound
            PaintHit(clip, DrumSound.Clap, bar = 0, step = 12, level = HitLevel.Normal), // a tap made meanwhile
            PaintHit(clip, DrumSound.ClosedHat, bar = 0, step = 4, level = HitLevel.Normal),
        )
        for (paint in paints) assertNull(t.session.edit(paint))
        t.session.closeEditGroup()
        assertEquals(6, t.hits().size)
        assertNotNull(t.session.undo())
        assertEquals(before, t.project(), "one step took the whole paint back")
        assertFalse(t.session.state.value.canUndo)

        assertNotNull(t.session.redo())
        assertNull(t.session.edit(PaintHit(clip, DrumSound.Crash, bar = 0, step = 0, level = HitLevel.Accent)))
        t.session.closeEditGroup()
        assertNotNull(t.session.undo())
        assertEquals(6, t.hits().size, "a paint after the group was closed is a step of its own")
    }

    @Test
    fun anotherEditBetweenTwoPaintsLeavesThreeSteps() = test {
        val t = harness(beat)
        t.open(this, beat)
        assertNull(t.session.edit(PaintHit(clip, DrumSound.ClosedHat, bar = 0, step = 2, level = HitLevel.Normal)))
        assertNull(t.session.edit(SetSoundMuted(track, DrumSound.Snare, muted = true)))
        assertNull(t.session.edit(PaintHit(clip, DrumSound.ClosedHat, bar = 0, step = 6, level = HitLevel.Normal)))
        var steps = 0
        while (t.session.undo() != null) steps++
        assertEquals(3, steps)
        assertEquals(beat, t.project())
    }

    @Test
    fun aSwingDragAndALevelDragAreOneStepEach() = test {
        val t = harness(beat)
        t.open(this, beat)
        for (percent in listOf(10, 20, 30)) assertNull(t.session.edit(SetSwing(track, Swing(percent))))
        for (gain in listOf(-1f, -2f, -3f)) assertNull(t.session.edit(SetSoundGain(track, DrumSound.Kick, gain)))
        assertNull(t.session.edit(SetSoundGain(track, DrumSound.Snare, -3f)))
        t.session.closeEditGroup()
        var steps = 0
        while (t.session.undo() != null) steps++
        assertEquals(3, steps, "the swing, the kick's level and the snare's level")
    }

    @Test
    fun anEditThatChangesNothingIsNoStepNoSaveAndNothingForTheEngine() = test {
        val t = harness(beat)
        t.open(this, beat)
        advanceTimeBy(2_000)
        val project = t.project()
        val step = t.session.state.value.historyStep
        val saves = t.saves()
        val from = t.mark()
        val unchanged: List<ProjectEdit> = listOf(
            SetHit(clip, DrumSound.Kick, bar = 0, step = 0, level = HitLevel.Normal), // the hit is there at that level
            SetHit(clip, DrumSound.Snare, bar = 0, step = 4, level = null), // there is no hit to remove
            PaintHit(clip, DrumSound.Kick, bar = 0, step = 0, level = HitLevel.Normal),
            SetPatternLength(clip, bars = 1),
            SetSwing(track, Swing.None),
            SetKit(track, KitRef.of(DrumKit.Studio)),
        )
        for (edit in unchanged) assertNull(t.session.edit(edit), "$edit")
        advanceTimeBy(2_000)
        assertSame(project, t.project())
        assertFalse(t.session.state.value.canUndo)
        assertEquals(step, t.session.state.value.historyStep)
        assertEquals(saves, t.saves())
        assertEquals(emptyList(), t.engine.calls.drop(from))

        // And such an edit in the middle of a paint does not end the paint's group.
        assertNull(t.session.edit(PaintHit(clip, DrumSound.ClosedHat, bar = 0, step = 2, level = HitLevel.Normal)))
        assertNull(t.session.edit(PaintHit(clip, DrumSound.ClosedHat, bar = 0, step = 2, level = HitLevel.Normal)))
        assertNull(t.session.edit(PaintHit(clip, DrumSound.ClosedHat, bar = 0, step = 3, level = HitLevel.Normal)))
        assertNotNull(t.session.undo())
        assertEquals(project, t.project())
    }

    // --- Play and the kits (§4.1) ------------------------------------------------------------------------------------

    @Test
    fun playOfAProjectWithADrumTrackWaitsForTheKitsAndStartsWhenTheyAreLoaded() = test {
        val t = harness(beat)
        val gate = CompletableDeferred<Unit>()
        t.engine.drumSoundGate = gate
        t.open(this, beat)
        t.session.play()
        runCurrent()
        assertFalse("play" in t.engine.calls, "the load runs: Play waits")
        assertIs<PlaybackState.Starting>(t.session.state.value.playback)
        gate.complete(Unit)
        runCurrent()
        assertTrue("play" in t.engine.calls)
        assertEquals(PlaybackState.Playing, t.session.state.value.playback)
        t.session.pause()
        runCurrent()
    }

    @Test
    fun playOfAProjectWithoutADrumTrackNeverWaits() = test {
        val t = harness(plain)
        val gate = CompletableDeferred<Unit>()
        t.engine.drumSoundGate = gate
        t.open(this, plain)

        t.session.play() // before any load
        runCurrent()
        assertEquals(1, t.engine.calls.count { it == "play" })
        t.session.pause()
        runCurrent()

        t.session.padsVisible(true) // the load starts and waits at its gate
        runCurrent()
        assertEquals(1, t.loads().size)
        t.session.play()
        runCurrent()
        assertEquals(2, t.engine.calls.count { it == "play" }, "during the load")
        t.session.pause()
        runCurrent()

        gate.complete(Unit)
        runCurrent()
        assertTrue(t.session.state.value.kitsReady)
        t.session.play()
        runCurrent()
        assertEquals(3, t.engine.calls.count { it == "play" }, "after it")
        t.session.pause()
        runCurrent()
    }

    @Test
    fun aPausePressedWhilePlayWaitsForTheKitsStartsNothing() = test {
        val t = harness(beat)
        val gate = CompletableDeferred<Unit>()
        t.engine.drumSoundGate = gate
        t.open(this, beat)
        t.session.play()
        runCurrent()
        t.session.pause()
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertFalse("play" in t.engine.calls)
        assertIs<PlaybackState.Stopped>(t.session.state.value.playback)
    }

    // --- Guards (§4.4) -----------------------------------------------------------------------------------------------

    @Test
    fun enteringPadsDisarmsAnArmedTrack() = test {
        val t = harness(beat)
        t.open(this, beat)
        t.session.arm(DrumProjects.audioTrack)
        runCurrent()
        assertEquals(DrumProjects.audioTrack, t.session.state.value.recording.armedTrack)
        t.session.padsVisible(true)
        runCurrent()
        assertNull(t.session.state.value.recording.armedTrack)
        assertFalse(t.session.capturing)
    }

    @Test
    fun noDrumEditIsMadeAndNoSoundIsTriggeredWhileATakeRuns() = test {
        val t = harness(beat)
        t.open(this, beat)
        assertFalse(t.session.capturing)
        t.startTake(this)
        assertTrue(t.session.capturing)
        val project = t.project()
        val from = t.mark()
        val refused: List<ProjectEdit> = listOf(
            SetHit(clip, DrumSound.Snare, bar = 0, step = 4, level = HitLevel.Accent),
            PaintHit(clip, DrumSound.Snare, bar = 0, step = 5, level = HitLevel.Accent),
            AddPatternClip(track, Beats(32.0), ClipId("pattern-2")),
            AddDrumTrack(Beats.Zero, TrackId("more-drums"), ClipId("more-pattern")),
            SetSwing(track, Swing(50)),
            SetSoundMuted(track, DrumSound.Kick, muted = true),
        )
        for (edit in refused) assertNull(t.session.edit(edit), "$edit")
        t.session.triggerSound(track, DrumSound.Kick, HitLevel.Normal)
        t.session.auditionHit(track, DrumSound.Kick, HitLevel.Normal)
        assertSame(project, t.project(), "the document is as it was")
        assertEquals(emptyList(), t.drumCalls(from))
    }

    @Test
    fun theOverloadNoticeIsRaisedForAProjectWhoseOnlyLoadIsADrumTrack() = test {
        val t = harness(beat, plain)
        t.open(this, beat)
        t.session.audioHealthRead(health(xruns = 0))
        t.session.audioHealthRead(health(xruns = 3))
        assertTrue(t.session.state.value.effectsOverloaded)
        t.session.overloadNoticeShown()
        t.session.audioHealthRead(health(xruns = 9))
        assertFalse(t.session.state.value.effectsOverloaded, "once per project")

        t.open(this, plain)
        t.session.audioHealthRead(health(xruns = 0))
        t.session.audioHealthRead(health(xruns = 3))
        assertFalse(t.session.state.value.effectsOverloaded, "neither drums nor a sounding effect: the breaks are not this feature's to explain")
    }
}
