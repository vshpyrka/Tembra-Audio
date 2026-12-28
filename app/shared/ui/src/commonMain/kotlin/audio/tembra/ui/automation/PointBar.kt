package audio.tembra.ui.automation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.SettingScale
import audio.tembra.ui.designsystem.TembraTooltip
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.designsystem.testTagIfSet
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

// The point bar and its parts (feature 015, contracts/automation-ui.md §2, §5; spec FR-011, FR-023, FR-024): what
// steps, moves and removes the selected points without a drag. The button and the readout are stateless and stand by
// themselves, as the parts of a lane's header do (`LaneHeader.kt`). The bar has two arrangements of them: one row
// (`PointBar`), to which the lane's strip (`LaneStrip`) gives its width, and two rows (`PointBarRows`) for the header
// column (`LaneColumn`), which is narrower than the five buttons.

/**
 * The point bar in one row (spec FR-024), from the leading edge: "−", the readout, "+", "Earlier", "Later" and Delete.
 * "−" and "+" ask for the selected points' value one step down or up ([onStep] with -1 or 1), "Earlier" and "Later"
 * for their place one grid step each way ([onNudge]), and Delete for their removal ([onDelete]). The four steppers go
 * on while they are held; Delete does not.
 *
 * [readout] stands between "−" and "+" and is read as text: one point's value and place, or the number of several.
 * [count] is how many points are selected, which Delete's name says. Not [enabled] while a take or a count-in runs:
 * the bar is drawn dimmed, reports nothing, reads as unavailable and still names its buttons on hover.
 *
 * **Its width.** Every button is a touch target wide whatever the bar is given: the five are the least the bar is,
 * and what its `minIntrinsicWidth` answers. What the bar is given beyond them is the readout's room, between "−" and
 * "+", and the readout stands in the middle of it: on one line where the room holds it, else its value over its
 * place, else it is left out, never cut (the lane shows the same words by the point). A caller that makes the bar a
 * width of its own choosing ([rememberReadoutRoom]) therefore keeps every button where it is while a stepped point
 * changes the words; a bar that is given no width is as wide as its buttons and its words.
 */
@Composable
internal fun PointBar(
    /** "−6.0 dB · 9.1" for one point, "4 points" for several. */
    readout: String,
    /** How many points are selected: Delete's name ("Delete point", "Delete 4 points"). */
    count: Int,
    onStep: (direction: Int) -> Unit,
    onNudge: (direction: Int) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val target = TembraTheme.spacing.touchTargetMin
    val air = readoutAir()
    Layout(
        content = { PointBarParts(readout, count, onStep, onNudge, onDelete, enabled) },
        modifier = modifier,
        measurePolicy = remember(target, air) { PointBarPolicy(target, air) },
    )
}

/**
 * The point bar in two rows (spec FR-024; contracts/automation-ui.md §2), for the header column, whose 200 dp are
 * narrower than the five buttons of [PointBar]'s one row: "−", the readout and "+" in the first row, around the value
 * as they are there, and "Earlier", "Later" and Delete in the second. The parts are [PointBar]'s own: what each asks
 * for, how it is named, how it repeats while it is held, and how the bar looks and answers while it is not [enabled].
 *
 * **Its size.** Each row is a touch target high, so the bar is two of them, which is what the row's geometry keeps
 * under the lane's controls (`RowGeometry.ROW_COLUMN_OPEN`). "−" and "Earlier" stand at the leading edge, "+" and
 * Delete at the trailing one, so that the steppers keep their places whatever the readout says and Delete stands
 * clear of the buttons that repeat. Between "−" and "+" the readout has what they leave, less its air, and stands in
 * the middle of it: on one line where the room holds it, else its value over its place where the row is high enough,
 * else it is left out, never cut. "Earlier" stands to the left of "Later" in every reading order, as the lane's time
 * runs. A bar that is given no width is as wide as the wider of its rows. One that is given a pixel or two less than
 * its two rows, where the rows above it in the column were rounded up to whole pixels each, ends its second row at
 * its own foot, so that nothing of the bar stands outside the track's row.
 */
