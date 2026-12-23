package audio.tembra.ui.session

import androidx.compose.runtime.Stable

/**
 * The value of a setting that follows a curve, at the audible place (feature 015, research R19; data-model.md §4.3):
 * a control reads it in its draw phase, once a frame, with the frame's time, and draws its handle and its readout
 * from it while the project plays. From [AutomationTelemetry.valueOf]; a setting that follows no curve has none.
 * Reading allocates nothing.
 *
 * `compose-performance`: stable. A source is passed down to the controls as a parameter and compared by identity; what
 * it says changes from frame to frame, and that is read in the draw (or layout) phase only, never in composition.
 */
@Stable
fun interface LiveValue {
    /** The setting's value, in its control's unit, as of [frameNanos]. */
    fun read(frameNanos: Long): Float
}
