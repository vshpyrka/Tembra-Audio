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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.MoveDirection
import audio.tembra.ui.designsystem.TembraCard
import audio.tembra.ui.designsystem.onSecondaryClick
import audio.tembra.ui.designsystem.pointerMenuItem
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.theme.TembraTheme

/**
 * One effect of a rack as a card (feature 013, contracts/effects-ui.md "EffectCard"; spec FR-012, FR-013, FR-016,
 * FR-017, FR-043, FR-045, FR-048, FR-064, FR-065): the header row always, and while the card is open its body: the
 * plot as wide as the card, an equaliser's band rows, the chips and the knobs. The body opens and closes over the
 * motion token's time and leaves composition when it has closed, so a collapsed card holds no plot and no knob; under
 * reduce motion it is there or gone at once. A card whose effect does not sound draws dimmed, its controls as live as
 * before.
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
) {
    val motion = TembraTheme.motion
    // Read in the layer block only: a switch dims the card without recomposing it.
    val dim = animateFloatAsState(
        targetValue = if (effect.sounds) 1f else DIMMED_ALPHA,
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
                visible = effect.open && effect.type != null,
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
                    held = held,
                    onHeld = onHeld,
                )
            }
        }
    }
}

/** What an open card shows under its header: the plot above the controls. */
@Composable
private fun EffectCardBody(
    effect: EffectUi,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    layout: RackLayout,
    owner: String,
    tempo: Tempo,
    signature: TimeSignature,
    held: () -> Boolean,
    onHeld: (Boolean) -> Unit,
) {
    val spacing = TembraTheme.spacing
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        EffectPlot(
            effect = effect,
            callbacks = callbacks,
            telemetry = telemetry,
            modifier = Modifier.fillMaxWidth().height(PlotHeight),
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
            modifier = Modifier.padding(horizontal = spacing.md),
        )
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
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TembraTheme.spacing.sm)) {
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

/** An open card's plot above its knobs (contracts/effects-ui.md "Layout rules": at least 120 dp, 160 dp where the height allows). */
private val PlotHeight = 160.dp

/** A card that does not sound, as feature 012 dims a strip that is not heard. */
private const val DIMMED_ALPHA = 0.4f
