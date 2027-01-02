package audio.tembra.ui.transport

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import audio.tembra.engine.perf.PerfSection
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.perf.anchorRoot
import audio.tembra.ui.perf.traceFirstMeasure
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.shortcuts.RegisterOverlay

/**
 * The phone bar's master volume (spec FR-007, D1 2026-10-26): below 600 dp of bar width the inline slider gives way to
 * this 44 dp speaker button, a [TransportButton] whose disc fills while its pop-up is open. It reads "Master volume,
 * 80 percent" and stays enabled without a project, as the slider does. A tap opens [MasterVolumePopup] above the bar and
 * a second one closes it, as does the pop-up's own dismiss. [popupClearance] is the distance from the button's top to
 * the bar's plus the gap the card keeps above the bar.
 */
@Composable
internal fun MasterVolumeButton(
    percent: Int,
    onVolume: (Int) -> Unit,
    popupClearance: Dp,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    // The pop-up anchors to the layout that calls it: this box, the button's own bounds.
    Box(modifier = modifier) {
        TransportButton(
            icon = TembraIcon.VolumeUp,
            description = TransportCopy.masterVolume,
            onClick = { open = !open },
            selected = open,
            // TransportButton names its target but carries no state: its semantics are restated here with the percentage.
            modifier = Modifier
                .testTag(MASTER_BUTTON_TAG)
                .clearAndSetSemantics {
                    contentDescription = TransportCopy.masterVolume
                    stateDescription = TransportCopy.masterVolumeState(percent)
                    role = Role.Button
                    onClick {
                        open = !open
                        true
                    }
                },
        )
        MasterVolumePopup(open = open, percent = percent, onVolume = onVolume, onDismiss = { open = false }, clearance = popupClearance)
    }
}

/**
 * The speaker button's pop-up (spec FR-007, D1 2026-10-26): a card on `surfaceLevel4` (DESIGN.md's popover level) with
 * the `surface_level2_border` seam and the `medium` radius, holding [MasterVolumeSlider] at 200 dp and its percentage.
 * Changes reach [onVolume] while dragging, as from the inline slider. It anchors to the layout that calls it and sits
 * [clearance] above that anchor, centred on it and kept inside the window; only a window with no room above (a bar at
 * the top) puts it below. A tap outside, Back and a hardware Escape ask [onDismiss] through the platform pop-up; the
 * card answers an Escape that reaches Compose itself, sent to its focused slider. The card is the root of a window of
 * its own, so it carries [anchorRoot] for the journeys' UiAutomator, and its first measure is the `transport.masterPopup`
 * section (contracts/perf-instrumentation.md).
 *
 * It grows out of the button and shrinks back into it: the card fades and scales between [CLOSED_SCALE] and its full
 * size about the point of its edge nearest the anchor's centre, over the theme's standard motion, in draw alone, so its
 * layout and the slider's bounds are final from the first frame. It stays composed until it has shrunk away; while it
 * does, it no longer takes the focus, so the next touch reaches the screen below. Reduce motion shows and hides it at once.
 */
@Composable
internal fun MasterVolumePopup(
    open: Boolean,
    percent: Int,
    onVolume: (Int) -> Unit,
    onDismiss: () -> Unit,
    clearance: Dp = 0.dp,
) {
    // The card outlives `open` by its closing motion.
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = open
    if (!shown.currentState && !shown.targetState) return
    val daw = TembraTheme.daw
    val spacing = TembraTheme.spacing
    val motion = TembraTheme.motion
    val density = LocalDensity.current
    val margin = spacing.sm
    val spec: FiniteAnimationSpec<Float> =
        if (motion.reduceMotion) snap() else tween(motion.standardDuration, easing = motion.standardEasing)
    val transition = rememberTransition(shown, label = "masterVolumePopup")
    val scale = transition.animateFloat(transitionSpec = { spec }, label = "scale") { if (it) 1f else CLOSED_SCALE }
    val alpha = transition.animateFloat(transitionSpec = { spec }, label = "alpha") { if (it) 1f else 0f }
    val position = remember(density, clearance, margin) {
        with(density) { AboveAnchor(clearance = clearance.roundToPx(), margin = margin.roundToPx()) }
    }
    if (open) RegisterOverlay(onDismiss)
    Popup(
        popupPositionProvider = position,
        // A closing card has nothing left to dismiss: a tap on the button meanwhile opens it again, and its own report of a
        // touch outside must not undo that.
        onDismissRequest = if (open) onDismiss else null,
        properties = PopupProperties(focusable = open),
    ) {
        Surface(
            modifier = Modifier
                // Read in the draw phase: the motion recomposes and measures nothing.
                .graphicsLayer {
                    this.alpha = alpha.value
                    scaleX = scale.value
                    scaleY = scale.value
                    transformOrigin = TransformOrigin(position.originX, position.originY)
                }
                .anchorRoot()
                .traceFirstMeasure(PerfSection.TRANSPORT_MASTER_POPUP)
                .testTag(MASTER_POPUP_TAG)
                .semantics { paneTitle = TransportCopy.masterVolume }
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.Escape) return@onPreviewKeyEvent false
                    // Closed on release, as the platform pop-up does, so the release never reaches the window below.
                    if (event.type == KeyEventType.KeyUp) onDismiss()
                    true
                },
            shape = RoundedCornerShape(TembraShapes.medium),
            color = daw.surfaceLevel4,
            contentColor = TembraTheme.colors.onSurface,
            border = BorderStroke(spacing.seam, daw.surfaceLevel2Border),
        ) {
            Row(
                // The side padding, as the gap, clears the room Material's slider node takes past its slot.
                modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(masterPercentGap()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MasterVolumeSlider(
                    percent = percent,
                    onVolume = onVolume,
                    modifier = Modifier.width(PopupSliderWidth),
                    // The sliders' usual grey is all but the card's own colour.
                    unfilled = TembraTheme.colors.outlineVariant,
                )
                MasterVolumePercent(percent = percent)
            }
        }
    }
}

/**
 * [clearance] px above the anchor, centred on it and at least [margin] px inside the window's sides; below the anchor by
 * the same clearance only when the window has no room above it. Placing the card also fixes the point it grows from,
 * as fractions of its size: [originX] under the anchor's centre, [originY] on the edge that faces the anchor.
 */
private class AboveAnchor(private val clearance: Int, private val margin: Int) : PopupPositionProvider {
    var originX by mutableFloatStateOf(0.5f)
        private set
    var originY by mutableFloatStateOf(1f)
        private set

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val centred = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2
        val rightmost = windowSize.width - popupContentSize.width - margin
        val x = if (rightmost < margin) (windowSize.width - popupContentSize.width) / 2 else centred.coerceIn(margin, rightmost)
        val above = anchorBounds.top - clearance - popupContentSize.height
        val y = if (above >= 0) above else anchorBounds.bottom + clearance
        if (popupContentSize.width > 0) {
            originX = ((anchorBounds.left + anchorBounds.width / 2f - x) / popupContentSize.width).coerceIn(0f, 1f)
        }
        originY = if (above >= 0) 1f else 0f
        return IntOffset(x, y)
    }
}

internal const val MASTER_BUTTON_TAG = PerfAnchors.TRANSPORT_MASTER_BUTTON
internal const val MASTER_POPUP_TAG = "transport.master.popup"

/** The card's size when it starts to grow and when it has shrunk away. */
private const val CLOSED_SCALE = 0.8f

/** The pop-up's slider: wider than the phone bar could ever give it inline. */
private val PopupSliderWidth = 200.dp
