package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectPresets
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.plot.CompressorPlot
import audio.tembra.core.effects.plot.ReverbPlot
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.designsystem.KnobDefaults
import audio.tembra.ui.designsystem.averageColorAt
import audio.tembra.ui.designsystem.isCloserTo
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * An effect's card with its real plot (feature 013, contracts/effects-ui.md "EffectCard", "Layout rules"; the cases
 * `EffectCardTest` left open until the plot drew: T080's last clause, User Story 1 scenario 3; spec FR-016, FR-017,
 * FR-043, FR-044, FR-063): for each of the five effects the card draws the curve of its settings and, after one changed
 * setting, the new curve and no longer the old one; the plot's bounds in both forms of the body; the small picture in a
 * collapsed row; and a held knob makes the plot follow at once where any other change glides.
 *
 * The card is driven as `EffectCardTest` drives it and read as the plots' own tests read a plot: [PlotTest]'s stand-in
 * colours, its probes and the plot mathematics' own heights.
 */
@OptIn(ExperimentalTestApi::class)
class EffectCardPlotTest : PlotTest(DistortionSettings(), EffectsCopy.distortion) {

    /** A compressor's plot ends before its meter's column. */
    override val meterColumn: Dp get() = if (shown is CompressorSettings) PlotDefaults.MeterWidth else 0.dp

    private var form by mutableStateOf(PHONE)
    private var viewport by mutableStateOf(Dp.Unspecified)
    private var across by mutableStateOf(WIDTH)

    /** A knob's arc where it is lit and where it is not, as the theme under the card has them. */
    private var lit = Color.Unspecified
    private var unlit = Color.Unspecified

    /** Whether the arc of the knob [tag] is lit at [travel]: a probe on the arc's centre line, as `KnobTest` reads it. */
    private fun ComposeUiTest.isKnobLitAt(tag: String, travel: Float): Boolean {
        val node = onNodeWithTag(tag)
        val bounds = node.getBoundsInRoot()
        val size = minOf(bounds.right - bounds.left, bounds.bottom - bounds.top)
        val radius = size / 2 - KnobDefaults.ArcStroke
        val angle = (KNOB_ARC_START + KNOB_ARC_SWEEP * travel) * PI / 180.0
        val at = DpOffset(bounds.left + size / 2 + radius * cos(angle).toFloat(), bounds.top + size / 2 + radius * sin(angle).toFloat())
        return node.averageColorAt(node.captureToImage(), at, density, radius = 0).isCloserTo(lit, unlit)
    }

    /** The card of an effect at [settings], [across] wide in the form [form] names, under the plot tests' theme. */
    private fun ComposeUiTest.setCard(settings: EffectSettings, open: Boolean = true, reduceMotion: Boolean = true) {
        effect.value = EffectUi(
            id = EffectId("effect-1"), index = INDEX, type = settings.type, name = RackFixtures.nameOf(settings.type),
            caption = EffectPresets.nameOf(settings) ?: EffectsCopy.presetCustom, on = true, sounds = true, open = open, settings = settings, isFirst = true, isLast = true,
        )
        setContent {
            Themed(reduceMotion) {
                lit = TembraTheme.colors.primary
                unlit = TembraTheme.colors.outlineVariant
                Box(Modifier.requiredWidth(across)) {
                    EffectCard(
                        effect = effect.value,
                        index = INDEX,
                        callbacks = callbacks,
                        telemetry = RackFixtures.NoTelemetry,
                        spectrum = RackFixtures.NoSpectrum,
                        layout = form,
                        tempo = Tempo.Default,
                        signature = TimeSignature.Default,
                        owner = OWNER,
                        viewportHeight = viewport,
                    )
                }
            }
        }
        waitForIdle()
    }

    /** A column of the unit square clear of every node of both pictures, where the two curves stand furthest apart. */
    private fun probeColumn(from: EffectSettings, to: EffectSettings): Float {
        val nodes = listOf(from, to).flatMap { settings -> frameOf(settings).let { frame -> (0 until frame.pointCount).map(frame::pointX) } }
        return (1..39).map { it / 40f }
            .filter { x -> nodes.none { abs(it - x) < NODE_CLEARANCE } && !curveHeight(from, x).isNaN() && !curveHeight(to, x).isNaN() }
            .maxBy { abs(curveHeight(to, it) - curveHeight(from, it)) }
    }

