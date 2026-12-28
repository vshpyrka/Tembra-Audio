package audio.tembra.ui.projects

import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.scale
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectSetting
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.Beats
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.Track
import audio.tembra.core.project.lengthBeats
import audio.tembra.data.projects.ImportResult
import kotlinx.collections.immutable.toPersistentList

/**
 * The load project of feature 015 (spec SC-007; contracts/perf-instrumentation.md "The load project", phase
 * `automation-load`): feature 013's load project ([EffectsLoadProject], eight tracks and 26 effects) with a curve on
 * the volume, the pan and two effect settings of every track and on the master volume, 33 curves that all play. Each
 * holds [POINTS] points but the eighth track's volume curve, which holds [MANY_POINTS] for the selection drag. Its
 * fixed identity lets the journeys find its card at `projects.card.automationLoad` and a later launch find the project
 * already built. Every step goes through [ProjectEditor.apply], as an edit of the app's would.
 *
 * A curve runs from the project's start to its end and never rests: a ramp, a sudden change and a bend take turns, at
 * three levels of the control's travel ([Levels]), which a curve takes in turn with its neighbours so that the mix does
 * not swing as one. The two effect settings are ones their effect always uses ([knobOf]), so no curve is kept without
 * playing; the tracks' and the master's stored values, the clips and the racks stay feature 013's.
 */
object AutomationLoadProject {
    val ID = ProjectId("automationLoad")
    const val NAME = "Automation load project (33 curves)"

    /** The curves of one track: its volume's, its pan's and those of two effect settings. */
    private const val CURVES_PER_TRACK = 4

    /** The curves the project holds: four on every track (its volume's, its pan's, two effect settings') and the master volume's. */
    const val CURVES = EffectsLoadProject.TRACKS * CURVES_PER_TRACK + 1

    /** The points of every curve but one. */
    const val POINTS = 64

    /** The points of the eighth track's volume curve: enough to mark a hundred of them and drag them. */
    const val MANY_POINTS = 400

    /** As feature 013's: a shorter project is built again. */
    const val MIN_LENGTH_SECONDS = EffectsLoadProject.MIN_LENGTH_SECONDS

    /** Feature 013's load project from [empty] and [loops] ([EffectsLoadProject.build]) with the curves [withCurves] adds. */
    fun build(empty: Project, loops: List<ImportResult.Accepted>): Project? = EffectsLoadProject.build(empty, loops)?.let(::withCurves)

    /**
     * [load] with a curve on every setting [settingsOf] lists for its tracks and on the master volume, each from the
     * start to the end of [load]. Null when the editor refuses a step: it does for a project without length, where
     * every point of a curve would share one place, and for none that [build] makes from the demo's loops.
     */
    private fun withCurves(load: Project): Project? {
        val length = load.lengthBeats
        var project = load
        var ordinal = 0
        load.tracks.forEachIndexed { index, track ->
            for (target in settingsOf(track)) {
                val count = if (index + 1 == MANY_POINTS_TRACK && target is AutomationTarget.TrackVolume) MANY_POINTS else POINTS
                project = project.withCurve(target, count, length, ordinal++) ?: return null
            }
        }
        return project.withCurve(AutomationTarget.MasterVolume, POINTS, length, ordinal)
    }

    /**
     * The settings of [track] that carry a curve, in the order the project lists them: its volume, its pan, then one
     * knob of each effect that has one to give ([knobOf]), which on a track of feature 013's are two.
     */
    private fun settingsOf(track: Track): List<AutomationTarget> {
        val rack = RackTarget.Track(track.id)
        val strip: List<AutomationTarget> = listOf(AutomationTarget.TrackVolume(track.id), AutomationTarget.TrackPan(track.id))
        val knobs = track.effects.chain.mapNotNull { effect ->
            effect.type?.let(::knobOf)?.let { setting -> AutomationTarget.EffectKnob(rack, effect.id, SettingKey.of(setting)) }
        }
        return strip + knobs
    }

    /**
     * The knob of an effect of [type] that carries a curve: the frequency of the equaliser's second band, a bell the
     * working preset cuts with, so the band is at work while its frequency moves; and the mix of the reverb, the delay
     * or the distortion that is a track's third effect. Each is a setting its effect uses whatever its other settings
     * are, so its curve plays. The compressor gives none.
     */
    private fun knobOf(type: EffectType): EffectSetting? = when (type) {
        EffectType.ParametricEq -> EqSettings.frequency(SWEPT_BAND)
        EffectType.Reverb -> ReverbSettings.Mix
        EffectType.Delay -> DelaySettings.Mix
        EffectType.Distortion -> DistortionSettings.Mix
        EffectType.Compressor -> null
    }

    /**
     * This project with a curve of [count] points, one more than a multiple of [POINTS_PER_TURN], on the setting at
     * [target]: turn after turn a ramp over one part of the length, a sudden change, and a bend over the next part,
     * the last point at [length]. The three points of a turn stand at the three [Levels], begun at the one [ordinal]
     * gives, so every stretch moves the control. The points are put down where a tap would put them
     * ([AddAutomationPoint]) and then given their values and bends in one move ([MoveAutomationPoints]). Null when the
     * setting does not resolve or the editor refuses a step.
     */
    private fun Project.withCurve(target: AutomationTarget, count: Int, length: Beats, ordinal: Int): Project? {
        val scale = scale(target) ?: return null
        val parts = (count - 1) / POINTS_PER_TURN * PARTS_PER_TURN
        val points = List(count) { index ->
            val turn = index / POINTS_PER_TURN
            val within = index % POINTS_PER_TURN
            // The second and the third point of a turn share a place: the sudden change.
            val part = turn * PARTS_PER_TURN + (if (within == 0) 0 else 1)
            AutomationPoint(
                beats = if (part == parts) length else Beats(length.value * part / parts),
                value = scale.valueAt(Levels[(within + ordinal) % Levels.size]),
                bend = Curved.takeIf { within == POINTS_PER_TURN - 1 && index < count - 1 },
            )
        }
        var project = this
        for (point in points) project = project.with(AddAutomationPoint(target, point.beats)) ?: return null
        return project.with(MoveAutomationPoints(target, first = 0, points = points.toPersistentList()))
    }

    private fun Project.with(edit: ProjectEdit): Project? = when (val result = ProjectEditor.apply(this, edit)) {
        is EditResult.Applied -> result.project
        is EditResult.Rejected -> null
    }

    /** The track, counted from 1, whose volume curve holds [MANY_POINTS]. */
    private const val MANY_POINTS_TRACK = 8

    /** A turn is three points: the ramp's start, the ramp's end, and the value the sudden change lands on, where the bend starts. */
    private const val POINTS_PER_TURN = 3

    /** A turn takes two parts of the length: the ramp's and the bend's. */
    private const val PARTS_PER_TURN = 2

    /** The equaliser band whose frequency is swept: the second, a bell in the working preset of feature 013's project. */
    private const val SWEPT_BAND = 1

    /**
     * The control's travel at the three points of a turn: low, high and middle in a curve that begins at the first, so
     * its ramp rises, its sudden change falls to the middle and its bend falls back; its neighbours begin at the second
     * and at the third. On a fader they are about −31 dB, 0 dB and −12 dB and on the master 30 %, 70 % and 50 %: never
     * louder than feature 013's project plays.
     */
    private val Levels = floatArrayOf(0.3f, 0.7f, 0.5f)

    /** The bend of every bent stretch: steep at first, with about three quarters of its height by the middle of its length. */
    private val Curved = Bend(0.25f, 0.75f)
}
