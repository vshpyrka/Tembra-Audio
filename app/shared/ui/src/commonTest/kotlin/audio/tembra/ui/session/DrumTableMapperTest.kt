package audio.tembra.ui.session

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.Drums
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.KitRef
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.SoundSetting
import audio.tembra.core.drums.SoundSettings
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.drums.Swing
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.Project
import audio.tembra.core.project.Track
import audio.tembra.core.project.TrackId
import audio.tembra.engine.DrumsAudio
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * A project as the engine's drum table (feature 014, T020; contracts/document-and-session.md §4.1, data-model §2):
 * the grid's numbers, each drum track at its arrangement index with a token, its kit's index, its swing, its sounds'
 * linear gains and the mask of those heard, and each pattern clip with its offset in beats and its steps packed two
 * bits a sound.
 */
class DrumTableMapperTest {

    private val mapper = DrumTableMapper()

    private fun project(vararg tracks: Track, signature: TimeSignature = TimeSignature.FourFour): Project =
        DrumProjects.plain().copy(tracks = tracks.toList().toPersistentList(), timeSignature = signature)

    private fun audio(id: String) = Track.new(TrackId(id), id, 0)

    private fun drums(id: String, drums: Drums = Drums()) = DrumProjects.drumTrack(TrackId(id), drums)

    @Test
    fun aProjectWithoutADrumTrackHasNoTable() {
        assertNull(mapper.map(DrumProjects.plain(), version = 1))
    }

    @Test
    fun theGridIsTheSignaturesAndTheVersionIsTheOneGiven() {
        val fourFour = assertNotNull(mapper.map(project(drums("d")), version = 7))
        assertEquals(7, fourFour.version)
        assertEquals(16, fourFour.stepsPerBar)
        assertEquals(0.25, fourFour.beatsPerStep)
        val sixEight = assertNotNull(mapper.map(project(drums("d"), signature = TimeSignature.SixEight), version = 8))
        assertEquals(12, sixEight.stepsPerBar)
        assertEquals(0.5, sixEight.beatsPerStep)
        val fiveFour = assertNotNull(mapper.map(project(drums("d"), signature = TimeSignature.FiveFour), version = 9))
        assertEquals(20, fiveFour.stepsPerBar)
        assertEquals(0.25, fiveFour.beatsPerStep)
    }

    @Test
    fun aDrumTrackIsAtItsArrangementIndexWithItsKitSwingGainsAndMask() {
        val sounds = SoundSettings.Default
            .with(DrumSound.Snare, SoundSetting(gainDb = -6f))
            .with(DrumSound.Clap, SoundSetting(gainDb = Float.NEGATIVE_INFINITY))
            .with(DrumSound.Crash, SoundSetting(gainDb = 6f, muted = true))
        val table = assertNotNull(
            mapper.map(
                project(audio("a"), drums("d1", Drums(kit = KitRef.of(DrumKit.Electro), swing = Swing(33), sounds = sounds)), audio("b"), drums("d2")),
                version = 1,
            ),
        )
        assertEquals(listOf(1, 3), table.tracks.map { it.index })
        val first = table.tracks[0]
        assertEquals(DrumKit.Electro.ordinal, first.kit)
        assertEquals(33, first.swing)
        assertEquals(1f, first.gains[DrumSound.Kick.ordinal])
        assertEquals(0.501f, first.gains[DrumSound.Snare.ordinal], absoluteTolerance = 0.001f)
        assertEquals(0f, first.gains[DrumSound.Clap.ordinal])
        assertEquals(1.995f, first.gains[DrumSound.Crash.ordinal], absoluteTolerance = 0.001f)
        assertEquals(0xFF and (1 shl DrumSound.Crash.ordinal).inv(), first.audibleMask, "the muted crash is the one sound not heard")
        assertEquals(0xFF, table.tracks[1].audibleMask)
        assertEquals(DrumKit.Studio.ordinal, table.tracks[1].kit)
    }

    @Test
    fun aSoloedSoundSilencesTheOthersOfItsTrackAndAnUnknownKitPlaysAsTheFirst() {
        val sounds = SoundSettings.Default.with(DrumSound.OpenHat, SoundSetting(soloed = true)).with(DrumSound.Kick, SoundSetting(soloed = true, muted = true))
        val table = assertNotNull(mapper.map(project(drums("d", Drums(kit = KitRef("tape"), swing = Swing(250), sounds = sounds))), version = 1))
        assertEquals(1 shl DrumSound.OpenHat.ordinal, table.tracks[0].audibleMask)
        assertEquals(0, table.tracks[0].kit)
        assertEquals(100, table.tracks[0].swing, "a swing outside the range is held inside it")
    }