    /** The card draws [from]'s curve; once the settings are [to], [to]'s, which stands apart from the first. */
    private fun ComposeUiTest.assertTheCurveFollows(from: EffectSettings, to: EffectSettings, what: String) {
        setCard(from)
        mainClock.autoAdvance = false
        val x = probeColumn(from, to)
        val before = curveHeight(from, x)
        val after = curveHeight(to, x)
        assertTrue(abs(after - before) > APART, "$what: the two curves are too close at $x to tell them apart: $before and $after")
        assertNear(before, drawnHeight(x, picture()), CURVE_TOLERANCE, "$what: the curve of the first settings at $x")
        showFrozen(to)
        // On the new curve, which is not where the old one ran.
        assertNear(after, drawnHeight(x, picture()), CURVE_TOLERANCE, "$what: the curve of the changed settings at $x")
    }

    /** Makes [settings] the effect's while the clock is frozen, and lets the frames pass that bring them to the picture. */
    private fun ComposeUiTest.showFrozen(settings: EffectSettings) {
        runOnUiThread { show(settings) }
        repeat(SETTLE_FRAMES) { mainClock.advanceTimeByFrame() }
    }

    @Test
    fun theDistortionsCurveIsOnThePlotAndFollowsDrive() = runComposeUiTest {
        assertTheCurveFollows(DistortionSettings(), DistortionSettings(drive = 0.8f), "Drive 80 %")
    }

    @Test
    fun theEqualisersCurveFollowsABandsGain() = runComposeUiTest {
        assertTheCurveFollows(EqSettings.Default, EqSettings.Default.withBand(2) { it.copy(gainDb = 6f) }, "band 3 at +6 dB")
    }

    @Test
    fun theCompressorsCurveFollowsThreshold() = runComposeUiTest {
        assertTheCurveFollows(CompressorSettings(), CompressorSettings(thresholdDb = -30f), "Threshold −30 dB")
    }

    /** The ring ends at the pre-delay plus Decay: at 1.8 s it has ended before 2.8 s, at 4 s it runs past it, and its end's handle has moved on. */
    @Test
    fun theReverbsRingFollowsDecay() = runComposeUiTest {
        val default = ReverbSettings()
        val long = default.copy(decaySeconds = 4f)
        setCard(default)
        mainClock.autoAdvance = false
        val inTheRing = 0.25f
        val pastItsEnd = 0.48f
        var image = picture()
        assertCurveAt(inTheRing, curveHeight(default, inTheRing), image, "the default ring")
        assertNoCurveAt(pastItsEnd, 0f, image, "the default ring has ended")
        val end = handle(ReverbPlot.DECAY).getUnclippedBoundsInRoot()
        showFrozen(long)
        image = picture()
        assertCurveAt(pastItsEnd, curveHeight(long, pastItsEnd), image, "the ring at Decay 4 s")
        assertTrue(handle(ReverbPlot.DECAY).getUnclippedBoundsInRoot().left > end.right, "the ring's end did not move on with Decay")
    }

    /** The third echo's bar stands at Mix times Feedback squared: taller at 60 % than at 35 %. */
    @Test
    fun theDelaysEchoesFollowFeedback() = runComposeUiTest {
        val default = DelaySettings()
        val more = default.copy(feedback = 0.6f)
        setCard(default)
        mainClock.autoAdvance = false
        val third = 3
        val x = frameOf(default).barX(third)
        val before = frameOf(default).barTip(third)
        val after = frameOf(more).barTip(third)
        assertTrue(after - before > 2 * BAR_TOLERANCE, "the two bars are too close to tell them apart: $before and $after")
        assertNear(before, drawnTop(x, picture()), BAR_TOLERANCE, "the third echo at Feedback 35 %")
        showFrozen(more)
        assertNear(after, drawnTop(x, picture()), BAR_TOLERANCE, "the third echo at Feedback 60 %")
    }

