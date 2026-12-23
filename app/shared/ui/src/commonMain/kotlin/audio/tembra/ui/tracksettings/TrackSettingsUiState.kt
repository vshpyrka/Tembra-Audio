package audio.tembra.ui.tracksettings

import androidx.compose.runtime.Immutable
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.Pan
import audio.tembra.core.project.TrackId
import audio.tembra.ui.automation.ControlAutomationUi
import audio.tembra.ui.effects.RackUi
import audio.tembra.ui.transport.TransportUiState

/**
 * What the track-settings form renders (spec FR-041, FR-042): the track's fields from the document, the name as it is
 * being typed ([nameDraft], committed on focus loss), the pending delete confirmation, and [closed] once the track no
 * longer exists so the nested screen pops. The nested screen also carries the [transport] bar. Since feature 013 the
 * form's "Effects" section is the track's [rack] (spec FR-002).
 */
@Immutable
data class TrackSettingsUiState(
    val trackId: TrackId? = null,
    val name: String = "",
    val label: InstrumentLabel? = null,
    val colorIndex: Int = 0,
    val gainDb: GainDb = GainDb.Unity,
    /** Feature 012 (spec FR-007): the pan the form's slider edits. */
    val pan: Pan = Pan.Centre,
    val muted: Boolean = false,
    val soloed: Boolean = false,
    val nameDraft: String? = null,
    val confirmDelete: Boolean = false,
    val closed: Boolean = false,
    val transport: TransportUiState = TransportUiState(),
    /**
     * The track's rack as the "Effects" section renders it (feature 013, spec FR-002); null while no track is named,
     * and the empty rack of [trackId] until the project is read.
     */
    val rack: RackUi? = trackId?.let { RackUi(RackTarget.Track(it)) },
    /** The project's one history (spec FR-015) for the screen's undo and redo chords; both false while a take runs. */
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    /**
     * A request to bring the "Effects" section's header to the top of what is visible (spec FR-058): 0 when the
     * settings were opened at their top, otherwise a value no earlier request had, new each time they are opened
     * through "Effects" or the key "E". A host keys its effect on it, so the section is scrolled to once per request.
     */
    val showSection: Int = 0,
    /**
     * Feature 014 (spec FR-011): a drum track's kit as its row reads it, "Studio" or "Unknown kit: tape"; null for an
     * audio track, whose form has no such row.
     */
    val kitName: String? = null,
    /** The kit row opens the sequencer; false while a count-in or a take runs (spec FR-013). */
    val canOpenPads: Boolean = true,
    /**
     * Feature 015 (spec FR-008, FR-039): what the gain and the pan sliders need for their marks and their own menus;
     * null while no track is shown, when the sliders are what they were.
     */
    val volume: ControlAutomationUi? = null,
    val panAutomation: ControlAutomationUi? = null,
    /** The project plays: a touch held on an armed control is then a hand that performs, and a knob of the rack reads its value at each frame. */
    val playing: Boolean = false,
    /** A count-in or a take runs: no setting is armed (spec FR-038). */
    val automationLocked: Boolean = false,
    /**
     * A request to show a setting's curve waits in the application's store (feature 015, spec FR-010): the screen
     * above the Timeline steps back, and the Timeline, in front again, acts on it. The inline form leaves it to the
     * Timeline it stands in.
     */
    val showRequested: Boolean = false,
) {
    /** What the name field shows: the draft while typing, the document's name otherwise. */
    val nameField: String get() = nameDraft ?: name
    val labelText: String get() = label?.displayName ?: TrackSettingsCopy.noLabel
}
