package audio.tembra.core.effects.plot

import audio.tembra.core.effects.DistortionCharacter
import kotlin.math.min
import kotlin.math.pow

/**
 * The distortion's shaper as the plot needs it (feature 013, spec FR-022, FR-023, FR-037; contracts/effect-dsp.md
 * "Distortion": Shaper, Level, Curve; research R10): a saturator made of a line, a parabola across the knee and a
 * flat ceiling per side, and the factor that holds a −12 dB tone's peak-to-peak while Drive rises. The same formulas
 * as the engine's and the oracle's. Every piece is a line or a quadratic, so the plot draws it exactly.
 *
 * Drive and Mix are 0…1, a sample −1…1. Pure, and none of it allocates.
 */
internal object Saturator {

    /** The sample the level factor pins: a peak of −12 dB. */
    private const val FIXED_POINT = 0.25

    /** Drive is 30 dB of gain into the shaper. */
    private const val DRIVE_DB = 30.0

    /** The character is fully in at a quarter of Drive. */
    private const val SOFTENING_DRIVE = 0.25

    /** How far Tube's upper ceiling comes down, and how soft its lower side is against its upper one. */
    private const val TUBE_CEILING_DROP = 0.3
    private const val TUBE_LOWER_SOFTNESS = 0.5

    /** How much of the fixed point's level is given up once the character is fully in. */
    private const val LEVEL_DROP = 0.05

    /** `s`: how far the character has come in, growing over the first quarter of Drive and 1 from there. */
    fun softening(drive: Double): Double = min(1.0, drive / SOFTENING_DRIVE)

    /** `g`: the gain into the shaper, `10^(30·drive/20)`. */
    fun gain(drive: Double): Double = 10.0.pow(DRIVE_DB * drive / 20.0)

    /** `c`: the ceiling of the upper side ([positive]) or the lower one. Tube's upper side stops lower as its character comes in. */
    fun ceiling(character: DistortionCharacter, drive: Double, positive: Boolean): Double = when (character) {
        DistortionCharacter.Tube -> if (positive) 1.0 - TUBE_CEILING_DROP * softening(drive) else 1.0
        DistortionCharacter.Tape -> 1.0
        DistortionCharacter.Clip -> 1.0
    }

    /** `w`: the softness of the knee of the upper side ([positive]) or the lower one; 0 is Clip's sharp corner. */
    fun softness(character: DistortionCharacter, drive: Double, positive: Boolean): Double = when (character) {
        DistortionCharacter.Tube -> if (positive) softening(drive) else TUBE_LOWER_SOFTNESS * softening(drive)
        DistortionCharacter.Tape -> softening(drive)
        DistortionCharacter.Clip -> 0.0
    }

    /** `S(u)`: `c⁺·Qs(u/c⁺, w⁺)` for `u ≥ 0` and `−c⁻·Qs(−u/c⁻, w⁻)` below. */
    fun shape(u: Double, character: DistortionCharacter, drive: Double): Double {
        val positive = u >= 0.0
        val ceiling = ceiling(character, drive, positive)
        val softness = softness(character, drive, positive)
        return if (positive) ceiling * unit(u / ceiling, softness) else -ceiling * unit(-u / ceiling, softness)
    }

    /**
     * `k = 0.25·(1 − 0.05·s) / ((S(0.25·g) − S(−0.25·g)) / 2)`: a tone at −12 dB keeps its peak-to-peak, less 5 % once
     * the character is fully in, so Drive changes the character and Output the level (spec FR-023). 1 at Drive 0.
     */
    fun level(character: DistortionCharacter, drive: Double): Double {
        val gain = gain(drive)
        val halfSwing = (shape(FIXED_POINT * gain, character, drive) - shape(-FIXED_POINT * gain, character, drive)) / 2.0
        return FIXED_POINT * (1.0 - LEVEL_DROP * softening(drive)) / halfSwing
    }

    /** The shaped sample `k·S(g·x)`. At Drive 0 the shaper is skipped and the sound is the input. */
    fun shaped(x: Double, character: DistortionCharacter, drive: Double): Double =
        if (drive == 0.0) x else level(character, drive) * shape(gain(drive) * x, character, drive)

    /** What the plot draws for an input [x]: `(1 − mix)·x + mix·k·S(g·x)`. Tone and Output are not part of the curve. */
    fun curve(x: Double, character: DistortionCharacter, drive: Double, mix: Double): Double =
        (1.0 - mix) * x + mix * shaped(x, character, drive)

    /**
     * `Qs(u, w)` for `u ≥ 0`: `u` up to `1 − w`, the parabola `u − (u − 1 + w)² / (4w)` across the knee to `1 + w`,
     * and 1 above. Softness 0 is the hard corner `min(u, 1)`.
     */
    private fun unit(u: Double, softness: Double): Double = when {
        softness == 0.0 -> min(u, 1.0)
        u <= 1.0 - softness -> u
        u < 1.0 + softness -> u - (u - 1.0 + softness) * (u - 1.0 + softness) / (4.0 * softness)
        else -> 1.0
    }
}
