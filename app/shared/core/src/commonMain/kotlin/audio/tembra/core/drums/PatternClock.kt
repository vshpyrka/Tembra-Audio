package audio.tembra.core.drums

import kotlin.math.floor

/**
 * Which step of a pattern clip sounds at a beat (feature 014, spec FR-041, FR-050; data-model §1.6): the closed form
 * the engine schedules hits by, read backwards. Pure and allocation-free, for the draw phase.
 */
object PatternClock {

    /**
     * The bar and step of [clip]'s pattern that is under [audibleBeats] on the bar lines of [grid], or
     * [PatternStep.None] outside the clip. The bars are counted from the clip's start, [PatternClip.offsetBars] naming
     * the pattern's bar there, and repeat for as long as the clip lasts. With [swing] an odd step begins
     * `swing / 100 × beatsPerStep / 3` later, so the even step before it lasts that much longer.
     */
    fun stepAt(audibleBeats: Double, clip: PatternClip, grid: StepGrid, swing: Swing): PatternStep {
        val start = clip.startBeats.value
        if (audibleBeats < start || audibleBeats >= start + clip.lengthBeats.value) return PatternStep.None
        val bars = clip.pattern.bars
        if (bars < 1) return PatternStep.None
        val barBeats = grid.barBeats
        val sinceStart = audibleBeats - start
        val barsIn = floor(sinceStart / barBeats).toInt()
        val bar = (barsIn + clip.offsetBars).mod(bars)
        val inBar = sinceStart - barsIn * barBeats
        val pairBeats = 2 * grid.beatsPerStep
        val pair = floor(inBar / pairBeats).toInt().coerceIn(0, grid.stepsPerBar / 2 - 1)
        val inPair = inBar - pair * pairBeats
        val odd = inPair >= grid.beatsPerStep + grid.swingDelay(1, swing)
        return PatternStep.of(bar, pair * 2 + if (odd) 1 else 0)
    }

    /**
     * How long before [audibleBeats] the step that [stepAt] names began, in beats: what a hit's pulse is drawn from
     * (spec FR-043). An odd step begins later by the swing, as it sounds; 0 outside the clip, where no step sounds.
     */
    fun beatsIntoStep(audibleBeats: Double, clip: PatternClip, grid: StepGrid, swing: Swing): Double {
        val start = clip.startBeats.value
        if (audibleBeats < start || audibleBeats >= start + clip.lengthBeats.value) return 0.0
        if (clip.pattern.bars < 1) return 0.0
        val barBeats = grid.barBeats
        val sinceStart = audibleBeats - start
        val inBar = sinceStart - floor(sinceStart / barBeats) * barBeats
        val pairBeats = 2 * grid.beatsPerStep
        val pair = floor(inBar / pairBeats).toInt().coerceIn(0, grid.stepsPerBar / 2 - 1)
        val inPair = inBar - pair * pairBeats
        val oddStart = grid.beatsPerStep + grid.swingDelay(1, swing)
        return if (inPair >= oddStart) inPair - oddStart else inPair
    }
}
