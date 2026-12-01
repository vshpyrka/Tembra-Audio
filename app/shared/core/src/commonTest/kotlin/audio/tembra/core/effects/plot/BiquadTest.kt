package audio.tembra.core.effects.plot

import audio.tembra.core.effects.EffectFixtures
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSlope
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The equaliser's sections against the oracle (feature 013, spec FR-024, FR-037; contracts/effect-dsp.md "Parametric
 * EQ" and "The oracle and the fixtures"): the cookbook's coefficients for every band type, and the level they give at
 * the 31 third-octave frequencies within 0.05 dB, also where the contract's closed formula loses its digits.
 */
class BiquadTest {

    private val sections = Array(Biquad.MAX_SECTIONS_PER_BAND) { Biquad() }

    private fun fill(case: EffectFixtures.BiquadCase): Int = Biquad.fill(
        type = EqBandType.entries[case.type],
        frequencyHz = case.frequency,
        gainDb = case.gainDb,
        q = case.q,
        slope = EqSlope.entries[case.slope],
        rate = EffectFixtures.SAMPLE_RATE,
        into = sections,
        at = 0,
    )

    /** The one or two sections of a band, each a section of its own. */
    private fun sectionsOf(type: EqBandType, frequencyHz: Double, gainDb: Double, q: Double, slope: EqSlope): List<Biquad> {
        val into = Array(Biquad.MAX_SECTIONS_PER_BAND) { Biquad() }
        val count = Biquad.fill(type, frequencyHz, gainDb, q, slope, EffectFixtures.SAMPLE_RATE, into, 0)
        return into.take(count)
    }

    /** |H|² straight from the transfer function, in complex arithmetic: a second statement of the level to hold the first to. */
    private fun powerByTransferFunction(section: Biquad, frequencyHz: Double, rate: Double): Double {
        val omega = 2.0 * PI * frequencyHz / rate
        val numeratorReal = section.b0 + section.b1 * cos(omega) + section.b2 * cos(2.0 * omega)
        val numeratorImaginary = -(section.b1 * sin(omega) + section.b2 * sin(2.0 * omega))
        val denominatorReal = 1.0 + section.a1 * cos(omega) + section.a2 * cos(2.0 * omega)
        val denominatorImaginary = -(section.a1 * sin(omega) + section.a2 * sin(2.0 * omega))
        return (numeratorReal * numeratorReal + numeratorImaginary * numeratorImaginary) /
            (denominatorReal * denominatorReal + denominatorImaginary * denominatorImaginary)
    }

    @Test
    fun aNewSectionPassesTheSoundUnchanged() {
        val section = Biquad()

        assertEquals(listOf(1.0, 0.0, 0.0, 0.0, 0.0), listOf(section.b0, section.b1, section.b2, section.a1, section.a2))
        for (hz in EffectFixtures.thirdOctaveHz) assertEquals(0.0, section.magnitudeDb(hz, EffectFixtures.SAMPLE_RATE), 1e-12)
    }

    @Test
    fun everyBandTypeHasTheCookbooksCoefficients() {
        for (case in EffectFixtures.biquadCases) {
            val count = fill(case)

            assertEquals(case.sectionCount, count, case.name)
            for (index in 0 until count) {
                val expected = case.sections[index]
                val section = sections[index]
                val actual = doubleArrayOf(section.b0, section.b1, section.b2, section.a1, section.a2)
                for (coefficient in expected.indices) {
                    assertEquals(expected[coefficient], actual[coefficient], COEFFICIENT_TOLERANCE, "${case.name}: section $index, coefficient $coefficient")
                }
            }
        }
    }

    @Test
    fun everyBandTypeHasTheOraclesLevelAtTheThirdOctaveFrequencies() {
        var worst = 0.0
        for (case in EffectFixtures.biquadCases) {
            val count = fill(case)
            for ((index, hz) in EffectFixtures.thirdOctaveHz.withIndex()) {
                var power = 1.0
                for (section in 0 until count) power *= sections[section].power(hz, EffectFixtures.SAMPLE_RATE)
                val level = Biquad.levelDb(power)

                val off = abs(level - case.levelDb[index])
                worst = max(worst, off)
                assertTrue(off <= LEVEL_TOLERANCE_DB, "${case.name} at $hz Hz: ${case.levelDb[index]} dB expected, was $level")
            }
        }
        // The half-angle form keeps every digit the coefficients carry: the table is met a thousand times closer than asked.
        assertTrue(worst < 5e-5, "worst deviation $worst dB")
    }

    @Test
    fun theLevelOfOneSectionIsItsPowerInDecibelsNeverBelowTheFloor() {
        val notch = Biquad.notch(1000.0, 1.0, EffectFixtures.SAMPLE_RATE)

        assertEquals(EffectFixtures.LEVEL_FLOOR_DB, Biquad.LEVEL_FLOOR_DB)
        assertEquals(Biquad.LEVEL_FLOOR_DB, notch.magnitudeDb(1000.0, EffectFixtures.SAMPLE_RATE), 0.0)
        assertEquals(10.0 * log10(notch.power(700.0, EffectFixtures.SAMPLE_RATE)), notch.magnitudeDb(700.0, EffectFixtures.SAMPLE_RATE), 1e-12)
        assertEquals(0.0, Biquad.levelDb(1.0), 0.0)
        assertEquals(-120.0, Biquad.levelDb(0.0), 0.0)
    }

