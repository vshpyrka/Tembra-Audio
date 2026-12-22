package audio.tembra.ui.pads

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.ui.perf.PerfAnchors

/**
 * Every `testTag` of the sequencer (feature 014, contracts/pads-ui.md §9), dotted like the other screens' tags. Each is
 * a journey anchor of [PerfAnchors]. A sound's tags carry its wire name (`pads.sound.kick`, `pads.step.closedHat.4`), a
 * step's its place in the bar on show from 0. The tags are also the controls' focus identities, unique within Pads.
 */
object PadsTestTags {
    const val ROOT = PerfAnchors.PADS_ROOT

    // Without a pattern.
    const val EMPTY = "pads.empty"
    const val OPEN_PROJECTS = PerfAnchors.PADS_OPEN_PROJECTS
    const val ADD_DRUM_TRACK = PerfAnchors.PADS_ADD_DRUM_TRACK
    const val ADD_PATTERN = PerfAnchors.PADS_ADD_PATTERN

    // The toolbar.
    const val TOOLBAR = "pads.toolbar"
    const val PICKER = PerfAnchors.PADS_PICKER
    const val PICKER_ADD = PerfAnchors.PADS_PICKER_ADD
    const val PICKER_DUPLICATE = PerfAnchors.PADS_PICKER_DUPLICATE
    const val UNDO = PerfAnchors.PADS_UNDO
    const val REDO = PerfAnchors.PADS_REDO
    const val TEMPO = PerfAnchors.PADS_TEMPO
    const val OVERFLOW = PerfAnchors.PADS_OVERFLOW
    fun pickerEntry(index: Int): String = PerfAnchors.padsPickerEntry(index)

    /** The picker's list, and the heading of the [index]th drum track in it, from 0: only with more than one drum track. */
    const val PICKER_MENU = "pads.pickerMenu"
    fun pickerTrack(index: Int): String = "pads.picker.track.$index"

    // The controls row, and what the overflow holds of it: the menu, an entry by its control's id, the sheet of one.
    const val CONTROLS = "pads.controls"
    const val OVERFLOW_MENU = "pads.overflow"
    const val OVERFLOW_SHEET = "pads.overflowSheet"
    const val OVERFLOW_SHEET_TITLE = "pads.overflowSheet.title"
    fun overflowEntry(id: String): String = "$OVERFLOW_MENU.$id"
    /** The place of the control [id] in the controls row, as its overflow entry names it. */
    fun control(id: String): String = "pads.control.$id"

    // The controls.
    const val KIT = PerfAnchors.PADS_KIT

    /** The kit picker's list; its rows are [kitEntry], and `pads.kit.unknown` for a kit this version does not know. */
    const val KIT_MENU = "pads.kitMenu"

    /** The mode switch; its segments are [MODE_STEPS] and [MODE_LEVEL]. */
    const val MODE = "pads.mode"
    const val MODE_STEPS = PerfAnchors.PADS_MODE_STEPS
    const val MODE_LEVEL = PerfAnchors.PADS_MODE_LEVEL
    const val LOOP = PerfAnchors.PADS_LOOP
    /** The `Repeat` glyph beside the Loop switch. */
    const val LOOP_GLYPH = "$LOOP.glyph"
    const val FOLLOW = PerfAnchors.PADS_FOLLOW
    const val SWING = PerfAnchors.PADS_SWING
    const val LENGTH = PerfAnchors.PADS_LENGTH
    const val BEATS = PerfAnchors.PADS_BEATS
    /** The menu "Beats" opens; its rows are [beat]. */
    const val BEATS_MENU = "pads.beatsMenu"
    const val CLEAR = PerfAnchors.PADS_CLEAR
    const val PLACEMENT = PerfAnchors.PADS_PLACEMENT
    const val PLACEMENT_SHORTER = PerfAnchors.PADS_PLACEMENT_SHORTER
    const val PLACEMENT_LONGER = PerfAnchors.PADS_PLACEMENT_LONGER
    fun kitEntry(kit: DrumKit): String = PerfAnchors.padsKitEntry(kit.wireName)
    fun lengthEntry(bars: Int): String = PerfAnchors.padsLengthEntry(bars)
    fun beat(index: Int): String = PerfAnchors.padsBeat(index)
    /** The chip of [bar], from 0, and its drawn surface, which carries the sounding bar's outline. */
    fun bar(bar: Int): String = PerfAnchors.padsBar(bar)
    fun barSurface(bar: Int): String = "${bar(bar)}.surface"
    const val BARS = "pads.bars"

    /** The pattern length's list; its rows are [lengthEntry]. */
    const val LENGTH_MENU = "pads.lengthMenu"

    // The two forms, and the grid form's header row, its beats' numbers from 0 and its rows.
    const val FORM_FOCUS = "pads.form.focus"
    const val FORM_GRID = "pads.form.grid"
    const val GRID_HEADER = "pads.grid.header"
    const val GRID_ROWS = "pads.grid.rows"
    fun gridBeat(beat: Int): String = "$GRID_HEADER.$beat"

    // The sounds.
    const val SOUNDS = "pads.sounds"
    /** The selected sound's name above its steps in the focus form. */
    const val SOUND_NAME = "pads.sound.name"
    fun sound(sound: DrumSound): String = PerfAnchors.padsSound(sound.wireName)
    fun soundMute(sound: DrumSound): String = PerfAnchors.padsSoundMute(sound.wireName)
    fun soundSolo(sound: DrumSound): String = PerfAnchors.padsSoundSolo(sound.wireName)
    fun soundLevel(sound: DrumSound): String = PerfAnchors.padsSoundLevel(sound.wireName)
    fun soundMenu(sound: DrumSound): String = PerfAnchors.padsSoundMenu(sound.wireName)
    fun soundMenuEntry(sound: DrumSound, entry: String): String = PerfAnchors.padsSoundMenuEntry(sound.wireName, entry)

    /** A sound menu's list, and the sheet its "Level…" opens. */
    fun soundMenuList(sound: DrumSound): String = "pads.soundMenu.${sound.wireName}"
    const val SOUND_SHEET = "pads.soundSheet"
    const val SOUND_SHEET_TITLE = "pads.soundSheet.title"

    /** The place for a sound's controls in its row of the grid form. */
    fun soundControls(sound: DrumSound): String = "pads.sound.controls.${sound.wireName}"

    // The overview and the steps.
    const val OVERVIEW = PerfAnchors.PADS_OVERVIEW
    const val STEPS = PerfAnchors.PADS_STEPS
    fun step(sound: DrumSound, step: Int): String = PerfAnchors.padsStep(sound.wireName, step)

    /** The level menu's list; its rows are [stepMenuEntry]. */
    const val STEP_MENU = "pads.step.menu"
    fun stepMenuEntry(entry: String): String = PerfAnchors.padsStepMenuEntry(entry)

    const val SNACKBAR = "pads.snackbar"
}
