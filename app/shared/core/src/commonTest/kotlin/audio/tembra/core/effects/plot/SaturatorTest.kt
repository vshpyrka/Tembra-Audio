package audio.tembra.core.effects.plot

import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.EffectFixtures
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The distortion's shaper against the oracle (feature 013, spec FR-022, FR-023, FR-037; contracts/effect-dsp.md
 * "Distortion": Shaper, Level, Curve): the saturator of lines and parabolas, the factor that holds the level, and
 * what the plot draws for a ramp of 41 inputs, within 10⁻⁴.
 */
class SaturatorTest {

    private val cases = EffectFixtures.distortionCases.map { PlotFixtures.distortion(it.values) to it }

    @Test
    fun theGainIntoTheShaperIsThirtyDecibelsOfDrive() {
        for ((settings, case) in cases) {
            assertEquals(case.gain, Saturator.gain(settings.drive.toDouble()), case.gain * RELATIVE_TOLERANCE, case.name)
        }
        assertEquals(1.0, Saturator.gain(0.0), 0.0)
    }

    @Test
    fun theLevelFactorKeepsATonesPeakToPeak() {
        for ((settings, case) in cases) {
            assertEquals(case.level, Saturator.level(settings.character, settings.drive.toDouble()), case.level * RELATIVE_TOLERANCE, case.name)
        }
        for (character in DistortionCharacter.entries) assertEquals(1.0, Saturator.level(character, 0.0), 1e-12, character.name)
    }

    @Test
    fun theCurveIsTheOraclesForARampOfFortyOneInputs() {
        var worst = 0.0
        for ((settings, case) in cases) {
            for ((index, input) in EffectFixtures.distortionRampIn.withIndex()) {
                val out = Saturator.curve(input, settings.character, settings.drive.toDouble(), settings.mix.toDouble())

                val off = abs(out - case.output[index])
                worst = max(worst, off)
                assertTrue(off <= RAMP_TOLERANCE, "${case.name} at $input: ${case.output[index]} expected, was $out")
            }
        }
        // The settings are 32-bit values and the table's are decimal: seven digits agree.
        assertTrue(worst < 1e-6, "worst deviation $worst")
    }

    @Test
    fun atDriveZeroTheSoundIsTheInput() {
        for (character in DistortionCharacter.entries) {
            for (input in EffectFixtures.distortionRampIn) {
                assertEquals(input, Saturator.shaped(input, character, 0.0), 0.0, "$character at $input")
                assertEquals(input, Saturator.curve(input, character, 0.0, 1.0), 0.0, "$character at $input")
            }
        }
    }

    @Test
    fun atMixZeroTheCurveIsTheInput() {
        for (character in DistortionCharacter.entries) {
            for (input in EffectFixtures.distortionRampIn) {
                assertEquals(input, Saturator.curve(input, character, 0.6, 0.0), 1e-12, "$character at $input")
            }
        }
    }

    @Test
    fun theSaturatorIsALineAParabolaAndAFlatTop() {
        // Tape with its character fully in: ceiling 1 and softness 1 on both sides, so S(u) = u − u²/4 up to 2.
        val drive = 0.5
        assertEquals(1.0, Saturator.softening(drive), 0.0)
        assertEquals(0.0, Saturator.shape(0.0, DistortionCharacter.Tape, drive), 0.0)
        assertEquals(0.75, Saturator.shape(1.0, DistortionCharacter.Tape, drive), 1e-12)
        assertEquals(1.0, Saturator.shape(2.0, DistortionCharacter.Tape, drive), 1e-12)
        assertEquals(1.0, Saturator.shape(7.0, DistortionCharacter.Tape, drive), 0.0)
        assertEquals(-0.75, Saturator.shape(-1.0, DistortionCharacter.Tape, drive), 1e-12)
        // Clip has no knee: the input up to the ceiling, the ceiling above.
        assertEquals(0.4, Saturator.shape(0.4, DistortionCharacter.Clip, drive), 0.0)
        assertEquals(1.0, Saturator.shape(1.3, DistortionCharacter.Clip, drive), 0.0)
        assertEquals(-1.0, Saturator.shape(-1.3, DistortionCharacter.Clip, drive), 0.0)
    }

    @Test
    fun tubeIsLopsidedAndTheOthersAreEven() {
        val drive = 0.5
        // Tube: the upper side stops at 0.7 with softness 1, the lower at 1 with softness 0.5.
        assertEquals(0.7, Saturator.shape(5.0, DistortionCharacter.Tube, drive), 1e-12)
        assertEquals(-1.0, Saturator.shape(-5.0, DistortionCharacter.Tube, drive), 1e-12)
        assertEquals(0.7, Saturator.ceiling(DistortionCharacter.Tube, drive, positive = true), 1e-12)
        assertEquals(1.0, Saturator.ceiling(DistortionCharacter.Tube, drive, positive = false), 0.0)
        assertEquals(1.0, Saturator.softness(DistortionCharacter.Tube, drive, positive = true), 0.0)
        assertEquals(0.5, Saturator.softness(DistortionCharacter.Tube, drive, positive = false), 0.0)
        for (character in listOf(DistortionCharacter.Tape, DistortionCharacter.Clip)) {
            for (input in listOf(0.2, 0.9, 1.6, 3.0)) {
                assertEquals(Saturator.shape(input, character, drive), -Saturator.shape(-input, character, drive), 0.0, "$character at $input")
            }
        }
    }

    @Test
    fun theCharacterComesInOverTheFirstQuarterOfDrive() {
        assertEquals(0.0, Saturator.softening(0.0), 0.0)
        assertEquals(0.4, Saturator.softening(0.1), 1e-12)
        assertEquals(1.0, Saturator.softening(0.25), 0.0)
        assertEquals(1.0, Saturator.softening(1.0), 0.0)
    }

    private companion object {
        /** contracts/effect-dsp.md, "The oracle and the fixtures": the output for a ramp of 41 inputs within 10⁻⁴. */
        const val RAMP_TOLERANCE = 1e-4

        /** A setting held in 32 bits agrees with its decimal figure to seven digits. */
        const val RELATIVE_TOLERANCE = 1e-6
    }
}
