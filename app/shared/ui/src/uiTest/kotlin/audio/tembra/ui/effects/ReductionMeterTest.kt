package audio.tembra.ui.effects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.ui.designsystem.LevelMeterDefaults
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.theme.DawColors
import audio.tembra.ui.theme.LocalDawColors
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraSpacing
import audio.tembra.ui.theme.TembraTheme
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The compressor's gain-reduction meter (feature 013, contracts/effects-ui.md "ReductionMeter"; T097; spec FR-030,
 * FR-048, FR-066): a bar from 0 dB at its top to −24 dB at its foot that follows the engine's readings frame by frame,
 * with six marks and the reduction as a number; it rests at 0 without sound and without a slot, reads the engine once
 * per frame, and says its value from a mirror that changes ten times a second. Semantics before pixels; the pixels are
 * read against opaque stand-ins for the meter's tokens, under a frozen clock.
 *
 * A step of the test's clock runs the frame's callbacks and invalidates the bar's drawing; the drawing itself is the
 * display's to ask for. On the simulator it follows inside the step; on an Android device it follows on the display's
 * next frame, and a long step of the clock is many frames run with none of them drawn. The bar's smoothing counts the
 * time between its drawings, as on a screen that draws every frame, so the tests that look at the bar draw it as a
 * screen would ([settle]); what the meter says is asked without drawing anything.
 */
@OptIn(ExperimentalTestApi::class)
class ReductionMeterTest {

    // Written by the test and read where the meter reads the engine, on the main thread.
    @Volatile
    private var reductionDb = 0f

    @Volatile
    private var sounds = true
    private val slot = mutableIntStateOf(SLOT)
    private val telemetry = ScriptedEffectTelemetry { _, into ->
        if (sounds) {
            into.reductionDb[SLOT] = reductionDb
            into.inputDb[SLOT] = -12f
            into.activeMask = 1 shl SLOT
        }
    }

