package audio.tembra.ui.curve

import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.plot.CompressorPlot
import audio.tembra.core.effects.plot.DelayPlot
import audio.tembra.core.effects.plot.DistortionPlot
import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.effects.plot.EqPlot
import audio.tembra.core.effects.plot.EqSpectrumShape
import audio.tembra.core.effects.plot.PlotFrame
import audio.tembra.core.effects.plot.ReverbPlot
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.effects.heightsAt
import java.lang.reflect.Method
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Filling an effect's plot allocates nothing (feature 013, spec FR-049, SC-004; data-model.md §1, `core.effects.plot`):
 * `fill` runs every frame while a knob or a handle is dragged, so 10 000 fills of each of the five plots, with settings
 * that differ from call to call, leave the thread's allocated bytes where they were. So do the two curve heights the
 * draw phase reads and a frame's copy.
 *
 * The measuring is `CurveAllocationTest`'s: the JVM host only, `com.sun.management.ThreadMXBean` reached by name,
 * [WARM_UP] calls first (a frame's curves and scratch grow to their size on the first fill), the least of [ROUNDS]
 * measurements. The settings are built before anything is measured. The test uses the plots from another module, as
 * the screen does, so it also holds their public surface to what it needs.
 */
class EffectPlotAllocationTest {

    private val threads: Any = checkNotNull(
        Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null),
    ) { "This JVM has no thread management bean" }
    private val allocatedBytesOfThisThread: Method =
        Class.forName("com.sun.management.ThreadMXBean").getMethod("getCurrentThreadAllocatedBytes")

    /** What two readings of the meter with nothing between them differ by: the meter's own boxed result. */
    private val meterCost: Long = run {
        repeat(WARM_UP) { allocatedBytes() }
        var least = Long.MAX_VALUE
        repeat(ROUNDS) {
            val before = allocatedBytes()
            least = minOf(least, allocatedBytes() - before)
        }
        least
    }

    private val distortions = Array(VARIANTS) {
        DistortionSettings(character = DistortionCharacter.entries[it % 3], drive = fraction(it * 7), mix = if (it % 11 == 0) 0f else fraction(it * 13))
    }

    private val equalisers = Array(VARIANTS) { variant ->
        var settings = EqSettings.Default
        for (band in 0 until EqSettings.BANDS) {
            settings = settings.withBand(band) {
                it.copy(
                    on = (variant + band) % 9 != 0,
                    type = EqBandType.entries[(variant + band * 5) % EqBandType.entries.size],
                    frequencyHz = 20f * 1000.0.pow(fraction(variant * 17 + band * 29).toDouble()).toFloat(),
                    gainDb = -18f + 36f * fraction(variant * 3 + band * 41),
                    width = 0.3f + 11.7f * fraction(variant * 19 + band),
                    slope = EqSlope.entries[(variant + band) % 2],
                )
            }
        }
        settings
    }

    private val compressors = Array(VARIANTS) {
        CompressorSettings(
            thresholdDb = -60f * fraction(it * 7),
            ratio = 1f + 19f * fraction(it * 13),
            kneeDb = if (it % 7 == 0) 0f else 24f * fraction(it * 3),
            makeupDb = if (it % 5 == 0) 0f else 24f * fraction(it * 31),
        )
    }

    private val reverbs = Array(VARIANTS) {
        ReverbSettings(decaySeconds = 0.2f + 9.8f * fraction(it * 7), preDelayMs = 200f * fraction(it * 13), damping = fraction(it * 3), mix = fraction(it * 31))
    }

    private val delays = Array(VARIANTS) {
        DelaySettings(
            sync = it % 2 == 0,
            note = NoteValue.entries[it % NoteValue.entries.size],
            timeMs = 1f + 1999f * fraction(it * 7),
            feedback = 0.95f * fraction(it * 13),
            pingPong = it % 3 == 0,
            mix = fraction(it * 31),
        )
    }

    private val signatures = TimeSignature.entries.toTypedArray()
    private val tempo = Tempo(96)
    private val frame = PlotFrame()
    private val copy = PlotFrame()
    private var sum = 0f
    private var kept: Any? = null

    private fun allocatedBytes(): Long = allocatedBytesOfThisThread.invoke(threads) as Long

    /** A fraction from 0 to 1 that differs from call to call. */
    private fun fraction(call: Int): Float = (call % 101) / 100f

    /** The bytes [CALLS] calls of [call] allocate on this thread, once it is warm, without the meter's own. */
    private inline fun allocatedBy(call: (Int) -> Unit): Long {
        for (index in 0 until WARM_UP) call(index)
        var least = Long.MAX_VALUE
        for (round in 0 until ROUNDS) {
            val before = allocatedBytes()
            for (index in 0 until CALLS) call(index)
            least = minOf(least, allocatedBytes() - before)
        }
        return least - meterCost
    }

    private inline fun assertAllocatesNothing(member: String, call: (Int) -> Unit) {
        val allocated = allocatedBy(call)
        assertTrue(allocated <= METER_SLACK, "$member allocated $allocated bytes in $CALLS calls")
    }

    @Test
    fun theMeterSeesACallThatAllocates() {
        val allocated = allocatedBy { kept = PlotFrame() }

        assertTrue(allocated >= CALLS * SMALLEST_OBJECT, "a frame per call came to $allocated bytes in $CALLS calls")
    }

    @Test
    fun fillingTheDistortionsPlotAllocatesNothing() {
        assertAllocatesNothing("DistortionPlot.fill") { DistortionPlot.fill(distortions[it % VARIANTS], frame) }
        assertAllocatesNothing("DistortionPlot.heightAt") { sum += DistortionPlot.heightAt(distortions[it % VARIANTS], fraction(it)) }
    }

    @Test
    fun fillingTheEqualisersPlotAllocatesNothing() {
        assertAllocatesNothing("EqPlot.fill") { EqPlot.fill(equalisers[it % VARIANTS], frame) }
    }

    @Test
    fun fillingTheCompressorsPlotAllocatesNothing() {
        assertAllocatesNothing("CompressorPlot.fill") { CompressorPlot.fill(compressors[it % VARIANTS], frame) }
        assertAllocatesNothing("CompressorPlot.heightAt") { sum += CompressorPlot.heightAt(compressors[it % VARIANTS], fraction(it)) }
    }

    @Test
    fun fillingTheReverbsPlotAllocatesNothing() {
        assertAllocatesNothing("ReverbPlot.fill") { ReverbPlot.fill(reverbs[it % VARIANTS], frame) }
    }

    @Test
    fun fillingTheDelaysPlotAllocatesNothing() {
        assertAllocatesNothing("DelayPlot.fill") { DelayPlot.fill(delays[it % VARIANTS], tempo, signatures[it % signatures.size], frame) }
    }

    @Test
    fun aFrameFilledWithOnePlotAfterAnotherAllocatesNothing() {
        assertAllocatesNothing("fill of the five plots in turn") {
            when (it % 5) {
                0 -> DistortionPlot.fill(distortions[it % VARIANTS], frame)
                1 -> EqPlot.fill(equalisers[it % VARIANTS], frame)
                2 -> CompressorPlot.fill(compressors[it % VARIANTS], frame)
                3 -> ReverbPlot.fill(reverbs[it % VARIANTS], frame)
                else -> DelayPlot.fill(delays[it % VARIANTS], tempo, signatures[it % signatures.size], frame)
            }
            sum += frame.pointX(0) + frame.pointY(0) + frame.curveCount + frame.barCount
        }
    }

    @Test
    fun copyingAndEmptyingAFrameAllocatesNothing() {
        EqPlot.fill(equalisers[1], frame)
        assertAllocatesNothing("PlotFrame.set and reset") {
            copy.set(frame)
            sum += copy.barTip(0) + copy.barBase(0) + copy.barX(0) + copy.baseline
            if (it % 2 == 0) copy.reset()
        }
    }

    /**
     * An equaliser's curve has more points for some settings than for others (a narrow band is sampled closer beside
     * its own frequency). A frame takes room for the most there can be on its first fill, and a frame that copies it
     * takes the same room with its first copy: neither grows again when a larger curve comes.
     */
    @Test
    fun anEqualisersCurveMayGrowWithoutItsFramesGrowing() {
        var narrowest = EqSettings.Default
        for (band in 0 until EqSettings.BANDS) {
            narrowest = narrowest.withBand(band) { it.copy(type = EqBandType.Notch, frequencyHz = 11_000f + 2000f * band, width = 12f) }
        }
        val small = PlotFrame().also { EqPlot.fill(EqSettings.Default, it) }
        val large = PlotFrame().also { EqPlot.fill(narrowest, it) }
        assertTrue(large.curves[0].segmentCount > small.curves[0].segmentCount + 40)
        // The code is warmed on frames of its own.
        val warm = PlotFrame()
        val warmCopy = PlotFrame()
        for (index in 0 until WARM_UP) {
            EqPlot.fill(if (index % 2 == 0) EqSettings.Default else narrowest, warm)
            warmCopy.set(warm)
        }

        val filled = PlotFrame()
        val copied = PlotFrame()
        EqPlot.fill(EqSettings.Default, filled)
        copied.set(small)
        val before = allocatedBytes()
        EqPlot.fill(narrowest, filled)
        copied.set(large)
        val allocated = allocatedBytes() - before - meterCost

        assertTrue(allocated <= METER_SLACK, "a larger curve after a smaller one allocated $allocated bytes")
        assertTrue(copied.curves[0].segmentCount == large.curves[0].segmentCount)
    }

    @Test
    fun fillingAndCopyingEqualisersOfEverySizeAllocatesNothing() {
        assertAllocatesNothing("EqPlot.fill and PlotFrame.set") {
            EqPlot.fill(equalisers[it % VARIANTS], frame)
            copy.set(frame)
            sum += copy.curveCount
        }
    }

    /**
     * A frame of the live spectrum behind an equaliser's curve (spec FR-073, FR-076) allocates nothing: the curve on
     * screen read at the ninety-six bands in one walk, the shape's levels advanced by a frame's time and its line
     * written through the toolkit. The levels and the equaliser differ from call to call.
     */
    @Test
    fun aFrameOfAnEqualisersSpectrumAllocatesNothing() {
        val shape = EqSpectrumShape(FloatArray(BANDS) { 20f * 1000.0.pow((it + 0.5) / BANDS).toFloat() }, floorDb = -120f)
        val entering = FloatArray(BANDS)
        val heights = FloatArray(BANDS)
        val line = MutableCurve()
        val frames = Array(VARIANTS) { variant -> PlotFrame().also { EqPlot.fill(equalisers[variant], it) } }

        assertAllocatesNothing("a frame of the spectrum") {
            for (band in 0 until BANDS) entering[band] = -125f + 120f * fraction(it * 3 + band * 7)
            frames[it % VARIANTS].curves[0].heightsAt(shape.positions, shape.bandCount, heights)
            shape.advance(entering, heights, it * 16_000_000L)
            shape.writeTo(line)
            sum += line.y(line.pointCount - 1) + shape.levelDb(it % BANDS)
        }
    }

    private companion object {
        /** The bands of an equaliser's spectrum. */
        const val BANDS = 96

        const val CALLS = 10_000
        const val WARM_UP = 20_000
        const val ROUNDS = 5

        /** How many different settings each plot is filled with. */
        const val VARIANTS = 64

        /** The least an object takes on the JVM, in bytes: what one allocation per call would add to every call. */
        const val SMALLEST_OBJECT = 16L

        /**
         * The bytes a measurement may differ by on account of the meter itself, whose boxed result the compiler may
         * or may not keep. One small object in ten thousand calls; an allocation per call comes to 160 000.
         */
        const val METER_SLACK = 64L
    }
}
