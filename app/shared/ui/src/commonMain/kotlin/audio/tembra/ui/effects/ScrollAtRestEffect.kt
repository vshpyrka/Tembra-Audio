package audio.tembra.ui.effects

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop

/**
 * Tells [onRest] where the screen of a rack came to rest, in pixels, so that the rack's owner can keep it (feature 013,
 * spec FR-007). Every way the screen moves ends here (a drag, a fling, the wheel, the scrollbar, a key that brings a
 * control into view): the offset is told once it has stood still for a moment, never while it moves, and never before
 * it has moved, so the offset a screen starts at is not written back. Keyed by [scrollState]; [onRest] may change
 * without restarting it.
 */
@Composable
internal fun ScrollAtRestEffect(scrollState: ScrollState, onRest: (Int) -> Unit) {
    val tell by rememberUpdatedState(onRest)
    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.value }.drop(1).collectLatest { offset ->
            delay(REST_MILLIS)
            tell(offset)
        }
    }
}

/** How long the screen stands still before its offset is told. */
private const val REST_MILLIS = 150L
