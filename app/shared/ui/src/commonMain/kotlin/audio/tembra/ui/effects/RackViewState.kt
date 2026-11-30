package audio.tembra.ui.effects

import audio.tembra.core.effects.EffectId
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf

/**
 * What one rack's screen remembers beside the document (feature 013, data-model.md §4, §7, §9; spec FR-007): which
 * cards are open, the selected band of each equaliser and how far the rack's screen is scrolled. Kept per rack by
 * [RackViewStore] while the project is open and never saved. Immutable: every change is one of the transitions below,
 * which return the next state.
 *
 * [openOrder] is this type's one addition to the data model's three fields: the open cards from the earliest opened to
 * the latest, so that a layout which allows one open card can keep the latest ([keepingLatest]). The transitions keep
 * it in step with [openCards]; change the two through them, never through `copy`.
 */
data class RackViewState(
    val openCards: PersistentSet<EffectId> = persistentSetOf(),
    val selectedBands: PersistentMap<EffectId, Int> = persistentMapOf(),
    /** The scroll offset of the rack's screen in pixels, restored when the screen is shown again without a door (spec FR-007). */
    val scroll: Int = 0,
    val openOrder: PersistentList<EffectId> = persistentListOf(),
) {
    /**
     * The card of [id] open and the latest opened: a newly added card, or a collapsed one whose header was tapped.
     * Where [singleOpen] holds (`RackLayout.singleOpen`, spec FR-017) every other card collapses.
     */
    fun opened(id: EffectId, singleOpen: Boolean): RackViewState = when {
        singleOpen -> copy(openCards = persistentSetOf(id), openOrder = persistentListOf(id))
        else -> copy(openCards = openCards.adding(id), openOrder = openOrder.removing(id).adding(id))
    }

    /** A tap on the header of [id]: an open card collapses, a collapsed one opens as [opened] says. */
    fun toggled(id: EffectId, singleOpen: Boolean): RackViewState = when (id) {
        in openCards -> copy(openCards = openCards.removing(id), openOrder = openOrder.removing(id))
        else -> opened(id, singleOpen)
    }

    /** The equaliser [id] with its band [band] (from 0) selected; kept while its card is collapsed. */
    fun withBand(id: EffectId, band: Int): RackViewState = copy(selectedBands = selectedBands.putting(id, band))

    /** Without anything remembered for [id], an effect that left the rack. */
    fun forgetting(id: EffectId): RackViewState = copy(
        openCards = openCards.removing(id),
        selectedBands = selectedBands.removing(id),
        openOrder = openOrder.removing(id),
    )

    /**
     * For a layout that allows one open card (contracts/effects-ui.md "Layout rules"): only the latest opened of the
     * open cards stays open. A state with one open card or none is returned as it is.
     */
    fun keepingLatest(): RackViewState {
        if (openCards.size <= 1) return this
        val latest = openOrder.lastOrNull { it in openCards } ?: openCards.last()
        return copy(openCards = persistentSetOf(latest), openOrder = persistentListOf(latest))
    }
}
