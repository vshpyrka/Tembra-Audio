package audio.tembra.ui.devtools

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import audio.tembra.core.curve.ThinPoints
import audio.tembra.ui.curve.PlotTransform
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/**
 * The state of the gallery's thinning panel (feature 015, contracts/curve-toolkit-additions.md §2; research R17): a
 * stroke of samples in the plot's unit square, from left to right, and which of them the toolkit's `ThinPoints` keeps at
 * the slider's tolerance. The stroke is thinned again whenever it or the tolerance changes; nothing here knows of a
 * project, a session or the engine.
 *
 * It starts with a stroke of its own, a hand's sweep up, a level stretch and a quick drop, with the tremor of a finger
 * on it. A drag across the plot draws a new one: [begin] at the touch and [extend] at each move, a sample never further
 * left than the one before it, until [CAPACITY] samples are there.
 *
 * [count], [kept] and [tolerance] are snapshot state, read by the readout and the slider where they are composed. The
 * samples themselves are plain arrays: the plot asks [drawnCount] where it draws, which reads the count of the stroke's
 * changes, and then reads them through [x], [y] and [isKept].
 */
@Stable
internal class ThinningState {
    private val xs = FloatArray(CAPACITY)
    private val ys = FloatArray(CAPACITY)
    private val keep = BooleanArray(CAPACITY)
    private val thin = ThinPoints()

    /** Where the unit square lies in the plot, set by [place] when the plot is measured. */
    val transform = PlotTransform()

    /** How many samples the stroke has. */
    var count: Int by mutableIntStateOf(0)
        private set

    /** How many of them are kept at [tolerance]. */
    var kept: Int by mutableIntStateOf(0)
        private set

    /** How far a dropped sample may lie from the line between its kept neighbours, as a share of the plot's height. */
    var tolerance: Float by mutableFloatStateOf(DEFAULT_TOLERANCE)
        private set

    /** Counts the changes of what is drawn, so a draw lambda that read it looks again (as `FreeCurveState` does). */
    private val revision = mutableIntStateOf(0)

    init {
        for (index in 0 until SAMPLE_COUNT) {
            val x = index / (SAMPLE_COUNT - 1f)
            xs[index] = x
            ys[index] = sampleHeight(x)
        }
        count = SAMPLE_COUNT
        thinAgain()
    }

    /** The plot's size in pixels and the room around its unit square. */
    fun place(width: Float, height: Float, padding: Float) {
        transform.set(width, height, padding, padding, padding, padding)
        revision.intValue++
    }

    /** How many samples there are to draw; the read that has the plot drawn again when the stroke or what is kept of it changes. */
    fun drawnCount(): Int {
        revision.intValue
        return count
    }

    fun x(index: Int): Float = xs[index]

    fun y(index: Int): Float = ys[index]

    fun isKept(index: Int): Boolean = keep[index]

    /** A new tolerance, held to [ToleranceRange]. */
    fun thinWithin(value: Float) {
        tolerance = value.coerceIn(ToleranceRange.start, ToleranceRange.endInclusive)
        thinAgain()
    }

    /** A new stroke that starts at the plot's pixel ([pixelX], [pixelY]). */
    fun begin(pixelX: Float, pixelY: Float) {
        count = 0
        extend(pixelX, pixelY)
    }

    /** One more sample at the plot's pixel ([pixelX], [pixelY]): inside the unit square and no further left than the last. */
    fun extend(pixelX: Float, pixelY: Float) {
        val at = count
        if (at >= CAPACITY) return
        val x = transform.unitX(pixelX).coerceIn(0f, 1f)
        xs[at] = if (at == 0) x else max(xs[at - 1], x)
        ys[at] = transform.unitY(pixelY).coerceIn(0f, 1f)
        count = at + 1
        thinAgain()
    }

    private fun thinAgain() {
        kept = thin.within(xs, ys, count, tolerance, keep)
        revision.intValue++
    }

    companion object {
        /** The most samples a stroke holds: a slow drag across a tablet's plot. */
        const val CAPACITY = 1024

        /** The samples of the stroke the panel starts with. */
        const val SAMPLE_COUNT = 161

        /** The recorder's tolerance: 0.9 % of the travel (research R17). */
        const val DEFAULT_TOLERANCE = 0.009f

        val ToleranceRange: ClosedFloatingPointRange<Float> = 0f..0.1f

        /** How far the first stroke's tremor strays from its line: under half the default tolerance. */
        private const val TREMOR = 0.003f

        /** The first stroke at [x] from 0 to 1: up to the middle, level, and down in the last fifth. */
        private fun sampleHeight(x: Float): Float {
            val line = when {
                x < RISE_END -> {
                    val t = x / RISE_END
                    LOW + (HIGH - LOW) * t * t * (3f - 2f * t)
                }
                x < DROP_START -> HIGH
                else -> HIGH - (HIGH - REST) * (x - DROP_START) / (1f - DROP_START)
            }
            return line + TREMOR * sin(2.0 * PI * 23.0 * x).toFloat()
        }

        private const val LOW = 0.15f
        private const val HIGH = 0.85f
        private const val REST = 0.4f
        private const val RISE_END = 0.5f
        private const val DROP_START = 0.8f
    }
}
