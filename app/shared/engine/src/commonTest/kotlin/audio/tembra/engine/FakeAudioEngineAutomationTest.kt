package audio.tembra.engine

import audio.tembra.core.automation.TravelLaw
import audio.tembra.engine.TestAutomation.knob
import audio.tembra.engine.TestAutomation.pan
import audio.tembra.engine.TestAutomation.points
import audio.tembra.engine.TestAutomation.refused
import audio.tembra.engine.TestAutomation.volume
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The automation half of the test double (feature 015; data-model.md §2): the records the session's tests assert, the
 * table the accepted calls leave behind, the engine's refusals and the scripted snapshot. The seam's types are held
 * to their rules here too.
 */
class FakeAudioEngineAutomationTest {

    private suspend fun open(): FakeAudioEngine = FakeAudioEngine().also { assertEquals(TransportOpenResult.Opened, it.openTransport()) }

    @Test
    fun theAutomationCallsAreRecordedInOrder() = runTest {
        val engine = open()
        engine.setAutomation(volume(0, points(0.0, 4.0, 8.0)))
        engine.setAutomation(pan(3))
        engine.setAutomation(volume(AutomationAudio.MASTER_TARGET))
        engine.setAutomation(knob(1, effect = 7, param = 5))
        engine.setAutomation(pan(3, EnginePoints.None))
        engine.setAutomationTable(listOf(volume(0), pan(0)))
        engine.setAutomationTable(listOf(volume(0)), withNextArrangement = true)
        engine.setAutomationTable(emptyList())
        assertEquals(
            listOf(
                "openTransport",
                "setAutomation(0,volume,0,0,n=3)",
                "setAutomation(3,pan,0,0,n=2)",
                "setAutomation(64,volume,0,0,n=2)",
                "setAutomation(1,effect,7,5,n=2)",
                "setAutomation(3,pan,0,0,n=0)",
                "setAutomationTable(n=2)",
                "setAutomationTable(n=1,paired)",
                "setAutomationTable(n=0)",
            ),
            engine.calls,
        )
        assertTrue(engine.refusedAutomationCalls.isEmpty())
    }

    @Test
    fun theKeptTableAnswersWhatPlays() = runTest {
        val engine = open()
        val fader = volume(0)
        val knob = knob(1, effect = 7, param = 5)
        engine.setAutomation(fader)
        engine.setAutomation(knob)
        assertSame(fader, engine.automationOf(0, EngineCurveKind.Volume))
        assertSame(knob, engine.automationOf(1, EngineCurveKind.Effect, effect = 7, param = 5))
        assertNull(engine.automationOf(0, EngineCurveKind.Pan))
        assertNull(engine.automationOf(1, EngineCurveKind.Effect, effect = 7, param = 4), "another parameter of the effect")
        assertNull(engine.automationOf(1, EngineCurveKind.Volume))
        assertEquals(listOf(fader, knob), engine.automation)

        val moved = volume(0, points(0.0, 2.0))
        engine.setAutomation(moved)
        assertSame(moved, engine.automationOf(0, EngineCurveKind.Volume), "a second curve for a setting replaces the first")
        assertEquals(2, engine.automation.size)
    }

    @Test
    fun aCurveWithoutPointsRemovesTheSettingsCurve() = runTest {
        val engine = open()
        engine.setAutomation(volume(0))
        engine.setAutomation(pan(0))
        engine.setAutomation(volume(0, EnginePoints.None))
        assertNull(engine.automationOf(0, EngineCurveKind.Volume))
        assertEquals(1, engine.automation.size)
        engine.setAutomation(volume(5, EnginePoints.None))
        assertEquals(1, engine.automation.size, "removing a curve that is not there is harmless")
        assertTrue(engine.refusedAutomationCalls.isEmpty())
    }

    @Test
    fun aTableReplacesEveryCurve() = runTest {
        val engine = open()
        engine.setAutomation(volume(0))
        engine.setAutomation(pan(2))
        val first = volume(1)
        val later = volume(1, points(0.0, 1.0))
        val master = volume(AutomationAudio.MASTER_TARGET)
        engine.setAutomationTable(listOf(first, pan(4, EnginePoints.None), master, later))
        assertEquals(listOf(master, later), engine.automation, "a curve without points is left out and of two for one setting the later stands")
        assertNull(engine.automationOf(0, EngineCurveKind.Volume))
        engine.setAutomationTable(emptyList())
        assertTrue(engine.automation.isEmpty())
    }

