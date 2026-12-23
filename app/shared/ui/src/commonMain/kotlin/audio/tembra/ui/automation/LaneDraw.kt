package audio.tembra.ui.automation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.project.Beats
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.curve.CurveHandleStyle
import audio.tembra.ui.curve.PlotTransform
import audio.tembra.ui.curve.curveHandleStyle
import audio.tembra.ui.curve.drawCurveHandle
import audio.tembra.ui.curve.writeTo
import audio.tembra.ui.effects.PlotCanvas
import audio.tembra.ui.effects.PlotDefaults
import audio.tembra.ui.effects.crispLine
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/*
 * How a lane is drawn (feature 015, contracts/automation-ui.md §3; spec FR-013 to FR-015, FR-023; research R22). The
 * geometry is a plain holder ([LaneFrame]) that the curve toolkit fills: the part of the line in view is written into a
 * reused `MutableCurve` in the lane's pixels and drawn through `CurvePath`, a selected point is the toolkit's handle.
 * Every function of the draw phase allocates nothing.
 */

/**
 * The geometry of one lane, in pixels (feature 015, contracts/automation-ui.md §3; spec FR-015, SC-014): where the
 * setting's travel lies in the lane, the part of its line that is in view, the area the tint fills and the places of
 * the points in view. Remembered by the lane, [measure]d when the lane is laid out and written ([write]) when its line,
 * the view or its size has changed: by the lane's draw block, and by its pointer handler at a touch, which measures
 * against the same curve. A plain holder for the main thread; nothing here allocates once its storage has grown.
 *
 * [curve] and [area] are kept in the lane's own pixels with `x` from the lane's left edge and `y` UP from its foot, as
 * a plot's `y` grows upwards, so that a distance measured on them is a distance on the screen; [pixels] writes such a
 * curve to a path as it is.
 */
internal class LaneFrame {
    /** The lane's whole width, and its height less the inset above the highest value and under the lowest (spec FR-013). */
    val plot = PlotTransform()

    /** A unit square of one pixel standing on the lane's bottom left corner: a curve in the lane's pixels is written as it is. */
    val pixels = PlotTransform()

    /** The part of the line in view; a setting without a curve is the level line at its value. */
    val curve = MutableCurve()

    /** [curve] closed to the line its tint stands on: the lane's foot, or the default's line for a centred setting (spec FR-014). */
    val area = MutableCurve()

    /** The stretches that reach into the view, before they are cut at the lane's edges. */
    private val whole = MutableCurve()

    /** The part in view of the stretch a pass is writing ([writeStretch]), in the lane's pixels as [curve] is. */
    val stretch = MutableCurve()

    /** Where the stretch that is being written begins and ends on the screen; [stretchTo] is not right of [stretchFrom] while there is none. */
    var stretchFrom: Float = 0f
        private set
    var stretchTo: Float = 0f
        private set

    /** A draw since the pass began showed what it wrote, and the lane has not yet drawn the pass's end. */
    private var inPass = false

    var width: Float = 0f
        private set
    var height: Float = 0f
        private set

    /** How far beyond the lane's edges a point still counts as in view: a touch's reach. */
    private var margin = 0f

    /** The place on the curve of the first point in view, and how many are in view. */
    var firstPoint: Int = 0
        private set
    var pointCount: Int = 0
        private set

    /**
     * The places of the points in view on the screen, `x` then `y` for each: what the discs are drawn from, in one
     * call that takes the whole array. Its storage only grows, so what it holds beyond the points in view stands far
     * out of view ([OUT_OF_VIEW]), where nothing is drawn.
     */
    var places: FloatArray = FloatArray(0)
        private set

    /** The row of the default's line on the screen. */
    var defaultRow: Float = 0f
        private set

    private var written = false
    private var lastCurve: AutomationCurve? = null
    private var lastPlain = Float.NaN
    private var lastScale: SettingScale? = null
    private var lastViewport: TimelineViewport? = null

    /** How many points the line last drawn had. */
    private var drawnCount = NOTHING_DRAWN

