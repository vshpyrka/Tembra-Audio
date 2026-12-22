package audio.tembra.ui.session

/**
 * The value of a setting that follows a curve, at the audible place (feature 015, research R19; data-model.md §4.3):
 * a control reads it in its draw phase, once a frame, with the frame's time, and draws its handle and its readout
 * from it while the project plays. From [AutomationTelemetry.valueOf]; a setting that follows no curve has none.
 * Reading allocates nothing.
 */
fun interface LiveValue {
    /** The setting's value, in its control's unit, as of [frameNanos]. */
    fun read(frameNanos: Long): Float
}
