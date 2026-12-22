package audio.tembra.core.drums

import audio.tembra.core.drums.DrumFixtures.backbeat
import audio.tembra.core.drums.DrumFixtures.hit
import audio.tembra.core.drums.DrumFixtures.patternClip
import audio.tembra.core.metronome.TimeSignature
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** What Timeline draws of a pattern clip (data-model §4.3; spec FR-017): a stable input, equal for equal patterns. */
class PatternMiniatureTest {

    private val fourFour = StepGrid.of(TimeSignature.FourFour)
    private val sixEight = StepGrid.of(TimeSignature.SixEight)

    @Test
    fun equalPatternsGiveEqualMiniatures() {
        val a = PatternMiniature.of(patternClip(1, start = 0.0, length = 16.0, pattern = backbeat(2)), fourFour)
        val b = PatternMiniature.of(patternClip(2, start = 32.0, length = 8.0, pattern = backbeat(2)), fourFour)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        val edited = PatternMiniature.of(patternClip(1, start = 0.0, length = 16.0, pattern = backbeat(2).with(hit(DrumSound.Clap, 1, 2), HitLevel.Soft)), fourFour)
        assertNotEquals(a, edited)
        assertNotEquals(a, PatternMiniature.of(patternClip(1, start = 0.0, length = 16.0, offsetBars = 1, pattern = backbeat(2)), fourFour))
        assertNotEquals(a, PatternMiniature.of(patternClip(1, start = 0.0, length = 16.0, pattern = backbeat(2)), sixEight))
        assertEquals("PatternMiniature(bars=2, stepsPerBar=16, periodBeats=8.0, offsetBeats=0.0)", a.toString())
    }

    @Test
    fun thePackedLevels() {
        val pattern = Pattern.empty(2)
            .with(hit(DrumSound.Kick, 0, 0), HitLevel.Accent)
            .with(hit(DrumSound.Snare, 0, 0), HitLevel.Soft)
            .with(hit(DrumSound.Crash, 1, 15), HitLevel.Normal)
        val miniature = PatternMiniature.of(patternClip(1, start = 0.0, length = 8.0, pattern = pattern), fourFour)
        assertEquals(2, miniature.bars)
        assertEquals(16, miniature.stepsPerBar)
        assertEquals(HitLevel.Accent.code, miniature.levelCode(DrumSound.Kick, bar = 0, step = 0))
        assertEquals(HitLevel.Soft.code, miniature.levelCode(DrumSound.Snare, bar = 0, step = 0))
        assertEquals(HitLevel.Normal.code, miniature.levelCode(DrumSound.Crash, bar = 1, step = 15))
        assertEquals(0, miniature.levelCode(DrumSound.Kick, bar = 1, step = 0))
        assertEquals(0, miniature.levelCode(DrumSound.Kick, bar = 0, step = 1))
        // A step outside what the miniature holds reads as empty.
        assertEquals(0, miniature.levelCode(DrumSound.Kick, bar = 5, step = 0))
        assertEquals(0, miniature.levelCode(DrumSound.Kick, bar = 0, step = 24))
    }

    @Test
    fun thePeriodAndTheOffsetInBeatsOfTheGrid() {
        val clip = patternClip(1, start = 0.0, length = 24.0, offsetBars = 1, pattern = Pattern.empty(4))
        val quarter = PatternMiniature.of(clip, fourFour)
        assertEquals(16.0, quarter.periodBeats)
        assertEquals(4.0, quarter.offsetBeats)
        assertEquals(0.25, quarter.beatsPerStep)
        val eighth = PatternMiniature.of(clip, sixEight)
        assertEquals(24.0, eighth.periodBeats)
        assertEquals(6.0, eighth.offsetBeats)
        assertEquals(12, eighth.stepsPerBar)
        assertEquals(0.5, eighth.beatsPerStep)
    }
}
