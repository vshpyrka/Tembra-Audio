package audio.tembra.ui.automation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.SettingScale
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.designsystem.TembraToggle
import audio.tembra.ui.designsystem.TembraTooltip
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.designsystem.hoverArea
import audio.tembra.ui.designsystem.testTagIfSet
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.transport.TransportButton
import kotlin.math.max
import kotlin.math.roundToInt

// The parts of a lane's header (feature 015, contracts/automation-ui.md §2 and §5; spec FR-011, FR-016, FR-028,
// FR-031, FR-042, FR-044): the setting button, the automation switch, "Record moves", the menu and Close. Each is
// stateless and stands by itself, so the 48 dp strip (`LaneStrip`) and the header column (`LaneColumn`) arrange the
// same parts, each its own way. Every part has a touch area of 44 dp and a hover state through its interaction source;
// those that show no words carry a tooltip with their name, which is their name for a screen reader too. The line of
// a setting that is not in use (spec FR-050) is the header's as well; the lane shows it at its own top, where it
// stands by the header in both arrangements.

/**
 * The lane's setting: its [name] ("Volume", "Distortion · Tone") and its [value] in the setting's own unit as [scale]
 * writes it, on a button that opens the list of settings ([onClick]). Where the button is given less room than its
 * content, the name is shortened with its beginning and its end kept; the value is never shortened. A screen reader
 * is given both with what the button does ("Volume, −6.0dB, choose a setting").
 *
 * The value has the room of its scale's widest reading whatever it reads now ([rememberValueRoom]), so the button is
 * as wide for "−∞" as for "−45.3dB" and what stands after it in the header keeps its place while the value changes.
 *
 * With [live] (spec FR-040) the value is written in the draw phase from what the source says at each frame, in the
 * composed value's place, and made again only when a figure of its readout changes; nothing composes for it, and the
 * words a screen reader is given stay the composed ones. The caller passes the source only while the project plays and the
 * setting follows its curve.
 *
 * **Beside the point bar** (spec FR-024, FR-053) the caller passes the readout's rooms as [beside] and gives the
 * button the width that the two share. The name says which setting is edited and stands nowhere else, and the
 * setting's value is the least needed of the three while a point is stepped, so the button takes the first of these
 * arrangements that fits and leaves the readout the rest:
 * 1. the name whole with the value, the readout on one line;
 * 2. the name whole with the value, the readout in two lines, where the height holds them;
 * 3. the name whole, the value left out, the readout on one line;
 * 4. the name whole, the value left out, the readout in two lines;
 * 5. the name shortened, the value left out, the readout in two lines, with the button a touch target wide at the least;
 * 6. no readout, and the button as it is without a bar: the value whole and the name shortened as needed.
 *
 * Which of them holds depends on the width the button is given, so it is settled when the button is measured and
 * nothing composes for it. A value that is left out takes no room, is not drawn and its [live] source is not read;
 * the words for a screen reader are the name and the value all the same. The button is no wider than the arrangement
 * needs, so what it leaves of its width holds the readout as [ReadoutRoom.within] sets it.
 */