    @Test
    fun theFactoriesBuildTheSameSectionsAsABandsFill() {
        val rate = EffectFixtures.SAMPLE_RATE
        val built = listOf(
            Biquad.lowCut(80.0, 0.7071, rate) to sectionsOf(EqBandType.LowCut, 80.0, 0.0, 1.0, EqSlope.Db12),
            Biquad.lowShelf(90.0, 6.0, rate) to sectionsOf(EqBandType.LowShelf, 90.0, 6.0, 1.0, EqSlope.Db12),
            Biquad.bell(300.0, -2.5, 1.2, rate) to sectionsOf(EqBandType.Bell, 300.0, -2.5, 1.2, EqSlope.Db12),
            Biquad.notch(900.0, 1.0, rate) to sectionsOf(EqBandType.Notch, 900.0, 0.0, 1.0, EqSlope.Db12),
            Biquad.highShelf(10_000.0, 2.0, rate) to sectionsOf(EqBandType.HighShelf, 10_000.0, 2.0, 1.0, EqSlope.Db12),
            Biquad.highCut(12_000.0, 0.7071, rate) to sectionsOf(EqBandType.HighCut, 12_000.0, 0.0, 1.0, EqSlope.Db12),
        )

        for ((factory, filled) in built) {
            assertEquals(1, filled.size)
            assertEquals(
                listOf(filled[0].b0, filled[0].b1, filled[0].b2, filled[0].a1, filled[0].a2),
                listOf(factory.b0, factory.b1, factory.b2, factory.a1, factory.a2),
            )
        }
    }

    @Test
    fun aCutAtTwentyFourDecibelsPerOctaveIsTwoButterworthSections() {
        val rate = EffectFixtures.SAMPLE_RATE
        val low = sectionsOf(EqBandType.LowCut, 80.0, 0.0, 1.0, EqSlope.Db24)
        val high = sectionsOf(EqBandType.HighCut, 5000.0, 0.0, 1.0, EqSlope.Db24)

        assertEquals(2, low.size)
        assertEquals(2, high.size)
        // Butterworth: 3 dB down at the corner whatever the order, and four times the slope of one section far below it.
        assertEquals(-3.01, low[0].magnitudeDb(80.0, rate) + low[1].magnitudeDb(80.0, rate), 0.01)
        assertEquals(-3.01, high[0].magnitudeDb(5000.0, rate) + high[1].magnitudeDb(5000.0, rate), 0.01)
        assertEquals(-24.0, low[0].magnitudeDb(20.0, rate) + low[1].magnitudeDb(20.0, rate) - (low[0].magnitudeDb(40.0, rate) + low[1].magnitudeDb(40.0, rate)), 0.1)
    }

    /**
     * The corner the oracle's author measured: the contract's closed formula for |H|² adds terms near 6 to get a
     * result near 10⁻¹² and loses up to 0.14 dB in double precision for a narrow Bell at the bottom of the range. The
     * level here must not: it agrees with the transfer function evaluated in complex arithmetic, and a Bell's level at
     * its own frequency is its gain.
     */
    @Test
    fun aNarrowBellAtTheBottomOfTheRangeKeepsItsDigits() {
        val rate = EffectFixtures.SAMPLE_RATE
        for (gain in listOf(18.0, -18.0, 6.0)) {
            for (hz in listOf(20.0, 25.0, 31.5)) {
                val bell = Biquad.bell(hz, gain, 12.0, rate)

                assertEquals(gain, bell.magnitudeDb(hz, rate), 1e-6, "a Bell of $gain dB at its own $hz Hz")
                for (step in -40..40) {
                    val at = hz * (1.0 + step / 400.0)
                    val expected = 10.0 * log10(powerByTransferFunction(bell, at, rate))
                    assertEquals(expected, bell.magnitudeDb(at, rate), 1e-5, "a Bell of $gain dB, Q 12 at $hz Hz, read at $at Hz")
                }
            }
        }
    }

    @Test
    fun aBoostAndTheSameCutAreMirrorImages() {
        val rate = EffectFixtures.SAMPLE_RATE
        val boost = Biquad.bell(20.0, 18.0, 12.0, rate)
        val cut = Biquad.bell(20.0, -18.0, 12.0, rate)

        for (hz in EffectFixtures.thirdOctaveHz) {
            assertEquals(boost.magnitudeDb(hz, rate), -cut.magnitudeDb(hz, rate), 1e-6, "at $hz Hz")
        }
    }

    @Test
    fun theLevelFollowsTheRateItIsAskedAt() {
        val at48 = Biquad.highShelf(8000.0, 12.0, 48_000.0)
        val at44 = Biquad.highShelf(8000.0, 12.0, 44_100.0)

        assertEquals(12.0, at48.magnitudeDb(23_999.0, 48_000.0), 0.01)
        assertEquals(12.0, at44.magnitudeDb(22_049.0, 44_100.0), 0.01)
    }

    private companion object {
        /** The fixtures write twelve significant digits; the coefficients are of the order of one. */
        const val COEFFICIENT_TOLERANCE = 1e-9

        /** contracts/effect-dsp.md, "The oracle and the fixtures": the plot within 0.05 dB of the oracle. */
        const val LEVEL_TOLERANCE_DB = 0.05
    }
}
