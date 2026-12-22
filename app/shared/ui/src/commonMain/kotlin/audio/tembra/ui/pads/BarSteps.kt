package audio.tembra.ui.pads

import androidx.compose.runtime.Immutable
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.StepGrid

/**
 * The hits of one bar of a pattern as the step field and the overview draw them (feature 014, data-model §4.2): for
 * each of the eight sounds the level of every step the signature shows, as a level's code (0 none, 1 Soft, 2 Normal,
 * 3 Accent). Immutable and compared by content, so equal bars are one value to composition and the draw lambda reads
 * plain bytes.
 */
@Immutable
class BarSteps private constructor(val stepsPerBar: Int, private val codes: ByteArray) {

    /** The level's code at [step] of [sound]; 0 for an empty step and for a step outside the bar. */
    fun code(sound: DrumSound, step: Int): Int = if (step in 0 until stepsPerBar) codes[sound.ordinal * stepsPerBar + step].toInt() else 0

    /** The hit at [step] of [sound], or null. */
    fun level(sound: DrumSound, step: Int): HitLevel? = HitLevel.fromCode(code(sound, step))

    /** The steps of [sound] that hold a hit. */
    fun count(sound: DrumSound): Int = (0 until stepsPerBar).count { code(sound, it) != 0 }

    override fun equals(other: Any?): Boolean = other is BarSteps && stepsPerBar == other.stepsPerBar && codes.contentEquals(other.codes)

    override fun hashCode(): Int = 31 * stepsPerBar + codes.contentHashCode()

    override fun toString(): String = "BarSteps(stepsPerBar=$stepsPerBar, hits=${codes.count { it.toInt() != 0 }})"

    companion object {
        /** A bar of [stepsPerBar] steps without a hit. */
        fun empty(stepsPerBar: Int): BarSteps = BarSteps(stepsPerBar, ByteArray(DrumSound.entries.size * stepsPerBar))

        /** Bar [bar] of [pattern] in the steps [grid] shows; the hits a shorter signature hides are left out, not lost. */
        fun of(pattern: Pattern, bar: Int, grid: StepGrid): BarSteps {
            val steps = grid.stepsPerBar
            val codes = ByteArray(DrumSound.entries.size * steps)
            for ((address, level) in pattern.hits) {
                if (address.bar == bar && address.step < steps) codes[address.sound.ordinal * steps + address.step] = level.code.toByte()
            }
            return BarSteps(steps, codes)
        }
    }
}
