package audio.tembra.ui.automation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import audio.tembra.core.effects.RackTarget
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraTheme

/**
 * The header column's arrangement of a lane's header, under the track's header (feature 015,
 * contracts/automation-ui.md §1, §2; spec FR-011, FR-016, FR-028, FR-031, FR-042, FR-044): the same parts as
 * [LaneStrip] in two rows, each a touch target high as the row's geometry has them (`RowGeometry.ROW_COLUMN_OPEN`),
 * because the column is narrower than the strip's one row of them: the setting button with the setting's name and its
 * value, and under it the automation switch, "Record moves", the menu and Close, whose four touch targets are 176 dp
 * of the column's 200 dp. As wide as its caller makes it; where the setting's name and value ask for more, the name
 * is shortened, its beginning and its end kept.
 *
 * What each part shows and reports is what it does in the strip; [row] is the row's place from 0, which the parts'
 * tags carry. The setting button opens the list of its row's settings as it does there ([SettingList]; spec FR-012),
 * also while a count-in or a take runs (spec FR-038); the list hangs from the button and takes no room in the column.
 * The menu hangs from its own button likewise, with "Select all" and "Clear automation" as the strip's has them, and
 * whether either is open is the column's own. The point bar joins the column with its own story.
 */
@Composable
internal fun LaneColumn(
    lane: LaneUi,
    row: Int,
    /** The setting's playing value for the setting button's readout; null when it follows no curve. */
    live: LiveValue?,
    callbacks: AutomationCallbacks,
    modifier: Modifier = Modifier,
    playing: Boolean = false,
) {
    // The parts' callbacks hold the setting and the row, not the lane, as the strip's do.
    val target = lane.target
    val owner = lane.owner
    val rowHeight = TembraTheme.spacing.touchTargetMin
    var listOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    Column(modifier = modifier) {
        Box(modifier = Modifier.height(rowHeight), contentAlignment = Alignment.CenterStart) {
            SettingList(
                expanded = listOpen,
                list = lane.settings,
                current = target,
                onDismiss = { listOpen = false },
                onChoose = { chosen -> callbacks.onChooseSetting(owner, chosen) },
                master = owner == RackTarget.Master,
            ) {
                LaneSettingButton(
                    name = lane.title,
                    value = lane.value,
                    scale = lane.scale,
                    onClick = { listOpen = true },
                    live = if (playing) live else null,
                    testTag = AutomationTestTags.setting(row),
                )
            }
        }
        Row(modifier = Modifier.height(rowHeight), verticalAlignment = Alignment.CenterVertically) {
            LaneSwitch(
                on = lane.on,
                onChange = { on -> callbacks.onSetOn(target, on) },
                enabled = lane.curve != null,
                testTag = AutomationTestTags.switch(row),
            )
            LaneRecord(
                armed = lane.armed,
                onChange = { armed -> callbacks.onArm(target, armed) },
                enabled = !lane.locked,
                testTag = AutomationTestTags.record(row),
            )
            LaneMenu(
                expanded = menuOpen,
                onOpen = { menuOpen = true },
                onDismiss = { menuOpen = false },
                onSelectAll = { callbacks.onSelectAll(target) },
                onClear = { callbacks.onClear(target) },
                canSelectAll = lane.pointCount > 0 && !lane.locked && !lane.written,
                canClear = lane.curve != null && !lane.locked,
                testTag = AutomationTestTags.menu(row),
            )
            LaneClose(
                master = owner == RackTarget.Master,
                onClick = { callbacks.onCloseLane(owner) },
                testTag = AutomationTestTags.close(row),
            )
        }
    }
}
