package audio.tembra.ui.effects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectType

/**
 * Holds one of the engine's eight reading slots for every open compressor card of [rack], from the moment the card
 * opens to the moment it collapses, leaves the rack or the host leaves composition (feature 013, research R15;
 * contracts/effects-session.md "Readings"). For the wiring composable of a rack's host, whose ViewModel's are [watch]
 * and [unwatch]: the section and its cards stay plain and learn their slot from `EffectUi.watchSlot`. A collapsed card
 * composes no meter and no curve marker, so it holds no slot, which leaves the eight to the cards that draw readings.
 * Pass [watch] and [unwatch] as remembered references: the pairs are keyed by them and by the effect.
 */
@Composable
internal fun WatchOpenCompressors(rack: RackUi?, watch: (EffectId) -> Unit, unwatch: (EffectId) -> Unit) {
    val effects = rack?.effects ?: return
    for (effect in effects) {
        // By the effect, and the key is the loop's whole body: a card that moves in the rack keeps its slot.
        key(effect.id) {
            if (effect.type == EffectType.Compressor && effect.open) {
                DisposableEffect(effect.id, watch, unwatch) {
                    watch(effect.id)
                    onDispose { unwatch(effect.id) }
                }
            }
        }
    }
}
