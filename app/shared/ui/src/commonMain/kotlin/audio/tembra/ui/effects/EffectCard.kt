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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.isSpecified
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.MoveDirection
import audio.tembra.ui.automation.ControlAutomation
import audio.tembra.ui.automation.LocalControlMenuRegions
import audio.tembra.ui.automation.controlMenuRegions
import audio.tembra.ui.automation.rememberControlMenuRegions
import audio.tembra.ui.designsystem.TembraCard
import audio.tembra.ui.designsystem.onSecondaryClick
import audio.tembra.ui.designsystem.pointerMenuItem
import audio.tembra.ui.designsystem.verticalScrollWithScrollbar
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.session.LiveSettings
import audio.tembra.ui.session.SpectrumTelemetry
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
 * The card is one focus group. It keeps count of its controls that a pointer holds, its knobs and the handles of its
 * plot alike ([CardHold]): the plot asks it whether one is held before it glides, a knob before it turns after a change
 * it did not make, and the plot learns from it which change was a knob's single key or wheel step (spec FR-043,
 * FR-044); the rack is told when the first control is pressed and the last let go. The header's menu moves, resets and
 * removes the effect and sets a preset; a secondary click anywhere on the card opens that menu at the pointer (feature
 * 011's rule).
 *
 * [index] is the card's place in its rack, which its tags carry; [owner], [tempo] and [signature] are the rack's. The
 * last two have no default: a composable's default of the value class `Tempo` is built from zero on iOS, which the
 * class refuses, so the rack's are always handed down.
 *
 * While the project plays and a knob of the effect follows a curve or is being written, the card asks the screen's
 * automation for the effect's settings as they sound and hands them to its plot, which draws from them at each frame
 * (feature 015, spec FR-040); its knobs are given theirs one by one, where they are composed.
 */
@Composable
internal fun EffectCard(
    effect: EffectUi,
    index: Int,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    spectrum: SpectrumTelemetry,
    layout: RackLayout,
    tempo: Tempo,
    signature: TimeSignature,
    modifier: Modifier = Modifier,
    owner: String = "",
    viewportHeight: Dp = Dp.Unspecified,
    /** The automation the rack's screen shares with the card's knobs (feature 015); none, and they are what they were. */
    controls: ControlAutomation = ControlAutomation.None,
    /** Whose rack the effect is in: the plot's playing settings are asked for under it (spec FR-040). Null, and the plot is what it was. */
    rack: RackTarget? = null,
) {
    val motion = TembraTheme.motion
    // The plot's source while the project plays and a knob of the effect follows a curve or is being written: asked for
    // here, once for the effect's automation, and read by the plot where it is placed and drawn.
    val live = remember(controls, rack, effect.id, effect.automation) { rack?.let { controls.liveOf(it, effect) } }
    // Read in the layer block only: a switch dims the card without recomposing it.
    val dim = animateFloatAsState(
        targetValue = if (effect.sounds) 1f else EffectCardDefaults.DimmedAlpha,
        animationSpec = tween(motion.effectiveDuration, easing = motion.standardEasing),
        label = "effectCardDim",
    )
    // What the card's knobs and its plot know of one another: plain, read in their effects and in draw.
    val currentCallbacks by rememberUpdatedState(callbacks)
    val hold = remember { CardHold { now -> currentCallbacks.onHeld(now) } }
    val menu = rememberEffectMenuState()
    val density = LocalDensity.current
    // The card takes every secondary press itself and asks these first: on a knob with a menu, that menu opens (feature 015).
    val regions = rememberControlMenuRegions()
    val open = effect.open && effect.type != null
    TembraCard(
        modifier = modifier
            .focusGroup()
            .pointerMenuItem(menu.anchor)
            .controlMenuRegions(regions)
            .onSecondaryClick(effect.id, regions) { position -> menu.openAt(position, density) },
        testTag = EffectsTestTags.card(index),
    ) {
        HeaderAndBody(
            limit = if (layout.plotBeside) viewportHeight else Dp.Unspecified,
            modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = dim.value },
        ) {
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
                CompositionLocalProvider(LocalControlMenuRegions provides regions) {
                    EffectCardBody(
                        effect = effect,
                        callbacks = callbacks,
                        telemetry = telemetry,
                        spectrum = spectrum,
                        layout = layout,
                        owner = owner,
                        tempo = tempo,
                        signature = signature,
                        viewportHeight = viewportHeight,
                        hold = hold,
                        controls = controls,
                        live = live,
                    )
                }
            }
        }
    }
}

