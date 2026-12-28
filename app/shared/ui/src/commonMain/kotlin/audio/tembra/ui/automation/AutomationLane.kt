package audio.tembra.ui.automation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.GridSize
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.curve.HandlePlaces
import audio.tembra.ui.curve.PlotTransform
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.designsystem.menuOffsetAt
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.effects.PlotCanvas
import audio.tembra.ui.effects.PlotReadout
import audio.tembra.ui.pads.rememberStepHaptics
import audio.tembra.ui.perf.traceFirstDraw
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.shortcuts.RegisterOverlay
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.EDGE_DP
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The automation lane of one row (feature 015, contracts/automation-ui.md §1, §3, §4, §7, §13; spec FR-013 to FR-015,
 * FR-019 to FR-023, FR-056, FR-059; research R22, R23): the line of one setting on the timeline's own time scale, with
 * its height the control's travel. Stateless: [lane] in, [callbacks] out. One draw node and one pointer handler,
 * whatever the number of points, and everything it draws and measures goes through the curve toolkit (spec FR-015).
 *
 * **What it draws**, from the back ([drawLaneReference], [drawLaneLine], [drawLaneSelection]): the default's line and
 * the scale's labels at the leading edge; the setting's line, dashed at its value while it has no curve, with the
 * help line "Tap the line to add a point" by it, else the curve through its points with its tint and its points; and
 * the selected points as the toolkit's handles, one selected point with its readout ("−6.0 dB · 9.1", clear of the
 * finger: above the point or, near the lane's top, beside it, never under it, and inside the lane at its edges;
 * [PointPlace]) and a guide line from the point up to the lane's top, toward the ruler (spec FR-023). Everything of
 * the line is drawn in the draw phase from [lane] and [viewport]: a scroll, a zoom or a dragged point redraws and
 * never lays out, save the readout that follows the point.
 *
 * **A setting its effect is not using** ([LaneUi.unusedReason]; spec FR-050): its curve is drawn as one that is
 * switched off, grey and without a tint, and one line at the lane's top start says why ([LaneUnusedLine]), on the row
 * of the scale's top label and after it. That is under the setting's name where the header is a strip and beside it
 * where the headers stand in their column. The line takes no touch, and the help line keeps clear of it.
 *
 * **What it answers** ([laneGestures]): a tap on a point, on the line and elsewhere, the drag of a selected point,
 * and a touch held still on an unselected point, which selects it and whose drag then moves it; every other gesture
 * is the timeline's. One point that is let go by the default of a setting that settles there rests on it, and a touch
 * feels 014's light tick, given through the composition's `LocalHapticFeedback` (spec FR-022). The caller lays the
 * lane over the row's dimmed clips inside the box that carries `viewportGestures`, gives it its height through
 * [modifier] and takes the edge scroll of a drag through [onScrollBy].
 *
 * **Under a mouse** (spec FR-056; [laneGestures] says what a press does): a pointer that hovers reads the value and
 * the place under it beside it, or the readout of the point it is over, and that point is drawn at a selected point's
 * size ([LaneHoverReadout], [drawLaneHover]); a secondary click opens a menu at the pointer, a point's with "Delete"
 * or the lane's led by "Add point here" ([LanePointerMenu]); and a drag that is under way stands among what the
 * shell's close-overlay action ends, so that Escape, and on an iPad the menu bar's cancel, gives it up and the points
 * go back ([LaneDragEscape]). Hovering calls nothing.
 *
 * The lane's tag is [AutomationTestTags.lane] of [row], the Master row's [AutomationTestTags.LANE_MASTER]; a screen
 * reader hears it as "Track 1, Volume automation, 4 points, on". Its first draw is the draw slice of
 * `automation.laneOpen`, its next draw after its curve gained a point that of `automation.pointAdd`, and while the
 * project is [playing] its draw block runs inside `automation.laneFrame`.
 *
 * **While a pass writes the setting** ([writing] is given while the setting is armed and the project plays; spec
 * FR-035): the draw block asks [writing] at each frame, through a frame tick that only it reads, and draws the
 * stretch from the hand's touch to the place being played in the record colour, with the part of the line under it
 * in grey; nothing recomposes for it. Such a frame's draw runs inside `automation.writeFrame`, and the first draw
 * after the pass has ended is the draw slice of `automation.passEnd`. A setting the pass has written
 * ([LaneUi.written]) shows the pass's working curve and takes no tap and no drag until the pass ends.
 *
 * [grid] and [live] are the seams of what later stories draw and place here. The value at the playhead is the header's.
 */
