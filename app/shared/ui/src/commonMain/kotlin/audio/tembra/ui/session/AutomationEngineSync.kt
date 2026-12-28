package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.plain
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.AddDrumTrack
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.AddPatternClip
import audio.tembra.core.project.AddTrack
import audio.tembra.core.project.AdjustEffect
import audio.tembra.core.project.ClearAutomation
import audio.tembra.core.project.DeleteClip
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.DuplicatePatternClip
import audio.tembra.core.project.ImportClips
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.core.project.MoveClip
import audio.tembra.core.project.MoveEffect
import audio.tembra.core.project.MoveTrack
import audio.tembra.core.project.PaintHit
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.RecordAutomation
import audio.tembra.core.project.RecordTake
import audio.tembra.core.project.RemoveAutomationPoints
import audio.tembra.core.project.RemoveEffect
import audio.tembra.core.project.RenameProject
import audio.tembra.core.project.RenameTrack
import audio.tembra.core.project.SetAutomationBend
import audio.tembra.core.project.SetAutomationOn
import audio.tembra.core.project.SetCountIn
import audio.tembra.core.project.SetDescription
import audio.tembra.core.project.SetEffectOn
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.SetFollowsTempo
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetHit
import audio.tembra.core.project.SetKey
import audio.tembra.core.project.SetKit
import audio.tembra.core.project.SetLabel
import audio.tembra.core.project.SetMasterVolume
import audio.tembra.core.project.SetMuted
import audio.tembra.core.project.SetPan
import audio.tembra.core.project.SetPattern
import audio.tembra.core.project.SetPatternClipLength
import audio.tembra.core.project.SetPatternLength
import audio.tembra.core.project.SetRackOn
import audio.tembra.core.project.SetSoloed
import audio.tembra.core.project.SetSoundGain
import audio.tembra.core.project.SetSoundMuted
import audio.tembra.core.project.SetSoundSoloed
import audio.tembra.core.project.SetSwing
import audio.tembra.core.project.SetTempo
import audio.tembra.core.project.SetTimeSignature
import audio.tembra.core.project.SplitClip
import audio.tembra.core.project.effect
import audio.tembra.engine.AutomationAudio
import audio.tembra.engine.EngineCurve
import audio.tembra.engine.EnginePoints

/**
 * Keeps the engine's automation in step with the open project's (feature 015, contracts/document-and-session.md §5;
 * research R13). The document is the truth (Constitution V): this class remembers the curve it last gave the engine
 * for each setting of the bound transport and sends only what differs, one curve by [AutomationAudio.setAutomation]
 * or all of them by [AutomationAudio.setAutomationTable].
 *
 * - **One curve, one call** (rule 3). The mapper packs a curve's points once, so a curve an edit did not touch is
 *   equal to the one remembered and is not sent again.
 * - **The plain value goes first** (rule 2). Before a curve leaves the engine by one of automation's own edits, the
 *   setting's stored value is sent by its own setter ([sendPlain]), so the setting never falls back to a value the engine
 *   kept from an earlier hand. A change by hand has sent its value already.
 * - **The table** goes when settings come, leave or change their address together: with the arrangement that moves
 *   the tracks ([table] with `paired`, sent just before it, so both are the callback's in one block), after the
 *   racks changed, on undo and redo and when a transport opens. A table equal to what the engine holds is not sent.
 * - **The transport closed** (rule 4): nothing is sent until the next [bind].
 * - **While a pass is recorded** (§6) the session gives this class the document with the pass laid over it, and the
 *   recorder asks for single settings by [follow]. A setting a hand holds ([held]) plays no curve, whatever is asked.
 *
 * `kotlin-concurrency-and-flow`: a plain class with no coroutine of its own. Every call is synchronous and bounded on
 * the engine, which copies what it is given under a mutex its callback never takes. Not thread-safe: the session calls
 * one function at a time, on its thread. In a measurement build the watcher it is given ([AutomationAckWatcher]) is
 * told of every single curve sent and owns the poll that follows; no other build has one.
 */
