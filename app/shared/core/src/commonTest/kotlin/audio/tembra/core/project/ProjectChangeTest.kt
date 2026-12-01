package audio.tembra.core.project

import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.ProjectFixtures.clip
import audio.tembra.core.project.ProjectFixtures.clipId
import audio.tembra.core.project.ProjectFixtures.project
import audio.tembra.core.project.ProjectFixtures.track
import audio.tembra.core.project.ProjectFixtures.trackId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * What an undone or redone step was, named from the two documents (feature 013, spec FR-015;
 * contracts/effects-session.md "What an undone step was"): the first difference in a fixed order, a rack first.
 */
class ProjectChangeTest {

    private val first = RackTarget.Track(trackId(1))
    private val second = RackTarget.Track(trackId(2))

    private fun id(n: Int): EffectId = EffectId("effect-$n")

    private fun Project.with(vararg edits: ProjectEdit): Project = edits.fold(this) { current, edit -> assertIs<EditResult.Applied>(ProjectEditor.apply(current, edit)).project }

    /** Two tracks, the first with a clip and with a distortion, a compressor and an equaliser; a delay on the master. */
    private val project: Project = project(track(1, clip(1, 0.0)), track(2)).with(
        AddEffect(first, EffectType.Distortion, id(1)),
        AddEffect(first, EffectType.Compressor, id(2)),
        AddEffect(first, EffectType.ParametricEq, id(3)),
        AddEffect(RackTarget.Master, EffectType.Delay, id(4)),
    )

    private fun changeOf(vararg edits: ProjectEdit): ProjectChange? = ProjectChange.between(project, project.with(*edits))

    @Test
    fun equalDocumentsHaveNoChange() {
        assertNull(ProjectChange.between(project, project))
        assertNull(ProjectChange.between(project, project.copy()))
        assertNull(ProjectChange.between(ProjectFixtures.empty, ProjectFixtures.empty))
    }

    // --- Racks -------------------------------------------------------------------------------------------------------

    @Test
    fun anAddedEffectIsNamedWithItsRackAndType() {
        assertEquals(ProjectChange.EffectAdded(first, EffectType.Reverb), changeOf(AddEffect(first, EffectType.Reverb, id(5))))
        assertEquals(ProjectChange.EffectAdded(second, EffectType.Delay), changeOf(AddEffect(second, EffectType.Delay, id(5))))
        assertEquals(ProjectChange.EffectAdded(RackTarget.Master, EffectType.Compressor), changeOf(AddEffect(RackTarget.Master, EffectType.Compressor, id(5))))
    }

    @Test
    fun aRemovedEffectIsNamedWithItsRackAndType() {
        assertEquals(ProjectChange.EffectRemoved(first, EffectType.Compressor), changeOf(RemoveEffect(first, id(2))))
        assertEquals(ProjectChange.EffectRemoved(RackTarget.Master, EffectType.Delay), changeOf(RemoveEffect(RackTarget.Master, id(4))))
        // Undoing an add reads as the removal it is: the documents are compared in the order given.
        val added = project.with(AddEffect(second, EffectType.Reverb, id(5)))
        assertEquals(ProjectChange.EffectRemoved(second, EffectType.Reverb), ProjectChange.between(added, project))
    }

    @Test
    fun aMovedEffectIsNamedByTheOneThatNowComesEarlier() {
        // Moving the compressor up and moving the distortion down give the same two documents.
        assertEquals(ProjectChange.EffectMoved(first, EffectType.Compressor), changeOf(MoveEffect(first, id(2), MoveDirection.Up)))
        assertEquals(ProjectChange.EffectMoved(first, EffectType.Compressor), changeOf(MoveEffect(first, id(1), MoveDirection.Down)))
        assertEquals(ProjectChange.EffectMoved(first, EffectType.ParametricEq), changeOf(MoveEffect(first, id(3), MoveDirection.Up)))
    }

    @Test
    fun aSwitchedEffectAndASwitchedRackAreNamedWithTheirNewState() {
        assertEquals(ProjectChange.EffectSwitched(first, EffectType.Compressor, on = false), changeOf(SetEffectOn(first, id(2), false)))
        val off = project.with(SetEffectOn(first, id(2), false))
        assertEquals(ProjectChange.EffectSwitched(first, EffectType.Compressor, on = true), ProjectChange.between(off, project))
        assertEquals(ProjectChange.RackSwitched(first, on = false), changeOf(SetRackOn(first, false)))
        assertEquals(ProjectChange.RackSwitched(RackTarget.Master, on = false), changeOf(SetRackOn(RackTarget.Master, false)))
        assertEquals(ProjectChange.RackSwitched(second, on = true), ProjectChange.between(project.with(SetRackOn(second, false)), project))
    }

