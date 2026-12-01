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
import audio.tembra.core.effects.plot.PlotHandle
import audio.tembra.core.effects.plot.ReverbPlot
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature

/*
 * What a plot asks of an effect's settings (feature 013, contracts/effect-dsp.md "Curve", "Handles"): each question goes
 * to the plot mathematics of the settings' own effect, so the plot itself never asks which effect it draws. An effect
 * of a type this version does not know has no picture and no handles (spec FR-038).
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

/** The plot's handles for these settings in a project in [signature], in the DSP contract's order; the same instances while nothing about them changes. */
internal fun EffectSettings.plotHandles(signature: TimeSignature): List<PlotHandle> = when (this) {
    is DistortionSettings -> DistortionPlot.handles(this)
    is EqSettings -> EqPlot.handles(this)
    is CompressorSettings -> CompressorPlot.handles(this)
    is ReverbSettings -> ReverbPlot.handles(this)
    is DelaySettings -> DelayPlot.handles(this, signature)
    is UnknownEffectSettings -> emptyList()
}

/**
 * These settings after [handle] was dragged to ([x], [y]) of the plot's unit square, in a drag that took the handle
 * while the effect held the settings [pressed] and the handle stood at the height [pressedY]. A handle whose place is
 * its value reads the position alone; the distortion's reads how far the finger has gone from the press, since its
 * place on the curve does not tell every Drive apart (contracts/effect-dsp.md "Distortion": Handle).
 */
internal fun EffectSettings.dragged(handle: PlotHandle, x: Float, y: Float, signature: TimeSignature, pressed: EffectSettings, pressedY: Float): EffectSettings = when (this) {
    is DistortionSettings -> DistortionPlot.drag(this, handle, pressedDrive = (pressed as? DistortionSettings)?.drive ?: drive, pressedY = pressedY, y = y)
    is EqSettings -> EqPlot.drag(this, handle, x, y)
    is CompressorSettings -> CompressorPlot.drag(this, handle, x, y)
    is ReverbSettings -> ReverbPlot.drag(this, handle, x, y)
    is DelaySettings -> DelayPlot.drag(this, handle, x, y, signature)
    is UnknownEffectSettings -> this
}

/** These settings after [handle] moved by [dx] steps of an arrow key or a wheel notch to the right and [dy] up (spec FR-019). */
internal fun EffectSettings.stepped(handle: PlotHandle, dx: Int, dy: Int): EffectSettings = when (this) {
    is DistortionSettings -> DistortionPlot.step(this, handle, dx, dy)
    is EqSettings -> EqPlot.step(this, handle, dx, dy)
    is CompressorSettings -> CompressorPlot.step(this, handle, dx, dy)
    is ReverbSettings -> ReverbPlot.step(this, handle, dx, dy)
    is DelaySettings -> DelayPlot.step(this, handle, dx, dy)
    is UnknownEffectSettings -> this
}

/** As [stepped], by pages (Page Up, Page Down). */
internal fun EffectSettings.paged(handle: PlotHandle, dx: Int, dy: Int): EffectSettings = when (this) {
    is DistortionSettings -> DistortionPlot.page(this, handle, dx, dy)
    is EqSettings -> EqPlot.page(this, handle, dx, dy)
    is CompressorSettings -> CompressorPlot.page(this, handle, dx, dy)
    is ReverbSettings -> ReverbPlot.page(this, handle, dx, dy)
    is DelaySettings -> DelayPlot.page(this, handle, dx, dy)
    is UnknownEffectSettings -> this
}

/**
 * These settings with what [handle] sets back at its default: a double tap on the handle and Home (spec FR-020). An
 * equaliser's node returns its band's gain to 0 dB and keeps its frequency (spec FR-027); the first echo of a delay in
 * time with the project returns to the default note value.
 */
internal fun EffectSettings.homed(handle: PlotHandle): EffectSettings = when (this) {
    is EqSettings -> handle.vertical?.let { it.withValue(this, it.default) } ?: this
    is DelaySettings -> if (sync && handle.id == DelayPlot.TIME) copy(note = DefaultDelay.note, mix = DelaySettings.Mix.default) else atDefaults(handle)
    is DistortionSettings, is CompressorSettings, is ReverbSettings -> atDefaults(handle)
    is UnknownEffectSettings -> this
}

/** What [handle] reads beside it and says as its state: "3.2 kHz · +4.2dB", "−18.0dB", "1/4 · 30 %". */
internal fun EffectSettings.handleReadout(handle: PlotHandle): String = when (this) {
    is DistortionSettings -> DistortionPlot.readout(this, handle)
    is EqSettings -> EqPlot.readout(this, handle)
    is CompressorSettings -> CompressorPlot.readout(this, handle)
    is ReverbSettings -> ReverbPlot.readout(this, handle)
    is DelaySettings -> DelayPlot.readout(this, handle)
    is UnknownEffectSettings -> ""
}

