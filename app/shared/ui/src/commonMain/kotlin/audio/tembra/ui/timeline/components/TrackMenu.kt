package audio.tembra.ui.timeline.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import audio.tembra.ui.designsystem.MenuItemSpec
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
        items = listOf(
            MenuItemSpec(MENU_SETTINGS, TimelineCopy.trackSettings, TembraIcon.Settings),
            MenuItemSpec(MENU_EFFECTS, EffectsCopy.trackMenuEffects(effectCount), TembraIcon.Equalizer),
        ) + own + listOf(
            MenuItemSpec(MENU_MOVE_UP, TimelineCopy.moveUp, TembraIcon.ExpandLess, enabled = canReorder && !isFirst),
            MenuItemSpec(MENU_MOVE_DOWN, TimelineCopy.moveDown, TembraIcon.ExpandMore, enabled = canReorder && !isLast),
            MenuItemSpec(MENU_DELETE, TimelineCopy.deleteTrack, TembraIcon.Remove, enabled = canReorder),
        ),
        onSelect = { id ->
            when (id) {
                MENU_SETTINGS -> onSettings()
                MENU_EFFECTS -> onEffects()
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

internal const val MENU_SETTINGS = "settings"

/** The row of "Effects": with the menu's tag it is the journeys' `timeline.track.menu.effects`. */
internal const val MENU_EFFECTS = "effects"
internal const val MENU_ADD_AUDIO = "addAudio"

/** A drum track's two rows: with the menu's tag, the journeys' `timeline.track.menu.pads` and `timeline.track.menu.addPattern`. */
internal const val MENU_PADS = "pads"
internal const val MENU_ADD_PATTERN = "addPattern"
internal const val MENU_MOVE_UP = "moveUp"
internal const val MENU_MOVE_DOWN = "moveDown"
internal const val MENU_DELETE = "delete"
