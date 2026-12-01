package audio.tembra.ui.effects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.theme.TembraIcon

/**
 * An effect card's menu (feature 013, contracts/effects-ui.md "EffectCardMenu"; spec FR-012, FR-038, FR-061, FR-062):
 * Presets, Move up, Move down, Reset to default, Remove. Move up stays listed but unavailable on the first card and
 * Move down on the last; an effect of a type this version does not know offers the moves and Remove only. A row other
 * than Presets reports its id to [onSelect] (`EffectsTestTags.ENTRY_MOVE_UP` and the others) after the menu has closed
 * through [onDismiss].
 *
 * "Presets" opens a second list in the menu's place, on the same [anchor] and at the same [offset]: the type's presets
 * in their order, "Default" first, the one whose values the effect holds checked; a row reports its name to
 * [onPreset]. [expanded] is the first list alone: choosing "Presets" closes it as every row does, and the second list
 * is this menu's own until a preset is chosen or it is dismissed. The rows carry `effects.card.menu.<i>.<entry>` and
 * `effects.card.presets.<i>.<n>`; while the first list is open it shares `effects.card.menu.<i>` with its button.
 */
@Composable
internal fun EffectCardMenu(
    expanded: Boolean,
    effect: EffectUi,
    onDismiss: () -> Unit,
    onSelect: (entry: String) -> Unit,
    onPreset: (name: String) -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    anchor: @Composable () -> Unit,
) {
    var presetsOpen by remember { mutableStateOf(false) }
    val known = effect.type != null
    TembraMenu(
        expanded = expanded,
        onDismiss = onDismiss,
        items = buildList {
            if (known) add(MenuItemSpec(EffectsTestTags.ENTRY_PRESETS, EffectsCopy.presets, TembraIcon.ArrowRight))
            add(MenuItemSpec(EffectsTestTags.ENTRY_MOVE_UP, EffectsCopy.moveUp, TembraIcon.ExpandLess, enabled = !effect.isFirst))
            add(MenuItemSpec(EffectsTestTags.ENTRY_MOVE_DOWN, EffectsCopy.moveDown, TembraIcon.ExpandMore, enabled = !effect.isLast))
            if (known) add(MenuItemSpec(EffectsTestTags.ENTRY_RESET, EffectsCopy.resetToDefault, TembraIcon.Undo))
            add(MenuItemSpec(EffectsTestTags.ENTRY_REMOVE, EffectsCopy.remove, TembraIcon.Remove))
        },
        onSelect = { entry -> if (entry == EffectsTestTags.ENTRY_PRESETS) presetsOpen = true else onSelect(entry) },
        modifier = modifier,
        testTag = EffectsTestTags.cardMenu(effect.index),
        offset = offset,
    ) {
        TembraMenu(
            expanded = presetsOpen,
            onDismiss = { presetsOpen = false },
            items = effect.presets.mapIndexed { place, name -> MenuItemSpec(place.toString(), name, selected = name == effect.preset) },
            onSelect = { place -> effect.presets.getOrNull(place.toIntOrNull() ?: -1)?.let(onPreset) },
            testTag = EffectsTestTags.cardPresets(effect.index),
            offset = offset,
            anchor = anchor,
        )
    }
}
