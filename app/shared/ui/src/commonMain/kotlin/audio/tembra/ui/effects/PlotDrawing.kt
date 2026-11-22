package audio.tembra.ui.effects

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.plot.PlotFrame
import audio.tembra.ui.curve.writeTo
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

/*
 * How a plot's frame is drawn (feature 013, contracts/effects-ui.md "Design conformance"; spec FR-022, FR-025, FR-029,
 * FR-032, FR-035, FR-067; research R4). Every function runs in the draw phase with the plot's own canvas and style and
 * allocates nothing: the curves go through the canvas's paths, everything else is lines.
 */

/**
 * The plot's ground: its background, the grid's lines, the stronger line the picture stands on where that is not the
 * bottom edge, and under the square the label of each upright line. A label stands centred under its line inside the
 * box; one that would run into its right neighbour moves left while its line still passes through it and is left out
 * otherwise, so the row never overlaps at any width.
 */
internal fun DrawScope.drawPlotGround(frame: PlotFrame, canvas: PlotCanvas, style: PlotStyle, gridLabels: List<TextLayoutResult>) {
    val plot = canvas.transform
    drawRoundRect(style.background, cornerRadius = style.corner)
    for (index in 0 until frame.gridYCount) {
        val y = crispLine(plot.pixelY(frame.gridY[index]), style.lineWidth)
        drawLine(style.grid, Offset(plot.left, y), Offset(plot.right, y), style.lineWidth)
    }
    for (index in 0 until frame.gridXCount) {
        val x = crispLine(plot.pixelX(frame.gridX[index]), style.lineWidth)
        drawLine(style.grid, Offset(x, plot.top), Offset(x, plot.bottom), style.lineWidth)
    }
    if (frame.baseline > 0f) {
        val y = crispLine(plot.pixelY(frame.baseline), style.lineWidth)
        drawLine(style.baseline, Offset(plot.left, y), Offset(plot.right, y), style.lineWidth)
    }
    val top = plot.bottom + style.labelGap
    var limit = size.width
    for (index in min(frame.gridXCount, gridLabels.size) - 1 downTo 0) {
        val label = gridLabels[index]
        val width = label.size.width.toFloat()
        val line = plot.pixelX(frame.gridX[index])
        val left = min((line - width / 2f).coerceIn(0f, max(0f, size.width - width)), limit - width)
        if (left < 0f || line < left || line > left + width) continue
        drawText(label, color = style.label, topLeft = Offset(left, top))
        limit = left - style.labelGap
    }
}

/**
 * The picture itself, cut off at the unit square: the equaliser's area, the second curve (dashed where it is the
 * diagonal "unchanged"), the bars, the curve and the dashed markers; then the marks that nothing drags, each a small
 * cross.
 */
internal fun DrawScope.drawPlotPicture(frame: PlotFrame, type: EffectType, canvas: PlotCanvas, style: PlotStyle) {
    val plot = canvas.transform
    // A curve along the square's edge and the plain sound's bar on it are drawn whole, wherever the bar's pixels fall.
    val reach = style.barWidth / 2f + 1f
    clipRect(plot.left - reach, plot.top - reach, plot.right + reach, plot.bottom + reach) {
        if (hasArea(type)) drawArea(frame, canvas, style)
        if (frame.curveCount > 1) {
            frame.curves[1].writeTo(canvas.second, plot)
            drawPath(canvas.second, style.reference, style = if (secondIsDiagonal(type)) style.dashedStroke else style.secondStroke)
        }
        drawBars(frame, canvas, style, style.barWidth)
        if (frame.curveCount > 0) {
            frame.curves[0].writeTo(canvas.curve, plot)
            drawPath(canvas.curve, style.curve, style = style.curveStroke)
        }
        for (index in 0 until frame.markerCount) {
            val x = crispLine(plot.pixelX(frame.markers[index]), style.lineWidth)
            drawLine(style.reference, Offset(x, plot.top), Offset(x, plot.bottom), style.lineWidth, pathEffect = style.dash)
        }
    }
    for (index in frame.handleCount until frame.pointCount) {
        val x = crispLine(plot.pixelX(frame.pointX(index)), style.lineWidth)
        val y = crispLine(plot.pixelY(frame.pointY(index)), style.lineWidth)
        drawLine(style.reference, Offset(x - style.markArm, y), Offset(x + style.markArm, y), style.lineWidth)
        drawLine(style.reference, Offset(x, y - style.markArm), Offset(x, y + style.markArm), style.lineWidth)
    }
}