    @Test
    fun aChangedSettingIsNamedByItsWireKey() {
        assertEquals(ProjectChange.EffectSettingChanged(first, EffectType.Distortion, "drive"), changeOf(AdjustEffect(first, id(1), DistortionSettings(drive = 0.6f))))
        assertEquals(ProjectChange.EffectSettingChanged(first, EffectType.Distortion, "character"), changeOf(SetEffectSettings(first, id(1), DistortionSettings(character = DistortionCharacter.Tape))))
        assertEquals(ProjectChange.EffectSettingChanged(first, EffectType.Compressor, "makeup"), changeOf(AdjustEffect(first, id(2), CompressorSettings(makeupDb = 3f))))
        assertEquals(ProjectChange.EffectSettingChanged(RackTarget.Master, EffectType.Delay, "sync"), changeOf(SetEffectSettings(RackTarget.Master, id(4), DelaySettings(sync = false))))
        assertEquals(ProjectChange.EffectSettingChanged(RackTarget.Master, EffectType.Delay, "note"), changeOf(SetEffectSettings(RackTarget.Master, id(4), DelaySettings(note = NoteValue.DottedEighth))))
        assertEquals(ProjectChange.EffectSettingChanged(RackTarget.Master, EffectType.Delay, "timeMs"), changeOf(AdjustEffect(RackTarget.Master, id(4), DelaySettings(timeMs = 110f))))
        assertEquals(ProjectChange.EffectSettingChanged(RackTarget.Master, EffectType.Delay, "pingPong"), changeOf(SetEffectSettings(RackTarget.Master, id(4), DelaySettings(pingPong = true))))
    }

    @Test
    fun anEqualisersChangedSettingIsItsBandsKey() {
        val gain = EqSettings().withBand(2) { it.copy(gainDb = 4f) }
        assertEquals(ProjectChange.EffectSettingChanged(first, EffectType.ParametricEq, "gain"), changeOf(AdjustEffect(first, id(3), gain)))
        val type = EqSettings().withBand(0) { it.copy(type = EqBandType.LowCut) }
        assertEquals(ProjectChange.EffectSettingChanged(first, EffectType.ParametricEq, "type"), changeOf(SetEffectSettings(first, id(3), type)))
        val slope = EqSettings().withBand(3) { it.copy(slope = EqSlope.Db24) }
        assertEquals(ProjectChange.EffectSettingChanged(first, EffectType.ParametricEq, "slope"), changeOf(SetEffectSettings(first, id(3), slope)))
        val off = EqSettings().withBand(1) { it.copy(on = false) }
        assertEquals(ProjectChange.EffectSettingChanged(first, EffectType.ParametricEq, "on"), changeOf(SetEffectSettings(first, id(3), off)))
    }

    @Test
    fun ofSeveralChangedSettingsTheFirstInTheParameterOrderIsNamed() {
        // A preset changes many at once: the one named is the first in the ABI's order.
        assertEquals(ProjectChange.EffectSettingChanged(first, EffectType.Compressor, "ratio"), changeOf(SetEffectSettings(first, id(2), CompressorSettings(ratio = 2f, kneeDb = 12f, makeupDb = 2f))))
        assertEquals(ProjectChange.EffectSettingChanged(first, EffectType.Distortion, "character"), changeOf(SetEffectSettings(first, id(1), DistortionSettings(character = DistortionCharacter.Clip, drive = 0.75f, outputDb = -3f))))
        // An equaliser node sets frequency and gain together: frequency comes first; an earlier band comes before a later one.
        val node = EqSettings().withBand(2) { it.copy(frequencyHz = 3200f, gainDb = 4f) }
        assertEquals(ProjectChange.EffectSettingChanged(first, EffectType.ParametricEq, "frequency"), changeOf(AdjustEffect(first, id(3), node)))
        val bands = EqSettings().withBand(3) { it.copy(frequencyHz = 12_000f) }.withBand(1) { it.copy(width = 0.7f) }
        assertEquals(ProjectChange.EffectSettingChanged(first, EffectType.ParametricEq, "width"), changeOf(SetEffectSettings(first, id(3), bands)))
        // The delay's free time comes before its note value, as in the ABI.
        assertEquals(ProjectChange.EffectSettingChanged(RackTarget.Master, EffectType.Delay, "timeMs"), changeOf(SetEffectSettings(RackTarget.Master, id(4), DelaySettings(note = NoteValue.Eighth, timeMs = 500f))))
    }