@Composable
internal fun AutomationLane(
    lane: LaneUi,
    row: Int,
    viewport: TimelineViewport,
    grid: GridSize,
    signature: TimeSignature,
    live: LiveValue?,
    writing: WritingSource?,
    callbacks: AutomationCallbacks,
    modifier: Modifier = Modifier,
    playing: Boolean = false,
    onScrollBy: (px: Double) -> Unit = {},
) {
    val spacing = TembraTheme.spacing
    val motion = TembraTheme.motion
    val style = rememberLaneStyle(lane.colorIndex)
    val labels = rememberLaneLabels(lane.scale, style)
    // One line's geometry and paths: a lane that shows another setting starts from nothing.
    val frame = remember(lane.target) { LaneFrame() }
    val canvas = remember { PlotCanvas() }
    val edge = with(LocalDensity.current) { EDGE_DP.dp.toPx() }
    val currentLane = rememberUpdatedState(lane)
    val currentViewport = rememberUpdatedState(viewport)
    val currentCallbacks = rememberUpdatedState(callbacks)
    val currentOnScrollBy = rememberUpdatedState(onScrollBy)
    // The light tick of a point that comes to rest on its default (research R28).
    val currentHaptics = rememberUpdatedState(rememberStepHaptics())

    // The selection the curve has; a selected point grows to the handle's marked size as a handle does (013's motion).
    val selection = lane.selection?.takeIf { it.first >= 0 && it.last < lane.pointCount }
    val mark = animateFloatAsState(
        targetValue = if (selection != null) 1f else 0f,
        animationSpec = if (motion.reduceMotion) snap() else tween(motion.standardDuration, easing = motion.standardEasing),
        label = "automationPointMark",
    )
    // The frames of a stretch that is being written: the tick runs only while there is a source, and only the draw block reads it.
    val tick = rememberFrameTick(active = writing != null)
    val tag = if (lane.owner == RackTarget.Master) AutomationTestTags.LANE_MASTER else AutomationTestTags.lane(row)
    val name = remember(lane.ownerName, lane.title, lane.pointCount, lane.on, lane.unused) {
        AutomationCopy.lane(row = lane.ownerName, setting = lane.title, points = lane.pointCount, on = lane.on, unused = lane.unused)
    }

    Box(
        modifier = modifier
            .testTag(tag)
            .semantics { contentDescription = name }
            .traceFirstDraw(PerfSection.AUTOMATION_LANE_OPEN)
            // The travel is placed when the lane is measured, before the readout is placed, and again when it is drawn.
            .onSizeChanged {
                frame.measure(it.width.toFloat(), it.height.toFloat(), style.inset, style.reach)
                frame.bendMin = style.bendMin
            }
            .laneGestures(frame, currentLane, currentViewport, currentCallbacks, currentOnScrollBy, currentHaptics, style.reach, edge)
            .drawBehind {
                val samples = writing?.count(tick.longValue) ?: 0
                frame.measure(size.width, size.height, style.inset, style.reach)
                frame.writeStretch(writing, samples, viewport)
                val added = frame.gains(lane.curve) && !lane.written
                // What a pass wrote is on show in this draw: the stretch it is writing, or its working curve.
                val shown = samples > 0 || lane.written
                val ended = frame.passEnds(shown, playing)
                when {
                    samples > 0 -> PerfTrace.section(PerfSection.AUTOMATION_WRITE_FRAME) { drawLane(lane, viewport, frame, canvas, style, labels, selection, mark) }
                    ended -> PerfTrace.section(PerfSection.AUTOMATION_PASS_END) { drawLane(lane, viewport, frame, canvas, style, labels, selection, mark) }
                    playing && added -> PerfTrace.section(PerfSection.AUTOMATION_LANE_FRAME) {
                        PerfTrace.section(PerfSection.AUTOMATION_POINT_ADD) { drawLane(lane, viewport, frame, canvas, style, labels, selection, mark) }
                    }
                    playing -> PerfTrace.section(PerfSection.AUTOMATION_LANE_FRAME) { drawLane(lane, viewport, frame, canvas, style, labels, selection, mark) }
                    added -> PerfTrace.section(PerfSection.AUTOMATION_POINT_ADD) { drawLane(lane, viewport, frame, canvas, style, labels, selection, mark) }
                    else -> drawLane(lane, viewport, frame, canvas, style, labels, selection, mark)
                }
                frame.passDrawn(shown, playing)
                frame.drawn(lane.curve)
            },
        // The help line and the readout are laid out from the lane's top left corner, whichever way the text runs.
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        val reason = lane.unusedReason
        // The scale's top label is drawn a gap inside the lane's left edge and its top: the line that says why a setting
        // is not in use stands on that row, after the label, and the help line keeps clear of the row.
        val labelRow = style.labelGap.roundToInt()
        val kept = if (reason == null) 0 else labelRow * 2 + unusedLineHeight()
        if (lane.curve == null) LaneHelp(frame, lane.scale.travelOf(lane.plain), kept)
        if (reason != null) LaneUnused(reason, labelEnd = labelRow + labels.top.size.width, top = labelRow)
        val point = selection?.takeIf { it.count == 1 }?.let { lane.curve?.points?.getOrNull(it.first) }
        // A point that is out of view has no readout.
        if (point != null && viewport.xOf(point.beats) in 0.0..viewport.widthPx) {
            // As a selected band's readout stands by its node: the handle's half and a little air away.
            val reach = spacing.touchTargetMin / 2 + spacing.xs
            val under = with(LocalDensity.current) { reach.toPx() + spacing.touchTargetMin.toPx() / 2 }
            val x = viewport.xOf(point.beats).toFloat()
            val travel = lane.scale.travelOf(point.value)
            // Kept while the point stands where it stood, so that the readout is skipped when the lane composes for anything else.
            val place = remember(frame, x, travel, under) { PointPlace(frame.plot, x, travel, under) }
            val anchor = remember(place) { { place.anchor() } }
            PlotReadout(
                text = remember(point, lane.scale, signature) { readoutText(point, lane.scale, signature) },
                anchor = anchor,
                transform = frame.plot,
                reach = reach,
                others = place,
                testTag = remember(tag) { "$tag.readout" },
            )
        }
        LaneHoverReadout(frame, lane, viewport, signature, selection, testTag = remember(tag) { "$tag.hover" })
        LanePointerMenu(frame.menu, lane, callbacks, Modifier.matchParentSize())
        LaneDragEscape(frame.drag)
    }
}

