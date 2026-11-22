package audio.tembra.ui.effects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import audio.tembra.core.effects.plot.PlotAxis
import audio.tembra.engine.EffectLevels
import kotlinx.coroutines.delay
import kotlin.math.round

/**
 * A compressor card's 10 Hz mirror of its live readings, for the semantics only (feature 013, contracts/effects-ui.md
 * "EffectLevelMirror"; spec FR-066; research R15; the pattern of `MixerLevelMirror`): the reduction in tenths of a
 * decibel as snapshot state, refreshed from the readings the card's meter fills while it draws, so the mirror adds no
 * read of the engine. The state changes only when its value does, so the meter recomposes for what it says at most ten
 * times a second; the bar and the marker are drawn from the readings themselves, each frame.
 *
 * One per open compressor card. Its companion reads a slot of the readings for everyone that shows them.
 */
internal class EffectLevelMirror {
    private val reductionState = mutableFloatStateOf(0f)

    /** The watched compressor's reduction in dB, at or below 0, in tenths; 0 while it rests. */
    val reductionDb: FloatState get() = reductionState

    /** One step: slot [slot]'s reduction from [levels]. */
    fun update(levels: EffectLevels, slot: Int) {
        val next = round(reductionOf(levels, slot) * TENTHS) / TENTHS
        if (reductionState.floatValue != next) reductionState.floatValue = next
    }

    /** Back to rest (the card has no slot). */
    fun clear() {
        if (reductionState.floatValue != 0f) reductionState.floatValue = 0f
    }

    companion object {
        /** The foot of the reduction meter's scale, in dB (spec FR-030). */
        const val FLOOR_DB = -24f

        private const val TENTHS = 10f

        /**
         * The gain reduction of the effect watched in [slot] as the meter shows it, in dB from [FLOOR_DB] to 0: 0 for
         * a card without a slot and while the effect does not sound in the engine (spec FR-030: the meter rests).
         */
        fun reductionOf(levels: EffectLevels, slot: Int): Float {
            if (!sounds(levels, slot)) return 0f
            val reduction = levels.reductionDb[slot]
            return if (reduction.isNaN()) 0f else reduction.coerceIn(FLOOR_DB, 0f)
        }

        /**
         * The level of the sound coming into the effect watched in [slot], in dB up to 0, where the marker on the
         * curve stands; not a number where there is no marker (spec FR-030): for a card without a slot, while the
         * effect does not sound, and while no sound passes, which is a level at or under the plot's left edge.
         */
        fun inputOf(levels: EffectLevels, slot: Int): Float {
            if (!sounds(levels, slot)) return Float.NaN
            val input = levels.inputDb[slot]
            return if (input.isNaN() || input <= PlotAxis.LEVEL_LOW_DB) Float.NaN else input.coerceAtMost(PlotAxis.LEVEL_HIGH_DB)
        }

        private fun sounds(levels: EffectLevels, slot: Int): Boolean = slot in 0 until EffectLevels.SLOTS && (levels.activeMask shr slot) and 1 == 1
    }
}

/**
 * The mirror of one compressor card's meter, stepping at 10 Hz while the card has a [slot]: the one `LaunchedEffect` the
 * readings add, keyed so that another slot restarts it. [levels] are the readings the meter fills each frame it draws.
 */
@Composable
internal fun rememberEffectLevelMirror(levels: EffectLevels, slot: Int): EffectLevelMirror {
    val mirror = remember { EffectLevelMirror() }
    LaunchedEffect(levels, slot) {
        if (slot !in 0 until EffectLevels.SLOTS) {
            mirror.clear()
            return@LaunchedEffect
        }
        while (true) {
            withFrameNanos { }
            mirror.update(levels, slot)
            delay(MIRROR_MILLIS)
        }
    }
    return mirror
}

private const val MIRROR_MILLIS = 100L
