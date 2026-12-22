package audio.tembra.core.drums

import kotlin.jvm.JvmInline

/**
 * A step of a pattern that sounds now, or [None] (feature 014, spec FR-041): the pattern's bar and the step of that
 * bar, packed into one number so that the draw phase, which asks sixty times a second, allocates nothing.
 */
@JvmInline
value class PatternStep private constructor(private val packed: Int) {

    val isNone: Boolean get() = packed < 0

    /** The pattern's bar, from 0; meaningless for [None]. */
    val bar: Int get() = packed / StepGrid.MAX_STEPS

    /** The step of that bar, from 0; meaningless for [None]. */
    val step: Int get() = packed % StepGrid.MAX_STEPS

    companion object {
        val None: PatternStep = PatternStep(-1)

        fun of(bar: Int, step: Int): PatternStep = PatternStep(bar * StepGrid.MAX_STEPS + step)
    }
}
