package audio.tembra.ui.timeline

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.Pan
import audio.tembra.core.project.TrackId
import audio.tembra.ui.automation.ControlAutomationUi
import audio.tembra.ui.automation.LaneUi
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/** One track as the header and lane render it (contracts/timeline-screen.md): the document's fields plus the derived audibility. */
@Immutable
data class TrackUi(
    val id: TrackId,
    val name: String,
    val label: InstrumentLabel?,
    val colorIndex: Int,
    val gainDb: GainDb,
    val muted: Boolean,
    val soloed: Boolean,
    /** From the solo/mute truth table (spec FR-024): drawn dimmed when false. */
    val audible: Boolean,
    val clips: ImmutableList<ClipUi>,
    // Feature 010 (contracts/timeline-recording-ui.md).
    /** The record-arm toggle is lit: the input meter shows in the header (spec FR-001, FR-005). */
    val armed: Boolean = false,
    /** Record sits in this compact header in the label chip's place (bars narrower than 432 dp while armed; research R17). */
    val recordHere: Boolean = false,
    // Feature 012 (contracts/mixer-session.md): the pan the expanded header's readout and the mixer strip show.
    val pan: Pan = Pan.Centre,
    /** Feature 013 (spec FR-057): how many effects the track's rack holds, which the menu's "Effects" entry reads. */
    val effectCount: Int = 0,
    // Feature 014 (spec FR-009, FR-017): a drum track holds pattern clips and no audio, and is never armed.
    val drum: Boolean = false,
    val patternClips: ImmutableList<PatternClipUi> = persistentListOf(),
    // Feature 015 (data-model.md §4.2). [gainDb] and [pan] are the values on show: the curve's at the playhead while the
    // setting follows one (spec FR-039), the stored ones otherwise.
    /** How many of the track's settings have a curve, which the menu's "Automation" entry and the dot on "…" read (spec FR-007). */
    val automationCount: Int = 0,
    /** The track's automation lane while it is open (spec FR-004); the row is then as tall as `RowGeometry` says. */
    val lane: LaneUi? = null,
    /** What the expanded header's gain readout needs for its mark and its own menu (spec FR-008, FR-039). */
    val volume: ControlAutomationUi = ControlAutomationUi(AutomationTarget.TrackVolume(id)),
) {
    /** "Track 2, Guitar, −2.4dB, L 35, muted, armed" (contracts/timeline-screen.md "Semantics"; FR-029 adds "armed"; feature 012 the pan when not centred). */
    val description: String
        get() = buildList {
            add(name)
            label?.let { add(it.displayName) }
            add(gainDb.readout)
            if (pan != Pan.Centre) add(pan.readout)
            if (muted) add("muted")
            if (soloed) add("solo")
            if (armed) add("armed")
        }.joinToString(", ")
}
