package audio.tembra.core.effects.plot

import audio.tembra.core.effects.EffectFixtures
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The plots' axes against the oracle's axis tables (feature 013, spec FR-019, FR-025, FR-029, FR-032, FR-035;
 * contracts/effect-dsp.md "Curve"): pitch on a logarithmic axis, levels on linear ones, and the square-root time and
 * beat axes of the reverb and the delay, each with its inverse.
 */
class PlotAxisTest {

    private fun assertPosition(expected: Double, actual: Float, what: String) {
        assertEquals(expected.toFloat(), actual, POSITION_TOLERANCE, what)
    }

    /** A value read back from a position: within a hundred-thousandth of the value, or of the axis where the value is 0. */
    private fun assertValue(expected: Double, actual: Float, span: Double, what: String) {
        val tolerance = (VALUE_TOLERANCE * maxOf(abs(expected), span * 0.01)).toFloat()
        assertTrue(abs(actual - expected.toFloat()) <= tolerance, "$what: expected $expected, was $actual")
    }

    @Test
    fun pitchRunsFromTwentyHertzAtTheLeftEdgeToTwentyKilohertzAtTheRight() {
        assertEquals(0f, PlotAxis.frequency(20f), POSITION_TOLERANCE)
        assertEquals(1f, PlotAxis.frequency(20_000f), POSITION_TOLERANCE)
        assertEquals(20f, PlotAxis.MIN_HZ)
        assertEquals(20_000f, PlotAxis.MAX_HZ)
    }

    @Test
    fun pitchIsLogarithmicAsTheOraclesTable() {
        for (point in EffectFixtures.frequencyAxis) {
            assertPosition(point.position, PlotAxis.frequency(point.value.toFloat()), "${point.value} Hz")
            assertValue(point.value, PlotAxis.frequencyAt(point.position.toFloat()), 0.0, "the pitch at ${point.position}")
        }
    }

    @Test
    fun everyOctaveTakesTheSameWidth() {
        val octave = PlotAxis.frequency(40f) - PlotAxis.frequency(20f)

        for (hz in listOf(55f, 440f, 3520f, 10_000f)) {
            assertEquals(octave, PlotAxis.frequency(hz * 2f) - PlotAxis.frequency(hz), POSITION_TOLERANCE, "the octave above $hz Hz")
        }
    }

    @Test
    fun aLevelAxisIsLinearInDecibelsAsTheOraclesTable() {
        for (point in EffectFixtures.decibelAxis) {
            val low = point.low.toFloat()
            val high = point.high.toFloat()
            assertPosition(point.position, PlotAxis.decibel(point.value.toFloat(), low, high), "${point.value} dB of $low…$high")
            assertValue(point.value, PlotAxis.decibelAt(point.position.toFloat(), low, high), point.high - point.low, "the level at ${point.position}")
        }
        assertEquals(-18f, PlotAxis.EQ_LOW_DB)
        assertEquals(18f, PlotAxis.EQ_HIGH_DB)
        assertEquals(-60f, PlotAxis.LEVEL_LOW_DB)
        assertEquals(0f, PlotAxis.LEVEL_HIGH_DB)
    }

    @Test
    fun timeIsOnASquareRootAxisOfTwelveSecondsAsTheOraclesTable() {
        assertEquals(12f, PlotAxis.TIME_SPAN_SECONDS)
        for (point in EffectFixtures.timeAxis) {
            assertEquals(12.0, point.high)
            assertPosition(point.position, PlotAxis.time(point.value.toFloat()), "${point.value} s")
            assertPosition(point.position, PlotAxis.time(point.value.toFloat(), point.high.toFloat()), "${point.value} s of ${point.high}")
            assertValue(point.value, PlotAxis.timeAt(point.position.toFloat()), point.high, "the time at ${point.position}")
        }
    }

    @Test
    fun beatsAreOnASquareRootAxisOfEightBeatsAsTheOraclesTable() {
        assertEquals(8f, PlotAxis.BEATS_SPAN)
        for (point in EffectFixtures.beatsAxis) {
            assertEquals(8.0, point.high)
            assertPosition(point.position, PlotAxis.beats(point.value.toFloat()), "${point.value} beats")
            assertPosition(point.position, PlotAxis.beats(point.value.toFloat(), point.high.toFloat()), "${point.value} beats of ${point.high}")
            assertValue(point.value, PlotAxis.beatsAt(point.position.toFloat()), point.high, "the beat at ${point.position}")
        }
    }

    /** Spec FR-032: a pre-delay of 20 ms stands visibly apart from the left edge, and a ring of 10 s ends inside the plot. */
    @Test
    fun theTimeAxisKeepsAShortGapApartAndALongRingInside() {
        assertTrue(PlotAxis.time(0.02f) > 0.04f)
        assertTrue(PlotAxis.time(10.2f) < 1f)
    }

    @Test
    fun aTimeBeforeTheStartSitsAtTheLeftEdge() {
        assertEquals(0f, PlotAxis.time(-1f))
        assertEquals(0f, PlotAxis.beats(-1f))
    }

    @Test
    fun aSampleRunsFromMinusOneAtTheStartToOneAtTheEnd() {
        assertEquals(0f, PlotAxis.sample(-1f))
        assertEquals(0.5f, PlotAxis.sample(0f))
        assertEquals(0.85f, PlotAxis.sample(0.7f), POSITION_TOLERANCE)
        assertEquals(1f, PlotAxis.sample(1f))
        assertEquals(0.7f, PlotAxis.sampleAt(0.85f), POSITION_TOLERANCE)
        assertEquals(-1f, PlotAxis.sampleAt(0f))
    }

    private companion object {
        const val POSITION_TOLERANCE = 1e-6f
        const val VALUE_TOLERANCE = 1e-5
    }
}
