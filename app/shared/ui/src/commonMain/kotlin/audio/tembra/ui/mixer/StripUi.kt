package audio.tembra.ui.mixer

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Project
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.audibleTracks
import audio.tembra.core.project.isDrum
import audio.tembra.ui.automation.AutomationUiMapper
import audio.tembra.ui.automation.AutomationViewState
import audio.tembra.ui.automation.ControlAutomationUi
import kotlin.math.roundToInt
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList

/** One mixer strip as the sheet renders it (feature 012, data-model.md §4): the track's fields, its 1-based [number] and which level its meter reads. */
@Immutable
data class StripUi(
    val id: TrackId,
    /** The track's position in the project, the engine's track index and the strip's tag index. */
    val index: Int,
    /** The number drawn at the top: [index] + 1, never skipped (spec FR-002). */
    val number: Int,
    val name: String,
    val colorIndex: Int,
    val gainDb: GainDb,
    val pan: Pan,
    val muted: Boolean,
    val soloed: Boolean,
    /** From the solo/mute truth table: the strip draws dimmed when false. */
    val audible: Boolean,
    val meterSource: MeterSource = MeterSource.Playback,
    /** Feature 013 (spec FR-057): how many effects the track's rack holds, which the strip's menu reads in its "Effects" entry. */
    val effectCount: Int = 0,
    /** Feature 014 (spec FR-011): a drum track's strip offers the drum track's menu. */
    val drum: Boolean = false,
    // Feature 015 (data-model.md §4.2; spec FR-008, FR-039): what the fader and the pan knob need for their mark and their menu.
    val volume: ControlAutomationUi = ControlAutomationUi(AutomationTarget.TrackVolume(id)),
    val panAutomation: ControlAutomationUi = ControlAutomationUi(AutomationTarget.TrackPan(id)),
) {
    companion object {
        /**
         * One strip per track of [project] in order; the strip of [armedTrack] reads the input (spec FR-014). A fader
         * and a pan knob whose setting follows a curve show the curve's value at the session's [position] (feature
         * 015, spec FR-039); [automation] is the store's view state, which says what is armed, and [pass] the working
         * curves of the settings the pass that is being recorded has written (`SessionState.passCurves`).
         */
        fun forProject(
            project: Project,
            armedTrack: TrackId?,
            automation: AutomationViewState = AutomationViewState(),
            position: Beats = Beats.Zero,
            pass: Map<AutomationTarget, AutomationCurve> = emptyMap(),
        ): ImmutableList<StripUi> {
            val audible = project.audibleTracks
            return project.tracks.mapIndexed { index, track ->
                val volume = AutomationTarget.TrackVolume(track.id)
                val pan = AutomationTarget.TrackPan(track.id)
                StripUi(
                    id = track.id,
                    index = index,
                    number = index + 1,
                    name = track.name,
                    colorIndex = track.colorIndex,
                    gainDb = AutomationUiMapper.shown(project, volume, position, pass)?.let(GainDb::clamped) ?: track.gainDb,
                    pan = AutomationUiMapper.shown(project, pan, position, pass)?.let { Pan(it.roundToInt()) } ?: track.pan,
                    muted = track.muted,
                    soloed = track.soloed,
                    audible = track.id in audible,
                    meterSource = if (track.id == armedTrack) MeterSource.Input else MeterSource.Playback,
                    effectCount = track.effects.chain.size,
                    drum = track.isDrum,
                    volume = AutomationUiMapper.control(project, automation, volume, pass),
                    panAutomation = AutomationUiMapper.control(project, automation, pan, pass),
                )
            }.toPersistentList()
        }
    }
}
