package audio.tembra.ui.pads

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.drums.StepGrid
import audio.tembra.core.drums.Swing
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.engine.TransportSnapshot
import audio.tembra.ui.session.DrumProjects
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.transport.RecordButtonState
import audio.tembra.ui.transport.TransportUiState
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/**
 * What the Pads UI tests render (feature 014): states written out, so a test reads what it shows. The tempo is 120, two
 * beats a second, so a sixteenth step lasts an eighth of a second ([STEP_SECONDS]) and a scripted position in seconds
 * names its step without arithmetic on a tempo.
 */
internal object PadsFixtures {
    val grid: StepGrid = StepGrid.of(TimeSignature.FourFour)
    val tempo: Tempo = Tempo(120)
    const val STEP_SECONDS = 0.125

    /** The bar's state as Pads shows it: a project is open and Record is not part of the bar. */
    val transport = TransportUiState(lengthSeconds = 8.0, hasProject = true, record = RecordButtonState.Hidden)

    /** A pattern of [bars] bars with [level] hits of [sound] on [steps] of its first bar. */
    fun pattern(vararg steps: Int, sound: DrumSound = DrumSound.Kick, level: HitLevel = HitLevel.Normal, bars: Int = 1): Pattern =
        steps.fold(Pattern.empty(bars)) { pattern, step -> pattern.with(StepAddress(sound, 0, step), level) }

    /** The eight sounds, [muted] ones muted and so not audible. */
    fun sounds(muted: Set<DrumSound> = emptySet()): ImmutableList<SoundUi> =
        DrumSound.entries.map { SoundUi(it, gainDb = 0f, muted = it in muted, soloed = false, audible = it !in muted) }.toImmutableList()

    /**
     * The timing of [pattern] as a clip from [startBeats] of [clipBars] bars, in the signature of [grid]: one that
     * sounds each of the pattern's bars once unless [clipBars] says how often it repeats them.
     */
    fun timing(pattern: Pattern, startBeats: Double = 0.0, grid: StepGrid = this.grid, clipBars: Int = pattern.bars, swing: Swing = Swing.None): PatternTiming =
        PatternTiming.of(DrumProjects.patternClip(start = startBeats, length = clipBars * grid.barBeats, pattern = pattern), grid, swing, tempo)

    /** The sequencer over [pattern], a clip from the project's start, in the signature of [grid]. */
    fun sequencer(
        pattern: Pattern = Pattern.empty(),
        grid: StepGrid = this.grid,
        selected: DrumSound = DrumSound.Kick,
        bar: Int = 0,
        playing: Boolean = false,
        editable: Boolean = true,
        trackName: String? = null,
        muted: Set<DrumSound> = emptySet(),
        canUndo: Boolean = false,
        canRedo: Boolean = false,
    ): PadsUiState.Sequencer = PadsUiState.Sequencer(
        clip = DrumProjects.pattern,
        track = DrumProjects.drumTrack,
        patternName = "Pattern 1",
        trackName = trackName,
        trackTint = 1,
        placement = PlacementUi(firstBar = 1, lastBar = pattern.bars, canShorten = false, canLengthen = true),
        kit = KitUi(PadsCopy.kitStudio, known = true, kit = DrumKit.Studio),
        swing = 0,
        bars = pattern.bars,
        barOnShow = bar,
        grid = grid,
        tempo = tempo,
        timing = timing(pattern, grid = grid),
        sounds = sounds(muted),
        selectedSound = selected,
        steps = BarSteps.of(pattern, bar, grid),
        editable = editable,
        canUndo = canUndo,
        canRedo = canRedo,
        playing = playing,
        transport = transport,
    )

    /** A playing transport whose audible position, in seconds, is what [seconds] returns when a frame reads it. */
    fun playingAt(seconds: () -> Double): ScriptedTransportTelemetry = ScriptedTransportTelemetry {
        val now = seconds()
        TransportSnapshot().apply {
            playing = true
            audiblePositionSeconds = now
            positionBeats = now * tempo.bpm / 60.0
            sampleRate = 48000
        }
    }
}
