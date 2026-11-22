package audio.tembra.ui.effects

import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.effects.plot.CompressorPlot
import audio.tembra.core.effects.plot.DelayPlot
import audio.tembra.core.effects.plot.DistortionPlot
import audio.tembra.core.effects.plot.EqPlot
import audio.tembra.core.effects.plot.PlotFrame
import audio.tembra.core.effects.plot.ReverbPlot
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature

/*
 * What a plot asks of an effect's settings (feature 013, contracts/effect-dsp.md "Curve"): each question goes to the
 * plot mathematics of the settings' own effect, so the plot itself never asks which effect it draws. An effect of a
 * type this version does not know has no picture (spec FR-038).
 */

/** Fills [into] with the picture of these settings in a project at [tempo] in [signature]. Allocates nothing. */
internal fun EffectSettings.fillPlot(tempo: Tempo, signature: TimeSignature, into: PlotFrame) {
    when (this) {
        is DistortionSettings -> DistortionPlot.fill(this, into)
        is EqSettings -> EqPlot.fill(this, into)
        is CompressorSettings -> CompressorPlot.fill(this, into)
        is ReverbSettings -> ReverbPlot.fill(this, into)
        is DelaySettings -> DelayPlot.fill(this, tempo, signature, into)
        is UnknownEffectSettings -> into.reset()
    }
}

/** The plot in words, for a screen reader (spec FR-066): "Compressor: threshold −18 dB, ratio 4 to 1, knee 6 dB". */
internal fun EffectSettings.describePlot(): String = when (this) {
    is DistortionSettings -> DistortionPlot.describe(this)
    is EqSettings -> EqPlot.describe(this)
    is CompressorSettings -> CompressorPlot.describe(this)
    is ReverbSettings -> ReverbPlot.describe(this)
    is DelaySettings -> DelayPlot.describe(this)
    is UnknownEffectSettings -> ""
}

/** The labels of the frame's upright grid lines, in their order; the same list while the lines stay the same. */
internal fun EffectSettings.plotGridLabels(): List<String> = when (this) {
    is EqSettings -> EqPlot.gridLabels
    is DelaySettings -> DelayPlot.gridLabels(this)
    is DistortionSettings, is CompressorSettings, is ReverbSettings, is UnknownEffectSettings -> emptyList()
}

/** The label of the frame's dashed marker: the reverb's pre-delay, "20 ms". Null for a plot without one. */
internal fun EffectSettings.plotMarkerLabel(): String? = when (this) {
    is ReverbSettings -> ReverbPlot.markerLabel(this)
    is DistortionSettings, is EqSettings, is CompressorSettings, is DelaySettings, is UnknownEffectSettings -> null
}

/** Whether the picture is divided by a middle line with the left side above it and the right below: a delay's ping-pong. */
internal fun EffectSettings.plotHasSides(): Boolean = when (this) {
    is DelaySettings -> pingPong
    is DistortionSettings, is EqSettings, is CompressorSettings, is ReverbSettings, is UnknownEffectSettings -> false
}
