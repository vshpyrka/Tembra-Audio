package audio.tembra.ui.session

import audio.tembra.core.effects.EffectId
import audio.tembra.engine.EffectLevels
import audio.tembra.engine.EffectsAudio

/**
 * The eight slots through which the engine reports an effect's live readings (feature 013, research R15;
 * contracts/effects-session.md "Readings"). A card that shows readings holds a slot for its effect; two cards of one
 * effect (the inline row and the settings screen) share it, counted, and the last to leave empties the engine's slot.
 * The slots belong to the cards, the handles to the transport: [point] tells the engine again after anything that
 * changed a handle (a bind, an effect that came back through undo), [clear] empties a slot before its effect is
 * destroyed, and [transportClosed] forgets what a closed transport emptied itself. An atomic store per change; the
 * session's thread only.
 */
internal class EffectWatchSlots(private val audio: EffectsAudio) {
    private val watched = arrayOfNulls<EffectId>(EffectLevels.SLOTS)
    private val holders = IntArray(EffectLevels.SLOTS)

    /** The handle each of the engine's slots names; 0 for an empty one. */
    private val pointed = IntArray(EffectLevels.SLOTS)

    /**
     * A slot for [id]'s readings and one more holder of it: the slot the effect already has, else the first free one,
     * else [NONE] when all eight belong to other effects. The engine learns of it at the next [point].
     */
    fun take(id: EffectId): Int {
        val held = watched.indexOf(id)
        val slot = if (held >= 0) held else holders.indexOfFirst { it == 0 }
        if (slot < 0) return NONE
        watched[slot] = id
        holders[slot]++
        return slot
    }

    /**
     * One holder of [slot] let go; the last one empties the engine's slot. [NONE] and a slot nobody holds are left alone.
     * True when that was the last holder: the slot is free again.
     */
    fun release(slot: Int): Boolean {
        if (slot !in holders.indices || holders[slot] == 0) return false
        if (--holders[slot] > 0) return false
        watched[slot] = null
        point(slot, EMPTY)
        return true
    }

    /** True while the engine's [slot] names an effect: a card holds the slot and the open transport holds its effect. */
    fun isPointed(slot: Int): Boolean = slot in pointed.indices && pointed[slot] != EMPTY

    /** Every held slot at its effect's handle in [handles]; an effect the engine does not hold leaves its slot empty. */
    fun point(handles: Map<EffectId, Int>) {
        for (slot in watched.indices) {
            val id = watched[slot] ?: continue
            point(slot, handles[id] ?: EMPTY)
        }
    }

    /** [id] is about to be destroyed: the engine's slot is emptied first. Its holders keep the slot. */
    fun clear(id: EffectId) {
        val slot = watched.indexOf(id)
        if (slot >= 0) point(slot, EMPTY)
    }

    /** The transport closed and emptied every slot itself. */
    fun transportClosed() {
        pointed.fill(EMPTY)
    }

    private fun point(slot: Int, handle: Int) {
        if (pointed[slot] == handle) return
        pointed[slot] = handle
        audio.watchEffect(slot, handle)
    }

    companion object {
        /** What a ninth watcher gets: no slot, and its card shows no live marker. */
        const val NONE = -1

        /** The handle that empties a slot. */
        private const val EMPTY = 0
    }
}
