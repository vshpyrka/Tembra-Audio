package audio.tembra.ui.timeline

import androidx.compose.ui.unit.Dp
import audio.tembra.core.metronome.ClickSound
import audio.tembra.core.metronome.MetronomeStyle
import audio.tembra.core.metronome.Subdivision
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.CountIn
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.GridSize
import audio.tembra.core.project.Pan
import audio.tembra.core.project.TrackId
import audio.tembra.ui.drop.DropOutcome
import audio.tembra.ui.effects.RackMessage
import audio.tembra.ui.mixer.MixerHeight

/** The timeline's intents as plain functions (Constitution II); [None] for previews and tests. */
data class TimelineCallbacks(
    // Transport (US1)
    val onPlayPause: () -> Unit,
    val onSkipToStart: () -> Unit,
    val onStepBar: (delta: Int) -> Unit,
    val onSeek: (beats: Beats) -> Unit,
    val onScrubStart: () -> Unit,
    val onScrub: (beats: Beats) -> Unit,
    val onScrubEnd: (beats: Beats) -> Unit,
    val onMasterVolume: (percent: Int) -> Unit,
    val onMetronomeToggle: () -> Unit,
    val onMetronomeSettings: () -> Unit,
    // Viewport (US3)
    val onViewportMeasured: (widthPx: Double, densityScale: Double, leadInPx: Double) -> Unit,
    val onZoomAround: (centreX: Double, factor: Double) -> Unit,
    /** The "+" and "−" keys (spec FR-015): one step is a factor of √2. */
    val onZoomStep: (steps: Int) -> Unit,
    val onScrollBy: (px: Double) -> Unit,
    /** The overview strip (spec FR-015, D1): the beat for the left edge, and a span to fill the lanes with. */
    val onScrollTo: (beats: Beats) -> Unit,
    val onZoomTo: (startBeats: Beats, endBeats: Beats) -> Unit,
    /** The overflow menu's "Overview strip" entry: show or hide the strip, a device preference (spec FR-015; T151). */
    val onOverviewStripShown: (shown: Boolean) -> Unit,
    /** Feature 011 (spec FR-010a): true asks for full screen, false for the window back. */
    val onFullScreen: (Boolean) -> Unit,
    val onGrid: (GridSize) -> Unit,
    // Tracks (US2)
    val onAddTrack: () -> Unit,
    val onSelectTrack: (TrackId) -> Unit,
    val onToggleMute: (TrackId) -> Unit,
    val onToggleSolo: (TrackId) -> Unit,
    val onGain: (TrackId, GainDb) -> Unit,
    val onTrackSettings: (TrackId) -> Unit,
    val onMoveTrack: (TrackId, Int) -> Unit,
    val onDeleteTrack: (TrackId) -> Unit,
    val onConfirmDeleteTrack: () -> Unit,
    val onDismissDeleteTrack: () -> Unit,
    val onAddAudio: (TrackId?) -> Unit,
    val onAddAudioAsNewTrack: () -> Unit,
    val onExpandTrack: (TrackId?) -> Unit,
    // Clips (US4)
    val onSelectClip: (TrackId, ClipId) -> Unit,
    val onClearSelection: () -> Unit,
    val onSplit: () -> Unit,
    val onMoveClip: (ClipId, TrackId, Beats) -> Unit,
    val onDeleteClip: (ClipId) -> Unit,
    val onClipDragStart: (ClipId) -> Unit,
    val onClipDrag: (ClipId, deltaBeats: Double, deltaTracks: Int) -> Unit,
    val onClipDragEnd: () -> Unit,
    val onClipDragCancel: () -> Unit,
    val onUndo: () -> Unit,
    val onRedo: () -> Unit,
    // Tempo and signature (US5)
    val onOpenSheet: (TimelineSheet?) -> Unit,
    val onTempoDragging: (Tempo) -> Unit,
    val onTempoCommit: (Tempo) -> Unit,
    val onTapTempo: (nanos: Long) -> Unit,
    val onTimeSignature: (TimeSignature) -> Unit,
    // Metronome settings sheet (US5)
    val onClickSound: (ClickSound) -> Unit,
    val onImportCustomSound: () -> Unit,
    val onSubdivision: (Subdivision) -> Unit,
    val onCycleBeat: (Int) -> Unit,
    val onStyle: (MetronomeStyle) -> Unit,
    // Recording (feature 010, contracts/timeline-recording-ui.md)
    /** The arm toggle: arms [TrackId], disarms it when it is the armed one. */
    val onArm: (TrackId) -> Unit = {},
    /** Record: starts a take (arming the selected or a new track first), ends the running one, cancels a count-in. */
    val onRecord: () -> Unit = {},
    /** The meter's clip square tapped: clears the latch. */
    val onResetClip: (TrackId) -> Unit = {},
    val onMonitorToggle: () -> Unit = {},
    val onCountIn: (CountIn) -> Unit = {},
    /** The denied snackbar's action: the system settings, or the prompt again. */
    val onRequestMicrophone: () -> Unit = {},
    // Files dropped on the tracks or the space below (feature 011, spec FR-026)
    val onDrop: (DropOutcome) -> Unit = {},
    // The mixer (feature 012, contracts/mixer-ui.md)
    /** The toolbar's Mixer button and the X key: opens the sheet at its half height, closes it when open (spec FR-017). */
    val onMixerToggle: () -> Unit = {},
    /** A settled drag or a tap on the handle: the sheet's other height (spec FR-018). */
    val onMixerHeight: (MixerHeight) -> Unit = {},
    val onPan: (TrackId, Pan) -> Unit = { _, _ -> },
    /** A fader, knob or master drag released: the coalesced edits close as one undo step (spec FR-005). */
    val onGainSettled: () -> Unit = {},
    val onPanSettled: () -> Unit = {},
    val onMasterSettled: () -> Unit = {},
    /** A strip's clip square tapped clears that track's latch; the master's clears its own (spec FR-012). */
    val onResetTrackClip: (TrackId) -> Unit = {},
    val onResetMasterClip: () -> Unit = {},
    /** A strip's number or name tapped: selects the track (spec FR-023). */
    val onStripSelect: (TrackId) -> Unit = {},
    /** The handle row's "Open in a window" (spec FR-021a). */
    val onOpenMixerWindow: () -> Unit = {},
    /** The lanes box measured under a layout: the sheet's anchors and strip form follow it (spec FR-016, FR-021, FR-022). */
    val onLanesMeasured: (TimelineLayout, Dp) -> Unit = { _, _ -> },
    /** A double tap on the overview strip: the whole project in view (the "Fit project" of the viewport). */
    val onFit: () -> Unit = {},
    // Effects (feature 013, contracts/effects-session.md "State holders")
    /** "Effects" in a track's menu and the key "E": that track's settings with the rack in view, in the form the window asks for (spec FR-057). */
    val onTrackEffects: (TrackId) -> Unit = {},
    /** A message of the inline settings' rack, for the Timeline's own snackbar (research R22). */
    val onRackMessage: (RackMessage) -> Unit = {},
    /** The master strip's "FX" button: the master effects screen (spec FR-059). */
    val onMasterEffects: () -> Unit = {},
    val onSetFollowsTempo: (ClipId, Boolean) -> Unit = { _, _ -> },
    // Drum tracks (feature 014, contracts/pads-ui.md §10). [onAddTrack] is "+ Track"'s "Audio track".
    /** "+ Track"'s "Drum track": a drum track with its first pattern, shown in the sequencer (spec FR-008). */
    val onAddDrumTrack: () -> Unit = {},
    /** A drum track's header button and its menu's "Drum sequencer" (spec FR-010, FR-011). */
    val onOpenPads: (TrackId) -> Unit = {},
    /** A second tap, a double click, Enter and "Edit pattern": the sequencer on that pattern (spec FR-018). */
    val onOpenPattern: (ClipId) -> Unit = {},
    /** A drum track's "Add pattern" (spec FR-024). */
    val onAddPattern: (TrackId) -> Unit = {},
    /** A pattern clip's "Duplicate", in its menu and the toolbar's overflow (spec FR-019, FR-023). */
    val onDuplicateClip: (ClipId) -> Unit = {},
    /** The selected pattern clip's handle (spec FR-020): lifted, dragged to an end in beats, released, or let go without an edit. */
    val onHandleDragStart: (ClipId) -> Unit = {},
    val onHandleDrag: (ClipId, Beats) -> Unit = { _, _ -> },
    val onHandleDragEnd: () -> Unit = {},
    val onHandleDragCancel: () -> Unit = {},
    /** "]" and "[" (spec FR-020): the selected pattern clip's end one bar line on or back. */
    val onClipLonger: () -> Unit = {},
    val onClipShorter: () -> Unit = {},
    // Automation (feature 015, contracts/automation-ui.md §9)
    /** The track list has brought the row of `TimelineUiState.revealRow` into view (spec FR-010). */
    val onRowRevealed: () -> Unit = {},
) {
    companion object {
        val None = TimelineCallbacks(
            onPlayPause = {}, onSkipToStart = {}, onStepBar = {}, onSeek = {}, onScrubStart = {}, onScrub = {}, onScrubEnd = {},
            onMasterVolume = {}, onMetronomeToggle = {}, onMetronomeSettings = {},
            onViewportMeasured = { _, _, _ -> }, onZoomAround = { _, _ -> }, onZoomStep = {}, onScrollBy = {},
            onScrollTo = {}, onZoomTo = { _, _ -> }, onOverviewStripShown = {}, onFullScreen = {}, onGrid = {},
            onAddTrack = {}, onSelectTrack = {}, onToggleMute = {}, onToggleSolo = {}, onGain = { _, _ -> }, onTrackSettings = {},
            onMoveTrack = { _, _ -> }, onDeleteTrack = {}, onConfirmDeleteTrack = {}, onDismissDeleteTrack = {}, onAddAudio = {}, onAddAudioAsNewTrack = {}, onExpandTrack = {},
            onSelectClip = { _, _ -> }, onClearSelection = {}, onSplit = {}, onMoveClip = { _, _, _ -> }, onDeleteClip = {}, onClipDragStart = {}, onClipDrag = { _, _, _ -> }, onClipDragEnd = {}, onClipDragCancel = {}, onUndo = {}, onRedo = {},
            onOpenSheet = {}, onTempoDragging = {}, onTempoCommit = {}, onTapTempo = {}, onTimeSignature = {},
            onClickSound = {}, onImportCustomSound = {}, onSubdivision = {}, onCycleBeat = {}, onStyle = {},
            onArm = {}, onRecord = {}, onResetClip = {}, onMonitorToggle = {}, onCountIn = {}, onRequestMicrophone = {},
        )
    }
}
