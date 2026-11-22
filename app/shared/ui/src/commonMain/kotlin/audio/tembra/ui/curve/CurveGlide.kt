package audio.tembra.ui.curve

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import audio.tembra.core.curve.CurveMorph
import audio.tembra.core.effects.plot.PlotFrame
import audio.tembra.ui.theme.TembraMotion
import kotlin.math.max

/**
 * The glide of one plot from the shape on screen to a new one (feature 013, contracts/curve-toolkit.md §B; spec FR-043,
 * FR-044, FR-048; research R4): the plot hands it the frame its settings make and draws the frame it gives back.
 *
 * [snapTo] shows a frame at once: direct manipulation (a handle or a knob held) and reduce motion. [glideTo] travels to
 * it over the motion token's standard time with its standard easing: the curves through a [CurveMorph] each, prepared
 * once per glide, and the points, bars, markers and the baseline along straight lines. It sets out from the frame then
 * on screen, so a jump during a glide never restarts from an older shape, and it jumps under reduce motion. A glide that
 * is cancelled stays where it had come, until the next call. Both keep their own copy of the frame they are given.
 *
 * [frame] is the frame to draw now. It reads snapshot state, the glide's progress among it, so it belongs in a draw or
 * placement lambda (`drawBehind`, `offset { }`), which a glide then invalidates each frame without recomposing anything;
 * it allocates nothing and blends once per frame however many readers ask. During a glide the frame has the curves and
 * the bars of both shapes (an arriving curve grows out of its starting point, an arriving bar from its base) and the
 * points, handles and grid of the target.
 *
 * One per plot, used from the main thread only. [motion] is the theme's and may be replaced at any time: it is read when
 * a glide starts.
 */
internal class CurveGlide(var motion: TembraMotion) {

    private val progress = Animatable(1f)

    /** How far the glide on screen has come, 0…1; 1 at rest. Written by the running glide's frames, read by [frame]. */
    private val shown = mutableFloatStateOf(1f)

    /** Counts the frames handed over, so a reader looks again also when [shown] stays where it is. */
    private val revision = mutableIntStateOf(0)

    private val from = PlotFrame()
    private val to = PlotFrame()

    /** The frame in between, written again for each new progress: its two curves are the glide's scratch curves. */
    private val between = PlotFrame()
    private val morphs = arrayOfNulls<CurveMorph>(PlotFrame.MAX_CURVES)

    /** The progress [between] was last written for; not a number when it has to be written anew. */
    private var blendedAt = Float.NaN

    /** The call whose glide may write [shown]: a later [glideTo] or [snapTo] takes it over. */
    private var owner = 0

    /** Shows [frame] at once and ends a glide that is running. */
    fun snapTo(frame: PlotFrame) {
        owner++
        to.set(frame)
        shown.floatValue = 1f
        revision.intValue++
    }

    /**
     * Travels from the frame on screen to [frame] over the standard time; returns when it has arrived. Under reduce
     * motion it is [snapTo]. The work that needs memory (the two curves' morphs) is done here, once.
     */
    suspend fun glideTo(frame: PlotFrame) {
        if (motion.reduceMotion) {
            snapTo(frame)
            return
        }
        val glide = ++owner
        // Without a suspension up to here: the picture changes hands between two frames.
        from.set(frame())
        to.set(frame)
        for (curve in morphs.indices) {
            morphs[curve] = if (curve < max(from.curveCount, to.curveCount)) CurveMorph.prepare(from.curves[curve].toCurve(), to.curves[curve].toCurve()) else null
        }
        blendedAt = Float.NaN
        shown.floatValue = 0f
        revision.intValue++
        progress.snapTo(0f)
        progress.animateTo(1f, tween(motion.standardDuration, easing = motion.standardEasing)) {
            if (owner == glide) shown.floatValue = value
        }
        if (owner == glide) shown.floatValue = 1f
    }

    /** The frame to draw now: the target at rest, the frame in between during a glide. Read it in the draw phase. */
    fun frame(): PlotFrame {
        revision.intValue
        val at = shown.floatValue
        if (at >= 1f) return to
        if (at != blendedAt) {
            blend(at)
            blendedAt = at
        }
        return between
    }

    /** Writes [between] for the progress [at]. */
    private fun blend(at: Float) {
        val frame = between
        for (curve in morphs.indices) {
            val morph = morphs[curve]
            if (morph != null) morph.at(at, frame.curves[curve]) else frame.curves[curve].reset()
        }
        frame.curveCount = max(from.curveCount, to.curveCount)
        mix(from.points, to.points, at, frame.points)
        frame.pointCount = to.pointCount
        frame.handleCount = to.handleCount
        // A bar that arrives or leaves keeps its place behind its frame's count with no height: it grows and shrinks there.
        mix(from.bars, to.bars, at, frame.bars)
        frame.barCount = max(from.barCount, to.barCount)
        mix(from.markers, to.markers, at, frame.markers)
        frame.markerCount = max(from.markerCount, to.markerCount)
        to.gridX.copyInto(frame.gridX)
        frame.gridXCount = to.gridXCount
        to.gridY.copyInto(frame.gridY)
        frame.gridYCount = to.gridYCount
        frame.baseline = from.baseline + (to.baseline - from.baseline) * at
    }

    private fun mix(from: FloatArray, to: FloatArray, at: Float, into: FloatArray) {
        for (index in into.indices) into[index] = from[index] + (to[index] - from[index]) * at
    }
}