@Composable
internal fun PointBarRows(
    /** "−6.0 dB · 9.1" for one point, "4 points" for several. */
    readout: String,
    /** How many points are selected: Delete's name ("Delete point", "Delete 4 points"). */
    count: Int,
    onStep: (direction: Int) -> Unit,
    onNudge: (direction: Int) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val target = TembraTheme.spacing.touchTargetMin
    val air = readoutAir()
    Layout(
        content = { PointBarParts(readout, count, onStep, onNudge, onDelete, enabled) },
        modifier = modifier,
        measurePolicy = remember(target, air) { PointBarRowsPolicy(target, air) },
    )
}

/**
 * The bar's parts in the order both arrangements are given them: "−", the readout, "+", "Earlier", "Later" and Delete.
 * They are the same six nodes under the same tags in one row and in two, so a test and a journey find them alike.
 */
@Composable
private fun PointBarParts(readout: String, count: Int, onStep: (direction: Int) -> Unit, onNudge: (direction: Int) -> Unit, onDelete: () -> Unit, enabled: Boolean) {
    PointBarButton(icon = TembraIcon.Remove, name = AutomationCopy.lower, onPress = { onStep(-1) }, enabled = enabled, testTag = AutomationTestTags.BAR_LOWER)
    PointBarReadout(readout = readout, enabled = enabled, testTag = AutomationTestTags.BAR_READOUT)
    PointBarButton(icon = TembraIcon.Add, name = AutomationCopy.raise, onPress = { onStep(1) }, enabled = enabled, testTag = AutomationTestTags.BAR_RAISE)
    PointBarButton(icon = TembraIcon.ArrowLeft, name = AutomationCopy.earlier, onPress = { onNudge(-1) }, enabled = enabled, testTag = AutomationTestTags.BAR_EARLIER)
    PointBarButton(icon = TembraIcon.ArrowRight, name = AutomationCopy.later, onPress = { onNudge(1) }, enabled = enabled, testTag = AutomationTestTags.BAR_LATER)
    PointBarButton(
        icon = TembraIcon.Delete,
        name = AutomationCopy.deletePoints(count),
        onPress = onDelete,
        enabled = enabled,
        repeats = false,
        testTag = AutomationTestTags.BAR_DELETE,
    )
}

/**
 * One button of the point bar (spec FR-011, FR-024): [icon] in a 44 dp round target, as the app's icon buttons are,
 * in `onSurfaceVariant` at rest and `onSurface` over a `surfaceContainerHigh` disc while hovered or pressed, with the
 * `primary` focus ring. [name] is its tooltip and what a screen reader says.
 *
 * A press reports once ([onPress]). A button that [repeats] goes on while it is held, as the metronome's tempo
 * steppers do: after 400 ms, then every 80 ms, until the release; a press that repeated does not also report at its
 * release. The repeat is a user-event coroutine in [rememberCoroutineScope], which ends with the composition, and it
 * ends as well when the finger leaves the button, when a scroll takes the gesture, and when the button stops being
 * [enabled]: a hand that drags the list from a button steps nothing more, and a touch that stops the list's fling on
 * a button is no press at all. Not [enabled], the button is drawn dimmed, reports nothing, reads as unavailable, and
 * still names itself on hover. The glyph never turns round with the reading order: it is a direction on the lane.
 */
