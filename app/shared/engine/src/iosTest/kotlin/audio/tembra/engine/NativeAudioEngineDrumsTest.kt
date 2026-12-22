package audio.tembra.engine

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSThread
import platform.Foundation.dataWithBytes
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * The real engine's drums through the cinterop actual on the simulator (feature 014, contracts/engine-c-abi-v12.md
 * "Kotlin seam"; T019): a kit sound is loaded from a WAV built here, a table set with the transport open is the one
 * the callback says it plays, a tap is served, a pattern's hits sound in time, and the largest table is taken whole.
 * The bare simulator test process has no output unit (feature 003): there the open reports the device error and the
 * checks that need a transport are skipped, as the mixer test's are; the simulator app and the devices run them
 * (quickstart §4). The loads and the closed-transport reads run in every process. Then the repeat (T086, renderer rules
 * 13 to 16): a rule over a one-bar span is armed by play and wraps, one set while playing is armed once its heads are
 * built (the time is printed for `evidence/head-build.md`), and a replacing rule set 50 ms before a span's end in each
 * of ten passes costs no passage. The Mac's output is muted by the run.
 */
@OptIn(ExperimentalForeignApi::class)
class NativeAudioEngineDrumsTest {
    private val engine = NativeAudioEngine()
    private val root = NSTemporaryDirectory().trimEnd('/') + "/drums-test-${Random.nextLong()}"

    init {
        NSFileManager.defaultManager.createDirectoryAtPath(root, withIntermediateDirectories = true, attributes = null, error = null)
    }

    @AfterTest
    fun tearDown() {
        runBlocking { engine.closeTransport() }
        NSFileManager.defaultManager.removeItemAtPath(root, error = null)
    }

    private fun wav(name: String, seconds: Double): String {
        val bytes = TestWav.tone(seconds)
        val path = "$root/$name"
        val data = bytes.usePinned { NSData.dataWithBytes(it.addressOf(0), bytes.size.toULong()) }
        NSFileManager.defaultManager.createFileAtPath(path, contents = data, attributes = null)
        return path
    }

    private fun sleep(millis: Long) = NSThread.sleepForTimeInterval(millis / 1000.0)

    /** A tenth of a second of a 110 Hz tone: a one-shot long enough to still sound a block later. */
    private fun oneShot(): ByteArray = TestWav.tone(0.1, frequencyHz = 110.0, amplitude = 0.5)

    /** The transport open in 4/4 at 120 BPM; false in the bare simulator process, where [test] is reported as skipped. */
    private suspend fun open(test: String): Boolean {
        val opened = engine.openTransport()
        if (opened != TransportOpenResult.Opened) {
            println("NativeAudioEngineDrumsTest: no output unit in this simulator process ($opened); $test skipped")
            return false
        }
        engine.setTempo(Tempo(120), TimeSignature.FourFour)
        return true
    }

    private fun setArrangementOfOneTrack() = engine.setArrangement(ArrangementSnapshot(tracks = listOf(TrackRender(1f, true)), clips = emptyList()))

