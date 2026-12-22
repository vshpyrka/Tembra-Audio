package audio.tembra.ui.projects

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.drums.StepGrid
import audio.tembra.core.project.AddDrumTrack
import audio.tembra.core.project.Beats
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.SetPattern
import audio.tembra.core.project.SetPatternClipLength
import audio.tembra.core.project.lengthBeats
import audio.tembra.core.project.stepGrid
import audio.tembra.data.projects.ImportResult
import kotlin.math.ceil

/**
 * The load project of feature 014 (spec SC-008; contracts/perf-instrumentation.md, phase `pads-load`;
 * contracts/document-and-session.md §6): feature 013's load project ([EffectsLoadProject], eight tracks and 26 effects)
 * with four drum tracks appended. Each drum track holds one pattern clip from the start to the end of the project's
 * audio (whole bars), playing a four-bar pattern in which every step of every sound is a hit, the levels Soft, Normal
 * and Accent taking turns: 512 hits a track. Its fixed identity lets the journeys find its card at
 * `projects.card.padsLoad` and a later launch find the project already built. Every step goes through
 * [ProjectEditor.apply], as an edit of the app's would.
 */
object PadsLoadProject {
    val ID = ProjectId("padsLoad")
    const val NAME = "Pads load project (4 drum tracks)"

    /** The drum tracks appended to feature 013's eight. */
    const val DRUM_TRACKS = 4

    /** Each drum track's pattern length. */
    const val BARS = 4

    /** As feature 013's: a shorter project is built again. */
    const val MIN_LENGTH_SECONDS = EffectsLoadProject.MIN_LENGTH_SECONDS

    /** Feature 013's load project from [empty] and [loops] ([EffectsLoadProject.build]) with the drum tracks [withDrums] adds. */
    fun build(empty: Project, loops: List<ImportResult.Accepted>): Project? = EffectsLoadProject.build(empty, loops)?.let(::withDrums)

    /**
     * [load] with [DRUM_TRACKS] drum tracks appended, each playing [full] from the start to the end of [load] in whole
     * bars (at least [BARS]). Null when the editor refuses a step, which no project this function is given makes it do.
     */
    private fun withDrums(load: Project): Project? {
        val grid = load.stepGrid
        val pattern = full(grid)
        val bars = maxOf(BARS, ceil(load.lengthBeats.value / grid.barBeats - SPAN_EPSILON).toInt())
        var project = load
        repeat(DRUM_TRACKS) {
            val add = AddDrumTrack(Beats.Zero)
            project = project.with(add) ?: return null
            project = project.with(SetPattern(add.clipId, pattern)) ?: return null
            project = project.with(SetPatternClipLength(add.clipId, Beats(bars * grid.barBeats))) ?: return null
        }
        return project
    }

    /** A [BARS]-bar pattern with a hit on every step [grid] shows, for every sound; the level turns with the place. */
    private fun full(grid: StepGrid): Pattern {
        var pattern = Pattern.empty(BARS)
        for (bar in 0 until BARS) {
            for (step in 0 until grid.stepsPerBar) {
                for (sound in DrumSound.entries) {
                    pattern = pattern.with(StepAddress(sound, bar, step), HitLevel.entries[(bar + step + sound.ordinal) % HitLevel.entries.size])
                }
            }
        }
        return pattern
    }

    private fun Project.with(edit: ProjectEdit): Project? = when (val result = ProjectEditor.apply(this, edit)) {
        is EditResult.Applied -> result.project
        is EditResult.Rejected -> null
    }

    /** A project that ends on a bar line, give or take rounding, takes that bar, not one more. */
    private const val SPAN_EPSILON = 1e-6
}