    /** The lane's size, the [inset] of its travel and the [margin] of a touch's reach, all in pixels. */
    fun measure(width: Float, height: Float, inset: Float, margin: Float) {
        if (width == this.width && height == this.height && inset == plot.top && margin == this.margin) return
        this.width = width
        this.height = height
        this.margin = margin
        plot.set(width, height, paddingTop = inset, paddingBottom = inset)
        pixels.set(1f, height, paddingTop = height - 1f)
        written = false
    }

    /** The row of the screen at the [travel] of the setting's control: 0 at its lowest value, 1 at its highest. */
    fun rowOf(travel: Float): Float = plot.pixelY(travel)

    /** The place on the screen of the point in view at [index], counted from [firstPoint]. */
    fun pointX(index: Int): Float = places[index * 2]

    fun pointY(index: Int): Float = places[index * 2 + 1]

    /** A row of the screen as a height above the lane's foot, which is what [curve] is kept in, and back. */
    fun flipped(row: Float): Float = height - row

    /** Whether [line] has more points than the line last drawn: a point was added, and its draw is the one to measure. */
    fun gains(line: AutomationCurve?): Boolean = drawnCount != NOTHING_DRAWN && (line?.points?.size ?: 0) > drawnCount

    /** [line] has been drawn. */
    fun drawn(line: AutomationCurve?) {
        drawnCount = line?.points?.size ?: 0
    }

    /**
     * Writes the part in view of the stretch a pass is writing (spec FR-035): [count] samples of [source], each a place
     * in beats and a travel, joined by straight lines into [stretch], and the span of the whole stretch on the screen
     * ([stretchFrom], [stretchTo]). The samples stand in the order of their places, so the first in view is found by
     * halving and the walk ends at the first one beyond the right edge. Every sample in view is visited, and of those
     * closer than half a pixel one is kept: the path's size follows the lane's width, and a frame's work the samples in
     * view, not the length of the hand's hold. With no sample there is no stretch.
     */
    fun writeStretch(source: WritingSource?, count: Int, viewport: TimelineViewport) {
        stretch.reset()
        stretchFrom = 0f
        stretchTo = 0f
        if (source == null || count <= 0) return
        stretchFrom = viewport.xOf(Beats(source.beatsAt(0))).toFloat()
        stretchTo = viewport.xOf(Beats(source.beatsAt(count - 1))).toFloat()
        // The first sample right of the lane's left edge; the one before it starts the line that enters the view.
        val edge = viewport.beatsAt(0.0).value
        var low = 0
        var high = count
        while (low < high) {
            val middle = (low + high) ushr 1
            if (source.beatsAt(middle) < edge) low = middle + 1 else high = middle
        }
        var index = max(low - 1, 0)
        var x = viewport.xOf(Beats(source.beatsAt(index))).toFloat()
        stretch.moveTo(x, flipped(rowOf(source.travelAt(index))))
        index++
        while (index < count) {
            val next = max(x, viewport.xOf(Beats(source.beatsAt(index))).toFloat())
            // The last sample is where the hand is now: it is always drawn. One beyond the right edge ends the part in view.
            if (next - x >= STRETCH_STEP || index == count - 1 || next > width) {
                x = next
                stretch.lineTo(x, flipped(rowOf(source.travelAt(index))))
                if (x > width) break
            }
            index++
        }
    }

    /**
     * Whether this draw is the first after a pass that the lane showed has ended (the draw slice of
     * `automation.passEnd`): [shown] says this draw still shows what a pass wrote, [playing] that the project plays.
     * Between a stretch's release and the working curve's arrival the lane may show nothing of the pass for a frame;
     * the pass has not ended then, since the project still plays. A question only: [passDrawn] notes the draw.
     */
    fun passEnds(shown: Boolean, playing: Boolean): Boolean = inPass && !shown && !playing

