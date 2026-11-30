package audio.tembra.ui.effects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import audio.tembra.core.effects.plot.PlotAxis
import audio.tembra.engine.EffectLevels
import audio.tembra.ui.session.EffectTelemetry
import kotlinx.coroutines.delay
import kotlin.math.round

/**
 * A compressor card's 10 Hz mirror of its live readings, for the semantics only (feature 013, contracts/effects-ui.md
 * "EffectLevelMirror"; spec FR-066; research R15; the pattern of `MixerLevelMirror`): the reduction in tenths of a
 * decibel as snapshot state. The state changes only when its value does, so the meter recomposes for what it says at
 * most ten times a second; the bar and the marker are drawn from the readings themselves, each frame.
 *
 * The mirror reads the telemetry itself, into readings of its own, at the time of the frame it steps in: a session
 * reads the engine once for a frame time, so the mirror's step costs no read beyond the one the bar's drawing makes.
 * What the meter says therefore does not wait for the bar to be drawn: it is right also while the meter is composed
 * and not on show.
 *
 * One per open compressor card. Its companion reads a slot of the readings for everyone that shows them.
 */
internal class EffectLevelMirror {
    private val reductionState = mutableFloatStateOf(0f)
    private val levels = EffectLevels()

    /** The watched compressor's reduction in dB, at or below 0, in tenths; 0 while it rests. */
    val reductionDb: FloatState get() = reductionState

    /** One step: slot [slot]'s reduction as [telemetry] reads it for the frame at [frameNanos]. */
    fun update(slot: Int, telemetry: EffectTelemetry, frameNanos: Long) {
        telemetry.read(frameNanos, levels)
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

        /**
         * The peak of the sound coming into the effect watched in [slot], in dB from the plots' −60 dB floor to 0: the
         * floor while no sound passes; not a number for a card without a slot and while the effect does not sound.
         * For a picture that sinks away smoothly when the sound stops (the lit part of a distortion's curve, spec
         * FR-075), which needs a level to fall to; [inputOf] has none at silence.
         */
        fun peakOf(levels: EffectLevels, slot: Int): Float {
            if (!sounds(levels, slot)) return Float.NaN
            val input = levels.inputDb[slot]
            return if (input.isNaN()) PlotAxis.LEVEL_LOW_DB else input.coerceIn(PlotAxis.LEVEL_LOW_DB, PlotAxis.LEVEL_HIGH_DB)
        }

        private fun sounds(levels: EffectLevels, slot: Int): Boolean = slot in 0 until EffectLevels.SLOTS && (levels.activeMask shr slot) and 1 == 1
    }
}

/**
 * The mirror of one compressor card's meter, stepping at 10 Hz while the card has a [slot]: the one `LaunchedEffect` the
 * readings add, keyed so that another slot or another [telemetry] restarts it. Without a slot it rests and reads
 * nothing.
 */
@Composable
internal fun rememberEffectLevelMirror(slot: Int, telemetry: EffectTelemetry): EffectLevelMirror {
    val mirror = remember { EffectLevelMirror() }
    LaunchedEffect(slot, telemetry) {
        if (slot !in 0 until EffectLevels.SLOTS) {
            mirror.clear()
            return@LaunchedEffect
        }
        while (true) {
            val frameNanos = withFrameNanos { it }
            mirror.update(slot, telemetry, frameNanos)
            delay(MIRROR_MILLIS)
        }
    }
    return mirror
}

private const val MIRROR_MILLIS = 100L
