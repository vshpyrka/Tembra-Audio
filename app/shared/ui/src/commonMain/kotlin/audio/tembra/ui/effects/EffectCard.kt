package audio.tembra.ui.effects

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.MoveDirection
import audio.tembra.ui.designsystem.TembraCard
import audio.tembra.ui.designsystem.onSecondaryClick
import audio.tembra.ui.designsystem.pointerMenuItem
import audio.tembra.ui.designsystem.verticalScrollWithScrollbar
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.theme.TembraTheme

/**
 * One effect of a rack as a card (feature 013, contracts/effects-ui.md "EffectCard"; spec FR-012, FR-013, FR-016,
 * FR-017, FR-043, FR-045, FR-048, FR-063 to FR-065): the header row always, and while the card is open its body: the
 * plot, an equaliser's band rows, the chips and the knobs. The body opens and closes over the motion token's time and
 * leaves composition when it has closed, so a collapsed card holds no plot and no knob; under reduce motion it is
 * there or gone at once. A card whose effect does not sound draws dimmed, its controls as live as before.
 *
 * The body has two forms, chosen by [layout]. The plot above the controls: as wide as the card and 160 dp tall, the
 * controls under it as tall as they need. The plot beside the controls ([RackLayout.plotBeside], a window shorter than
 * 480 dp): each takes half the card's width, and the body is as tall as leaves the whole card, header and body,
 * inside [viewportHeight], the height of the host's viewport, though never under the plot's 120 dp; controls that
 * need more scroll beside the plot. A host that names no height gets a body of 160 dp.
 *
 * The card is one focus group. It keeps count of its knobs that a pointer holds: the plot asks it whether one is held
 * before it glides (spec FR-043, FR-044), and the rack is told when the first is pressed and the last let go. The
 * header's menu moves, resets and removes the effect and sets a preset; a secondary click anywhere on the card opens
 * that menu at the pointer (feature 011's rule).
 *
 * [index] is the card's place in its rack, which its tags carry; [owner], [tempo] and [signature] are the rack's. The
 * last two have no default: a composable's default of the value class `Tempo` is built from zero on iOS, which the
 * class refuses, so the rack's are always handed down.
 */
@Composable
internal fun EffectCard(
    effect: EffectUi,
    index: Int,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    layout: RackLayout,
    tempo: Tempo,
    signature: TimeSignature,
    modifier: Modifier = Modifier,
    owner: String = "",
    viewportHeight: Dp = Dp.Unspecified,
) {
    val motion = TembraTheme.motion
    // Read in the layer block only: a switch dims the card without recomposing it.
    val dim = animateFloatAsState(
        targetValue = if (effect.sounds) 1f else EffectCardDefaults.DimmedAlpha,
        animationSpec = tween(motion.effectiveDuration, easing = motion.standardEasing),
        label = "effectCardDim",
    )
    // How many of the card's knobs a pointer holds: plain, read by the plot in its effects and in draw.
    val holding = remember { intArrayOf(0) }
    val held = remember(holding) { { holding[0] > 0 } }
    val onHeld: (Boolean) -> Unit = remember(holding, callbacks) {
        { now ->
            val before = holding[0]
            holding[0] = (before + if (now) 1 else -1).coerceAtLeast(0)
            if (before == 0 && now) callbacks.onHeld(true)
            if (before == 1 && !now) callbacks.onHeld(false)
        }
    }
    val menu = rememberEffectMenuState()
    val density = LocalDensity.current
    val open = effect.open && effect.type != null
    TembraCard(
        modifier = modifier
            .focusGroup()
            .pointerMenuItem(menu.anchor)
            .onSecondaryClick(effect.id) { position -> menu.openAt(position, density) },
        testTag = EffectsTestTags.card(index),
    ) {
        Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = dim.value }) {
            EffectCardHeader(
                effect = effect,
                onToggleCard = { callbacks.onToggleCard(effect.id) },
                onOn = { on -> callbacks.onEffectOn(effect.id, on) },
                onMenu = { entry ->
                    when (entry) {
                        EffectsTestTags.ENTRY_MOVE_UP -> callbacks.onMove(effect.id, MoveDirection.Up)
                        EffectsTestTags.ENTRY_MOVE_DOWN -> callbacks.onMove(effect.id, MoveDirection.Down)
                        EffectsTestTags.ENTRY_RESET -> callbacks.onReset(effect.id)
                        EffectsTestTags.ENTRY_REMOVE -> callbacks.onRemove(effect.id)
                    }
                },
                onPreset = { name -> callbacks.onPreset(effect.id, name) },
                tempo = tempo,
                signature = signature,
                menu = menu,
            )
            AnimatedVisibility(
                visible = open,
                // A closing body takes no room in the layout that is aimed at: the cards under it start for their places with it.
                modifier = Modifier.absentAhead(!open),
                enter = if (motion.reduceMotion) {
                    EnterTransition.None
                } else {
                    expandVertically(tween(motion.standardDuration, easing = motion.standardEasing)) + fadeIn(tween(motion.standardDuration, easing = motion.standardEasing))
                },
                exit = if (motion.reduceMotion) {
                    ExitTransition.None
                } else {
                    shrinkVertically(tween(motion.standardDuration, easing = motion.standardEasing)) + fadeOut(tween(motion.standardDuration, easing = motion.standardEasing))
                },
            ) {
                EffectCardBody(
                    effect = effect,
                    callbacks = callbacks,
                    telemetry = telemetry,
                    layout = layout,
                    owner = owner,
                    tempo = tempo,
                    signature = signature,
                    viewportHeight = viewportHeight,
                    held = held,
                    onHeld = onHeld,
                )
            }
        }
    }
}

