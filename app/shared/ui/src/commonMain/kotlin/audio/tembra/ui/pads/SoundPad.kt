package audio.tembra.ui.pads

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.engine.TransportSnapshot
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.designsystem.hoverArea
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.icon
import kotlin.math.max
import kotlinx.coroutines.launch

/**
 * A sound's pad (feature 014, contracts/pads-ui.md §7; spec FR-032, FR-043, FR-046): the sound's glyph and name on the
 * design system's pad colour, `winePad` at rest and `winePadMid` with an outline when [selected]; a muted sound is
 * drawn dimmed. The glyph stands over the name where the pad is high enough for the two with room to spare, and
 * before it in a lower pad (a low grid row, a short window, large fonts): the pad decides that from its own height,
 * in its layout. A press selects the sound and plays it, at the press and not at the release, so several pads pressed
 * together all sound; Enter does the same for the keyboard.
 *
 * The pad pulses towards `winePadActive` whenever its sound plays: after a press, and while the project plays on every
 * step of [timing] that holds an audible hit of it. Both pulses are drawn from time in the draw phase (the press's from
 * an animation only the draw lambda reads, the playback's from [telemetry]), so a pulse recomposes nothing. Under
 * reduce motion it pulses at neither (FR-068).
 *
 * For assistive technology the pad is one button: the sound's name, whether it is selected, muted or soloed, and
 * "plays the sound" as what activating it does.
 */
