package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature

/**
 * The small picture of an effect's curve in a collapsed card's row (feature 013, contracts/effects-ui.md "Components";
 * spec FR-017): the effect's curve at 72 × 24 dp through the same plot builder and the curve toolkit, with no handles
 * and no grid. The signature is the contract between the card's header and the picture; the drawing arrives with T087.
 */
@Composable
internal fun EffectMiniature(
    effect: EffectUi,
    modifier: Modifier = Modifier,
    tempo: Tempo = Tempo.Default,
    signature: TimeSignature = TimeSignature.Default,
) {
    Box(modifier)
}
