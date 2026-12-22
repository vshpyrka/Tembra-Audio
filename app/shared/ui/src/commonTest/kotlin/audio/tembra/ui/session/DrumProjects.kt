package audio.tembra.ui.session

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.Drums
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.PatternClip
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.Track
import audio.tembra.core.project.TrackId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/** Small projects for the session's drum tests (feature 014), written out so a test reads what it opens. */
internal object DrumProjects {
    val audioTrack = TrackId("audio")
    val drumTrack = TrackId("drums")
    val pattern = ClipId("pattern-1")

    /** One audio track without clips: a project that has no drums. */
    fun plain(id: String = "plain"): Project =
        Project.new(ProjectId(id), "Plain").copy(tracks = persistentListOf(Track.new(audioTrack, "Track 1", 0)))

    /** A one-bar pattern with a Normal kick on the first step. */
    fun kickOnOne(): Pattern = Pattern.empty().with(StepAddress(DrumSound.Kick, 0, 0), HitLevel.Normal)

    fun patternClip(id: ClipId = DrumProjects.pattern, start: Double = 0.0, length: Double = 16.0, offsetBars: Int = 0, pattern: Pattern = kickOnOne()): PatternClip =
        PatternClip(id = id, startBeats = Beats(start), lengthBeats = Beats(length), offsetBars = offsetBars, name = "Pattern 1", pattern = pattern)

    fun drumTrack(id: TrackId = drumTrack, drums: Drums = Drums(patternClips = persistentListOf(patternClip()))): Track =
        Track(id = id, name = "Drums", label = InstrumentLabel.Drums, colorIndex = 1, drums = drums)

    /** [plain] with a drum track below the audio track: one pattern clip of four bars from the start, a kick on one. */
    fun withDrums(id: String = "beat", vararg clips: PatternClip = arrayOf(patternClip())): Project =
        plain(id).copy(name = "Beat", tracks = persistentListOf(Track.new(audioTrack, "Track 1", 0), drumTrack(drums = Drums(patternClips = clips.toList().toPersistentList()))))
}
