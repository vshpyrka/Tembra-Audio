package audio.tembra.ui.effects

import audio.tembra.core.drums.DrumSetting
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddDrumTrack
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.ProjectChange
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.ProjectField
import audio.tembra.core.project.TrackField
import audio.tembra.core.project.TrackId
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.DemoProjectIds
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * The effects' words that are built rather than constant (feature 013, contracts/effects-ui.md "Copy"; spec FR-012,
 * FR-015, FR-038, FR-056, FR-066; T124): an effect's and a rack's name, and what an undone or redone step is called.
 */
class EffectsCopyTest {

    private val demo = DemoProject.build(DemoProjectIds.fixed())
    private val drumsTrack = demo.tracks[0].id
    private val drums = RackTarget.Track(drumsTrack)

    /** The demo with its first track named as a new track is. */
    private val untitled = demo.copy(tracks = demo.tracks.mapIndexed { index, track -> if (index == 0) track.copy(name = "Track 1") else track }.toPersistentList())

    @Test
    fun anEffectIsNamedByItsTypeAndAnUnknownOneIsUnavailable() {
        assertEquals(listOf("Distortion", "Parametric EQ", "Compressor", "Reverb", "Delay"), EffectType.entries.map { EffectsCopy.name(it) })
        assertEquals("Unavailable effect", EffectsCopy.name(null))
    }

    @Test
    fun aRackIsNamedAfterItsTrackOrTheMaster() {
        assertEquals("Drums", EffectsCopy.name(drums, demo))
        assertEquals("Track 1", EffectsCopy.name(drums, untitled))
        assertEquals("Master", EffectsCopy.name(RackTarget.Master, demo))
        assertEquals("Master", EffectsCopy.name(RackTarget.Master, null))
        assertEquals("Track", EffectsCopy.name(RackTarget.Track(TrackId("gone")), demo), "a track the project no longer holds")
        assertEquals("Track", EffectsCopy.name(drums, null))
    }

    @Test
    fun anEffectsSettingIsNamedWithItsRack() {
        val drive = ProjectChange.EffectSettingChanged(drums, EffectType.Distortion, "drive")
        assertEquals("Drive, Track 1", EffectsCopy.step(drive, untitled))
        assertEquals("Drive, Drums", EffectsCopy.step(drive, demo))
        assertEquals("Drive, Master", EffectsCopy.step(ProjectChange.EffectSettingChanged(RackTarget.Master, EffectType.Distortion, "drive"), demo))
    }

    @Test
    fun everySettingOfEveryEffectHasItsWord() {
        fun words(type: EffectType) = type.parameters.map { key -> EffectsCopy.step(ProjectChange.EffectSettingChanged(RackTarget.Master, type, key), demo).removeSuffix(", Master") }

        assertEquals(listOf("Character", "Drive", "Tone", "Mix", "Output"), words(EffectType.Distortion))
        assertEquals(listOf("Band", "Band type", "Frequency", "Gain", "Width", "Slope"), words(EffectType.ParametricEq))
        assertEquals(listOf("Threshold", "Ratio", "Attack", "Release", "Knee", "Make-up"), words(EffectType.Compressor))
        assertEquals(listOf("Decay", "Pre-delay", "Damping", "Mix"), words(EffectType.Reverb))
        assertEquals(listOf("Sync", "Time", "Time", "Feedback", "Damping", "Ping-pong", "Mix"), words(EffectType.Delay))
        // What `ProjectChange.between` names when an equaliser's band count differs, and a key no version of the copy knows.
        assertEquals("Bands, Master", EffectsCopy.step(ProjectChange.EffectSettingChanged(RackTarget.Master, EffectType.ParametricEq, "bands"), demo))
        assertEquals("Reverb, Master", EffectsCopy.step(ProjectChange.EffectSettingChanged(RackTarget.Master, EffectType.Reverb, "shimmer"), demo))
    }

    @Test
    fun anEffectAddedRemovedMovedOrSwitchedIsNamedByTheEffectAndItsRack() {
        assertEquals("Reverb, Drums", EffectsCopy.step(ProjectChange.EffectAdded(drums, EffectType.Reverb), demo))
        assertEquals("Reverb, Drums", EffectsCopy.step(ProjectChange.EffectRemoved(drums, EffectType.Reverb), demo))
        assertEquals("Delay, Master", EffectsCopy.step(ProjectChange.EffectMoved(RackTarget.Master, EffectType.Delay), demo))
        assertEquals("Compressor, Drums", EffectsCopy.step(ProjectChange.EffectSwitched(drums, EffectType.Compressor, on = false), demo))
        assertEquals("Unavailable effect, Drums", EffectsCopy.step(ProjectChange.EffectRemoved(drums, null), demo))
    }

    @Test
    fun aRacksSwitchReadsAllEffects() {
        assertEquals("All effects, Drums", EffectsCopy.step(ProjectChange.RackSwitched(drums, on = false), demo))
        assertEquals("All effects, Master", EffectsCopy.step(ProjectChange.RackSwitched(RackTarget.Master, on = true), demo))
    }

    @Test
    fun aClipATrackOrAProjectStepIsNamedPlainly() {
        assertEquals("Clips", EffectsCopy.step(ProjectChange.ClipsChanged, demo))
        assertEquals("Tracks", EffectsCopy.step(ProjectChange.TracksChanged, demo))
        assertEquals(
            listOf("Name, Drums", "Instrument, Drums", "Colour, Drums", "Gain, Drums", "Mute, Drums", "Solo, Drums", "Pan, Drums"),
            TrackField.entries.map { EffectsCopy.step(ProjectChange.TrackChanged(drumsTrack, it), demo) },
        )
        assertEquals(
            listOf("Tempo", "Time signature", "Master volume", "Project name", "Description", "Key", "Count-in", "Metronome"),
            ProjectField.entries.map { EffectsCopy.step(ProjectChange.ProjectFieldChanged(it), demo) },
        )
    }

