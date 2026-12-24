package audio.tembra.ui.automation

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.designsystem.menuOffsetAt
import audio.tembra.ui.designsystem.onSecondaryClick
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A fader, a slider or a knob of an automatable setting, with what automation adds around it (feature 015, spec
 * FR-008, FR-031, FR-039, FR-042, FR-044; research R25; contracts/automation-ui.md §10). The control itself is the
 * [content] slot and is called exactly as without automation; nothing here is one of its parameters.
 *
 * - **The menu**: "Show automation" and "Record moves", ticked while the setting is armed; and for a setting with a
 *   curve the switch, which reads "Turn automation off" while the setting follows its curve and "Turn automation on"
 *   while it does not, and "Clear automation". A setting without a curve has nothing to switch or to clear, and
 *   neither is listed. The menu opens on a touch held still for the long-press time, on a secondary click and, inside
 *   a strip or a card that takes every secondary press itself, through that owner's [ControlMenuRegions].
 * - **Nothing is taken from the control's drag.** The held touch is watched in the initial pass and consumes no press
 *   and no move: a finger that moves past the slop of an axis before the menu opened opens none, and one that moves
 *   after it opened closes it, and either way the control's own drag begins at its slop as always. One thing is
 *   taken: the lift of a touch that opened the menu and never moved, so that the control does not read it as a tap
 *   (a slider would jump to the touched place under a menu its user only asked for). While the setting is armed and
 *   the project [playing] a held touch is a hand that performs, and opens no menu.
 * - **The grip**: while the setting is armed, the first finger or pointer down on the control and the last one up are
 *   reported ([AutomationCallbacks.onGrip], [AutomationCallbacks.onRelease]); the session's recorder writes what the
 *   control does between the two. A control that leaves the screen under a hand reports the release.
 * - **The mark** of the setting's automation and the ring of an armed one are drawn over the control by
 *   [automationMark], at [markAlignment] inside the wrapper's bounds: nothing is measured or placed for them.
 *
 * [locked] while a count-in or a take runs: "Record moves" and "Clear automation" are listed and unavailable; the
 * switch keeps working, as the one in a lane's header does (spec FR-038).
 *
 * `compose-component-design`: [modifier] goes to the root, once; the wrapper's root is the menu's own box, which
 * measures [content] with the constraints it is given and takes its size, so a control keeps its place and its bounds.
 * `compose-state-and-effects`: whether the menu is open is this component's own state and nobody else's.
 */
@Composable
internal fun ControlMenu(
    automation: ControlAutomationUi,
    callbacks: AutomationCallbacks,
    modifier: Modifier = Modifier,
    playing: Boolean = false,
    locked: Boolean = false,
    markAlignment: Alignment = Alignment.TopStart,
    content: @Composable () -> Unit,
) {
    val target = automation.target
    val density = LocalDensity.current
    val state = remember { ControlMenuState() }
    val regions = LocalControlMenuRegions.current
    val region = remember(state, density) { ControlMenuRegions.Region { position -> state.openAt(with(density) { menuOffsetAt(position, state.height) }) } }
    DisposableEffect(regions, region) {
        regions?.add(region)
        onDispose { regions?.remove(region) }
    }
    val armed by rememberUpdatedState(automation.armed)
    val performing by rememberUpdatedState(automation.armed && playing)
    val current by rememberUpdatedState(callbacks)
    val items = remember(automation.armed, automation.hasCurve, automation.on, locked) {
        buildList {
            add(MenuItemSpec(ENTRY_SHOW, AutomationCopy.showAutomation))
            add(MenuItemSpec(ENTRY_RECORD, AutomationCopy.recordMoves, enabled = !locked, selected = automation.armed))
            if (automation.hasCurve) {
                add(MenuItemSpec(ENTRY_SWITCH, AutomationCopy.switchEntry(automation.on)))
                add(MenuItemSpec(ENTRY_CLEAR, AutomationCopy.clearAutomation, enabled = !locked))
            }
        }
    }
    TembraMenu(
        expanded = state.open,
        onDismiss = { state.open = false },
        items = items,
        onSelect = { entry ->
            when (entry) {
                ENTRY_SHOW -> callbacks.onShow(target)
                ENTRY_RECORD -> callbacks.onArm(target, !automation.armed)
                ENTRY_SWITCH -> callbacks.onSetOn(target, !automation.on)
                ENTRY_CLEAR -> callbacks.onClear(target)
            }
        },
        modifier = modifier
            .automationMark(automation.mark, automation.armed, markAlignment)
            // The height is noted when the control is measured and its coordinates when it is placed. Both are read later, when a
            // menu opens or the owner asks which control a press is on, and the coordinates say where the control lies then: a
            // rack or the track list that scrolls notes nothing.
            .onSizeChanged { state.height = it.height }
            .onPlaced { region.coordinates = it }
            .controlTouches(
                target = target,
                state = state,
                armed = { armed },
                performing = { performing },
                onGrip = { current.onGrip(target) },
                onRelease = { current.onRelease(target) },
            )
            // Inside a strip or a card the owner takes the press and asks its regions; elsewhere the control takes it.
            .then(if (regions == null) Modifier.onSecondaryClick(target) { state.openAt(with(density) { menuOffsetAt(it, state.height) }) } else Modifier),
        rowTagPrefix = ROW_TAGS,
        offset = state.offset,
        anchor = content,
    )
}

