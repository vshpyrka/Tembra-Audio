package audio.tembra.core.effects

import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The delay's settings (feature 013, spec FR-034; data-model.md §1; contracts/effect-dsp.md "Settings", kind 5). */
class DelaySettingsTest {

    private val four = TimeSignature.FourFour

    @Test
    fun aNewDelayIsAQuarterNoteInTimeWithTheProject() {
        val settings = DelaySettings()
        assertTrue(settings.sync)
        assertEquals(NoteValue.Quarter, settings.note)
        assertEquals(350f, settings.timeMs)
        assertEquals(0.35f, settings.feedback)
        assertEquals(0.3f, settings.damping)
        assertFalse(settings.pingPong)
        assertEquals(0.3f, settings.mix)
        assertEquals(EffectType.Delay, settings.type)
        assertEquals(settings, EffectSettings.defaultOf(EffectType.Delay))
    }

    @Test
    fun theValuesAreInTheParameterOrderOfTheContract() {
        // 0 sync, 1 time (free, ms), 2 time (in time, beats), 3 feedback, 4 damping, 5 ping-pong, 6 mix
        assertContentEquals(floatArrayOf(1f, 350f, 1f, 0.35f, 0.3f, 0f, 0.3f), DelaySettings().values(four))
        val slapback = DelaySettings(sync = false, timeMs = 110f, feedback = 0f, damping = 0.2f, pingPong = true, mix = 0.35f)
        assertContentEquals(floatArrayOf(0f, 110f, 1f, 0f, 0.2f, 1f, 0.35f), slapback.values(four))
        assertEquals(EffectType.Delay.parameters.size, slapback.values(four).size)
    }

    @Test
    fun theNoteValueIsSentInTheProjectsBeats() {
        // A quarter note is one beat where the signature counts quarters and two where it counts eighths.
        assertEquals(1f, DelaySettings().values(TimeSignature.ThreeFour)[2])
        assertEquals(2f, DelaySettings().values(TimeSignature.SixEight)[2])
        assertEquals(0.75f, DelaySettings(note = NoteValue.DottedEighth).values(four)[2])
        assertEquals(1.5f, DelaySettings(note = NoteValue.DottedEighth).values(TimeSignature.SevenEight)[2])
        assertEquals(4f, DelaySettings(note = NoteValue.Half).values(TimeSignature.SixEight)[2])
        assertEquals((2.0 / 3.0).toFloat(), DelaySettings(note = NoteValue.TripletQuarter).values(four)[2])
        // The beats are sent whether or not the delay is in time, so switching Sync needs one value only.
        assertEquals(0.5f, DelaySettings(sync = false, note = NoteValue.Eighth).values(four)[2])
        // Nothing else depends on the signature.
        val inFour = DelaySettings().values(TimeSignature.FourFour)
        val inSix = DelaySettings().values(TimeSignature.SixEight)
        assertEquals(listOf(2), inFour.indices.filter { inFour[it] != inSix[it] })
    }

    @Test
    fun clampedHoldsEveryValueInsideItsRange() {
        assertEquals(
            DelaySettings(sync = false, note = NoteValue.Half, timeMs = 2000f, feedback = 0.95f, damping = 1f, pingPong = true, mix = 1f),
            DelaySettings(sync = false, note = NoteValue.Half, timeMs = 9000f, feedback = 1.2f, damping = 3f, pingPong = true, mix = 1.1f).clamped(),
        )
        assertEquals(
            DelaySettings(timeMs = 1f, feedback = 0f, damping = 0f, mix = 0f),
            DelaySettings(timeMs = 0f, feedback = -0.1f, damping = -1f, mix = -1f).clamped(),
        )
        assertEquals(DelaySettings(), DelaySettings().clamped())
        assertEquals(DelaySettings(), DelaySettings(timeMs = Float.NaN, feedback = Float.NaN).clamped())
    }

    @Test
    fun inRangeTellsWhatTheDocumentMayHold() {
        assertTrue(DelaySettings().inRange)
        assertTrue(DelaySettings(timeMs = 1f, feedback = 0f, damping = 0f, mix = 0f).inRange)
        assertTrue(DelaySettings(timeMs = 2000f, feedback = 0.95f, damping = 1f, mix = 1f).inRange)
        assertFalse(DelaySettings(timeMs = 0.5f).inRange)
        assertFalse(DelaySettings(timeMs = 2001f).inRange)
        assertFalse(DelaySettings(feedback = 0.96f).inRange)
        assertFalse(DelaySettings(damping = 1.1f).inRange)
        assertFalse(DelaySettings(mix = -0.1f).inRange)
    }

