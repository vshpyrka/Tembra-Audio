package audio.tembra.ui.pads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import audio.tembra.core.drums.DrumKit
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.timeline.components.RulerPill

/**
 * The kit picker (feature 014, contracts/pads-ui.md §4; spec FR-045, FR-063): a pill with the track's kit by name
 * and, from it, a menu of the four kits, the track's own checked. A kit this version does not know is named on the
 * pill and listed above the four as a row that cannot be chosen. A choice calls [onKit]; choosing the kit the track
 * has is the caller's to ignore. While not [enabled] the pill opens nothing.
 */
@Composable
internal fun KitPicker(kit: KitUi, onKit: (DrumKit) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    // Closed whenever its availability changes: a menu that a take closed does not open again when the take ends.
    var expanded by remember(enabled) { mutableStateOf(false) }
    val items = remember(kit) {
        buildList {
            if (!kit.known) add(MenuItemSpec(id = UNKNOWN, label = kit.name, enabled = false))
            for (entry in DrumKit.entries) add(MenuItemSpec(id = entry.wireName, label = PadsCopy.kitName(entry), selected = entry == kit.kit))
        }
    }
    TembraMenu(
        expanded = expanded && enabled,
        onDismiss = { expanded = false },
        items = items,
        onSelect = { id -> DrumKit.fromWire(id)?.let(onKit) },
        modifier = modifier,
        testTag = PadsTestTags.KIT_MENU,
        // The rows are named after the picker, as the journeys' anchors name them: `pads.kit.studio`.
        rowTagPrefix = PadsTestTags.KIT,
    ) {
        RulerPill(
            text = kit.name,
            description = PadsCopy.kitPill(kit.name),
            onClick = { expanded = true },
            enabled = enabled,
            testTag = PadsTestTags.KIT,
        )
    }
}

/** The row of a kit this version does not know: `pads.kit.unknown`. */
private const val UNKNOWN = "unknown"
