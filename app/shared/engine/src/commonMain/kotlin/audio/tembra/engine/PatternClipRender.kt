package audio.tembra.engine

/**
 * One pattern clip as the engine schedules it (`tembra_pattern_clip`): [track] is the arrangement index of its drum
 * track; [startBeats] and [lengthBeats] place it; [offsetBeats] is how far into its pattern it begins (whole bars, in
 * beats); [bars] is the pattern's length, 1, 2 or 4; [steps] holds the hits, [DrumsAudio.STEP_WORDS] words indexed
 * `bar × 20 + step`, two bits a sound from the kit's first: 0 empty, 1 Soft, 2 Normal, 3 Accent.
 *
 * The mapper hands the same [steps] instance for as long as the clip's pattern is the same instance, and nobody writes
 * into it. Equal by what it holds, so two tables can be compared.
 */
class PatternClipRender(
    val track: Int,
    val startBeats: Double,
    val lengthBeats: Double,
    val offsetBeats: Double,
    val bars: Int,
    val steps: ShortArray,
) {
    init {
        require(bars == 1 || bars == 2 || bars == DrumsAudio.MAX_BARS) { "a pattern is 1, 2 or 4 bars long, was $bars" }
        require(steps.size == DrumsAudio.STEP_WORDS) { "a clip's steps are ${DrumsAudio.STEP_WORDS} words, was ${steps.size}" }
    }

    override fun equals(other: Any?): Boolean =
        this === other || (
            other is PatternClipRender && track == other.track && startBeats == other.startBeats && lengthBeats == other.lengthBeats &&
                offsetBeats == other.offsetBeats && bars == other.bars && steps.contentEquals(other.steps)
            )

    override fun hashCode(): Int {
        var result = track
        result = 31 * result + startBeats.hashCode()
        result = 31 * result + lengthBeats.hashCode()
        result = 31 * result + offsetBeats.hashCode()
        result = 31 * result + bars
        return 31 * result + steps.contentHashCode()
    }

    override fun toString(): String = "PatternClipRender(track=$track, startBeats=$startBeats, lengthBeats=$lengthBeats, offsetBeats=$offsetBeats, bars=$bars)"
}