@Composable
internal fun PointBarButton(
    icon: TembraIcon,
    name: String,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    repeats: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val lifted = enabled && (hovered || pressed)
    val disc = colors.surfaceContainerHigh
    val glyph = when {
        !enabled -> colors.onSurfaceVariant.copy(alpha = UNAVAILABLE_ALPHA)
        lifted -> colors.onSurface
        else -> colors.onSurfaceVariant
    }
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    val currentOnPress by rememberUpdatedState(onPress)
    val currentEnabled by rememberUpdatedState(enabled)
    val scope = rememberCoroutineScope()
    val held = remember { HeldPress() }
    TembraTooltip(text = name, interactionSource = source, modifier = modifier) {
        Box(
            modifier = Modifier
                .testTagIfSet(testTag)
                .focusIdentity(testTag)
                .size(spacing.touchTargetMin)
                .drawBehind {
                    val radius = size.minDimension / 2
                    if (lifted) drawCircle(color = disc, radius = radius)
                    if (focused) drawFocusRing(ringColor, ring.toPx(), CornerRadius(radius))
                }
                .then(
                    if (!repeats) {
                        Modifier
                    } else {
                        Modifier.pointerInput(enabled) {
                            if (!enabled) return@pointerInput
                            awaitEachGesture {
                                // The initial pass sees the press before the click handler below does. A press that
                                // comes consumed is none: the list took it to stop its fling, and the click handler
                                // leaves it alone too.
                                awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Initial)
                                held.start(scope) {
                                    delay(HOLD_DELAY_MILLIS)
                                    while (currentEnabled) {
                                        held.repeated = true
                                        currentOnPress()
                                        delay(HOLD_INTERVAL_MILLIS)
                                    }
                                }
                                try {
                                    do {
                                        // The final pass comes after the click handler, which acts on the release, and
                                        // after whatever scrolls the strip has taken the move it wants.
                                        val event = awaitPointerEvent(PointerEventPass.Final)
                                        val left = event.changes.any { it.isOutOfBounds(size, extendedTouchPadding) }
                                        val taken = event.changes.any { it.previousPressed && it.pressed && it.isConsumed }
                                        val down = event.changes.any { it.pressed } && !left && !taken
                                    } while (down)
                                } finally {
                                    // At the release, after its click, and when the gesture is cut off: nothing repeats
                                    // and no click is left to swallow.
                                    held.stop()
                                }
                            }
                        }
                    },
                )
                // A disabled clickable reports no hover: an unavailable button tracks it itself, so it still names itself (FR-011).
                .then(if (enabled) Modifier else Modifier.hoverable(source))
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button) {
                    if (!held.consumeRepeat()) currentOnPress()
                }
                .semantics { contentDescription = name },
            contentAlignment = Alignment.Center,
        ) {
            // The glyphs say which way a point goes on the lane, which runs from the left whatever the reading order is:
            // an arrow that turned round with the text would point away from the move.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Icon(imageVector = TembraIcons.vector(icon), contentDescription = null, tint = glyph, modifier = Modifier.size(GlyphSize))
            }
        }
    }
}

/**
 * The bar's readout (spec FR-023, FR-024): [readout] in the type of a value, one node that a screen reader reads as
 * text, once. It is as large as its words, and sets them the first way its room holds whole: on one line, else in two
 * with the value over the place ([AutomationCopy.readoutLines]), else not at all, when it has no size. It is never
 * cut and never wraps anywhere else. Not [enabled], it is dimmed with the bar's buttons.
 */
@Composable
internal fun PointBarReadout(readout: String, modifier: Modifier = Modifier, enabled: Boolean = true, testTag: String? = null) {
    val colors = TembraTheme.colors
    val style = TembraTheme.typographyExtras.tabularParam
    val color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = UNAVAILABLE_ALPHA)
    val lines = remember(readout) { AutomationCopy.readoutLines(readout) }
    Layout(
        content = {
            // Neither way of setting the words says them: the node does, once.
            Text(text = readout, modifier = Modifier.clearAndSetSemantics {}, style = style, color = color, maxLines = 1, softWrap = false)
            if (lines.size == 2) {
                Text(
                    text = "${lines[0]}\n${lines[1]}",
                    modifier = Modifier.clearAndSetSemantics {},
                    style = style,
                    color = color,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    softWrap = false,
                )
            }
        },
        // The two ways of setting the words are one text to a screen reader and to a test: the node's own.
        modifier = modifier
            .testTagIfSet(testTag)
            .clearAndSetSemantics { text = AnnotatedString(readout) },
        measurePolicy = ReadoutPolicy,
    )
}

/**
 * The room the bar's readout is given by what arranges the bar, in pixels, for a setting of [scale]: the same
 * whatever the selected point reads now, so that "+" and what follows it stay under the finger while a point is
 * stepped. [line] is the room of the scale's widest reading ([rememberValueRoom]), which the setting button gives its
 * own value too, and the widest place after it on one line, with the bar's air on both sides; [stacked] that of the
 * value over the place. A reading wider than the room it was given is set the next way down by the bar itself.
 *
 * The lane's setting button is given the same rooms while the bar stands beside it (`LaneSettingButton`), and leaves
 * its value out or shortens its name where that gives the readout its place.
 */
@Immutable
internal class ReadoutRoom(val line: Int, val stacked: Int, private val stackedHeight: Int) {
    /**
     * The room the readout has where [width] by [height] pixels are free for it: the one line's; where that is too
     * wide the two lines', if the height holds them; and else none, when the readout is left out.
     */
    fun within(width: Int, height: Int): Int = when {
        line <= width -> line
        stacked <= width && stacks(height) -> stacked
        else -> 0
    }

