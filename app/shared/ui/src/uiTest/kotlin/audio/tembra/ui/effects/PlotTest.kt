package audio.tembra.ui.effects

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.plot.PlotFrame
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.session.SpectrumTelemetry
import audio.tembra.ui.theme.DawColors
import audio.tembra.ui.theme.LocalDawColors
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraSpacing
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What the five plot tests share (feature 013, T096; contracts/effects-ui.md "Tests"): one effect's plot as its card
 * shows it, 328 dp wide inside a column that scrolls, driven with controlled state. The rack's callbacks are recorded
 * and, while [echo] holds, answered as the rack answers them: an adjustment and a choice come back as the effect's new
 * settings. The motion token's easing is linear here.
 *
 * The plot's pixels are read from its own capture, at places given in the plot's unit square (`x` from the left, `y`
 * from the bottom), which lies inside the box as `PlotDefaults` says. They are read against opaque stand-ins for the
 * plot's tokens, as the level meter's tests read theirs: the curve's `lavenderPrimary` is pure green, the reference
 * lines' `outline` pure red, the grid's two tints a faint blue, the live readings' `meter_body` pure blue and the ground
 * black, so that a pixel tells which stroke covers how much of it whatever the density.
 */
@OptIn(ExperimentalTestApi::class)
abstract class PlotTest(initial: EffectSettings, effectName: String) {

    protected val effect = mutableStateOf(
        EffectUi(
            id = EffectId("effect-1"), index = INDEX, type = initial.type, name = effectName, caption = EffectsCopy.presetDefault,
            on = true, sounds = true, open = true, settings = initial, isFirst = true, isLast = true,
        ),
    )
    protected val adjusted = mutableListOf<EffectSettings>()
    protected val chosen = mutableListOf<EffectSettings>()

    /** The settings each return of a handle to its defaults named as moved, in order. */
    protected val homed = mutableListOf<Set<SettingKey>>()

    /** What each step of a handle's gesture named as moved by the hand; the step itself is among [adjusted]. */
    protected val handled = mutableListOf<Set<SettingKey>>()
    protected val selected = mutableListOf<Int>()
    protected val heldCalls = mutableListOf<Boolean>()
    protected var settled = 0
    protected var stepSettled = 0

    /** The column a plot keeps at its right for a meter, beside its unit square: the compressor's. */
    protected open val meterColumn: Dp = 0.dp

    /** Whether a knob of the plot's card is held: what the card answers the plot. */
    protected var cardHeld = false

    /** Off: the rack takes the plot's reports and does not answer them. */
    protected var echo = true
    protected val scroll = ScrollState(0)
    protected var slopPx = 0f

    /** How large the fonts are, as a share of the default: 2 is the largest font size the tests take. A test may change it under the plot. */
    protected val fontScale = mutableFloatStateOf(1f)

    protected val callbacks = RackCallbacks.None.copy(
        onAdjust = { _, next ->
            adjusted += next
            if (echo) show(next)
        },
        // A step of a handle's gesture is the adjustment it is, with the settings it named.
        onHandle = { _, next, moved ->
            adjusted += next
            handled += moved
            if (echo) show(next)
        },
        onChoose = { _, next ->
            chosen += next
            if (echo) show(next)
        },
        // A handle's return to its defaults is the choice it is, with the settings it named.
        onHome = { _, next, moved ->
            chosen += next
            homed += moved
            if (echo) show(next)
        },
        onSettled = { settled++ },
        onStepSettled = { stepSettled++ },
        onSelectBand = { _, band ->
            selected += band
            if (echo) effect.value = effect.value.copy(selectedBand = band)
        },
        onHeld = { heldCalls += it },
    )

    /** The settings on show. */
    protected val shown: EffectSettings get() = effect.value.settings

    /** Makes [settings] the effect's, as an edit from anywhere does. */
    protected fun show(settings: EffectSettings) {
        effect.value = effect.value.copy(settings = settings)
    }

