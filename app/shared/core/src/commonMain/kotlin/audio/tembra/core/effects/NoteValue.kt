package audio.tembra.core.effects

import audio.tembra.core.metronome.BeatUnit
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * The time of a delay in time with the project (feature 013, spec FR-034): 1/2, 1/4, 1/8 and 1/16 and the dotted and
 * triplet forms of 1/4, 1/8 and 1/16, in the order of contracts/effect-dsp.md. The document stores the note value,
 * never a time (Constitution V); the engine is sent [beatsOf] and follows the tempo itself.
 */
@Serializable
enum class NoteValue(val label: String, val quarterNotes: Double) {
    @SerialName("1/2")
    Half("1/2", 2.0),

    @SerialName("1/4")
    Quarter("1/4", 1.0),

    @SerialName("1/8")
    Eighth("1/8", 0.5),

    @SerialName("1/16")
    Sixteenth("1/16", 0.25),

    @SerialName("1/4.")
    DottedQuarter("Dotted 1/4", 1.5),

    @SerialName("1/8.")
    DottedEighth("Dotted 1/8", 0.75),

    @SerialName("1/16.")
    DottedSixteenth("Dotted 1/16", 0.375),

    @SerialName("1/4T")
    TripletQuarter("Triplet 1/4", 2.0 / 3.0),

    @SerialName("1/8T")
    TripletEighth("Triplet 1/8", 1.0 / 3.0),

    @SerialName("1/16T")
    TripletSixteenth("Triplet 1/16", 1.0 / 6.0);

    /** The note's length in beats of [signature]'s unit: a quarter note is one beat in 4/4 and two in 6/8, as `GridSize.beatsOf`. */
    fun beatsOf(signature: TimeSignature): Double = when (signature.unit) {
        BeatUnit.Quarter -> quarterNotes
        BeatUnit.Eighth -> quarterNotes * 2
    }

    /** The note's length in milliseconds at [tempo], which counts [signature]'s beat. */
    fun millisecondsAt(tempo: Tempo, signature: TimeSignature): Double = beatsOf(signature) * MILLISECONDS_PER_MINUTE / tempo.bpm

    companion object {
        private const val MILLISECONDS_PER_MINUTE = 60_000.0

        /** The note value whose time at [tempo] is closest to [milliseconds]; of two equally close, the first in the contract's order. */
        fun nearest(milliseconds: Float, tempo: Tempo, signature: TimeSignature): NoteValue =
            entries.minBy { abs(it.millisecondsAt(tempo, signature) - milliseconds) }
    }
}
