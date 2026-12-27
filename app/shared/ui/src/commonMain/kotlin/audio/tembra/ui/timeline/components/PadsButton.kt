package audio.tembra.ui.timeline.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.ui.designsystem.TembraTooltip
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.pads.LocalDrumSequencerShown
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineCopy

/**
 * A drum track header's way into the sequencer (feature 014, spec FR-010; contracts/pads-ui.md §10): the Pads glyph in
 * the track's colour, in the arm toggle's place and of its [size] (44 dp, 36 dp in the expanded header), since a drum
 * track is never armed. Over a `surfaceContainerHigh` disc on hover, inside the `primary` ring with the keyboard
 * focus; a button named "Open drum sequencer", which is also its hover and focus tooltip. Not [enabled] while a
 * count-in or a take runs (spec FR-013). With the drum sequencer hidden (release builds, 2026-12-25) only its place
 * stays, so the header keeps its layout.
 */
@Composable
internal fun PadsButton(
    trackTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = TembraTheme.spacing.touchTargetMin,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
) {
    if (!LocalDrumSequencerShown.current) {
        Box(modifier.size(size))
        return
    }
    val colors = TembraTheme.colors
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val disc = colors.surfaceContainerHigh
    val ring = TembraTheme.spacing.focusRingWidth
    val ringColor = colors.primary
    TembraTooltip(text = TimelineCopy.openDrumSequencer, interactionSource = source, modifier = modifier) {
        Box(
            modifier = Modifier
                .size(size)
                .drawBehind {
                    if (hovered && enabled) drawCircle(color = disc, radius = this.size.minDimension / 2)
                    if (focused) drawFocusRing(ringColor, ring.toPx(), CornerRadius(this.size.minDimension / 2))
                }
                .clickable(enabled = enabled, interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = TimelineCopy.openDrumSequencer }
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = TembraIcons.vector(TembraIcon.GridView),
                contentDescription = null,
                tint = if (enabled) trackTint else trackTint.copy(alpha = DisabledAlpha),
                modifier = Modifier.size(GlyphSize),
            )
        }
    }
}

private val GlyphSize = 20.dp

/** Material's alpha for the content of a control that is not available. */
private const val DisabledAlpha = 0.38f
