package audio.tembra.ui.designsystem

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import audio.tembra.core.project.Pan
import audio.tembra.engine.perf.PerfSection
import audio.tembra.ui.session.LiveValue
import kotlin.math.roundToInt

/**
 * The strip's pan knob (feature 012, spec FR-007, FR-008, FR-027 to FR-030; research R3; contracts/mixer-ui.md
 * "PanKnob"): a 40 dp dial whose arc runs three quarters of a turn from hard left through the centre at the top to hard
 * right, the lit part from the centre to the pointer. A vertical drag turns it 1 % per [PanKnobDefaults.DpPerPercent]
 * (upward to the right), keeps following off the dial, and a release within 5 % of the centre settles there
 * ([Pan.snapToCentre]); every gesture ends with one [onSettled]. A double tap returns to the centre; the wheel moves 1 %
 * per notch, the arrows 1 %, Page 10 %, Home to the centre, each a settled gesture. Hover shows the tooltip and the
 * layer over the whole dial and tints the dial, keyboard focus
 * draws the ring. Semantics: [description] names it ("<track>, pan"), the readout ("L 35", "C", "R 20") is its state,
 * `progressBarRangeInfo` and `setProgress` work in percent.
 *
 * Since feature 013 (research R20) it is a caller of [Knob]: the pan's 201 values over the knob's 0…1 travel with the
 * centre as its origin, so the dial, the gestures, the keys, hover, focus and the tooltip are the knob's, and the
 * pointer turns to a jump (a double tap, Home, a page, an undo, the snap to the centre) instead of leaping there.
 */
@Composable
internal fun PanKnob(
    pan: Pan,
    onPan: (Pan) -> Unit,
    onSettled: () -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
    /**
     * The pan in percent, −100…100, while the project plays and the pan follows a curve or is being written (feature
     * 015, spec FR-040); null at every other time. The caller remembers it; the knob reads it in its draw phase.
     */
    live: LiveValue? = null,
    /**
     * Whether the pan follows its curve now (feature 015, spec FR-042): false while its curve is switched off, null
     * without a curve. The knob's own: when it turns from false to true the pointer glides to the curve's value.
     */
    followsCurve: Boolean? = null,
) {
    val current by rememberUpdatedState(pan)
    // The source on the knob's travel: made once for each source, read once a frame.
    val travelLive = remember(live) { live?.let { source -> LiveValue { frameNanos -> (source.read(frameNanos) + Pan.MAX) * TRAVEL_PER_PERCENT } } }
    val currentOnPan by rememberUpdatedState(onPan)
    val currentOnSettled by rememberUpdatedState(onSettled)
    // The value the gesture in hand reached, kept here: the composition's copy lags the last report by a frame.
    val reached = remember { mutableStateOf<Pan?>(null) }

    /** Reports [percent] clamped unless it is the value already shown; returns what the knob now stands at. */
    fun offer(percent: Int): Pan {
        val next = Pan.clamped(percent)
        if (next != current) currentOnPan(next)
        return next
    }

    Knob(
        travel = (pan.percent + Pan.MAX) * TRAVEL_PER_PERCENT,
        onTravel = { travel -> reached.value = offer((travel / TRAVEL_PER_PERCENT).roundToInt() - Pan.MAX) },
        // A drag or a double tap: a release near the centre settles there (spec FR-008).
        onSettled = {
            val at = reached.value ?: current
            reached.value = null
            val settledAt = at.snapToCentre()
            if (settledAt != at) currentOnPan(settledAt)
            currentOnSettled()
        },
        description = description,
        readout = pan.readout,
        // The knob's range semantics are its travel's; the pan's are in percent, and the outer modifier's value wins.
        modifier = modifier.semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(pan.percent.toFloat(), -Pan.MAX.toFloat()..Pan.MAX.toFloat(), 0)
            setProgress { next ->
                offer(next.roundToInt())
                currentOnSettled()
                true
            }
        },
        origin = KnobOrigin.Centre,
        step = STEP * TRAVEL_PER_PERCENT,
        page = PAGE * TRAVEL_PER_PERCENT,
        // A key or a wheel notch settles where it lands, without the snap.
        onStepped = {
            reached.value = null
            currentOnSettled()
        },
        interactionSource = interactionSource,
        testTag = testTag,
        section = PerfSection.TIMELINE_PAN_TURN,
        live = travelLive,
        followsCurve = followsCurve,
    )
}

/** One percent of pan on the knob's travel: hard left at 0, the centre at one half, hard right at 1. */
private const val TRAVEL_PER_PERCENT = 1f / (2 * Pan.MAX)
private const val STEP = 1
private const val PAGE = 10
