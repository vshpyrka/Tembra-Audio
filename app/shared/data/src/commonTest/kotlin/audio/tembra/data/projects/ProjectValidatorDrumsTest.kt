package audio.tembra.data.projects

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.SoundSetting
import audio.tembra.core.drums.SoundSettings
import audio.tembra.core.drums.Swing
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.Project
import audio.tembra.core.project.Track
import audio.tembra.core.project.TrackId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals

/** The document rules of a drum track (feature 014; data-model §1.8): each named reason, and nothing for a valid one. */
class ProjectValidatorDrumsTest {

    private val assetId = AudioAssetId("c".repeat(64))
    private val assets = mapOf(assetId to DataFixtures.stereoAsset())
    private val drums = TrackId("drums-1")

    private fun project(vararg tracks: Track): Project = DataFixtures.project(tracks = tracks.toList(), assets = assets)

    private fun failuresOf(vararg tracks: Track): List<ValidationFailure> = ProjectValidator.validate(project(*tracks))

    @Test
    fun aValidDrumProjectHasNoFailures() {
        assertEquals(emptyList(), ProjectValidator.validate(DrumProjectFixture.build()))
        assertEquals(emptyList(), failuresOf(DataFixtures.drumTrack(1)))
    }

    @Test
    fun aDrumTrackThatHoldsAudioClips() {
        val track = DataFixtures.drumTrack(1, DataFixtures.patternClip(1)).copy(clips = persistentListOf(DataFixtures.clip(1, assetId)))
        assertEquals(listOf(ValidationFailure.DrumTrackHasAudioClips(drums)), failuresOf(track))
    }

    @Test
    fun soundSettingsThatAreNotEight() {
        val seven = SoundSettings(SoundSettings.Default.list.removingAt(7))
        val nine = SoundSettings(SoundSettings.Default.list.adding(SoundSetting()))
        assertEquals(listOf(ValidationFailure.SoundSettingsIncomplete(drums, 7)), failuresOf(DataFixtures.drumTrack(1, sounds = seven)))
        assertEquals(listOf(ValidationFailure.SoundSettingsIncomplete(drums, 9)), failuresOf(DataFixtures.drumTrack(1, sounds = nine)))
    }

    @Test
    fun aSwingOutsideItsRange() {
        assertEquals(listOf(ValidationFailure.SwingOutOfRange(drums, 101)), failuresOf(DataFixtures.drumTrack(1, swing = Swing(101))))
        assertEquals(listOf(ValidationFailure.SwingOutOfRange(drums, -1)), failuresOf(DataFixtures.drumTrack(1, swing = Swing(-1))))
        assertEquals(emptyList(), failuresOf(DataFixtures.drumTrack(1, swing = Swing(100))))
    }

    @Test
    fun aSoundLevelAboveSixDecibelsOrNotANumber() {
        val loud = SoundSettings.Default.with(DrumSound.Snare, SoundSetting(gainDb = 6.5f))
        val nan = SoundSettings.Default.with(DrumSound.Crash, SoundSetting(gainDb = Float.NaN))
        val edge = SoundSettings.Default.with(DrumSound.Kick, SoundSetting(gainDb = 6f)).with(DrumSound.Clap, SoundSetting(gainDb = Float.NEGATIVE_INFINITY))
        assertEquals(listOf(ValidationFailure.SoundGainOutOfRange(drums, DrumSound.Snare, 6.5f)), failuresOf(DataFixtures.drumTrack(1, sounds = loud)))
        assertEquals(listOf(ValidationFailure.SoundGainOutOfRange(drums, DrumSound.Crash, Float.NaN)), failuresOf(DataFixtures.drumTrack(1, sounds = nan)))
        assertEquals(emptyList(), failuresOf(DataFixtures.drumTrack(1, sounds = edge)))
    }

    @Test
    fun aPatternThatIsNotOneTwoOrFourBarsLong() {
        val track = DataFixtures.drumTrack(1, DataFixtures.patternClip(1, pattern = Pattern(bars = 3)), DataFixtures.patternClip(2, start = 16.0, pattern = Pattern(bars = 4)))
        assertEquals(listOf(ValidationFailure.PatternBarsInvalid(ClipId("pattern-1"), 3)), failuresOf(track))
    }

