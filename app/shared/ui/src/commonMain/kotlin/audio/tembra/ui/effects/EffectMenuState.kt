package audio.tembra.ui.effects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import audio.tembra.ui.designsystem.PointerMenuAnchor

/**
 * A card's menu as the card and its header share it (feature 013, spec FR-012, FR-064): whether it is open and where
 * it drops. The header's menu button opens it at the button ([open]); a secondary click anywhere on the card opens it
 * at the pointer ([openAt], feature 011's rule). View state of one card on screen: remembered by whoever shows the
 * header, never saved.
 */
@Stable
internal class EffectMenuState {
    var expanded by mutableStateOf(false)
        private set

    /** Where the open menu drops, from its button's bottom-left corner: zero from the button, the pointer's place after a secondary click. */
    var offset by mutableStateOf(DpOffset.Zero)
        private set

    /** Where the menu's button stands inside its card: the card marks itself with it and the header the button. */
    val anchor = PointerMenuAnchor()

    fun open() {
        offset = DpOffset.Zero
        expanded = true
    }

    /** Opens the menu at [pointer], a position inside the card as a secondary click reports it. */
    fun openAt(pointer: Offset, density: Density) {
        offset = anchor.offsetFor(pointer, density)
        expanded = true
    }

    fun close() {
        expanded = false
    }
}

@Composable
internal fun rememberEffectMenuState(): EffectMenuState = remember { EffectMenuState() }
