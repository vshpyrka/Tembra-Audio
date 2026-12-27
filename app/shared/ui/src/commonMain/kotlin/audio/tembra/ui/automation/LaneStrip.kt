package audio.tembra.ui.automation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.MultiContentMeasurePolicy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.DotSize
import kotlin.math.max
import kotlin.math.min

/**
 * The 48 dp arrangement of a lane's header between the track's strip and the lane (feature 015,
 * contracts/automation-ui.md §2 and §5; spec FR-011, FR-016, FR-024, FR-028, FR-031, FR-042, FR-044, FR-053): from
 * the leading edge the setting button with the setting's name and its value, the automation switch, "Record moves",
 * the menu and Close, each a part of `LaneHeader.kt`. While points of the lane's curve are selected the point bar
 * ([PointBar]) stands in the place of the switch, "Record moves", the menu and Close, and the setting button stays;
 * while a count-in or a take runs the four stand there whatever is selected, since the switch and Close keep working
 * then (spec FR-038) and the bar could change nothing. The header column, which is narrower than any window, has an
 * arrangement of its own ([LaneColumn]).
 *
 * The setting button shows [lane]'s value at the session's place through composition and, while the project is
 * [playing] and [live] is given, the source's value drawn at each frame. The switch is unavailable while the setting
 * has no curve and otherwise asks for the other state; "Record moves" arms the setting or disarms it, and is
 * unavailable while a count-in or a take runs; the menu ("More") offers "Select all", which selects every point of
 * the setting's curve (spec FR-028) and is unavailable while the curve has no point, while a count-in or a take runs
 * and while the pass that is being recorded holds the curve, and "Clear automation", which removes the setting's
 * curve and is unavailable while the setting has none and while a count-in or a take runs; Close hides the lane of
 * its row. [row] is the row's place from 0, which the parts' tags carry.
 *
 * The bar's readout is one selected point's value and its place in [signature], or the number of several; the bar
 * steps, moves and removes what is selected through [callbacks]. A selection the curve does not have counts as none,
 * as in the lane.
 *
 * With [leadsWithTrack] the strip stands in the track's place and says whose lane it is: a disc in the track's colour
 * and the track's name before the setting button; the master's strip, which is no track's, its name alone after the
 * disc's empty place.
 *
 * **Its width.** The strip is as wide as its caller makes it, a phone's window at the least, and where that is less
 * than its content the parts give way in a fixed order, never a control: every control keeps its touch target and the
 * track's disc its place. Without a bar the setting's value is written whole and has its constant room, and the
 * setting's name is shortened, its beginning and its end kept. The four controls take 176 dp: a phone's 360 dp leave
 * the setting button 184 dp, and in the short arrangement, after the track's disc, 154 dp, where "Volume" with its
 * value leaves the track's name less than it is shown from.
 *
 * While the bar is up the setting's name comes first: it says which setting is edited and stands nowhere else, and
 * the setting's playing value is the least needed of the three while a point is stepped. Of what the bar's buttons
 * and the disc leave, the first of these arrangements that fits is taken:
 * 1. the setting's name whole with its value, the readout on one line;
 * 2. the name whole with its value, the readout in two lines, its value over its place, where the height holds them;
 * 3. the name whole, the setting's value left out, the readout on one line;
 * 4. the name whole, no value, the readout in two lines;
 * 5. the name shortened as the setting button shortens it, in a button no narrower than a touch target, no value, the
 *    readout in two lines;
 * 6. no readout, since the lane shows the same words by the point, and the setting button as it is without a bar.
 *
 * The setting button makes the choice where it is measured ([LaneSettingButton]), so nothing composes for it, and its
 * value is on show again as soon as no point is selected. The readout's room is that of its setting's widest reading
 * ([rememberReadoutRoom]) and not of the words it shows now, so no button moves while a point is stepped. The track's
 * name comes last in either case: it has what the others leave, shortened at its end, and is left out where a few
 * letters would remain.
 *
 * The setting button opens the list of its row's settings ([SettingList] of [LaneUi.settings]; spec FR-012), which
 * hangs from the button; whether it is open is the strip's own, as a picker's is. A setting chosen there is reported
 * with the lane's row, and the lane then shows it. The button and its list stay at hand beside the point bar and
 * while a count-in or a take runs (spec FR-038). The list is laid out in the button's own box and takes no room there,
 * so the strip measures and places the button as it would alone. The menu hangs from its own button in the same way,
 * and whether it is open is the strip's own too.
 */