    @Test
    fun aVolumesEffectAndParameterAreNotRead() = runTest {
        val engine = open()
        engine.setAutomation(volume(0).copy(effect = 9, param = 3))
        assertEquals(1, engine.automation.size)
        engine.setAutomation(volume(0, EnginePoints.None))
        assertTrue(engine.automation.isEmpty())
    }

    @Test
    fun withoutATransportEveryCallIsRefusedAndTheTableGoesWithIt() = runTest {
        val engine = FakeAudioEngine()
        engine.setAutomation(volume(0))
        engine.setAutomationTable(listOf(volume(0)))
        assertEquals(listOf("setAutomation(0,volume,0,0,n=2)", "setAutomationTable(n=1)"), engine.refusedAutomationCalls)
        assertTrue(engine.automation.isEmpty())

        engine.openTransport()
        engine.setAutomation(volume(0))
        assertEquals(1, engine.automation.size)
        engine.closeTransport()
        assertTrue(engine.automation.isEmpty(), "closing the transport frees every curve")
        engine.openTransport()
        assertTrue(engine.automation.isEmpty(), "and the table is empty when it opens")
    }

    @Test
    fun theEnginesArgumentRulesRefuseACurveAndLeaveTheOneBeforeIt() = runTest {
        val engine = open()
        val standing = volume(0)
        engine.setAutomation(standing)
        for ((what, curve) in refused) {
            val before = engine.refusedAutomationCalls.size
            engine.setAutomation(curve)
            assertEquals(before + 1, engine.refusedAutomationCalls.size, what)
            assertSame(standing, engine.automationOf(0, EngineCurveKind.Volume), "$what: the curve before it stands")
            assertEquals(1, engine.automation.size, what)
        }
        // Two points at one place are a sudden change, and the ends of every range are inside it.
        engine.setAutomation(volume(1, points(2.0, 2.0)))
        engine.setAutomation(pan(1, points(0.0, 4.0, travel = 1f)))
        assertEquals(refused.size, engine.refusedAutomationCalls.size)

        // A table is refused whole: nothing of it is published.
        engine.setAutomationTable(listOf(volume(2), volume(65)))
        assertEquals(3, engine.automation.size)
        assertSame(standing, engine.automationOf(0, EngineCurveKind.Volume))
        assertEquals("setAutomationTable(n=2)", engine.refusedAutomationCalls.last())
    }

    @Test
    fun theSnapshotIsScriptedAndItsReadsAreCounted() = runTest {
        val engine = open()
        val seen = AutomationSnapshot()
        engine.readAutomation(seen)
        assertEquals(listOf(0, 0, 0), listOf(seen.published, seen.applied, seen.curves))
        engine.automationSnapshot.published = 4
        engine.automationSnapshot.applied = 3
        engine.automationSnapshot.curves = 12
        engine.readAutomation(seen)
        assertEquals(listOf(4, 3, 12), listOf(seen.published, seen.applied, seen.curves))
        assertEquals(2, engine.readAutomationCount)
        assertEquals(listOf("openTransport"), engine.calls, "a per-frame read is counted, not recorded")
    }

    @Test
    fun pointsAreEqualOnlyToThemselves() {
        val one = points(0.0, 4.0)
        val other = points(0.0, 4.0)
        assertNotEquals(one, other)
        assertEquals(one, one)
        assertEquals(volume(0, one), volume(0, one), "a curve is equal by its header and the same points")
        assertNotEquals(volume(0, one), volume(0, other))
        assertNotEquals(volume(0, one), volume(1, one))
        assertEquals(0, EnginePoints.None.count)
    }

    @Test
    fun pointsHoldAsManyEntriesAsTheyCount() {
        assertFailsWith<IllegalArgumentException> { EnginePoints(3, DoubleArray(2), FloatArray(3), FloatArray(3), FloatArray(3), FloatArray(3)) }
        assertFailsWith<IllegalArgumentException> { EnginePoints(-1, DoubleArray(0), FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0)) }
        // Arrays may be longer than the count: a mapper may keep spare room.
        assertEquals(2, EnginePoints(2, DoubleArray(8), FloatArray(8), FloatArray(8), FloatArray(8), FloatArray(8)).count)
    }

    @Test
    fun theKindsStandInTheEnginesOrder() {
        assertEquals(listOf(EngineCurveKind.Volume, EngineCurveKind.Pan, EngineCurveKind.Effect), EngineCurveKind.entries.toList())
        assertEquals(listOf(TravelLaw.Linear, TravelLaw.Logarithmic, TravelLaw.RatioCubic, TravelLaw.Fader), TravelLaw.entries.toList())
    }
}