    @Test
    fun theRacksAreLookedAtTrackByTrackThenTheMaster() {
        val both = project.with(SetRackOn(RackTarget.Master, false), AdjustEffect(first, id(2), CompressorSettings(ratio = 6f)))
        assertEquals(ProjectChange.EffectSettingChanged(first, EffectType.Compressor, "ratio"), ProjectChange.between(project, both))
        val tracks = project.with(AddEffect(second, EffectType.Reverb, id(5)), SetEffectOn(first, id(1), false))
        assertEquals(ProjectChange.EffectSwitched(first, EffectType.Distortion, on = false), ProjectChange.between(project, tracks))
    }

    @Test
    fun withinARackTheOrderIsAddedRemovedMovedSwitchedRackSwitchedSetting() {
        val changes = listOf<Pair<ProjectEdit, ProjectChange>>(
            AdjustEffect(first, id(1), DistortionSettings(drive = 0.9f)) to ProjectChange.EffectSettingChanged(first, EffectType.Distortion, "drive"),
            SetRackOn(first, false) to ProjectChange.RackSwitched(first, on = false),
            SetEffectOn(first, id(3), false) to ProjectChange.EffectSwitched(first, EffectType.ParametricEq, on = false),
            MoveEffect(first, id(3), MoveDirection.Up) to ProjectChange.EffectMoved(first, EffectType.ParametricEq),
            RemoveEffect(first, id(2)) to ProjectChange.EffectRemoved(first, EffectType.Compressor),
            AddEffect(first, EffectType.Reverb, id(5)) to ProjectChange.EffectAdded(first, EffectType.Reverb),
        )
        // Each edit, applied on top of the ones before it in this list, becomes the change that is named.
        var current = project
        for ((edit, change) in changes) {
            current = current.with(edit)
            assertEquals(change, ProjectChange.between(project, current), "$edit")
        }
    }

    @Test
    fun anEffectOfAnUnknownTypeIsNamedWithoutAType() {
        val limiter = Effect(id(9), settings = UnknownEffectSettings("limiter", JsonObject(mapOf("type" to JsonPrimitive("limiter")))))
        val withLimiter = project.copy(masterEffects = EffectRack(chain = persistentListOf(project.masterEffects.chain[0], limiter)))
        assertEquals(ProjectChange.EffectAdded(RackTarget.Master, null), ProjectChange.between(project, withLimiter))
        assertEquals(ProjectChange.EffectRemoved(RackTarget.Master, null), ProjectChange.between(withLimiter, withLimiter.with(RemoveEffect(RackTarget.Master, id(9)))))
        assertEquals(ProjectChange.EffectMoved(RackTarget.Master, null), ProjectChange.between(withLimiter, withLimiter.with(MoveEffect(RackTarget.Master, id(9), MoveDirection.Up))))
    }

    // --- Clips, tracks and the project's own fields ------------------------------------------------------------------

    @Test
    fun clipEditsAreClipsChanged() {
        assertEquals(ProjectChange.ClipsChanged, changeOf(MoveClip(clipId(1), trackId(1), Beats(8.0))))
        assertEquals(ProjectChange.ClipsChanged, changeOf(MoveClip(clipId(1), trackId(2), Beats(0.0))))
        assertEquals(ProjectChange.ClipsChanged, changeOf(SplitClip(clipId(1), Beats(16.0), ClipId("left"), ClipId("right"))))
        assertEquals(ProjectChange.ClipsChanged, changeOf(DeleteClip(clipId(1))))
        val imported = ImportToTrack(trackId(2), listOf(clip(7, 0.0, ProjectFixtures.monoAssetId, length = 441_000)))
        assertEquals(ProjectChange.ClipsChanged, changeOf(imported))
    }

    @Test
    fun aChangedTrackListIsTracksChanged() {
        assertEquals(ProjectChange.TracksChanged, changeOf(AddTrack(TrackId("track-3"))))
        assertEquals(ProjectChange.TracksChanged, changeOf(MoveTrack(trackId(1), MoveDirection.Down)))
        // Deleting a track takes its clips and its rack with it: the step is the track's.
        assertEquals(ProjectChange.TracksChanged, changeOf(DeleteTrack(trackId(1))))
        assertEquals(ProjectChange.TracksChanged, changeOf(DeleteTrack(trackId(2))))
    }

