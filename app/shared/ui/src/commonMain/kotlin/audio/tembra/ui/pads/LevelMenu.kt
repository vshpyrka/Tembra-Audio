package audio.tembra.ui.pads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import audio.tembra.core.drums.HitLevel
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.designsystem.menuOffsetAt

/**
 * The menu of one hit (feature 014, contracts/pads-ui.md §6.2; spec FR-039): Soft, Normal and Accent as a set of
 * choices, the hit's own level ([current]) the checked one, and Remove. While [expanded] it lies with a corner at
 * [target]'s place inside [anchor], the step field, which the menu wraps and which takes [modifier]; the list stays
 * inside the window as every [TembraMenu] does. A row calls [onLevel] with its level, or with null for Remove, after
 * [onDismiss]; closing the menu another way chooses nothing.
 */
@Composable
internal fun LevelMenu(
    expanded: Boolean,
    target: StepMenuTarget?,
    current: HitLevel?,
    onLevel: (HitLevel?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    anchor: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    // The anchor's height, which a dropdown's offset counts from; read only where a menu was asked for.
    var height by remember { mutableIntStateOf(0) }
    val items = remember(current) {
        HitLevel.entries.map { level -> MenuItemSpec(id = entryOf(level), label = PadsCopy.levelName(level), selected = level == current) } +
            MenuItemSpec(id = REMOVE, label = PadsCopy.remove)
    }
    TembraMenu(
        expanded = expanded,
        onDismiss = onDismiss,
        items = items,
        onSelect = { id -> onLevel(HitLevel.entries.firstOrNull { entryOf(it) == id }) },
        modifier = modifier.onSizeChanged { height = it.height },
        testTag = PadsTestTags.STEP_MENU,
        offset = if (target != null) with(density) { menuOffsetAt(Offset(target.x, target.y), height) } else DpOffset.Zero,
        anchor = anchor,
    )
}

/** A level's row by the name the menu's anchors use: `soft`, `normal`, `accent`. */
private fun entryOf(level: HitLevel): String = when (level) {
    HitLevel.Soft -> "soft"
    HitLevel.Normal -> "normal"
    HitLevel.Accent -> "accent"
}

private const val REMOVE = "remove"