    /**
     * Notes this draw, with what [passEnds] was asked for it: a draw that [shown] what a pass wrote is in the pass, and
     * so is one that shows nothing of it while the project is still [playing]; one that shows nothing while the project
     * is stopped is the pass's end or comes after it.
     */
    fun passDrawn(shown: Boolean, playing: Boolean) {
        inPass = shown || (inPass && playing)
    }

    /**
     * Writes the line of a setting as [viewport] shows it: [curve] (spec FR-014: flat from the lane's start to the first
     * point and from the last point on, a stretch with a bend as the toolkit's one quadratic segment), [area] and the
     * points in view. A setting without a curve is the level line at [plain]. Does nothing, and returns false, when
     * nothing it is given has changed since it last wrote.
     */
    fun write(line: AutomationCurve?, plain: Float, scale: SettingScale, viewport: TimelineViewport): Boolean {
        if (written && line === lastCurve && plain == lastPlain && scale === lastScale && viewport == lastViewport) return false
        written = true
        lastCurve = line
        lastPlain = plain
        lastScale = scale
        lastViewport = viewport
        defaultRow = rowOf(scale.travelOf(scale.default))
        val points = line?.points
        if (points.isNullOrEmpty()) writeLevel(rowOf(scale.travelOf(plain))) else writePoints(points, scale, viewport)
        writeArea(if (scale.centred) flipped(defaultRow) else 0f)
        return true
    }

    private fun writeLevel(row: Float) {
        curve.reset()
        curve.moveTo(0f, flipped(row))
        curve.lineTo(width, flipped(row))
        firstPoint = 0
        hold(0)
    }

    private fun writePoints(points: List<AutomationPoint>, scale: SettingScale, viewport: TimelineViewport) {
        val from = firstAtOrAfter(points, viewport.beatsAt(-margin.toDouble()).value)
        val until = firstAfter(points, viewport.beatsAt((width + margin).toDouble()).value)
        firstPoint = from
        hold(max(until - from, 0))
        // The stretches that reach into the view: from the point before it to the point after it.
        val first = max(from - 1, 0)
        val last = min(until, points.lastIndex)
        var x = viewport.xOf(points[first].beats).toFloat()
        var row = rowOf(scale.travelOf(points[first].value))
        place(first - from, x, row)
        whole.reset()
        // Flat from the lane's start to the first point.
        whole.moveTo(min(x, 0f), flipped(row))
        if (x > 0f) whole.lineTo(x, flipped(row))
        for (index in first + 1..last) {
            val point = points[index]
            val bend = points[index - 1].bend
            // A place is never left of the one before it, also where two places round to one pixel and its neighbour.
            x = max(x, viewport.xOf(point.beats).toFloat())
            row = rowOf(scale.travelOf(point.value))
            if (bend == null) whole.lineTo(x, flipped(row)) else whole.bendTo(x, flipped(row), bend)
            place(index - from, x, row)
        }
        // Flat from the last point on.
        if (x < width) whole.lineTo(width, flipped(row))
        whole.slice(0f, width, curve)
    }

    /** [curve] closed along the level [base]: down from its end, back under it and up to its start. */
    private fun writeArea(base: Float) {
        area.set(curve)
        if (curve.pointCount == 0) return
        val startX = curve.x(0)
        area.lineTo(curve.x(curve.pointCount - 1), base)
        area.lineTo(startX, base)
        area.lineTo(startX, curve.y(0))
    }

    /** Room for the places of [count] points in view, grown by doubling; the rest of the storage is put out of view. */
    private fun hold(count: Int) {
        pointCount = count
        if (places.size < count * 2) places = FloatArray(max(count * 2, places.size * 2))
        places.fill(OUT_OF_VIEW, count * 2, places.size)
    }

    private fun place(index: Int, x: Float, row: Float) {
        if (index < 0 || index >= pointCount) return
        places[index * 2] = x
        places[index * 2 + 1] = row
    }

