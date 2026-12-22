package audio.tembra.engine

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The drums half of the test double (feature 014; data-model §2): the records the session's tests assert, the table
 * it keeps, the scripted snapshot and the scripted loads. The types of the seam are held to the engine's bounds here
 * too, since nothing else on the JVM would refuse a table the struct cannot hold.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FakeAudioEngineDrumsTest {

    private fun track(index: Int = 0) = DrumTrackRender(index = index, token = index + 1, kit = 0, swing = 0, gains = FloatArray(DrumsAudio.SOUNDS) { 1f }, audibleMask = 0xFF)

    private fun clip(start: Double = 0.0) =
        PatternClipRender(track = 0, startBeats = start, lengthBeats = 16.0, offsetBeats = 0.0, bars = 1, steps = ShortArray(DrumsAudio.STEP_WORDS))

    private fun table(version: Int, clips: Int = 2) =
        DrumTable(version = version, stepsPerBar = 16, beatsPerStep = 0.25, tracks = listOf(track()), clips = List(clips) { clip(it * 16.0) })

    @Test
    fun theDrumCallsAreRecordedInOrder() = runTest {
        val engine = FakeAudioEngine()
        assertTrue(engine.loadDrumSound(DrumKit.Studio, DrumSound.Kick, byteArrayOf(1, 2, 3)))
        engine.setDrums(table(7))
        engine.setDrums(table(8), withNextArrangement = true)
        engine.setDrums(null)
        engine.setDrums(null, withNextArrangement = true)
        engine.triggerDrum(0, DrumSound.Kick, HitLevel.Normal)
        engine.triggerDrum(3, DrumSound.OpenHat, HitLevel.Accent)
        assertEquals(
            listOf(
                "loadDrumSound(studio,kick)",
                "setDrums(tracks=1,clips=2,v=7)",
                "setDrums(tracks=1,clips=2,v=8,paired)",
                "setDrums(null)",
                "setDrums(null,paired)",
                "triggerDrum(0,kick,normal)",
                "triggerDrum(3,openHat,accent)",
            ),
            engine.calls,
        )
    }

    @Test
    fun theLastTableIsKeptUntilItIsRemovedOrTheTransportCloses() = runTest {
        val engine = FakeAudioEngine()
        assertNull(engine.lastDrums)
        val first = table(1)
        engine.setDrums(first)
        assertSame(first, engine.lastDrums)
        engine.setDrums(null)
        assertNull(engine.lastDrums)
        engine.setDrums(table(2), withNextArrangement = true)
        engine.closeTransport()
        assertNull(engine.lastDrums, "the drums are the transport's: closing it removes them")
    }

    // --- The repeat (data-model §2: the three records, `lastRepeat`) ---------------------------------------------------

    private val rule = RepeatRule(clipStartBeats = 8.0, clipEndBeats = 24.0, periodBeats = 4.0, offsetBeats = 0.0)

    @Test
    fun theRepeatIsRecordedAsARuleARuleForTheSpansEndAndNone() = runTest {
        val engine = FakeAudioEngine()
        engine.setRepeat(rule)
        engine.setRepeat(rule, atSpanEnd = true)
        engine.setRepeat(null)
        engine.setRepeat(RepeatRule(0.0, 14.0, 7.0, 3.5))
        assertEquals(
            listOf(
                "setRepeat(8.0..24.0 period 4.0 offset 0.0)",
                "setRepeat(8.0..24.0 period 4.0 offset 0.0, atSpanEnd)",
                "setRepeat(null)",
                "setRepeat(0.0..14.0 period 7.0 offset 3.5)",
            ),
            engine.calls,
        )
    }

    @Test
    fun theLastRuleIsKeptUntilItIsClearedOrTheTransportCloses() = runTest {
        val engine = FakeAudioEngine()
        assertNull(engine.lastRepeat)
        engine.setRepeat(rule)
        assertEquals(rule, engine.lastRepeat)
        val other = rule.copy(periodBeats = 8.0)
        engine.setRepeat(other, atSpanEnd = true)
        assertEquals(other, engine.lastRepeat)
        engine.setRepeat(null)
        assertNull(engine.lastRepeat)
        engine.setRepeat(rule)
        engine.closeTransport()
        assertNull(engine.lastRepeat, "the rule is the transport's: closing it clears it")
    }

    @Test
    fun aRuleIsHeldToWhatTheEngineAccepts() {
        // tembra_transport_set_repeat answers TEMBRA_ERR_ARGUMENT for each of these: none is ever built.
        assertFailsWith<IllegalArgumentException> { RepeatRule(8.0, 8.0, 4.0, 0.0) }
        assertFailsWith<IllegalArgumentException> { RepeatRule(8.0, 4.0, 4.0, 0.0) }
        assertFailsWith<IllegalArgumentException> { RepeatRule(0.0, 16.0, 0.5, 0.0) }
        assertFailsWith<IllegalArgumentException> { RepeatRule(0.0, 16.0, 4.0, 4.0) }
        assertFailsWith<IllegalArgumentException> { RepeatRule(0.0, 16.0, 4.0, -1.0) }
        assertFailsWith<IllegalArgumentException> { RepeatRule(0.0, Double.POSITIVE_INFINITY, 4.0, 0.0) }
        assertFailsWith<IllegalArgumentException> { RepeatRule(Double.NaN, 16.0, 4.0, 0.0) }
        assertFailsWith<IllegalArgumentException> { RepeatRule(0.0, 16.0, Double.NaN, 0.0) }
        RepeatRule(0.0, 1.0, 1.0, 0.0)
        RepeatRule(0.0, 16.0, 20.0, 19.5) // a period longer than the clip, an offset just inside it
    }

    @Test
    fun aRuleAskedForIsTheRuleOrNoneWhereTheEngineWouldRefuseIt() {
        // The same cases without an exception, for a caller that derives a rule from a document (the session).
        assertNull(RepeatRule.orNull(8.0, 8.0, 4.0, 0.0))
        assertNull(RepeatRule.orNull(8.0, 4.0, 4.0, 0.0))
        assertNull(RepeatRule.orNull(0.0, 16.0, 0.5, 0.0))
        assertNull(RepeatRule.orNull(0.0, 16.0, 4.0, 4.0))
        assertNull(RepeatRule.orNull(0.0, 16.0, 4.0, -1.0))
        assertNull(RepeatRule.orNull(0.0, Double.POSITIVE_INFINITY, 4.0, 0.0))
        assertNull(RepeatRule.orNull(Double.NaN, 16.0, 4.0, 0.0))
        assertNull(RepeatRule.orNull(0.0, 16.0, Double.NaN, 0.0))
        assertNull(RepeatRule.orNull(0.0, 16.0, 4.0, Double.NaN))
        assertEquals(RepeatRule(0.0, 1.0, 1.0, 0.0), RepeatRule.orNull(0.0, 1.0, 1.0, 0.0))
        assertEquals(RepeatRule(0.0, 16.0, 20.0, 19.5), RepeatRule.orNull(0.0, 16.0, 20.0, 19.5))
    }

    @Test
    fun theKitsStayLoadedForTheEnginesLifeAndAScriptedLoadFails() = runTest {
        val engine = FakeAudioEngine()
        engine.drumSoundLoads = { kit, sound -> !(kit == DrumKit.Vintage && sound == DrumSound.Snare) }
        assertTrue(engine.loadDrumSound(DrumKit.Vintage, DrumSound.Kick, byteArrayOf(1)))
        assertFalse(engine.loadDrumSound(DrumKit.Vintage, DrumSound.Snare, byteArrayOf(1)))
        assertFalse(engine.loadDrumSound(DrumKit.LoFi, DrumSound.Crash, ByteArray(0)), "an empty file is no sound")
        engine.closeTransport()
        assertEquals(listOf(DrumKit.Vintage to DrumSound.Kick), engine.loadedDrumSounds)
        assertEquals(listOf("loadDrumSound(vintage,kick)", "loadDrumSound(vintage,snare)", "loadDrumSound(lofi,crash)", "closeTransport"), engine.calls)
    }

    @Test
    fun aGatedLoadWaitsUntilItsGateOpens() = runTest {
        val engine = FakeAudioEngine()
        val gate = CompletableDeferred<Unit>()
        engine.drumSoundGate = gate
        val load = async { engine.loadDrumSound(DrumKit.Electro, DrumSound.Clap, byteArrayOf(1)) }
        runCurrent()
        assertFalse(load.isCompleted)
        assertEquals(emptyList(), engine.loadedDrumSounds)
        gate.complete(Unit)
        assertTrue(load.await())
        assertEquals(listOf(DrumKit.Electro to DrumSound.Clap), engine.loadedDrumSounds)
    }

    @Test
    fun theScriptedSnapshotIsWhatAReadCopies() {
        val engine = FakeAudioEngine()
        val into = DrumsSnapshot().apply { tableVersion = 99 }
        engine.readDrums(into)
        assertEquals(0, into.tableVersion, "nothing scripted reads as the engine does before any table")
        engine.drumsSnapshot.apply {
            tableVersion = 7
            triggersServed = 3
            repeatArmed = true
            passes = 2
            spanStartBeats = 8.0
            spanEndBeats = 24.0
        }
        engine.readDrums(into)
        assertEquals(7, into.tableVersion)
        assertEquals(3, into.triggersServed)
        assertTrue(into.repeatArmed)
        assertEquals(2, into.passes)
        assertEquals(8.0, into.spanStartBeats)
        assertEquals(24.0, into.spanEndBeats)
        assertEquals(2, engine.readDrumsCount)
        assertFalse(engine.calls.any { it.startsWith("readDrums") }, "a per-frame read is counted, not listed")
    }

    @Test
    fun aTableIsBoundedAsTheEnginesStructIs() {
        assertEquals(8, DrumsAudio.SOUNDS)
        assertEquals(64, DrumsAudio.MAX_TRACKS)
        assertEquals(256, DrumsAudio.MAX_CLIPS)
        assertEquals(80, DrumsAudio.STEP_WORDS)
        assertFailsWith<IllegalArgumentException> { DrumTable(1, 16, 0.25, List(65) { track(it) }, emptyList()) }
        assertFailsWith<IllegalArgumentException> { DrumTable(1, 16, 0.25, listOf(track()), List(257) { clip(it * 16.0) }) }
        assertFailsWith<IllegalArgumentException> { DrumTable(1, 21, 0.25, listOf(track()), emptyList()) }
        assertFailsWith<IllegalArgumentException> { DrumTrackRender(0, 1, 0, 0, FloatArray(7), 0) }
        assertFailsWith<IllegalArgumentException> { DrumTrackRender(64, 1, 0, 0, FloatArray(8), 0) }
        assertFailsWith<IllegalArgumentException> { PatternClipRender(0, 0.0, 16.0, 0.0, 1, ShortArray(79)) }
        assertFailsWith<IllegalArgumentException> { PatternClipRender(0, 0.0, 16.0, 0.0, 3, ShortArray(80)) }
        DrumTable(1, 20, 0.5, List(64) { track(it) }, List(256) { clip(it * 16.0) })
    }

    @Test
    fun tablesAreEqualByWhatTheyHold() {
        assertEquals(table(4), table(4))
        assertEquals(table(4).hashCode(), table(4).hashCode())
        assertNotEquals(table(4), table(5))
        val louder = DrumTable(4, 16, 0.25, listOf(DrumTrackRender(0, 1, 0, 0, FloatArray(8) { if (it == 1) 0.5f else 1f }, 0xFF)), List(2) { clip(it * 16.0) })
        assertNotEquals(table(4), louder)
        val hit = PatternClipRender(0, 0.0, 16.0, 0.0, 1, ShortArray(80).also { it[4] = 2 })
        assertNotEquals(clip(), hit)
        val same = PatternClipRender(0, 0.0, 16.0, 0.0, 1, ShortArray(80).also { it[4] = 2 })
        assertEquals(hit, same)
        assertEquals(hit.hashCode(), same.hashCode())
        assertEquals(track().hashCode(), track().hashCode())
        // A failing comparison prints the values the records hold, not the arrays' identities.
        assertEquals("PatternClipRender(track=0, startBeats=0.0, lengthBeats=16.0, offsetBeats=0.0, bars=1)", hit.toString())
        assertEquals(
            "DrumTrackRender(index=0, token=1, kit=0, swing=0, gains=[1.0, 0.5, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0], audibleMask=255)",
            louder.tracks.single().toString(),
        )
    }
}
