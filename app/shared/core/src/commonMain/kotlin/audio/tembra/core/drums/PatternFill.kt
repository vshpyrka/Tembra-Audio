package audio.tembra.core.drums

import kotlinx.collections.immutable.toPersistentMap

/**
 * "Fill" and "Clear" of a sound's menu (feature 014, spec FR-059; contracts/document-and-session.md §2.4): pure
 * functions whose result travels in one `SetPattern`, so each is one undo step.
 */
object PatternFill {

    /**
     * [pattern] with a Normal hit of [sound] on every [n]-th step of every bar, counted from the bar's first step up
     * to [grid]'s count, and every other hit of that sound removed, hidden ones included. The other sounds are left.
     */
    fun every(pattern: Pattern, sound: DrumSound, n: Int, grid: StepGrid): Pattern {
        require(n >= 1) { "A fill needs a step count of at least 1, was $n" }
        val hits = clear(pattern, sound).hits.builder()
        for (bar in 0 until pattern.bars) {
            for (step in 0 until grid.stepsPerBar step n) hits[StepAddress(sound, bar, step)] = HitLevel.Normal
        }
        return pattern.copy(hits = hits.build())
    }

    /** [pattern] without any hit of [sound]. */
    fun clear(pattern: Pattern, sound: DrumSound): Pattern {
        if (pattern.hits.keys.none { it.sound == sound }) return pattern
        return pattern.copy(hits = pattern.hits.filterKeys { it.sound != sound }.toPersistentMap())
    }
}
