package audio.tembra.ui.automation

import audio.tembra.core.automation.PanScale
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the readout beside a point says (feature 015, data-model.md §4.2; spec FR-023). */
class PointReadoutTest {
    @Test
    fun aPointOnABeatSaysItsBarAndItsBeat() {
        assertEquals("1.1", PointReadout.place(Beats(0.0), TimeSignature.FourFour))
        assertEquals("9.1", PointReadout.place(Beats(32.0), TimeSignature.FourFour))
        assertEquals("9.4", PointReadout.place(Beats(35.0), TimeSignature.FourFour))
        assertEquals("2.1", PointReadout.place(Beats(3.0), TimeSignature.ThreeFour), "the bar's shape counts the bars")
    }

    @Test
    fun aPointOffTheBeatAddsItsSixteenth() {
        assertEquals("9.1.3", PointReadout.place(Beats(32.5), TimeSignature.FourFour))
        assertEquals("9.2.2", PointReadout.place(Beats(33.25), TimeSignature.FourFour))
        assertEquals("9.1.4", PointReadout.place(Beats(32.99), TimeSignature.FourFour), "the last sixteenth holds what is left of the beat")
        assertEquals("9.1.1", PointReadout.place(Beats(32.1), TimeSignature.FourFour), "off the beat and still in its first sixteenth")
    }

    @Test
    fun aPlaceALastBitShortOfABeatIsOnIt() {
        assertEquals("9.1", PointReadout.place(Beats(31.9999999999), TimeSignature.FourFour))
    }

    @Test
    fun theValueIsInTheSettingsOwnUnit() {
        assertEquals(PointReadout("−6.0dB", "9.1"), PointReadout.of(Beats(32.0), -6f, VolumeScale, TimeSignature.FourFour))
        assertEquals(PointReadout("L 35", "1.3.3"), PointReadout.of(Beats(2.5), -35f, PanScale, TimeSignature.FourFour))
    }

    @Test
    fun theReadoutSaysTheValueAndThenThePlace() {
        assertEquals("−6.0dB · 9.1", AutomationCopy.pointReadout(PointReadout("−6.0dB", "9.1")))
        assertEquals("L 35 · 1.3.3", AutomationCopy.pointReadout(PointReadout("L 35", "1.3.3")))
    }
}
