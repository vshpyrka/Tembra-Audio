package audio.tembra.ui.timeline

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.PatternClip
import audio.tembra.core.drums.PatternMiniature
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.drums.StepGrid
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.TrackId
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/** Drum tracks and pattern clips for the Timeline's UI tests (feature 014), in four-four. */
internal object PatternClipFixtures {
    val grid = StepGrid.of(TimeSignature.FourFour)
    val drumTrackId = TrackId("d1")

    /** A one-bar pattern holding [hits], each a sound, a step and a level. */
    fun pattern(vararg hits: Triple<DrumSound, Int, HitLevel>): Pattern =
        hits.fold(Pattern.empty()) { pattern, (sound, step, level) -> pattern.with(StepAddress(sound, 0, step), level) }

    /** A pattern clip as the lane draws it; "Pattern 1" on the first beat for two bars unless told otherwise. */
    fun clip(
        id: String = "p1",
        name: String = "Pattern 1",
        startBeats: Double = 0.0,
        lengthBeats: Double = 8.0,
        pattern: Pattern = pattern(Triple(DrumSound.Kick, 0, HitLevel.Normal)),
    ): PatternClipUi {
        val source = PatternClip(id = ClipId(id), startBeats = Beats(startBeats), lengthBeats = Beats(lengthBeats), offsetBars = 0, name = name, pattern = pattern)
        return PatternClipUi(
            id = source.id,
            name = name,
            startBeats = source.startBeats,
            lengthBeats = source.lengthBeats,
            miniature = PatternMiniature.of(source, grid),
            startBar = floor(startBeats / grid.barBeats).toInt() + 1,
            bars = ceil(lengthBeats / grid.barBeats).toInt(),
        )
    }

    /** "Drums", a drum track in the palette's colour [colorIndex] holding [clips]. */
    fun drumTrack(vararg clips: PatternClipUi, id: TrackId = drumTrackId, name: String = "Drums", colorIndex: Int = 0): TrackUi = TrackUi(
        id = id, name = name, label = InstrumentLabel.Drums, colorIndex = colorIndex, gainDb = GainDb.Unity,
        muted = false, soloed = false, audible = true, clips = persistentListOf(), drum = true, patternClips = clips.toList().toPersistentList(),
    )
}