    /** Spec FR-006: a handle whose card collapses under the finger ends its drag as a release, the value kept, and is let go. */
    @Test
    fun aHandleHeldWhileItsCardCollapsesSettlesOnceAndIsLetGo() = runComposeUiTest {
        setCard(CompressorSettings())
        dragHandle(CompressorPlot.THRESHOLD, -0.2f, 0f, held = true)
        val reached = (shown as CompressorSettings).thresholdDb
        assertTrue(reached < -25f, "the drag left Threshold at $reached dB")
        assertTrue(settled == 0 && heldCalls == listOf(true), "the handle settled or was let go while it was held: $settled, $heldCalls")
        val adjustments = adjusted.size
        runOnUiThread { effect.value = effect.value.copy(open = false) }
        waitForIdle()
        handle(CompressorPlot.THRESHOLD).assertDoesNotExist()
        assertTrue(settled == 1, "the handle that left under the finger settled $settled times")
        assertTrue(heldCalls == listOf(true, false), "the card was not told that its handle was let go: $heldCalls")
        assertTrue(adjusted.size == adjustments && (shown as CompressorSettings).thresholdDb == reached, "leaving changed the value")
    }

    /** Spec FR-063: above the knobs the plot is as wide as the card and 160 dp tall; beside them it takes half the card and what the viewport leaves, never under 120 dp. */
    @Test
    fun thePlotIsAsWideAsTheCardAboveTheKnobsAndNeverUnder120DpBesideThem() = runComposeUiTest {
        setCard(CompressorSettings())
        fun near(expected: Dp, actual: Dp, what: String) = assertTrue(abs((expected - actual).value) <= 1.5f, "$what: $actual is not $expected")
        var card = onNodeWithTag(EffectsTestTags.card(INDEX)).getUnclippedBoundsInRoot()
        var plot = plot().getUnclippedBoundsInRoot()
        val header = onNodeWithTag(EffectsTestTags.cardHeader(INDEX)).getUnclippedBoundsInRoot()
        near(card.right - card.left, plot.right - plot.left, "the plot's width above the knobs")
        near(160.dp, plot.bottom - plot.top, "the plot's height above the knobs")
        near(header.bottom, plot.top, "the plot's top")
        assertTrue(onNodeWithTag(EffectsTestTags.knob(INDEX, "threshold")).getUnclippedBoundsInRoot().top >= plot.bottom, "the knobs are not under the plot")
        // A window shorter than 480 dp: the plot beside the knobs, inside the viewport's height less the header's row.
        across = 700.dp
        form = SIDEWAYS
        viewport = 240.dp
        waitForIdle()
        card = onNodeWithTag(EffectsTestTags.card(INDEX)).getUnclippedBoundsInRoot()
        plot = plot().getUnclippedBoundsInRoot()
        near((card.right - card.left) / 2, plot.right - plot.left, "the plot's width beside the knobs")
        near(240.dp - 56.dp, plot.bottom - plot.top, "the plot's height beside the knobs")
        near(card.left, plot.left, "the plot's left edge")
        assertTrue(onNodeWithTag(EffectsTestTags.knob(INDEX, "threshold")).getUnclippedBoundsInRoot().left >= plot.right - 1.dp, "the knobs are not beside the plot")
        // A viewport that leaves less: the plot keeps its least height.
        viewport = 150.dp
        waitForIdle()
        plot = plot().getUnclippedBoundsInRoot()
        near(120.dp, plot.bottom - plot.top, "the least a plot is tall")
    }

    /** Spec FR-017: a collapsed row shows the effect's curve as a small picture, 72 by 24 dp, before its switch; an open card's row shows none. */
    @Test
    fun theCollapsedRowShowsTheSmallPictureOfTheCurveAndTheOpenRowDoesNot() = runComposeUiTest {
        setCard(DistortionSettings(drive = 0.8f), open = false)
        mainClock.autoAdvance = false
        val header = EffectsTestTags.cardHeader(INDEX)
        plot().assertDoesNotExist()
        val row = onNodeWithTag(header).captureToImage().toPixelMap()
        var left = Int.MAX_VALUE
        var right = -1
        var top = Int.MAX_VALUE
        var bottom = -1
        for (y in 0 until row.height) for (x in 0 until row.width) {
            if (row[x, y].curve() < STROKE) continue
            left = minOf(left, x)
            right = maxOf(right, x)
            top = minOf(top, y)
            bottom = maxOf(bottom, y)
        }
        assertTrue(right >= 0, "the collapsed row shows no curve")
        val rowBounds = onNodeWithTag(header).getUnclippedBoundsInRoot()
        val switch = onNodeWithTag(EffectsTestTags.cardOn(INDEX)).getUnclippedBoundsInRoot()
        val width = (right - left + 1) / density.density
        val height = (bottom - top + 1) / density.density
        assertTrue(width > 48f && width <= 72.5f, "the small picture is $width dp wide, not the curve across 72 dp")
        // A driven curve is flat at both ends: the picture is as tall as the curve's own swing, inside the 24 dp.
        assertTrue(height > 2f && height <= 24.5f, "the small picture is $height dp tall, not inside 24 dp")
        assertTrue(rowBounds.left.value + right / density.density <= switch.left.value + 0.5f, "the small picture runs under the switch")
        // Open, the row keeps its glyph, its words and its two controls, and the curve is the plot's.
        runOnUiThread { effect.value = effect.value.copy(open = true) }
        repeat(SETTLE_FRAMES) { mainClock.advanceTimeByFrame() }
        plot().assertExists()
        val open = onNodeWithTag(header).captureToImage().toPixelMap()
        var drawn = 0
        for (y in 0 until open.height) for (x in 0 until open.width) if (open[x, y].curve() >= STROKE) drawn++
        assertTrue(drawn == 0, "the open card's row still shows a curve ($drawn pixels)")
    }

