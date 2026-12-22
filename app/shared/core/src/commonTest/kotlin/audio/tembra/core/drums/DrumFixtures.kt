package audio.tembra.core.drums

import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.Track
import audio.tembra.core.project.TrackId
import kotlinx.collections.immutable.toPersistentList

/** Deterministic builders for drum tracks and pattern clips, beside `ProjectFixtures`' audio ones. */
internal object DrumFixtures {
    fun patternId(n: Int): ClipId = ClipId("pattern-$n")

    fun drumTrackId(n: Int): TrackId = TrackId("drums-$n")

    fun hit(sound: DrumSound, bar: Int, step: Int): StepAddress = StepAddress(sound, bar, step)

    /** A kick on every beat of a 4/4 bar and a snare on two and four, in every bar. */
    fun backbeat(bars: Int = 1): Pattern {
        var pattern = Pattern.empty(bars)
        for (bar in 0 until bars) {
            for (step in listOf(0, 4, 8, 12)) pattern = pattern.with(hit(DrumSound.Kick, bar, step), HitLevel.Normal)
            for (step in listOf(4, 12)) pattern = pattern.with(hit(DrumSound.Snare, bar, step), HitLevel.Accent)
        }
        return pattern
    }

    fun patternClip(n: Int, start: Double, length: Double, offsetBars: Int = 0, name: String = "Pattern $n", pattern: Pattern = Pattern.empty()): PatternClip =
        PatternClip(id = patternId(n), startBeats = Beats(start), lengthBeats = Beats(length), offsetBars = offsetBars, name = name, pattern = pattern)

    fun drumTrack(
        n: Int,
        vararg clips: PatternClip,
        name: String = if (n == 1) "Drums" else "Drums $n",
        colorIndex: Int = (n - 1) % Track.PALETTE_SIZE,
        kit: KitRef = KitRef.Default,
        swing: Swing = Swing.None,
        sounds: SoundSettings = SoundSettings.Default,
    ): Track = Track(
        id = drumTrackId(n),
        name = name,
        label = InstrumentLabel.Drums,
        colorIndex = colorIndex,
        drums = Drums(kit = kit, swing = swing, sounds = sounds, patternClips = clips.toList().toPersistentList()),
    )
}
