package audio.tembra.ui.tracksettings

import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.Pan
import audio.tembra.ui.automation.AutomationCallbacks
import audio.tembra.ui.effects.RackCallbacks
import audio.tembra.ui.effects.RackLayout

/** The form's intents as plain functions (Constitution II); [None] for previews and tests. */
data class TrackSettingsCallbacks(
    val onName: (String) -> Unit,
    val onNameCommit: () -> Unit,
    val onLabel: (InstrumentLabel?) -> Unit,
    val onGain: (GainDb) -> Unit,
    val onMute: (Boolean) -> Unit,
    val onSolo: (Boolean) -> Unit,
    val onDelete: () -> Unit,
    val onConfirmDelete: () -> Unit,
    val onDismissDelete: () -> Unit,
    // Feature 012 (spec FR-007): the pan slider's steps and its release, one undo step (FR-005).
    val onPan: (Pan) -> Unit = {},
    val onPanSettled: () -> Unit = {},
    // Feature 013 (spec FR-002): the "Effects" section's intents, and what the form's host tells the rack.
    /** The sixteen intents of the track's rack. */
    val rack: RackCallbacks = RackCallbacks.None,
    /** The section's layout, told when it is first known and whenever it changes: it decides how many cards stay open (spec FR-017). */
    val onRackLayout: (RackLayout) -> Unit = {},
    /** The settings screen's scroll offset in pixels once a scroll has come to rest, kept for the rack (spec FR-007). */
    val onRackScroll: (Int) -> Unit = {},
    /** Feature 014 (spec FR-011): a drum track's kit row, which opens the sequencer on that track; the form's host knows the way. */
    val onOpenPads: () -> Unit = {},
    /** Feature 015 (spec FR-008, FR-032): the commands of the sliders' and the knobs' own menus, and the grips of an armed setting. */
    val automation: AutomationCallbacks = AutomationCallbacks.None,
) {
    companion object {
        val None = TrackSettingsCallbacks(
            onName = {}, onNameCommit = {}, onLabel = {}, onGain = {}, onMute = {}, onSolo = {},
            onDelete = {}, onConfirmDelete = {}, onDismissDelete = {},
        )
    }
}