@Composable
internal fun LaneSettingButton(
    name: String,
    value: Float,
    scale: SettingScale,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    live: LiveValue? = null,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
    /** The rooms of the point bar's readout while the bar stands after the button and shares its width; null without a bar. */
    beside: ReadoutRoom? = null,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val fill = colors.surfaceContainerHigh
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    val written = scale.format(value)
    val valueStyle = TembraTheme.typographyExtras.tabularParam
    val room = rememberValueRoom(scale, valueStyle)
    // No tick and no second layout without a source: a value that follows no curve is the composed text alone.
    val drawn = if (live != null) rememberDrawnValue(live, scale, valueStyle, colors.onSurface) else null
    val gap = with(LocalDensity.current) { spacing.sm.roundToPx() }
    Layout(
        content = {
            Text(
                text = name,
                modifier = Modifier.semantics { hideFromAccessibility() },
                style = TembraTheme.typography.labelMedium,
                color = if (hovered || pressed) colors.onSurface else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            // The composed value keeps its room in either case; with a source it is not drawn and the source's is, in its place.
            // The node's bounds are the value's whole place: the room of the scale's widest reading, and what a reading
            // longer than that was given when it came.
            Text(
                text = written,
                modifier = Modifier.semantics { hideFromAccessibility() }.leastWidth(room).then(drawn?.modifier ?: Modifier),
                style = valueStyle,
                color = colors.onSurface,
                maxLines = 1,
            )
        },
        modifier = modifier
            .testTagIfSet(testTag)
            .focusIdentity(testTag)
            .hoverArea(hovered, TembraShapes.small)
            .heightIn(min = spacing.touchTargetMin)
            .widthIn(min = spacing.touchTargetMin)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
            .drawBehind {
                val radius = CornerRadius(TembraShapes.small.toPx())
                drawRoundRect(fill, cornerRadius = radius)
                if (focused) drawFocusRing(ringColor, ring.toPx(), radius)
            }
            .semantics { contentDescription = AutomationCopy.settingButton(name, written) }
            .padding(horizontal = spacing.sm),
        measurePolicy = remember(gap, room, beside) { SettingButtonPolicy(gap, room, beside) },
    )
}

/**
 * The setting button's one row inside its padding: the name, then the value [gap] after it, each in the middle of the
 * button's height. The value is measured first and whole and the name has what is left, where it gives way in its
 * middle.
 *
 * With a readout [beside] the button, the two share the width the button is given, in the order the button's
 * documentation sets out. The value's width is taken as [room], its scale's widest reading, since the arrangement is
 * chosen before anything is measured: a value that is left out is neither measured nor placed, so that nothing is
 * drawn for it and a playing value's source is not read.
 */
private class SettingButtonPolicy(private val gap: Int, private val room: Int, private val beside: ReadoutRoom?) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val nameWords = measurables[NAME]
        val valueWords = measurables[VALUE]
        val wide = constraints.maxWidth
        val tall = constraints.maxHeight
        val bounded = constraints.hasBoundedWidth

        // The least the button is comes with the constraints: its touch target's width, less the padding.
        val alone = if (beside != null && bounded) nameAlone(beside, nameWords.maxIntrinsicWidth(tall), wide, tall, constraints.minWidth) else VALUE_STAYS
        val value = if (alone == VALUE_STAYS) valueWords.measure(Constraints(maxWidth = wide, maxHeight = tall)) else null
        val nameRoom = when {
            value == null -> alone
            bounded -> (wide - value.width - gap).coerceAtLeast(0)
            else -> Constraints.Infinity
        }
        val name = nameWords.measure(Constraints(maxWidth = nameRoom, maxHeight = tall))
        val valueWidth = if (value == null) 0 else gap + value.width
        val width = constraints.constrainWidth(name.width + valueWidth)
        val height = constraints.constrainHeight(max(name.height, value?.height ?: 0))
        return layout(width, height) {
            name.placeRelative(0, Alignment.CenterVertically.align(name.height, height))
            if (value != null) value.placeRelative(name.width + gap, Alignment.CenterVertically.align(value.height, height))
        }
    }

    /**
     * The width the name is given where the value is left out for the sake of [readout], in a button that has [wide]
     * by [tall] pixels, is [least] wide whatever it holds and whose name is [whole] pixels long: all of it where the
     * name whole leaves the readout a place, and what the readout's two lines leave where the name has to be
     * shortened for them. [VALUE_STAYS] where the value does not give way: the name whole and the value leave the
     * readout a place, or nothing the button gives up does.
     */
    private fun nameAlone(readout: ReadoutRoom, whole: Int, wide: Int, tall: Int, least: Int): Int = when {
        readout.within(wide - max(whole + gap + room, least), tall) > 0 -> VALUE_STAYS
        readout.within(wide - max(whole, least), tall) > 0 -> wide
        readout.stacks(tall) && wide - readout.stacked >= least -> wide - readout.stacked
        else -> VALUE_STAYS
    }

    private companion object {
        /** The button's words in the order they are composed in. */
        const val NAME = 0
        const val VALUE = 1

        /** [nameAlone]'s answer where the value is on show: no width, which no name is given. */
        const val VALUE_STAYS = -1
    }
}