/**
 * [content] as the control of [automation]'s setting on a screen that shares [controls] (contracts/automation-ui.md
 * §10): in its own [ControlMenu] where the screen offers automation's commands, and where it offers none in a plain box
 * that carries the setting's mark alone. Either way [modifier] is the root's, which takes [content]'s size, so a
 * control that filled what it was given gives [modifier] that and fills the root.
 */
@Composable
internal fun AutomatedControl(
    automation: ControlAutomationUi,
    controls: ControlAutomation,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (controls.offered) {
        ControlMenu(automation = automation, callbacks = controls.callbacks, modifier = modifier, playing = controls.playing, locked = controls.locked, content = content)
    } else {
        Box(modifier = modifier.automationMark(automation.mark, automation.armed)) { content() }
    }
}

/** Whether one control's menu is open and where, and the control's height in pixels, which the menu's place is counted from. */
@Stable
private class ControlMenuState {
    var open by mutableStateOf(false)
    var offset by mutableStateOf(DpOffset.Zero)

    /** Layout's, not composition's: written when the control is measured and read when its menu opens. */
    var height = 0

    fun openAt(at: DpOffset) {
        offset = at
        open = true
    }
}

/**
 * The two things watched on a control's touches, in the initial pass: the touch held still that opens the menu, and
 * the grip of an armed setting from the first pointer down to the last one up. No press and no move is consumed; the
 * lift of a touch that opened the menu without moving is, so that it is no tap on the control.
 *
 * A mouse opens no menu by holding (its secondary button does), and only its primary button is a grip.
 */
private fun Modifier.controlTouches(
    target: AutomationTarget,
    state: ControlMenuState,
    armed: () -> Boolean,
    performing: () -> Boolean,
    onGrip: () -> Unit,
    onRelease: () -> Unit,
): Modifier = pointerInput(target, state) {
    val slop = viewConfiguration.touchSlop
    val longPress = viewConfiguration.longPressTimeoutMillis
    coroutineScope {
        var gripped = false
        try {
            var hold: Job? = null
            awaitPointerEventScope {
                var pressed = 0
                var origin = Offset.Zero
                var moved = false
                // The menu this touch opened by being held: the one a move of the same touch closes again.
                var held = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val now = event.changes.count { it.pressed }
                    val change = event.changes.firstOrNull { it.pressed }
                    when {
                        pressed == 0 && change != null -> {
                            val touch = change.type != PointerType.Mouse
                            origin = change.position
                            moved = false
                            held = false
                            if ((touch || event.buttons.isPrimaryPressed) && armed()) {
                                gripped = true
                                onGrip()
                            }
                            hold?.cancel()
                            hold = if (touch && !performing()) {
                                launch {
                                    delay(longPress)
                                    held = true
                                    state.openAt(menuOffsetAt(origin, size.height))
                                }
                            } else {
                                null
                            }
                        }
                        change != null -> if (!moved && (now > 1 || strayed(change.position, origin, slop))) {
                            // A second finger or a move: this touch is the control's drag, not a held one.
                            moved = true
                            hold?.cancel()
                            hold = null
                            if (held) state.open = false
                        }
                        pressed > 0 -> {
                            hold?.cancel()
                            hold = null
                            if (held && !moved) event.changes.forEach { it.consume() }
                            if (gripped) {
                                gripped = false
                                onRelease()
                            }
                        }
                    }
                    pressed = now
                }
            }
        } finally {
            // The control left the screen, or its setting became another, under a hand that held it.
            if (gripped) onRelease()
        }
    }
}

/**
 * Whether a finger at [at] has left [from] by more than [slop] along either axis: a control's own drag begins at the
 * slop of its axis (a fader's and a knob's upward, a slider's along its track), so that is when a touch stops being
 * a held one.
 */
private fun strayed(at: Offset, from: Offset, slop: Float): Boolean = abs(at.x - from.x) > slop || abs(at.y - from.y) > slop

private const val ENTRY_SHOW = "show"
private const val ENTRY_RECORD = "record"
private const val ENTRY_SWITCH = "switch"
private const val ENTRY_CLEAR = "clear"

/** What the rows' tags begin with: `automation.control.menu`, taken from the entries' own builder. */
private val ROW_TAGS = AutomationTestTags.controlMenuEntry("").removeSuffix(".")
