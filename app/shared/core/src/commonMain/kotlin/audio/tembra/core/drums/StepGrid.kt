package audio.tembra.core.drums

import audio.tembra.core.metronome.BeatUnit
import audio.tembra.core.metronome.TimeSignature

/**
 * The grid of sixteenth notes a time signature gives one bar (feature 014, spec FR-026; data-model §1.6): derived,
 * never stored. A beat is the signature's unit, so a quarter-note beat holds four steps and an eighth-note beat two;
 * 4/4 has 16 steps a bar, 3/4 and 6/8 twelve, 2/4 eight, 5/4 twenty and 7/8 fourteen. The count is even in every
 * signature, which is what lets swing pair the steps.
 */
data class StepGrid(val beatsPerBar: Int, val stepsPerBeat: Int) {

    /** A step's length in beats: 0.25 where the beat is a quarter note, 0.5 where it is an eighth. */
    val beatsPerStep: Double get() = 1.0 / stepsPerBeat

    val stepsPerBar: Int get() = beatsPerBar * stepsPerBeat

    /** A bar's length in beats, as a number to do arithmetic with. */
    val barBeats: Double get() = beatsPerBar.toDouble()

    /**
     * How much later than its place on the grid [step] begins, in beats (spec FR-050): `swing / 100 × beatsPerStep / 3`
     * for an odd step (the second, fourth, … of the bar), nothing for an even one.
     */
    fun swingDelay(step: Int, swing: Swing): Double = if (step % 2 == 1) swing.fraction * beatsPerStep / SWING_DIVISOR else 0.0

    companion object {
        /** The steps a bar stores, whatever the signature shows: 5/4's twenty (data-model §1.4). */
        const val MAX_STEPS = 20

        private const val SWING_DIVISOR = 3

        /**
         * The grid of [timeSignature], the same instance every time: the Pads composables that take a grid compare it
         * by instance, since this module has no Compose compiler to infer it stable, and a new one with every state
         * would keep them from skipping.
         */
        fun of(timeSignature: TimeSignature): StepGrid = bySignature[timeSignature.ordinal]

        private val bySignature: List<StepGrid> = TimeSignature.entries.map { signature ->
            StepGrid(
                beatsPerBar = signature.beats,
                stepsPerBeat = when (signature.unit) {
                    BeatUnit.Quarter -> 4
                    BeatUnit.Eighth -> 2
                },
            )
        }
    }
}