    private fun ComposeUiTest.setMeter(reduceMotion: Boolean = false) {
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(outline = MARK)) {
                    CompositionLocalProvider(
                        LocalDawColors provides MeterColors,
                        LocalTembraMotion provides TembraTheme.motion.copy(reduceMotion = reduceMotion),
                    ) {
                        Box(Modifier.height(HEIGHT).background(Color.Black)) {
                            ReductionMeter(
                                slot = slot.intValue,
                                telemetry = telemetry,
                                tick = rememberFrameTick(active = slot.intValue >= 0),
                                modifier = Modifier.fillMaxHeight(),
                                testTag = METER,
                            )
                        }
                    }
                }
            }
        }
        mainClock.advanceTimeByFrame()
    }

    private fun ComposeUiTest.px(value: Dp): Int = with(density) { value.toPx() }.roundToInt()

    private fun ComposeUiTest.picture(): PixelMap = onNodeWithTag(METER).captureToImage().toPixelMap()

    /** The bar's middle column, its top and its height in pixels: as tall as a plot's unit square, 0 dB at the top. */
    private fun ComposeUiTest.barColumn(image: PixelMap): Int = image.width - px(SPACING.sm) - max(1, px(LevelMeterDefaults.BarWidth)) / 2 - 1

    private fun ComposeUiTest.barTop(): Int = px(SPACING.md)

    private fun ComposeUiTest.barHeight(image: PixelMap): Int = image.height - px(SPACING.md) - px(SPACING.lg)

    /** How many rows of the bar's middle column are drawn in [color]. */
    private fun ComposeUiTest.rowsOf(color: Color, image: PixelMap = picture()): Int {
        val column = barColumn(image)
        return (0 until image.height).count { close(image[column, it], color) }
    }

    private fun close(a: Color, b: Color): Boolean = abs(a.red - b.red) < 0.1f && abs(a.green - b.green) < 0.1f && abs(a.blue - b.blue) < 0.1f

    private fun ComposeUiTest.assertRows(expected: Float, actual: Int, what: String) {
        assertTrue(abs(actual - expected) <= px(3.dp) + 1, "$what: $actual rows, expected about $expected")
    }

    /**
     * Lets the bar settle on a new reading: it is drawn again and again, a tenth of a second apart, until its 30 ms
     * smoothing has run out. Taking the picture is what draws it on a device, where a step of the clock draws nothing.
     */
    private fun ComposeUiTest.settle() {
        repeat(SETTLE_DRAWS) {
            mainClock.advanceTimeBy(DRAW_EVERY_MILLIS)
            picture()
        }
    }

    @Test
    fun isAsWideAsItsColumnInAPlot() = runComposeUiTest {
        setMeter()
        onNodeWithTag(METER).assertWidthIsEqualTo(PlotDefaults.MeterWidth)
    }

    /** Spec FR-030: a bar from 0 to −24 dB that follows the reduction, filled from the top. */
    @Test
    fun theBarFollowsTheReadingsFromZeroToMinusTwentyFourDecibels() = runComposeUiTest {
        setMeter()
        settle()
        assertEquals(0, rowsOf(BODY), "a bar without reduction")
        reductionDb = -6f
        settle()
        var image = picture()
        val whole = barHeight(image).toFloat()
        assertRows(whole / 4f, rowsOf(BODY, image), "the bar at −6 dB")
        assertTrue(close(image[barColumn(image), barTop() + px(2.dp)], BODY), "the bar does not fill from its top")
        assertEquals(0, rowsOf(WARNING, image))
        reductionDb = -12f
        settle()
        assertRows(whole / 2f, rowsOf(BODY), "the bar at −12 dB")
        reductionDb = -24f
        settle()
        image = picture()
        assertRows(whole, rowsOf(BODY, image) + rowsOf(WARNING, image), "the bar at −24 dB")
        assertRows(whole / 2f, rowsOf(WARNING, image), "the part beyond −12 dB")
        // Deeper than the scale goes the bar stays full.
        reductionDb = -40f
        settle()
        image = picture()
        assertRows(whole, rowsOf(BODY, image) + rowsOf(WARNING, image), "the bar below its scale")
        reductionDb = -3f
        settle()
        image = picture()
        assertRows(whole / 8f, rowsOf(BODY, image), "the bar back at −3 dB")
        assertEquals(0, rowsOf(WARNING, image))
    }

    /** Spec FR-030: when no sound passes, or the effect does not sound, the meter rests at 0. */
    @Test
    fun restsAtZeroWithoutSoundAndWithoutASlot() = runComposeUiTest {
        reductionDb = -12f
        setMeter()
        settle()
        assertTrue(rowsOf(BODY) > 0, "the bar of a sounding compressor")
        sounds = false
        settle()
        assertEquals(0, rowsOf(BODY), "the bar of an effect that does not sound in the engine")
        sounds = true
        settle()
        assertTrue(rowsOf(BODY) > 0)
        // No slot: the card's effect does not sound, or a ninth watcher. Nothing is read at all.
        runOnUiThread { slot.intValue = -1 }
        mainClock.advanceTimeByFrame()
        val reads = telemetry.reads
        settle()
        assertEquals(0, rowsOf(BODY), "the bar of a meter without a slot")
        assertEquals(reads, telemetry.reads, "a meter without a slot read the engine")
    }

    /** Spec FR-030, FR-048: the meter is information; under reduce motion it shows the reading of the frame, unsmoothed. */
    @Test
    fun underReduceMotionTheBarShowsTheReadingOfTheFrame() = runComposeUiTest {
        setMeter(reduceMotion = true)
        repeat(3) { mainClock.advanceTimeByFrame() }
        reductionDb = -12f
        repeat(2) { mainClock.advanceTimeByFrame() }
        val image = picture()
        assertRows(barHeight(image) / 2f, rowsOf(BODY, image), "the bar two frames after the reading")
    }

    @Test
    fun withoutReduceMotionTheBarIsSmoothedOverAFewFrames() = runComposeUiTest {
        setMeter()
        repeat(3) { mainClock.advanceTimeByFrame() }
        // Drawn at rest for the frame on the clock: the next drawing is one frame later.
        picture()
        reductionDb = -12f
        mainClock.advanceTimeByFrame()
        val image = picture()
        val rows = rowsOf(BODY, image)
        assertTrue(rows > 0 && rows < barHeight(image) * 0.4f, "the bar a frame after the reading: $rows rows")
    }

    /**
     * Research R15: the bar's drawing reads the engine once a frame. The mirror's step, ten times a second, asks for a
     * frame time the drawing asks for too, which a session answers from the one read it made: no frame time is asked
     * for more often than by those two.
     */
    @Test
    fun readsTheEngineOncePerFrame() = runComposeUiTest {
        setMeter()
        repeat(3) { mainClock.advanceTimeByFrame() }
        picture()
        val reads = telemetry.reads
        val frames = telemetry.frames
        for (frame in 1..FRAMES) {
            mainClock.advanceTimeByFrame()
            // The frame's reading is asked for when the display draws it.
            waitUntil(timeoutMillis = DRAW_TIMEOUT_MILLIS) { telemetry.frames >= frames + frame }
        }
        assertEquals(FRAMES, telemetry.frames - frames, "a frame went by unread, or was read as two")
        val beyond = telemetry.reads - reads - FRAMES
        assertTrue(beyond in 0..MIRROR_STEPS, "the meter asked for a frame's readings more than once: $beyond times beyond one a frame, of which the mirror's are at most $MIRROR_STEPS")
    }

    /**
     * Spec FR-066: the meter gives its value on request, from a mirror of the readings. What it says does not wait for
     * the bar to be drawn: the clock alone moves here, and nothing takes the meter's picture.
     */
    @Test
    fun saysItsReductionFromTheMirrorWhetherOrNotTheBarIsDrawn() = runComposeUiTest {
        setMeter()
        mainClock.advanceTimeBy(MIRROR_SETTLE_MILLIS)
        onNodeWithTag(METER)
            .assertContentDescriptionEquals("Gain reduction")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "0 dB"))
        reductionDb = -4.5f
        mainClock.advanceTimeBy(MIRROR_SETTLE_MILLIS)
        onNodeWithTag(METER).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "−4.5 dB"))
        reductionDb = -12.26f
        mainClock.advanceTimeBy(MIRROR_SETTLE_MILLIS)
        onNodeWithTag(METER).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "−12.3 dB"))
        sounds = false
        mainClock.advanceTimeBy(MIRROR_SETTLE_MILLIS)
        onNodeWithTag(METER).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "0 dB"))
    }

    /** Spec FR-030: marks at 0, −3, −6, −12, −18 and −24 dB, and the current reduction as a number under the bar. */
    @Test
    fun drawsItsSixMarksAndTheReductionAsANumber() = runComposeUiTest {
        setMeter()
        settle()
        var image = picture()
        val left = image.width - px(SPACING.sm) - max(1, px(LevelMeterDefaults.BarWidth))
        val beside = left - max(1, px(PlotDefaults.MeterTick) / 2) - 1
        fun rowOf(db: Float): Int = barTop() + (barHeight(image) * (-db / 24f)).toInt()
        fun isMarked(db: Float): Boolean = (-1..1).any { image[beside, (rowOf(db) + it).coerceIn(0, image.height - 1)].let { pixel -> pixel.red > 0.5f && pixel.green < 0.3f } }
        for (db in listOf(0f, -3f, -6f, -12f, -18f, -24f)) assertTrue(isMarked(db), "no mark at $db dB")
        for (db in listOf(-9f, -15f, -21f)) assertTrue(!isMarked(db), "a mark at $db dB")
        // The number, in the band under the bar: it is there at rest and grows to the left with a longer figure.
        fun leftmostInk(): Int {
            val top = barTop() + barHeight(image) + px(SPACING.xs) / 2
            for (x in 0 until image.width) {
                for (y in top until image.height) {
                    val pixel = image[x, y]
                    if (pixel.red > 0.4f && pixel.green > 0.4f && pixel.blue > 0.4f) return x
                }
            }
            return Int.MAX_VALUE
        }
        val atRest = leftmostInk()
        assertTrue(atRest < image.width, "no number under the bar at rest")
        reductionDb = -12.5f
        settle()
        image = picture()
        assertTrue(leftmostInk() < atRest - px(4.dp), "the number did not follow the reduction: its left edge ${leftmostInk()} against $atRest at rest")
    }

    private companion object {
        const val METER = "test.reduction"
        const val SLOT = 2

        /** The bar drawn six times a tenth of a second apart: its 30 ms smoothing has run out twenty times over. */
        const val SETTLE_DRAWS = 6
        const val DRAW_EVERY_MILLIS = 100L

        /** Three steps of the 10 Hz mirror and a frame more. */
        const val MIRROR_SETTLE_MILLIS = 320L

        /** The frames [readsTheEngineOncePerFrame] counts, a fifth of a second, and the most steps the mirror takes in them. */
        const val FRAMES = 12
        const val MIRROR_STEPS = 3

        /** How long a drawing may take to follow what invalidated it: many frames of any display. */
        const val DRAW_TIMEOUT_MILLIS = 2_000L
        val HEIGHT = 160.dp
        val SPACING = TembraSpacing()
        val BODY = Color(0xFF00FF00)
        val WARNING = Color(0xFFFFFF00)
        val MARK = Color(0xFFFF0000)
        val MeterColors = DawColors.Default.copy(meterBody = BODY, meterWarning = WARNING)
    }
}
