package audio.tembra.ui.automation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.effects.EffectId
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.theme.TembraIcon

/**
 * The list of a lane's settings (feature 015, spec FR-012; contracts/automation-ui.md §6; research R24): a
 * [TembraMenu] on [anchor], the lane's setting button. From the top: the row's fixed settings ("Volume" and "Pan", on
 * the Master row "Master volume"); under the heading "Automated", every other setting of the row that has a curve,
 * named with its effect; then the rack's effects in their order, or one line that says the row has none. A setting
 * with a curve carries the mark of its control (spec FR-039) in its row's start padding, and a screen reader hears
 * the mark with the setting's name ("Pan, automation off"); the row of [current], the setting the lane shows, is the
 * checked one wherever that setting is listed. The heading and the line without effects cannot be chosen.
 *
 * Choosing an effect opens its settings as a second list in the menu's place, on the same [anchor], as the effect
 * card's presets open (`EffectCardMenu`). One effect is open at a time, and the menu holds one list at a time: the
 * first list, opened again, takes the second one's place. [expanded] is the first list alone: choosing an effect
 * closes it through [onDismiss] as every row does, and the second list is this menu's own until a setting is chosen
 * in it or it is dismissed. A setting chosen in either list is given to [onChoose] after its list has closed.
 *
 * The rows carry `automation.list.<id>`: `volume` and `pan`, `automated` for the heading and `automated.<n>` from 0
 * for the settings under it, `effect.<index>` for an effect and `noEffects` for the line. In the second list, whose
 * own tag is [AutomationTestTags.listSettings], a knob's row is [AutomationTestTags.listSetting]. Stateless but for
 * the effect that is open: [list] and [current] in, the two callbacks out.
 */
@Composable
internal fun SettingList(
    expanded: Boolean,
    list: LaneListUi,
    /** The setting the lane shows: its row is the checked one wherever it is listed. */
    current: AutomationTarget,
    onDismiss: () -> Unit,
    onChoose: (AutomationTarget) -> Unit,
    modifier: Modifier = Modifier,
    /** The Master row's list: its line without effects is the master's. */
    master: Boolean = false,
    anchor: @Composable () -> Unit,
) {
    // The effect whose settings the second list holds, and whether that list is open. The effect is kept when the list
    // closes, so that its rows stay while it fades.
    var held by remember { mutableStateOf<EffectId?>(null) }
    var settingsOpen by remember { mutableStateOf(false) }
    val opened = list.effects.firstOrNull { it.effect == held }
    // An effect that left the rack while its settings were open takes its list with it: it does not open again should the effect return.
    if (settingsOpen && opened == null) SideEffect { settingsOpen = false }

    // The two marks are the theme's, so they are made in composition; the rows are made again only when what they show changes.
    val on = Modifier.automationMark(AutomationMark.On, alignment = Alignment.CenterStart)
    val off = Modifier.automationMark(AutomationMark.Off, alignment = Alignment.CenterStart)
    val first = remember(list, current, master, on, off) { firstRows(list, current, master, on, off) }
    val second = remember(opened, current, on, off) { settingRows(opened, current, on, off) }

    TembraMenu(
        expanded = expanded,
        onDismiss = {
            // Whatever closes the first list closes the menu, unless the row that closed it then opens its effect.
            settingsOpen = false
            onDismiss()
        },
        items = first.items,
        onSelect = { id ->
            val effect = first.effects[id]
            if (effect != null) {
                held = effect
                settingsOpen = true
            } else {
                first.settings[id]?.let(onChoose)
            }
        },
        modifier = modifier,
        testTag = AutomationTestTags.LIST,
    ) {
        TembraMenu(
            // One list at a time: the first, while it is open, is the one on show.
            expanded = settingsOpen && !expanded && opened != null,
            onDismiss = { settingsOpen = false },
            items = second.items,
            onSelect = { id -> second.settings[id]?.let(onChoose) },
            testTag = opened?.let { AutomationTestTags.listSettings(it.index) },
            rowTagPrefix = AutomationTestTags.LIST,
            anchor = anchor,
        )
    }
}

/** One list of the menu: its rows as the menu takes them, the setting a row's id shows and the effect a row's id opens. */
private class ListRows(
    val items: List<MenuItemSpec>,
    val settings: Map<String, AutomationTarget>,
    val effects: Map<String, EffectId> = emptyMap(),
)