    @Test
    fun aPatternClipWithANegativeStartNoLengthOrAnOffsetOutsideItsPattern() {
        val two = Pattern.empty(bars = 2)
        val track = DataFixtures.drumTrack(
            1,
            DataFixtures.patternClip(1, start = -4.0),
            DataFixtures.patternClip(2, start = 16.0, length = 0.0),
            DataFixtures.patternClip(3, start = 32.0, length = -4.0),
            DataFixtures.patternClip(4, start = 48.0, offsetBars = 2, pattern = two),
            DataFixtures.patternClip(5, start = 64.0, offsetBars = -1, pattern = two),
            DataFixtures.patternClip(6, start = 80.0, length = Double.NaN),
            DataFixtures.patternClip(7, start = 96.0, offsetBars = 1, pattern = two),
        )
        assertEquals((1..6).map { ValidationFailure.PatternClipOutOfRange(ClipId("pattern-$it")) }, failuresOf(track))
    }

    @Test
    fun moreThanTheEnginesPatternClips() {
        val clips = (1..257).map { DataFixtures.patternClip(it, start = (it - 1) * 4.0, length = 4.0) }
        val full = clips.take(256)
        assertEquals(emptyList(), failuresOf(DataFixtures.drumTrack(1, *full.toTypedArray())))
        // Counted across the drum tracks of the project, not per track.
        val first = DataFixtures.drumTrack(1, *clips.take(200).toTypedArray())
        val second = DataFixtures.drumTrack(2).let { track -> track.copy(drums = track.drums?.copy(patternClips = clips.drop(200).toPersistentList())) }
        assertEquals(listOf(ValidationFailure.TooManyPatternClips(257)), failuresOf(first, second))
    }

    @Test
    fun aPatternClipIdThatRepeatsAnotherId() {
        val audio = DataFixtures.track(1, DataFixtures.clip(1, assetId))
        val sameAsAClip = DataFixtures.drumTrack(1, DataFixtures.patternClip(1).copy(id = ClipId("clip-1")))
        assertEquals(listOf(ValidationFailure.DuplicateId("clip-1")), failuresOf(audio, sameAsAClip))
        val sameAsATrack = DataFixtures.drumTrack(1, DataFixtures.patternClip(1).copy(id = ClipId("track-1")))
        assertEquals(listOf(ValidationFailure.DuplicateId("track-1")), failuresOf(audio, sameAsATrack))
        val twice = DataFixtures.drumTrack(1, DataFixtures.patternClip(1), DataFixtures.patternClip(1, start = 16.0))
        val elsewhere = DataFixtures.drumTrack(2, DataFixtures.patternClip(1, start = 32.0))
        assertEquals(listOf(ValidationFailure.DuplicateId("pattern-1"), ValidationFailure.DuplicateId("pattern-1")), failuresOf(twice, elsewhere))
    }

    @Test
    fun drumFailuresHaveMessages() {
        // What a project the library cannot open says of itself (DecodeResult.failureReason).
        val clip = ClipId("pattern-1")
        assertEquals("Drum track drums-1 holds audio clips", ValidationFailure.DrumTrackHasAudioClips(drums).message)
        assertEquals("Drum track drums-1 has settings for 7 sounds, not 8", ValidationFailure.SoundSettingsIncomplete(drums, 7).message)
        assertEquals("Drum track drums-1 has a swing of 120, outside 0..100", ValidationFailure.SwingOutOfRange(drums, 120).message)
        assertEquals(
            "The kick of drum track drums-1 has a level of 7.5 dB, above 6.0 or not a number",
            ValidationFailure.SoundGainOutOfRange(drums, DrumSound.Kick, 7.5f).message,
        )
        assertEquals("The pattern of clip pattern-1 is 3 bars long, not one of 1, 2, 4", ValidationFailure.PatternBarsInvalid(clip, 3).message)
        assertEquals("Pattern clip pattern-1 has a start, a length or an offset out of range", ValidationFailure.PatternClipOutOfRange(clip).message)
        assertEquals("257 pattern clips is more than the 256 the engine holds", ValidationFailure.TooManyPatternClips(257).message)
    }
}
