package audio.tembra.ui.session

import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.RemoveEffect
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.DemoProjectIds
import audio.tembra.data.projects.FakeDrumKitSource
import audio.tembra.data.projects.FakeProjectRepository
import audio.tembra.data.projects.WaveformOverview
import audio.tembra.data.timeline.FakeTimelinePreferences
import audio.tembra.engine.EffectLevels
import audio.tembra.engine.EffectsAudio
import audio.tembra.engine.FakeAudioEngine
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.platform.FakeAudioRouteMonitor
import audio.tembra.ui.platform.FakeBackgroundPlaybackHost
import audio.tembra.ui.platform.FakeMicrophonePermission
import audio.tembra.ui.platform.MicrophonePermissionStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The live spectrum's way through the session (feature 013, T177; spec FR-073, FR-076; contracts/engine-c-abi-v9.md
 * "Revision 10"): while a watched slot's effect is an equaliser and the transport is open, one loop reads each such
 * slot at most thirty times a second off the session's thread, and [ProjectSession.spectrumTelemetry] hands the
 * latest bands to the draw phase without an engine call. Against the fake engine, on virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectSessionSpectrumTest {

    /**
     * Stands in for the background dispatcher the reads run on: it runs its work on the test's scheduler and knows
     * whether a piece of that work is running now.
     */
    private class BackgroundDispatcher(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
        var running = false
            private set

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            delegate.dispatch(
                context,
                Runnable {
                    running = true
                    try {
                        block.run()
                    } finally {
                        running = false
                    }
                },
            )
        }
    }

    private val dispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val demo = DemoProject.build(DemoProjectIds.fixed())
    private val drumsRack = RackTarget.Track(demo.tracks[0].id)
    private val bassRack = RackTarget.Track(demo.tracks[1].id)
    private val engine = FakeAudioEngine()
    private val host = FakeBackgroundPlaybackHost()
    private val repository = FakeProjectRepository(initial = listOf(demo))
    private val background = BackgroundDispatcher(dispatcher)
    private val session = ProjectSession(
        repository = repository,
        audio = engine,
        metronome = engine,
        effects = engine,
        drums = engine,
        automation = engine,
        kits = FakeDrumKitSource(),
        preferences = FakeMetronomePreferences(),
        host = host,
        recording = RecordingController(
            audio = engine,
            permission = FakeMicrophonePermission(MicrophonePermissionStatus.Granted),
            routes = FakeAudioRouteMonitor(),
            host = host,
            preferences = FakeTimelinePreferences(),
            repository = repository,
            scope = scope,
            clock = { 1_000L },
            tokens = { "take-1" },
            mirrorIntervalMs = 100,
        ),
        armed = AutomationViewStore(),
        scope = scope,
        overviewReader = { WaveformOverview(channels = 1, frames = 512, completedBaseBuckets = 2, levels = emptyList()) },
        ioDispatcher = background,
        engineDispatcher = EngineTestDispatcher(dispatcher, engine),
        clock = dispatcher.scheduler.timeSource,
        endWatchIntervalMs = Long.MAX_VALUE, // the end-of-project watcher would keep virtual time from running dry
    )

    private val eqId = EffectId("eq")
    private val secondEqId = EffectId("eq-2")
    private val compressorId = EffectId("compressor")

    /** The engine's reads per slot, and how many of them ran on the background dispatcher. */
    private val reads = IntArray(EffectLevels.SLOTS)
    private var readsInBackground = 0
    private val sizes = mutableSetOf<Int>()

    @AfterTest
    fun tearDown() = scope.cancel()

    /**
     * `runTest` advances the virtual clock until idle once the body returns, and the spectrum's loop never goes idle
     * while an equaliser is watched, so the session's scope is cancelled first.
     */
    private fun spectrumTest(block: suspend TestScope.() -> Unit): TestResult = runTest(dispatcher) {
        try {
            block()
        } finally {
            scope.cancel()
        }
    }

    /** The demo open with an equaliser and a compressor on the drums and a second equaliser on the bass: the engine's effects 1, 2 and 3. */
    private suspend fun TestScope.openWithEffects() {
        session.start()
        runCurrent()
        session.open(demo.id)
        runCurrent()
        assertNull(session.edit(AddEffect(drumsRack, EffectType.ParametricEq, eqId)))
        assertNull(session.edit(AddEffect(drumsRack, EffectType.Compressor, compressorId)))
        assertNull(session.edit(AddEffect(bassRack, EffectType.ParametricEq, secondEqId)))
        // Each read answers its slot in band 0, the handle the slot names in band 1 and its own number in the last band.
        engine.scriptedSpectrum = { slot, into ->
            reads[slot]++
            if (background.running) readsInBackground++
            sizes += into.size
            into[0] = -10f - slot
            into[1] = engine.watched[slot].toFloat()
            into[into.lastIndex] = reads[slot].toFloat()
        }
    }

    private fun bands() = FloatArray(SpectrumTelemetry.BANDS) { 1f }

    private fun FloatArray.allAtTheFloor() = all { it == SpectrumTelemetry.FLOOR_DB }

    @Test
    fun theBandsOfAWatchedEqualiserArriveAndAreHandedOutWithoutAnEngineCall() = spectrumTest {
        openWithEffects()
        val slot = session.watchEffect(eqId)
        assertEquals(0, slot)
        val into = bands()
        assertFalse(session.spectrumTelemetry.read(slot, into), "nothing has been read yet")
        assertTrue(into.allAtTheFloor())

        runCurrent()
        assertEquals(1, reads[0])
        assertEquals(1, readsInBackground, "the engine is read on the background dispatcher")
        assertEquals(setOf(SpectrumTelemetry.BANDS), sizes, "the plot's 96 bands are what the engine is asked for")
        assertTrue(session.spectrumTelemetry.read(slot, into))
        assertEquals(-10f, into[0])
        assertEquals(1f, into.last())

        // The draw phase reads as often as it likes: a copy of what the session holds, never an engine call.
        repeat(120) { assertTrue(session.spectrumTelemetry.read(slot, bands())) }
        assertEquals(1, engine.readSpectrumCount)

        advanceTimeBy(40)
        assertEquals(2, reads[0])
        assertTrue(session.spectrumTelemetry.read(slot, into))
        assertEquals(2f, into.last(), "the latest bands")

        // Any other slot, and none at all: nothing, at the floor.
        for (other in listOf(1, 7, 8, -1)) {
            val none = bands()
            assertFalse(session.spectrumTelemetry.read(other, none), "slot $other")
            assertTrue(none.allAtTheFloor(), "slot $other")
        }
        // A caller with fewer bands gets the first ones; one with more gets the floor above the session's.
        val few = FloatArray(4) { 1f }
        assertTrue(session.spectrumTelemetry.read(slot, few))
        assertEquals(-10f, few[0])
        val many = FloatArray(SpectrumTelemetry.BANDS + 3) { 1f }
        assertTrue(session.spectrumTelemetry.read(slot, many))
        assertEquals(2f, many[SpectrumTelemetry.BANDS - 1])
        assertEquals(SpectrumTelemetry.FLOOR_DB, many.last())
    }

    @Test
    fun aCompressorsSlotGetsNoSpectrumAndStartsNoLoop() = spectrumTest {
        openWithEffects()
        val slot = session.watchEffect(compressorId)
        assertEquals(0, slot)
        advanceTimeBy(2_000)
        assertEquals(0, engine.readSpectrumCount, "only an equaliser's slot is read")
        val into = bands()
        assertFalse(session.spectrumTelemetry.read(slot, into))
        assertTrue(into.allAtTheFloor())
    }

    @Test
    fun eachWatchedEqualiserIsReadAtMostThirtyTimesASecondAndACompressorNever() = spectrumTest {
        openWithEffects()
        assertEquals(0, session.watchEffect(eqId))
        assertEquals(1, session.watchEffect(compressorId))
        assertEquals(2, session.watchEffect(secondEqId))
        var before = reads.copyOf()
        repeat(5) { second ->
            advanceTimeBy(1_000)
            for (slot in listOf(0, 2)) {
                val inTheSecond = reads[slot] - before[slot]
                assertTrue(inTheSecond in 25..30, "slot $slot was read $inTheSecond times in second $second")
            }
            before = reads.copyOf()
        }
        assertEquals(0, reads[1], "the compressor's slot")
        assertEquals(engine.readSpectrumCount, readsInBackground, "every read ran on the background dispatcher")
        val first = bands()
        val second = bands()
        assertTrue(session.spectrumTelemetry.read(0, first))
        assertTrue(session.spectrumTelemetry.read(2, second))
        assertEquals(-10f, first[0])
        assertEquals(-12f, second[0], "each slot holds its own bands")
        assertFalse(session.spectrumTelemetry.read(1, bands()))
    }

    @Test
    fun theLoopEndsWithTheLastHolderOfTheLastEqualiserAndStartsAgainWithTheNext() = spectrumTest {
        openWithEffects()
        assertEquals(0, session.watchEffect(eqId))
        assertEquals(0, session.watchEffect(eqId), "the inline row and the settings screen share the slot")
        assertEquals(1, session.watchEffect(secondEqId))
        advanceTimeBy(500)
        val both = reads.copyOf()
        assertTrue(both[0] > 10 && both[1] > 10, "both were read: ${both.toList()}")

        session.unwatchEffect(0)
        advanceTimeBy(500)
        assertTrue(reads[0] > both[0], "a holder of the first is left")
        session.unwatchEffect(0)
        val firstEnded = reads[0]
        advanceTimeBy(500)
        assertEquals(firstEnded, reads[0], "the first equaliser's slot is read no more")
        assertTrue(reads[1] > both[1] + 20, "the second one's still is")
        val into = bands()
        assertFalse(session.spectrumTelemetry.read(0, into), "its picture went with its watch")
        assertTrue(into.allAtTheFloor())

        session.unwatchEffect(1)
        val ended = engine.readSpectrumCount
        advanceTimeBy(3_000)
        assertEquals(ended, engine.readSpectrumCount, "no equaliser is watched: the loop has ended")
        assertFalse(session.spectrumTelemetry.read(1, bands()))

        // The slot goes to a compressor: still nothing. Then to an equaliser again: the loop is back.
        assertEquals(0, session.watchEffect(compressorId))
        advanceTimeBy(500)
        assertEquals(ended, engine.readSpectrumCount)
        val beforeTheNext = reads[1]
        assertEquals(1, session.watchEffect(eqId))
        advanceTimeBy(500)
        assertTrue(reads[1] > beforeTheNext + 10, "the equaliser in slot 1 is read")
        assertTrue(session.spectrumTelemetry.read(1, into))
        assertEquals(-11f, into[0])
        assertFalse(session.spectrumTelemetry.read(0, bands()), "the compressor's slot")
    }

    @Test
    fun neverTwoReadsOfASlotCloserThanTheLoopsPeriodAlsoAcrossAReleaseAndANewWatch() = spectrumTest {
        openWithEffects()
        val times = mutableListOf<Long>()
        val script = engine.scriptedSpectrum
        engine.scriptedSpectrum = { slot, into ->
            times += testScheduler.currentTime
            script?.invoke(slot, into)
        }
        assertEquals(0, session.watchEffect(eqId))
        advanceTimeBy(100)
        // The card closes and opens again at once, several times.
        repeat(4) {
            session.unwatchEffect(0)
            assertEquals(0, session.watchEffect(eqId))
            advanceTimeBy(7)
        }
        advanceTimeBy(200)
        assertTrue(times.size > 6, "reads at $times")
        val closest = times.zipWithNext { a, b -> b - a }.min()
        assertTrue(closest >= SpectrumPoller.PERIOD_MILLIS, "two reads $closest ms apart: $times")
        assertTrue(1_000 / SpectrumPoller.PERIOD_MILLIS <= 30, "thirty a second at most")
    }

    /** What the session does while the engine works on a read, stood in for by the fake's script calling it. */
    private fun whileTheSecondReadOfSlotZeroRuns(action: () -> Unit) {
        val script = engine.scriptedSpectrum
        var done = false
        engine.scriptedSpectrum = { slot, into ->
            script?.invoke(slot, into)
            if (slot == 0 && reads[0] == 2 && !done) {
                done = true
                action()
            }
        }
    }

    @Test
    fun aReadThatReturnsAfterItsWatchEndedIsDropped() = spectrumTest {
        openWithEffects()
        whileTheSecondReadOfSlotZeroRuns { session.unwatchEffect(0) }  // the card closes
        assertEquals(0, session.watchEffect(eqId))
        runCurrent()
        assertTrue(session.spectrumTelemetry.read(0, bands()))
        advanceTimeBy(40)
        assertEquals(2, reads[0], "the read that was in flight ran")
        val into = bands()
        assertFalse(session.spectrumTelemetry.read(0, into), "and its bands were not taken")
        assertTrue(into.allAtTheFloor())
        advanceTimeBy(1_000)
        assertEquals(2, reads[0], "the loop ended with the watch")
    }

    @Test
    fun aReadAskedForOneWatchIsNeverShownForTheNextHolderOfItsSlot() = spectrumTest {
        openWithEffects()
        // The first equaliser's card closes and the second one's opens while the engine works: the slot is the same.
        whileTheSecondReadOfSlotZeroRuns {
            session.unwatchEffect(0)
            assertEquals(0, session.watchEffect(secondEqId))
        }
        assertEquals(0, session.watchEffect(eqId))
        runCurrent()
        val into = bands()
        assertTrue(session.spectrumTelemetry.read(0, into))
        assertEquals(1f, into[1], "the first equaliser, the engine's effect 1")
        advanceTimeBy(40)
        assertEquals(2, reads[0])
        assertFalse(session.spectrumTelemetry.read(0, into), "what was read for the first is not the second one's picture")
        advanceTimeBy(SpectrumPoller.PERIOD_MILLIS)
        assertEquals(3, reads[0])
        assertTrue(session.spectrumTelemetry.read(0, into))
        assertEquals(3f, into[1], "the second equaliser, the engine's effect 3")
    }

    @Test
    fun aSlotThatIsReleasedAndTakenAgainWhileAnotherKeepsTheLoopRunningStartsFromNothing() = spectrumTest {
        openWithEffects()
        // Slot 1's equaliser keeps the loop alive; slot 0 is let go and taken again while the engine works on it.
        whileTheSecondReadOfSlotZeroRuns {
            session.unwatchEffect(0)
            assertEquals(0, session.watchEffect(eqId))
        }
        assertEquals(0, session.watchEffect(eqId))
        assertEquals(1, session.watchEffect(secondEqId))
        runCurrent()
        assertTrue(session.spectrumTelemetry.read(0, bands()))
        advanceTimeBy(40)
        assertEquals(2, reads[0])
        assertEquals(2, reads[1])
        assertFalse(session.spectrumTelemetry.read(0, bands()), "the new watch has no reading yet")
        val other = bands()
        assertTrue(session.spectrumTelemetry.read(1, other), "the slot beside it is untouched")
        assertEquals(2f, other.last())
        advanceTimeBy(SpectrumPoller.PERIOD_MILLIS)
        val into = bands()
        assertTrue(session.spectrumTelemetry.read(0, into))
        assertEquals(3f, into.last())
    }

    @Test
    fun theLoopEndsWhenTheTransportClosesAndIsBackWithItsNewHandles() = spectrumTest {
        openWithEffects()
        assertEquals(0, session.watchEffect(eqId))
        advanceTimeBy(500)
        val into = bands()
        assertTrue(session.spectrumTelemetry.read(0, into))
        assertEquals(1f, into[1], "the engine's effect 1")

        // Another destination takes the device: the transport closes, and with it the picture and the loop.
        session.transportHostVisible(false)
        runCurrent()
        val closed = engine.readSpectrumCount
        assertFalse(session.spectrumTelemetry.read(0, into))
        assertTrue(into.allAtTheFloor())
        advanceTimeBy(3_000)
        assertEquals(closed, engine.readSpectrumCount, "no read while the transport is closed")

        // Back on the Timeline: the card kept its slot, the new transport's equaliser is read.
        session.transportHostVisible(true)
        advanceTimeBy(1_000)
        assertTrue(engine.readSpectrumCount > closed + 10, "the loop is back")
        assertTrue(session.spectrumTelemetry.read(0, into))
        assertEquals(engine.watched[0].toFloat(), into[1])
        assertTrue(engine.watched[0] > 3, "a handle of the new transport")
        assertEquals(emptyList(), engine.refusedEffectCalls)
    }

    @Test
    fun theLoopEndsWhenTheProjectCloses() = spectrumTest {
        openWithEffects()
        assertEquals(0, session.watchEffect(eqId))
        advanceTimeBy(500)
        assertTrue(reads[0] > 10)
        session.open(ProjectId("nope"))  // the open project closes; nothing takes its place
        runCurrent()
        val closed = engine.readSpectrumCount
        advanceTimeBy(3_000)
        assertEquals(closed, engine.readSpectrumCount)
        val into = bands()
        assertFalse(session.spectrumTelemetry.read(0, into))
        assertTrue(into.allAtTheFloor())
    }

    @Test
    fun anEqualiserThatIsRemovedIsReadNoMoreAndAgainOnceUndoBringsItBack() = spectrumTest {
        openWithEffects()
        assertEquals(0, session.watchEffect(eqId))
        advanceTimeBy(500)
        assertNull(session.edit(RemoveEffect(drumsRack, eqId)))
        val removed = reads[0]
        advanceTimeBy(1_000)
        assertEquals(removed, reads[0], "the engine holds no such effect")
        assertFalse(session.spectrumTelemetry.read(0, bands()))
        session.undo()
        advanceTimeBy(1_000)
        assertTrue(reads[0] > removed + 20, "it is back, and so is its picture")
        val into = bands()
        assertTrue(session.spectrumTelemetry.read(0, into))
        assertEquals(engine.watched[0].toFloat(), into[1])
    }

    @Test
    fun aReadTheEngineRefusesLeavesTheSlotWithoutBands() = spectrumTest {
        // What a real engine never does for the session's arguments; the seam's `false` still shows nothing.
        var refuse = false
        val moody = object : EffectsAudio by engine {
            override fun readSpectrum(slot: Int, into: FloatArray): Boolean {
                into.fill(if (refuse) EffectsAudio.SPECTRUM_FLOOR_DB else -30f)
                return !refuse
            }
        }
        val poller = SpectrumPoller(moody, background, scope, dispatcher.scheduler.timeSource)
        poller.watch(0b100)
        runCurrent()
        val into = bands()
        assertTrue(poller.read(2, into))
        assertEquals(-30f, into[50])
        refuse = true
        advanceTimeBy(100)
        assertFalse(poller.read(2, into))
        assertTrue(into.allAtTheFloor())
        poller.watch(0)
    }

    @Test
    fun theBandLayoutIsTheEnginesTwentyHertzToTwentyKilohertzByEqualRatios() {
        assertEquals(96, SpectrumTelemetry.BANDS)
        assertEquals(-120f, SpectrumTelemetry.FLOOR_DB)
        assertEquals(20f, SpectrumTelemetry.bandEdgeHz(0))
        assertTrue(abs(SpectrumTelemetry.bandEdgeHz(SpectrumTelemetry.BANDS) - 20_000f) < 1f)
        assertTrue(abs(SpectrumTelemetry.bandEdgeHz(32) - 200f) < 0.01f, "a decade every 32 bands")
        // The band that holds 1 kHz, as the engine's own test names it.
        assertTrue(SpectrumTelemetry.bandEdgeHz(54) <= 1_000f && 1_000f < SpectrumTelemetry.bandEdgeHz(55))
        val centre = SpectrumTelemetry.bandCentreHz(54)
        assertTrue(centre > SpectrumTelemetry.bandEdgeHz(54) && centre < SpectrumTelemetry.bandEdgeHz(55))
        assertTrue(abs(centre * centre - SpectrumTelemetry.bandEdgeHz(54) * SpectrumTelemetry.bandEdgeHz(55)) < 5f, "the centre on the pitch axis")
    }
}
