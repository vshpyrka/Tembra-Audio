package audio.tembra.ui.timeline

import audio.tembra.core.project.EditRejection
import audio.tembra.core.recording.TakeStopReason
import audio.tembra.ui.automation.AutomationCopy
import audio.tembra.ui.effects.EffectsCopy

/** The timeline's user-facing strings (contracts/timeline-screen.md "Copy"), kept as data so tests assert the exact text. */
object TimelineCopy {
    const val addTrack = "Add track"
    const val addAudio = "Add audio…"
    const val addAudioAsNewTrack = "Add audio as new track"
    const val split = "Split"
    const val undo = "Undo"
    const val redo = "Redo"
    const val snap = "Snap"
    const val snapToGrid = "Snap to grid"
    const val snapCaption = "Ruler taps, playhead drags, clip moves and splits land on these lines."
    const val overview = "Overview"

    /** The full toolbar's grid pill: "Snap 1/16" (spec FR-018, D1). */

    /** The overflow menu's grid entry: "Snap: 1/16" (spec FR-018, FR-055, D1). */
    fun snapEntry(gridLabel: String): String = "$snap: $gridLabel"

    /** The overflow menu's show/hide entry for the overview strip, checked while it shows (spec FR-015, FR-055; T151). */
    // Feature 011 (spec FR-010a): the Timeline menu in a desktop window.
    const val fullScreen = "Full screen"
    const val exitFullScreen = "Exit full screen"
    const val overviewStrip = "Overview strip"

    /** The tempo pill: "124 BPM", read as "Tempo 124 beats per minute" (spec FR-036). */
    fun tempoPill(bpm: Int): String = "$bpm BPM"
    fun tempoPillDescription(bpm: Int): String = "Tempo $bpm beats per minute"

    /** The metronome sheet's read-only tempo: "124 BPM, from the project" (spec FR-039, D1). */
    fun projectTempo(bpm: Int): String = "${tempoPill(bpm)}, $fromTheProject"

    /** The overview strip's state: "bars 1 to 32 in view". */
    fun barsInView(first: Int, last: Int): String = "bars $first to $last in view"
    const val trackSettings = "Track settings"
    const val moveUp = "Move up"
    const val moveDown = "Move down"
    const val deleteTrack = "Delete track"
    const val deleteClip = "Delete clip"
    const val followTempo = "Follow tempo"
    const val metronomeSettings = "Metronome settings"
    const val stopPlaybackTitle = "Stop playback?"
    const val stopPlaybackText = "You are leaving the timeline while it is playing."
    const val stopAndLeave = "Stop and leave"
    const val keepPlaying = "Keep playing"
    const val couldNotStart = "Could not start playback"
    const val noTracksYet = "No tracks yet"
    const val addToBegin = "Add a track or audio to begin"

    const val pickFailed = "The file could not be opened"
    const val tempo = "Tempo"
    const val tempoDown = "Tempo down"
    const val tempoUp = "Tempo up"
    const val done = "Done"
    const val fromTheProject = "from the project"
    const val customSoundFromMetronome = "Custom click sounds are imported from the Metronome"
    const val spanOccupied = "Another clip is in the way"
    const val trackLimit = "A project holds at most 64 tracks"
    const val clipLimit = "A project holds at most 1024 clips"
    const val splitOutside = "Move the playhead inside the clip to split it"
    const val splitTooClose = "The playhead is too close to the clip's edge"
    const val nameTooLong = "The name is too long"
    const val takeTooShort = "The take was too short to keep"

    // Feature 010 (contracts/timeline-recording-ui.md "Copy").
    const val arm = "Arm for recording"
    const val inputLevel = "Input level"
    const val clipped = "Clipped, tap to reset"
    const val monitorInput = "Monitor input"
    const val monitorNeedsHeadphones = "Connect headphones to monitor the input"
    const val microphoneNeeded = "Microphone access is needed to record"
    const val openSettings = "Open settings"
    const val allowMicrophone = "Allow"
    const val countIn = "Count-in"
    const val countInOff = "Off"
    const val countInOneBar = "1 bar"
    const val countInTwoBars = "2 bars"
    const val clickSound = "Click sound"
    const val subdivision = "Subdivision"
    const val noStyle = "None"
    const val recordRefused = "Not enough space to record (200 MB needed)"
    const val noMicrophone = "No microphone is available on this device. Connect one to record."
    const val takeEndedCall = "Take ended: the call took the audio"
    const val takeEndedInput = "Take ended: the microphone changed"
    const val takeEndedLength = "Take ended: 30 minutes reached"
    const val takeEndedSpace = "Take ended: the device is out of space"
    const val takeEndedFailed = "Take ended: recording failed"
    const val takeEndedPermission = "Take ended: microphone access was revoked"
    const val takeEndedLeft = "Take kept"
    const val stopRecordingTitle = "Stop recording?"
    const val stopRecordingText = "The take is kept up to now."
    const val stopRecordingAndLeave = "Stop recording and leave"
    const val keepRecording = "Keep recording"