@Composable
internal fun LaneStrip(
    lane: LaneUi,
    row: Int,
    /** The setting's playing value for the setting button's readout; null when it follows no curve. */
    live: LiveValue?,
    callbacks: AutomationCallbacks,
    modifier: Modifier = Modifier,
    playing: Boolean = false,
    /** The project's time signature, for the place the point bar's readout shows. */
    signature: TimeSignature = TimeSignature.Default,
    /** The short arrangement (`LaneLayout.Short`): the strip stands in the track's place and leads with the track's colour and name. */
    leadsWithTrack: Boolean = false,
) {
    val spacing = TembraTheme.spacing
    // The parts' callbacks hold the setting and the row, not the lane: the lane is another object ten times a second
    // while its value plays, and the switch and Close have nothing to do with that. The parts are given the lane's
    // fields for the same reason.
    val target = lane.target
    val owner = lane.owner
    val scale = lane.scale
    val title = lane.title
    val value = lane.value
    val ownerName = lane.ownerName
    val colorIndex = lane.colorIndex
    val on = lane.on
    val switchable = lane.curve != null
    val armed = lane.armed
    val locked = lane.locked
    // "Select all" selects where a tap on the lane would: no point during a take, and none of the working curve of the
    // pass that is being recorded.
    val selectable = lane.pointCount > 0 && !locked && !lane.written
    val settings = lane.settings
    var listOpen by remember { mutableStateOf(false) }

    // The selection the curve has, as the lane draws it: another counts as none. While a take or a count-in runs the
    // strip is the lane's header whatever is selected: its switch and Close are among what keeps working then.
    val selection = lane.selection?.takeIf { !locked && it.count >= 1 && it.first >= 0 && it.last < lane.pointCount }
    val count = selection?.count ?: 0
    val readout = if (selection == null) {
        null
    } else {
        val point = if (count == 1) lane.curve?.points?.getOrNull(selection.first) else null
        remember(point, count, scale, signature) {
            if (point != null) AutomationCopy.pointReadout(PointReadout.of(point.beats, point.value, scale, signature)) else AutomationCopy.points(count)
        }
    }
    // The readout's rooms are asked only while there is a bar to arrange: the setting button shares its width by them.
    val readoutRoom = if (selection == null) null else rememberReadoutRoom(scale)
    val density = LocalDensity.current

    val lead: @Composable () -> Unit = {
        if (leadsWithTrack) {
            val tints = TembraTheme.daw.trackTints
            // The master is no track and has no colour of one (spec FR-006): its strip keeps the disc's place, empty, so
            // that "Master" starts where a track's name does.
            val disc = Modifier.padding(start = spacing.md, end = spacing.sm).size(DotSize)
            Box(if (owner is RackTarget.Track) disc.background(tints[colorIndex.mod(tints.size)], CircleShape) else disc)
            Text(
                text = ownerName,
                modifier = Modifier.testTag(AutomationTestTags.track(row)),
                style = TembraTheme.typography.labelLarge,
                color = TembraTheme.colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    val setting: @Composable () -> Unit = {
        // The list's box is the button's: it has the button's size and hands it the strip's constraints as they are.
        SettingList(
            expanded = listOpen,
            list = settings,
            current = target,
            onDismiss = { listOpen = false },
            onChoose = { chosen -> callbacks.onChooseSetting(owner, chosen) },
            master = owner == RackTarget.Master,
        ) {
            LaneSettingButton(
                name = title,
                value = value,
                scale = scale,
                onClick = { listOpen = true },
                live = if (playing) live else null,
                testTag = AutomationTestTags.setting(row),
                beside = readoutRoom,
            )
        }
    }
    val trailing: @Composable () -> Unit = {
        if (readout != null) {
            PointBar(
                readout = readout,
                count = count,
                onStep = callbacks.onStep,
                onNudge = callbacks.onNudge,
                onDelete = callbacks.onDeleteSelection,
            )
        } else {
            LaneSwitch(
                on = on,
                onChange = { asked -> callbacks.onSetOn(target, asked) },
                enabled = switchable,
                testTag = AutomationTestTags.switch(row),
            )
            LaneRecord(
                armed = armed,
                onChange = { asked -> callbacks.onArm(target, asked) },
                enabled = !locked,
                testTag = AutomationTestTags.record(row),
            )
            // Whether the menu is open is remembered here, with the controls: when the point bar takes their place the
            // menu leaves with them, and it is closed when they are back.
            var menuOpen by remember { mutableStateOf(false) }
            LaneMenu(
                expanded = menuOpen,
                onOpen = { menuOpen = true },
                onDismiss = { menuOpen = false },
                onSelectAll = { callbacks.onSelectAll(target) },
                onClear = { callbacks.onClear(target) },
                canSelectAll = selectable,
                canClear = switchable && !locked,
                testTag = AutomationTestTags.menu(row),
            )
            LaneClose(
                master = owner == RackTarget.Master,
                onClick = { callbacks.onCloseLane(owner) },
                testTag = AutomationTestTags.close(row),
            )
        }
    }
    val nameGap = with(density) { spacing.sm.roundToPx() }
    val nameLeast = with(density) { spacing.touchTargetMin.roundToPx() }
    Layout(
        contents = listOf(lead, setting, trailing),
        modifier = modifier.height(spacing.automationLaneStrip),
        measurePolicy = remember(readoutRoom, nameGap, nameLeast) { LaneStripPolicy(readoutRoom, nameGap, nameLeast) },
    )
}

/**
 * The strip's one row, its three contents from the leading edge: what leads (nothing, or the track's disc and its
 * name), the setting button, and what trails it (the controls, or the point bar when [readoutRoom] is given). Each
 * part stands beside the last, in the middle of the strip's height.
 *
 * The width is shared in the order the strip's documentation gives. The disc and the controls, or the bar's buttons,
 * are measured whole. The setting button is given all that they leave: without a bar it writes its value whole and
 * shortens its name; beside the bar it was given the readout's rooms too, and takes no more than leaves the readout
 * its place. The readout then has the room that the button left ([ReadoutRoom.within]), and the bar is made exactly
 * its buttons and that room wide. The track's name has what neither took, less the [nameGap] before the button, when
 * that is its whole width or [nameLeast] at the least, and no size otherwise.
 */
private class LaneStripPolicy(
    private val readoutRoom: ReadoutRoom?,
    private val nameGap: Int,
    private val nameLeast: Int,
) : MultiContentMeasurePolicy {
    override fun MeasureScope.measure(measurables: List<List<Measurable>>, constraints: Constraints): MeasureResult {
        val lead = measurables[LEAD]
        val trailing = measurables[TRAILING]
        val bounded = constraints.hasBoundedWidth
        val tall = constraints.maxHeight
        val whole = Constraints(maxHeight = tall)

        // What never gives way: the track's disc, and the controls or the bar's buttons.
        val disc = lead.firstOrNull()?.measure(whole)
        val discWidth = disc?.width ?: 0
        val controls = if (readoutRoom == null) trailing.map { it.measure(whole) } else emptyList()
        val buttons = if (readoutRoom == null) controls.sumOf { it.width } else trailing.first().minIntrinsicWidth(tall)
        val shared = if (bounded) (constraints.maxWidth - discWidth - buttons).coerceAtLeast(0) else Constraints.Infinity

        // The setting button in what those leave, and the readout in what the button did not take.
        val setting = measurables[SETTING].first().measure(Constraints(maxWidth = shared, maxHeight = tall))
        val words = when {
            readoutRoom == null -> 0
            bounded -> readoutRoom.within(shared - setting.width, tall)
            else -> readoutRoom.line
        }

        // The track's name last: whole where it fits, shortened down to a few letters, and else with no size.
        val nameRoom = if (bounded) shared - words - setting.width - nameGap else Constraints.Infinity
        val name = lead.getOrNull(NAME)?.let { part ->
            val least = min(part.maxIntrinsicWidth(tall), nameLeast)
            part.measure(if (nameRoom >= least) Constraints(maxWidth = nameRoom, maxHeight = tall) else Constraints.fixed(0, 0))
        }
        val nameWidth = name?.width ?: 0
        val gap = if (nameWidth > 0) nameGap else 0

        val bar = if (readoutRoom == null) null else trailing.first().measure(Constraints(minWidth = buttons + words, maxWidth = buttons + words, maxHeight = tall))
        val width = constraints.constrainWidth(discWidth + nameWidth + gap + setting.width + (bar?.width ?: buttons))
        val height = constraints.constrainHeight(max(setting.height, bar?.height ?: controls.maxOfOrNull { it.height } ?: 0))
        return layout(width, height) {
            var x = 0
            if (disc != null) {
                disc.placeRelative(x, Alignment.CenterVertically.align(disc.height, height))
                x += disc.width
            }
            if (name != null) {
                name.placeRelative(x, Alignment.CenterVertically.align(name.height, height))
                x += name.width + gap
            }
            setting.placeRelative(x, Alignment.CenterVertically.align(setting.height, height))
            x += setting.width
            if (bar != null) bar.placeRelative(x, Alignment.CenterVertically.align(bar.height, height))
            for (control in controls) {
                control.placeRelative(x, Alignment.CenterVertically.align(control.height, height))
                x += control.width
            }
        }
    }

    private companion object {
        /** The strip's contents in the order they are given in. */
        const val LEAD = 0
        const val SETTING = 1
        const val TRAILING = 2

        /** The track's name among what leads, after the disc. */
        const val NAME = 1
    }
}
