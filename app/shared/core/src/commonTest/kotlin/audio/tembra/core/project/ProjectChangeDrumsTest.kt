package audio.tembra.core.project

import audio.tembra.core.drums.DrumFixtures.backbeat
import audio.tembra.core.drums.DrumFixtures.drumTrack
import audio.tembra.core.drums.DrumFixtures.drumTrackId
import audio.tembra.core.drums.DrumFixtures.patternClip
import audio.tembra.core.drums.DrumFixtures.patternId
import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSetting
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.KitRef
import audio.tembra.core.drums.Swing
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.ProjectFixtures.clip
import audio.tembra.core.project.ProjectFixtures.project
import audio.tembra.core.project.ProjectFixtures.track
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** What an undone or redone drum step was (feature 014; data-model §1.10; contracts/document-and-session.md §3). */
class ProjectChangeDrumsTest {

    private fun Project.with(vararg edits: ProjectEdit): Project = edits.fold(this) { current, edit -> assertIs<EditResult.Applied>(ProjectEditor.apply(current, edit)).project }

    /** An audio track, Drums with patterns 1 (bars 1–2) and 2 (bars 5–8), Drums 2 with pattern 3 (bars 3–4). */
    private val project: Project = project(
        track(1, clip(1, 0.0)),
        drumTrack(1, patternClip(1, start = 0.0, length = 8.0, pattern = backbeat(2)), patternClip(2, start = 16.0, length = 16.0)),
        drumTrack(2, patternClip(3, start = 8.0, length = 8.0)),
    )

    private fun changeOf(vararg edits: ProjectEdit): ProjectChange? = ProjectChange.between(project, project.with(*edits))

    private fun undoOf(vararg edits: ProjectEdit): ProjectChange? = ProjectChange.between(project.with(*edits), project)

    @Test
    fun hitsAndBarsAreAPatternChange() {
        assertEquals(ProjectChange.PatternChanged(patternId(2)), changeOf(SetHit(patternId(2), DrumSound.Kick, 0, 0, HitLevel.Normal)))
        assertEquals(ProjectChange.PatternChanged(patternId(1)), changeOf(PaintHit(patternId(1), DrumSound.Kick, 1, 0, null)))
        assertEquals(ProjectChange.PatternChanged(patternId(1)), changeOf(SetPatternLength(patternId(1), 4)))
        assertEquals(ProjectChange.PatternChanged(patternId(1)), changeOf(SetPatternLength(patternId(1), 1)))
        assertEquals(ProjectChange.PatternChanged(patternId(3)), changeOf(SetPattern(patternId(3), backbeat(1))))
        assertEquals(ProjectChange.PatternChanged(patternId(2)), undoOf(SetHit(patternId(2), DrumSound.Kick, 0, 0, HitLevel.Normal)))
        // Two patterns in one step: the first in the tracks' and the clips' order.
        assertEquals(ProjectChange.PatternChanged(patternId(2)), changeOf(SetHit(patternId(3), DrumSound.Kick, 0, 0, HitLevel.Normal), SetHit(patternId(2), DrumSound.Kick, 0, 0, HitLevel.Normal)))
    }

    @Test
    fun theKitTheSwingAndASoundsSettingAreADrumSettingChange() {
        val drums = drumTrackId(1)
        assertEquals(ProjectChange.DrumSettingChanged(drums, DrumSetting.Kit), changeOf(SetKit(drums, KitRef.of(DrumKit.LoFi))))
        assertEquals(ProjectChange.DrumSettingChanged(drums, DrumSetting.Swing), changeOf(SetSwing(drums, Swing(30))))
        assertEquals(ProjectChange.DrumSettingChanged(drums, DrumSetting.SoundLevel(DrumSound.Snare)), changeOf(SetSoundGain(drums, DrumSound.Snare, -3f)))
        assertEquals(ProjectChange.DrumSettingChanged(drums, DrumSetting.SoundMute(DrumSound.Crash)), changeOf(SetSoundMuted(drums, DrumSound.Crash, true)))
        assertEquals(ProjectChange.DrumSettingChanged(drumTrackId(2), DrumSetting.SoundSolo(DrumSound.Kick)), changeOf(SetSoundSoloed(drumTrackId(2), DrumSound.Kick, true)))
        assertEquals(ProjectChange.DrumSettingChanged(drums, DrumSetting.Swing), undoOf(SetSwing(drums, Swing(30))))
    }

    @Test
    fun aPatternClipAddedMovedResizedSplitDuplicatedOrDeletedIsAClipChange() {
        assertEquals(ProjectChange.ClipsChanged, changeOf(AddPatternClip(drumTrackId(1), Beats(8.0), ClipId("new"))))
        assertEquals(ProjectChange.ClipsChanged, changeOf(MoveClip(patternId(1), drumTrackId(1), Beats(4.0))))
        assertEquals(ProjectChange.ClipsChanged, changeOf(MoveClip(patternId(1), drumTrackId(2), Beats(16.0))))
        assertEquals(ProjectChange.ClipsChanged, changeOf(SetPatternClipLength(patternId(1), Beats(12.0))))
        assertEquals(ProjectChange.ClipsChanged, changeOf(SplitClip(patternId(2), Beats(24.0), ClipId("l"), ClipId("r"))))
        assertEquals(ProjectChange.ClipsChanged, changeOf(DuplicatePatternClip(patternId(1), ClipId("copy"))))
        assertEquals(ProjectChange.ClipsChanged, changeOf(DeleteClip(patternId(3))))
        assertEquals(ProjectChange.ClipsChanged, undoOf(DeleteClip(patternId(3))))
    }

    @Test
    fun aDrumTrackAddedOrRemovedIsATrackChangeAndARackStillComesFirst() {
        assertEquals(ProjectChange.TracksChanged, changeOf(AddDrumTrack(Beats.Zero, TrackId("d"), ClipId("p"))))
        assertEquals(ProjectChange.TracksChanged, changeOf(DeleteTrack(drumTrackId(2))))
        assertEquals(ProjectChange.TracksChanged, undoOf(DeleteTrack(drumTrackId(2))))
        val rack = RackTarget.Track(drumTrackId(1))
        assertEquals(ProjectChange.EffectAdded(rack, EffectType.Reverb), changeOf(SetSwing(drumTrackId(1), Swing(30)), AddEffect(rack, EffectType.Reverb)))
        // A clip change is named before a pattern change, a pattern change before a setting.
        assertEquals(ProjectChange.ClipsChanged, changeOf(SetHit(patternId(1), DrumSound.Clap, 0, 0, HitLevel.Soft), DeleteClip(patternId(3))))
        assertEquals(ProjectChange.PatternChanged(patternId(1)), changeOf(SetSwing(drumTrackId(1), Swing(30)), SetHit(patternId(1), DrumSound.Clap, 0, 0, HitLevel.Soft)))
        assertEquals(ProjectChange.TrackChanged(drumTrackId(1), TrackField.Gain), changeOf(SetGain(drumTrackId(1), GainDb(-3f))))
    }
}
