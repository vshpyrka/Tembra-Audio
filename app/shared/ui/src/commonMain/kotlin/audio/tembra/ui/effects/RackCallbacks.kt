package audio.tembra.ui.effects

import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.project.MoveDirection
import kotlinx.collections.immutable.PersistentSet

/**
 * A rack's intents as plain functions (feature 013, data-model.md §4; Constitution II), built once by the rack's
 * owner and handed to the section, its cards and their controls; [None] for previews and tests.
 */
data class RackCallbacks(
    /** The picker's choice: that effect at the end of the rack, on, at its defaults, its card open (spec FR-011). */
    val onAdd: (type: EffectType) -> Unit,
    /** The card menu's "Remove": at once, answered by a message with Undo (spec FR-012). */
    val onRemove: (id: EffectId) -> Unit,
    val onMove: (id: EffectId, direction: MoveDirection) -> Unit,
    /** A card's switch and the rack's (spec FR-013). */
    val onEffectOn: (id: EffectId, on: Boolean) -> Unit,
    val onRackOn: (on: Boolean) -> Unit,
    /** One step of a continuous gesture on a knob; the steps up to [onSettled] or [onStepSettled] are one undo step (spec FR-014). */
    val onAdjust: (id: EffectId, settings: EffectSettings) -> Unit,
    /**
     * One step of a continuous gesture on a plot's handle, as [onAdjust], with the settings the hand moved from where
     * they were seen ([moved]): a handle is taken with its other setting as its curve shows it, so only the plot knows
     * which of the two the hand changed (feature 015, spec FR-041; contracts/document-and-session.md §5 rule 7).
     */
    val onHandle: (id: EffectId, settings: EffectSettings, moved: PersistentSet<SettingKey>) -> Unit,
    /**
     * A knob reported the value its setting holds already: a double tap or Home on one whose stored value is its
     * default. A step of the gesture as [onAdjust]; it hands the setting over where its curve held the knob elsewhere
     * (feature 015, spec FR-041).
     */
    val onReturn: (id: EffectId, key: SettingKey) -> Unit,
    /** A choice that is an undo step by itself: a chip, a band's switch. */
    val onChoose: (id: EffectId, settings: EffectSettings) -> Unit,
    /**
     * A plot handle's double tap or Home: its settings at their defaults, an undo step by itself as [onChoose], with
     * the settings the handle took from where they were seen, which are handed over (feature 015, spec FR-041).
     */
    val onHome: (id: EffectId, settings: EffectSettings, moved: PersistentSet<SettingKey>) -> Unit,
    /** A drag released or a double tap done: the undo step of [onAdjust] closes now. */
    val onSettled: () -> Unit,
    /** A key or wheel step done: the undo step closes 500 ms after the last one, so a run of steps is one (spec FR-014). */
    val onStepSettled: () -> Unit,
    /** A preset chosen by its name in the card's menu (spec FR-061). */
    val onPreset: (id: EffectId, preset: String) -> Unit,
    /** The card menu's "Reset to default": every setting of the effect at once (spec FR-012). */
    val onReset: (id: EffectId) -> Unit,
    /** A tap on a card's header outside its switch and its menu (spec FR-017). */
    val onToggleCard: (id: EffectId) -> Unit,
    /** An equaliser's band selected, from 0, by its node or its row. */
    val onSelectBand: (id: EffectId, band: Int) -> Unit,
    /** The section header's history buttons (spec FR-015). */
    val onUndo: () -> Unit,
    val onRedo: () -> Unit,
    /** A knob or a handle pressed (true) and let go (false): while one is held a plot follows its settings without a glide. */
    val onHeld: (held: Boolean) -> Unit,
) {
    companion object {
        val None = RackCallbacks(
            onAdd = {}, onRemove = {}, onMove = { _, _ -> }, onEffectOn = { _, _ -> }, onRackOn = {},
            onAdjust = { _, _ -> }, onHandle = { _, _, _ -> }, onReturn = { _, _ -> }, onChoose = { _, _ -> }, onHome = { _, _, _ -> },
            onSettled = {}, onStepSettled = {},
            onPreset = { _, _ -> }, onReset = {}, onToggleCard = {}, onSelectBand = { _, _ -> },
            onUndo = {}, onRedo = {}, onHeld = {},
        )
    }
}