/**
 * Inside a `LookaheadScope`, reports no height in the pass that measures the layout aimed at while [absent]: what is
 * on its way out (a closing body, a card leaving its rack) still draws and shrinks, and what stands under it moves to
 * where it will stand in the same time instead of waiting for the room. Outside such a scope, and while not [absent],
 * it changes nothing.
 */
internal fun Modifier.absentAhead(absent: Boolean): Modifier = if (!absent) {
    this
} else {
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, if (isLookingAhead) 0 else placeable.height) { placeable.place(0, 0) }
    }
}

/** What an open card shows under its header: the plot above its controls, or beside them in a short window. */
@Composable
private fun EffectCardBody(
    effect: EffectUi,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    layout: RackLayout,
    owner: String,
    tempo: Tempo,
    signature: TimeSignature,
    viewportHeight: Dp,
    held: () -> Boolean,
    onHeld: (Boolean) -> Unit,
) {
    val spacing = TembraTheme.spacing
    if (layout.plotBeside) {
        val height = when {
            viewportHeight.isSpecified -> (viewportHeight - EffectCardDefaults.RowHeight).coerceAtLeast(EffectCardDefaults.PlotMinHeight)
            else -> EffectCardDefaults.PlotHeight
        }
        Row(modifier = Modifier.fillMaxWidth().height(height)) {
            EffectPlot(
                effect = effect,
                callbacks = callbacks,
                telemetry = telemetry,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                owner = owner,
                tempo = tempo,
                signature = signature,
                held = held,
            )
            EffectControls(
                effect = effect,
                callbacks = callbacks,
                owner = owner,
                tempo = tempo,
                signature = signature,
                onHeld = onHeld,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScrollWithScrollbar(rememberScrollState())
                    .padding(horizontal = spacing.md, vertical = spacing.sm),
            )
        }
    } else {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            EffectPlot(
                effect = effect,
                callbacks = callbacks,
                telemetry = telemetry,
                modifier = Modifier.fillMaxWidth().height(EffectCardDefaults.PlotHeight),
                owner = owner,
                tempo = tempo,
                signature = signature,
                held = held,
            )
            EffectControls(
                effect = effect,
                callbacks = callbacks,
                owner = owner,
                tempo = tempo,
                signature = signature,
                onHeld = onHeld,
                modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.md),
            )
        }
    }
}

/** An equaliser's band rows, then the effect's chips and knobs. */
@Composable
private fun EffectControls(
    effect: EffectUi,
    callbacks: RackCallbacks,
    owner: String,
    tempo: Tempo,
    signature: TimeSignature,
    onHeld: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = effect.settings
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(TembraTheme.spacing.sm)) {
        if (settings is EqSettings) {
            EqBandRows(
                bands = settings.bands,
                selected = effect.editedBand,
                onSelect = { band -> callbacks.onSelectBand(effect.id, band) },
                onBandOn = { band, on -> callbacks.onChoose(effect.id, settings.withBand(band) { it.copy(on = on) }) },
                modifier = Modifier.fillMaxWidth(),
                index = effect.index,
            )
        }
        EffectKnobs(effect = effect, callbacks = callbacks, tempo = tempo, signature = signature, owner = owner, onHeld = onHeld)
    }
}
