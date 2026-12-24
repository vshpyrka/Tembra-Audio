package audio.tembra.ui.timeline

import audio.tembra.core.project.EditRejection
import audio.tembra.core.recording.TakeStopReason
import audio.tembra.ui.automation.AutomationCopy
import audio.tembra.ui.automation.AutomationTestTags
import audio.tembra.ui.drop.DropCopy
import audio.tembra.ui.drop.SkippedItem
import audio.tembra.ui.effects.EffectsCopy
import audio.tembra.ui.effects.RackMessage
import audio.tembra.ui.pads.PadsCopy
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.session.SessionMessage

/** One-shot messages the timeline shows in its snackbar (contracts/project-session.md "Messages", spec FR-044, FR-005). */
sealed interface TimelineMessage {
    /** "<n> file(s) could not be added: <name> (<reason>)". */
    data class ImportRefused(val refusals: List<Pair<String, String>>) : TimelineMessage
    data object StartFailed : TimelineMessage
    data class DocumentUnavailable(val reason: String) : TimelineMessage
    data class AssetsMissing(val count: Int) : TimelineMessage
    data object SaveFailed : TimelineMessage
    /** The engine's arrangement bounds were exceeded; the last arrangement keeps playing. */
    data object ProjectTooLarge : TimelineMessage
    /** The editor refused an edit for a reason the user can act on (spec FR-033, FR-043). */
    data class EditRejected(val reason: EditRejection) : TimelineMessage
    /** The platform picker could not hand over the chosen file. */
    data object PickFailed : TimelineMessage
    /** A drop held no audio file (feature 011, spec FR-026); [skipped] names what it held. */
    data class NoAudioFound(val skipped: List<SkippedItem>) : TimelineMessage
    /** The sheet offers the sounds the Metronome holds; importing a new one is the Metronome's job. */
    data object CustomSoundFromMetronome : TimelineMessage

    // Feature 010 (contracts/recording-session.md "Messages").
    /** "Microphone access is needed to record", with the "Open settings" action (or "Allow" where the prompt can show again). */
    data class MicrophoneDenied(val openSettings: Boolean) : TimelineMessage
    /** "Connect headphones to monitor the input" (FR-017). */
    data object MonitorNeedsHeadphones : TimelineMessage
    /** "Not enough space to record" (FR-025). */
    data object RecordRefused : TimelineMessage
    /** "Take ended: …" (FR-021, FR-025). */
    data class TakeEnded(val reason: TakeStopReason) : TimelineMessage
    /** "No microphone is available on this device…" (feature 011, FR-002: desktops without a microphone). */
    data object NoMicrophone : TimelineMessage

    // Feature 013 (research R22).
    /** A rack's [message] in its [words] ("Distortion removed"), shown by the Timeline for the inline settings; a removal carries "Undo". */
    data class Rack(val message: RackMessage, val words: String) : TimelineMessage

    // Feature 014 (contracts/drum-sounds-and-timing.md §3).
    /** "2 drum sounds could not be loaded": they are silent in every kit that holds them. */
    data class DrumSoundsFailed(val count: Int) : TimelineMessage

    // Feature 015 (contracts/automation-ui.md §11, §12).
    /**
     * Automation's [notice] in its [words] ("A curve holds at most 4,000 points", "Recorded: Tone, Track 1"), with the
     * notice's action where it has one. [posted] says the session holds the notice for whichever screen is in front
     * (contracts/document-and-session.md §7): the Timeline shows it only while it still waits there. [passed] is the
     * notice's own, for the one whose offer can pass: a cleared curve's "Undo", good while the removal is the project's
     * latest step (spec FR-044).
     */
    data class Automation(
        val notice: AutomationNotice,
        val words: String,
        val posted: Boolean = false,
        override val passed: (suspend () -> Unit)? = null,
    ) : TimelineMessage

