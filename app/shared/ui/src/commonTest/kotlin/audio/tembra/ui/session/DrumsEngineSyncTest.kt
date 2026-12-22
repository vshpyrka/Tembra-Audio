package audio.tembra.ui.session

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.KitRef
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.drums.Swing
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AddDrumTrack
import audio.tembra.core.project.AddPatternClip
import audio.tembra.core.project.AddTrack
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.DeleteClip
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.DuplicatePatternClip
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.MoveClip
import audio.tembra.core.project.MoveDirection
import audio.tembra.core.project.MoveTrack
import audio.tembra.core.project.PaintHit
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetHit
import audio.tembra.core.project.SetKit
import audio.tembra.core.project.SetMuted
import audio.tembra.core.project.SetPattern
import audio.tembra.core.project.SetPatternClipLength
import audio.tembra.core.project.SetPatternLength
import audio.tembra.core.project.SetSoloed
import audio.tembra.core.project.SetSoundGain
import audio.tembra.core.project.SetSoundMuted
import audio.tembra.core.project.SetSoundSoloed
import audio.tembra.core.project.SetSwing
import audio.tembra.core.project.SetTimeSignature
import audio.tembra.core.project.SplitClip
import audio.tembra.core.project.TrackId
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.DemoProjectIds
import audio.tembra.data.projects.FakeDrumKitSource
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
import kotlin.test.assertTrue