    /** Spec FR-066: what a card's controls say besides their values, kept with the rest of the copy (contracts/effects-ui.md "Copy"). */
    @Test
    fun aControlIsNamedByItsRackItsEffectAndWhatItSets() {
        assertEquals("Track 1, Parametric EQ, band 3", EffectsCopy.control("Track 1", "Parametric EQ", EffectsCopy.bandName(3)))
        assertEquals("Track 1, Parametric EQ, band 3, Gain", EffectsCopy.control("Track 1", "Parametric EQ", EffectsCopy.bandName(3), "Gain"))
        assertEquals("Master, Reverb, Decay", EffectsCopy.control("Master", "Reverb", null, "Decay"))
        assertEquals("Reverb, Decay", EffectsCopy.control("", "Reverb", "Decay"), "an effect without a named owner starts with itself")
        assertEquals("Raise gain", EffectsCopy.raise("Gain"))
        assertEquals("Lower mix", EffectsCopy.lower("Mix"))
        assertEquals("Reverb menu", EffectsCopy.menuOf("Reverb"))
        assertEquals("Gain reduction", EffectsCopy.gainReduction)
        assertEquals(listOf("0 dB", "−4.5 dB", "−12 dB"), listOf(0f, -4.5f, -12f).map(EffectsCopy::reduction))
        assertEquals(listOf("L", "R"), listOf(EffectsCopy.left, EffectsCopy.right))
    }

    @Test
    fun aMessagesTextIsWhatItsSnackbarReads() {
        val drive = ProjectChange.EffectSettingChanged(drums, EffectType.Distortion, "drive")
        assertEquals("Undone: Drive, Track 1", EffectsCopy.message(RackMessage.Undone(drive), untitled))
        assertEquals("Redone: Drive, Track 1", EffectsCopy.message(RackMessage.Redone(drive), untitled))
        assertEquals("Undone: Clips", EffectsCopy.message(RackMessage.Undone(ProjectChange.ClipsChanged), demo))
        assertEquals("Distortion removed", EffectsCopy.message(RackMessage.Removed("Distortion") {}, demo))
        assertEquals(EffectsCopy.overload(hasDrums = false), EffectsCopy.message(RackMessage.Overloaded, null))
    }

    /** Feature 014 (contracts/document-and-session.md §3): a pattern's and a drum setting's steps read as the sequencer says them. */
    @Test
    fun aPatternsAndADrumSettingsStepsAreNamedAsTheSequencerNamesThem() {
        val withDrums = assertIs<EditResult.Applied>(ProjectEditor.apply(demo, AddDrumTrack(Beats.Zero, TrackId("beat"), ClipId("pattern")))).project
        val pattern = ProjectChange.PatternChanged(ClipId("pattern"))
        assertEquals("Undid a change to Pattern 1", EffectsCopy.message(RackMessage.Undone(pattern), withDrums))
        assertEquals("Redid a change to Pattern 1", EffectsCopy.message(RackMessage.Redone(pattern), withDrums))
        assertEquals("Undid a change to a pattern", EffectsCopy.message(RackMessage.Undone(pattern), demo), "a clip the project does not hold")
        fun setting(setting: DrumSetting) = ProjectChange.DrumSettingChanged(TrackId("beat"), setting)
        assertEquals("Undid: kit", EffectsCopy.message(RackMessage.Undone(setting(DrumSetting.Kit)), withDrums))
        assertEquals("Redid: swing", EffectsCopy.message(RackMessage.Redone(setting(DrumSetting.Swing)), withDrums))
        assertEquals("Undid: Snare level", EffectsCopy.message(RackMessage.Undone(setting(DrumSetting.SoundLevel(DrumSound.Snare))), withDrums))
        assertEquals("Redid: Open Hat mute", EffectsCopy.message(RackMessage.Redone(setting(DrumSetting.SoundMute(DrumSound.OpenHat))), withDrums))
        assertEquals("Undid: Crash solo", EffectsCopy.message(RackMessage.Undone(setting(DrumSetting.SoundSolo(DrumSound.Crash))), withDrums))
        // The step's own words, for a caller that builds its sentence itself.
        assertEquals("Pattern 1", EffectsCopy.step(pattern, withDrums))
        assertEquals("Kit, Drums 2", EffectsCopy.step(setting(DrumSetting.Kit), withDrums))
        assertEquals("Snare level, Drums 2", EffectsCopy.step(setting(DrumSetting.SoundLevel(DrumSound.Snare)), withDrums))
    }

    /** Feature 014 (contracts/document-and-session.md §4.4): the notice names the drums for a project that has a drum track. */
    @Test
    fun theOverloadNoticeNamesTheDrumsOfAProjectThatHasThem() {
        assertEquals("This device can't keep up with all the effects. Turn some off to stop the crackling.", EffectsCopy.overload(hasDrums = false))
        assertEquals(
            "This device can't keep up with all the drums and effects. Mute a track or turn some effects off to stop the crackling.",
            EffectsCopy.overload(hasDrums = true),
        )
        val withDrums = assertIs<EditResult.Applied>(ProjectEditor.apply(demo, AddDrumTrack(Beats.Zero, TrackId("beat"), ClipId("pattern")))).project
        assertEquals(EffectsCopy.overload(hasDrums = true), EffectsCopy.message(RackMessage.Overloaded, withDrums))
        assertEquals(EffectsCopy.overload(hasDrums = false), EffectsCopy.message(RackMessage.Overloaded, demo))
    }
}
