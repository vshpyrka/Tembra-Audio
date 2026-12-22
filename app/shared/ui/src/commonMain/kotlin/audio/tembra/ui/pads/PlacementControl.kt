package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.transport.TransportButton

/**
 * Where the pattern lies on Timeline (feature 014, contracts/pads-ui.md §4; spec FR-030): "On Timeline: bars 9–16",
 * then "−" and "+", named "Shorter by one bar" and "Longer by one bar", which move the clip's end to its previous and
 * next bar line as the handle on Timeline does, one bar at a time. A button that cannot act ([PlacementUi.canShorten],
 * [PlacementUi.canLengthen]), and both while not [enabled], are unavailable; the readout stays.
 */
@Composable
internal fun PlacementControl(
    placement: PlacementUi,
    onShorter: () -> Unit,
    onLonger: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = placement.text,
            style = TembraTheme.typography.labelMedium,
            color = TembraTheme.colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = TembraTheme.spacing.xs).testTag(PadsTestTags.PLACEMENT),
        )
        TransportButton(
            icon = TembraIcon.Remove,
            description = PadsCopy.shorterByOneBar,
            onClick = onShorter,
            enabled = enabled && placement.canShorten,
            testTag = PadsTestTags.PLACEMENT_SHORTER,
        )
        TransportButton(
            icon = TembraIcon.Add,
            description = PadsCopy.longerByOneBar,
            onClick = onLonger,
            enabled = enabled && placement.canLengthen,
            testTag = PadsTestTags.PLACEMENT_LONGER,
        )
    }
}
