package audio.tembra.core.effects

import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlin.test.Test
import kotlin.test.assertEquals

/** The ten note values of a delay in time with the project (feature 013, spec FR-034; contracts/effect-dsp.md "Settings"). */
class NoteValueTest {

    @Test
    fun theTenValuesInQuarterNotesInTheContractsOrder() {
        assertEquals(
            listOf(
                NoteValue.Half to 2.0,
                NoteValue.Quarter to 1.0,
                NoteValue.Eighth to 0.5,
                NoteValue.Sixteenth to 0.25,
                NoteValue.DottedQuarter to 1.5,
                NoteValue.DottedEighth to 0.75,
                NoteValue.DottedSixteenth to 0.375,
                NoteValue.TripletQuarter to 2.0 / 3.0,
                NoteValue.TripletEighth to 1.0 / 3.0,
                NoteValue.TripletSixteenth to 1.0 / 6.0,
            ),
            NoteValue.entries.map { it to it.quarterNotes },
        )
    }

    @Test
    fun theLabelsAreTheCopysNoteValues() {
        assertEquals(
            listOf("1/2", "1/4", "1/8", "1/16", "Dotted 1/4", "Dotted 1/8", "Dotted 1/16", "Triplet 1/4", "Triplet 1/8", "Triplet 1/16"),
            NoteValue.entries.map { it.label },
        )
    }

    @Test
    fun beatsAreQuarterNotesWhereTheSignatureCountsQuarters() {
        for (signature in listOf(TimeSignature.FourFour, TimeSignature.ThreeFour, TimeSignature.TwoFour, TimeSignature.FiveFour)) {
            for (note in NoteValue.entries) assertEquals(note.quarterNotes, note.beatsOf(signature), "$note in ${signature.label}")
        }
    }

    @Test
    fun beatsDoubleWhereTheSignatureCountsEighths() {
        for (signature in listOf(TimeSignature.SixEight, TimeSignature.SevenEight)) {
            for (note in NoteValue.entries) assertEquals(2 * note.quarterNotes, note.beatsOf(signature), "$note in ${signature.label}")
        }
        assertEquals(2.0, NoteValue.Quarter.beatsOf(TimeSignature.SixEight))
        assertEquals(4.0, NoteValue.Half.beatsOf(TimeSignature.SevenEight))
    }

    @Test
    fun theTimeOfANoteFollowsTheTempoAndTheBeatTheSignatureCounts() {
        assertEquals(500.0, NoteValue.Quarter.millisecondsAt(Tempo(120), TimeSignature.FourFour))
        assertEquals(250.0, NoteValue.Eighth.millisecondsAt(Tempo(120), TimeSignature.FourFour))
        assertEquals(3000.0, NoteValue.Half.millisecondsAt(Tempo(40), TimeSignature.FourFour))
        // At 120 BPM in 6/8 the tempo counts eighths: a quarter note is two beats, one second.
        assertEquals(1000.0, NoteValue.Quarter.millisecondsAt(Tempo(120), TimeSignature.SixEight))
        // The longest case of the DSP contract: a half note in a signature of eighths at 40 BPM is six seconds.
        assertEquals(6000.0, NoteValue.Half.millisecondsAt(Tempo(40), TimeSignature.SixEight))
    }

    @Test
    fun nearestTakesTheNoteValueClosestInTime() {
        val tempo = Tempo(120)
        val four = TimeSignature.FourFour
        assertEquals(NoteValue.TripletQuarter, NoteValue.nearest(350f, tempo, four))  // 333 ms, not the dotted eighth's 375
        assertEquals(NoteValue.Quarter, NoteValue.nearest(500f, tempo, four))
        assertEquals(NoteValue.DottedEighth, NoteValue.nearest(370f, tempo, four))
        assertEquals(NoteValue.Eighth, NoteValue.nearest(250f, tempo, four))
        assertEquals(NoteValue.Half, NoteValue.nearest(2000f, tempo, four))           // nothing is longer than the half note
        assertEquals(NoteValue.TripletSixteenth, NoteValue.nearest(1f, tempo, four))  // nothing is shorter than the triplet sixteenth
    }

    @Test
    fun nearestFollowsTheTempoAndTheSignature() {
        assertEquals(NoteValue.Eighth, NoteValue.nearest(500f, Tempo(60), TimeSignature.FourFour))
        assertEquals(NoteValue.Eighth, NoteValue.nearest(500f, Tempo(120), TimeSignature.SixEight))
        assertEquals(NoteValue.Half, NoteValue.nearest(500f, Tempo(240), TimeSignature.FourFour))
    }

    @Test
    fun everyNoteValueIsItsOwnNearest() {
        for (tempo in listOf(Tempo(40), Tempo(97), Tempo(240))) {
            for (signature in TimeSignature.entries) {
                for (note in NoteValue.entries) {
                    assertEquals(note, NoteValue.nearest(note.millisecondsAt(tempo, signature).toFloat(), tempo, signature), "$note at ${tempo.bpm} in ${signature.label}")
                }
            }
        }
    }
}