    @Test
    fun aTracksOwnFieldIsNamed() {
        assertEquals(ProjectChange.TrackChanged(trackId(2), TrackField.Name), changeOf(RenameTrack(trackId(2), "Bass")))
        assertEquals(ProjectChange.TrackChanged(trackId(1), TrackField.Label), changeOf(SetLabel(trackId(1), InstrumentLabel.Drums)))
        assertEquals(ProjectChange.TrackChanged(trackId(1), TrackField.Gain), changeOf(SetGain(trackId(1), GainDb(-6f))))
        assertEquals(ProjectChange.TrackChanged(trackId(2), TrackField.Muted), changeOf(SetMuted(trackId(2), true)))
        assertEquals(ProjectChange.TrackChanged(trackId(2), TrackField.Soloed), changeOf(SetSoloed(trackId(2), true)))
        assertEquals(ProjectChange.TrackChanged(trackId(1), TrackField.Pan), changeOf(SetPan(trackId(1), Pan(-35))))
        val recoloured = project.copy(tracks = project.tracks.replacingAt(1, project.tracks[1].copy(colorIndex = 5)))
        assertEquals(ProjectChange.TrackChanged(trackId(2), TrackField.Color), ProjectChange.between(project, recoloured))
    }

    @Test
    fun theProjectsOwnFieldsAreNamed() {
        assertEquals(ProjectChange.ProjectFieldChanged(ProjectField.Tempo), changeOf(SetTempo(Tempo(96))))
        assertEquals(ProjectChange.ProjectFieldChanged(ProjectField.TimeSignature), changeOf(SetTimeSignature(TimeSignature.SixEight)))
        assertEquals(ProjectChange.ProjectFieldChanged(ProjectField.MasterVolume), changeOf(SetMasterVolume(Percent(50))))
        assertEquals(ProjectChange.ProjectFieldChanged(ProjectField.Name), changeOf(RenameProject("Another song")))
        assertEquals(ProjectChange.ProjectFieldChanged(ProjectField.Description), changeOf(SetDescription("A sketch")))
        assertEquals(ProjectChange.ProjectFieldChanged(ProjectField.Key), changeOf(SetKey(MusicalKey.entries.first())))
        assertEquals(ProjectChange.ProjectFieldChanged(ProjectField.CountIn), changeOf(SetCountIn(CountIn.TWO_BARS)))
        assertEquals(ProjectChange.ProjectFieldChanged(ProjectField.Metronome), ProjectChange.between(project, project.copy(metronomeOn = true)))
    }

    @Test
    fun theFixedOrderIsRacksClipsTracksTempoSignatureMasterVolumeThenTheRest() {
        // Each step adds one more difference, earlier in the order than everything before it.
        val steps = listOf<Pair<ProjectEdit, ProjectChange>>(
            SetCountIn(CountIn.TWO_BARS) to ProjectChange.ProjectFieldChanged(ProjectField.CountIn),
            SetKey(MusicalKey.entries.first()) to ProjectChange.ProjectFieldChanged(ProjectField.Key),
            SetDescription("A sketch") to ProjectChange.ProjectFieldChanged(ProjectField.Description),
            RenameProject("Another song") to ProjectChange.ProjectFieldChanged(ProjectField.Name),
            SetMasterVolume(Percent(50)) to ProjectChange.ProjectFieldChanged(ProjectField.MasterVolume),
            SetTimeSignature(TimeSignature.ThreeFour) to ProjectChange.ProjectFieldChanged(ProjectField.TimeSignature),
            SetTempo(Tempo(96)) to ProjectChange.ProjectFieldChanged(ProjectField.Tempo),
            SetPan(trackId(2), Pan(20)) to ProjectChange.TrackChanged(trackId(2), TrackField.Pan),
            SetMuted(trackId(1), true) to ProjectChange.TrackChanged(trackId(1), TrackField.Muted),
            AddTrack(TrackId("track-3")) to ProjectChange.TracksChanged,
            DeleteClip(clipId(1)) to ProjectChange.ClipsChanged,
            SetRackOn(RackTarget.Master, false) to ProjectChange.RackSwitched(RackTarget.Master, on = false),
            SetEffectOn(first, id(1), false) to ProjectChange.EffectSwitched(first, EffectType.Distortion, on = false),
        )
        var current = project
        for ((edit, change) in steps) {
            current = current.with(edit)
            assertEquals(change, ProjectChange.between(project, current), "$edit")
        }
    }

    @Test
    fun aReplacedEffectOrALoneChangeOfTheAudioListStillHasAName() {
        // Unreachable through the editor, named all the same so that no two different documents read as equal.
        val reverb = project.copy(masterEffects = EffectRack(chain = persistentListOf(Effect(id(4), settings = ReverbSettings()))))
        assertEquals(ProjectChange.EffectRemoved(RackTarget.Master, EffectType.Delay), ProjectChange.between(project, reverb))
        val fewerAssets = project.copy(assets = project.assets.removing(ProjectFixtures.monoAssetId))
        assertEquals(ProjectChange.ClipsChanged, ProjectChange.between(project, fewerAssets))
    }
}
