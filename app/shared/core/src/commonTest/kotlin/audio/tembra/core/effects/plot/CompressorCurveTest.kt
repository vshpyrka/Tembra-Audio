package audio.tembra.core.effects.plot

import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.EffectFixtures
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The compressor's gain computer against the oracle (feature 013, spec FR-029, FR-037; contracts/effect-dsp.md
 * "Compressor": Gain computer): the level out for a steady level in, from −60 to 0 dB in steps of 6 dB, within
 * 0.01 dB.
 */
class CompressorCurveTest {

    @Test
    fun theLevelOutIsTheOraclesForEveryCase() {
        var worst = 0.0
        for (case in EffectFixtures.compressorCases) {
            val settings = PlotFixtures.compressor(case.values)
            for ((index, input) in EffectFixtures.compressorInputDb.withIndex()) {
                val out = CompressorCurve.outDb(input.toFloat(), settings)

                val off = abs(out - case.outputDb[index])
                worst = max(worst, off)
                assertTrue(off <= TOLERANCE_DB, "${case.name} at $input dB: ${case.outputDb[index]} dB expected, was $out")
            }
        }
        assertTrue(worst < 1e-4, "worst deviation $worst dB")
    }

    @Test
    fun belowTheKneeTheLevelIsTheInputLiftedByTheMakeUp() {
        val settings = CompressorSettings(thresholdDb = -18f, ratio = 4f, kneeDb = 6f, makeupDb = 3f)

        assertEquals(-57f, CompressorCurve.outDb(-60f, settings), 1e-5f)
        assertEquals(-18f, CompressorCurve.outDb(-21f, settings), 1e-5f)
    }

    @Test
    fun aboveTheKneeTheLevelRisesByTheRatio() {
        val settings = CompressorSettings(thresholdDb = -18f, ratio = 4f, kneeDb = 6f, makeupDb = 0f)

        assertEquals(-17.25f, CompressorCurve.outDb(-15f, settings), 1e-5f)
        assertEquals(-13.5f, CompressorCurve.outDb(0f, settings), 1e-5f)
        assertEquals(0.25f, (CompressorCurve.outDb(0f, settings) - CompressorCurve.outDb(-8f, settings)) / 8f, 1e-5f)
    }

    @Test
    fun acrossTheKneeTheLevelIsAParabolaThatMeetsBothLinesSmoothly() {
        val settings = CompressorSettings(thresholdDb = -18f, ratio = 4f, kneeDb = 6f, makeupDb = 0f)

        // At the threshold: T + (1/R − 1)·W/8.
        assertEquals(-18.5625f, CompressorCurve.outDb(-18f, settings), 1e-5f)
        val step = 1e-2f
        val slopeIn = (CompressorCurve.outDb(-21f + step, settings) - CompressorCurve.outDb(-21f, settings)) / step
        val slopeOut = (CompressorCurve.outDb(-15f, settings) - CompressorCurve.outDb(-15f - step, settings)) / step
        assertEquals(1f, slopeIn, 5e-3f)
        assertEquals(0.25f, slopeOut, 5e-3f)
    }

    @Test
    fun aKneeOfZeroIsASharpCorner() {
        val settings = CompressorSettings(thresholdDb = -18f, ratio = 4f, kneeDb = 0f, makeupDb = 0f)

        assertEquals(-18f, CompressorCurve.outDb(-18f, settings), 0f)
        assertEquals(-17.5f, CompressorCurve.outDb(-16f, settings), 1e-5f)
        assertEquals(-30f, CompressorCurve.outDb(-30f, settings), 0f)
    }

    @Test
    fun aRatioOfOneChangesNothing() {
        val settings = CompressorSettings(thresholdDb = -30f, ratio = 1f, kneeDb = 12f, makeupDb = 0f)

        for (input in EffectFixtures.compressorInputDb) assertEquals(input.toFloat(), CompressorCurve.outDb(input.toFloat(), settings), 1e-5f)
    }

    private companion object {
        /** contracts/effect-dsp.md, "The oracle and the fixtures": within 0.01 dB. */
        const val TOLERANCE_DB = 0.01
    }
}