/**
 * The lane's automation switch (spec FR-042): the app's switch in a 44 dp target, [on] while the setting follows its
 * curve; [onChange] is given what a tap asks for. Not [enabled] for a setting without a curve, which has nothing to
 * switch: it is drawn dimmed, reads as unavailable and reports nothing. Named "Automation" by its tooltip and for a
 * screen reader, which adds the switch's state ("Automation, on").
 */
@Composable
internal fun LaneSwitch(
    on: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
) {
    // The design's switch has a 48 dp target by Material's default; the project's is 44 dp, as on an effect's card.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides TembraTheme.spacing.touchTargetMin) {
        TembraToggle(
            checked = on,
            onCheckedChange = { if (enabled) onChange(it) },
            modifier = modifier
                .then(if (enabled) Modifier else Modifier.alpha(UNAVAILABLE_ALPHA))
                .semantics {
                    contentDescription = AutomationCopy.automation
                    if (!enabled) disabled()
                },
            testTag = testTag,
            tooltip = AutomationCopy.automation,
            interactionSource = interactionSource,
        )
    }
}

/**
 * "Record moves" (spec FR-031): arms the lane's setting, so that the moves of its control are written while the
 * project plays, or disarms it; [onChange] is given what a press asks for. A 44 dp round target, as the app's icon
 * buttons are, with the record ring drawn in it: a ring round a dot, in `onSurfaceVariant` at rest (`onSurface` over
 * a `surfaceContainerHigh` disc on hover) and lit in the record colour while [armed]. Not [enabled] while a count-in
 * or a take runs (spec FR-038): drawn dimmed, it reads as unavailable and reports nothing, and still names itself on
 * hover. Named "Record moves" by its tooltip; a screen reader hears its state with it ("Record moves, armed").
 */
@Composable
internal fun LaneRecord(
    armed: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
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
        armed -> TembraTheme.daw.record
        lifted -> colors.onSurface
        else -> colors.onSurfaceVariant
    }.let { if (enabled) it else it.copy(alpha = UNAVAILABLE_ALPHA) }
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    val name = AutomationCopy.recordState(armed)
    TembraTooltip(text = AutomationCopy.recordMoves, interactionSource = source, modifier = modifier) {
        Box(
            modifier = Modifier
                .testTagIfSet(testTag)
                .focusIdentity(testTag)
                .size(spacing.touchTargetMin)
                .drawWithCache {
                    // The ring's stroke is an object: it is made once for a size and a density, outside the draw, which makes nothing.
                    val radius = size.minDimension / 2
                    val recordRing = RecordRingRadius.toPx()
                    val recordStroke = Stroke(width = RecordRingStroke.toPx())
                    val recordDot = RecordDotRadius.toPx()
                    val focusRing = ring.toPx()
                    onDrawBehind {
                        if (lifted) drawCircle(color = disc, radius = radius)
                        drawCircle(color = glyph, radius = recordRing, style = recordStroke)
                        drawCircle(color = glyph, radius = recordDot)
                        if (focused) drawFocusRing(ringColor, focusRing, CornerRadius(radius))
                    }
                }
                // A disabled clickable reports no hover: an unavailable button tracks it itself, so it still names itself (FR-011).
                .then(if (enabled) Modifier else Modifier.hoverable(source))
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button) { onChange(!armed) }
                .semantics { contentDescription = name },
        )
    }
}

