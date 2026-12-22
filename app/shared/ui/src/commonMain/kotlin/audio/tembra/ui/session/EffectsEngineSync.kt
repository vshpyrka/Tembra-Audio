package audio.tembra.ui.session

import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.TimeSignature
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
import audio.tembra.core.project.rack
import audio.tembra.engine.EffectsAudio

/**
 * Keeps the engine's effects and racks in step with the open project's (feature 013, contracts/effects-session.md "The
 * engine in step"; research R18). The document is the truth (Constitution V): this class remembers what it last gave
 * the engine for the bound transport (each effect's handle, values and switch, each target's chain and switch) and
 * sends only what differs, by one of four paths: [bind] when a transport opens, [apply] for one settled edit,
 * [afterArrangement] when track indices may have moved, [restore] for undo and redo.
 *
 * A track's target is its index in the arrangement, the master's is [EffectsAudio.MASTER_TARGET]. An effect of a type
 * this version does not know is never created and is left out of every rack, so the sound passes it (spec FR-038); so
 * is one whose create the engine refused, until a later [bind] or [restore] tries again. A rack's switch is always sent
 * before its chain, and an effect's before the rack that names it, so nothing that is off sounds for a moment.
 *
 * `kotlin-concurrency-and-flow`: a plain class with no coroutine of its own. Every call is synchronous and bounded on
 * the engine; only [bind] makes many creates, which is why its owner, the session, runs it on the engine's blocking
 * dispatcher. Not thread-safe: the owner calls one function at a time and leaves the object alone while a bind runs.
 */