/**
 * What is written on the picture: the marker's label under the square at the marker, and where the picture has two
 * sides "L" above the middle line and "R" below it, at the square's right end.
 */
internal fun DrawScope.drawPlotNotes(
    frame: PlotFrame,
    canvas: PlotCanvas,
    style: PlotStyle,
    markerLabel: TextLayoutResult?,
    above: TextLayoutResult?,
    below: TextLayoutResult?,
) {
    val plot = canvas.transform
    if (markerLabel != null && frame.markerCount > 0) {
        val width = markerLabel.size.width.toFloat()
        val left = (plot.pixelX(frame.markers[0]) - width / 2f).coerceIn(0f, max(0f, size.width - width))
        drawText(markerLabel, color = style.label, topLeft = Offset(left, plot.bottom + style.labelGap))
    }
    if (above != null && below != null && frame.baseline > 0f) {
        val y = plot.pixelY(frame.baseline)
        drawText(above, color = style.label, topLeft = Offset(plot.right - above.size.width, y - style.labelGap - above.size.height))
        drawText(below, color = style.label, topLeft = Offset(plot.right - below.size.width, y + style.labelGap))
    }
}

/** The small picture of a collapsed card's row (spec FR-017): the area, the bars and the curve, nothing else. */
internal fun DrawScope.drawPlotMiniature(frame: PlotFrame, type: EffectType, canvas: PlotCanvas, style: PlotStyle) {
    clipRect {
        if (hasArea(type)) drawArea(frame, canvas, style)
        drawBars(frame, canvas, style, style.miniatureBarWidth)
        if (frame.curveCount > 0) {
            frame.curves[0].writeTo(canvas.curve, canvas.transform)
            drawPath(canvas.curve, style.curve, style = style.miniatureStroke)
        }
    }
}

/** The equaliser's area: its curve closed along the line it stands on. */
private fun DrawScope.drawArea(frame: PlotFrame, canvas: PlotCanvas, style: PlotStyle) {
    val curve = frame.curves[0]
    if (frame.curveCount == 0 || curve.segmentCount == 0) return
    val plot = canvas.transform
    val base = plot.pixelY(frame.baseline)
    curve.writeTo(canvas.area, plot)
    canvas.area.lineTo(plot.pixelX(curve.x(curve.pointCount - 1)), base)
    canvas.area.lineTo(plot.pixelX(curve.x(0)), base)
    canvas.area.close()
    drawPath(canvas.area, style.area)
}

/** The bars, each from the end it stands on to its tip: the plain sound's as a reference, the echoes' as the curve. */
private fun DrawScope.drawBars(frame: PlotFrame, canvas: PlotCanvas, style: PlotStyle, width: Float) {
    val plot = canvas.transform
    for (index in 0 until frame.barCount) {
        val x = crispLine(plot.pixelX(frame.barX(index)), width)
        drawLine(if (index == 0) style.reference else style.curve, Offset(x, plot.pixelY(frame.barBase(index))), Offset(x, plot.pixelY(frame.barTip(index))), width)
    }
}

/**
 * The middle of an upright or level line of [width] whole pixels nearest to [position] whose sides lie on pixel edges:
 * at 1× a line of one pixel centred on a pixel edge would blur into two half-tone columns.
 */
internal fun crispLine(position: Float, width: Float): Float = if (width.roundToInt() % 2 == 0) round(position) else floor(position) + 0.5f

/** The second curve of the distortion and of the compressor is the dashed diagonal; the reverb's and the delay's is a curve of its own. */
private fun secondIsDiagonal(type: EffectType): Boolean = when (type) {
    EffectType.Distortion, EffectType.Compressor -> true
    EffectType.ParametricEq, EffectType.Reverb, EffectType.Delay -> false
}

/** Only the equaliser tints the area between its curve and the line it stands on (spec FR-025). */
private fun hasArea(type: EffectType): Boolean = when (type) {
    EffectType.ParametricEq -> true
    EffectType.Distortion, EffectType.Compressor, EffectType.Reverb, EffectType.Delay -> false
}
