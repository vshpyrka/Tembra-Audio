package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.ui.designsystem.TembraToggle
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * The pattern's controls under the toolbar (feature 014, contracts/pads-ui.md §4; spec FR-029, FR-035): [slots], the
 * controls that stand in the row, from the start in their order, 8 dp apart, each line at least 44 dp high. Where one
 * line does not hold them they go on in a second one, so nothing is ever cut: every control of a window of 840 dp or
 * more, and a control that larger fonts made wider than it declared. Without a control the row takes no room.
 *
 * Which controls are given to the row is [controlsInRow]'s to say; the others are the overflow's ([PadsOverflowMenu]).
 */
@Composable
internal fun PatternControls(slots: ImmutableList<PadsControlSlot>, modifier: Modifier = Modifier) {
    if (slots.isEmpty()) return
    Layout(
        content = {
            for (slot in slots) {
                key(slot.id) { Box(modifier = Modifier.testTag(PadsTestTags.control(slot.id)), contentAlignment = Alignment.Center) { slot.content() } }
            }
        },
        modifier = modifier.fillMaxWidth().padding(horizontal = PadsLayout.Margin).padding(bottom = RowFoot).testTag(PadsTestTags.CONTROLS),
    ) { measurables, constraints ->
        val gap = ControlGap.roundToPx()
        val lineGap = LineGap.roundToPx()
        val least = MinLine.roundToPx()
        val room = constraints.maxWidth
        val placeables = measurables.map { it.measure(Constraints(maxWidth = room)) }
        // Where each control goes: its x, and the line it stands on.
        val xs = IntArray(placeables.size)
        val lines = IntArray(placeables.size)
        val heights = ArrayList<Int>()
        var x = 0
        var line = 0
        var height = least
        placeables.forEachIndexed { index, placeable ->
            if (x > 0 && x + placeable.width > room) {
                heights += height
                line++
                x = 0
                height = least
            }
            xs[index] = x
            lines[index] = line
            x += placeable.width + gap
            height = maxOf(height, placeable.height)
        }
        heights += height
        val tops = IntArray(heights.size)
        for (index in 1 until heights.size) tops[index] = tops[index - 1] + heights[index - 1] + lineGap
        layout(room, tops.last() + heights.last()) {
            placeables.forEachIndexed { index, placeable ->
                val at = lines[index]
                placeable.placeRelative(xs[index], tops[at] + (heights[at] - placeable.height) / 2)
            }
        }
    }
}

/**
 * The controls of the pattern on show for the row and the overflow ([patternControls]), made again only when what
 * they show changed: the row's slots are compared by identity, so a state that changes something else leaves them be.
 */
@Composable
internal fun rememberPatternControls(state: PadsUiState.Sequencer, callbacks: PadsCallbacks): ImmutableList<PadsControlSlot> {
    val shown = PatternControlsUi.of(state)
    return remember(shown, callbacks) { patternControls(shown, callbacks) }
}

/** [patternControls] of what [state] shows. */
internal fun patternControls(state: PadsUiState.Sequencer, callbacks: PadsCallbacks): ImmutableList<PadsControlSlot> =
    patternControls(PatternControlsUi.of(state), callbacks)

/**
 * The pattern's controls in FR-029's order (contracts/pads-ui.md §4), each written once as a [PadsControlSlot]: the
 * kit, the mode, Loop, the swing, the pattern's length, the beats, the placement, Follow and "Clear pattern". The kit
 * picker, the mode switch and Loop stand in the row of a window of every width (spec FR-045, FR-039, FR-053); the
 * swing (FR-050), the pattern's length (FR-027), "Beats" (FR-058), the placement (FR-030), Follow (FR-034) and "Clear
 * pattern" (FR-060) a window under 600 dp puts in the overflow: a switch's entry turns it at once, Clear pattern's
 * acts at once, the others open a sheet with their control. The placement's entry reads where the clip lies.
 */
private fun patternControls(shown: PatternControlsUi, callbacks: PadsCallbacks): ImmutableList<PadsControlSlot> = persistentListOf(
    PadsControlSlot(
        id = KIT_ID,
        label = PadsCopy.kit,
        width = KitPickerWidth,
        compact = true,
        content = { KitPicker(shown.kit, callbacks.onKit, enabled = shown.editable) },
    ),
    PadsControlSlot(
        id = MODE_ID,
        label = PadsCopy.mode,
        width = ModeSwitchWidth,
        compact = true,
        content = { ModeSwitch(shown.mode, callbacks.onMode) },
    ),
    PadsControlSlot(
        id = LOOP_ID,
        label = PadsCopy.loop,
        width = LoopControlWidth,
        compact = true,
        icon = TembraIcon.Repeat,
        checked = shown.loop,
        onEntry = { callbacks.onLoop(!shown.loop) },
        content = { LoopControl(checked = shown.loop, onCheckedChange = callbacks.onLoop) },
    ),
    PadsControlSlot(
        id = SWING_ID,
        label = PadsCopy.swingName,
        width = SwingStepperWidth,
        content = { SwingStepper(shown.swing, callbacks.onSwing, callbacks.onSwingEnd, enabled = shown.editable) },
    ),
    PadsControlSlot(
        id = LENGTH_ID,
        label = PadsCopy.patternLength,
        width = LengthPillWidth,
        content = { PatternLengthMenu(shown.bars, callbacks.onPatternLength, enabled = shown.editable) },
    ),
    PadsControlSlot(
        id = BEATS_ID,
        label = PadsCopy.beats,
        width = BeatsPillWidth,
        content = { BeatsMenu(shown.beats, callbacks.onBeat, enabled = shown.editable) },
    ),
    PadsControlSlot(
        id = PLACEMENT_ID,
        label = shown.placement.text,
        width = PlacementWidth,
        content = { PlacementControl(shown.placement, callbacks.onShorter, callbacks.onLonger, enabled = shown.editable) },
    ),
    PadsControlSlot(
        id = FOLLOW_ID,
        label = PadsCopy.follow,
        width = FollowControlWidth,
        checked = shown.follow,
        onEntry = { callbacks.onFollow(!shown.follow) },
        content = { FollowControl(checked = shown.follow, onCheckedChange = callbacks.onFollow) },
    ),
    PadsControlSlot(
        id = CLEAR_ID,
        label = PadsCopy.clearPattern,
        width = ClearPatternWidth,
        // An action: its overflow entry acts at once, as the button does, and is unavailable when the button is.
        onEntry = callbacks.onClearPattern,
        enabled = shown.editable,
        content = { ClearPatternButton(callbacks.onClearPattern, enabled = shown.editable) },
    ),
)

