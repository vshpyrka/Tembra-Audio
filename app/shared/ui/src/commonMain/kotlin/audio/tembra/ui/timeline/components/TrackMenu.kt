package audio.tembra.ui.timeline.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.effects.EffectsCopy
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.timeline.TimelineCopy

/**
 * A track header's menu (spec FR-025, FR-026, FR-044; contracts/timeline-screen.md): Track settings, Effects, Add
 * audio…, Move up, Move down, Delete track. "Effects" opens the track's settings at its rack and reads the number of
 * effects the rack holds, [effectCount]: "Effects · 2", plain "Effects" for an empty rack (feature 013, spec FR-057).
 * Move up stays listed but unavailable on the first track, Move down on the last. Row ids are `<testTag>.settings`
 * (the journey's `timeline.track.menu.settings` for the first track), `.effects`, `.addAudio`, `.moveUp`, `.moveDown`,
 * `.delete`.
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
    anchor: @Composable () -> Unit,
) {
    TembraMenu(
        expanded = expanded,
        onDismiss = onDismiss,
        items = listOf(
            MenuItemSpec(MENU_SETTINGS, TimelineCopy.trackSettings, TembraIcon.Settings),
            MenuItemSpec(MENU_EFFECTS, EffectsCopy.trackMenuEffects(effectCount), TembraIcon.Equalizer),
            MenuItemSpec(MENU_ADD_AUDIO, TimelineCopy.addAudio, TembraIcon.AudioFile),
            MenuItemSpec(MENU_MOVE_UP, TimelineCopy.moveUp, TembraIcon.ExpandLess, enabled = canReorder && !isFirst),
            MenuItemSpec(MENU_MOVE_DOWN, TimelineCopy.moveDown, TembraIcon.ExpandMore, enabled = canReorder && !isLast),
            MenuItemSpec(MENU_DELETE, TimelineCopy.deleteTrack, TembraIcon.Remove, enabled = canReorder),
        ),
        onSelect = { id ->
            when (id) {
                MENU_SETTINGS -> onSettings()
                MENU_EFFECTS -> onEffects()
                MENU_ADD_AUDIO -> onAddAudio()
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

internal const val MENU_SETTINGS = "settings"

/** The row of "Effects": with the menu's tag it is the journeys' `timeline.track.menu.effects`. */
internal const val MENU_EFFECTS = "effects"
internal const val MENU_ADD_AUDIO = "addAudio"
internal const val MENU_MOVE_UP = "moveUp"
internal const val MENU_MOVE_DOWN = "moveDown"
internal const val MENU_DELETE = "delete"
