package audio.tembra.ui.effects

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import audio.tembra.ui.platform.wheelDelta

/*
 * What a plot itself does with pointers (feature 013, contracts/effects-ui.md "Gestures"; spec FR-020, FR-027, FR-046).
 * A one-finger drag on the plot is none of it: it is a handle's when it starts on one and the host's otherwise, so
 * nothing here consumes it and the rack scrolls under the empty part of a plot.
 */

/**
 * Follows a pointer that hovers over the plot (a mouse, a trackpad, a stylus above the glass) for the hover readout
 * (spec FR-046): its place while no button and no finger is down, nothing once it leaves or presses. It watches and
 * consumes nothing.
 */
internal fun Modifier.plotHover(state: PlotState): Modifier = pointerInput(state) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull()
            when {
                change == null || event.type == PointerEventType.Exit || event.changes.any { it.pressed } -> state.hoverAt(Offset.Unspecified)
                event.type == PointerEventType.Move || event.type == PointerEventType.Enter -> state.hoverAt(change.position)
            }
        }
    }
}

/**
 * The equaliser's two gestures for a band's width (spec FR-027), taken on the way down, before the plot's handles and
 * the host see them. The wheel over a node, [reach] pixels to each side of it, is the node's band's: the plot consumes
 * the notch, so it is not the handle's step and not the host's scroll; over a node whose band has neither a width nor a
 * slope, and anywhere else, the notch goes on. Two fingers on the plot are a pinch for the selected band while it has
 * a width or a slope: every move of theirs is consumed from the second finger's touch on, which ends a drag one of
 * them had begun. On any other plot both go on untouched.
 */
internal fun Modifier.plotWidthInput(state: PlotState, reach: Float): Modifier = pointerInput(state, reach) {
    awaitPointerEventScope {
        var pinching = false
        var startSpan = 0f
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val wheel = event.wheelDelta()
                if (wheel != null) {
                    val change = event.changes.firstOrNull() ?: continue
                    val delta = wheel.y
                    if (change.isConsumed || delta == 0f) continue
                    if (state.wheel(change.position, if (delta < 0f) 1 else -1, reach)) event.changes.forEach { it.consume() }
                    continue
                }
                if (event.changes.count { it.pressed } >= 2 && (pinching || state.canPinch())) {
                    val span = spanOf(event)
                    if (!pinching) {
                        pinching = true
                        startSpan = span
                        state.pinchStart()
                    } else if (startSpan > 0f) {
                        state.pinch(span / startSpan)
                    }
                    event.changes.forEach { it.consume() }
                } else if (pinching) {
                    pinching = false
                    state.pinchEnd()
                }
            }
        } finally {
            // The plot left under the fingers: the pinch ends as a release.
            if (pinching) state.pinchEnd()
        }
    }
}

/** How far apart the first two fingers of [event] that are down are. */
private fun spanOf(event: PointerEvent): Float {
    var first = Offset.Unspecified
    for (index in event.changes.indices) {
        val change = event.changes[index]
        if (!change.pressed) continue
        if (first.isSpecified) return (change.position - first).getDistance()
        first = change.position
    }
    return 0f
}
