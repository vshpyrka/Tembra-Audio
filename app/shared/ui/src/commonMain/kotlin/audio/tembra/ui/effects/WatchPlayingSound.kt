package audio.tembra.ui.effects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import audio.tembra.core.effects.EffectId

/**
 * Holds one of the engine's eight reading slots for every card of [rack] that shows the sound playing through its
 * effect ([EffectUi.showsPlayingSound]: an open compressor, equaliser or distortion that sounds), from the moment it
 * does to the moment its card collapses, its effect is switched off or leaves the rack, or the host leaves composition
 * (feature 013, research R15; contracts/effects-session.md "Readings"; spec FR-030, FR-073 to FR-076). For the wiring
 * composable of a rack's host, whose ViewModel's are [watch] and [unwatch]: the section and its cards stay plain and
 * learn their slot from `EffectUi.watchSlot`. A card that is collapsed or does not sound draws no reading, so it holds
 * no slot and costs the engine nothing, which leaves the eight to the cards that draw. Pass [watch] and [unwatch] as
 * remembered references: the pairs are keyed by them and by the effect.
 */
@Composable
internal fun WatchPlayingSound(rack: RackUi?, watch: (EffectId) -> Unit, unwatch: (EffectId) -> Unit) {
    val effects = rack?.effects ?: return
    for (effect in effects) {
        // By the effect, and the key is the loop's whole body: a card that moves in the rack keeps its slot.
        key(effect.id) {
            if (effect.showsPlayingSound) {
                DisposableEffect(effect.id, watch, unwatch) {
                    watch(effect.id)
                    onDispose { unwatch(effect.id) }
                }
            }
        }
    }
}