    /** The place on the curve of the first point at or after [beats]; the number of points when there is none. */
    private fun firstAtOrAfter(points: List<AutomationPoint>, beats: Double): Int {
        var low = 0
        var high = points.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (points[middle].beats.value < beats) low = middle + 1 else high = middle
        }
        return low
    }

    /** The place on the curve of the first point after [beats]; the number of points when there is none. */
    private fun firstAfter(points: List<AutomationPoint>, beats: Double): Int {
        var low = 0
        var high = points.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (points[middle].beats.value <= beats) low = middle + 1 else high = middle
        }
        return low
    }

    private companion object {
        const val NOTHING_DRAWN = -1

        /** A place no lane reaches, to the left of it and above it. */
        const val OUT_OF_VIEW = -1.0e6f

        /** How far apart, in pixels, two samples of a stretch that is being written stand at the least as they are drawn. */
        const val STRETCH_STEP = 0.5f
    }
}

/**
 * Everything a lane's draw block needs of the theme (feature 015, contracts/automation-ui.md §3, data-model.md §6),
 * resolved once per theme, density and row colour so that a frame allocates nothing: the colours in their roles, the
 * strokes and the discs' paints as objects, every size in pixels. Tokens only: the line and its tint take the row's
 * colour, the tint at the faint grid tint's opacity as a plot's area does; a line that is not played (no curve,
 * automation off, a setting not in use) is `onSurfaceVariant`; the default's line is `outlineVariant`, a readout's
 * guide line `outline`, as a plot's markers are; a selected point is the toolkit's handle in the handle's own colours;
 * the stretch a pass is writing is the record colour, as everything that records is.
 */
internal class LaneStyle(
    val curve: Color,
    val idle: Color,
    /** The stretch that is being written (spec FR-035). */
    val record: Color,
    val tint: Color,
    val reference: Color,
    val guide: Color,
    val label: Color,
    val curveStroke: Stroke,
    /** The line of a setting without a curve. */
    val dashedStroke: Stroke,
    /** The dots of the default's line. */
    val dotted: PathEffect,
    /** The default's line and the guide line are whole pixels wide and stand on whole pixels. */
    val lineWidth: Float,
    /** The points at rest, in the line's colour and in the colour of a line that is not played. */
    val discs: Paint,
    val idleDiscs: Paint,
    val handle: CurveHandleStyle,
    /** The room above the highest and under the lowest value. */
    val inset: Float,
    /** How near a touch counts as on a point or on the line. */
    val reach: Float,
    /** From the lane's leading edge to a label, and between a label and what it stands by. */
    val labelGap: Float,
    /** The scale's labels: a fixed size at every font scale, as the picture itself. */
    val labelStyle: TextStyle,
)

/** The lane style of the current theme and density for a row of the colour at [colorIndex]. */
@Composable
internal fun rememberLaneStyle(colorIndex: Int): LaneStyle {
    val colors = TembraTheme.colors
    val daw = TembraTheme.daw
    val spacing = TembraTheme.spacing
    val density = LocalDensity.current
    val labelStyle = TembraTheme.typographyExtras.tabularParam
    return remember(colors, daw, spacing, density, labelStyle, colorIndex) {
        with(density) {
            val curve = daw.trackTints[colorIndex.mod(daw.trackTints.size)]
            val stroke = PlotDefaults.CurveStroke.toPx()
            val lineWidth = max(1f, round(spacing.seam.toPx()))
            val dash = PlotDefaults.Dash.toPx()
            LaneStyle(
                curve = curve,
                idle = colors.onSurfaceVariant,
                record = daw.record,
                tint = curve.copy(alpha = daw.gridOverlayFaint.alpha),
                reference = colors.outlineVariant,
                guide = colors.outline,
                label = colors.onSurfaceVariant,
                curveStroke = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
                dashedStroke = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))),
                dotted = PathEffect.dashPathEffect(floatArrayOf(lineWidth, dash)),
                lineWidth = lineWidth,
                discs = discPaint(curve, spacing.automationPoint.toPx()),
                idleDiscs = discPaint(colors.onSurfaceVariant, spacing.automationPoint.toPx()),
                handle = curveHandleStyle(
                    node = daw.lavenderPrimary,
                    centre = colors.onSurface,
                    glow = daw.clipGlow,
                    glowReach = daw.clipGlowBlur,
                    ring = colors.primary,
                    ringWidth = spacing.focusRingWidth,
                    box = spacing.touchTargetMin.toPx(),
                ),
                inset = spacing.automationLaneInset.toPx(),
                reach = spacing.automationReach.toPx(),
                labelGap = spacing.xs.toPx(),
                labelStyle = labelStyle.copy(fontSize = labelStyle.fontSize / fontScale, lineHeight = labelStyle.lineHeight / fontScale),
            )
        }
    }
}