/**
 * The lane's menu (spec FR-028, FR-044; contracts/automation-ui.md §5): the app's "…" button, named "More" by its
 * tooltip and for a screen reader, and the menu that hangs from it while [expanded], with its two entries, "Select
 * all" above "Clear automation". [onOpen] is a press on the button, [onDismiss] what closes the menu, a chosen entry
 * included, and [onSelectAll] and [onClear] the entry chosen. Both are listed whatever the lane shows, so that the
 * menu reads the same on every lane, and each is available only where it has something to do. "Select all" where the
 * lane [canSelectAll]: a setting without a curve has no point to select, and none is selected while a count-in or a
 * take runs. "Clear automation" where the lane [canClear]: a setting without a curve has nothing to clear, and no
 * curve is cleared while a count-in or a take runs (spec FR-038). The button opens the menu either way.
 *
 * `compose-component-design`: [modifier] goes to the root, which is the menu's own box. The box has the button's size
 * and the menu takes no room in it, so an arrangement measures and places this part as it would the button alone.
 */
@Composable
internal fun LaneMenu(
    expanded: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    canSelectAll: Boolean = true,
    canClear: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
) {
    val items = remember(canSelectAll, canClear) {
        listOf(
            MenuItemSpec(MENU_SELECT_ALL, AutomationCopy.selectAll, enabled = canSelectAll),
            MenuItemSpec(MENU_CLEAR, AutomationCopy.clearAutomation, enabled = canClear),
        )
    }
    TembraMenu(
        expanded = expanded,
        onDismiss = onDismiss,
        items = items,
        onSelect = { entry ->
            when (entry) {
                MENU_SELECT_ALL -> onSelectAll()
                MENU_CLEAR -> onClear()
            }
        },
        modifier = modifier,
        rowTagPrefix = MENU_ROW_TAGS,
    ) {
        TransportButton(
            icon = TembraIcon.MoreVert,
            description = AutomationCopy.more,
            onClick = onOpen,
            interactionSource = interactionSource,
            testTag = testTag,
        )
    }
}

/**
 * Close: hides the lane ([onClick]). The app's icon button with the close glyph, named "Hide automation" by its
 * tooltip and for a screen reader, and "Hide master automation" on the [master] row.
 */
@Composable
internal fun LaneClose(
    master: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
) {
    TransportButton(
        icon = TembraIcon.Close,
        description = AutomationCopy.close(master),
        onClick = onClick,
        modifier = modifier,
        interactionSource = interactionSource,
        testTag = testTag,
    )
}

/**
 * The one line of a lane whose setting its effect is not using (spec FR-050; contracts/automation-ui.md §5): [reason],
 * "Not in use: this band is a cut" or "Not in use: the delay follows the tempo", in the header's grey. Words alone:
 * they take no touch, so what lies under them answers as if they were not there, and where they are given less room
 * than they ask for they are shortened at their end. The lane's name for a screen reader says "not in use"; the line
 * adds why.
 */
@Composable
internal fun LaneUnusedLine(reason: String, modifier: Modifier = Modifier) {
    Text(
        text = reason,
        modifier = modifier,
        style = TembraTheme.typography.labelSmall,
        color = TembraTheme.colors.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The height of [LaneUnusedLine] in pixels: one line of its type, whatever it says. What stands under it keeps clear of it by this. */
@Composable
internal fun unusedLineHeight(): Int = with(LocalDensity.current) { TembraTheme.typography.labelSmall.lineHeight.toPx().roundToInt() }

/** How an unavailable control is drawn, as the app's other controls are. */
private const val UNAVAILABLE_ALPHA = 0.38f

/** The menu's entries, and what its rows' tags begin with: `automation.lane.menu`, taken from the entries' builder. */
private const val MENU_SELECT_ALL = "selectAll"
private const val MENU_CLEAR = "clear"
private val MENU_ROW_TAGS = AutomationTestTags.laneMenuEntry("").removeSuffix(".")

/** The record ring of "Record moves": a ring as wide as the track's arm circle, round a dot. */
private val RecordRingRadius = 8.dp
private val RecordRingStroke = 2.dp
private val RecordDotRadius = 3.dp
