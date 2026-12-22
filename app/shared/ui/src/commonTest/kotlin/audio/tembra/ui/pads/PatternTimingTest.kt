package audio.tembra.ui.pads

import audio.tembra.core.drums.PatternClip
import audio.tembra.core.drums.StepGrid
import audio.tembra.core.drums.Swing
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.session.DrumProjects
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The clock of the pattern on show (feature 014, contracts/pads-ui.md §6.1): equal for an equal clip, grid, swing and
 * tempo, so a state that rebuilds it from the same inputs does not make the draw lambdas that read it new.
 */
class PatternTimingTest {

    private val fourFour = StepGrid.of(TimeSignature.FourFour)

    private fun timing(
        clip: PatternClip = DrumProjects.patternClip(),
        grid: StepGrid = fourFour,
        swing: Swing = Swing.None,
        tempo: Tempo = Tempo(120),
    ) = PatternTiming.of(clip, grid, swing, tempo)

    @Test
    fun equalInputsGiveEqualTimingsThatHashAlike() {
        assertEquals(timing(), timing())
        assertEquals(timing().hashCode(), timing().hashCode())
        assertNotEquals(timing(), timing(clip = DrumProjects.patternClip(start = 16.0)), "another clip")
        assertNotEquals(timing(), timing(grid = StepGrid.of(TimeSignature.ThreeFour)), "another signature")
        assertNotEquals(timing(), timing(swing = Swing(50)), "another swing")
        assertNotEquals(timing(), timing(tempo = Tempo(90)), "another tempo")
    }

    @Test
    fun itsTextNamesTheClipAndTheTempo() {
        val text = timing().toString()
        assertTrue(text.startsWith("PatternTiming(clip=pattern-1, "), text)
        assertTrue(text.endsWith("secondsPerBeat=0.5)"), text)
    }
}
