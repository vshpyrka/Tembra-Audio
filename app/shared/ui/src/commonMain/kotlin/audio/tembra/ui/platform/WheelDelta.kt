package audio.tembra.ui.platform

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent

/**
 * How far a wheel turned in this event (feature 011, spec FR-014), or null for an event that is not a wheel's: a notch
 * away from the user is negative on the vertical axis. Android sends a wheel as a `Scroll` event and a trackpad's
 * two-finger swipe as `Pan` events, which are no wheel. On iOS Compose sends both as `Pan` events since 1.13, so there a
 * swipe turns the wheel too, as it did before.
 */
internal expect fun PointerEvent.wheelDelta(): Offset?

/** The wheel movement of a `Scroll` event. */
internal fun PointerEvent.summedScrollDelta(): Offset = changes.fold(Offset.Zero) { sum, change -> sum + change.scrollDelta }
