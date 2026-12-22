package audio.tembra.ui.session

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.KitRef
import audio.tembra.core.drums.Swing
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.PaintHit
import audio.tembra.core.project.SetHit
import audio.tembra.core.project.SetKit
import audio.tembra.core.project.SetSwing
import audio.tembra.core.project.TrackId
import audio.tembra.engine.FakeAudioEngine
import audio.tembra.engine.perf.PerfBuild
import audio.tembra.engine.perf.PerfSection
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The three intervals that end at the engine's word (feature 014, T134; contracts/perf-instrumentation.md "Sections"):
 * `engine.padToSound` from a tap to `triggersServed` rising, `pads.kitChange` from a kit's choice to the callback
 * playing the table that carries it, `engine.editToSound` from a step's change while the project plays to the same
 * acknowledgement. Each is opened at the call and closed by the 1 ms poll of `readDrums`, against [FakeAudioEngine]'s
 * scripted `drumsSnapshot` on virtual time; the intervals go to a recording double in place of `PerfTrace.animation`.
 * Outside a measurement build the session makes no watcher at all, so nothing reads the drums' state.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DrumsAckWatcherTest {

    private val engine = FakeAudioEngine()
    private val events = mutableListOf<String>()
    private var playing = false
    private val track = TrackId("drums")
    private val clip = ClipId("pattern")
    private var harness: DrumsTestSession? = null

    @AfterTest
    fun tearDown() {
        harness?.close()
    }

    /** A watcher whose poll runs on the test's scheduler and whose intervals are recorded with their virtual times. */
    private fun TestScope.watcher(): DrumsAckWatcher = DrumsAckWatcher(
        drums = engine,
        scope = backgroundScope,
        dispatcher = StandardTestDispatcher(testScheduler),
        playing = { playing },
        interval = { section, wait ->
            events += "begin ${section.name} at ${testScheduler.currentTime}"
            try {
                wait()
            } finally {
                events += "end ${section.name} at ${testScheduler.currentTime}"
            }
        },
    )

    @Test
    fun aTapIsOpenedAtTheCallAndClosedWhenTheCallbackServesIt() = runTest {
        val acks = watcher()
        engine.drumsSnapshot.triggersServed = 3
        advanceTimeBy(10)
        acks.padPressed()
        assertEquals(listOf("begin ENGINE_PAD_TO_SOUND at 10"), events, "opened at the call, before the poll's first wait")
        advanceTimeBy(5)
        runCurrent()
        assertEquals(1, events.size, "still open while the count stands")
        engine.drumsSnapshot.triggersServed = 4
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("begin ENGINE_PAD_TO_SOUND at 10", "end ENGINE_PAD_TO_SOUND at 16"), events)
    }

    @Test
    fun aKitIsClosedByTheTableThatCarriesItNotAnEarlierOne() = runTest {
        val acks = watcher()
        engine.drumsSnapshot.tableVersion = 4
        acks.tableSent(SetKit(track, KitRef.of(DrumKit.Electro)), version = 6)
        assertEquals(listOf("begin PADS_KIT_CHANGE at 0"), events)
        engine.drumsSnapshot.tableVersion = 5
        advanceTimeBy(3)
        runCurrent()
        assertEquals(1, events.size, "the table before the kit's does not close it")
        engine.drumsSnapshot.tableVersion = 6
        advanceTimeBy(1)
        runCurrent()
        assertEquals("end PADS_KIT_CHANGE at 4", events.last())
    }

    @Test
    fun aStepChangeIsMeasuredWhilePlayingOnly() = runTest {
        val acks = watcher()
        acks.tableSent(SetHit(clip, DrumSound.Kick, bar = 0, step = 0, level = HitLevel.Normal), version = 1)
        assertEquals(emptyList(), events, "stopped, a step's change is not on its way to the ear")

        playing = true
        acks.tableSent(PaintHit(clip, DrumSound.Snare, bar = 0, step = 4, level = HitLevel.Accent), version = 2)
        assertEquals(listOf("begin ENGINE_EDIT_TO_SOUND at 0"), events)
        engine.drumsSnapshot.tableVersion = 2
        advanceTimeBy(1)
        runCurrent()
        assertEquals("end ENGINE_EDIT_TO_SOUND at 1", events.last())

        events.clear()
        acks.tableSent(SetSwing(track, Swing(30)), version = 3)
        assertEquals(emptyList(), events, "a swing is neither a step nor a kit")
    }

    @Test
    fun oneIntervalOfASectionIsOpenAtATime() = runTest {
        val acks = watcher()
        acks.padPressed()
        acks.padPressed()
        playing = true
        acks.tableSent(SetHit(clip, DrumSound.Kick, bar = 0, step = 0, level = HitLevel.Normal), version = 1)
        assertEquals(listOf("begin ENGINE_PAD_TO_SOUND at 0", "begin ENGINE_EDIT_TO_SOUND at 0"), events, "the second tap is not measured")
        engine.drumsSnapshot.triggersServed = 2
        engine.drumsSnapshot.tableVersion = 1
        advanceTimeBy(1)
        runCurrent()
        acks.padPressed()
        assertEquals("begin ENGINE_PAD_TO_SOUND at 1", events.last(), "a tap after the answer opens the next one")
        acks.close()
    }

    @Test
    fun anIntervalTheEngineNeverAnswersEndsAtItsBoundOrWhenTheTransportCloses() = runTest {
        val acks = watcher()
        acks.padPressed()
        advanceTimeBy(DrumsAckWatcher.GIVE_UP_MS + 1)
        runCurrent()
        assertEquals("end ENGINE_PAD_TO_SOUND at ${DrumsAckWatcher.GIVE_UP_MS}", events.last())

        acks.tableSent(SetKit(track, KitRef.of(DrumKit.Vintage)), version = 9)
        advanceTimeBy(20)
        acks.close()
        runCurrent()
        assertTrue(events.last().startsWith("end PADS_KIT_CHANGE"), "a closing transport takes its table with it: ${events.last()}")
    }

    @Test
    fun outsideAMeasurementBuildTheSessionNeverReadsTheDrums() = runTest(StandardTestDispatcher()) {
        if (PerfBuild.PERF_ENABLED) return@runTest // a measurement build's session does watch
        val beat = DrumProjects.withDrums()
        val t = DrumsTestSession(StandardTestDispatcher(testScheduler), beat).also { harness = it }
        t.open(this, beat)
        t.session.triggerSound(DrumProjects.drumTrack, DrumSound.Kick, HitLevel.Normal)
        t.session.edit(SetKit(DrumProjects.drumTrack, KitRef.of(DrumKit.LoFi)))
        t.session.play()
        runCurrent()
        t.session.edit(SetHit(DrumProjects.pattern, DrumSound.Kick, bar = 0, step = 2, level = HitLevel.Normal))
        advanceTimeBy(50)
        t.session.pause()
        runCurrent()
        assertEquals(0, t.engine.readDrumsCount)
        t.close()
    }
}
