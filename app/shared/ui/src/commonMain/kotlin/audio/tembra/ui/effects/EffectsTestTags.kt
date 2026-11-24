package audio.tembra.ui.effects

import audio.tembra.ui.perf.PerfAnchors

/**
 * Every `testTag` of the effects (feature 013, contracts/effects-ui.md "Semantics and anchors"), dotted like
 * `MixerTestTags`. Each is a journey anchor of [PerfAnchors]. A card's tags carry its place in the rack from 0
 * (`effects.card.on.0` is the first card's switch) and a band's tags the band from 0; `type` is the effect type's wire
 * name, and `handle`, `setting` and `choice` are the DSP contract's names in lower camel case
 * (contracts/effect-dsp.md), so `effects.knob.0.drive` is the first card's Drive knob. The tags are also the controls'
 * focus identities, unique within Timeline.
 */
object EffectsTestTags {
    /** "Effects" in a track's menu, beside `timeline.track.menu.settings` (spec FR-057). */
    const val TRACK_MENU_EFFECTS = PerfAnchors.TIMELINE_TRACK_EFFECTS

    /** The master strip's "FX" button (spec FR-059). */
    const val MASTER_FX = PerfAnchors.MIXER_MASTER_FX

    /** The section's header, on the settings screen, in the inline row and on the master's screen. */
    const val SECTION = PerfAnchors.EFFECTS_SECTION
    const val RACK_ON = PerfAnchors.EFFECTS_RACK_ON
    const val UNDO = PerfAnchors.EFFECTS_UNDO
    const val REDO = PerfAnchors.EFFECTS_REDO
    const val ADD = PerfAnchors.EFFECTS_ADD

    /** The master effects screen's root and its back button (spec FR-004, FR-060). */
    const val MASTER_SCREEN = PerfAnchors.MASTER_EFFECTS_ROOT
    const val MASTER_CLOSE = PerfAnchors.MASTER_EFFECTS_CLOSE

    /** The master effects screen's title, "Master": a plain tag, as `trackSettings.title` is, and no journey's anchor. */
    const val MASTER_TITLE = "masterEffects.title"

    // The rows of a card's menu: the `entry` of [menuEntry] (spec FR-012).
    const val ENTRY_PRESETS = "presets"
    const val ENTRY_MOVE_UP = "moveUp"
    const val ENTRY_MOVE_DOWN = "moveDown"
    const val ENTRY_RESET = "reset"
    const val ENTRY_REMOVE = "remove"

    /** The picker's row of one effect type: `effects.picker.distortion`. */
    fun picker(type: String): String = PerfAnchors.effectsPicker(type)

    fun card(index: Int): String = PerfAnchors.effectsCard(index)

    /** The card's header row, which opens and collapses it; a heading for screen readers. */
    fun cardHeader(index: Int): String = PerfAnchors.effectsCardHeader(index)

    /**
     * The small picture of the curve in a collapsed card's row, where the row shows it: a plain tag, as
     * [MASTER_TITLE] is, and no journey's anchor.
     */
    fun cardPicture(index: Int): String = "effects.card.picture.$index"

    /** The effect's own switch. */
    fun cardOn(index: Int): String = PerfAnchors.effectsCardOn(index)

    /** The button that opens the card's menu; the open menu's rows are [menuEntry]. */
    fun cardMenu(index: Int): String = PerfAnchors.effectsCardMenu(index)
    fun menuEntry(index: Int, entry: String): String = PerfAnchors.effectsCardMenuEntry(index, entry)

    /** The list "Presets" opens in the menu's place, and its row of the type's preset [preset], from 0 ("Default"). */
    fun cardPresets(index: Int): String = cardPreset(index, 0).substringBeforeLast('.')
    fun cardPreset(index: Int, preset: Int): String = PerfAnchors.effectsCardPreset(index, preset)

    fun plot(index: Int): String = PerfAnchors.effectsPlot(index)
    fun handle(index: Int, handle: String): String = PerfAnchors.effectsHandle(index, handle)
    fun knob(index: Int, setting: String): String = PerfAnchors.effectsKnob(index, setting)
    fun chip(index: Int, choice: String): String = PerfAnchors.effectsChip(index, choice)

    /** An equaliser band's row under the plot, and that band's switch. */
    fun band(index: Int, band: Int): String = PerfAnchors.effectsBand(index, band)
    fun bandOn(index: Int, band: Int): String = PerfAnchors.effectsBandOn(index, band)

    /** A compressor's gain-reduction meter. */
    fun reduction(index: Int): String = PerfAnchors.effectsReduction(index)
}
