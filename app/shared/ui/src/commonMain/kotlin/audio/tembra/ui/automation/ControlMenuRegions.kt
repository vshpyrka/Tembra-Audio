package audio.tembra.ui.automation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * The controls inside one strip or one card that have a menu of their own (feature 015, spec FR-008; research R25;
 * contracts/automation-ui.md §10). A strip's and a card's own menu takes every secondary press in the initial pass,
 * before anything inside sees it, so that the press never runs a primary action (feature 011), and it keeps doing so:
 * each `ControlMenu` inside registers where its control lies and how its menu opens, and the strip's handler asks
 * [openAt] first. On a control, the control's menu opens; anywhere else the strip's or the card's.
 *
 * The owner provides one through [LocalControlMenuRegions], marks the node that takes its secondary presses with
 * [controlMenuRegions] and gives it to `Modifier.onSecondaryClick`. Layout coordinates only: nothing here is
 * composition state, and nothing is read in composition.
 */
@Stable
internal class ControlMenuRegions {
    /** The node whose secondary presses are asked about: the places given to [openAt] are its own. */
    private var owner: LayoutCoordinates? = null
    private val regions = ArrayList<Region>()

    /** One control: where it lies, and its menu's opener, which takes the pointer's place inside the control. */
    internal class Region(val open: (Offset) -> Unit) {
        var coordinates: LayoutCoordinates? = null
    }

    internal fun placed(coordinates: LayoutCoordinates) {
        owner = coordinates
    }

    internal fun add(region: Region) {
        regions += region
    }

    internal fun remove(region: Region) {
        regions -= region
    }

    /**
     * Opens the menu of the control under [position], a place in the owner's own coordinates (as `onSecondaryClick`
     * reports it), and says true; false where no control with a menu lies, and nothing opens.
     */
    fun openAt(position: Offset): Boolean {
        val from = owner?.takeIf { it.isAttached } ?: return false
        for (index in regions.indices.reversed()) {
            val region = regions[index]
            val control = region.coordinates?.takeIf { it.isAttached } ?: continue
            val inside = control.localPositionOf(from, position)
            if (inside.x >= 0f && inside.y >= 0f && inside.x < control.size.width && inside.y < control.size.height) {
                region.open(inside)
                return true
            }
        }
        return false
    }
}

/** The regions of the strip or the card this part of the tree is inside; null outside one, where a control takes its own secondary click. */
internal val LocalControlMenuRegions = staticCompositionLocalOf<ControlMenuRegions?> { null }

@Composable
internal fun rememberControlMenuRegions(): ControlMenuRegions = remember { ControlMenuRegions() }

/** Marks the node that takes the secondary presses of a strip or a card: [regions] measures its controls from it. */
internal fun Modifier.controlMenuRegions(regions: ControlMenuRegions): Modifier = onGloballyPositioned { regions.placed(it) }