/** One frame of the lane: its geometry for the size, the line and the view of now, then the layers from the back. */
private fun DrawScope.drawLane(
    lane: LaneUi,
    viewport: TimelineViewport,
    frame: LaneFrame,
    canvas: PlotCanvas,
    style: LaneStyle,
    labels: LaneLabels,
    selection: PointSelection?,
    mark: State<Float>,
) {
    frame.measure(size.width, size.height, style.inset, style.reach)
    frame.bendMin = style.bendMin
    frame.write(lane.curve, lane.plain, lane.scale, viewport)
    frame.writeBends(lane.curve, lane.scale, selection)
    drawLaneReference(frame, style, labels)
    drawLaneBand(frame, style, lane.curve, selection)
    drawLaneLine(frame, canvas, style, lane.look())
    drawLaneWriting(frame, canvas, style)
    drawLaneBends(frame, style)
    if (selection != null) drawLaneSelection(frame, style, selection, mark.value)
    drawLaneHover(frame, style, selection)
}

/** A selected point's readout: its value in the setting's own unit, then its place as bar and beat (spec FR-023). */
private fun readoutText(point: AutomationPoint, scale: SettingScale, signature: TimeSignature): String =
    AutomationCopy.pointReadout(PointReadout.of(point.beats, point.value, scale, signature))

/**
 * What a pointer hovering over the lane reads (spec FR-056; contracts/automation-ui.md §3, §4), the one composable of
 * the lane that follows the pointer. Over a point it is that point's readout, placed by the point as a selected
 * point's is; anywhere else the value at the pointer's height, in the setting's own unit, and the place in time under
 * the pointer, as a point put there would read, placed by the pointer. Nothing over the one selected point, whose own
 * readout stands by it already, and nothing while no pointer hovers. Like every readout it takes no room and no
 * pointer and is kept from screen readers.
 */