/** The first list of [list], top to bottom, with the mark modifiers [on] and [off] for the settings that have a curve. */
private fun firstRows(list: LaneListUi, current: AutomationTarget, master: Boolean, on: Modifier, off: Modifier): ListRows {
    val items = mutableListOf<MenuItemSpec>()
    val settings = mutableMapOf<String, AutomationTarget>()
    val effects = mutableMapOf<String, EffectId>()
    for (entry in list.fixed) {
        val id = fixedId(entry.target)
        items += settingRow(id, entry, current, on, off)
        settings[id] = entry.target
    }
    if (list.automated.isNotEmpty()) {
        // The heading is a row that cannot be chosen, as a drum track's name is in the pattern picker.
        items += MenuItemSpec(id = AUTOMATED, label = AutomationCopy.automated, enabled = false)
        list.automated.forEachIndexed { place, entry ->
            val id = "$AUTOMATED.$place"
            items += settingRow(id, entry, current, on, off)
            settings[id] = entry.target
        }
    }
    for (effect in list.effects) {
        val id = rowId(AutomationTestTags.listEffect(effect.index))
        items += MenuItemSpec(id = id, label = effect.label, icon = TembraIcon.ArrowRight)
        effects[id] = effect.effect
    }
    if (list.effects.isEmpty()) items += MenuItemSpec(id = NO_EFFECTS, label = AutomationCopy.noEffects(master), enabled = false)
    return ListRows(items, settings, effects)
}

/** The second list: the knobs of [effect] in its own order; no rows while no effect is open. */
private fun settingRows(effect: LaneEffectUi?, current: AutomationTarget, on: Modifier, off: Modifier): ListRows {
    if (effect == null) return ListRows(emptyList(), emptyMap())
    val items = mutableListOf<MenuItemSpec>()
    val settings = mutableMapOf<String, AutomationTarget>()
    for (entry in effect.entries) {
        // An effect's settings are its knobs, and a row is tagged by its knob's key. The mapper lists nothing else under
        // an effect (`AutomationUiMapper.list`); each other kind of setting is named, so that a new one is decided here.
        val key = when (val target = entry.target) {
            is AutomationTarget.EffectKnob -> target.key
            is AutomationTarget.TrackVolume, is AutomationTarget.TrackPan, AutomationTarget.MasterVolume -> continue
        }
        val id = rowId(AutomationTestTags.listSetting(effect.index, key))
        items += settingRow(id, entry, current, on, off)
        settings[id] = entry.target
    }
    return ListRows(items, settings)
}

/**
 * The row of one setting: a choice, checked while the lane shows the setting, with the setting's mark drawn in the
 * row's start padding and said with its name; a setting without a curve is its plain label.
 */
private fun settingRow(id: String, entry: LaneEntryUi, current: AutomationTarget, on: Modifier, off: Modifier): MenuItemSpec = MenuItemSpec(
    id = id,
    label = entry.label,
    selected = entry.target == current,
    modifier = when (entry.mark) {
        AutomationMark.None -> Modifier
        AutomationMark.On -> on
        AutomationMark.Off -> off
    },
    description = if (entry.mark == AutomationMark.None) null else AutomationCopy.marked(entry.label, entry.mark, armed = false),
)

/** The id of a fixed setting's row: `volume` for a track's and for the master's, `pan` for a track's pan. */
private fun fixedId(target: AutomationTarget): String = when (target) {
    is AutomationTarget.TrackVolume, AutomationTarget.MasterVolume -> VOLUME
    is AutomationTarget.TrackPan -> PAN
    // No knob is a fixed setting; one that is listed as one all the same is told from the two by its own name.
    is AutomationTarget.EffectKnob -> target.key.name
}

/** A row's id for the menu, which tags a row `<list>.<id>`: the row's tag without the list's own. */
private fun rowId(tag: String): String = tag.removePrefix(ROW_PREFIX)

private const val ROW_PREFIX = AutomationTestTags.LIST + "."
private const val VOLUME = "volume"
private const val PAN = "pan"
private const val AUTOMATED = "automated"
private const val NO_EFFECTS = "noEffects"
