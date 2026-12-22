package audio.tembra.ui.pads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.transport.TransportButton

/**
 * A sound's menu (feature 014, contracts/pads-ui.md §7; spec FR-033, FR-059): the "Sound options" button and, from
 * it, the entries of [sound]: "Fill", which turns the menu to its three choices, "Every step", "Every 2nd step" and
 * "Every 4th step", each asked for through [onFill] with its count; "Clear", asked for through [onClear]; and, where
 * its row has no room for the level and the caller gives the level's control as [level], "Level…", which opens a small
 * sheet named after the sound's level with that control in it. Each acts at once, without a question. Opened again,
 * the menu begins with its first entries. While not [enabled] the button opens nothing.
 */
@Composable
internal fun SoundMenu(
    sound: SoundUi,
    onFill: (every: Int) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    level: (@Composable () -> Unit)? = null,
) {
    // Both closed whenever their availability changes: what a take closed does not open again when the take ends.
    var expanded by remember(enabled) { mutableStateOf(false) }
    // The menu shows Fill's three choices in place of its entries until it closes.
    var fillChoices by remember(sound.sound, enabled) { mutableStateOf(false) }
    // The sheet belongs to the sound whose menu opened it: another sound in this place begins with it closed.
    var sheet by remember(sound.sound, enabled) { mutableStateOf(false) }
    val entries = remember(level != null) {
        buildList {
            add(MenuItemSpec(id = FILL, label = PadsCopy.fill))
            add(MenuItemSpec(id = CLEAR, label = PadsCopy.clear))
            if (level != null) add(MenuItemSpec(id = LEVEL, label = PadsCopy.levelEntry))
        }
    }
    TembraMenu(
        expanded = expanded && enabled,
        onDismiss = {
            expanded = false
            fillChoices = false
        },
        items = if (fillChoices) FillChoices else entries,
        onSelect = { id ->
            // The menu has closed itself before it reports the row: Fill opens it again on its choices.
            when (id) {
                FILL -> {
                    fillChoices = true
                    expanded = true
                }
                CLEAR -> onClear()
                LEVEL -> sheet = true
                else -> FILL_COUNTS[id]?.let(onFill)
            }
        },
        modifier = modifier,
        testTag = PadsTestTags.soundMenuList(sound.sound),
        // The rows are named after the button, as the journeys' anchors name them: `pads.sound.menu.kick.fill.2`.
        rowTagPrefix = PadsTestTags.soundMenu(sound.sound),
    ) {
        TransportButton(
            icon = TembraIcon.MoreVert,
            description = PadsCopy.soundMenu,
            onClick = { expanded = true },
            enabled = enabled,
            testTag = PadsTestTags.soundMenu(sound.sound),
        )
    }
    if (sheet && level != null && enabled) {
        PadsControlSheet(
            title = PadsCopy.soundLevel(sound.name),
            onDismiss = { sheet = false },
            testTag = PadsTestTags.SOUND_SHEET,
            titleTag = PadsTestTags.SOUND_SHEET_TITLE,
            content = level,
        )
    }
}

private const val FILL = "fill"
private const val CLEAR = "clear"
private const val LEVEL = "level"

/** Fill's choices by their row ids, `fill.1`, `fill.2` and `fill.4`, with the step count each asks for. */
private val FILL_COUNTS: Map<String, Int> = linkedMapOf("$FILL.1" to 1, "$FILL.2" to 2, "$FILL.4" to 4)

private val FillChoices: List<MenuItemSpec> = listOf(
    MenuItemSpec(id = "$FILL.1", label = PadsCopy.everyStep),
    MenuItemSpec(id = "$FILL.2", label = PadsCopy.everySecondStep),
    MenuItemSpec(id = "$FILL.4", label = PadsCopy.everyFourthStep),
)