@Composable
private fun LaneHoverReadout(
    frame: LaneFrame,
    lane: LaneUi,
    viewport: TimelineViewport,
    signature: TimeSignature,
    selection: PointSelection?,
    testTag: String,
) {
    val hover = frame.hover
    val at = hover.at
    if (at.isUnspecified) return
    val spacing = TembraTheme.spacing
    val over = lane.curve?.points?.getOrNull(hover.point)
    if (over == null) {
        // Inside the lead-in there is no time before the project's start, as for a point added there.
        val place = viewport.beatsAt(at.x.toDouble()).coerceAtLeastZero()
        val value = lane.scale.valueAt(frame.plot.unitY(at.y).coerceIn(0f, 1f))
        PlotReadout(
            text = AutomationCopy.pointReadout(PointReadout.of(place, value, lane.scale, signature)),
            anchor = { at },
            transform = frame.plot,
            reach = spacing.md,
            testTag = testTag,
        )
    } else if (selection == null || selection.count != 1 || selection.first != hover.point) {
        val point = Offset(viewport.xOf(over.beats).toFloat().coerceIn(0f, frame.width), frame.rowOf(lane.scale.travelOf(over.value)))
        PlotReadout(
            text = readoutText(over, lane.scale, signature),
            anchor = { point },
            transform = frame.plot,
            // As a selected point's readout stands by it: the handle's half and a little air away.
            reach = spacing.touchTargetMin / 2 + spacing.xs,
            testTag = testTag,
        )
    }
}

/**
 * The menu a secondary click opens over the lane (spec FR-056; contracts/automation-ui.md §4, §5, §12), a
 * `TembraMenu` with a corner at the pointer, as every menu opened so has (feature 011 FR-012). On a point it is the
 * point's, with "Delete", which removes that point as a double click does. Anywhere else, on the line or away from
 * it, it is the lane's own: led by "Add point here", which adds a point on the line at the pointer's place in time,
 * with "Select all" and "Clear automation" after it, as they are in the header's menu and available as they are
 * there. A point that has come or gone behind an open menu leaves its "Delete" unavailable: the place would name
 * another point. Nothing is composed before the first secondary click, and a closed menu takes no room and no pointer.
 */
@Composable
private fun LanePointerMenu(menu: LaneMenuState, lane: LaneUi, callbacks: AutomationCallbacks, modifier: Modifier = Modifier) {
    val asked = menu.asked ?: return
    val onPoint = asked.point != LaneTouch.NONE
    val editable = !lane.locked && !lane.written
    val canDelete = editable && lane.pointCount == asked.of
    val canSelectAll = editable && lane.pointCount > 0
    val canClear = lane.curve != null && !lane.locked
    val items = remember(onPoint, editable, canDelete, canSelectAll, canClear) {
        if (onPoint) {
            listOf(MenuItemSpec(ENTRY_DELETE, AutomationCopy.delete, enabled = canDelete))
        } else {
            listOf(
                MenuItemSpec(ENTRY_ADD_POINT, AutomationCopy.addPointHere, enabled = editable),
                MenuItemSpec(ENTRY_SELECT_ALL, AutomationCopy.selectAll, enabled = canSelectAll),
                MenuItemSpec(ENTRY_CLEAR, AutomationCopy.clearAutomation, enabled = canClear),
            )
        }
    }
    TembraMenu(
        expanded = menu.open,
        onDismiss = menu::dismiss,
        items = items,
        onSelect = { entry ->
            when (entry) {
                ENTRY_DELETE -> callbacks.onDeletePoint(lane.target, asked.point)
                ENTRY_ADD_POINT -> callbacks.onAddPoint(lane.target, asked.place)
                ENTRY_SELECT_ALL -> callbacks.onSelectAll(lane.target)
                ENTRY_CLEAR -> callbacks.onClear(lane.target)
            }
        },
        modifier = modifier,
        testTag = if (onPoint) AutomationTestTags.POINT_MENU else AutomationTestTags.LANE_MENU,
        offset = with(LocalDensity.current) { menuOffsetAt(asked.at, asked.height) },
    ) {}
}

