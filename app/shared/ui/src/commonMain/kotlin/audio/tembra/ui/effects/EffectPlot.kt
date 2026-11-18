package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.session.EffectTelemetry

/**
 * The plot of one effect's card (feature 013, contracts/effects-ui.md "Components"): what the effect does to the sound
 * as a curve, with its handles. The signature is the contract between the card and the plot; the drawing, the glide,
 * the handles and the live readings arrive with T087, T102 and T103.
 *
 * [owner] is whose rack the effect is in, in words (the track's name or "Master"), and [tempo] and [signature] are the
 * project's: the delay's plot draws its beat lines from them, and every handle's description starts with the owner.
 * [held] answers whether a knob of the same card is held right now; the card knows its knobs and the plot adds its own
 * handles. While either holds, a change of the settings is shown at once (FR-043); otherwise it glides (FR-044). It is
 * read in effects and in the draw phase, never in the composable body.
 */
@Composable
internal fun EffectPlot(
    effect: EffectUi,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    modifier: Modifier = Modifier,
    owner: String = "",
    tempo: Tempo = Tempo.Default,
    signature: TimeSignature = TimeSignature.Default,
    held: () -> Boolean = { false },
) {
    Box(modifier)
}
