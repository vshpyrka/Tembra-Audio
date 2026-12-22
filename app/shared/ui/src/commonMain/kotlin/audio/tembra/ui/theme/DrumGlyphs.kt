package audio.tembra.ui.theme

import audio.tembra.core.drums.DrumSound

/**
 * A drum sound's glyph (feature 014, data-model §6): the eight hand-drawn glyphs of `tools/make-drum-glyphs.py`, one
 * for each sound of a kit, shown on the sound's pad and its row.
 */
internal val DrumSound.icon: TembraIcon
    get() = when (this) {
        DrumSound.Kick -> TembraIcon.DrumKick
        DrumSound.Snare -> TembraIcon.DrumSnare
        DrumSound.Clap -> TembraIcon.DrumClap
        DrumSound.ClosedHat -> TembraIcon.DrumClosedHat
        DrumSound.OpenHat -> TembraIcon.DrumOpenHat
        DrumSound.LowTom -> TembraIcon.DrumLowTom
        DrumSound.HighTom -> TembraIcon.DrumHighTom
        DrumSound.Crash -> TembraIcon.DrumCrash
    }
