package audio.tembra.ui.pads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import audio.tembra.core.project.ClipId
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.timeline.components.RulerPill
import kotlinx.collections.immutable.ImmutableList

/**
 * The pattern picker (feature 014, contracts/pads-ui.md §4; spec FR-023, FR-024, FR-030): a pill with [label], the
 * pattern on show (with its track's name before it where the project has more than one drum track), and from it a
 * menu of the project's pattern clips by drum track ([groups], in time order, the one on show checked), then "Add
 * pattern" and "Duplicate" for the track of the pattern on show. With more than one drum track each track's name
 * stands above its patterns as a row that cannot be chosen. A pattern chosen is asked for through [onSelect]; the two
 * actions are unavailable while not [editable], and a pattern can still be shown then.
 *
 * Rows are tagged as the journeys' anchors name them: `pads.picker.<n>` for the n-th pattern from 0 over all groups,
 * `pads.picker.track.<n>` for a heading, `pads.picker.addPattern` and `pads.picker.duplicate`.
 */
@Composable
internal fun PatternPicker(
    label: String,
    groups: ImmutableList<PatternGroupUi>,
    onSelect: (ClipId) -> Unit,
    onAdd: () -> Unit,
    onDuplicate: () -> Unit,
    modifier: Modifier = Modifier,
    editable: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    val clips = remember(groups) { groups.flatMap { group -> group.patterns.map { it.clip } } }
    val items = remember(groups, editable) {
        buildList {
            var index = 0
            groups.forEachIndexed { track, group ->
                if (groups.size > 1) add(MenuItemSpec(id = "$TRACK.$track", label = group.trackName, enabled = false))
                for (entry in group.patterns) add(MenuItemSpec(id = "${index++}", label = entry.label, selected = entry.shown))
            }
            add(MenuItemSpec(id = ADD, label = PadsCopy.addPattern, enabled = editable))
            add(MenuItemSpec(id = DUPLICATE, label = PadsCopy.duplicate, enabled = editable))
        }
    }
    TembraMenu(
        expanded = expanded,
        onDismiss = { expanded = false },
        items = items,
        onSelect = { id ->
            when (id) {
                ADD -> onAdd()
                DUPLICATE -> onDuplicate()
                else -> id.toIntOrNull()?.let(clips::getOrNull)?.let(onSelect)
            }
        },
        modifier = modifier,
        testTag = PadsTestTags.PICKER_MENU,
        rowTagPrefix = PICKER_ROWS,
    ) {
        RulerPill(
            text = label,
            description = PadsCopy.patternOnShow(label),
            onClick = { expanded = true },
            testTag = PadsTestTags.PICKER,
        )
    }
}

/** What the rows' tags begin with, `pads.picker`, and the ids after it of the two actions and of a track's heading. */
private const val PICKER_ROWS = "pads.picker"
private const val ADD = "addPattern"
private const val DUPLICATE = "duplicate"
private const val TRACK = "track"
