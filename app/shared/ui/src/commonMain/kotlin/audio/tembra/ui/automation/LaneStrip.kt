package audio.tembra.ui.automation

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import audio.tembra.core.effects.RackTarget
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraTheme

/**
 * The 48 dp arrangement of a lane's header between the track's strip and the lane (feature 015,
 * contracts/automation-ui.md §2; spec FR-011, FR-016, FR-031, FR-042): from the leading edge the setting button with
 * the setting's name and its value, the automation switch, "Record moves" and Close, each a part of `LaneHeader.kt`.
 * As wide as its caller makes it, a phone's window at the least; where that is less than its content the setting's
 * name is shortened, its beginning and its end kept, and never a control. The header column, which is narrower than
 * any window, has an arrangement of its own ([LaneColumn]).
 *
 * The setting button shows [lane]'s value at the session's place through composition and, while the project is
 * [playing] and [live] is given, the source's value drawn at each frame. The switch is unavailable while the setting
 * has no curve and otherwise asks for the other state; "Record moves" arms the setting or disarms it, and is
 * unavailable while a count-in or a take runs; Close hides the lane of its row. [row] is the row's place from 0, which
 * the parts' tags carry.
 *
 * The list of settings comes with its own story (User Story 4): until then the setting button is drawn and named and
 * a tap on it does nothing.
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
) {
    // The parts' callbacks hold the setting and the row, not the lane: the lane is another object ten times a second
    // while its value plays, and the switch and Close have nothing to do with that.
    val target = lane.target
    val owner = lane.owner
    Row(
        modifier = modifier.height(TembraTheme.spacing.automationLaneStrip),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LaneSettingButton(
            name = lane.title,
            value = lane.value,
            scale = lane.scale,
            onClick = {},
            // The one part that gives way: it has what the controls leave, and no more than it needs.
            modifier = Modifier.weight(1f, fill = false),
            live = if (playing) live else null,
            testTag = AutomationTestTags.setting(row),
        )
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
        LaneClose(
            master = owner == RackTarget.Master,
            onClick = { callbacks.onCloseLane(owner) },
            testTag = AutomationTestTags.close(row),
        )
    }
}