@Composable
internal fun SoundPad(
    sound: SoundUi,
    selected: Boolean,
    timing: PatternTiming,
    playing: Boolean,
    telemetry: TransportTelemetry,
    onPress: (DrumSound) -> Unit,
    modifier: Modifier = Modifier,
) {
    val daw = TembraTheme.daw
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val scope = rememberCoroutineScope()
    val pressed = remember { Animatable(0f) }
    // Under reduce motion the pad does not pulse, neither after a press nor while its sound plays (FR-068): a press is
    // still heard, and the frame tick that only the pulse needs is not asked for.
    val reduceMotion = TembraTheme.motion.reduceMotion
    val press by rememberUpdatedState<() -> Unit> {
        onPress(sound.sound)
        if (!reduceMotion) {
            scope.launch {
                pressed.snapTo(1f)
                pressed.animateTo(0f, tween(PULSE_MILLIS, easing = LinearEasing))
            }
        }
    }
    val pulses = playing && !reduceMotion
    val tick = rememberFrameTick(active = pulses)
    val snapshot = remember { TransportSnapshot() }
    val density = LocalDensity.current
    val outline = remember(density) { Stroke(with(density) { SelectedOutline.toPx() }) }

    val rest = if (selected) daw.winePadMid else daw.winePad
    val active = daw.winePadActive
    val outlineColor = daw.roseLight
    val ringColor = colors.primary
    val ringWidth = spacing.focusRingWidth
    val content = if (sound.muted) colors.onSurface.copy(alpha = MUTED_CONTENT_ALPHA) else colors.onSurface
    val description = buildString {
        append(sound.name)
        if (sound.muted) append(", ").append(PadsCopy.muted)
        if (sound.soloed) append(", ").append(PadsCopy.soloed)
    }
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = spacing.touchTargetMin, minHeight = spacing.touchTargetMin)
            .testTag(PadsTestTags.sound(sound.sound))
            .pointerHoverIcon(PointerIcon.Hand)
            .hoverable(source)
            .onKeyEvent { event ->
                val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                if (enter && event.type == KeyEventType.KeyDown) press()
                enter
            }
            .focusable(interactionSource = source)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.type != PointerType.Mouse || currentEvent.buttons.isPrimaryPressed) {
                        // At the press, not the release: a pad is played, not clicked (spec FR-046).
                        press()
                        down.consume()
                    }
                    waitForUpOrCancellation()
                }
            }
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = description
                this.selected = selected
                onClick(label = PadsCopy.playsTheSound) {
                    press()
                    true
                }
            }
            .drawBehind {
                var pulse = pressed.value
                if (pulses) {
                    telemetry.read(tick.longValue, snapshot)
                    if (snapshot.playing && sound.audible) {
                        val beats = timing.audibleBeats(snapshot)
                        if (timing.code(sound.sound, timing.stepAt(beats)) != 0) pulse = max(pulse, PadsPulse.at(timing.secondsIntoStep(beats)))
                    }
                }
                val fill = if (pulse > 0f) lerp(rest, active, pulse) else rest
                val radius = CornerRadius(PadRadius.toPx())
                drawRoundRect(color = if (sound.muted) fill.copy(alpha = MUTED_FILL_ALPHA) else fill, cornerRadius = radius)
                if (selected) {
                    val width = outline.width
                    drawRoundRect(
                        color = outlineColor,
                        topLeft = Offset(width / 2, width / 2),
                        size = Size(size.width - width, size.height - width),
                        cornerRadius = CornerRadius(radius.x - width / 2),
                        style = outline,
                    )
                }
                if (focused) drawFocusRing(ringColor, ringWidth.toPx(), radius)
            }
            .hoverArea(hovered, PadRadius),
        contentAlignment = Alignment.Center,
    ) {
        PadLabel(modifier = Modifier.padding(horizontal = spacing.xs)) {
            Icon(imageVector = TembraIcons.vector(sound.sound.icon), contentDescription = null, tint = content)
            Text(text = sound.name, style = TembraTheme.typography.labelMedium, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * A pad's glyph and name, the two children of [content] in that order: the glyph over the name, both centred, where
 * the height holds the two with [LabelBreath] above and under them; else the glyph, smaller, before the name on one
 * line; and the name alone where the glyph beside it would cut the name short ([PadLabelArrangement]). Decided in
 * the layout from the room it is given, so the same pad serves a tall pad and a low row.
 */
@Composable
private fun PadLabel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val glyph = measurables[0]
        val name = measurables[1]
        val stackedGlyph = GlyphSize.roundToPx()
        val side = InlineGlyphSize.roundToPx()
        val gap = InlineGap.roundToPx()
        val arrangement = PadLabelArrangement.of(
            width = constraints.maxWidth,
            height = if (constraints.hasBoundedHeight) constraints.maxHeight else null,
            stackedHeight = stackedGlyph + name.minIntrinsicHeight(constraints.maxWidth) + LabelBreath.roundToPx() * 2,
            inlineWidth = side + gap + name.maxIntrinsicWidth(Constraints.Infinity),
        )
        when (arrangement) {
            PadLabelArrangement.Stacked -> {
                val icon = glyph.measure(Constraints.fixed(stackedGlyph, stackedGlyph))
                val text = name.measure(Constraints(maxWidth = constraints.maxWidth))
                val width = maxOf(icon.width, text.width)
                layout(width, icon.height + text.height) {
                    icon.place((width - icon.width) / 2, 0)
                    text.place((width - text.width) / 2, icon.height)
                }
            }
            PadLabelArrangement.Inline -> {
                val icon = glyph.measure(Constraints.fixed(side, side))
                val text = name.measure(Constraints(maxWidth = (constraints.maxWidth - side - gap).coerceAtLeast(0)))
                val height = maxOf(icon.height, text.height)
                layout(icon.width + gap + text.width, height) {
                    icon.place(0, (height - icon.height) / 2)
                    text.place(icon.width + gap, (height - text.height) / 2)
                }
            }
            PadLabelArrangement.NameAlone -> {
                // The glyph is neither measured nor placed, so it is not drawn: the name has the line to itself.
                val text = name.measure(Constraints(maxWidth = constraints.maxWidth))
                layout(text.width, text.height) { text.place(0, 0) }
            }
        }
    }
}

private val PadRadius: Dp = 12.dp
private val GlyphSize: Dp = 24.dp
private val InlineGlyphSize: Dp = 20.dp
private val InlineGap: Dp = 4.dp

/** The room a pad keeps above and under a glyph that stands over its name. */
private val LabelBreath: Dp = 6.dp
private val SelectedOutline: Dp = 2.dp

/** A press's pulse lasts as long as a sounding hit's: [PadsPulse.SECONDS]. */
private const val PULSE_MILLIS = 120
private const val MUTED_CONTENT_ALPHA = 0.38f
private const val MUTED_FILL_ALPHA = 0.5f
