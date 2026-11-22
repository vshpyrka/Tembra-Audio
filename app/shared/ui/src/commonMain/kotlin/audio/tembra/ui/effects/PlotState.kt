package audio.tembra.ui.effects

import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.plot.PlotFrame
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.curve.CurveGlide
import audio.tembra.ui.theme.TembraMotion

/**
 * What one plot keeps between its frames (feature 013, research R4): the canvas it draws with, the glide whose frame it
 * draws, and the frame of the settings it was last shown. Plain fields, not snapshot state: the plot writes them from
 * its effects and reads them while it is laid out and drawn, on the main thread; what redraws the plot is the glide.
 */
internal class PlotState(motion: TembraMotion) {
    val canvas = PlotCanvas()
    val glide = CurveGlide(motion)

    /** The frame of the settings last shown: scratch, filled in place. */
    private val target = PlotFrame()
    private var shown: EffectSettings? = null
    private var shownTempo = Tempo.Default
    private var shownSignature = TimeSignature.Default

    /**
     * Makes [settings] in a project at [tempo] in [signature] the picture; nothing happens while they are the ones on
     * show. Called after each composition, before the plot is laid out and drawn.
     */
    fun show(settings: EffectSettings, tempo: Tempo, signature: TimeSignature) {
        if (settings == shown && tempo == shownTempo && signature == shownSignature) return
        shown = settings
        shownTempo = tempo
        shownSignature = signature
        settings.fillPlot(tempo, signature, target)
        glide.snapTo(target)
    }
}