    /**
     * Spec FR-043, FR-044: while a knob of the card is held the plot shows each change in the frame it arrives in; let
     * go, a change of the settings glides from the shape on screen.
     */
    @Test
    fun aHeldKnobMakesThePlotFollowAtOnceAndALetGoOneLetsItGlide() = runComposeUiTest {
        // A hard-driven curve, which Mix carries a long way: from the flat tops back towards the diagonal.
        val driven = DistortionSettings(drive = 0.9f)
        setCard(driven, reduceMotion = false)
        // The card's curve is drawn in first.
        mainClock.advanceTimeBy(DURATION_MILLIS * 2)
        val x = probeColumn(driven, driven.copy(mix = 0.2f))
        val knob = EffectsTestTags.knob(INDEX, "mix")
        val way = with(density) { (KnobDefaults.DragDistance * 0.8f).toPx() }
        mainClock.autoAdvance = false
        onNodeWithTag(knob).performTouchInput {
            down(center)
            moveBy(Offset(0f, slopPx))
            moveBy(Offset(0f, way))
        }
        repeat(2) { mainClock.advanceTimeByFrame() }
        val turned = shown as DistortionSettings
        assertTrue(abs(turned.mix - 0.2f) < 0.02f, "the knob turned Mix to ${turned.mix}, not to 20 %")
        assertTrue(heldCalls.firstOrNull() == true, "the card did not say that its knob is held: $heldCalls")
        assertTrue(abs(curveHeight(turned, x) - curveHeight(driven, x)) > GLIDE_APART, "the two curves are too close at $x to tell a glide: ${curveHeight(driven, x)} and ${curveHeight(turned, x)}")
        // A glide would have gone a tenth of the way in two frames.
        assertNear(curveHeight(turned, x), drawnHeight(x, picture()), CURVE_TOLERANCE, "two frames after the held knob turned, the curve at $x")
        onNodeWithTag(knob).performTouchInput { up() }
        mainClock.autoAdvance = true
        waitForIdle()
        // Let go: the same change from outside (a preset, an undo) glides.
        assertGlidesTo(driven, x)
    }

    /**
     * Spec FR-043 (the review's 3-1): while a handle of the plot is dragged, the knob of the same setting shows each
     * value in the frame it arrives in. Its pointer does not turn towards the value over the standard time, as it does
     * for a change nothing holds.
     */
    @Test
    fun aHeldHandleMakesTheKnobOfItsSettingFollowInTheSameFrame() = runComposeUiTest {
        setCard(CompressorSettings(), reduceMotion = false)
        mainClock.advanceTimeBy(DURATION_MILLIS * 2)
        val knob = EffectsTestTags.knob(INDEX, "threshold")
        val before = CompressorSettings.Threshold.travelOf(CompressorSettings().thresholdDb)
        mainClock.autoAdvance = false
        // Three tenths of the plot to the left in one move: 18 dB down, far more than the step a knob follows at once.
        dragHandle(CompressorPlot.THRESHOLD, -0.3f, 0f, held = true)
        repeat(2) { mainClock.advanceTimeByFrame() }
        val after = CompressorSettings.Threshold.travelOf((shown as CompressorSettings).thresholdDb)
        assertTrue(before - after > 0.2f, "the drag took the threshold's knob from $before to $after of its travel only")
        val between = (before + after) / 2
        assertTrue(isKnobLitAt(knob, after - 0.06f), "the knob is not lit up to its new place at $after")
        assertTrue(!isKnobLitAt(knob, between), "two frames after the handle moved, the knob is still lit at $between: it trails the handle")
        letGo(CompressorPlot.THRESHOLD)
    }

