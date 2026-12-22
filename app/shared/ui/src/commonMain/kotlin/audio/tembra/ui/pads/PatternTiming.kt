package audio.tembra.ui.pads

import androidx.compose.runtime.Immutable
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.PatternClip
import audio.tembra.core.drums.PatternClock
import audio.tembra.core.drums.PatternStep
import audio.tembra.core.drums.StepGrid
import audio.tembra.core.drums.Swing
import audio.tembra.core.metronome.Tempo
import audio.tembra.engine.TransportSnapshot

/**
 * The clock of the pattern on show for the draw phase (feature 014, contracts/pads-ui.md §6.1; spec FR-043): which
 * step sounds at an audible position, how long ago it began and which sounds have a hit on it. The step field, the
 * overview and the sound pads ask it in their draw lambdas, sixty times a second, so every answer is arithmetic on
 * plain numbers and allocates nothing. Immutable; equal for an equal clip, grid, swing and tempo.
 */
@Immutable
class PatternTiming private constructor(
    private val clip: PatternClip,
    private val grid: StepGrid,
    private val swing: Swing,
    private val secondsPerBeat: Double,
    private val words: ShortArray,
) {
    /** What the listener hears now, in beats: the telemetry's audible position through the project's tempo. */
    fun audibleBeats(snapshot: TransportSnapshot): Double = snapshot.audiblePositionSeconds / secondsPerBeat

    /** The pattern's bar and step under [audibleBeats], or [PatternStep.None] outside the clip. */
    fun stepAt(audibleBeats: Double): PatternStep = PatternClock.stepAt(audibleBeats, clip, grid, swing)

    /** How long ago the step under [audibleBeats] began, in seconds: what a pulse is drawn from. */
    fun secondsIntoStep(audibleBeats: Double): Double = PatternClock.beatsIntoStep(audibleBeats, clip, grid, swing) * secondsPerBeat

    /** The level's code of [sound] on [step] (0: no hit, no step, or a step the signature does not show). */
    fun code(sound: DrumSound, step: PatternStep): Int {
        if (step.isNone || step.step >= grid.stepsPerBar || step.bar >= Pattern.MAX_BARS) return 0
        val word = words[step.bar * StepGrid.MAX_STEPS + step.step].toInt()
        return (word ushr (Pattern.BITS_PER_SOUND * sound.ordinal)) and LEVEL_MASK
    }

    override fun equals(other: Any?): Boolean =
        other is PatternTiming && clip == other.clip && grid == other.grid && swing == other.swing && secondsPerBeat == other.secondsPerBeat

    override fun hashCode(): Int = 31 * (31 * (31 * clip.hashCode() + grid.hashCode()) + swing.hashCode()) + secondsPerBeat.hashCode()

    override fun toString(): String = "PatternTiming(clip=${clip.id.value}, grid=$grid, swing=$swing, secondsPerBeat=$secondsPerBeat)"

    companion object {
        private const val LEVEL_MASK = 0b11
        private const val SECONDS_PER_MINUTE = 60.0

        fun of(clip: PatternClip, grid: StepGrid, swing: Swing, tempo: Tempo): PatternTiming =
            PatternTiming(clip, grid, swing, SECONDS_PER_MINUTE / tempo.bpm, clip.pattern.packedSteps())
    }
}