    @Test
    fun aTokenIsStableForATrackWithinATransportAndNewAfterAReset() {
        val before = assertNotNull(mapper.map(project(drums("d1"), drums("d2")), version = 1))
        val moved = assertNotNull(mapper.map(project(audio("a"), drums("d2"), drums("d1"), drums("d3")), version = 2))
        val tokens = before.tracks.associate { it.index to it.token }
        assertNotEquals(tokens[0], tokens[1])
        assertEquals(listOf(1, 2, 3), moved.tracks.map { it.index })
        assertEquals(tokens[1], moved.tracks[0].token, "d2 keeps its token at another index")
        assertEquals(tokens[0], moved.tracks[1].token)
        assertEquals(3, moved.tracks.map { it.token }.toSet().size)
        mapper.reset()
        val reopened = assertNotNull(mapper.map(project(drums("d1")), version = 3))
        assertNotEquals(tokens[0], reopened.tracks[0].token, "a new transport's voices are none of the last one's")
    }

    @Test
    fun aClipCarriesItsTrackItsPlaceItsOffsetInBeatsAndItsPackedSteps() {
        val pattern = Pattern.empty(bars = 2)
            .with(StepAddress(DrumSound.Kick, 0, 0), HitLevel.Normal)
            .with(StepAddress(DrumSound.Snare, 0, 0), HitLevel.Accent)
            .with(StepAddress(DrumSound.Crash, 1, 15), HitLevel.Soft)
        val clips = persistentListOf(
            DrumProjects.patternClip(ClipId("c1"), start = 0.0, length = 9.0, pattern = DrumProjects.kickOnOne()),
            DrumProjects.patternClip(ClipId("c2"), start = 12.0, length = 6.0, offsetBars = 1, pattern = pattern),
        )
        val table = assertNotNull(mapper.map(project(audio("a"), drums("d", Drums(patternClips = clips)), signature = TimeSignature.ThreeFour), version = 1))
        assertEquals(2, table.clips.size)
        val second = table.clips[1]
        assertEquals(1, second.track)
        assertEquals(12.0, second.startBeats)
        assertEquals(6.0, second.lengthBeats)
        assertEquals(3.0, second.offsetBeats, "one bar of 3/4")
        assertEquals(2, second.bars)
        assertEquals(DrumsAudio.STEP_WORDS, second.steps.size)
        assertEquals(2 or (3 shl 2), second.steps[0].toInt(), "bar 0, step 0: a normal kick and an accented snare")
        assertEquals(1 shl 14, second.steps[20 + 15].toInt(), "bar 1, step 15: a soft crash")
        assertEquals(2, second.steps.count { it.toInt() != 0 })
        assertEquals(0.0, table.clips[0].offsetBeats)
        assertEquals(2, table.clips[0].steps[0].toInt())
    }

    @Test
    fun aClipsStepsAreTheSameInstanceWhileItsPatternIs() {
        val clip = DrumProjects.patternClip()
        val first = assertNotNull(mapper.map(project(drums("d", Drums(patternClips = persistentListOf(clip)))), version = 1))
        val moved = clip.copy(startBeats = clip.startBeats + clip.lengthBeats)
        val second = assertNotNull(mapper.map(project(audio("a"), drums("d", Drums(swing = Swing(50), patternClips = persistentListOf(moved)))), version = 2))
        assertSame(first.clips[0].steps, second.clips[0].steps, "the pattern is the same instance: packed once")
        val edited = moved.copy(pattern = moved.pattern.with(StepAddress(DrumSound.Clap, 0, 4), HitLevel.Normal))
        val third = assertNotNull(mapper.map(project(drums("d", Drums(patternClips = persistentListOf(edited)))), version = 3))
        assertNotSame(second.clips[0].steps, third.clips[0].steps)
        assertEquals((2 shl 4), third.clips[0].steps[4].toInt())
        assertContentEquals(first.clips[0].steps, DrumProjects.kickOnOne().packedSteps(), "a table already sent is never written into")
    }
}