    /**
     * Spec FR-044 (the review's 4-1): a single key step or wheel notch on a card's knob is on the plot at once; a page
     * on the same knob glides. The delay's Time knob in time with the project, whose step is a whole note value: the
     * first echo's bar jumps from one beat to a beat and a half.
     */
    @Test
    fun aKnobsSingleStepIsOnThePlotAtOnceAndItsPageGlides() = runComposeUiTest {
        val quarter = DelaySettings()
        val dotted = quarter.copy(note = NoteValue.DottedQuarter)
        val half = quarter.copy(note = NoteValue.Half)
        setCard(quarter, reduceMotion = false)
        mainClock.advanceTimeBy(DURATION_MILLIS * 2)
        val knob = EffectsTestTags.knob(INDEX, "time")
        // The middle of each first echo's bar, under its handle's node.
        val firstOf = { settings: DelaySettings -> frameOf(settings).barX(1) }
        val low = 0.1f
        onNodeWithTag(knob).requestFocus()
        waitForIdle()
        mainClock.autoAdvance = false
        onNodeWithTag(knob).performKeyInput { pressKey(Key.DirectionUp) }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(shown == dotted, "one step up from a quarter note is $shown")
        var image = picture()
        assertCurveAt(firstOf(dotted), low, image, "two frames after one key step, the first echo at its new place")
        assertNoCurveAt(firstOf(quarter), low, image, "two frames after one key step, the first echo at its old place")
        // A wheel notch back is a single step too.
        onNodeWithTag(knob).performMouseInput {
            moveTo(center)
            scroll(1f)
        }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(shown == quarter, "one notch back from a dotted quarter note is $shown")
        image = picture()
        assertCurveAt(firstOf(quarter), low, image, "two frames after one wheel notch, the first echo back at its place")
        assertNoCurveAt(firstOf(dotted), low, image, "two frames after one wheel notch, the first echo where the step had put it")
        // Up again, then a page: a jump, which glides over the standard time.
        onNodeWithTag(knob).performKeyInput { pressKey(Key.DirectionUp) }
        repeat(2) { mainClock.advanceTimeByFrame() }
        onNodeWithTag(knob).performKeyInput { pressKey(Key.PageUp) }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(shown == half, "one page up from a dotted quarter note is $shown")
        assertNoCurveAt(firstOf(half), low, picture(), "two frames after a page, the first echo is already at its new place: the page did not glide")
        mainClock.advanceTimeBy(DURATION_MILLIS * 2)
        assertCurveAt(firstOf(half), low, picture(), "after the standard time, the first echo at the page's place")
        assertEquals(listOf<Boolean>(), heldCalls, "a key or a notch held the card")
    }

    private companion object {
        val PHONE = RackLayout.from(360.dp, 800.dp)
        val SIDEWAYS = RackLayout.from(700.dp, 360.dp)

        /** A knob's arc, from the lower left over the top to the lower right, in Compose's degrees. */
        const val KNOB_ARC_START = 135f
        const val KNOB_ARC_SWEEP = 270f

        /** How far from a node's or a mark's column a probe keeps, in the unit square: a node's rim and a stroke's width at the least plot. */
        const val NODE_CLEARANCE = 0.045f

        /** How far the curve's height read from the picture may be from the plot mathematics' own: a dp and a half of the plot's 120. */
        const val CURVE_TOLERANCE = 0.0125f

        /** Two curves this far apart at a column are told apart by the height read from the picture; a glide's two ends are further apart. */
        const val APART = 0.03f
        const val GLIDE_APART = 0.12f

        /** How far a bar's tip read from the picture may be from the plot mathematics' own: the curve's stroke over the tip and a pixel. */
        const val BAR_TOLERANCE = 0.02f

        /** Frames for new settings to reach the picture, the clock frozen and motion reduced. */
        const val SETTLE_FRAMES = 3
    }
}
