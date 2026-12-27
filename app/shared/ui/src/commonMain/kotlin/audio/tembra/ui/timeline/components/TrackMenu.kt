package audio.tembra.ui.timeline.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.automation.AutomationCopy
import audio.tembra.ui.automation.AutomationMark
import audio.tembra.ui.automation.automationMark
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.effects.EffectsCopy
import audio.tembra.ui.pads.LocalDrumSequencerShown
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.timeline.TimelineCopy

/**
 * A track header's menu (spec FR-025, FR-026, FR-044; contracts/timeline-screen.md): Track settings, Effects, Add
 * audio…, Move up, Move down, Delete track. "Effects" opens the track's settings at its rack and reads the number of
 * effects the rack holds, [effectCount]: "Effects · 2", plain "Effects" for an empty rack (feature 013, spec FR-057).
 * Move up stays listed but unavailable on the first track, Move down on the last. Row ids are `<testTag>.settings`
 * (the journey's `timeline.track.menu.settings` for the first track), `.effects`, `.addAudio`, `.moveUp`, `.moveDown`,
 * `.delete`.
 *
 * A [drum] track's menu (feature 014, spec FR-011) holds "Drum sequencer" and "Add pattern" in "Add audio…"'s place,
 * since a drum track takes no audio: rows `.pads` and `.addPattern`, both unavailable while a count-in or a take runs
 * ([canOpenPads]). The mixer's strip opens the same menu. With the drum sequencer hidden neither row is listed.
 *
 * "Automation" comes after "Effects" where [onAutomation] is given (feature 015, spec FR-007; row `.automation`, the
 * journeys' `timeline.track.menu.automation`): it opens the track's lane and reads "Automation · 2" while two of the
 * track's settings have a curve ([automationCount]); while the lane is open ([laneOpen]) it reads "Hide automation"
 * and closes it. Available while a take runs, as the lanes are. While the track has curves and its lane is closed, the
 * button that opens the menu carries a dot ([trackMenuDot]).
 */
@Composable
internal fun TrackMenu(
    expanded: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    onDismiss: () -> Unit,
    onSettings: () -> Unit,
    onEffects: () -> Unit,
    onAddAudio: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
    canReorder: Boolean = true,
    effectCount: Int = 0,
    offset: DpOffset = DpOffset.Zero,
    drum: Boolean = false,
    onPads: () -> Unit = {},
    onAddPattern: () -> Unit = {},
    canOpenPads: Boolean = true,
    automationCount: Int = 0,
    laneOpen: Boolean = false,
    onAutomation: (() -> Unit)? = null,
    anchor: @Composable () -> Unit,
) {
    // With the drum sequencer hidden (release builds, 2026-12-25) a drum track's menu offers no way into it.
    val own = if (drum && !LocalDrumSequencerShown.current) {
        emptyList()
    } else if (drum) {
        listOf(
            MenuItemSpec(MENU_PADS, TimelineCopy.drumSequencer, TembraIcon.GridView, enabled = canOpenPads),
            MenuItemSpec(MENU_ADD_PATTERN, TimelineCopy.addPattern, TembraIcon.Add, enabled = canOpenPads),
        )
    } else {
        listOf(MenuItemSpec(MENU_ADD_AUDIO, TimelineCopy.addAudio, TembraIcon.AudioFile))
    }
    TembraMenu(
        expanded = expanded,
        onDismiss = onDismiss,
        items = listOfNotNull(
            MenuItemSpec(MENU_SETTINGS, TimelineCopy.trackSettings, TembraIcon.Settings),
            MenuItemSpec(MENU_EFFECTS, EffectsCopy.trackMenuEffects(effectCount), TembraIcon.Equalizer),
            if (onAutomation != null) MenuItemSpec(MENU_AUTOMATION, AutomationCopy.trackMenuEntry(laneOpen, automationCount), TembraIcon.Automation) else null,
        ) + own + listOf(
            MenuItemSpec(MENU_MOVE_UP, TimelineCopy.moveUp, TembraIcon.ExpandLess, enabled = canReorder && !isFirst),
            MenuItemSpec(MENU_MOVE_DOWN, TimelineCopy.moveDown, TembraIcon.ExpandMore, enabled = canReorder && !isLast),
            MenuItemSpec(MENU_DELETE, TimelineCopy.deleteTrack, TembraIcon.Remove, enabled = canReorder),
        ),
        onSelect = { id ->
            when (id) {
                MENU_SETTINGS -> onSettings()
                MENU_EFFECTS -> onEffects()
                MENU_AUTOMATION -> onAutomation?.invoke()
                MENU_ADD_AUDIO -> onAddAudio()
                MENU_PADS -> onPads()
                MENU_ADD_PATTERN -> onAddPattern()
                MENU_MOVE_UP -> onMoveUp()
                MENU_MOVE_DOWN -> onMoveDown()
                MENU_DELETE -> onDelete()
            }
        },
        modifier = modifier,
        testTag = testTag,
        offset = offset,
        anchor = anchor,
    )
}

/**
 * The dot on the "…" button that opens a track's menu (feature 015, spec FR-007; contracts/automation-ui.md §9): shown
 * while [automationCount] of the track's settings have a curve and its lane is closed ([laneOpen] false), so that
 * automation is found again where nothing else of it is on show; the menu's entry then counts the curves. It is the
 * mark a control carries for a curve it follows ([automationMark]), at the button's top end corner: drawn over the
 * button inside its own 44 dp, so nothing is measured or placed for it and the header keeps its layout; it takes no
 * touch and adds no semantics, and the button keeps its name.
 */
@Composable
internal fun Modifier.trackMenuDot(automationCount: Int, laneOpen: Boolean): Modifier =
    automationMark(if (automationCount > 0 && !laneOpen) AutomationMark.On else AutomationMark.None, alignment = Alignment.TopEnd)

internal const val MENU_SETTINGS = "settings"

/** The row of "Effects": with the menu's tag it is the journeys' `timeline.track.menu.effects`. */
internal const val MENU_EFFECTS = "effects"

/** The row of "Automation" and "Hide automation" (feature 015): with the menu's tag, the journeys' `timeline.track.menu.automation`. */
internal const val MENU_AUTOMATION = "automation"
internal const val MENU_ADD_AUDIO = "addAudio"

/** A drum track's two rows: with the menu's tag, the journeys' `timeline.track.menu.pads` and `timeline.track.menu.addPattern`. */
internal const val MENU_PADS = "pads"
internal const val MENU_ADD_PATTERN = "addPattern"
internal const val MENU_MOVE_UP = "moveUp"
internal const val MENU_MOVE_DOWN = "moveDown"
internal const val MENU_DELETE = "delete"
