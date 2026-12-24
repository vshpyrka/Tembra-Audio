package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.effects.RackTarget

/**
 * One open lane as its row renders it (feature 015, data-model.md §4.2): the setting it shows with its name, its scale
 * and its stored value, the curve when the setting has one, and what the store holds for it. Immutable; the value at
 * the playhead while the project plays and a stretch being written are read in the draw phase instead (`LiveValue`,
 * [WritingSource]).
 */
@Immutable
data class LaneUi(
    /** The row the lane belongs to: a track, or the master. */
    val owner: RackTarget,
    val target: AutomationTarget,
    /** The setting's name on the lane's header: "Volume", "Distortion · Tone", "Parametric EQ · Band 3 · Frequency". */
    val title: String,
    /** The row's name: "Track 1", "Master". */
    val ownerName: String,
    /** The setting's curve; null while it has none, and the lane then draws [plain] as a dashed line. */
    val curve: AutomationCurve?,
    val scale: SettingScale,
    /** The setting's stored value, in its own unit: what it rests at without a curve and while automation is off. */
    val plain: Float,
    /** The setting follows its curve. False without a curve. */
    val on: Boolean,
    /** "Record moves" is on for the setting. */
    val armed: Boolean = false,
    /** The setting's effect is not using it now (spec FR-050): the curve is kept, drawn grey and not played. */
    val unused: Boolean = false,
    /** Why the setting is not in use, as the lane says it ("Not in use: this band is a cut"); null while it is in use. */
    val unusedReason: String? = null,
    /** The list the setting button opens (spec FR-012). */
    val settings: LaneListUi = LaneListUi.Empty,
    /** The selected points, when they are this lane's. */
    val selection: PointSelection? = null,
    /** The point the keys are on, when it is this lane's. */
    val cursor: Int? = null,
    /** The setting's value at the session's position, in its own unit: the curve's while it is followed, else [plain]. */
    val value: Float = plain,
    /** A take or a count-in runs: nothing is added, moved or removed (spec FR-018 of feature 010). */
    val locked: Boolean = false,
    /**
     * The pass that is being recorded has written the setting: [curve] is the pass's working curve, which is not the
     * document's until the pass ends (contracts/document-and-session.md §6 rule 3), so no point of it is added,
     * selected or moved meanwhile. "Record moves" stays at hand.
     */
    val written: Boolean = false,
    /** The row's colour, which the curve and its tint take; the master has none of its own. */
    val colorIndex: Int = 0,
) {
    /** How many points the curve has; 0 without one. */
    val pointCount: Int get() = curve?.points?.size ?: 0

    /** The curve is drawn as one that plays: in the row's colour and with its tint. */
    val playing: Boolean get() = curve != null && on && !unused
}