    val text: String
        get() = when (this) {
            is ImportRefused -> TimelineCopy.filesRefused(refusals)
            StartFailed -> TimelineCopy.couldNotStart
            is DocumentUnavailable -> "This project cannot be opened: $reason"
            is AssetsMissing -> if (count == 1) "1 audio file is missing" else "$count audio files are missing"
            SaveFailed -> "The project could not be saved"
            ProjectTooLarge -> "The project has more tracks or clips than can play at once"
            is EditRejected -> TimelineCopy.rejected(reason)
            PickFailed -> TimelineCopy.pickFailed
            is NoAudioFound -> DropCopy.noAudio(skipped)
            CustomSoundFromMetronome -> TimelineCopy.customSoundFromMetronome
            is MicrophoneDenied -> TimelineCopy.microphoneNeeded
            MonitorNeedsHeadphones -> TimelineCopy.monitorNeedsHeadphones
            RecordRefused -> TimelineCopy.recordRefused
            is TakeEnded -> TimelineCopy.takeEnded(reason)
            NoMicrophone -> TimelineCopy.noMicrophone
            is Rack -> words
            is DrumSoundsFailed -> PadsCopy.soundsFailed(count)
            is Automation -> words
        }

    /** The snackbar's action label, or null for messages without one. */
    val action: String?
        get() = when (this) {
            is MicrophoneDenied -> if (openSettings) TimelineCopy.openSettings else TimelineCopy.allowMicrophone
            is Rack -> when (message) {
                is RackMessage.Removed -> EffectsCopy.undo
                is RackMessage.Undone, is RackMessage.Redone, RackMessage.Overloaded -> null
            }
            is Automation -> AutomationCopy.action(notice)
            is ImportRefused, StartFailed, is DocumentUnavailable, is AssetsMissing, SaveFailed, ProjectTooLarge, is EditRejected, PickFailed,
            is NoAudioFound, CustomSoundFromMetronome, MonitorNeedsHeadphones, RecordRefused, is TakeEnded, NoMicrophone, is DrumSoundsFailed -> null
        }

    /**
     * The tag the snackbar's action answers to, for the messages whose action has one of its own (feature 015,
     * contracts/automation-ui.md §13: a notice's "Show", "Turn on" and "Undo"); null for the Timeline's own tag.
     */
    val actionTag: String?
        get() = (this as? Automation)?.let { AutomationTestTags.noticeAction(it.notice) }

    /**
     * Returns when the message's [action] is no longer what it offers, for a message whose offer can pass: a removed
     * effect's "Undo", good while the removal is the project's latest step (feature 013, spec FR-012), and a cleared
     * curve's (feature 015, spec FR-044), which an [Automation] message carries itself. The snackbar takes the message
     * down then. Null for every message whose action stays good, and for those without one.
     */
    val passed: (suspend () -> Unit)?
        get() = ((this as? Rack)?.message as? RackMessage.Removed)?.passed

    companion object {
        /**
         * The session's one-shot [message] as a screen words it (feature 014): Timeline shows it with its action, and Pads,
         * which is in front of the same session, shows its sentence.
         */
        fun of(message: SessionMessage): TimelineMessage = when (message) {
            is SessionMessage.ImportRefused -> TimelineMessage.ImportRefused(message.files)
            SessionMessage.StartFailed -> TimelineMessage.StartFailed
            is SessionMessage.DocumentUnavailable -> TimelineMessage.DocumentUnavailable(message.reason)
            is SessionMessage.AssetsMissing -> TimelineMessage.AssetsMissing(message.count)
            SessionMessage.SaveFailed -> TimelineMessage.SaveFailed
            SessionMessage.ProjectTooLarge -> TimelineMessage.ProjectTooLarge
            is SessionMessage.EditRejected -> TimelineMessage.EditRejected(message.reason)
            is SessionMessage.MicrophoneDenied -> TimelineMessage.MicrophoneDenied(message.openSettings)
            SessionMessage.MonitorNeedsHeadphones -> TimelineMessage.MonitorNeedsHeadphones
            SessionMessage.RecordRefused -> TimelineMessage.RecordRefused
            SessionMessage.NoMicrophone -> TimelineMessage.NoMicrophone
            is SessionMessage.TakeEnded -> TimelineMessage.TakeEnded(message.reason)
            is SessionMessage.DrumSoundsFailed -> TimelineMessage.DrumSoundsFailed(message.count)
        }
    }
}
