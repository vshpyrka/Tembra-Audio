package audio.tembra.core.drums

import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable

/**
 * A drum track's swing as a whole percentage (feature 014, spec FR-050): 0 plays the sixteenths evenly, 100 delays
 * every second one by a third of a step. Serialised as the bare integer. Like a pan, the range is a rule of
 * `ProjectEditor` (rejecting) and `ProjectValidator` (reporting), not of the constructor, so a document with a bad
 * swing can still be reported; [clamped] is the constructor for live input.
 */
@JvmInline
@Serializable
value class Swing(val percent: Int) {

    /** True when the value is one the document may hold. */
    val inRange: Boolean get() = percent in 0..MAX

    /** 0..1, held inside the range: the share of the full delay. */
    val fraction: Double get() = percent.coerceIn(0, MAX) / MAX.toDouble()

    companion object {
        const val MAX = 100
        val None: Swing = Swing(0)

        /** [percent] held inside 0..100; never throws. */
        fun clamped(percent: Int): Swing = Swing(percent.coerceIn(0, MAX))
    }
}