    // Feature 014 (the drum sequencer, contracts/pads-ui.md §10): the two entries of "+ Track", a drum track's header
    // button, menu and settings row, and a pattern clip's entries.
    const val audioTrack = "Audio track"
    const val drumTrack = "Drum track"
    const val drumSequencer = "Drum sequencer"
    const val openDrumSequencer = "Open drum sequencer"
    const val addPattern = "Add pattern"
    const val editPattern = "Edit pattern"
    const val duplicate = "Duplicate"
    const val longerByOneBar = "Longer by one bar"
    const val shorterByOneBar = "Shorter by one bar"

    /** A pattern clip's fifth action for assistive technology (contracts/pads-ui.md §9), where its menu says [deleteClip]. */
    const val delete = "Delete"

    /** Track settings' row for a drum track: "Kit: Studio". */
    fun kit(name: String): String = "Kit: $name"

    /**
     * A pattern clip's announcement: "Pattern 2, pattern, Drums, bar 9, 8 bars" (the bar it starts in; its own bars, a
     * last partial one counted as one).
     */
    fun patternClip(name: String, track: String, bar: Int, bars: Int): String = "$name, pattern, $track, bar $bar, ${if (bars == 1) "1 bar" else "$bars bars"}"

    // Feature 014: the refusals of the drum edits a user can meet (data-model §1.8). The other five never reach one: the
    // controls offer only what the editor accepts (a step of the bar, 1, 2 or 4 bars, a clamped swing and level, a length
    // on the clip's own bar lines).
    const val patternClipLimit = "A project holds at most 256 patterns"
    const val patternClipTooShort = "There is no room for one bar here"
    const val noBarLineInside = "The pattern has no bar line inside to split at"
    const val notADrumTrack = "Patterns live on drum tracks"
    const val clipKindMismatch = "A drum track holds patterns, an audio track holds audio"

    /** The one-line notice for a take the engine or the platform ended (spec FR-021, FR-025). */
    fun takeEnded(reason: TakeStopReason): String = when (reason) {
        TakeStopReason.Interrupted -> takeEndedCall
        TakeStopReason.InputLost -> takeEndedInput
        TakeStopReason.MaxLength -> takeEndedLength
        TakeStopReason.DiskFull -> takeEndedSpace
        TakeStopReason.WriteFailed -> takeEndedFailed
        TakeStopReason.PermissionRevoked -> takeEndedPermission
        TakeStopReason.User, TakeStopReason.TransportClosed, TakeStopReason.Leaving -> takeEndedLeft
    }

    /** The one-line reason for a refused edit, or null for refusals that need no message (spec FR-033, FR-043). */
    fun rejected(reason: EditRejection): String = when (reason) {
        EditRejection.SpanOccupied -> spanOccupied
        EditRejection.TrackLimitReached -> trackLimit
        EditRejection.ClipLimitReached -> clipLimit
        EditRejection.SplitOutsideClip -> splitOutside
        EditRejection.SplitTooCloseToEdge -> splitTooClose
        EditRejection.ProjectNameOutOfRange, EditRejection.DescriptionTooLong, EditRejection.TrackNameTooLong -> nameTooLong
        EditRejection.TrackAtEnd -> ""
        EditRejection.TakeTooShort -> takeTooShort
        // Feature 012: the controls clamp a pan before they edit, so the refusal never reaches a user.
        EditRejection.PanOutOfRange -> ""
        is EditRejection.UnknownTrack, is EditRejection.UnknownClip, is EditRejection.UnknownAsset -> ""
        // Feature 013: a full rack says why (spec FR-011); the other refusals never reach a user, because "Add effect",
        // the two moves and an unavailable effect's controls are unavailable first and the knobs clamp before they edit.
        EditRejection.RackFull -> EffectsCopy.rackFull
        EditRejection.EffectAtEnd -> ""
        EditRejection.EffectTypeMismatch, EditRejection.EffectSettingOutOfRange -> ""
        is EditRejection.UnknownEffect -> ""
        // Feature 014: the five refusals a user can meet say why; the other five never reach one, because the handle and
        // the keys ask `PatternClipSpan` first, the step field sends only steps it shows, "Pattern length" offers 1, 2
        // and 4 alone, and the swing and a sound's level are clamped before they edit.
        EditRejection.NotADrumTrack -> notADrumTrack
        EditRejection.ClipKindMismatch -> clipKindMismatch
        EditRejection.PatternClipLimitReached -> patternClipLimit
        EditRejection.PatternClipTooShort -> patternClipTooShort
        EditRejection.NoBarLineInside -> noBarLineInside
        EditRejection.PatternClipOffBarLine, EditRejection.StepOutOfRange, EditRejection.PatternLengthInvalid -> ""
        EditRejection.SwingOutOfRange, EditRejection.SoundGainOutOfRange -> ""
        // Feature 015: a full curve says why (spec FR-020); the other three never reach a user, because the lane asks
        // `PointPlacement` and the project before it edits.
        EditRejection.AutomationPointLimit -> AutomationCopy.curveFull
        EditRejection.UnknownAutomationSetting, EditRejection.NoAutomation, EditRejection.AutomationOutOfRange -> ""
    }

    /** "<n> file(s) could not be added: <name> (<reason>), …" */
    fun filesRefused(refusals: List<Pair<String, String>>): String {
        val files = if (refusals.size == 1) "1 file" else "${refusals.size} files"
        return "$files could not be added: " + refusals.joinToString { (name, reason) -> "$name ($reason)" }
    }
}
