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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.plot.PlotFrame
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.theme.DawColors
import audio.tembra.ui.theme.LocalDawColors
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraSpacing
import audio.tembra.ui.theme.TembraTheme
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
 * lines' `outline` pure red, the grid's two tints blue and the ground black, so that a pixel tells which stroke covers
 * how much of it whatever the density.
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

    protected val callbacks = RackCallbacks.None.copy(
        onAdjust = { _, next ->
            adjusted += next
            if (echo) show(next)
        },
        onChoose = { _, next ->
            chosen += next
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
    private fun Themed(reduceMotion: Boolean, content: @Composable () -> Unit) {
        TembraTheme {
            MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(outline = REFERENCE)) {
                CompositionLocalProvider(
                    LocalDawColors provides PlotColors,
                    LocalTembraMotion provides TembraMotion(standardEasing = LinearEasing, reduceMotion = reduceMotion),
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
    ) {
        setContent {
            Themed(reduceMotion) {
                Column(Modifier.height(VIEWPORT).width(WIDTH).verticalScroll(scroll).testTag(HOST)) {
                    Spacer(Modifier.height(ROOM))
                    EffectPlot(
                        effect = effect.value,
                        callbacks = callbacks,
                        telemetry = telemetry,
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

    /** How much of a pixel a grid line's tint covers: 0.12 for a line, 0.2 for the line the picture stands on. */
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
        val PlotColors = DawColors.Default.copy(
            canvasLevel0 = GROUND,
            lavenderPrimary = CURVE,
            gridOverlayFaint = Color(0x1F0000FF),
            gridOverlay = Color(0x330000FF),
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

        /** How far from a place a stroke may be drawn and still pass it. */
        val PROBE = 1.5.dp
        val LABEL_REACH = 12.dp
        val SPACING = TembraSpacing()

        /** The motion token's standard time. */
        val DURATION_MILLIS = TembraMotion().standardDuration.toLong()
    }
}