/** What [handle] says as its state to a screen reader (spec FR-066): its readout in words, "3.2 kHz, +4.2 dB", "−18 dB", "4 to 1", "1/4, 30 %". */
internal fun EffectSettings.handleWords(handle: PlotHandle): String = when (this) {
    is DistortionSettings -> DistortionPlot.words(this, handle)
    is EqSettings -> EqPlot.words(this, handle)
    is CompressorSettings -> CompressorPlot.words(this, handle)
    is ReverbSettings -> ReverbPlot.words(this, handle)
    is DelaySettings -> DelayPlot.words(this, handle)
    is UnknownEffectSettings -> ""
}

/**
 * What the handle at [index] of the plot's handles is called after its owner and its effect (spec FR-066): "band 3" for
 * an equaliser's node, otherwise the setting it moves, "Threshold"; a handle with two settings is called by the one it
 * moves sideways and offers the other as two actions.
 */
internal fun EffectSettings.handleName(handle: PlotHandle, index: Int): String = when (this) {
    is EqSettings -> EffectsCopy.bandName(index + 1)
    is DistortionSettings, is CompressorSettings, is ReverbSettings, is DelaySettings, is UnknownEffectSettings ->
        (handle.horizontal ?: handle.vertical)?.name ?: handle.id
}

/**
 * How high the handle at [index] of the plot's [count] handles lies among them, from 1 for the lowest: of two handles
 * whose touch boxes overlap, the upper one takes the finger. It is the one whose drag takes it away from the other.
 * Later handles lie over earlier ones (the reverb's ring start over its marker, which it leaves when Mix falls), except
 * that the compressor's Threshold lies over its Ratio, whose own way up and down never parts them near 0 dB, that the
 * equaliser's [selectedBand] lies over every other node, and that the reverb's marker lies under both of its others:
 * its own way is sideways with its marker, which carries the ring's start and the ring's end along, so it can leave
 * neither, while the ring's end beside the marker's foot leaves by its own way along the baseline.
 */
internal fun EffectSettings.handleRank(index: Int, count: Int, selectedBand: Int?): Int = when (this) {
    is CompressorSettings -> count - index
    is EqSettings -> if (index == selectedBand) count + 1 else index + 1
    is ReverbSettings -> when (index) {
        REVERB_RING_END -> 2
        REVERB_MARKER -> 1
        else -> index + 1
    }
    is DistortionSettings, is DelaySettings, is UnknownEffectSettings -> index + 1
}

/** The places of the reverb's ring end and of its marker among its plot's handles (contracts/effect-dsp.md "Reverb": Handles). */
private const val REVERB_RING_END = 0
private const val REVERB_MARKER = 1

/** What a pointer over the plot at ([x], [y]) of its unit square reads (spec FR-046): "1 kHz · +6.0dB", "In −18.0dB · Out −13.5dB". */
internal fun EffectSettings.hoverReadout(x: Float, y: Float): String = when (this) {
    is DistortionSettings -> DistortionPlot.hover(x, y)
    is EqSettings -> EqPlot.hover(x, y)
    is CompressorSettings -> CompressorPlot.hover(x, y)
    is ReverbSettings -> ReverbPlot.hover(x, y)
    is DelaySettings -> DelayPlot.hover(this, x, y)
    is UnknownEffectSettings -> ""
}

/**
 * These settings with the effect doing nothing to the sound: the plain shape an opening card draws its curve in from
 * (spec FR-045), which is the diagonal, the flat line, no ring, no echoes. The handles stand where they would for it.
 */
internal fun EffectSettings.plainShape(): EffectSettings = when (this) {
    is DistortionSettings -> copy(drive = 0f)
    is EqSettings -> {
        var flat: EqSettings = this
        for (band in bands.indices) flat = flat.withBand(band) { it.copy(on = false) }
        flat
    }
    is CompressorSettings -> copy(ratio = CompressorSettings.Ratio.range.start, makeupDb = 0f)
    is ReverbSettings -> copy(mix = 0f)
    is DelaySettings -> copy(mix = 0f)
    is UnknownEffectSettings -> this
}

/** These settings with both of [handle]'s settings at their defaults. */
private fun EffectSettings.atDefaults(handle: PlotHandle): EffectSettings {
    var next = this
    handle.horizontal?.let { next = it.withValue(next, it.default) }
    handle.vertical?.let { next = it.withValue(next, it.default) }
    return next
}

private val DefaultDelay = DelaySettings()
