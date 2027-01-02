package audio.tembra.ui.timeline.components

import audio.tembra.core.project.InstrumentLabel
import audio.tembra.ui.theme.TembraIcon

/**
 * The tintable 24 dp glyph each instrument label shows beside its text in [InstrumentLabelMenu] and [InstrumentChip].
 * All twelve labels carry a solid tintable icon (`ic_label_*_24.xml`, traced from the approved artwork).
 */
internal object InstrumentGlyphs {
    fun of(label: InstrumentLabel): TembraIcon = when (label) {
        InstrumentLabel.Vocals -> TembraIcon.LabelVocals
        InstrumentLabel.Guitar -> TembraIcon.LabelGuitar
        InstrumentLabel.Bass -> TembraIcon.LabelBass
        InstrumentLabel.Drums -> TembraIcon.LabelDrums
        InstrumentLabel.Percussion -> TembraIcon.LabelPercussion
        InstrumentLabel.Keys -> TembraIcon.LabelKeys
        InstrumentLabel.Synth -> TembraIcon.LabelSynth
        InstrumentLabel.Strings -> TembraIcon.LabelStrings
        InstrumentLabel.Brass -> TembraIcon.LabelBrass
        InstrumentLabel.Woodwind -> TembraIcon.LabelWoodwind
        InstrumentLabel.Loops -> TembraIcon.LabelLoops
        InstrumentLabel.Other -> TembraIcon.LabelOther
    }
}
