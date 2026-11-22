package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.theme.TembraTheme

/**
 * A rack as the user meets it (feature 013, contracts/effects-ui.md "EffectRackSection"; spec FR-002, FR-003, FR-008,
 * FR-011, FR-016): the header, one card per effect in the rack's order, and "Add effect" with its picker. An empty
 * rack shows the one sentence that invites the first effect. The plain content composable of both hosts (the track
 * settings in their two forms and the master's screen) and of every test: state in, [callbacks] out.
 *
 * The section takes the width it is given and the height its content needs, and never scrolls by itself: its host
 * scrolls it. [showHistory] puts Undo and Redo in the header, for the hosts where Timeline's toolbar is not on show.
 *
 * A card that enters after the user chose an effect in this section's picker is brought into its host's view (spec
 * FR-011), through the card's own `BringIntoViewRequester`: the state says nothing about it. A rack that arrives after
 * the section, and a card that returns by Undo, scroll nothing.
 */
@Composable
internal fun EffectRackSection(
    rack: RackUi,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    layout: RackLayout,
    modifier: Modifier = Modifier,
    showHistory: Boolean = false,
) {
    val spacing = TembraTheme.spacing
    var pickerOpen by remember { mutableStateOf(false) }
    // Set by the picker, cleared by the card it brings: plain, another rack starts without it.
    val picked = remember(rack.target) { booleanArrayOf(false) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        RackHeader(
            title = rack.title,
            on = rack.on,
            onOn = callbacks.onRackOn,
            canUndo = rack.canUndo,
            canRedo = rack.canRedo,
            onUndo = callbacks.onUndo,
            onRedo = callbacks.onRedo,
            showHistory = showHistory,
        )
        if (rack.effects.isEmpty()) {
            Text(
                text = when (rack.target) {
                    is RackTarget.Track -> EffectsCopy.emptyTrackRack
                    RackTarget.Master -> EffectsCopy.emptyMasterRack
                },
                style = TembraTheme.typography.bodyMedium,
                color = TembraTheme.colors.onSurfaceVariant,
            )
        }
        for (effect in rack.effects) {
            // By the effect, not by its place: a card that moves stays the card it was.
            key(effect.id) {
                RackCard(
                    effect = effect,
                    callbacks = callbacks,
                    telemetry = telemetry,
                    layout = layout,
                    owner = rack.owner,
                    tempo = rack.tempo,
                    signature = rack.signature,
                    picked = picked,
                )
            }
        }
        EffectPicker(
            expanded = pickerOpen,
            onDismiss = { pickerOpen = false },
            onPick = { type ->
                picked[0] = true
                callbacks.onAdd(type)
            },
        ) {
            AddEffectButton(enabled = rack.canAdd, onAdd = { pickerOpen = true })
        }
    }
}

/** One card in its place; the one the picker has just added asks its host to bring it into view. */
@Composable
private fun RackCard(
    effect: EffectUi,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    layout: RackLayout,
    owner: String,
    tempo: Tempo,
    signature: TimeSignature,
    picked: BooleanArray,
    modifier: Modifier = Modifier,
) {
    val requester = remember { BringIntoViewRequester() }
    // True for the card that enters while the picker's choice waits for it; the cards already here never ask.
    val added = remember { picked[0] }
    if (added) {
        LaunchedEffect(requester) {
            picked[0] = false
            // A frame, so the card is measured where it stands before its host is asked to scroll to it.
            withFrameNanos { }
            requester.bringIntoView()
        }
    }
    EffectCard(
        effect = effect,
        index = effect.index,
        callbacks = callbacks,
        telemetry = telemetry,
        layout = layout,
        tempo = tempo,
        signature = signature,
        modifier = modifier.fillMaxWidth().bringIntoViewRequester(requester),
        owner = owner,
    )
}
