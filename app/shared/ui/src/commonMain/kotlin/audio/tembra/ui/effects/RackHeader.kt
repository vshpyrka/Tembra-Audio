package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import audio.tembra.ui.designsystem.TembraToggle
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.transport.TransportButton

/**
 * The header of a rack's section (feature 013, contracts/effects-ui.md "RackHeader"; spec FR-003, FR-013, FR-015,
 * FR-065): the [title] "Effects" as a heading, the rack's own switch, named "All effects" for screen readers, and,
 * where the host asks for them ([showHistory]: the settings screen and the master's screen, where Timeline's toolbar is
 * not on show), Undo and Redo as the transport's icon buttons, each unavailable while the project's history has
 * nothing for it. The switch comes first, as keyboard focus meets them.
 */
@Composable
internal fun RackHeader(
    title: String,
    on: Boolean,
    onOn: (Boolean) -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    showHistory: Boolean,
    modifier: Modifier = Modifier,
) {
    val spacing = TembraTheme.spacing
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = spacing.touchTargetMin).testTag(EffectsTestTags.SECTION),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = TembraTheme.typography.titleMedium,
            color = TembraTheme.colors.onSurface,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        TembraToggle(
            checked = on,
            onCheckedChange = onOn,
            modifier = Modifier.semantics { contentDescription = EffectsCopy.allEffects },
            testTag = EffectsTestTags.RACK_ON,
            tooltip = EffectsCopy.allEffects,
        )
        if (showHistory) {
            TransportButton(icon = TembraIcon.Undo, description = EffectsCopy.undo, onClick = onUndo, enabled = canUndo, testTag = EffectsTestTags.UNDO)
            TransportButton(icon = TembraIcon.Redo, description = EffectsCopy.redo, onClick = onRedo, enabled = canRedo, testTag = EffectsTestTags.REDO)
        }
    }
}
