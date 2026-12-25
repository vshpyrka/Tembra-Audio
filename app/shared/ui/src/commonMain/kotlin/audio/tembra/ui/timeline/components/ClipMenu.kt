package audio.tembra.ui.timeline.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.pads.LocalDrumSequencerShown
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.timeline.TimelineCopy
import audio.tembra.ui.timeline.TimelineTestTags

/**
 * A clip's context menu (spec FR-032, FR-033): split at the playhead when it lies inside, the "Follow tempo" switch (a
 * checked row, contracts/clip-tempo.md) and delete. Rows `<testTag>.split`, `<testTag>.followTempo` and
 * `<testTag>.delete`.
 */
@Composable
internal fun ClipMenu(
    expanded: Boolean,
    canSplit: Boolean,
    followsTempo: Boolean,
    canSetFollowsTempo: Boolean,
    onDismiss: () -> Unit,
    onSplit: () -> Unit,
    onToggleFollowsTempo: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
    offset: DpOffset = DpOffset.Zero,
    anchor: @Composable () -> Unit,
) {
    TembraMenu(
        expanded = expanded,
        onDismiss = onDismiss,
        items = listOf(
            MenuItemSpec(CLIP_MENU_SPLIT, TimelineCopy.split, TembraIcon.ContentCut, enabled = canSplit),
            MenuItemSpec(CLIP_MENU_FOLLOW_TEMPO, TimelineCopy.followTempo, TembraIcon.Metronome, enabled = canSetFollowsTempo, selected = followsTempo),
            MenuItemSpec(CLIP_MENU_DELETE, TimelineCopy.deleteClip, TembraIcon.Remove),
        ),
        onSelect = { id ->
            when (id) {
                CLIP_MENU_SPLIT -> onSplit()
                CLIP_MENU_FOLLOW_TEMPO -> onToggleFollowsTempo()
                CLIP_MENU_DELETE -> onDelete()
            }
        },
        modifier = modifier,
        testTag = testTag,
        offset = offset,
        anchor = anchor,
    )
}

/**
 * A pattern clip's context menu (feature 014, spec FR-019; contracts/pads-ui.md §10): "Edit pattern", which opens the
 * sequencer on it, Duplicate, Split and Delete. Rows `timeline.patternClip.menu.edit`, `.duplicate`, `.split` and
 * `.delete`. While a count-in or a take runs nothing of a pattern clip changes ([canEdit], spec FR-013).
 */
@Composable
internal fun PatternClipMenu(
    expanded: Boolean,
    canEdit: Boolean,
    canSplit: Boolean,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onSplit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    anchor: @Composable () -> Unit,
) {
    // With the drum sequencer hidden (release builds, 2026-12-25) "Edit pattern" is not listed.
    val edit = if (LocalDrumSequencerShown.current) MenuItemSpec(PATTERN_MENU_EDIT, TimelineCopy.editPattern, TembraIcon.GridView, enabled = canEdit) else null
    TembraMenu(
        expanded = expanded,
        onDismiss = onDismiss,
        items = listOfNotNull(
            edit,
            MenuItemSpec(PATTERN_MENU_DUPLICATE, TimelineCopy.duplicate, TembraIcon.ContentCopy, enabled = canEdit),
            MenuItemSpec(CLIP_MENU_SPLIT, TimelineCopy.split, TembraIcon.ContentCut, enabled = canEdit && canSplit),
            MenuItemSpec(CLIP_MENU_DELETE, TimelineCopy.deleteClip, TembraIcon.Remove, enabled = canEdit),
        ),
        onSelect = { id ->
            when (id) {
                PATTERN_MENU_EDIT -> onEdit()
                PATTERN_MENU_DUPLICATE -> onDuplicate()
                CLIP_MENU_SPLIT -> onSplit()
                CLIP_MENU_DELETE -> onDelete()
            }
        },
        modifier = modifier,
        testTag = TimelineTestTags.PATTERN_MENU,
        offset = offset,
        anchor = anchor,
    )
}

internal const val PATTERN_MENU_EDIT = "edit"
internal const val PATTERN_MENU_DUPLICATE = "duplicate"
internal const val CLIP_MENU_SPLIT = "split"
internal const val CLIP_MENU_FOLLOW_TEMPO = "followTempo"
internal const val CLIP_MENU_DELETE = "delete"
