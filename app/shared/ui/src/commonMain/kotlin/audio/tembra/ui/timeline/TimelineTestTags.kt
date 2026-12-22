package audio.tembra.ui.timeline

import audio.tembra.core.project.GridSize
import audio.tembra.ui.perf.PerfAnchors

/** Every `testTag` of the timeline's controls (contracts/timeline-screen.md "Semantics"); the journey anchors come from [PerfAnchors]. */
object TimelineTestTags {
    const val ROOT = PerfAnchors.TIMELINE_ROOT

    /** A 1 dp marker present once every visible overview is ready (the Android journey waits on it). */
    const val READY_MARKER = "screen.timeline.ready"
    const val TOOLBAR = "timeline.toolbar"
    const val ADD_TRACK = PerfAnchors.TIMELINE_ADD_TRACK
    const val ADD_AUDIO = "timeline.toolbar.addAudio"
    const val ADD_AUDIO_NEW_TRACK = "timeline.toolbar.addAudioNewTrack"
    const val SPLIT = PerfAnchors.TIMELINE_SPLIT
    const val UNDO = PerfAnchors.TIMELINE_UNDO
    const val REDO = "timeline.toolbar.redo"
    /** The tempo pill (spec FR-036, D1): in the toolbar at every width, opens the tempo dialog. */
    const val TOOLBAR_TEMPO = "timeline.toolbar.tempo"

    /** The overflow menu; its button [OVERFLOW_BUTTON] and its rows `timeline.toolbar.overflow.<id>`. */
    const val OVERFLOW = "timeline.toolbar.overflow"
    const val OVERFLOW_BUTTON = "$OVERFLOW.button"
    const val OVERFLOW_ADD_AUDIO = "$OVERFLOW.addAudio"
    const val OVERFLOW_ADD_AUDIO_NEW_TRACK = "$OVERFLOW.addAudioNewTrack"
    /** "Snap: 1/16" at every width (first row on medium and expanded windows): opens the snap sheet (spec FR-018, FR-055). */
    const val OVERFLOW_SNAP = "$OVERFLOW.snap"
    /** "Follow tempo" at every width while a clip is selected, checked while the clip follows the tempo (spec FR-027a). */
    const val OVERFLOW_FOLLOW_TEMPO = "$OVERFLOW.followTempo"
    /** "Overview strip" at every width, checked while the strip shows; a tap shows or hides it (spec FR-015, FR-055; T151). */
    const val OVERFLOW_OVERVIEW_STRIP = "$OVERFLOW.overviewStrip"
    /** "Full screen" / "Exit full screen" in a desktop window (feature 011, spec FR-010a). */
    const val OVERFLOW_FULL_SCREEN = "$OVERFLOW.fullScreen"

    /** The overview strip above the transport bar and its window over the span in view (spec FR-015, D1). */
    const val OVERVIEW = PerfAnchors.TIMELINE_OVERVIEW
    const val OVERVIEW_WINDOW = PerfAnchors.TIMELINE_OVERVIEW_WINDOW
    const val RULER = PerfAnchors.TIMELINE_RULER
    const val TRACK_LIST = "timeline.tracks"
    const val PLAYHEAD = "timeline.playhead"
    const val EMPTY = "timeline.empty"

    /** The snap sheet; its rows `timeline.snapSheet.<grid, lowercase>` (see [snapSheetRow]), the current row's check `<row>.check`. */
    const val SNAP_SHEET = "timeline.snapSheet"
    fun snapSheetRow(grid: GridSize): String = "$SNAP_SHEET.${grid.name.lowercase()}"
    fun snapSheetCheck(grid: GridSize): String = "${snapSheetRow(grid)}.check"

    /** The metronome sheet's signature menu (spec FR-037, FR-039, D1); its rows `<tag>.<signature id>`. */
    const val METRONOME_SHEET_SIGNATURE = "timeline.metronomeSheet.signature"

    fun lane(index: Int): String = "timeline.lane.$index"
    fun header(index: Int): String = "timeline.header.$index"
    fun mute(index: Int): String = "timeline.header.$index.mute"
    fun solo(index: Int): String = "timeline.header.$index.solo"
    fun gain(index: Int): String = "timeline.header.$index.gain"
    fun chevron(index: Int): String = "timeline.header.$index.chevron"
    /** The button that opens a track's menu; the open menu is [TRACK_MENU] and its rows `timeline.track.menu.<id>`. */
    fun trackMenu(index: Int): String = "timeline.track.menu.$index"
    const val TRACK_MENU = "timeline.track.menu"
    fun clip(index: Int): String = if (index == 0) PerfAnchors.TIMELINE_CLIP_FIRST else "timeline.clip.$index"

    // Feature 010 (contracts/timeline-recording-ui.md "Semantics and anchors"): the arm toggle, the meter and its clip
    // square, Record in a compact header, the growing take, the transport's Record, the monitor toggle, the count-in
    // setting, the denied snackbar's action and the stop-recording dialog's actions.
    fun arm(index: Int): String = "timeline.track.arm.$index"
    fun meter(index: Int): String = "timeline.track.meter.$index"
    fun clipIndicator(index: Int): String = "timeline.track.clip.$index"
    fun record(index: Int): String = "timeline.track.record.$index"
    const val TAKE_CLIP = PerfAnchors.TIMELINE_CLIP_TAKE
    const val RECORD = PerfAnchors.TRANSPORT_RECORD
    const val MONITOR = PerfAnchors.TIMELINE_MONITOR
    const val OVERFLOW_MONITOR = PerfAnchors.TIMELINE_OVERFLOW_MONITOR
    const val COUNT_IN = PerfAnchors.METRONOME_COUNT_IN
    const val DENIED_ACTION = PerfAnchors.SNACKBAR_MICROPHONE_SETTINGS
    const val STOP_RECORDING_CONFIRM = PerfAnchors.DIALOG_STOP_RECORDING_CONFIRM
    const val STOP_RECORDING_CANCEL = "dialog.stopRecording.cancel"

    // Feature 014 (contracts/pads-ui.md §10): a drum track's header button, its pattern clips in lane order across the
    // tracks, the selected one's handle and a pattern clip's menu (rows `edit`, `duplicate`, `split`, `delete`).
    fun pads(index: Int): String = PerfAnchors.timelinePadsButton(index)
    fun patternClip(index: Int): String = if (index == 0) PerfAnchors.TIMELINE_PATTERN_CLIP_FIRST else PerfAnchors.timelinePatternClip(index)
    const val PATTERN_HANDLE = PerfAnchors.TIMELINE_PATTERN_HANDLE
    const val PATTERN_MENU = "timeline.patternClip.menu"
    const val ADD_TRACK_MENU = "timeline.addTrack"
    const val OVERFLOW_EDIT_PATTERN = PerfAnchors.TIMELINE_OVERFLOW_EDIT_PATTERN
    const val OVERFLOW_DUPLICATE = PerfAnchors.TIMELINE_OVERFLOW_DUPLICATE
}