class EffectsEngineSync(
    private val audio: EffectsAudio,
    /** Told of an effect right before the engine destroys it, when no rack names it any more: its readings end here. */
    private val beforeDestroy: (EffectId) -> Unit = {},
) {
    private val held = LinkedHashMap<EffectId, Int>()

    /**
     * The engine's handle of every effect it holds for the bound transport, in the order they were created; an effect
     * of an unknown type, or one whose create was refused, has none. Empty while no transport is bound.
     */
    val handles: Map<EffectId, Int> get() = held

    /** Per handle, the values last sent, in the ABI's order. */
    private val values = HashMap<Int, FloatArray>()

    /** The handles whose own switch was last sent off; an effect starts on. */
    private val switchedOff = HashSet<Int>()

    /** Per target, the chain last sent; empty where the transport still holds the rack it started with. */
    private val racks = Array(TARGETS) { NO_HANDLES }

    /** Per target, the rack's switch as last sent; a transport starts with every rack on. */
    private val rackOn = BooleanArray(TARGETS) { true }

    private var bound = false

    /**
     * A transport just opened and holds nothing: forgets every handle of the one before, creates every effect of
     * [project], each switched off at once where it is off, then gives every rack with effects its switch and its
     * chain, and an empty rack that is off its switch. The one path with many creates: call it on
     * `EngineDispatchers.blocking`.
     */
    fun bind(project: Project) {
        forget()
        bound = true
        forEachRack(project) { _, rack -> for (effect in rack.chain) create(effect, project.timeSignature) }
        forEachRack(project) { target, rack ->
            val chain = chainOf(rack)
            if (chain.isNotEmpty() || !rack.on) sendRackOn(target, rack.on)
            if (chain.isNotEmpty()) sendRack(target, chain)
        }
    }

    /** The transport closed and took every effect, rack and switch with it: nothing is sent until the next [bind]. */
    fun unbind() {
        bound = false
        forget()
    }

    /**
     * The smallest calls for one settled [edit] that turned [before] into [after]. The edits that move track indices
     * send nothing here: the session pushes the arrangement first and calls [afterArrangement].
     */
    fun apply(before: Project, after: Project, edit: ProjectEdit) {
        if (!bound) return
        when (edit) {
            is AddEffect -> {
                effect(after, edit.target, edit.id)?.let { create(it, after.timeSignature) }
                pushRack(after, edit.target)
            }
            is RemoveEffect -> {
                pushRack(after, edit.target)
                destroy(edit.id)
            }
            is MoveEffect -> pushRack(after, edit.target)
            is SetRackOn -> pushRack(after, edit.target)
            is SetEffectOn -> effect(after, edit.target, edit.id)?.let(::pushSwitch)
            is SetEffectSettings -> effect(after, edit.target, edit.id)?.let { pushValues(it, after.timeSignature) }
            is AdjustEffect -> effect(after, edit.target, edit.id)?.let { pushValues(it, after.timeSignature) }
            // A delay in time is held in beats of the signature's unit; the engine follows the tempo itself.
            is SetTimeSignature -> if (before.timeSignature.unit != after.timeSignature.unit) pushNoteBeats(after)
            is SetTempo -> Unit
            is AddTrack, is MoveTrack, is DeleteTrack, is ImportClips, is SplitClip, is MoveClip, is DeleteClip, is RecordTake, is SetFollowsTempo -> Unit
            // Feature 014: no drum edit touches a rack; a new drum track's rack is empty, as a new audio track's is.
            is AddDrumTrack, is AddPatternClip, is DuplicatePatternClip, is SetPatternClipLength, is SetHit, is PaintHit, is SetPattern, is SetPatternLength,
            is SetKit, is SetSwing, is SetSoundGain, is SetSoundMuted, is SetSoundSoloed -> Unit
            is SetGain, is SetPan, is SetMuted, is SetSoloed, is SetMasterVolume, is RenameTrack, is SetLabel, is RenameProject, is SetDescription,
            is SetKey, is SetCountIn -> Unit
            // Feature 015: the automation's own sync sends a curve, and a setting's stored value when its curve leaves.
            is AddAutomationPoint, is MoveAutomationPoints, is RemoveAutomationPoints, is SetAutomationBend, is SetAutomationOn,
            is ClearAutomation, is RecordAutomation -> Unit
        }
    }

    /**
     * The stored values of the effect [id] in the rack of [target] that differ from the ones the engine was last
     * given (feature 015): a knob takes the value its curve had when the curve left, and that value goes first.
     */
    fun settings(project: Project, target: RackTarget, id: EffectId) {
        if (!bound) return
        effect(project, target, id)?.let { pushValues(it, project.timeSignature) }
    }

    /**
     * After the engine took [project]'s arrangement: every target whose index or chain changed gets its rack and its
     * switch again, and the effects that left with a deleted track are destroyed.
     */
    fun afterArrangement(project: Project) {
        if (!bound) return
        pushRacks(project)
    }

    /**
     * Undo and redo: the difference between what the engine holds and [after]. The effects that came back are created,
     * the ones that stayed get the switches and values that differ, then the racks, and last the effects that left are
     * destroyed. [before] only spares the work when the step touched no rack.
     */
    fun restore(before: Project, after: Project) {
        if (!bound || sameRacks(before, after)) return
        val signature = after.timeSignature
        forEachRack(after) { _, rack ->
            for (effect in rack.chain) {
                if (effect.id in held) {
                    pushSwitch(effect)
                    pushValues(effect, signature)
                } else {
                    create(effect, signature)
                }
            }
        }
        pushRacks(after)
    }

    private fun forget() {
        held.clear()
        values.clear()
        switchedOff.clear()
        racks.fill(NO_HANDLES)
        rackOn.fill(true)
    }

    /** Each rack the engine has a target for, the tracks' by index and then the master's. */
    private inline fun forEachRack(project: Project, action: (target: Int, rack: EffectRack) -> Unit) {
        for (index in 0 until minOf(project.tracks.size, EffectsAudio.MASTER_TARGET)) action(index, project.tracks[index].effects)
        action(EffectsAudio.MASTER_TARGET, project.masterEffects)
    }

    private fun effect(project: Project, target: RackTarget, id: EffectId): Effect? = project.rack(target)?.chain?.firstOrNull { it.id == id }

    private fun create(effect: Effect, signature: TimeSignature) {
        val type = effect.type ?: return
        val sent = effect.settings.values(signature)
        val handle = audio.createEffect(type.kind, sent, sent.size)
        if (handle == REFUSED) return
        held[effect.id] = handle
        values[handle] = sent
        if (!effect.on) {
            switchedOff += handle
            audio.setEffectOn(handle, false)
        }
    }

    private fun destroy(id: EffectId) {
        val handle = held.remove(id) ?: return
        values.remove(handle)
        switchedOff.remove(handle)
        beforeDestroy(id)
        audio.destroyEffect(handle)
    }

    private fun pushSwitch(effect: Effect) {
        val handle = held[effect.id] ?: return
        if ((handle !in switchedOff) == effect.on) return
        if (effect.on) switchedOff -= handle else switchedOff += handle
        audio.setEffectOn(handle, effect.on)
    }

    /**
     * The values of [effect] that differ from the ones last sent: each as one setting, or all as one block when more
     * than [SINGLE_SETTINGS] differ, so the callback takes a preset whole. The note of a delay that is not in time is
     * left as the engine holds it, which does not read it: it travels when Sync is switched on.
     */
    private fun pushValues(effect: Effect, signature: TimeSignature) {
        val handle = held[effect.id] ?: return
        val last = values[handle] ?: return
        val settings = effect.settings
        val now = settings.values(signature)
        if (now.size != last.size) return
        if (settings is DelaySettings && !settings.sync) now[NOTE] = last[NOTE]
        val differing = now.indices.count { now[it] != last[it] }
        if (differing == 0) return
        if (differing > SINGLE_SETTINGS) {
            audio.setEffectParams(handle, now, now.size)
        } else {
            for (index in now.indices) if (now[index] != last[index]) audio.setEffectParam(handle, index, now[index])
        }
        values[handle] = now
    }

    private fun pushNoteBeats(project: Project) {
        forEachRack(project) { _, rack ->
            for (effect in rack.chain) {
                val settings = effect.settings
                if (settings is DelaySettings && settings.sync) pushValues(effect, project.timeSignature)
            }
        }
    }

    private fun pushRack(project: Project, target: RackTarget) {
        val rack = project.rack(target) ?: return
        val index = when (target) {
            is RackTarget.Track -> project.tracks.indexOfFirst { it.id == target.id }.takeIf { it in 0 until EffectsAudio.MASTER_TARGET } ?: return
            RackTarget.Master -> EffectsAudio.MASTER_TARGET
        }
        pushRack(index, rack)
    }

    /** The switch before the chain: a rack that is off never sounds with the effects it is given. */
    private fun pushRack(target: Int, rack: EffectRack) {
        if (rackOn[target] != rack.on) sendRackOn(target, rack.on)
        if (!holds(target, rack)) sendRack(target, chainOf(rack))
    }

    /**
     * Every target as [project] has it. The engine keeps a handle in one rack only, so a rack holding an effect that
     * another target takes lets go of it first; then each target that differs gets its switch and its chain; then the
     * effects no rack of the document names any more are destroyed. A target without a track is an empty rack that is
     * on, as a transport starts.
     */
    private fun pushRacks(project: Project) {
        if (inStep(project)) return
        val wanted = HashMap<Int, Int>()
        forEachRack(project) { target, rack -> for (effect in rack.chain) held[effect.id]?.let { wanted[it] = target } }
        for (target in racks.indices) {
            if (racks[target].any { handle -> wanted[handle].let { it != null && it != target } }) sendRack(target, NO_HANDLES)
        }
        for (target in racks.indices) pushRack(target, rackAt(project, target))
        for (id in held.entries.filter { it.value !in wanted }.map { it.key }) destroy(id)
    }

    private fun inStep(project: Project): Boolean = racks.indices.all { target ->
        val rack = rackAt(project, target)
        rackOn[target] == rack.on && holds(target, rack)
    }

    private fun rackAt(project: Project, target: Int): EffectRack =
        if (target == EffectsAudio.MASTER_TARGET) project.masterEffects else project.tracks.getOrNull(target)?.effects ?: EffectRack.Empty

    /** The handles of [rack]'s effects the engine holds, in the rack's order. */
    private fun chainOf(rack: EffectRack): IntArray {
        val chain = IntArray(rack.chain.size)
        var count = 0
        for (effect in rack.chain) {
            val handle = held[effect.id] ?: continue
            chain[count++] = handle
        }
        return if (count == chain.size) chain else chain.copyOf(count)
    }

    /** True when [target]'s chain as last sent is [rack]'s; compared in place, since this runs after every arrangement. */
    private fun holds(target: Int, rack: EffectRack): Boolean {
        val sent = racks[target]
        var count = 0
        for (effect in rack.chain) {
            val handle = held[effect.id] ?: continue
            if (count >= sent.size || sent[count] != handle) return false
            count++
        }
        return count == sent.size
    }

    private fun sendRack(target: Int, chain: IntArray) {
        racks[target] = chain
        audio.setRack(target, chain, chain.size)
    }

    private fun sendRackOn(target: Int, on: Boolean) {
        rackOn[target] = on
        audio.setRackOn(target, on)
    }

    /** True when undo or redo between the two documents changes nothing the engine holds for the racks. */
    private fun sameRacks(before: Project, after: Project): Boolean {
        if (before.timeSignature.unit != after.timeSignature.unit || before.masterEffects != after.masterEffects) return false
        if (before.tracks.size != after.tracks.size) return false
        return after.tracks.indices.all { index -> before.tracks[index].id == after.tracks[index].id && before.tracks[index].effects == after.tracks[index].effects }
    }

    private companion object {
        /** The tracks' racks and the master's. */
        const val TARGETS = EffectsAudio.MASTER_TARGET + 1

        /** What `createEffect` returns when the engine refuses. */
        const val REFUSED = 0

        /** Up to this many values that differ travel one by one; more travel as one block. */
        const val SINGLE_SETTINGS = 4

        /** Where a delay's note value sits among its values: the one setting that depends on the project's signature. */
        val NOTE = EffectType.Delay.parameters.indexOf("note")

        val NO_HANDLES = IntArray(0)
    }
}