    /** The theme with the stand-ins for the plot's tokens and the test's motion. */
    @Composable
    protected fun Themed(reduceMotion: Boolean, content: @Composable () -> Unit) {
        TembraTheme {
            MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(outline = REFERENCE)) {
                CompositionLocalProvider(
                    LocalDawColors provides PlotColors,
                    LocalTembraMotion provides TembraMotion(standardEasing = LinearEasing, reduceMotion = reduceMotion),
                    LocalDensity provides Density(LocalDensity.current.density, fontScale.floatValue),
                ) {
                    slopPx = LocalViewConfiguration.current.touchSlop
                    content()
                }
            }
        }
    }

    /** The plot under the test's rack, with room to scroll above and below it. [height] is what its card gives it, or nothing. */
    protected fun ComposeUiTest.setPlot(
        reduceMotion: Boolean = false,
        height: Dp? = null,
        tempo: Tempo = Tempo.Default,
        signature: TimeSignature = TimeSignature.Default,
        telemetry: EffectTelemetry = EffectTelemetry { _, into -> into.clear() },
        spectrum: SpectrumTelemetry = SpectrumTelemetry.None,
    ) {
        setContent {
            Themed(reduceMotion) {
                Column(Modifier.height(VIEWPORT).width(WIDTH).verticalScroll(scroll).testTag(HOST)) {
                    Spacer(Modifier.height(ROOM))
                    EffectPlot(
                        effect = effect.value,
                        callbacks = callbacks,
                        telemetry = telemetry,
                        spectrum = spectrum,
                        modifier = if (height == null) Modifier else Modifier.height(height),
                        owner = OWNER,
                        tempo = tempo,
                        signature = signature,
                        held = { cardHeld },
                    )
                    Spacer(Modifier.height(VIEWPORT))
                }
            }
        }
        waitForIdle()
    }

    /** The miniature of the effect alone on the plot's ground, with a little room around it. */
    protected fun ComposeUiTest.setMiniature(tempo: Tempo = Tempo.Default, signature: TimeSignature = TimeSignature.Default) {
        setContent {
            Themed(reduceMotion = false) {
                Box(Modifier.padding(ROOM).background(GROUND)) {
                    EffectMiniature(effect = effect.value, modifier = Modifier.testTag(MINIATURE), tempo = tempo, signature = signature)
                }
            }
        }
        waitForIdle()
    }

    protected fun ComposeUiTest.plot(): SemanticsNodeInteraction = onNodeWithTag(PLOT)

    protected fun ComposeUiTest.dp(value: Dp): Float = with(density) { value.toPx() }

    /** The plot as it is drawn now. */
    protected fun ComposeUiTest.picture(): PixelMap = plot().captureToImage().toPixelMap()

    /** The miniature as it is drawn now. */
    protected fun ComposeUiTest.miniature(): PixelMap = onNodeWithTag(MINIATURE).captureToImage().toPixelMap()

    /** Where the unit position ([x], [y]) lies in the plot's own pixels. */
    protected fun ComposeUiTest.pixelOf(x: Float, y: Float, image: PixelMap): Offset {
        val left = dp(SPACING.lg)
        val right = image.width - dp(SPACING.lg) - dp(meterColumn)
        val top = dp(SPACING.md)
        val bottom = image.height - dp(SPACING.lg)
        return Offset(left + x * (right - left), bottom - y * (bottom - top))
    }

    /** Where the unit position ([x], [y]) lies in the miniature's own pixels. */
    protected fun ComposeUiTest.miniaturePixelOf(x: Float, y: Float, image: PixelMap): Offset {
        val padding = dp(PlotDefaults.MiniaturePadding)
        return Offset(padding + x * (image.width - 2 * padding), image.height - padding - y * (image.height - 2 * padding))
    }

    /** The colour of the very pixel of the unit position ([x], [y]). */
    protected fun ComposeUiTest.colorAt(x: Float, y: Float, image: PixelMap): Color {
        val at = pixelOf(x, y, image)
        return image[at.x.toInt().coerceIn(0, image.width - 1), at.y.toInt().coerceIn(0, image.height - 1)]
    }

    /** How much of a pixel the curve's colour covers: 1 on the curve and on a node's rim, 0.12 in the equaliser's area, 0 on anything grey or white. */
    protected fun Color.curve(): Float = (green - max(red, blue)).coerceAtLeast(0f)

    /** How much of a pixel a reference line's colour covers. */
    protected fun Color.reference(): Float = (red - max(green, blue)).coerceAtLeast(0f)

    /**
     * How much of a pixel a grid line's tint covers: 0.12 for a line, 0.2 for the line the picture stands on. The
     * live readings' colour is the same blue at full strength: the marker on a compressor's curve and its meter's bar.
     */
    protected fun Color.grid(): Float = (blue - max(red, green)).coerceAtLeast(0f)

    /** The most [share] finds in a pixel within [reach] pixels of [at]; nothing beyond the image. */
    protected fun PixelMap.most(at: Offset, reach: Int, share: (Color) -> Float): Float {
        var most = 0f
        val centreX = at.x.toInt()
        val centreY = at.y.toInt()
        for (y in (centreY - reach).coerceAtLeast(0)..(centreY + reach).coerceAtMost(height - 1)) {
            for (x in (centreX - reach).coerceAtLeast(0)..(centreX + reach).coerceAtMost(width - 1)) {
                most = max(most, share(this[x, y]))
            }
        }
        return most
    }

    /** How far from a place a stroke may be drawn and still pass it, in pixels: a dp and a half, at least two pixels. */
    protected fun ComposeUiTest.probe(): Int = max(2, dp(PROBE).roundToInt())

    /** Whether the curve's stroke, or a bar in its colour, passes the unit position ([x], [y]). */
    protected fun ComposeUiTest.isCurveAt(x: Float, y: Float, image: PixelMap): Boolean =
        image.most(pixelOf(x, y, image), probe()) { it.curve() } >= STROKE

    /** Whether a reference line (the diagonal, a marker, the second curve, the plain sound's bar) passes there. */
    protected fun ComposeUiTest.isReferenceAt(x: Float, y: Float, image: PixelMap): Boolean =
        image.most(pixelOf(x, y, image), probe()) { it.reference() } >= THIN_STROKE

    protected fun ComposeUiTest.assertCurveAt(x: Float, y: Float, image: PixelMap, what: String) {
        val at = pixelOf(x, y, image)
        assertTrue(isCurveAt(x, y, image), "$what: no curve at ($x, $y), pixel $at; the most there is ${image.most(at, probe()) { it.curve() }}")
    }

    protected fun ComposeUiTest.assertNoCurveAt(x: Float, y: Float, image: PixelMap, what: String) {
        assertFalse(isCurveAt(x, y, image), "$what: the curve passes ($x, $y), pixel ${pixelOf(x, y, image)}")
    }

    protected fun ComposeUiTest.assertReferenceAt(x: Float, y: Float, image: PixelMap, what: String) {
        val at = pixelOf(x, y, image)
        assertTrue(isReferenceAt(x, y, image), "$what: no reference line at ($x, $y), pixel $at; the most there is ${image.most(at, probe()) { it.reference() }}")
    }

    protected fun ComposeUiTest.assertNoReferenceAt(x: Float, y: Float, image: PixelMap, what: String) {
        assertFalse(isReferenceAt(x, y, image), "$what: a reference line passes ($x, $y), pixel ${pixelOf(x, y, image)}")
    }

    /** Whether a reference line covers the pixel of the unit position ([x], [y]) or one beside it: what tells a dash from a gap. */
    protected fun ComposeUiTest.isDashAt(x: Float, y: Float, image: PixelMap): Boolean =
        image.most(pixelOf(x, y, image), 1) { it.reference() } >= THIN_STROKE

    /** Whether the miniature's curve passes the unit position ([x], [y]). */
    protected fun ComposeUiTest.isMiniatureCurveAt(x: Float, y: Float, image: PixelMap): Boolean =
        image.most(miniaturePixelOf(x, y, image), max(1, dp(1.dp).roundToInt())) { it.curve() } >= STROKE

    /** Whether anything is written in the band under the unit square around the horizontal position [x]. */
    protected fun ComposeUiTest.isLabelledUnder(x: Float, image: PixelMap): Boolean {
        val at = pixelOf(x, 0f, image)
        val reach = dp(LABEL_REACH).roundToInt()
        val top = (at.y + dp(SPACING.xs)).roundToInt()
        for (y in top until image.height) {
            for (column in (at.x.roundToInt() - reach).coerceAtLeast(0)..(at.x.roundToInt() + reach).coerceAtMost(image.width - 1)) {
                if (image[column, y].isInk()) return true
            }
        }
        return false
    }

    /** Whether a pixel has something written on it: text is neither the ground nor one of the picture's three pure colours. */
    protected fun Color.isInk(): Boolean = red > INK && green > INK && blue > INK

    /** The height of the main curve of [settings]' picture at [x], from the plot mathematics; [curve] 1 for the second curve. */
    protected fun curveHeight(settings: EffectSettings, x: Float, tempo: Tempo = Tempo.Default, signature: TimeSignature = TimeSignature.Default, curve: Int = 0): Float =
        frameOf(settings, tempo, signature).curves[curve].toCurve().yAt(x)

    /** The frame of [settings]' picture, from the plot mathematics. */
    protected fun frameOf(settings: EffectSettings, tempo: Tempo = Tempo.Default, signature: TimeSignature = TimeSignature.Default): PlotFrame =
        PlotFrame().also { settings.fillPlot(tempo, signature, it) }

    /** The handle [id] of the plot, its readout beside it, and what the plot shows under a hovering pointer. */
    protected fun ComposeUiTest.handle(id: String): SemanticsNodeInteraction = onNodeWithTag(EffectsTestTags.handle(INDEX, id))

    protected fun ComposeUiTest.readoutOf(id: String): SemanticsNodeInteraction = onNodeWithTag(EffectsTestTags.handle(INDEX, id) + ".readout")

    protected fun ComposeUiTest.hoverReadout(): SemanticsNodeInteraction = onNodeWithTag("$PLOT.hover")

    /**
     * The readout that stands by the handle [id] lies inside the plot and over none of the [others]' 44 dp boxes: a
     * handle under a readout could not be seen (spec SC-010, FR-026, FR-046).
     */
    protected fun ComposeUiTest.assertReadoutKeepsClearOf(id: String, others: List<String>, what: String) {
        val slack = 0.5.dp
        val plot = plot().getUnclippedBoundsInRoot()
        val readout = readoutOf(id).getUnclippedBoundsInRoot()
        assertTrue(
            readout.left >= plot.left - slack && readout.right <= plot.right + slack && readout.top >= plot.top - slack && readout.bottom <= plot.bottom + slack,
            "$what: the readout of $id at $readout leaves the plot at $plot",
        )
        for (other in others) {
            val box = handle(other).getUnclippedBoundsInRoot()
            val across = minOf(readout.right, box.right) - maxOf(readout.left, box.left)
            val down = minOf(readout.bottom, box.bottom) - maxOf(readout.top, box.top)
            assertTrue(across <= slack || down <= slack, "$what: the readout of $id at $readout lies over the handle $other at $box")
        }
    }

    /** The same while a finger holds the handle [id], which then shows its own readout; the finger lifts afterwards. */
    protected fun ComposeUiTest.assertHeldReadoutKeepsClearOf(id: String, others: List<String>, what: String) {
        handle(id).performTouchInput { down(center) }
        waitForIdle()
        assertReadoutKeepsClearOf(id, others, "$what, $id held")
        handle(id).performTouchInput { up() }
        waitForIdle()
    }

    /** The same while the handle [id] has the keyboard focus, which shows its readout as a finger on it does. */
    protected fun ComposeUiTest.assertFocusedReadoutKeepsClearOf(id: String, others: List<String>, what: String) {
        handle(id).requestFocus()
        waitForIdle()
        assertReadoutKeepsClearOf(id, others, "$what, $id focused")
    }

    /** The unit square's width and height on the screen, in pixels. */
    protected fun ComposeUiTest.squareWidth(): Float = plot().getBoundsInRoot().let { dp(it.right - it.left - SPACING.lg * 2 - meterColumn) }

    protected fun ComposeUiTest.squareHeight(): Float = plot().getBoundsInRoot().let { dp(it.bottom - it.top - SPACING.md - SPACING.lg) }

    /** Where the unit position ([x], [y]) lies on the plot's node, for a pointer. */
    protected fun ComposeUiTest.placeOf(x: Float, y: Float): Offset =
        Offset(dp(SPACING.lg) + x * squareWidth(), dp(SPACING.md) + (1f - y) * squareHeight())

    /**
     * A finger comes down on the middle of the handle [id], which is its point, and moves by ([x], [y]) of the unit
     * square, [y] upward: first as far as the touch slop along the way, which the handle does not count, then the
     * way itself. It lifts at the end unless it is to stay [held].
     */
    protected fun ComposeUiTest.dragHandle(id: String, x: Float, y: Float, held: Boolean = false) {
        val across = x * squareWidth()
        val down = -y * squareHeight()
        val length = hypot(across, down)
        handle(id).performTouchInput {
            down(center)
            moveBy(Offset(across / length * slopPx, down / length * slopPx))
            moveBy(Offset(across, down))
            if (!held) up()
        }
        waitForIdle()
    }

    /**
     * A finger's drag upward from the empty place ([x], [y]) of the plot, past the touch slop and 30 dp on, which the
     * rack follows; it rests before it lifts, so that nothing is flung.
     */
    protected fun ComposeUiTest.dragEmptyPlot(x: Float, y: Float) {
        val from = placeOf(x, y)
        val way = slopPx + dp(30.dp)
        plot().performTouchInput {
            down(from)
            moveBy(Offset(0f, -way / 2))
            moveBy(Offset(0f, -way / 2))
            advanceEventTime(300)
            up()
        }
        waitForIdle()
    }

    /** The finger [dragHandle] left on the handle [id] lifts. */
    protected fun ComposeUiTest.letGo(id: String) {
        handle(id).performTouchInput { up() }
        waitForIdle()
    }

    /**
     * The height of the curve in the pixel column of the unit position [x], from the picture: the middle of the rows of
     * the unit square the curve's colour covers, not a number where it covers none. For a column clear of every node
     * and bar.
     */
    protected fun ComposeUiTest.drawnHeight(x: Float, image: PixelMap): Float {
        val column = pixelOf(x, 0f, image).x.toInt()
        val top = pixelOf(x, 1f, image).y
        val bottom = pixelOf(x, 0f, image).y
        var rows = 0
        var sum = 0f
        for (row in (top.toInt() - probe()).coerceAtLeast(0)..(bottom.toInt() + probe()).coerceAtMost(image.height - 1)) {
            if (image[column, row].curve() < STROKE) continue
            rows++
            sum += row + 0.5f
        }
        return if (rows == 0) Float.NaN else (bottom - sum / rows) / (bottom - top)
    }

    /** The height of the top of what the curve's colour covers in the pixel column of the unit position [x]: a bar's tip. Not a number where it covers nothing. */
    protected fun ComposeUiTest.drawnTop(x: Float, image: PixelMap): Float {
        val column = pixelOf(x, 0f, image).x.toInt()
        val top = pixelOf(x, 1f, image).y
        val bottom = pixelOf(x, 0f, image).y
        for (row in (top.toInt() - probe()).coerceAtLeast(0)..(bottom.toInt() + probe()).coerceAtMost(image.height - 1)) {
            if (image[column, row].curve() >= STROKE) return (bottom - row) / (bottom - top)
        }
        return Float.NaN
    }

    protected fun assertNear(expected: Float, actual: Float, tolerance: Float, what: String) {
        assertTrue(abs(expected - actual) <= tolerance, "$what: $actual is not $expected within $tolerance")
    }

    /** Whether [value] lies between [from] and [to], at least a fifth of their distance from either. */
    private fun isWellBetween(value: Float, from: Float, to: Float): Boolean {
        val margin = abs(to - from) * 0.2f
        return value > minOf(from, to) + margin && value < maxOf(from, to) - margin
    }

    /**
     * Spec FR-044: a jump of the settings glides. With the clock frozen, [jump] is made; half the standard time later
     * the curve at [x] stands between where it was and where [to] puts it, and after the standard time on [to]'s.
     */
    protected fun ComposeUiTest.assertGlidesTo(to: EffectSettings, x: Float, jump: () -> Unit = { show(to) }) {
        val from = curveHeight(shown, x)
        val target = curveHeight(to, x)
        assertTrue(abs(target - from) > 0.12f, "the two shapes are too close at $x to tell a glide: $from and $target")
        mainClock.autoAdvance = false
        runOnUiThread { jump() }
        mainClock.advanceTimeBy(DURATION_MILLIS / 2)
        val middle = drawnHeight(x, picture())
        assertTrue(isWellBetween(middle, from, target), "half the standard time after the jump the curve at $x is at $middle, not between $from and $target")
        mainClock.advanceTimeBy(DURATION_MILLIS)
        assertNear(target, drawnHeight(x, picture()), HEIGHT_TOLERANCE, "the curve at $x after the glide")
        mainClock.autoAdvance = true
    }

    /** Spec FR-043, FR-048: no glide. With the clock frozen, [change] is made and the curve at [x] stands on [to]'s within two frames. */
    protected fun ComposeUiTest.assertShowsAtOnce(to: EffectSettings, x: Float, change: () -> Unit = { show(to) }) {
        val from = curveHeight(shown, x)
        val target = curveHeight(to, x)
        assertTrue(abs(target - from) > 0.12f, "the two shapes are too close at $x to tell a glide: $from and $target")
        mainClock.autoAdvance = false
        runOnUiThread { change() }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertNear(target, drawnHeight(x, picture()), HEIGHT_TOLERANCE, "the curve at $x two frames after the change")
        mainClock.autoAdvance = true
    }

    /**
     * Spec FR-045: an opening card draws its curve in from the plain shape. With the clock frozen from before the plot
     * exists, the curve at [x] stands near the plain shape's at first, between the two half the standard time later
     * and on the settings' own after the standard time.
     */
    protected fun ComposeUiTest.assertDrawsIn(x: Float) {
        val plain = curveHeight(shown.plainShape(), x)
        val target = curveHeight(shown, x)
        assertTrue(abs(target - plain) > 0.12f, "the plain shape is too close to the set one at $x: $plain and $target")
        mainClock.autoAdvance = false
        setPlot()
        repeat(2) { mainClock.advanceTimeByFrame() }
        val first = drawnHeight(x, picture())
        assertTrue(abs(first - plain) < abs(target - plain) * 0.25f, "the card opened with its curve at $first, not near the plain shape's $plain")
        mainClock.advanceTimeBy(DURATION_MILLIS / 2)
        val middle = drawnHeight(x, picture())
        assertTrue(isWellBetween(middle, plain, target), "half the standard time after opening the curve at $x is at $middle, not between $plain and $target")
        mainClock.advanceTimeBy(DURATION_MILLIS)
        assertNear(target, drawnHeight(x, picture()), HEIGHT_TOLERANCE, "the curve at $x after the draw-in")
        mainClock.autoAdvance = true
    }

    protected companion object {
        const val INDEX = 2
        const val OWNER = "Track 1"
        const val HOST = "host"
        const val MINIATURE = "miniature"
        val PLOT = EffectsTestTags.plot(INDEX)

        /** The stand-ins for the plot's tokens. */
        val CURVE = Color(0xFF00FF00)
        val REFERENCE = Color(0xFFFF0000)
        val GROUND = Color(0xFF000000)
        val READING = Color(0xFF0000FF)
        val PlotColors = DawColors.Default.copy(
            canvasLevel0 = GROUND,
            lavenderPrimary = CURVE,
            gridOverlayFaint = Color(0x1F0000FF),
            gridOverlay = Color(0x330000FF),
            meterBody = READING,
        )

        /** The share of a pixel the curve's two-dp stroke covers where it passes, and a one-dp line's wherever its pixels fall. */
        const val STROKE = 0.5f
        const val THIN_STROKE = 0.3f

        /** A pixel brighter than this in every channel has something written on it. */
        const val INK = 0.25f

        /** Less of a colour than this is none of it; more of the grid's tint than [LINE] is one of its lines. */
        const val BARE = 0.03f
        const val LINE = 0.06f

        /** A phone's card: 360 dp less the page margins. */
        val WIDTH = 328.dp
        val VIEWPORT = 480.dp
        val ROOM = 24.dp

        /** How far the height read from the picture may be from the plot mathematics' own, in the unit square: three pixels of the least plot. */
        const val HEIGHT_TOLERANCE = 0.035f

        /** How far from a place a stroke may be drawn and still pass it. */
        val PROBE = 1.5.dp
        val LABEL_REACH = 12.dp
        val SPACING = TembraSpacing()

        /** The motion token's standard time. */
        val DURATION_MILLIS = TembraMotion().standardDuration.toLong()
    }
}
