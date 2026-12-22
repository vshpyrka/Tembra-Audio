package audio.tembra.engine

import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.engine.TestAutomation.ARGUMENT_ERROR
import audio.tembra.engine.TestAutomation.OK
import audio.tembra.engine.TestAutomation.STATE_ERROR
import audio.tembra.engine.TestAutomation.knob
import audio.tembra.engine.TestAutomation.pan
import audio.tembra.engine.TestAutomation.points
import audio.tembra.engine.TestAutomation.ramp
import audio.tembra.engine.TestAutomation.volume
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSThread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * The real engine's automation through the cinterop actual (feature 015, contracts/engine-c-abi-v13.md "Kotlin
 * seam"; T022): the crossing itself. The structs cross intact, which the engine shows by taking curves it would
 * refuse were a field elsewhere than its struct has it; each refusal's code comes back; the state reports what was
 * published, what the callback applied and how many curves it plays after a block; a table paired with the next
 * arrangement waits for it; and the health record carries automation's two fields. Nothing here is about timing or
 * sound: those are the engine's own tests'.
 *
 * The bare simulator test process has no output unit (feature 003): there the open reports the device error and the
 * checks that need a transport are skipped, as the drums' are; the simulator app and the devices run them. The state
 * refusals and the closed-transport read run in every process. The Mac's output is muted by the run.
 */
class NativeAudioEngineAutomationTest {
    private val engine = NativeAudioEngine()

    @AfterTest
    fun tearDown() {
        runBlocking { engine.closeTransport() }
    }

    private fun sleep(millis: Long) = NSThread.sleepForTimeInterval(millis / 1000.0)

    /**
     * The transport open in 4/4 at 120 BPM with two tracks without clips; false in the bare simulator process, where
     * [test] is reported as skipped.
     */
    private suspend fun open(test: String): Boolean {
        val opened = engine.openTransport()
        if (opened != TransportOpenResult.Opened) {
            println("NativeAudioEngineAutomationTest: no output unit in this simulator process ($opened); $test skipped")
            return false
        }
        engine.setTempo(Tempo(120), TimeSignature.FourFour)
        setArrangementOf(2)
        return true
    }

    private fun setArrangementOf(tracks: Int) = engine.setArrangement(ArrangementSnapshot(tracks = List(tracks) { TrackRender(1f, true) }, clips = emptyList()))

    private fun read(): AutomationSnapshot = AutomationSnapshot().also(engine::readAutomation)