/**
 * The engine in step with the drums (feature 014, T020): every row of the table of
 * contracts/document-and-session.md §4.1 as the fake engine's calls. The kits are loaded once, at the first of three
 * moments and off the caller's thread; a table that comes with a change of the tracks' order is sent paired, before
 * its arrangement; every other change of the drums sends the table alone; and its version rises by one with every
 * send. Driven through the session, which is where the order against `setArrangement` is decided.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DrumsEngineSyncTest {

    private val dispatcher = StandardTestDispatcher()
    private val plain = DrumProjects.plain()
    private val beat = DrumProjects.withDrums()
    private var harness: DrumsTestSession? = null

    @AfterTest
    fun tearDown() {
        harness?.close()
    }

    private fun harness(vararg projects: Project, kits: FakeDrumKitSource = FakeDrumKitSource()): DrumsTestSession =
        DrumsTestSession(dispatcher, *projects, kits = kits).also { harness = it }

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

    /** Makes [edit] through the session, which must apply it, and lets everything it started run. */
    private fun TestScope.edit(t: DrumsTestSession, edit: ProjectEdit) {
        assertNull(t.session.edit(edit), "$edit was refused")
        t.session.closeEditGroup()
        runCurrent()
    }

    // --- The kits ----------------------------------------------------------------------------------------------------

    @Test
    fun aProjectWithADrumTrackLoadsTheKitsOffTheCallersThreadWhenItOpens() = test {
        val t = harness(beat)
        assertFalse(t.session.state.value.kitsReady)
        t.open(this, beat)
        assertEquals(32, t.loads().size)
        assertEquals("loadDrumSound(studio,kick)", t.loads().first())
        assertEquals("loadDrumSound(lofi,crash)", t.loads().last())
        assertEquals(DrumKit.entries.flatMap { kit -> DrumSound.entries.map { kit to it } }, t.engine.loadedDrumSounds)
        assertEquals(t.loads(), t.engineDispatcher.calls.filter { it.startsWith("loadDrumSound") }, "every load ran on the engine's blocking dispatcher")
        assertTrue(t.session.state.value.kitsReady)
        assertEquals(emptyList(), t.messages)
    }

    @Test
    fun aProjectWithoutDrumsLoadsNothingUntilPadsIsShownAndThenOnce() = test {
        val t = harness(plain)
        t.open(this, plain)
        assertEquals(emptyList(), t.loads())
        assertFalse(t.session.state.value.kitsReady)
        t.session.padsVisible(true)
        runCurrent()
        assertEquals(32, t.loads().size)
        assertTrue(t.session.state.value.kitsReady)
        t.session.padsVisible(false)
        t.session.padsVisible(true)
        runCurrent()
        assertEquals(32, t.loads().size, "the kits are loaded once")
    }

    @Test
    fun padsShownWithoutAProjectLoadsNothing() = test {
        val t = harness(plain)
        t.start(this)
        t.session.padsVisible(true)
        runCurrent()
        assertEquals(emptyList(), t.loads())
        assertFalse(t.session.state.value.kitsReady)
    }

    @Test
    fun theFirstDrumTrackAddedStartsTheLoadAndNothingAfterItDoes() = test {
        val t = harness(plain, beat)
        t.open(this, plain)
        edit(t, AddTrack(TrackId("second")))
        assertEquals(emptyList(), t.loads())
        edit(t, AddDrumTrack(Beats.Zero, TrackId("new-drums"), ClipId("new-pattern")))
        assertEquals(32, t.loads().size)
        assertTrue(t.session.state.value.kitsReady)
        edit(t, AddDrumTrack(Beats.Zero, TrackId("more-drums"), ClipId("more-pattern")))
        t.session.padsVisible(true)
        t.open(this, beat)
        assertEquals(32, t.loads().size, "the kits are the engine's for its life: no other project, track or screen loads them again")
        assertTrue(t.session.state.value.kitsReady, "and a project opened later finds them ready")
    }

    @Test
    fun kitsReadyTurnsTrueWhenTheLastLoadReturnsAndTheDurationIsLogged() = test {
        val t = harness(beat)
        val gate = CompletableDeferred<Unit>()
        t.engine.drumSoundGate = gate
        t.open(this, beat)
        assertEquals(1, t.loads().size, "the first load waits at its gate")
        assertFalse(t.session.state.value.kitsReady)
        assertEquals(emptyList(), t.logged)
        advanceTimeBy(250)
        gate.complete(Unit)
        runCurrent()
        assertEquals(32, t.loads().size)
        assertTrue(t.session.state.value.kitsReady)
        assertEquals(listOf("Drum kits: 32 of 32 sounds loaded in 250 ms"), t.logged)
    }

    @Test
    fun aFailedLoadIsReportedOnceAndTheOtherSoundsAreReady() = test {
        val t = harness(beat, kits = FakeDrumKitSource(unreadable = setOf(DrumKit.Vintage to DrumSound.Clap)))
        t.engine.drumSoundLoads = { kit, sound -> !(kit == DrumKit.Electro && sound == DrumSound.Crash) }
        t.open(this, beat)
        assertEquals(31, t.loads().size, "the sound that could not be read never reaches the engine")
        assertEquals(30, t.engine.loadedDrumSounds.size)
        assertTrue(t.session.state.value.kitsReady, "the thirty that loaded play; the two are silent")
        assertEquals(listOf<SessionMessage>(SessionMessage.DrumSoundsFailed(2)), t.messages)
        assertEquals(listOf("Drum kits: 30 of 32 sounds loaded in 0 ms"), t.logged)
        t.session.padsVisible(true)
        runCurrent()
        assertEquals(1, t.messages.size, "reported once, and not tried again")
        assertEquals(31, t.loads().size)
    }

    // --- The table with the arrangement ------------------------------------------------------------------------------

    @Test
    fun anOpeningProjectSendsItsTablePairedBeforeItsArrangement() = test {
        val t = harness(beat, plain)
        t.open(this, beat)
        assertEquals(listOf("setDrums(tracks=1,clips=1,v=1,paired)", "setArrangement(tracks=2,clips=0)"), t.drumCalls())
        val table = assertNotNull(t.engine.lastDrums)
        assertEquals(listOf(1), table.tracks.map { it.index })
        assertEquals(16, table.stepsPerBar)
        val from = t.mark()
        t.open(this, plain)
        assertEquals(listOf("setArrangement(tracks=1,clips=0)"), t.drumCalls(from), "a project without drums sends no table to its new transport")
    }

    @Test
    fun anEditThatChangesWhichTrackIsWhereSendsTheTablePairedBeforeTheArrangement() = test {
        val t = harness(beat)
        t.open(this, beat)
        var from = t.mark()
        edit(t, AddTrack(TrackId("second")))
        assertEquals(listOf("setDrums(tracks=1,clips=1,v=2,paired)", "setArrangement(tracks=3,clips=0)"), t.drumCalls(from))

        from = t.mark()
        edit(t, MoveTrack(DrumProjects.drumTrack, MoveDirection.Up))
        assertEquals(listOf("setDrums(tracks=1,clips=1,v=3,paired)", "setArrangement(tracks=3,clips=0)"), t.drumCalls(from))
        assertEquals(listOf(0), t.engine.lastDrums?.tracks?.map { it.index })

        from = t.mark()
        edit(t, AddDrumTrack(Beats(64.0), TrackId("more-drums"), ClipId("more-pattern")))
        assertEquals(listOf("setDrums(tracks=2,clips=2,v=4,paired)", "setArrangement(tracks=4,clips=0)"), t.drumCalls(from))

        from = t.mark()
        edit(t, DeleteTrack(DrumProjects.audioTrack))
        assertEquals(listOf("setDrums(tracks=2,clips=2,v=5,paired)", "setArrangement(tracks=3,clips=0)"), t.drumCalls(from))
        assertEquals(listOf(0, 2), t.engine.lastDrums?.tracks?.map { it.index })
    }

    @Test
    fun theFirstDrumTrackOfAProjectComesPairedAndTheLastGoesAsNullPaired() = test {
        val t = harness(plain)
        t.open(this, plain)
        var from = t.mark()
        edit(t, AddDrumTrack(Beats.Zero, TrackId("new-drums"), ClipId("new-pattern")))
        assertEquals(listOf("setDrums(tracks=1,clips=1,v=1,paired)", "setArrangement(tracks=2,clips=0)"), t.drumCalls(from))

        from = t.mark()
        edit(t, DeleteTrack(TrackId("new-drums")))
        assertEquals(listOf("setDrums(null,paired)", "setArrangement(tracks=1,clips=0)"), t.drumCalls(from))
        assertNull(t.engine.lastDrums)

        from = t.mark()
        edit(t, AddTrack(TrackId("second")))
        assertEquals(listOf("setArrangement(tracks=2,clips=0)"), t.drumCalls(from), "the engine holds no table and the project has no drums: nothing to send")
    }

    @Test
    fun undoAndRedoSendTheTablePairedAlsoWhenTheStepTakesTheDrumsAway() = test {
        val t = harness(plain)
        t.open(this, plain)
        edit(t, AddDrumTrack(Beats.Zero, TrackId("new-drums"), ClipId("new-pattern")))
        edit(t, SetHit(ClipId("new-pattern"), DrumSound.Snare, bar = 0, step = 4, level = HitLevel.Accent))

        var from = t.mark()
        assertNotNull(t.session.undo())
        assertEquals(listOf("setDrums(tracks=1,clips=1,v=3,paired)", "setArrangement(tracks=2,clips=0)"), t.drumCalls(from))
        assertEquals(0, t.engine.lastDrums?.clips?.single()?.steps?.count { it.toInt() != 0 }, "the hit is gone from the table")

        from = t.mark()
        assertNotNull(t.session.undo())
        assertEquals(listOf("setDrums(null,paired)", "setArrangement(tracks=1,clips=0)"), t.drumCalls(from))

        from = t.mark()
        assertNotNull(t.session.redo())
        assertEquals(listOf("setDrums(tracks=1,clips=1,v=4,paired)", "setArrangement(tracks=2,clips=0)"), t.drumCalls(from))
    }

    @Test
    fun aTransportThatOpensAgainGetsTheTablePairedWithTokensOfItsOwn() = test {
        val t = harness(beat)
        t.open(this, beat)
        val token = t.engine.lastDrums?.tracks?.single()?.token
        t.session.transportHostVisible(false)
        runCurrent()
        assertNull(t.engine.lastDrums, "the closed transport took the table with it")
        var from = t.mark()
        edit(t, SetHit(DrumProjects.pattern, DrumSound.Clap, bar = 0, step = 8, level = HitLevel.Normal))
        assertEquals(emptyList(), t.drumCalls(from), "nothing is sent to a transport another screen holds")

        from = t.mark()
        t.session.transportHostVisible(true)
        runCurrent()
        assertEquals(listOf("setDrums(tracks=1,clips=1,v=2,paired)", "setArrangement(tracks=2,clips=0)"), t.drumCalls(from))
        val table = assertNotNull(t.engine.lastDrums)
        assertEquals(2, table.clips.single().steps.count { it.toInt() != 0 }, "the edit made meanwhile is in it")
        assertTrue(table.tracks.single().token != token)
    }

    // --- The table alone ---------------------------------------------------------------------------------------------

    @Test
    fun everyEditOfAPatternAClipAKitTheSwingOrASoundSendsTheTableAlone() = test {
        val t = harness(beat)
        t.open(this, beat)
        val clip = DrumProjects.pattern
        val track = DrumProjects.drumTrack
        val edits: List<ProjectEdit> = listOf(
            SetHit(clip, DrumSound.Snare, bar = 0, step = 4, level = HitLevel.Accent),
            PaintHit(clip, DrumSound.ClosedHat, bar = 0, step = 2, level = HitLevel.Soft),
            SetPattern(clip, Pattern.empty(bars = 2).with(StepAddress(DrumSound.Kick, 1, 0), HitLevel.Normal)),
            SetPatternLength(clip, bars = 4),
            SetPatternClipLength(clip, Beats(8.0)),
            AddPatternClip(track, Beats(32.0), ClipId("pattern-2")),
            DuplicatePatternClip(clip, ClipId("pattern-3")),
            SetKit(track, KitRef.of(DrumKit.Vintage)),
            SetSwing(track, Swing(40)),
            SetSoundGain(track, DrumSound.Kick, -3f),
            SetSoundMuted(track, DrumSound.Snare, muted = true),
            SetSoundSoloed(track, DrumSound.Kick, soloed = true),
            SplitClip(ClipId("pattern-2"), atBeats = Beats(36.0), leftId = ClipId("pattern-2a"), rightId = ClipId("pattern-2b")),
            MoveClip(ClipId("pattern-2b"), track, Beats(64.0)),
            DeleteClip(ClipId("pattern-2a")),
        )
        var version = 1
        for (edit in edits) {
            val from = t.mark()
            edit(t, edit)
            version++
            val table = assertNotNull(t.engine.lastDrums)
            assertEquals(listOf("setDrums(tracks=1,clips=${table.clips.size},v=$version)"), t.drumCalls(from), "$edit")
        }
        val table = assertNotNull(t.engine.lastDrums)
        assertEquals(DrumKit.Vintage.ordinal, table.tracks.single().kit)
        assertEquals(40, table.tracks.single().swing)
        assertEquals(1 shl DrumSound.Kick.ordinal, table.tracks.single().audibleMask)
        assertEquals(3, table.clips.size)
    }

    @Test
    fun aTracksOwnStripAndAnAudioClipLeaveTheTableAlone() = test {
        val demo = DemoProject.build(DemoProjectIds.fixed())
        val withDrums = assertIs<EditResult.Applied>(ProjectEditor.apply(demo, AddDrumTrack(Beats.Zero, DrumProjects.drumTrack, DrumProjects.pattern))).project
        val t = harness(withDrums)
        t.open(this, withDrums)
        val audioClip = demo.tracks.first().clips.first()

        var from = t.mark()
        edit(t, SetMuted(DrumProjects.drumTrack, true))
        edit(t, SetSoloed(DrumProjects.drumTrack, true))
        edit(t, SetGain(DrumProjects.drumTrack, GainDb(-6f)))
        assertEquals(emptyList(), t.drumCalls(from), "the strip's mute, solo and gain are the track's, as today")

        from = t.mark()
        edit(t, DeleteClip(audioClip.id))
        val calls = t.drumCalls(from)
        assertTrue(calls.isNotEmpty() && calls.all { it.startsWith("setArrangement") }, "an audio clip's edit is the arrangement's alone: $calls")
    }

    @Test
    fun aNewSignatureSendsTheTempoTheArrangementAndThenTheGrid() = test {
        val t = harness(beat)
        t.open(this, beat)
        val from = t.mark()
        edit(t, SetTimeSignature(TimeSignature.SixEight))
        val calls = t.engine.calls.drop(from).filter { it.startsWith("setTempo") || it.startsWith("setDrums") || it.startsWith("setArrangement") }
        assertEquals(listOf("setTempo(120, 6/8)", "setArrangement(tracks=2,clips=0)", "setDrums(tracks=1,clips=1,v=2)"), calls)
        val table = assertNotNull(t.engine.lastDrums)
        assertEquals(12, table.stepsPerBar)
        assertEquals(0.5, table.beatsPerStep)
    }

    @Test
    fun theVersionRisesByOneWithEverySend() = test {
        val t = harness(beat)
        t.open(this, beat)
        edit(t, SetSwing(DrumProjects.drumTrack, Swing(10)))
        edit(t, AddTrack(TrackId("second")))
        t.session.undo()
        t.session.undo()
        edit(t, SetKit(DrumProjects.drumTrack, KitRef.of(DrumKit.LoFi)))
        val versions = t.engine.calls.filter { it.startsWith("setDrums(tracks") }.map { it.substringAfter("v=").substringBefore(",").substringBefore(")").toInt() }
        assertEquals((1..versions.size).toList(), versions)
        assertEquals(6, versions.size)
    }
}