/** A paint that draws a point as a disc [diameter] pixels across. */
private fun discPaint(color: Color, diameter: Float): Paint = Paint().apply {
    this.color = color
    style = PaintingStyle.Stroke
    strokeWidth = diameter
    strokeCap = StrokeCap.Round
    isAntiAlias = true
}

/**
 * What a lane writes at its leading edge (spec FR-013): the setting's highest value, its lowest and its default, each
 * as the setting's own control writes it, so never a number without its unit. A default that is one of the two ends
 * has that end's label and none of its own.
 */
internal data class LaneScaleTexts(val top: String, val bottom: String, val default: String?)

internal fun SettingScale.laneTexts(): LaneScaleTexts = LaneScaleTexts(
    top = format(range.endInclusive),
    bottom = format(range.start),
    default = if (default == range.start || default == range.endInclusive) null else format(default),
)

/** The scale's labels as they are drawn. */
internal class LaneLabels(val top: TextLayoutResult, val bottom: TextLayoutResult, val default: TextLayoutResult?)

/** The labels of [scale], measured once for its texts and the style. */
@Composable
internal fun rememberLaneLabels(scale: SettingScale, style: LaneStyle): LaneLabels {
    val measurer = rememberTextMeasurer()
    // A setting has one scale for the app's life, so its texts are written once.
    val texts = remember(scale) { scale.laneTexts() }
    return remember(texts, style, measurer) {
        LaneLabels(
            top = measurer.measure(texts.top, style.labelStyle),
            bottom = measurer.measure(texts.bottom, style.labelStyle),
            default = texts.default?.let { measurer.measure(it, style.labelStyle) },
        )
    }
}

/** How a lane's line is drawn: a setting without a curve, a curve that is played, and one that is kept and not played. */
internal enum class LaneLook { Level, Played, Kept }

internal fun LaneUi.look(): LaneLook = when {
    curve == null -> LaneLook.Level
    playing -> LaneLook.Played
    else -> LaneLook.Kept
}

/**
 * The reference (contracts/automation-ui.md §3, the layer at the back): the default's dotted line across the lane, and
 * at the leading edge the labels of the highest value under the lane's top, of the lowest above its foot and of the
 * default by its line, above it where that keeps clear of the top's label, else under it, and left out where neither
 * does. They stay there while the timeline scrolls (spec FR-013).
 */
internal fun DrawScope.drawLaneReference(frame: LaneFrame, style: LaneStyle, labels: LaneLabels) {
    val row = crispLine(frame.defaultRow, style.lineWidth)
    drawLine(style.reference, Offset(0f, row), Offset(size.width, row), style.lineWidth, pathEffect = style.dotted)
    val gap = style.labelGap
    drawText(labels.top, color = style.label, topLeft = Offset(gap, gap))
    val bottomTop = size.height - gap - labels.bottom.size.height
    drawText(labels.bottom, color = style.label, topLeft = Offset(gap, bottomTop))
    val default = labels.default ?: return
    val above = frame.defaultRow - gap - default.size.height
    val under = frame.defaultRow + gap
    val top = when {
        above >= gap + labels.top.size.height + gap -> above
        under + default.size.height <= bottomTop - gap -> under
        else -> return
    }
    drawText(default, color = style.label, topLeft = Offset(gap, top))
}

