package audio.tembra.data.projects

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.KitRef
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.SoundSetting
import audio.tembra.core.drums.SoundSettings
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.drums.Swing
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf

/**
 * The project of the golden `specs/014-drum-sequencer/fixtures/drum-project.json` (contracts/document-and-session.md
 * §1.4): an audio track beside two drum tracks in 3/4, with everything the format of feature 014 can hold. Hits lie on
 * steps 8, 12, 14, 16 and 19, so each of the six signatures hides some of them; one clip begins in its pattern's second
 * bar and one in its fourth; a row has an empty bar before a full one; one kit is a name this version does not know;
 * the second track has a swing, a soloed, a quieter, a muted and a silent sound.
 */
internal object DrumProjectFixture {

    /** A row of hits in one bar: `"n.....a"` gives a Normal hit on step 0 and an Accent on step 6. */
    private fun Pattern.row(sound: DrumSound, bar: Int, steps: String): Pattern =
        steps.foldIndexed(this) { step, pattern, symbol -> HitLevel.fromSymbol(symbol)?.let { pattern.with(StepAddress(sound, bar, step), it) } ?: pattern }

    private val waltz: Pattern = Pattern.empty()
        .row(DrumSound.Kick, 0, "n.....n.s")
        .row(DrumSound.Snare, 0, "....n.......n...a")
        .row(DrumSound.ClosedHat, 0, "s.s.s.s.s.s.s.s")

    private val twoBars: Pattern = Pattern.empty(bars = 2)
        .row(DrumSound.Kick, 0, "n")
        .row(DrumSound.Kick, 1, "a..................s")
        .row(DrumSound.Clap, 1, "......n")
        .row(DrumSound.Crash, 0, "a")

    private val fourBars: Pattern = Pattern.empty(bars = 4)
        .row(DrumSound.LowTom, 0, "n..n")
        .row(DrumSound.LowTom, 2, "......a")
        .row(DrumSound.HighTom, 3, "s.n.a.......s")
        .row(DrumSound.OpenHat, 1, "..n")

    private val sounds: SoundSettings = SoundSettings.Default
        .with(DrumSound.Kick, SoundSetting(soloed = true))
        .with(DrumSound.Snare, SoundSetting(gainDb = -6f))
        .with(DrumSound.ClosedHat, SoundSetting(gainDb = 1.5f, muted = true))
        .with(DrumSound.Crash, SoundSetting(gainDb = Float.NEGATIVE_INFINITY))

    fun build(): Project {
        val assetId = AudioAssetId("c".repeat(64))
        return Project(
            id = ProjectId("5d0c8f1e-7a3b-4c2d-9e6f-1a2b3c4d5e6f"),
            name = "Drum project",
            tempo = Tempo(96),
            timeSignature = TimeSignature.ThreeFour,
            assets = persistentMapOf(assetId to DataFixtures.stereoAsset()),
            tracks = persistentListOf(
                DataFixtures.track(1, DataFixtures.clip(1, assetId, start = 3.0, tempo = Tempo(96)), name = "Bass"),
                DataFixtures.drumTrack(
                    1,
                    DataFixtures.patternClip(1, start = 0.0, length = 12.0, pattern = waltz),
                    DataFixtures.patternClip(2, start = 12.0, length = 6.0, offsetBars = 1, pattern = twoBars),
                    colorIndex = 1,
                ),
                DataFixtures.drumTrack(
                    2,
                    DataFixtures.patternClip(3, start = 3.0, length = 9.0, offsetBars = 3, name = "Fill", pattern = fourBars),
                    colorIndex = 2,
                    kit = KitRef("tape"),
                    swing = Swing(33),
                    sounds = sounds,
                ),
            ),
        )
    }
}