/**
 * A card's header with its body under it, as a column places them. With a [limit], the height the card may take in
 * its host, the body is given what the header leaves of it as the header measures: a header is taller than its 56 dp
 * at a larger font size, and a body sized from the 56 dp then pushed the card's end under the transport bar (the
 * largest font in a short window, 2026-11-30). The body is never given less than the plot's least height. Without a
 * limit the body is as tall as it asks. A body that has closed is not in [content], and the header stands alone.
 */
@Composable
private fun HeaderAndBody(limit: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val loose = constraints.copy(minHeight = 0)
        val header = measurables.first().measure(loose)
        val room = when {
            limit.isSpecified -> (limit.roundToPx() - header.height).coerceAtLeast(EffectCardDefaults.PlotMinHeight.roundToPx())
            loose.hasBoundedHeight -> (loose.maxHeight - header.height).coerceAtLeast(0)
            else -> Constraints.Infinity
        }
        val bodies = measurables.drop(1).map { it.measure(loose.copy(maxHeight = room)) }
        val height = header.height + bodies.sumOf { it.height }
        layout(header.width, constraints.constrainHeight(height)) {
            var y = 0
            (listOf(header) + bodies).forEach { placeable ->
                placeable.placeRelative(0, y)
                y += placeable.height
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
    spectrum: SpectrumTelemetry,
    layout: RackLayout,
    owner: String,
    tempo: Tempo,
    signature: TimeSignature,
    viewportHeight: Dp,
    hold: CardHold,
    controls: ControlAutomation,
    live: LiveSettings?,
) {
    val spacing = TembraTheme.spacing
    // The plot tells the card, not the rack, that one of its handles is held: the card's knobs then follow it (spec FR-043).
    val plotCallbacks = remember(callbacks, hold) { callbacks.copy(onHeld = hold.onHeld) }
    if (layout.plotBeside) {
        // With a viewport the card gives the body what its header leaves of it ([HeaderAndBody]), and the body fills that.
        val height = if (viewportHeight.isSpecified) Modifier.fillMaxHeight() else Modifier.height(EffectCardDefaults.PlotHeight)
        Row(modifier = Modifier.fillMaxWidth().then(height)) {
            EffectPlot(
                effect = effect,
                callbacks = plotCallbacks,
                telemetry = telemetry,
                spectrum = spectrum,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                owner = owner,
                tempo = tempo,
                signature = signature,
                held = hold.held,
                stepped = hold.takeStep,
                live = live,
            )
            EffectControls(
                effect = effect,
                callbacks = callbacks,
                owner = owner,
                tempo = tempo,
                signature = signature,
                hold = hold,
                controls = controls,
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
                callbacks = plotCallbacks,
                telemetry = telemetry,
                spectrum = spectrum,
                modifier = Modifier.fillMaxWidth().height(EffectCardDefaults.PlotHeight),
                owner = owner,
                tempo = tempo,
                signature = signature,
                held = hold.held,
                stepped = hold.takeStep,
                live = live,
            )
            EffectControls(
                effect = effect,
                callbacks = callbacks,
                owner = owner,
                tempo = tempo,
                signature = signature,
                hold = hold,
                controls = controls,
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
    hold: CardHold,
    controls: ControlAutomation,
    modifier: Modifier = Modifier,
) {
    val settings = effect.settings
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(TembraTheme.spacing.sm)) {
        if (settings is EqSettings) {
            // The rows read the values on show, as the band's knobs and its node do (feature 015, spec FR-040); a
            // band's switch is built on what is stored, so it carries no curve's value into the document.
            EqBandRows(
                bands = (effect.shown as? EqSettings ?: settings).bands,
                selected = effect.editedBand,
                onSelect = { band -> callbacks.onSelectBand(effect.id, band) },
                onBandOn = { band, on -> callbacks.onChoose(effect.id, settings.withBand(band) { it.copy(on = on) }) },
                modifier = Modifier.fillMaxWidth(),
                index = effect.index,
            )
        }
        EffectKnobs(effect = effect, callbacks = callbacks, tempo = tempo, signature = signature, owner = owner, hold = hold, controls = controls)
    }
}
