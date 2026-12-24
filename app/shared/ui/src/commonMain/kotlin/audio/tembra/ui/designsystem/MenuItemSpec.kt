package audio.tembra.ui.designsystem

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Modifier
import audio.tembra.ui.theme.TembraIcon

/**
 * One row of a [TembraMenu]: its [id] (what `onSelect` reports and the row's `<menuTag>.<id>` test tag), its text,
 * an optional leading glyph, whether it can be chosen (an unavailable action stays listed, greyed and disabled), an
 * [interactionSource] tests inject to drive hover and focus (`compose-ui-testing-patterns`), and [selected] for a
 * row that is one of a set of choices: true for the current one (checked, `<menuTag>.<id>.check`), false for the
 * others; null, the default, for an action row, which reads neither.
 *
 * Two more for a row that says something beside its label (feature 015, a setting's automation mark in the list of a
 * lane's settings): [modifier] is put on the row before the row's own modifiers, so what it draws over its content
 * stands on the whole row, the start padding included, and [description] is what a screen reader is given in the
 * label's place ("Pan, automation off"). A row without them is the row it always was.
 */
data class MenuItemSpec(
    val id: String,
    val label: String,
    val icon: TembraIcon? = null,
    val enabled: Boolean = true,
    val interactionSource: MutableInteractionSource? = null,
    val selected: Boolean? = null,
    val modifier: Modifier = Modifier,
    val description: String? = null,
)
