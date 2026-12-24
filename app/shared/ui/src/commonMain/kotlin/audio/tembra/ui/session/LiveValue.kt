package audio.tembra.ui.session

import androidx.compose.runtime.Stable
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace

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

/**
 * A source that a composition writes to, such as a glide laid over a setting's own source (`ValueGlide`): [written]
 * counts the compositions that have, in snapshot state. A reader that keeps one frame's answer, as a slider's handle
 * does in its layer, reads the count with every ask and asks the source again when it has moved: a layer is asked when
 * the frame's time is written and again while the composition is applied, both before that composition's effects have
 * written to the source, and what it was told then says nothing of the frame to be drawn. The count's write is what
 * has the layer asked once more.
 */
internal interface ComposedLiveValue : LiveValue {
    val written: Int
}

/**
 * One frame of a control that draws from its source (feature 015, contracts/perf-instrumentation.md; spec FR-040):
 * [draw], which reads the source and draws the handle from it, runs inside the section `automation.laneFrame` while the
 * control is [following]. A control without a source draws as it did, in no section; the frames of its glide to a
 * curve whose automation went on (`ValueGlide`) are frames of a control that follows its curve, and say so. Inline, so
 * nothing is allocated for a frame.
 */
internal inline fun liveFrame(following: Boolean, draw: () -> Unit) {
    if (following) PerfTrace.section(PerfSection.AUTOMATION_LANE_FRAME, draw) else draw()
}
