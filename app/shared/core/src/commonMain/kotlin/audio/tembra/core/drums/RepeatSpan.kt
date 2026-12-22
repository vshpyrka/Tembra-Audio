package audio.tembra.core.drums

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * One repetition of a pattern clip's pattern, the part of it its clip holds (feature 014, spec FR-054;
 * contracts/drum-sounds-and-timing.md §6): what the repeat of Pads plays again and again, from [startBeats] to
 * [endBeats], which is not part of it. In beats, so a tempo change leaves a span where it is (Constitution III).
 *
 * The repetitions are counted from the clip's start, with [PatternClip.offsetBars] naming the pattern's bar that
 * sounds there: with `origin = start − offset` and `k = floor((beat − origin) / period)` a beat lies in
 * `[max(start, origin + k × period), min(end, origin + (k + 1) × period))`. So the first repetition of a clip with an
 * offset is shorter than the pattern, and so is the last one of a clip that ends inside a repetition. The engine
 * finds its own span by the same rule (`repeat_span.h`, rule 13 of the ABI's revision 12); this is the rule for
 * whoever builds the engine's rule or shows the span.
 */
data class RepeatSpan(val startBeats: Double, val endBeats: Double) {

    val lengthBeats: Double get() = endBeats - startBeats

    companion object {
        /** The pattern's length on the bar lines of [grid]: how far apart two repetitions of [clip] begin. 0 for a pattern without a bar. */
        fun periodBeats(clip: PatternClip, grid: StepGrid): Double = max(clip.pattern.bars, 0) * grid.barBeats

        /**
         * How far into its pattern [clip] begins: the bar its offset names, inside the pattern whatever the offset's
         * number is (a pattern made shorter keeps its clip's offset), on the bar lines of [grid].
         */
        fun offsetBeats(clip: PatternClip, grid: StepGrid): Double {
            val bars = clip.pattern.bars
            return if (bars < 1) 0.0 else clip.offsetBars.mod(bars) * grid.barBeats
        }

        /** The repetition of [clip]'s pattern that [beats] lies in, or null outside the clip and for a pattern without a bar. */
        fun at(beats: Double, clip: PatternClip, grid: StepGrid): RepeatSpan? {
            val start = clip.startBeats.value
            val end = clip.endBeats.value
            if (beats < start || beats >= end) return null
            val period = periodBeats(clip, grid)
            if (period <= 0.0) return null
            val origin = start - offsetBeats(clip, grid)
            val repetition = floor((beats - origin) / period)
            return RepeatSpan(max(start, origin + repetition * period), min(end, origin + (repetition + 1) * period))
        }
    }
}