/**
 * The Loop switch (spec FR-053; contracts/pads-ui.md §4): the `Repeat` glyph and, after it, the design system's
 * switch, named "Loop" for assistive technology and in its hint. The glyph takes the switch's colour while Loop is on,
 * so the state reads from either; it is decoration, the switch alone is the control. 44 dp high, as the row's line is.
 */
@Composable
internal fun LoopControl(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = TembraTheme.colors
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = TembraIcons.vector(TembraIcon.Repeat),
            contentDescription = null,
            tint = if (checked) colors.secondary else colors.onSurfaceVariant,
            modifier = Modifier.size(LoopGlyph).testTag(PadsTestTags.LOOP_GLYPH),
        )
        TembraToggle(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { contentDescription = PadsCopy.loop },
            testTag = PadsTestTags.LOOP,
            tooltip = PadsCopy.loop,
        )
    }
}

/**
 * The Follow switch (spec FR-034; contracts/pads-ui.md §4): the word "Follow" and, after it, the design system's
 * switch, named "Follow" for assistive technology and in its hint; the word is the switch's label, not a second
 * control. Off at first. 44 dp high, as the row's line is.
 */
@Composable
internal fun FollowControl(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = PadsCopy.follow,
            style = TembraTheme.typography.labelMedium,
            color = TembraTheme.colors.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics {},
        )
        TembraToggle(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { contentDescription = PadsCopy.follow },
            testTag = PadsTestTags.FOLLOW,
            tooltip = PadsCopy.follow,
        )
    }
}

/**
 * How many of [slots], from the first, stand in the controls row (spec FR-035; contracts/pads-ui.md §4): in a window
 * under 600 dp exactly the controls marked for it, whatever room there is; in a medium one as many as fit [room], the
 * row's width between its margins, by the widths they declare, scaled with the fonts ([fontScale]); from 840 dp all of
 * them. The rest are the overflow's.
 */
internal fun controlsInRow(slots: List<PadsControlSlot>, windowWidth: WindowWidth, room: Dp, fontScale: Float): Int = when (windowWidth) {
    WindowWidth.Compact -> slots.indexOfFirst { !it.compact }.let { first -> if (first < 0) slots.size else first }
    WindowWidth.Medium -> {
        val scale = fontScale.coerceAtLeast(1f)
        var used = 0.dp
        var count = 0
        for (slot in slots) {
            val next = used + slot.width * scale + if (count > 0) ControlGap else 0.dp
            if (next > room) break
            used = next
            count++
        }
        count
    }
    WindowWidth.Expanded -> slots.size
}

private const val KIT_ID = "kit"
private const val MODE_ID = "mode"
private const val LOOP_ID = "loop"
private const val SWING_ID = "swing"
private const val LENGTH_ID = "length"
private const val PLACEMENT_ID = "placement"
private const val FOLLOW_ID = "follow"
private const val BEATS_ID = "beats"
private const val CLEAR_ID = "clearPattern"

/** The kit's pill with the longest of the four names, and the two segments. */
private val KitPickerWidth: Dp = 104.dp
private val ModeSwitchWidth: Dp = 112.dp
private val LoopGlyph: Dp = 20.dp

/** The glyph and the switch's target, the design system's 48 dp minimum, with room for whole-pixel rounding. */
private val LoopControlWidth: Dp = LoopGlyph + 52.dp

/** The pill with "4 bars"; the readout with "bars 13–16" and the two 44 dp buttons; the word and the switch. */
private val LengthPillWidth: Dp = 104.dp
private val PlacementWidth: Dp = 232.dp
private val FollowControlWidth: Dp = 96.dp

/** The pill with "Beats", and the one with "Clear pattern". */
private val BeatsPillWidth: Dp = 80.dp
private val ClearPatternWidth: Dp = 136.dp
private val ControlGap: Dp = 8.dp
private val LineGap: Dp = 4.dp
private val MinLine: Dp = 44.dp
private val RowFoot: Dp = 4.dp
