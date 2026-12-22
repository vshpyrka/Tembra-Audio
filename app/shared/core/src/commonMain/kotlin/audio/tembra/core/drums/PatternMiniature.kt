package audio.tembra.core.drums

/**
 * What Timeline draws of a pattern clip (feature 014, spec FR-017; data-model §4.3): the pattern's hits as packed
 * levels with the numbers that place them in beats. Immutable, and equal for equal patterns on the same grid at the
 * same offset whatever the clip's place and length, so it is a stable input of the clip's draw.
 */
class PatternMiniature private constructor(
    val bars: Int,
    val stepsPerBar: Int,
    val beatsPerStep: Double,
    val periodBeats: Double,
    val offsetBeats: Double,
    private val packed: ShortArray,
) {
    /** The level code at a step (0 empty, then `HitLevel.code`); 0 for a step outside what the pattern stores. */
    fun levelCode(sound: DrumSound, bar: Int, step: Int): Int {
        if (bar !in 0 until Pattern.MAX_BARS || step !in 0 until StepGrid.MAX_STEPS) return 0
        return (packed[bar * StepGrid.MAX_STEPS + step].toInt() shr (Pattern.BITS_PER_SOUND * sound.ordinal)) and LEVEL_MASK
    }

    override fun equals(other: Any?): Boolean =
        this === other || (
            other is PatternMiniature && bars == other.bars && stepsPerBar == other.stepsPerBar && beatsPerStep == other.beatsPerStep &&
                periodBeats == other.periodBeats && offsetBeats == other.offsetBeats && packed.contentEquals(other.packed)
            )

    override fun hashCode(): Int {
        var result = bars
        result = 31 * result + stepsPerBar
        result = 31 * result + beatsPerStep.hashCode()
        result = 31 * result + periodBeats.hashCode()
        result = 31 * result + offsetBeats.hashCode()
        return 31 * result + packed.contentHashCode()
    }

    override fun toString(): String = "PatternMiniature(bars=$bars, stepsPerBar=$stepsPerBar, periodBeats=$periodBeats, offsetBeats=$offsetBeats)"

    companion object {
        private const val LEVEL_MASK = 0x3

        /** The miniature of [clip]'s pattern on the bar lines of [grid]: its period and the clip's offset in beats. */
        fun of(clip: PatternClip, grid: StepGrid): PatternMiniature = PatternMiniature(
            bars = clip.pattern.bars,
            stepsPerBar = grid.stepsPerBar,
            beatsPerStep = grid.beatsPerStep,
            periodBeats = clip.pattern.bars * grid.barBeats,
            offsetBeats = clip.offsetBars * grid.barBeats,
            packed = clip.pattern.packedSteps(),
        )
    }
}
