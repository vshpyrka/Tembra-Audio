package audio.tembra.ui.effects

import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.ui.theme.TembraIcon

// How the effects' types and choices read and are tagged on a card (feature 013, contracts/effects-ui.md "Copy",
// "Semantics and anchors"; spec FR-011, FR-021, FR-024): the words are `EffectsCopy`'s, the glyphs `TembraIcon`'s, and
// a `choice` is the DSP contract's name in lower camel case, which ends a chip's tag (`effects.chip.0.lowCut`).

/** The glyph on the effect's card and on its row of the picker (spec FR-011, FR-016). */
internal val EffectType.glyph: TembraIcon
    get() = when (this) {
        EffectType.Distortion -> TembraIcon.Bolt
        EffectType.ParametricEq -> TembraIcon.Equalizer
        EffectType.Compressor -> TembraIcon.Compress
        EffectType.Reverb -> TembraIcon.Waves
        EffectType.Delay -> TembraIcon.Repeat
    }

internal val EffectType.label: String
    get() = when (this) {
        EffectType.Distortion -> EffectsCopy.distortion
        EffectType.ParametricEq -> EffectsCopy.parametricEq
        EffectType.Compressor -> EffectsCopy.compressor
        EffectType.Reverb -> EffectsCopy.reverb
        EffectType.Delay -> EffectsCopy.delay
    }

/** The picker's one line saying what the effect does in plain words (spec FR-011). */
internal val EffectType.line: String
    get() = when (this) {
        EffectType.Distortion -> EffectsCopy.distortionLine
        EffectType.ParametricEq -> EffectsCopy.parametricEqLine
        EffectType.Compressor -> EffectsCopy.compressorLine
        EffectType.Reverb -> EffectsCopy.reverbLine
        EffectType.Delay -> EffectsCopy.delayLine
    }

internal val DistortionCharacter.label: String
    get() = when (this) {
        DistortionCharacter.Tube -> EffectsCopy.tube
        DistortionCharacter.Tape -> EffectsCopy.tape
        DistortionCharacter.Clip -> EffectsCopy.clip
    }

internal val DistortionCharacter.choice: String
    get() = when (this) {
        DistortionCharacter.Tube -> "tube"
        DistortionCharacter.Tape -> "tape"
        DistortionCharacter.Clip -> "clip"
    }

internal val EqBandType.label: String
    get() = when (this) {
        EqBandType.LowCut -> EffectsCopy.lowCut
        EqBandType.LowShelf -> EffectsCopy.lowShelf
        EqBandType.Bell -> EffectsCopy.bell
        EqBandType.Notch -> EffectsCopy.notch
        EqBandType.HighShelf -> EffectsCopy.highShelf
        EqBandType.HighCut -> EffectsCopy.highCut
    }

internal val EqBandType.choice: String
    get() = when (this) {
        EqBandType.LowCut -> "lowCut"
        EqBandType.LowShelf -> "lowShelf"
        EqBandType.Bell -> "bell"
        EqBandType.Notch -> "notch"
        EqBandType.HighShelf -> "highShelf"
        EqBandType.HighCut -> "highCut"
    }

internal val EqSlope.label: String
    get() = when (this) {
        EqSlope.Db12 -> EffectsCopy.slope12
        EqSlope.Db24 -> EffectsCopy.slope24
    }

internal val EqSlope.choice: String
    get() = when (this) {
        EqSlope.Db12 -> "db12"
        EqSlope.Db24 -> "db24"
    }

/** A band as a control names it, numbered from 1: "band 3" (spec FR-066: "Track 1, Parametric EQ, band 3"). */
internal fun bandName(band: Int): String = "band ${band + 1}"

/**
 * The equaliser band the card's rows mark and its chips and knobs edit (spec FR-026): the selected one, and the first
 * while the state has selected none, so that a new equaliser's three knobs work at once.
 */
internal val EffectUi.editedBand: Int
    get() = (selectedBand ?: 0).coerceIn(0, EqSettings.BANDS - 1)