    /** Polls the drums' state for up to two seconds until [accept]; returns the last read. */
    private fun awaitDrums(accept: (DrumsSnapshot) -> Boolean): DrumsSnapshot {
        val drums = DrumsSnapshot()
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow().inWholeMilliseconds < 2_000) {
            engine.readDrums(drums)
            if (accept(drums)) return drums
            NSThread.sleepForTimeInterval(0.005)
        }
        engine.readDrums(drums)
        return drums
    }

    @Test
    fun aSoundIsLoadedWithoutATransportAndAFileThatIsNoWavIsRefused() = runBlocking {
        assertTrue(engine.loadDrumSound(DrumKit.Studio, DrumSound.Kick, oneShot()), "before any transport")
        assertTrue(engine.loadDrumSound(DrumKit.Studio, DrumSound.Kick, oneShot()), "a second load of a held sound")
        assertFalse(engine.loadDrumSound(DrumKit.Vintage, DrumSound.Snare, ByteArray(64) { it.toByte() }))
        assertFalse(engine.loadDrumSound(DrumKit.Vintage, DrumSound.Snare, ByteArray(0)))
    }

    @Test
    fun aTableIsAcknowledgedATapIsServedAndAPatternSoundsWithoutALateHit() = runBlocking {
        assertTrue(engine.loadDrumSound(DrumKit.Studio, DrumSound.Kick, oneShot()))
        if (!open("the table, tap and pattern checks")) return@runBlocking
        assertTrue(engine.loadDrumSound(DrumKit.LoFi, DrumSound.Crash, oneShot()), "with the transport open")
        val before = assertNotNull(engine.audioHealth())
        assertEquals(0, before.lateHits)
        assertEquals(0, before.inexactPassages)
        assertEquals(0, before.drumVoicesMax)

        // Paired: the table waits for the arrangement set next and is the callback's from that block on.
        engine.setDrums(TestDrums.oneClip(version = 1, steps = TestDrums.steps(DrumSound.Kick, HitLevel.Normal, 0, 4)), withNextArrangement = true)
        setArrangementOfOneTrack()
        assertEquals(1, awaitDrums { it.tableVersion == 1 }.tableVersion)

        // A tap while stopped.
        engine.triggerDrum(0, DrumSound.Kick, HitLevel.Accent)
        assertEquals(1, awaitDrums { it.triggersServed >= 1 }.triggersServed)

        // Half a second at 120 BPM passes the hits on steps 0 and 4 (beats 0 and 1).
        assertEquals(PlayResult.Started, engine.play())
        NSThread.sleepForTimeInterval(0.6)
        engine.setDrums(TestDrums.oneClip(version = 2, steps = TestDrums.steps(DrumSound.Kick, HitLevel.Soft, 8)))
        assertEquals(2, awaitDrums { it.tableVersion == 2 }.tableVersion, "a table set alone while playing")
        engine.triggerDrum(0, DrumSound.Kick, HitLevel.Soft)
        assertEquals(2, awaitDrums { it.triggersServed >= 2 }.triggersServed)
        engine.pause()

        val after = assertNotNull(engine.audioHealth())
        assertEquals(0, after.lateHits, "every hit began at its frame")
        assertEquals(0, after.inexactPassages)
        assertTrue(after.drumVoicesMax in 1..16, "drum_voices_max ${after.drumVoicesMax}")
        assertEquals(0L, after.brokenOutput)
    }

    @Test
    fun theLargestTableIsTakenWholeAndNullRemovesTheDrums() = runBlocking {
        if (!open("the largest table")) return@runBlocking
        engine.setArrangement(ArrangementSnapshot(tracks = List(ArrangementSnapshot.MAX_TRACKS) { TrackRender(1f, true) }, clips = emptyList()))
        // The engine refuses a table as a whole when one field is outside its bounds, so the acknowledged version says
        // that all 64 tracks and 256 clips were written where the struct has them.
        engine.setDrums(TestDrums.full(version = 7))
        assertEquals(7, awaitDrums { it.tableVersion == 7 }.tableVersion)
        engine.setDrums(null)
        engine.setDrums(TestDrums.oneClip(version = 8, steps = ShortArray(DrumsAudio.STEP_WORDS)))
        assertEquals(8, awaitDrums { it.tableVersion == 8 }.tableVersion)
    }

    // --- The repeat (T086) -------------------------------------------------------------------------------------------

    private val oneBar = RepeatRule(clipStartBeats = 0.0, clipEndBeats = 16.0, periodBeats = 4.0, offsetBeats = 0.0)

    /**
     * 240 BPM in 4/4, so a bar lasts a second: the drum track at index 0 with a Kick on every beat of a one-bar pattern
     * whose clip covers beats 0 to 16, a plain clip of eight seconds on track 1 and one that follows the tempo on
     * track 2, so the heads have audio to prepare through a decoder and through a stretcher. False in the bare
     * simulator process.
     */
    private suspend fun openForRepeat(test: String): Boolean {
        assertTrue(engine.loadDrumSound(DrumKit.Studio, DrumSound.Kick, oneShot()))
        if (!open(test)) return false
        engine.setTempo(Tempo(240), TimeSignature.FourFour)
        val plain = assertIs<ClipSourceResult.Opened>(engine.openClipSource(wav("plain.wav", 8.0)))
        val following = assertIs<ClipSourceResult.Opened>(engine.openClipSource(wav("following.wav", 8.0)))
        engine.setDrums(TestDrums.oneClip(version = 1, steps = TestDrums.steps(DrumSound.Kick, HitLevel.Normal, 0, 4, 8, 12)), withNextArrangement = true)
        engine.setArrangement(
            ArrangementSnapshot(
                tracks = List(3) { TrackRender(1f, true) },
                clips = listOf(
                    ClipRender(1, plain.handle, startBeats = 0.0, offsetFrames = 0, lengthFrames = 384000, sourceRate = 48000),
                    ClipRender(2, following.handle, startBeats = 0.0, offsetFrames = 0, lengthFrames = 384000, sourceRate = 48000, tempoBpm = 200),
                ),
            ),
        )
        assertEquals(1, awaitDrums { it.tableVersion == 1 }.tableVersion)
        return true
    }

    private fun millisSince(mark: TimeMark): Double = mark.elapsedNow().inWholeMicroseconds / 1000.0

    /**
     * Waits, for up to four seconds, until the audible position is within [withinBeats] of the end of the span the
     * armed rule repeats; false when that never came.
     */
    private fun awaitNearSpanEnd(withinBeats: Double): Boolean {
        val drums = DrumsSnapshot()
        val transport = TransportSnapshot()
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow().inWholeMilliseconds < 4_000) {
            engine.readDrums(drums)
            engine.readTransport(transport)
            if (drums.repeatArmed && transport.positionBeats >= drums.spanEndBeats - withinBeats && transport.positionBeats < drums.spanEndBeats) return true
            sleep(2)
        }
        return false
    }

    @Test
    fun aRuleOverOneBarIsArmedByPlayAndWraps() = runBlocking {
        if (!openForRepeat("the rule armed by play")) return@runBlocking
        engine.setRepeat(oneBar)
        sleep(100)
        assertFalse(awaitDrums { true }.repeatArmed, "stopped: no span, nothing armed")
        val asked = TimeSource.Monotonic.markNow()
        assertEquals(PlayResult.Started, engine.play())
        val armed = awaitDrums { it.repeatArmed }
        println("NativeAudioEngineDrumsTest: repeat armed ${millisSince(asked)} ms after play() was called (two clips' heads built before the clock started)")
        assertTrue(armed.repeatArmed, "play arms a rule that was set while stopped")
        assertEquals(0.0, armed.spanStartBeats)
        assertEquals(4.0, armed.spanEndBeats)

        sleep(3000)
        val drums = awaitDrums { true }
        assertTrue(drums.repeatArmed)
        assertTrue(drums.passes >= 2, "three seconds over a span of one: ${drums.passes} passes")
        val transport = TransportSnapshot()
        engine.readTransport(transport)
        assertTrue(transport.positionBeats in 0.0..4.0, "the playhead is in the span: ${transport.positionBeats}")
        engine.pause()
        assertFalse(awaitDrums { !it.repeatArmed }.repeatArmed, "pause disarms")

        val health = assertNotNull(engine.audioHealth())
        assertEquals(0, health.inexactPassages, "every wrap found its heads")
        assertEquals(0, health.lateHits)
        assertEquals(0L, health.brokenOutput)
    }

    @Test
    fun aRuleSetWhilePlayingIsArmedOnceBuiltAndTenReplacementsCostNoPassage() = runBlocking {
        if (!openForRepeat("the rule set while playing and its replacements")) return@runBlocking
        assertEquals(PlayResult.Started, engine.play())
        sleep(200)
        val asked = TimeSource.Monotonic.markNow()
        engine.setRepeat(oneBar)
        val armed = awaitDrums { it.repeatArmed }
        println("NativeAudioEngineDrumsTest: repeat armed ${millisSince(asked)} ms after setRepeat while playing (a plain and a stretched head)")
        assertTrue(armed.repeatArmed, "a rule set while playing is armed once its heads are built")

        // The same clip with another period, alternately two bars and one, 50 ms (a fifth of a beat) before a span's end.
        val twoBars = oneBar.copy(periodBeats = 8.0)
        var replaced = 0
        repeat(10) { pass ->
            assertTrue(awaitNearSpanEnd(withinBeats = 0.2), "pass $pass: the playhead never came near the span's end")
            engine.setRepeat(if (pass % 2 == 0) twoBars else oneBar)
            replaced++
            sleep(150) // past that end, whichever rule it was
        }
        assertEquals(10, replaced)
        val drums = awaitDrums { it.repeatArmed }
        assertTrue(drums.repeatArmed, "a rule is armed after the last replacement")
        engine.pause()

        val health = assertNotNull(engine.audioHealth())
        assertEquals(0, health.inexactPassages, "no rule change costs a passage")
        assertEquals(0, health.lateHits)
        assertEquals(0L, health.brokenOutput)
    }

    @Test
    fun clearingTheRuleLetsPlaybackRunOn() = runBlocking {
        if (!openForRepeat("the cleared rule")) return@runBlocking
        engine.setRepeat(oneBar)
        assertEquals(PlayResult.Started, engine.play())
        assertTrue(awaitDrums { it.repeatArmed }.repeatArmed)
        engine.setRepeat(null)
        assertFalse(awaitDrums { !it.repeatArmed }.repeatArmed)
        sleep(1300)
        val transport = TransportSnapshot()
        engine.readTransport(transport)
        assertTrue(transport.positionBeats > 4.0, "past the span's end without a wrap: ${transport.positionBeats}")
        engine.pause()
    }

    /** Without a transport the calls are refused by state and the read is zeros: the seam holds in every process. */
    @Test
    fun withoutATransportTheReadIsZerosAndTheCallsAreHarmless() {
        engine.setDrums(TestDrums.oneClip(version = 3, steps = ShortArray(DrumsAudio.STEP_WORDS)))
        engine.setDrums(null, withNextArrangement = true)
        engine.triggerDrum(0, DrumSound.Kick, HitLevel.Normal)
        engine.setRepeat(oneBar)
        engine.setRepeat(oneBar, atSpanEnd = true)
        engine.setRepeat(null)
        val drums = DrumsSnapshot().apply { tableVersion = 99 }
        engine.readDrums(drums)
        assertEquals(0, drums.tableVersion)
        assertEquals(0, drums.triggersServed)
        assertFalse(drums.repeatArmed)
    }
}