    /** Whether [height] pixels hold the readout's two lines: a large font's are higher than the strip. */
    fun stacks(height: Int): Boolean = stackedHeight <= height
}

/** [ReadoutRoom] for a setting of [scale], in the readout's type at the font size in use. */
@Composable
internal fun rememberReadoutRoom(scale: SettingScale): ReadoutRoom {
    val style = TembraTheme.typographyExtras.tabularParam
    val value = rememberValueRoom(scale, style)
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val air = readoutAir()
    val sides = with(LocalDensity.current) { air.roundToPx() } * 2
    return remember(value, style, measurer, sides) {
        val place = measurer.measure(WIDEST_PLACE, style, maxLines = 1).size.width
        val afterValue = measurer.measure(AutomationCopy.pointReadout(PointReadout("", WIDEST_PLACE)), style, maxLines = 1).size.width
        val twoLines = measurer.measure("0\n0", style, maxLines = 2).size.height
        ReadoutRoom(line = value + afterValue + sides, stacked = max(value, place) + sides, stackedHeight = twoLines)
    }
}

/** The air on each side of the readout, between it and "−" and "+". */
@Composable
@ReadOnlyComposable
private fun readoutAir(): Dp = TembraTheme.spacing.xs

/**
 * The bar's one row: the buttons whole, a [target] wide each, "−" at the leading edge and the others at the trailing
 * one, and between "−" and "+" the readout in the middle of what they leave, less the [air] on each side.
 */
private class PointBarPolicy(private val target: Dp, private val air: Dp) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        // A button keeps its target whatever the bar is given.
        val whole = Constraints()
        val lower = measurables[LOWER].measure(whole)
        val later = ArrayList<Placeable>(measurables.size - RAISE)
        var buttons = lower.width
        for (index in RAISE until measurables.size) {
            val button = measurables[index].measure(whole)
            buttons += button.width
            later += button
        }
        val sides = air.roundToPx() * 2
        val room = if (constraints.hasBoundedWidth) (constraints.maxWidth - buttons - sides).coerceAtLeast(0) else Constraints.Infinity
        val readout = measurables[READOUT].measure(Constraints(maxWidth = room, maxHeight = constraints.maxHeight))
        val asked = buttons + if (readout.width > 0) readout.width + sides else 0
        val width = constraints.constrainWidth(asked)
        val height = constraints.constrainHeight(max(lower.height, readout.height))
        // What the buttons leave is the readout's place: "+" and what follows it stand at its far end.
        val between = (width - buttons).coerceAtLeast(0)
        // "Earlier" stands to the left of "Later" whatever the reading order is, as the lane's time does: where the
        // row is mirrored the two change slots, so that they do not change sides.
        if (layoutDirection == LayoutDirection.Rtl) {
            val earlier = later[EARLIER]
            later[EARLIER] = later[LATER]
            later[LATER] = earlier
        }
        return layout(width, height) {
            lower.placeRelative(0, Alignment.CenterVertically.align(lower.height, height))
            readout.placeRelative(lower.width + (between - readout.width) / 2, Alignment.CenterVertically.align(readout.height, height))
            var x = lower.width + between
            for (button in later) {
                button.placeRelative(x, Alignment.CenterVertically.align(button.height, height))
                x += button.width
            }
        }
    }

    /** The least the bar is, its buttons alone: what arranges the bar asks this before it gives the readout its room. */
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = target.roundToPx() * (measurables.size - 1)

    private companion object {
        /** The bar's parts in the order they are composed in: "−", the readout, then "+" and the buttons after it. */
        const val LOWER = 0
        const val READOUT = 1
        const val RAISE = 2

        /** "Earlier" and "Later" among "+" and the buttons after it. */
        const val EARLIER = 1
        const val LATER = 2
    }
}

/**
 * The bar's two rows, each a [target] high: in the first "−" at the leading edge, "+" at the trailing one and the
 * readout in the middle of what they leave, less the [air] on each side; in the second "Earlier" and "Later" from the
 * leading edge and Delete at the trailing one. Every button is measured whole, whatever the bar is given, and the
 * second row stands at the bar's foot.
 */