/**
 * The line (contracts/automation-ui.md §3; spec FR-014): for a setting without a curve its level, dashed; for a curve
 * that is played the tint and the line in the row's colour; for one that is kept and not played the line in grey and
 * no tint; then the points in view as discs, in one call. Cut off at the lane's edges.
 *
 * While a pass writes a stretch (spec FR-035; [LaneFrame.writeStretch]) the part of a played curve under the stretch
 * is what the pass replaces: it is drawn as a curve that is kept and not played, grey and without its tint, and the
 * rest as ever. A line that is grey already is drawn as it is.
 */
internal fun DrawScope.drawLaneLine(frame: LaneFrame, canvas: PlotCanvas, style: LaneStyle, look: LaneLook) {
    clipRect {
        if (look == LaneLook.Played) frame.area.writeTo(canvas.area, frame.pixels)
        frame.curve.writeTo(canvas.curve, frame.pixels)
        val from = frame.stretchFrom
        val to = frame.stretchTo
        if (look != LaneLook.Played || to <= from) {
            drawWrittenLine(frame, canvas, style, look)
        } else {
            if (from > 0f) clipRect(right = from) { drawWrittenLine(frame, canvas, style, look) }
            if (to < size.width) clipRect(left = to) { drawWrittenLine(frame, canvas, style, look) }
            clipRect(left = max(from, 0f), right = min(to, size.width)) { drawWrittenLine(frame, canvas, style, LaneLook.Kept) }
        }
    }
}

/** The line as [look] draws it, from the paths [drawLaneLine] has written for this frame. */
private fun DrawScope.drawWrittenLine(frame: LaneFrame, canvas: PlotCanvas, style: LaneStyle, look: LaneLook) {
    when (look) {
        LaneLook.Level -> drawPath(canvas.curve, style.idle, style = style.dashedStroke)
        LaneLook.Played -> {
            drawPath(canvas.area, style.tint)
            drawPath(canvas.curve, style.curve, style = style.curveStroke)
        }
        LaneLook.Kept -> drawPath(canvas.curve, style.idle, style = style.curveStroke)
    }
    if (frame.pointCount > 0) {
        drawContext.canvas.drawRawPoints(PointMode.Points, frame.places, if (look == LaneLook.Played) style.discs else style.idleDiscs)
    }
}

/**
 * The stretch a pass is writing (contracts/automation-ui.md §3; spec FR-035): the hand's moves from its touch to the
 * place the project plays, in the record colour, over the line it replaces. Drawn from [LaneFrame.stretch], which the
 * lane writes at each frame; nothing while there is none.
 */
internal fun DrawScope.drawLaneWriting(frame: LaneFrame, canvas: PlotCanvas, style: LaneStyle) {
    if (frame.stretch.pointCount == 0) return
    clipRect {
        frame.stretch.writeTo(canvas.second, frame.pixels)
        drawPath(canvas.second, style.record, style = style.curveStroke)
    }
}

/**
 * The selected points that are in view (contracts/automation-ui.md §3; spec FR-022, FR-023): each as the toolkit's
 * handle, [amount] of the way from its size at rest to its marked size, and for one selected point the guide line
 * from the point up to the lane's top, toward the ruler, under the handle. The line ends where the lane ends: a lane
 * draws inside its own bounds, and what lies between it and the ruler is its row's and the rows' above it.
 */
internal fun DrawScope.drawLaneSelection(frame: LaneFrame, style: LaneStyle, selection: PointSelection, amount: Float) {
    clipRect {
        for (point in selection.first..selection.last) {
            val index = point - frame.firstPoint
            if (index < 0 || index >= frame.pointCount) continue
            val centre = Offset(frame.pointX(index), frame.pointY(index))
            if (selection.count == 1) {
                val column = crispLine(centre.x, style.lineWidth)
                drawLine(style.guide, Offset(column, 0f), Offset(column, centre.y), style.lineWidth)
            }
            drawCurveHandle(centre, style.handle, amount = amount, focused = false)
        }
    }
}