    @Test
    fun theSettingsReadAndWriteTheirOwnValue() {
        val settings = DelaySettings(sync = false, timeMs = 110f, feedback = 0.45f, damping = 0.25f, mix = 0.35f)
        assertEquals(listOf(110f, 0.45f, 0.25f, 0.35f), EffectSettings.settingsOf(EffectType.Delay).map { it.valueIn(settings) })
        assertEquals(settings.copy(timeMs = 500f), DelaySettings.Time.withValue(settings, 500f))
        assertEquals(settings.copy(feedback = 0.6f), DelaySettings.Feedback.withValue(settings, 0.6f))
        assertEquals(settings.copy(damping = 0.4f), DelaySettings.Damping.withValue(settings, 0.4f))
        assertEquals(settings.copy(mix = 0.2f), DelaySettings.Mix.withValue(settings, 0.2f))
        assertEquals(settings.copy(feedback = 0.95f), DelaySettings.Feedback.withValue(settings, 1f))
    }

    @Test
    fun theRangesLawsAndUnitsAreTheContracts() {
        assertEquals(1f..2000f, DelaySettings.Time.range)
        assertEquals(SettingLaw.Logarithmic, DelaySettings.Time.law)
        assertEquals(SettingUnit.Milliseconds, DelaySettings.Time.unit)
        assertEquals(0f..0.95f, DelaySettings.Feedback.range)
        assertEquals(SettingLaw.Linear, DelaySettings.Feedback.law)
        assertEquals(SettingUnit.Percent, DelaySettings.Feedback.unit)
        assertEquals(0f..1f, DelaySettings.Damping.range)
        assertEquals(0f..1f, DelaySettings.Mix.range)
    }

    // --- Switching Sync (spec FR-034) --------------------------------------------------------------------------------

    @Test
    fun switchingSyncOnTakesTheNoteValueNearestToTheCurrentTime() {
        val free = DelaySettings(sync = false, note = NoteValue.Half, timeMs = 350f, feedback = 0.5f)
        val synced = free.withSync(on = true, tempo = Tempo(120), signature = four)
        // At 120 BPM the triplet quarter is 333 ms, the nearest of the ten to 350 ms.
        assertEquals(free.copy(sync = true, note = NoteValue.TripletQuarter), synced)
        assertEquals(350f, synced.timeMs)
    }

    @Test
    fun switchingSyncOnFollowsTheTempoAndTheSignature() {
        val free = DelaySettings(sync = false, timeMs = 500f)
        assertEquals(NoteValue.Quarter, free.withSync(true, Tempo(120), four).note)
        assertEquals(NoteValue.Eighth, free.withSync(true, Tempo(60), four).note)
        assertEquals(NoteValue.Eighth, free.withSync(true, Tempo(120), TimeSignature.SixEight).note)
    }

    @Test
    fun switchingSyncOffKeepsTheNotesTimeAtTheProjectsTempo() {
        val quarter = DelaySettings(sync = true, note = NoteValue.Quarter, timeMs = 350f, mix = 0.4f)
        assertEquals(quarter.copy(sync = false, timeMs = 500f), quarter.withSync(on = false, tempo = Tempo(120), signature = four))
        assertEquals(1000f, quarter.withSync(false, Tempo(120), TimeSignature.SixEight).timeMs)
        val triplet = DelaySettings(note = NoteValue.TripletSixteenth).withSync(false, Tempo(240), four)
        assertTrue(abs(triplet.timeMs - 41.6667f) < 1e-3f, "was ${triplet.timeMs}")
        assertEquals(NoteValue.TripletSixteenth, triplet.note)
    }

    @Test
    fun switchingSyncOffKeepsAtMostTwoSeconds() {
        // A half note at 40 BPM lasts three seconds; the free time ends at 2 000 ms.
        val half = DelaySettings(sync = true, note = NoteValue.Half)
        assertEquals(2000f, half.withSync(on = false, tempo = Tempo(40), signature = four).timeMs)
        assertEquals(2000f, half.withSync(false, Tempo(40), TimeSignature.SixEight).timeMs)
        assertTrue(half.withSync(false, Tempo(40), four).inRange)
    }

    @Test
    fun switchingSyncToWhatItIsChangesNothing() {
        val synced = DelaySettings(sync = true, note = NoteValue.Eighth, timeMs = 120f)
        assertSame(synced, synced.withSync(on = true, tempo = Tempo(120), signature = four))
        val free = synced.copy(sync = false)
        assertSame(free, free.withSync(on = false, tempo = Tempo(120), signature = four))
    }

    @Test
    fun offAndOnAgainReturnsToTheNoteValue() {
        for (tempo in listOf(Tempo(40), Tempo(120), Tempo(240))) {
            for (note in NoteValue.entries) {
                val synced = DelaySettings(note = note)
                val free = synced.withSync(false, tempo, four)
                if (note.millisecondsAt(tempo, four) <= 2000.0) assertEquals(note, free.withSync(true, tempo, four).note, "$note at ${tempo.bpm}")
            }
        }
    }
}