    /** Polls the automation's state for up to two seconds until [accept]; returns the last read. */
    private fun await(accept: (AutomationSnapshot) -> Boolean): AutomationSnapshot {
        val state = AutomationSnapshot()
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow().inWholeMilliseconds < 2_000) {
            engine.readAutomation(state)
            if (accept(state)) return state
            sleep(5)
        }
        engine.readAutomation(state)
        return state
    }

    /** The callback has taken everything published and plays [curves] curves. */
    private fun awaitApplied(curves: Int): AutomationSnapshot = await { it.applied == it.published && it.curves == curves }.also {
        assertEquals(it.published, it.applied, "the callback took the newest table")
        assertEquals(curves, it.curves)
    }

    @Test
    fun curvesCrossIntactAndTheStateReportsThemAfterABlock() = runBlocking {
        if (!open("the crossing of curves and the state")) return@runBlocking
        assertEquals(0, read().published, "the table is empty when the transport opens")
        val compressor = engine.createEffect(TestEffects.COMPRESSOR, TestEffects.defaults(TestEffects.COMPRESSOR), TestEffects.defaults(TestEffects.COMPRESSOR).size)
        assertTrue(compressor > 0)
        engine.setRack(0, intArrayOf(compressor), 1)

        assertEquals(OK, engine.setAutomationResult(volume(0)))
        assertEquals(OK, engine.setAutomationResult(pan(1, points(0.0, 2.0, 2.0, 8.0))), "two points at one place are a sudden change")
        assertEquals(OK, engine.setAutomationResult(volume(AutomationAudio.MASTER_TARGET, points(0.0, 16.0, value = 1f, travel = 1f))))
        assertEquals(OK, engine.setAutomationResult(knob(0, compressor, param = 0, points = points(0.0, 4.0, value = 30f))))
        assertEquals(4, awaitApplied(curves = 4).published)

        // The longest curve: 4 000 points, each of whose fields the engine checks, in a buffer that grew for it.
        assertEquals(OK, engine.setAutomationResult(pan(0, ramp(AutomationAudio.MAX_POINTS))))
        awaitApplied(curves = 5)

        // No points removes a curve; removing one that is not there is no refusal.
        assertEquals(OK, engine.setAutomationResult(volume(0, EnginePoints.None)))
        assertEquals(OK, engine.setAutomationResult(pan(40, EnginePoints.None)))
        awaitApplied(curves = 4)
    }

    @Test
    fun aTableReplacesEveryCurveAndAPairedOneWaitsForTheArrangement() = runBlocking {
        if (!open("the table and its pairing")) return@runBlocking
        assertEquals(OK, engine.setAutomationResult(volume(0)))
        awaitApplied(curves = 1)

        // A curve without points is left out, and of two for one setting the later stands.
        val table = listOf(volume(1), pan(1), pan(0, EnginePoints.None), volume(1, ramp(64)), volume(AutomationAudio.MASTER_TARGET, ramp(AutomationAudio.MAX_POINTS)))
        assertEquals(OK, engine.setAutomationTableResult(table, withNextArrangement = false))
        awaitApplied(curves = 3)

        // Paired: nothing of it is applied until the next arrangement is, however long that takes.
        val published = read().published
        assertEquals(OK, engine.setAutomationTableResult(listOf(volume(0)), withNextArrangement = true))
        sleep(200)
        val waiting = read()
        assertEquals(published + 1, waiting.published)
        assertEquals(published, waiting.applied, "a paired table was applied before its arrangement")
        assertEquals(3, waiting.curves)
        setArrangementOf(1)
        awaitApplied(curves = 1)

        // No curves removes all automation.
        assertEquals(OK, engine.setAutomationTableResult(emptyList(), withNextArrangement = false))
        awaitApplied(curves = 0)
    }

    @Test
    fun eachRefusalsCodeComesBackAndThePreviousCurveStands() = runBlocking {
        if (!open("the refusals by a value")) return@runBlocking
        assertEquals(OK, engine.setAutomationResult(volume(0)))
        val standing = awaitApplied(curves = 1).published
        for ((what, curve) in TestAutomation.refused) {
            assertEquals(ARGUMENT_ERROR, engine.setAutomationResult(curve), what)
        }
        // A table is refused whole, for one curve of it and for more curves than a table holds.
        assertEquals(ARGUMENT_ERROR, engine.setAutomationTableResult(listOf(volume(1), TestAutomation.refused.first().second), withNextArrangement = false))
        val tooMany = List(AutomationAudio.MAX_CURVES + 1) { knob(it % 64, effect = 1 + it / 64, param = 0) }
        assertEquals(ARGUMENT_ERROR, engine.setAutomationTableResult(tooMany, withNextArrangement = false))
        sleep(50)
        val after = read()
        assertEquals(standing, after.published, "a refused call published a table")
        assertEquals(1, after.curves)

        // The most a table holds is taken: 6 400 curves, whose effects are not alive and are passed over.
        assertEquals(OK, engine.setAutomationTableResult(tooMany.dropLast(1), withNextArrangement = false))
        awaitApplied(curves = AutomationAudio.MAX_CURVES)
        assertEquals(ARGUMENT_ERROR, engine.setAutomationResult(volume(0)), "a table that already holds 6 400 other curves")
        assertEquals(OK, engine.setAutomationResult(tooMany.first().copy(points = points(0.0, 1.0, value = 500f))), "a curve it already holds is replaced")
    }

    @Test
    fun theHealthRecordCarriesAutomationsTwoFields() = runBlocking {
        if (!open("the health record's two fields")) return@runBlocking
        val before = assertNotNull(engine.audioHealth())
        assertEquals(0, before.automationLate)
        assertEquals(0, before.automationCurvesMax)
        assertEquals(OK, engine.setAutomationTableResult(listOf(volume(0), pan(0), volume(1)), withNextArrangement = false))
        awaitApplied(curves = 3)
        assertEquals(OK, engine.setAutomationResult(pan(0, EnginePoints.None)))
        awaitApplied(curves = 2)
        val after = assertNotNull(engine.audioHealth())
        assertEquals(3, after.automationCurvesMax, "the most curves in an applied table since the transport opened")
        assertEquals(0, after.automationLate)
        assertEquals(0L, after.brokenOutput)
    }

    /** Without a transport the calls are refused by state and the read is zeros: the seam holds in every process. */
    @Test
    fun withoutATransportTheCallsAreRefusedByStateAndTheReadIsZeros() = runBlocking {
        assertEquals(STATE_ERROR, engine.setAutomationResult(volume(0)))
        assertEquals(STATE_ERROR, engine.setAutomationTableResult(listOf(volume(0)), withNextArrangement = true))
        assertEquals(STATE_ERROR, engine.setAutomationTableResult(emptyList(), withNextArrangement = false))
        engine.setAutomation(volume(0))
        engine.setAutomationTable(listOf(pan(0)))
        val state = AutomationSnapshot().apply { published = 9; applied = 9; curves = 9 }
        engine.readAutomation(state)
        assertEquals(listOf(0, 0, 0), listOf(state.published, state.applied, state.curves))

        // The table goes with the transport: what one transport was given, the next does not play.
        if (!open("the table's end with its transport")) return@runBlocking
        assertEquals(OK, engine.setAutomationResult(volume(0)))
        awaitApplied(curves = 1)
        engine.closeTransport()
        engine.readAutomation(state)
        assertEquals(listOf(0, 0, 0), listOf(state.published, state.applied, state.curves))
        assertTrue(open("the reopened transport's empty table"))
        assertEquals(0, read().curves)
    }
}
