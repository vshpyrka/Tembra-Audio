package audio.tembra.ui.pads

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.engine.TransportSnapshot
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.designsystem.hoverArea
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme

/**
 * The bar chips (feature 014, contracts/pads-ui.md §4, §9; spec FR-034): one chip for each of the pattern's [bars],
 * "1" to "4", and none for a pattern of one bar. The chip of [barOnShow] is selected; a tap on another asks for its
 * bar, from 0, through [onBar]. While [playing], the chip of the bar that sounds carries the playhead's outline, drawn
 * from [telemetry] through [timing] in the frame that draws it, so nothing recomposes while the playhead moves
 * (`compose-performance`: telemetry is read in the draw phase only).
 *
 * Each chip is a tab with selected semantics, named "Bar N" for assistive technology, and a 44 dp target with its
 * 32 dp drawing in the middle, filled as the design system's chips are: `secondaryContainer` when selected,
 * `surfaceContainerHigh` otherwise; keyboard focus draws a `primary` ring.
 */
@Composable
internal fun BarChips(
    bars: Int,
    barOnShow: Int,
    onBar: (Int) -> Unit,
    timing: PatternTiming,
    playing: Boolean,
    telemetry: TransportTelemetry,
    modifier: Modifier = Modifier,
) {
    if (bars <= 1) return
    val tick = rememberFrameTick(active = playing)
    // One snapshot for the chips: they read it in turn, on the main thread, in the frame that draws them.
    val snapshot = remember { TransportSnapshot() }
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = PadsLayout.Margin).testTag(PadsTestTags.BARS).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ChipGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (bar in 0 until bars) {
            BarChip(bar, selected = bar == barOnShow, onBar, timing, playing, telemetry, tick, snapshot)
        }
    }
}

@Composable
private fun BarChip(
    bar: Int,
    selected: Boolean,
    onBar: (Int) -> Unit,
    timing: PatternTiming,
    playing: Boolean,
    telemetry: TransportTelemetry,
    tick: LongState,
    snapshot: TransportSnapshot,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val playhead = TembraTheme.daw.playhead
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val fill = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh
    val content = when {
        selected -> colors.onSecondaryContainer
        hovered -> colors.onSurface
        else -> colors.onSurfaceVariant
    }
    val tag = PadsTestTags.bar(bar)
    Box(
        modifier = Modifier
            .size(ChipWidth, spacing.touchTargetMin)
            .testTag(tag)
            .focusIdentity(tag)
            .hoverArea(hovered, TembraShapes.small)
            .pointerHoverIcon(PointerIcon.Hand)
            .selectable(selected = selected, interactionSource = source, indication = null, role = Role.Tab) { if (!selected) onBar(bar) }
            .semantics { contentDescription = PadsCopy.bar(bar + 1) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(spacing.chipHeight)
                .testTag(PadsTestTags.barSurface(bar))
                .drawBehind {
                    val radius = CornerRadius(TembraShapes.default.toPx())
                    drawRoundRect(color = fill, cornerRadius = radius)
                    if (playing) {
                        telemetry.read(tick.longValue, snapshot)
                        if (snapshot.playing) {
                            val sounding = timing.stepAt(timing.audibleBeats(snapshot))
                            if (!sounding.isNone && sounding.bar == bar) {
                                val width = SoundingOutline.toPx()
                                drawRoundRect(
                                    color = playhead,
                                    topLeft = Offset(width / 2, width / 2),
                                    size = Size(size.width - width, size.height - width),
                                    cornerRadius = radius,
                                    style = Stroke(width),
                                )
                            }
                        }
                    }
                    if (focused) drawFocusRing(colors.primary, spacing.focusRingWidth.toPx(), radius)
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "${bar + 1}", style = TembraTheme.typography.labelMedium, color = content, maxLines = 1)
        }
    }
}

/** A chip's width: wider than its 44 dp target needs, so that a number reads as a chip and not as a key. */
private val ChipWidth: Dp = 56.dp
private val ChipGap: Dp = 8.dp

/** The sounding bar's outline, as wide as the sounding step's. */
private val SoundingOutline: Dp = 2.dp
