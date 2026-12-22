package audio.tembra.engine

import audio.tembra.core.automation.TravelLaw
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The bytes [AutomationBuffer] writes, held to the layout of `tembra_automation_curve` and `tembra_automation_point`
 * as contracts/engine-c-abi-v13.md gives it (feature 015): the sizes and offsets the engine's own `static_assert`s
 * hold the structs to. The device test sends the same buffers through the real engine.
 */
class AutomationBufferTest {

    private fun points(count: Int, first: Double = 0.0) = EnginePoints(
        count = count,
        beats = DoubleArray(count) { first + it * 0.5 },
        values = FloatArray(count) { 0.25f + it },
        travels = FloatArray(count) { it / 8f },
        bendX = FloatArray(count) { 0.5f + it / 16f },
        bendY = FloatArray(count) { 0.5f - it / 16f },
    )

    private val knob = EngineCurve(target = 5, kind = EngineCurveKind.Effect, effect = 41, param = 7, law = TravelLaw.Logarithmic, low = 20f, high = 20_000f, points = points(3, first = 8.0))
    private val fader = EngineCurve(target = 64, kind = EngineCurveKind.Volume, law = TravelLaw.Fader, low = 0f, high = 2f, points = points(2))

    @Test
    fun theSizesAndOffsetsAreTheStructs() {
        assertEquals(32, AutomationBuffer.CURVE_SIZE)
        assertEquals(24, AutomationBuffer.POINT_SIZE)
        assertEquals(listOf(4, 8, 12, 16, 20, 24, 28), listOf(AutomationBuffer.KIND_OFFSET, AutomationBuffer.EFFECT_OFFSET, AutomationBuffer.PARAM_OFFSET, AutomationBuffer.LAW_OFFSET, AutomationBuffer.LOW_OFFSET, AutomationBuffer.HIGH_OFFSET, AutomationBuffer.POINT_COUNT_OFFSET))
        assertEquals(listOf(8, 12, 16, 20), listOf(AutomationBuffer.VALUE_OFFSET, AutomationBuffer.TRAVEL_OFFSET, AutomationBuffer.BEND_X_OFFSET, AutomationBuffer.BEND_Y_OFFSET))
        val buffer = AutomationBuffer()
        assertEquals(ByteOrder.nativeOrder(), buffer.curves.order())
        assertEquals(ByteOrder.nativeOrder(), buffer.points.order())
        assertTrue(buffer.curves.isDirect && buffer.points.isDirect)
    }

    @Test
    fun aCurveIsWrittenFieldByFieldWhereTheStructHasIt() {
        val buffer = AutomationBuffer().apply { fill(knob) }
        val curve = buffer.curves
        assertEquals(5, curve.getInt(0), "target")
        assertEquals(2, curve.getInt(4), "kind: TEMBRA_AUTOMATION_EFFECT")
        assertEquals(41, curve.getInt(8), "effect")
        assertEquals(7, curve.getInt(12), "param")
        assertEquals(1, curve.getInt(16), "law: TEMBRA_LAW_LOGARITHMIC")
        assertEquals(20f, curve.getFloat(20))
        assertEquals(20_000f, curve.getFloat(24))
        assertEquals(3, curve.getInt(28), "point_count")

        val points = buffer.points
        for (index in 0 until 3) {
            val at = index * 24
            assertEquals(8.0 + index * 0.5, points.getDouble(at), "beats of point $index")
            assertEquals(0.25f + index, points.getFloat(at + 8), "value of point $index")
            assertEquals(index / 8f, points.getFloat(at + 12), "travel of point $index")
            assertEquals(0.5f + index / 16f, points.getFloat(at + 16), "bend_x of point $index")
            assertEquals(0.5f - index / 16f, points.getFloat(at + 20), "bend_y of point $index")
        }
    }

    @Test
    fun theKindsAndTheLawsAreTheEnginesNumbers() {
        val buffer = AutomationBuffer()
        for (kind in EngineCurveKind.entries) {
            for (law in TravelLaw.entries) {
                buffer.fill(fader.copy(kind = kind, law = law))
                assertEquals(kind.ordinal, buffer.curves.getInt(4))
                assertEquals(law.ordinal, buffer.curves.getInt(16))
            }
        }
        assertEquals(listOf(0, 1, 2), EngineCurveKind.entries.map { it.ordinal })
        assertEquals(listOf(0, 1, 2, 3), listOf(TravelLaw.Linear, TravelLaw.Logarithmic, TravelLaw.RatioCubic, TravelLaw.Fader).map { it.ordinal })
    }

    @Test
    fun aTablesPointsFollowOneAnotherInTheOrderOfItsCurves() {
        val buffer = AutomationBuffer()
        val empty = fader.copy(target = 3, points = EnginePoints.None)
        assertEquals(5, buffer.fill(listOf(knob, empty, fader)))
        assertEquals(listOf(5, 3, 64), (0 until 3).map { buffer.curves.getInt(it * 32) })
        assertEquals(listOf(3, 0, 2), (0 until 3).map { buffer.curves.getInt(it * 32 + 28) })
        assertEquals(listOf(8.0, 8.5, 9.0, 0.0, 0.5), (0 until 5).map { buffer.points.getDouble(it * 24) })
        assertEquals(0, buffer.fill(emptyList()))
    }

    @Test
    fun theBuffersAreKeptAndGrowOnlyWhenACallNeedsMore() {
        val buffer = AutomationBuffer()
        val curves = buffer.curves
        val points = buffer.points
        buffer.fill(knob)
        buffer.fill(listOf(knob, fader))
        assertSame(curves, buffer.curves)
        assertSame(points, buffer.points)

        val long = fader.copy(points = points(AutomationAudio.MAX_POINTS))
        buffer.fill(long)
        assertNotSame(points, buffer.points)
        assertSame(curves, buffer.curves, "one curve needs no more room for curves")
        assertTrue(buffer.points.capacity() >= AutomationAudio.MAX_POINTS * 24)
        assertEquals((AutomationAudio.MAX_POINTS - 1) * 0.5, buffer.points.getDouble((AutomationAudio.MAX_POINTS - 1) * 24))

        val grown = buffer.points
        buffer.fill(List(200) { fader.copy(target = it % 64) })
        assertNotSame(curves, buffer.curves)
        assertTrue(buffer.curves.capacity() >= 200 * 32)
        assertSame(grown, buffer.points, "a buffer that is large enough is kept")
        assertEquals(199 % 64, buffer.curves.getInt(199 * 32), "the last curve's target")
    }
}