/**
 * Escape during a drag (spec FR-056): while a drag of the lane is under way it stands among the overlays the shell's
 * close-overlay action closes, newest first, so that Escape, and on an iPad the menu bar's cancel, which is all of
 * Escape that reaches the app there, gives the drag up ([LaneDrag.cancel]). Nothing without a shell, as in a preview.
 */
@Composable
private fun LaneDragEscape(drag: LaneDrag) {
    if (drag.active) RegisterOverlay { drag.cancel() }
}

/** The entries of the menus a secondary click opens; the lane's are the header's menu's, led by `addPoint`. */
private const val ENTRY_ADD_POINT = "addPoint"
private const val ENTRY_SELECT_ALL = "selectAll"
private const val ENTRY_CLEAR = "clear"
private const val ENTRY_DELETE = "delete"

/**
 * The one line of help of a lane whose setting has no curve (spec FR-059), by the dashed line at [travel]: centred
 * across the lane, above the line where there is room and under it otherwise. It takes no room in the lane and no
 * touch; it leaves with the first point. The [kept] pixels at the lane's top are another line's, the one that says
 * why a setting is not in use, and the help line stands under them.
 */
@Composable
private fun LaneHelp(frame: LaneFrame, travel: Float, kept: Int) {
    val gap = TembraTheme.spacing.xs
    Text(
        text = AutomationCopy.emptyLane,
        style = TembraTheme.typography.bodySmall,
        color = TembraTheme.colors.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.layout { measurable, constraints ->
            val help = measurable.measure(Constraints(maxWidth = constraints.maxWidth))
            layout(0, 0) {
                val row = frame.rowOf(travel).roundToInt()
                val above = row - gap.roundToPx() - help.height
                help.place(max(0, (frame.width.roundToInt() - help.width) / 2), if (above >= kept) above else max(row + gap.roundToPx(), kept))
            }
        },
    )
}

/**
 * The line of a lane whose setting its effect is not using (spec FR-050): [reason] at the lane's top start, a gap
 * after the scale's top label, which ends [labelEnd] pixels from the lane's left edge, and [top] pixels down, where
 * that label stands. It has what the lane's width leaves after the label, and takes no room in the lane and no touch,
 * as the help line takes none.
 */
@Composable
private fun LaneUnused(reason: String, labelEnd: Int, top: Int) {
    val gap = TembraTheme.spacing.sm
    LaneUnusedLine(
        reason = reason,
        modifier = Modifier.layout { measurable, constraints ->
            val left = labelEnd + gap.roundToPx()
            val room = if (constraints.hasBoundedWidth) (constraints.maxWidth - left).coerceAtLeast(0) else Constraints.Infinity
            val line = measurable.measure(Constraints(maxWidth = room))
            layout(0, 0) { line.place(left, top) }
        },
    )
}

/**
 * Where a selected point stands in the lane, read when its readout is placed: [x] across it and [travel] up it. It
 * is also the one place the readout keeps clear of beside the point itself: the finger, [under] pixels below the
 * point, so that the readout stands above the point or, near the lane's top, beside it, and never under the finger
 * (spec FR-023). The finger counts [FINGER_WEIGHT] times: where a crowded lane leaves no place clear (a narrow lane,
 * the largest font sizes) the readout covering least would else be the one under the point, which covers the 44 dp of
 * the finger where each other place covers the 52 dp around the point; counted so, the readout lies at the lane's
 * top by the point, where it can still be read. A point that is out of view has no place and shows no readout.
 */
private class PointPlace(private val plot: PlotTransform, private val x: Float, private val travel: Float, private val under: Float) : HandlePlaces {
    fun anchor(): Offset = if (x < 0f || x > plot.width) Offset.Unspecified else Offset(x, plot.pixelY(travel))

    override val count: Int = FINGER_WEIGHT

    override fun x(index: Int): Float = plot.unitX(x)

    override fun y(index: Int): Float = plot.unitY(plot.pixelY(travel) + under)
}

/** How often the finger under a selected point counts among what its readout keeps clear of: what lies under it is not seen at all. */
private const val FINGER_WEIGHT = 2