internal class AutomationEngineSync(
    private val audio: AutomationAudio,
    /** The engine's handle of every effect it holds now: [EffectsEngineSync.handles]. */
    private val handles: () -> Map<EffectId, Int>,
    /** Sends the stored value of a setting by its own setter. */
    private val sendPlain: (Project, AutomationTarget) -> Unit,
    /** The settings a hand is writing now (the recorder's `held`): none of them follows a curve in the engine meanwhile. */
    private val held: () -> Set<AutomationTarget> = { emptySet() },
    /** The interval that ends at the engine's word (spec FR-029): given in measurement builds only, null otherwise. */
    private val acks: AutomationAckWatcher? = null,
) {
    private val mapper = AutomationMapper()

    /** The curve the engine holds for each setting, as it was sent. */
    private val sent = LinkedHashMap<AutomationTarget, EngineCurve>()
    private var bound = false

    /** A transport just opened and holds no curve; the session sends the table with its first arrangement ([table]). */
    fun bind() {
        sent.clear()
        bound = true
    }

    /** The transport closed and took its table with it: nothing is sent until the next [bind]. */
    fun unbind() {
        bound = false
        sent.clear()
        acks?.close()
    }

    /** The project closed: the packed points of its curves are let go. */
    fun forget() = mapper.forget()

    /**
     * The calls for one settled [edit] that turned [before] into [after]. The edits that move track indices send
     * nothing here: the session pairs the table with their arrangement ([table]).
     */
    fun apply(before: Project, after: Project, edit: ProjectEdit) {
        if (!bound) return
        when (edit) {
            is AddAutomationPoint -> own(before, after, edit.target)
            is MoveAutomationPoints -> own(before, after, edit.target)
            is RemoveAutomationPoints -> own(before, after, edit.target)
            is SetAutomationBend -> own(before, after, edit.target)
            is SetAutomationOn -> own(before, after, edit.target)
            is ClearAutomation -> own(before, after, edit.target)
            is RecordAutomation -> for (write in edit.writes) own(before, after, write.target)
            // A change by hand switched the setting's automation off and has sent the value: the curve leaves.
            is SetGain -> one(after, AutomationTarget.TrackVolume(edit.id))
            is SetPan -> one(after, AutomationTarget.TrackPan(edit.id))
            is SetMasterVolume -> one(after, AutomationTarget.MasterVolume)
            is SetEffectSettings -> knobs(before, after, edit.target, edit.id, edit.moved)
            is AdjustEffect -> knobs(before, after, edit.target, edit.id, edit.moved)
            // An effect that left took its curves with it; one that came or moved changed none, and [table] then sends nothing.
            is AddEffect, is RemoveEffect, is MoveEffect -> table(after, paired = false)
            // A switch (a band's, an effect's, a rack's, a track's) takes no curve from the engine: its controls keep moving.
            is SetEffectOn, is SetRackOn, is SetMuted, is SetSoloed -> Unit
            // The tracks' order: the session pairs the table with the arrangement these publish.
            is AddTrack, is AddDrumTrack, is MoveTrack, is DeleteTrack, is ImportClips -> Unit
            // A curve's places are beats and its values the settings' own: neither the tempo nor the bar's shape moves one.
            is SetTempo, is SetTimeSignature -> Unit
            is SplitClip, is MoveClip, is DeleteClip, is RecordTake, is SetFollowsTempo -> Unit
            is AddPatternClip, is DuplicatePatternClip, is SetPatternClipLength, is SetHit, is PaintHit, is SetPattern, is SetPatternLength,
            is SetKit, is SetSwing, is SetSoundGain, is SetSoundMuted, is SetSoundSoloed -> Unit
            is RenameTrack, is SetLabel, is RenameProject, is SetDescription, is SetKey, is SetCountIn -> Unit
        }
    }

    /**
     * Every playing curve of [project] as one table, unless the engine holds exactly these. [paired] when the caller
     * sets an arrangement next: the table then becomes the callback's in the block that takes that arrangement, so a
     * moved or deleted track never meets a curve at its old index.
     */
    fun table(project: Project, paired: Boolean) {
        if (!bound) return
        val playing = LinkedHashMap<AutomationTarget, EngineCurve>()
        mapper.forEachPlaying(project, handles(), held()) { target, curve -> playing[target] = curve }
        if (playing == sent) return
        audio.setAutomationTable(playing.values.toList(), withNextArrangement = paired)
        sent.clear()
        sent.putAll(playing)
    }

    /**
     * The curve of [target] as [shown] has it, with no value sent (the recorder's calls, §6): none while a hand holds
     * the setting, its working curve from the release on, the document's own once the pass has ended.
     */
    fun follow(shown: Project, target: AutomationTarget) {
        if (bound) one(shown, target)
    }

    /** The curve the engine is to play for [target] in [project]; none for a setting a hand holds. */
    private fun playing(project: Project, target: AutomationTarget): EngineCurve? = if (target in held()) null else mapper.curve(project, target, handles())

    /** One of automation's own edits of [target]: the curve as it is now, or the stored value and then the curve's end. */
    private fun own(before: Project, after: Project, target: AutomationTarget) {
        val was = sent[target]
        val now = playing(after, target)
        if (now != null) return send(target, now, was)
        // A curve that was not playing (off, or of a setting its effect does not use) can still have given its value.
        if (was != null || before.plain(target) != after.plain(target)) sendPlain(after, target)
        if (was != null) remove(target, was)
    }

    /** The curve of [target] as it is now, with no value sent: a hand has set it. */
    private fun one(after: Project, target: AutomationTarget) {
        val was = sent[target]
        val now = playing(after, target)
        if (now != null) send(target, now, was) else if (was != null) remove(target, was)
    }

    /**
     * The knobs a hand moved on one effect, then the table when the change made the effect use or stop using a
     * setting (a band's type, "Sync"). A knob is dragged at the pointer's rate, so the table, which walks every curve
     * of the project, is looked at only then (skill review of Phase 2).
     */
    private fun knobs(before: Project, after: Project, rack: RackTarget, effect: EffectId, moved: Set<SettingKey>) {
        for (key in moved) one(after, AutomationTarget.EffectKnob(rack, effect, key))
        if (usesAnother(before.effect(rack, effect), after.effect(rack, effect))) table(after, paired = false)
    }

    /** True when [now] uses a setting [was] did not, or the other way round; and when either is not there to ask. */
    private fun usesAnother(was: Effect?, now: Effect?): Boolean {
        val type = now?.type
        if (was == null || now == null || type == null || was.type != type) return true
        val settings = EffectSettings.settingsOf(type)
        for (index in settings.indices) {
            val setting = settings[index]
            if (setting.usedBy(was.settings) != setting.usedBy(now.settings)) return true
        }
        return false
    }

    private fun send(target: AutomationTarget, now: EngineCurve, was: EngineCurve?) {
        if (now == was) return
        publish(now)
        sent[target] = now
    }

    private fun remove(target: AutomationTarget, was: EngineCurve) {
        publish(was.copy(points = EnginePoints.None))
        sent.remove(target)
    }

    /**
     * One curve to the engine, which publishes its table before it returns; a measurement build's watcher times the
     * way from there to the callback (`automation.editToSound`).
     */
    private fun publish(curve: EngineCurve) {
        audio.setAutomation(curve)
        acks?.curvePublished()
    }

}