private class PointBarRowsPolicy(private val target: Dp, private val air: Dp) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        // A button keeps its target whatever the bar is given.
        val whole = Constraints()
        val lower = measurables[LOWER].measure(whole)
        val raise = measurables[RAISE].measure(whole)
        val earlier = measurables[EARLIER].measure(whole)
        val later = measurables[LATER].measure(whole)
        val delete = measurables[DELETE].measure(whole)
        val row = target.roundToPx()
        val sides = air.roundToPx() * 2
        val ends = lower.width + raise.width
        val room = if (constraints.hasBoundedWidth) (constraints.maxWidth - ends - sides).coerceAtLeast(0) else Constraints.Infinity
        // The readout stands in its row alone: two lines that are higher than the row would run into the buttons under them.
        val readout = measurables[READOUT].measure(Constraints(maxWidth = room, maxHeight = row))
        val first = ends + if (readout.width > 0) readout.width + sides else 0
        val second = earlier.width + later.width + delete.width
        val width = constraints.constrainWidth(max(first, second))
        val height = constraints.constrainHeight(row * 2)
        // The second row ends where the bar does: under the first, or a pixel or two into it where the bar is given less.
        val under = (height - row).coerceIn(0, row)
        // What "−" and "+" leave is the readout's place.
        val between = (width - ends).coerceAtLeast(0)
        // "Earlier" stands to the left of "Later" whatever the reading order is, as the lane's time does: where the
        // row is mirrored the two change slots, so that they do not change sides.
        val mirrored = layoutDirection == LayoutDirection.Rtl
        val leading = if (mirrored) later else earlier
        val next = if (mirrored) earlier else later
        return layout(width, height) {
            lower.placeRelative(0, Alignment.CenterVertically.align(lower.height, row))
            readout.placeRelative(lower.width + (between - readout.width) / 2, Alignment.CenterVertically.align(readout.height, row))
            raise.placeRelative(width - raise.width, Alignment.CenterVertically.align(raise.height, row))
            leading.placeRelative(0, under + Alignment.CenterVertically.align(leading.height, row))
            next.placeRelative(leading.width, under + Alignment.CenterVertically.align(next.height, row))
            delete.placeRelative(width - delete.width, under + Alignment.CenterVertically.align(delete.height, row))
        }
    }

    /** The least the bar is, its wider row of buttons alone: the three of the second row. */
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int = target.roundToPx() * SECOND_ROW

    private companion object {
        /** The bar's parts in the order they are composed in. */
        const val LOWER = 0
        const val READOUT = 1
        const val RAISE = 2
        const val EARLIER = 3
        const val LATER = 4
        const val DELETE = 5

        /** How many buttons the second row holds. */
        const val SECOND_ROW = 3
    }
}

/** The readout's ways of setting its words, the one line first: each is measured whole, and the first that the room holds is shown. */
private object ReadoutPolicy : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val whole = Constraints()
        for (way in measurables) {
            val words = way.measure(whole)
            if (words.width <= constraints.maxWidth && words.height <= constraints.maxHeight) {
                return layout(words.width, words.height) { words.placeRelative(0, 0) }
            }
        }
        return layout(0, 0) {}
    }
}

/** One button's held press: the job that repeats it, and whether it has repeated, so that its release does not report once more. */
private class HeldPress {
    private var job: Job? = null
    var repeated: Boolean = false

    fun start(scope: CoroutineScope, block: suspend () -> Unit) {
        stop()
        job = scope.launch { block() }
    }

    /** The press is over or cut off: nothing repeats, and no click is left to swallow. */
    fun stop() {
        job?.cancel()
        job = null
        repeated = false
    }

    /** True once, for a press that repeated: the click that ends it is swallowed. */
    fun consumeRepeat(): Boolean {
        val had = repeated
        repeated = false
        return had
    }
}

/** Holding a stepper repeats it after [HOLD_DELAY_MILLIS], then every [HOLD_INTERVAL_MILLIS] (contracts/automation-ui.md §5), as the metronome's steppers repeat. */
private const val HOLD_DELAY_MILLIS = 400L
private const val HOLD_INTERVAL_MILLIS = 80L

/** How an unavailable control is drawn, as the app's other controls are. */
private const val UNAVAILABLE_ALPHA = 0.38f

/** The glyph in its target, as in the app's icon buttons. */
private val GlyphSize = 24.dp

/** The widest place a readout's room is kept for: a bar of three figures, off the beat. */
private const val WIDEST_PLACE = "000.0.0"
