package audio.tembra.ui.automation

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.EffectSettingScale
import audio.tembra.core.automation.MasterVolumeScale
import audio.tembra.core.automation.PanScale
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GridSize
import audio.tembra.core.project.TrackId
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.DawColors
import audio.tembra.ui.theme.LocalDawColors
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.collections.immutable.toPersistentList

/**
 * What a lane draws (feature 015, contracts/automation-ui.md §3; spec FR-013 to FR-015, FR-022, FR-023, FR-059; T049),
 * read from its pixels: the default's reference line and the scale's labels; the dashed line and the help line of a
 * setting without a curve; a curve as a 2 dp line in the row's colour through its values, flat before its first point
 * and after its last, with its tint and its points; a curve that is not played in grey without a tint; lanes on an
 * effect's Mix and on a frequency; the selected point as the toolkit's handle with its readout and its guide line; the
 * travel's ends 12 dp inside the lane; and the stretch a pass is writing (spec FR-035; T067), which grows in the record
 * colour at each frame without a composition, over the part of the old curve it replaces, drawn grey. A curve of a
 * setting its effect is not using (spec FR-050; T087) is drawn as one that is switched off, and the lane says why in
 * one line at its top, beside the scale's top label, which takes no touch.
 *
 * The lane is 320 by 168 dp on black, and every token it draws with is replaced by a pure colour, so that a pixel
 * tells which layer covers it and how much of it: the row's colour is green (its tint the same green at the faint grid
 * tint's 12 %), `onSurfaceVariant` (a line that is not played, the labels, the help line) blue, `outlineVariant` (the
 * default's line) red, `outline` (the guide line) yellow, the handle's rim cyan and the record colour magenta; the
 * handle's glow is taken away.
 * A line's place is the middle of what its stroke covers in a column of pixels, less the tint beside it.
 *
 * The view rests at the start with a lead-in of 24 dp at 20 dp to a beat (beat `b` stands 24 + 20·b dp across the
 * lane), or is scrolled to beat 5 at 48 dp to a beat, where the curve enters and leaves the lane in the middle of a
 * stretch.
 */
@OptIn(ExperimentalTestApi::class)
class AutomationLaneDrawTest {

    /** A zoom and a place of the view: at rest at the start when [scrollBeats] is null. */
    private data class View(val dpPerBeat: Double, val scrollBeats: Double? = null)

    private val track = TrackId("t1")
    private val volume = AutomationTarget.TrackVolume(track)

    /** −40 dB at beat 4, −24 dB at beat 8, a bent rise to −6 dB at beat 12: under the default's line all the way. */
    private val rise = curveOf(AutomationPoint(Beats(4.0), -40f), AutomationPoint(Beats(8.0), -24f, Bend(0.35f, 0.65f)), AutomationPoint(Beats(12.0), -6f))

    private val shown = mutableStateOf(volumeLane(rise))
    private val view = mutableStateOf(REST)

    /** How wide the lane is laid out: a phone's, except where a test crowds it. */
    private val laneWidth = mutableStateOf(WIDTH)

    /** What a pass is writing to the lane's setting, as the lane is given it; null in every test that records nothing. */
    private var stretch: WritingSource? = null

    /** What the lane reports to; set before the lane by the one case that taps it. */
    private var callbacks = AutomationCallbacks.None

    /** The content's density and the view it shows, set as the content is composed. */
    private var pixelDensity: Density = Density(1f)
    private var viewport = viewportAt(1.0, REST)

    private fun curveOf(vararg points: AutomationPoint, on: Boolean = true): AutomationCurve = AutomationCurve(on = on, points = points.toList().toPersistentList())

    private fun flat(first: Float, last: Float): AutomationCurve = curveOf(AutomationPoint(Beats(4.0), first), AutomationPoint(Beats(10.0), last))

    private fun volumeLane(curve: AutomationCurve?, plain: Float = -12f, selection: Int? = null) = LaneUi(
        owner = RackTarget.Track(track),
        target = volume,
        title = AutomationCopy.volume,
        ownerName = "Track 1",
        curve = curve,
        scale = VolumeScale,
        plain = plain,
        on = curve?.on == true,
        selection = selection?.let { PointSelection(volume, it) },
    )

    private fun panLane(curve: AutomationCurve) = LaneUi(
        owner = RackTarget.Track(track),
        target = AutomationTarget.TrackPan(track),
        title = AutomationCopy.pan,
        ownerName = "Track 1",
        curve = curve,
        scale = PanScale,
        plain = 0f,
        on = true,
    )

    /** A lane on the knob [id] of an effect of [type] on the track, with its own scale. */
    private fun knobLane(type: EffectType, id: String, curve: AutomationCurve): LaneUi {
        val setting = EffectSettings.settingsOf(type).first { it.id == id }
        return LaneUi(
            owner = RackTarget.Track(track),
            target = AutomationTarget.EffectKnob(RackTarget.Track(track), EffectId("e1"), SettingKey(id, setting.band)),
            title = setting.name,
            ownerName = "Track 1",
            curve = curve,
            scale = EffectSettingScale.of(setting),
            plain = setting.default,
            on = true,
        )
    }

    private fun viewportAt(pixels: Double, view: View): TimelineViewport {
        val port = TimelineViewport(
            pixelsPerBeat = view.dpPerBeat,
            scrollBeats = Beats.Zero,
            widthPx = WIDTH.value * pixels,
            densityScale = pixels,
            projectLengthBeats = Beats(64.0),
            leadInPx = LEAD_IN.value * pixels,
        )
        return if (view.scrollBeats == null) port.scrollToStart() else port.scrollTo(Beats(view.scrollBeats))
    }

    private fun ComposeUiTest.setLane(lane: LaneUi = shown.value, at: View = REST, row: Int = ROW) {
        shown.value = lane
        view.value = at
        setContent {
            TembraTheme {
                MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(onSurface = Color.White, onSurfaceVariant = IDLE, outlineVariant = REFERENCE, outline = GUIDE)) {
                    CompositionLocalProvider(
                        LocalDawColors provides LaneColors,
                        LocalTembraMotion provides TembraMotion(standardEasing = LinearEasing, reduceMotion = true),
                    ) {
                        val density = LocalDensity.current
                        val zoom = view.value
                        val port = remember(density, zoom) { viewportAt(density.density.toDouble(), zoom) }
                        pixelDensity = density
                        viewport = port
                        Box(Modifier.size(laneWidth.value, HEIGHT).background(GROUND)) {
                            AutomationLane(
                                lane = shown.value,
                                row = row,
                                viewport = port,
                                grid = GridSize.Off,
                                signature = TimeSignature.Default,
                                live = null,
                                writing = stretch,
                                callbacks = callbacks,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    /** Shows [lane], at [at] when it is given, in the content that is set. */
    private fun ComposeUiTest.show(lane: LaneUi, at: View = view.value) {
        runOnUiThread {
            shown.value = lane
            view.value = at
        }
        waitForIdle()
    }

    private fun px(dp: Dp): Float = with(pixelDensity) { dp.toPx() }

    /** The lane as it is drawn now. */
    private fun ComposeUiTest.picture(tag: String = TAG): PixelMap = onNodeWithTag(tag).captureToImage().toPixelMap()

    // How much of a pixel each layer's colour covers; the white of a handle's centre and of a readout is none of them.
    private fun Color.row(): Float = (green - max(red, blue)).coerceAtLeast(0f)
    private fun Color.idle(): Float = (blue - max(red, green)).coerceAtLeast(0f)
    private fun Color.reference(): Float = (red - max(green, blue)).coerceAtLeast(0f)
    private fun Color.guide(): Float = (min(red, green) - blue).coerceAtLeast(0f)
    private fun Color.rim(): Float = (min(green, blue) - red).coerceAtLeast(0f)
    private fun Color.record(): Float = (min(red, blue) - green).coerceAtLeast(0f)

    /** The row of the picture where the travel [travel] lies: 12 dp inside the lane's top and its foot. */
    private fun PixelMap.rowOf(travel: Float): Float = px(INSET) + (1f - travel) * (height - 2 * px(INSET))

    private fun PixelMap.rowOf(value: Float, scale: SettingScale): Float = rowOf(scale.travelOf(value))

    /** Where beat [beats] stands across the lane, in pixels. */
    private fun xOf(beats: Double): Float = viewport.xOf(Beats(beats)).toFloat()

    /** The colour of the pixel that holds the place ([x], [y]). */
    private fun PixelMap.at(x: Float, y: Float): Color = this[x.toInt().coerceIn(0, width - 1), y.toInt().coerceIn(0, height - 1)]

    /** The most [share] finds in a pixel within [reach] pixels of ([x], [y]). */
    private fun PixelMap.most(x: Float, y: Float, reach: Int = 1, share: (Color) -> Float): Float {
        var most = 0f
        for (row in (y.toInt() - reach).coerceAtLeast(0)..(y.toInt() + reach).coerceAtMost(height - 1)) {
            for (column in (x.toInt() - reach).coerceAtLeast(0)..(x.toInt() + reach).coerceAtMost(width - 1)) most = max(most, share(this[column, row]))
        }
        return most
    }

    /** The most [share] finds in the picture from [left] to [right] and from [top] to [bottom], in pixels. */
    private fun PixelMap.mostIn(left: Float, top: Float, right: Float, bottom: Float, share: (Color) -> Float): Float {
        var most = 0f
        for (row in top.toInt().coerceAtLeast(0)..bottom.toInt().coerceAtMost(height - 1)) {
            for (column in left.toInt().coerceAtLeast(0)..right.toInt().coerceAtMost(width - 1)) most = max(most, share(this[column, row]))
        }
        return most
    }

    /**
     * The stroke that crosses the column of pixels [column] near the row [near]: the middle of what it covers and how
     * much, in pixels, or null when nothing of [share]'s colour is there. The tint above and under the stroke, read
     * where the stroke is not, is taken out of every pixel first.
     */
    private fun PixelMap.strokeAt(column: Int, near: Float, share: (Color) -> Float): Pair<Float, Float>? {
        val reach = px(STROKE_WINDOW).roundToInt()
        val from = (near.toInt() - reach).coerceAtLeast(0)
        val to = (near.toInt() + reach).coerceAtMost(height - 1)
        val above = share(this[column, from])
        val under = share(this[column, to])
        var covered = 0f
        var moment = 0f
        for (row in from..to) {
            val beside = if (row + 0.5f < near) above else under
            val part = ((share(this[column, row]) - beside) / (1f - beside)).coerceIn(0f, 1f)
            covered += part
            moment += part * (row + 0.5f)
        }
        return if (covered < 1f) null else moment / covered to covered
    }

    /** The columns a line is sampled in: every 12 dp from clear of the labels to the trailing edge, none within 7 dp of a point of [curve]. */
    private fun PixelMap.sampleColumns(curve: AutomationCurve?): List<Int> {
        val points = curve?.points.orEmpty().map { xOf(it.beats.value) }
        val columns = mutableListOf<Int>()
        var x = px(CLEAR_OF_LABELS)
        while (x < width - px(8.dp)) {
            if (points.none { abs(it - x) < px(7.dp) }) columns += x.toInt()
            x += px(12.dp)
        }
        return columns
    }

    /** The line of [lane]'s curve passes through the curve's own value in every sampled column, in [share]'s colour. */
    private fun PixelMap.assertLineThroughValues(lane: LaneUi, what: String, share: (Color) -> Float = { it.row() }) {
        val curve = checkNotNull(lane.curve)
        val columns = sampleColumns(curve)
        assertTrue(columns.size >= 8, "$what: only ${columns.size} columns to sample")
        for (column in columns) {
            val beats = viewport.beatsAt(column + 0.5)
            val expected = rowOf(curve.valueAt(beats, lane.scale), lane.scale)
            val stroke = assertNotNull(strokeAt(column, expected, share), "$what: no line in column $column (beat ${beats.value}), expected at row $expected")
            assertTrue(abs(stroke.first - expected) <= LINE_TOLERANCE, "$what: in column $column (beat ${beats.value}) the line is at row ${stroke.first}, its value at $expected")
        }
    }

    /** A flat line in [share]'s colour lies at the row [expected] in the column at [x], and is 2 dp wide. */
    private fun PixelMap.assertFlatLineAt(x: Float, expected: Float, what: String, share: (Color) -> Float = { it.row() }) {
        val stroke = assertNotNull(strokeAt(x.toInt(), expected, share), "$what: no line at $x, expected at row $expected")
        assertTrue(abs(stroke.first - expected) <= LINE_TOLERANCE, "$what: the line is at row ${stroke.first}, expected at $expected")
        assertTrue(abs(stroke.second - px(2.dp)) <= 1f, "$what: the line is ${stroke.second} pixels wide, 2 dp is ${px(2.dp)}")
    }

    /** Whether anything is written in [share]'s colour in the box of [width] by [height] whose top left corner is ([left], [top]), in dp. */
    private fun PixelMap.isWritten(left: Dp, top: Float, width: Dp = LABEL_WIDTH, height: Dp = LABEL_HEIGHT, share: (Color) -> Float = { it.idle() }): Boolean =
        mostIn(px(left), top, px(left + width), top + px(height), share) >= INK

    // ---- The reference: the default's line and the scale's labels ----

    /** Spec FR-013: the default's dotted line across the lane and the labels of the top, the foot and the default at the leading edge, at any zoom. */
    @Test
    fun theDefaultsLineAndTheScalesLabelsStandAtAnyZoom() = runComposeUiTest {
        setLane()
        assertEquals(LaneScaleTexts(top = "+6.0dB", bottom = "−∞", default = "+0.0dB"), VolumeScale.laneTexts(), "a fader's labels")
        assertEquals(LaneScaleTexts(top = "100 %", bottom = "0 %", default = "80 %"), MasterVolumeScale.laneTexts(), "the master volume's labels")
        assertEquals(LaneScaleTexts(top = "R 100", bottom = "L 100", default = "C"), PanScale.laneTexts(), "a pan's labels")
        for (zoom in listOf(REST, SCROLLED)) {
            show(shown.value, zoom)
            val image = picture()
            assertEquals(px(WIDTH).roundToInt(), image.width, "the lane's picture is the lane")
            val row = image.rowOf(0f, VolumeScale)
            assertTrue(abs(row - px(55.2.dp)) < 1f, "0 dB on the fader's throw is 55.2 dp under the lane's top, here $row pixels")
            // Dots of the line's width with 4 dp between them: red in a part of the row, from edge to edge.
            var dotted = 0
            val from = px(CLEAR_OF_LABELS).toInt()
            for (column in from until image.width) if (image.most(column.toFloat(), row, reach = 1) { it.reference() } >= THIN) dotted++
            val share = dotted.toFloat() / (image.width - from)
            assertTrue(share > 0.08f && share < 0.6f, "at $zoom the default's line covers $share of its row: it is not dotted")
            for (quarter in 0 until 4) {
                val left = from + (image.width - from) * quarter / 4f
                assertTrue(image.mostIn(left, row - 1f, left + px(16.dp), row + 1f) { it.reference() } >= THIN, "at $zoom no dot of the default's line in quarter $quarter of the lane")
            }
            assertTrue(image.mostIn(0f, row - px(10.dp), image.width.toFloat(), row - px(4.dp)) { it.reference() } < BARE, "at $zoom the default's line is not one line: red above it")
            assertTrue(image.mostIn(0f, row + px(4.dp), image.width.toFloat(), row + px(10.dp)) { it.reference() } < BARE, "at $zoom the default's line is not one line: red under it")
            // The labels: the top's under the lane's top, the foot's above its foot, the default's above its line.
            assertTrue(image.isWritten(GAP, px(GAP)), "at $zoom nothing is written at the lane's top")
            assertTrue(image.isWritten(GAP, image.height - px(GAP) - px(LABEL_HEIGHT)), "at $zoom nothing is written at the lane's foot")
            assertTrue(image.isWritten(GAP, row - px(GAP) - px(LABEL_HEIGHT)), "at $zoom nothing is written above the default's line")
            // And nowhere else down the leading edge: between the top's label and the default's, between it and the foot's.
            assertTrue(image.mostIn(px(GAP), px(GAP) + px(LABEL_HEIGHT) + px(2.dp), px(LABEL_WIDTH), row - px(GAP) - px(LABEL_HEIGHT) - px(2.dp)) { it.idle() } < INK, "at $zoom something is written between the top's label and the default's")
            assertTrue(image.mostIn(px(GAP), row + px(4.dp), px(LABEL_WIDTH), image.rowOf(-40f, VolumeScale) - px(8.dp)) { it.idle() } < INK, "at $zoom something is written under the default's line")
        }
    }

    // ---- A setting without a curve ----

    /** Spec FR-014, FR-059: without a curve the lane draws a dashed line at the setting's value, with one line of help by it. */
    @Test
    fun aSettingWithoutACurveIsADashedLineAtItsValueWithTheHelpLine() = runComposeUiTest {
        setLane(volumeLane(curve = null, plain = -12f))
        val image = picture()
        val row = image.rowOf(-12f, VolumeScale)
        assertTrue(abs(row - px(84.dp)) < 1f, "−12 dB is the middle of the fader's throw, here at $row pixels")
        // Dashes and gaps of 4 dp along the row: a half of it is covered, in as many runs as 8 dp go into it.
        val from = px(CLEAR_OF_LABELS).toInt()
        var covered = 0
        var runs = 0
        var inDash = false
        for (column in from until image.width) {
            val dash = image[column, row.toInt()].idle() >= STROKE
            if (dash) covered++
            if (dash && !inDash) runs++
            inDash = dash
        }
        val span = image.width - from
        val share = covered.toFloat() / span
        assertTrue(share > 0.35f && share < 0.65f, "the dashed line covers $share of its row")
        val expectedRuns = span / px(8.dp)
        assertTrue(abs(runs - expectedRuns) <= 2f, "the dashed line has $runs dashes, 8 dp go $expectedRuns times into it")
        // It is not a played line: nothing in the row's colour, tint included, and no point.
        assertTrue(image.mostIn(0f, 0f, image.width.toFloat(), image.height.toFloat()) { it.row() } < BARE, "a lane without a curve shows the row's colour")
        // The line stays at the setting's value wherever the view is.
        show(shown.value, SCROLLED)
        assertTrue(picture().mostIn(px(CLEAR_OF_LABELS), row - 1f, px(WIDTH), row + 1f) { it.idle() } >= STROKE, "scrolled, the dashed line has left its row")

        // The help line: one line, centred across the lane, above the dashed line.
        val lane = onNodeWithTag(TAG).getUnclippedBoundsInRoot()
        val help = onNodeWithText(AutomationCopy.emptyLane).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(abs((help.left + help.right - lane.left - lane.right).value / 2) <= 1f, "the help line is not centred: $help in $lane")
        assertTrue(help.bottom <= lane.top + 84.dp - 1.dp, "the help line covers the dashed line: $help, the line 84 dp under ${lane.top}")
        assertTrue(help.top >= lane.top, "the help line leaves the lane: $help")

        // Where there is no room above the line, at the top of the throw, it stands under it.
        show(volumeLane(curve = null, plain = 6f))
        val under = onNodeWithText(AutomationCopy.emptyLane).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(under.top >= lane.top + 12.dp + 1.dp, "at the top of the throw the help line is not under the dashed line: $under")

        // With its first point the lane has a line of its own and no help.
        show(volumeLane(rise))
        onNodeWithText(AutomationCopy.emptyLane).assertDoesNotExist()
    }

    // ---- A curve ----

    /** Spec FR-014, FR-015: the curve is a 2 dp line in the row's colour through its values, flat before its first point and after its last, at any zoom. */
    @Test
    fun aCurveIsALineInTheRowsColourThroughItsValuesAtAnyZoom() = runComposeUiTest {
        val lane = volumeLane(rise)
        setLane(lane)
        val rest = picture()
        rest.assertLineThroughValues(lane, "at rest at the start")
        // Flat before the first point, from the lane's leading edge on, and after the last to its trailing edge; 2 dp wide.
        rest.assertFlatLineAt(px(CLEAR_OF_LABELS), rest.rowOf(-40f, VolumeScale), "before the first point")
        rest.assertFlatLineAt(xOf(4.0) - px(10.dp), rest.rowOf(-40f, VolumeScale), "just before the first point")
        rest.assertFlatLineAt(xOf(12.0) + px(10.dp), rest.rowOf(-6f, VolumeScale), "just after the last point")
        rest.assertFlatLineAt(rest.width - px(3.dp), rest.rowOf(-6f, VolumeScale), "at the lane's trailing edge")
        // Nothing of the line is grey.
        assertTrue(rest.mostIn(px(CLEAR_OF_LABELS), 0f, rest.width.toFloat(), rest.height.toFloat()) { it.idle() } < BARE, "a played curve shows grey")

        // Closer, and scrolled so that the curve enters and leaves the lane in the middle of a stretch.
        show(lane, SCROLLED)
        assertTrue(xOf(4.0) < 0f && xOf(12.0) > px(WIDTH), "the first and the last point are not out of view")
        val scrolled = picture()
        scrolled.assertLineThroughValues(lane, "scrolled to beat 5 at 48 dp to a beat")
        // The line reaches both edges of the lane.
        val entering = scrolled.rowOf(rise.valueAt(viewport.beatsAt(1.5), VolumeScale), VolumeScale)
        assertNotNull(scrolled.strokeAt(1, entering) { it.row() }, "the line does not reach the lane's leading edge")
        val leaving = scrolled.rowOf(rise.valueAt(viewport.beatsAt(scrolled.width - 1.5), VolumeScale), VolumeScale)
        assertNotNull(scrolled.strokeAt(scrolled.width - 2, leaving) { it.row() }, "the line does not reach the lane's trailing edge")
    }

    /** Spec FR-014: under a volume's curve the tint is closed to the lane's foot; a pan's is closed to the centre's line. */
    @Test
    fun theTintIsClosedToTheFootForAVolumeAndToTheCentresLineForAPan() = runComposeUiTest {
        setLane(volumeLane(rise))
        val image = picture()
        for (beats in listOf(2.0, 6.0, 10.0, 13.5)) {
            val x = xOf(beats)
            val line = image.rowOf(rise.valueAt(Beats(beats), VolumeScale), VolumeScale)
            val under = image.at(x, line + px(8.dp)).row()
            assertTrue(under > TINT_LEAST && under < TINT_MOST, "at beat $beats the tint under the line is $under of the row's colour")
            val foot = image.at(x, image.height - 2f).row()
            assertTrue(foot > TINT_LEAST && foot < TINT_MOST, "at beat $beats the tint does not reach the lane's foot: $foot")
            assertTrue(image.mostIn(x, 0f, x, line - px(6.dp)) { it.row() } < BARE, "at beat $beats there is tint above the line")
        }

        // A pan from 50 right to 50 left: its line lies a quarter of the throw above and under the centre's line.
        val pan = panLane(flat(50f, -50f))
        show(pan)
        val picture = picture()
        val centre = picture.rowOf(0f, PanScale)
        assertTrue(abs(centre - picture.height / 2f) < 1f, "a pan's centre is the middle of the lane, here at $centre of ${picture.height}")
        val right = xOf(2.0)
        val rightLine = picture.rowOf(50f, PanScale)
        assertTrue(abs(rightLine - (px(INSET) + px(36.dp))) < 1f, "50 right lies 36 dp under the top of the throw, here at $rightLine")
        picture.assertFlatLineAt(right, rightLine, "a pan to the right, before its first point")
        picture.assertFlatLineAt(xOf(12.0), picture.rowOf(-50f, PanScale), "a pan to the left, after its last point")
        assertTrue(picture.at(right, (rightLine + centre) / 2).row().let { it > TINT_LEAST && it < TINT_MOST }, "no tint between a pan to the right and the centre's line")
        assertTrue(picture.mostIn(right, 0f, right, rightLine - px(6.dp)) { it.row() } < BARE, "tint above a pan to the right")
        assertTrue(picture.mostIn(right, centre + px(3.dp), right, picture.height.toFloat()) { it.row() } < BARE, "the tint of a pan to the right goes under the centre's line")
        val left = xOf(12.0)
        val leftLine = picture.rowOf(-50f, PanScale)
        assertTrue(picture.at(left, (leftLine + centre) / 2).row().let { it > TINT_LEAST && it < TINT_MOST }, "no tint between the centre's line and a pan to the left")
        assertTrue(picture.mostIn(left, 0f, left, centre - px(3.dp)) { it.row() } < BARE, "the tint of a pan to the left goes above the centre's line")
        assertTrue(picture.mostIn(left, leftLine + px(6.dp), left, picture.height.toFloat()) { it.row() } < BARE, "tint under a pan to the left")
        // The centre's line is the default's reference line.
        assertTrue(picture.mostIn(px(CLEAR_OF_LABELS), centre - 1f, px(CLEAR_OF_LABELS) + px(16.dp), centre + 1f) { it.reference() } >= THIN, "no reference line at a pan's centre")
    }

    /** Spec FR-014: every point in view is a disc 8 dp across in the line's colour. */
    @Test
    fun aPointIsADiscEightDpAcross() = runComposeUiTest {
        // Two points on a level line, so that around a point only the disc is wider than the line.
        val level = flat(-12f, -12f)
        setLane(volumeLane(level))
        val image = picture()
        val row = image.rowOf(-12f, VolumeScale)
        for (beats in listOf(4.0, 10.0)) {
            val x = xOf(beats)
            for (direction in listOf(-1f, 1f)) {
                assertTrue(image.at(x, row + direction * px(3.dp)).row() >= STROKE, "the point at beat $beats is not 3 dp high to one side: no disc")
                assertTrue(image.at(x + direction * px(2.2.dp), row - px(2.2.dp)).row() >= STROKE, "the point at beat $beats is not round: nothing 3 dp from it aslant")
                assertTrue(image.at(x, row + direction * px(5.5.dp)).row() < STROKE, "the point at beat $beats is more than 8 dp across")
                // Beside the point the line is its 2 dp alone.
                assertTrue(image.at(x + direction * px(12.dp), row - px(3.dp)).row() < STROKE, "the line beside the point at beat $beats is as wide as the point")
            }
        }
        // Scrolled, the points are where the view shows them: the one at beat 10 is in view at 48 dp to a beat.
        show(shown.value, SCROLLED)
        val scrolled = picture()
        val x = xOf(10.0)
        assertTrue(x > 0f && x < px(WIDTH), "beat 10 is not in view")
        assertTrue(scrolled.at(x, row - px(3.dp)).row() >= STROKE && scrolled.at(x, row + px(3.dp)).row() >= STROKE, "scrolled, the point at beat 10 is not at its place")
        assertTrue(scrolled.at(x - px(24.dp), row - px(3.dp)).row() < STROKE, "scrolled, a disc stands where no point is")
    }

    /** Spec FR-014, FR-050: a curve that is not played (automation off, or a setting not in use) is grey, with its points and without a tint. */
    @Test
    fun aCurveThatIsNotPlayedIsGreyWithItsPointsAndNoTint() = runComposeUiTest {
        val off = volumeLane(rise.copy(on = false))
        setLane(off)
        val unused = volumeLane(rise).copy(unused = true)
        for ((lane, what) in listOf(off to "a curve whose automation is off", unused to "a curve of a setting not in use")) {
            show(lane)
            val image = picture()
            assertTrue(image.mostIn(0f, 0f, image.width.toFloat(), image.height.toFloat()) { it.row() } < BARE, "$what shows the row's colour, or a tint")
            image.assertLineThroughValues(lane, what) { it.idle() }
            val x = xOf(8.0)
            val row = image.rowOf(-24f, VolumeScale)
            assertTrue(image.at(x, row - px(3.dp)).idle() >= STROKE && image.at(x, row + px(3.dp)).idle() >= STROKE, "$what has no grey point at beat 8")
            // Under the line there is nothing: no tint in any colour.
            val under = image.at(xOf(2.0), image.rowOf(-40f, VolumeScale) + px(8.dp))
            assertTrue(under.idle() < BARE && under.row() < BARE, "$what has a tint under its line: $under")
        }
    }

    // ---- A setting its effect is not using (spec FR-050) ----

    /**
     * A lane on the gain of an equaliser's first band, ±18 dB about 0 dB: on [curve], which by default falls from
     * +6 dB to −6 dB, well under the lane's top. With a [reason] the band is not using its gain, and the lane says so.
     */
    private fun gainLane(curve: AutomationCurve? = flat(6f, -6f), reason: String? = null): LaneUi =
        knobLane(EffectType.ParametricEq, "gain", curve ?: flat(0f, 0f)).copy(curve = curve, on = curve != null, unused = reason != null, unusedReason = reason)

    /** Where the scale's top label ends across a lane that says nothing beside it: the last column of the label's row with anything written in it. */
    private fun PixelMap.topLabelEnd(): Int {
        val rows = px(GAP).toInt()..(px(GAP) + px(LABEL_HEIGHT)).toInt()
        var end = 0
        for (column in 0 until px(CLEAR_OF_LABELS).toInt()) if (rows.any { this[column, it].idle() >= BARE }) end = column
        return end
    }

    /** Spec FR-050: the curve of a setting its effect is not using is kept and drawn as one that is switched off, and one line at the lane's top says why. */
    @Test
    fun aCurveOfASettingNotInUseIsGreyAsOneThatIsOffAndTheLaneSaysWhyAtItsTop() = runComposeUiTest {
        val inUse = gainLane()
        val off = inUse.copy(curve = inUse.curve?.copy(on = false), on = false)
        val cut = gainLane(reason = CUT)
        setLane(off)
        val switchedOff = picture()
        show(cut)
        val image = picture()

        // Grey through its values, with its points, and nothing in the row's colour: no line, no point, no tint.
        assertTrue(image.mostIn(0f, 0f, image.width.toFloat(), image.height.toFloat()) { it.row() } < BARE, "a curve of a setting not in use shows the row's colour, or a tint")
        image.assertLineThroughValues(cut, "a curve of a setting not in use") { it.idle() }
        val x = xOf(4.0)
        val row = image.rowOf(6f, cut.scale)
        assertTrue(image.at(x, row - px(3.dp)).idle() >= STROKE && image.at(x, row + px(3.dp)).idle() >= STROKE, "a curve of a setting not in use has no grey point at beat 4")
        // Under the lane's top row it is, pixel for pixel, the picture of the same curve switched off.
        var differing = 0
        for (scanned in (px(GAP) * 2 + px(LABEL_HEIGHT)).toInt() until image.height) {
            for (column in 0 until image.width) {
                val here = image[column, scanned]
                val there = switchedOff[column, scanned]
                if (abs(here.red - there.red) > BARE || abs(here.green - there.green) > BARE || abs(here.blue - there.blue) > BARE) differing++
            }
        }
        assertEquals(0, differing, "pixels in which a curve that is not in use differs from the same curve switched off")

        // The line that says why: at the lane's top start, on the row of the scale's top label and clear of it.
        val lane = onNodeWithTag(TAG).getUnclippedBoundsInRoot()
        val line = onNodeWithText(CUT).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertInside(line, lane, "the line that says why")
        val labelEnd = switchedOff.topLabelEnd()
        assertTrue(labelEnd > px(GAP), "the case's own ground: no label was found at the lane's top")
        val left = px(line.left - lane.left)
        assertTrue(left > labelEnd, "the line that says why begins at $left pixels, over the scale's top label, which ends at $labelEnd")
        assertTrue(left <= labelEnd + px(BESIDE), "the line that says why begins at $left pixels, not beside the scale's top label, which ends at $labelEnd")
        assertTrue(line.top - lane.top <= GAP + 1.dp, "the line that says why is not at the lane's top: $line in $lane")
        assertTrue(
            image.mostIn(left, px(line.top - lane.top), px(line.right - lane.left), px(line.bottom - lane.top)) { it.idle() } >= INK,
            "nothing is written where the line that says why stands",
        )
        // The scale's own labels stand as ever.
        assertTrue(image.isWritten(GAP, px(GAP)), "the scale's top label has gone")
        assertTrue(image.isWritten(GAP, image.height - px(GAP) - px(LABEL_HEIGHT)), "the scale's foot label has gone")
    }

    /** Spec FR-050: only a setting that is not in use says so; one in use, on or off, has the lane's top to its scale alone. */
    @Test
    fun aSettingInUseShowsNoSuchLine() = runComposeUiTest {
        val inUse = gainLane()
        setLane(inUse)
        onNodeWithText(CUT).assertDoesNotExist()
        val image = picture()
        // Played: in the row's colour, flat before its first point and after its last.
        image.assertFlatLineAt(xOf(2.0), image.rowOf(6f, inUse.scale), "a band's gain in use, before its first point")
        image.assertFlatLineAt(xOf(12.0), image.rowOf(-6f, inUse.scale), "a band's gain in use, after its last point")
        assertTrue(
            image.mostIn(px(CLEAR_OF_LABELS), 0f, image.width.toFloat(), px(GAP) + px(LABEL_HEIGHT)) { it.idle() } < BARE,
            "something is written at the top of a lane whose setting is in use",
        )

        // Switched off it is grey and still in use.
        show(inUse.copy(curve = inUse.curve?.copy(on = false), on = false))
        onNodeWithText(CUT).assertDoesNotExist()

        // The line comes when the band becomes a cut and goes when it is a bell again.
        show(gainLane(reason = CUT))
        onNodeWithText(CUT).assertIsDisplayed()
        show(inUse)
        onNodeWithText(CUT).assertDoesNotExist()
    }

    /** The line that says why is words alone: a touch on it is the lane's, as if the words were not there. */
    @Test
    fun theLineThatSaysWhyTakesNoTouch() = runComposeUiTest {
        val added = mutableListOf<Pair<AutomationTarget, Beats>>()
        callbacks = AutomationCallbacks.None.copy(onAddPoint = { target, beats -> added += target to beats })
        // The gain at the top of its travel from the project's start on: its line passes under the words.
        val top = gainLane(curveOf(AutomationPoint(Beats(0.0), 18f), AutomationPoint(Beats(14.0), 18f)))
        val cut = top.copy(unused = true, unusedReason = CUT)
        setLane(cut)
        val lane = onNodeWithTag(TAG).getUnclippedBoundsInRoot()
        val line = onNodeWithText(CUT).assertIsDisplayed().getUnclippedBoundsInRoot()
        val x = px((line.left + line.right) / 2 - lane.left)
        val y = px((line.top + line.bottom) / 2 - lane.top)
        assertTrue(
            abs(y - px(INSET)) < px(REACH) && abs(x - xOf(0.0)) > px(REACH) && abs(x - xOf(14.0)) > px(REACH),
            "the case's own ground: the words' middle ($x, $y) is not on the line and away from its points",
        )

        onNodeWithTag(TAG).performTouchInput { click(Offset(x, y)) }
        waitForIdle()
        assertEquals(1, added.size, "a tap on the words, which lie on the line")
        assertEquals(cut.target, added[0].first)
        assertTrue(abs(added[0].second.value - viewport.beatsAt(x.toDouble()).value) * viewport.devicePixelsPerBeat <= 1.0, "the point is added at beat ${added[0].second.value}, not under the tap")

        // The same tap on the lane without the words adds the same point.
        show(top)
        onNodeWithText(CUT).assertDoesNotExist()
        onNodeWithTag(TAG).performTouchInput { click(Offset(x, y)) }
        waitForIdle()
        assertEquals(2, added.size, "a tap at the same place on the lane that says nothing")
        assertEquals(added[0], added[1], "the words changed what a tap on them adds")
    }

    /** Spec FR-059 beside FR-050: a setting that is not in use and has no curve shows both lines, the help line clear of the one that says why. */
    @Test
    fun theHelpLineKeepsClearOfTheLineThatSaysWhy() = runComposeUiTest {
        // The gain rests at the top of its travel: the dashed line lies at the lane's top, where the help line stands under it.
        setLane(gainLane(curve = null, reason = CUT).copy(plain = 18f))
        val lane = onNodeWithTag(TAG).getUnclippedBoundsInRoot()
        val line = onNodeWithText(CUT).assertIsDisplayed().getUnclippedBoundsInRoot()
        val help = onNodeWithText(AutomationCopy.emptyLane).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(help.left < line.right && line.left < help.right, "the case's own ground: the two lines share no column: $help and $line")
        assertTrue(help.top >= line.bottom, "the help line ($help) lies over the line that says why ($line)")
        assertInside(help, lane, "the help line")

        // In use, the help line stands under the dashed line as ever.
        show(gainLane(curve = null).copy(plain = 18f))
        val alone = onNodeWithText(AutomationCopy.emptyLane).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(alone.top >= lane.top + INSET + 1.dp && alone.top <= help.top, "the help line of a setting in use is not under its dashed line: $alone")
    }

    // ---- Other scales ----

    /** Spec FR-013: an effect's Mix runs from 0 % at the foot to 100 % at the top in equal parts, labelled in per cent. */
    @Test
    fun aLaneOnAnEffectsMixRunsFromNoneToAllInEqualParts() = runComposeUiTest {
        val mix = knobLane(EffectType.Reverb, "mix", flat(0.5f, 1f))
        setLane(mix)
        assertEquals(LaneScaleTexts(top = "100 %", bottom = "0 %", default = "25 %"), mix.scale.laneTexts(), "a reverb's Mix is labelled in per cent")
        val image = picture()
        image.assertFlatLineAt(xOf(2.0), image.height / 2f, "50 % is the middle of the lane")
        image.assertFlatLineAt(xOf(12.0), px(INSET), "100 % is the top of the travel, 12 dp under the lane's top")
        image.assertLineThroughValues(mix, "a Mix")
        // The default, 25 %, has its line a quarter of the travel above the foot, and its label above that line.
        val default = image.height - px(INSET) - (image.height - 2 * px(INSET)) / 4f
        assertTrue(image.mostIn(px(CLEAR_OF_LABELS), default - 1f, px(CLEAR_OF_LABELS) + px(16.dp), default + 1f) { it.reference() } >= THIN, "no reference line at a Mix's default")
        assertTrue(image.isWritten(GAP, default - px(GAP) - px(LABEL_HEIGHT)), "nothing is written above a Mix's default")

        show(knobLane(EffectType.Reverb, "mix", flat(0f, 0.25f)))
        val low = picture()
        low.assertFlatLineAt(xOf(2.0), low.height - px(INSET), "0 % is the foot of the travel, 12 dp above the lane's foot")
        low.assertFlatLineAt(xOf(12.0), default, "25 % lies on the default's line")

        // A Mix whose default is the top has the top's label and none of its own.
        val distortion = knobLane(EffectType.Distortion, "mix", flat(0.5f, 1f))
        assertNull(distortion.scale.laneTexts().default, "a default at the top of the scale has a label of its own")
    }

    /** Spec FR-013: a frequency lies by its logarithmic law, every decade the same height, labelled in hertz. */
    @Test
    fun aLaneOnAFrequencyLiesByItsLogarithmicLaw() = runComposeUiTest {
        // An equaliser band's frequency, 20 Hz to 20 kHz: three decades, so 200 Hz and 2 kHz lie a third and two thirds up.
        val frequency = knobLane(EffectType.ParametricEq, "frequency", flat(200f, 2000f))
        setLane(frequency)
        val texts = frequency.scale.laneTexts()
        assertEquals(LaneScaleTexts(top = "20 kHz", bottom = "20 Hz", default = "100 Hz"), texts, "the first band's frequency is labelled in hertz")
        val image = picture()
        val travel = image.height - 2 * px(INSET)
        image.assertFlatLineAt(xOf(2.0), image.height - px(INSET) - travel / 3f, "200 Hz is a third of the way up")
        image.assertFlatLineAt(xOf(12.0), image.height - px(INSET) - travel * 2f / 3f, "2 kHz is two thirds of the way up")
        image.assertLineThroughValues(frequency, "a frequency")
        // Half way between the two points in time the line is half way between them in height: at their geometric middle, 632 Hz.
        val middle = image.strokeAt(xOf(7.0).toInt(), image.height / 2f) { it.row() }
        assertNotNull(middle, "no line half way between 200 Hz and 2 kHz")
        assertTrue(abs(middle.first - image.height / 2f) <= LINE_TOLERANCE + 0.5f, "half way between 200 Hz and 2 kHz the line is at row ${middle.first}, the middle is ${image.height / 2f}")
    }

    /** Spec FR-013: the highest and the lowest value lie 12 dp inside the lane's top and foot, so a point there is whole and can be held. */
    @Test
    fun theEndsOfTheTravelLieTwelveDpInsideTheLane() = runComposeUiTest {
        setLane(volumeLane(flat(6f, Float.NEGATIVE_INFINITY)))
        val image = picture()
        assertEquals(px(HEIGHT).roundToInt(), image.height, "the lane's picture is the lane")
        image.assertFlatLineAt(xOf(2.0), px(12.dp), "the top of the fader's throw")
        image.assertFlatLineAt(xOf(12.0), image.height - px(12.dp), "silence")
        // The points at the two ends are whole discs inside the lane.
        assertTrue(image.at(xOf(4.0), px(12.dp) - px(3.dp)).row() >= STROKE, "the point at the top of the throw is cut off")
        assertTrue(image.at(xOf(10.0), image.height - px(12.dp) + px(3.dp)).row() >= STROKE, "the point at silence is cut off")
        assertTrue(image.mostIn(0f, 0f, image.width.toFloat(), px(6.dp)) { it.row() } < BARE, "the line reaches the lane's top edge")
    }

    // ---- The selected point ----

    /** Spec FR-022, FR-023: the selected point is the toolkit's handle at its marked size, with its value and its place in a readout above it and a guide line from the lane's top. */
    @Test
    fun theSelectedPointIsAHandleWithItsReadoutAndAGuideLine() = runComposeUiTest {
        // Silence at beat 12: bar 4, beat 1 in four-four.
        val fall = curveOf(AutomationPoint(Beats(4.0), -12f), AutomationPoint(Beats(12.0), Float.NEGATIVE_INFINITY))
        setLane(volumeLane(fall))
        onNodeWithTag(READOUT).assertDoesNotExist()
        val plain = picture()
        // Looked for where they would be, in the columns of the two points: at the lane's leading edge the tint lies
        // over the scale's labels and gives a mixed colour that is none of these.
        for (beat in listOf(4.0, 12.0)) {
            val left = xOf(beat) - px(14.dp)
            val right = xOf(beat) + px(14.dp)
            assertTrue(plain.mostIn(left, 0f, right, plain.height.toFloat()) { it.rim() } < BARE, "a handle is drawn at beat $beat with no point selected")
            assertTrue(plain.mostIn(left, 0f, right, plain.height.toFloat()) { it.guide() } < THIN, "a guide line is drawn at beat $beat with no point selected")
        }

        show(volumeLane(fall, selection = 1))
        onNodeWithTag(READOUT).assertTextEquals("−∞ · 4.1")
        val image = picture()
        val x = xOf(12.0)
        val y = image.rowOf(0f)
        // The handle: a white centre 9 dp around, the rim from there to 12 dp, nothing of it beyond.
        val centre = image.at(x, y)
        assertTrue(centre.red > 0.8f && centre.green > 0.8f && centre.blue > 0.8f, "the selected point's centre is $centre, not the handle's")
        for (direction in listOf(-1f, 1f)) {
            assertTrue(image.at(x + direction * px(10.5.dp), y).rim() >= STROKE, "no rim 10.5 dp beside the selected point: it is not at the handle's marked size")
            assertTrue(image.at(x + direction * px(7.dp), y).rim() < BARE, "the rim is wider than 3 dp")
            assertTrue(image.most(x + direction * px(14.5.dp), y, reach = 0) { it.rim() } < BARE, "the handle is wider than 24 dp")
        }
        assertTrue(image.at(x, y - px(10.5.dp)).rim() >= STROKE, "no rim above the selected point")
        // The point that is not selected stays a disc in the row's colour.
        val other = Pair(xOf(4.0), image.rowOf(-12f, VolumeScale))
        assertTrue(image.most(other.first, other.second, reach = px(14.dp).roundToInt()) { it.rim() } < BARE, "the point that is not selected is drawn as a handle")
        assertTrue(image.at(other.first, other.second - px(3.dp)).row() >= STROKE, "the point that is not selected is no disc")

        // The readout stands above the point, clear of the handle and of the finger under it, inside the lane.
        val lane = onNodeWithTag(TAG).getUnclippedBoundsInRoot()
        val readout = onNodeWithTag(READOUT).assertIsDisplayed().getUnclippedBoundsInRoot()
        val pointX = lane.left + (x / pixelDensity.density).dp
        val pointY = lane.top + (y / pixelDensity.density).dp
        assertTrue(readout.bottom <= pointY - 12.dp, "the readout is not above the selected point's handle: $readout, the point at $pointX, $pointY")
        assertTrue(readout.left <= pointX && readout.right >= pointX, "the readout above the point is not over it: $readout, the point at $pointX")
        assertInside(readout, lane, "the readout")

        // The guide line: one line's width, from the lane's top down to the handle, seen above the readout and under it.
        val betweenReadoutAndHandle = y - px(12.dp) - (y - px(12.dp) - px(readout.bottom - lane.top)) / 2
        for ((row, where) in listOf(px(2.dp) to "at the lane's top", betweenReadoutAndHandle to "between the readout and the handle")) {
            assertTrue(image.most(x, row, reach = 1) { it.guide() } >= THIN, "no guide line $where")
            assertTrue(image.most(x - px(8.dp), row, reach = 1) { it.guide() } < BARE && image.most(x + px(8.dp), row, reach = 1) { it.guide() } < BARE, "the guide line $where is wider than a line")
        }
    }

    /** Spec FR-023: by a point at the top of the lane the readout stands beside it, never under it, where the finger is. */
    @Test
    fun theReadoutOfAPointAtTheTopStandsBesideItNeverUnderIt() = runComposeUiTest {
        val peak = curveOf(AutomationPoint(Beats(4.0), -12f), AutomationPoint(Beats(7.0), 6f), AutomationPoint(Beats(12.0), -12f))
        setLane(volumeLane(peak, selection = 1))
        onNodeWithTag(READOUT).assertTextEquals("+6.0dB · 2.4")
        val lane = onNodeWithTag(TAG).getUnclippedBoundsInRoot()
        val readout = onNodeWithTag(READOUT).assertIsDisplayed().getUnclippedBoundsInRoot()
        val pointX = lane.left + (xOf(7.0) / pixelDensity.density).dp
        val pointY = lane.top + 12.dp
        assertInside(readout, lane, "the readout of a point at the top")
        assertTrue(readout.left >= pointX + 12.dp || readout.right <= pointX - 12.dp, "the readout of a point at the top is not beside its handle: $readout, the point at $pointX, $pointY")
        // The guide line ends at the point: nothing of it under the handle.
        val image = picture()
        assertTrue(image.at(xOf(7.0) + px(10.5.dp), px(12.dp)).rim() >= STROKE, "the point at the top is not drawn as a handle")
        // In the point's own column: elsewhere the tint lies over the default's line, a mixed colour that is no guide line.
        val column = xOf(7.0)
        assertTrue(image.mostIn(column - 1f, px(12.dp) + px(13.dp), column + 1f, image.height.toFloat()) { it.guide() } < THIN, "the guide line goes on under the point")

        // Scrolled so that the point is out of view, there is no readout.
        show(shown.value, View(dpPerBeat = 48.0, scrollBeats = 9.0))
        assertTrue(xOf(7.0) < 0f, "beat 7 is still in view")
        onNodeWithTag(READOUT).assertDoesNotExist()
        // And back in view it stands by its point again.
        show(shown.value, REST)
        onNodeWithTag(READOUT).assertIsDisplayed()
    }

    /**
     * Spec FR-023: wherever the selected point stands, at the lane's top, at its foot and at its leading and trailing
     * edges, its readout lies inside the lane and clear of the finger that holds the point (44 dp around the point and
     * everything under that), and the guide line runs from the point all the way up to the lane's top, toward the ruler.
     */
    @Test
    fun theReadoutIsClearOfTheFingerAndTheGuideLineReachesTheTopWhereverThePointStands() = runComposeUiTest {
        // +6 dB is the top of the fader's travel and silence its foot; beat 0 stands at the end of the lead-in, 24 dp
        // from the leading edge, and beat 14.5 stands 6 dp from the trailing one.
        val places = listOf(
            "at the top" to AutomationPoint(Beats(7.0), 6f),
            "just under the top" to AutomationPoint(Beats(7.0), 3f),
            "at the foot" to AutomationPoint(Beats(7.0), Float.NEGATIVE_INFINITY),
            "at the leading edge" to AutomationPoint(Beats(0.0), -12f),
            "at the trailing edge" to AutomationPoint(Beats(14.5), -12f),
            "at the top by the leading edge" to AutomationPoint(Beats(0.0), 6f),
            "at the top by the trailing edge" to AutomationPoint(Beats(14.5), 6f),
            "at the foot by the trailing edge" to AutomationPoint(Beats(14.5), Float.NEGATIVE_INFINITY),
        )
        setLane(volumeLane(curveOf(places[0].second), selection = 0))
        for ((where, point) in places) {
            show(volumeLane(curveOf(point), selection = 0))
            val lane = onNodeWithTag(TAG).getUnclippedBoundsInRoot()
            val readout = onNodeWithTag(READOUT).assertIsDisplayed().getUnclippedBoundsInRoot()
            val image = picture()
            val x = xOf(point.beats.value)
            val y = image.rowOf(point.value, VolumeScale)
            val pointX = lane.left + (x / pixelDensity.density).dp
            val pointY = lane.top + (y / pixelDensity.density).dp
            assertInside(readout, lane, "the readout of a point $where")
            val beside = readout.right <= pointX - FINGER / 2 || readout.left >= pointX + FINGER / 2
            assertTrue(beside || readout.bottom <= pointY - FINGER / 2, "the readout of a point $where lies under the finger: $readout, the point at $pointX, $pointY")

            // The guide line, every 6 dp from the lane's top down to the handle, wherever the readout does not stand over it.
            val over = readout.left <= pointX && readout.right >= pointX
            var row = px(2.dp)
            while (row < y - px(14.dp)) {
                val hidden = over && row >= px(readout.top - lane.top) - 2f && row <= px(readout.bottom - lane.top) + 2f
                if (!hidden) assertTrue(image.most(x, row, reach = 1) { it.guide() } >= THIN, "no guide line ${row / pixelDensity.density} dp under the lane's top by a point $where")
                row += px(6.dp)
            }
        }
    }

    /**
     * Spec FR-023, "above it or at the lane's top, never under it": where a lane is too narrow for the readout to stand
     * clear beside a point at its top, the readout lies at the lane's top, by the point, and never under the point,
     * where the finger and the hand are.
     */
    @Test
    fun theReadoutOfAPointAtTheTopOfANarrowLaneLiesAtTheLanesTopNeverUnderThePoint() = runComposeUiTest {
        // 120 dp across, the point in the middle: beside it the readout would lie over the point from either side.
        laneWidth.value = 120.dp
        setLane(volumeLane(curveOf(AutomationPoint(Beats(1.75), 6f)), selection = 0))
        val lane = onNodeWithTag(TAG).getUnclippedBoundsInRoot()
        val readout = onNodeWithTag(READOUT).assertIsDisplayed().getUnclippedBoundsInRoot()
        val pointY = lane.top + INSET
        assertInside(readout, lane, "the readout of a point at the top of a narrow lane")
        // At the lane's top, which is above the point's row ($INSET in): it lies over the point there and begins above it,
        // where the finger, which comes from below, does not cover it.
        assertTrue(readout.top - lane.top < 1.dp, "the readout of a point at the top of a narrow lane is not at the lane's top: $readout in $lane")
        assertTrue(readout.top < pointY, "the case's own ground: the point's row at $pointY lies under the lane's top")
    }

    // ---- A stretch that is being written (spec FR-035) ----

    /**
     * The samples a test says a pass has taken, and how often the lane asked for them. Once a lane is on show the
     * samples are changed on the UI thread (`runOnUiThread`): the draw phase reads them there, and on a device the test
     * runs on a thread of its own.
     */
    private class ScriptedStretch : WritingSource {
        val samples = mutableListOf<Pair<Double, Float>>()
        var asked = 0
            private set

        override fun count(frameNanos: Long): Int {
            asked++
            return samples.size
        }

        override fun beatsAt(index: Int): Double = samples[index].first

        override fun travelAt(index: Int): Float = samples[index].second
    }

    /** A scale that counts how often a travel is asked of it: once each time a lane without a curve composes, and when its line is written anew. */
    private class CountingScale(private val scale: SettingScale) : SettingScale by scale {
        var travels = 0
            private set

        override fun travelOf(value: Float): Float {
            travels++
            return scale.travelOf(value)
        }
    }

    private fun ComposeUiTest.frames(count: Int) = repeat(count) { mainClock.advanceTimeByFrame() }

    /**
     * The first pass on a setting: its lane shows the dashed line of its value, and the hand's moves grow over it in
     * the record colour, a frame at a time. The lane asks its source at every frame and composes nothing for it.
     */
    @Test
    fun aStretchThatIsBeingWrittenGrowsInTheRecordColourWithoutAComposition() = runComposeUiTest {
        val scale = CountingScale(VolumeScale)
        val source = ScriptedStretch()
        val held = VolumeScale.travelOf(-24f)
        source.samples += 4.0 to held
        source.samples += 5.0 to held
        stretch = source
        mainClock.autoAdvance = false
        setLane(volumeLane(null).copy(scale = scale, armed = true))
        mainClock.autoAdvance = false
        frames(2)
        var image = picture()
        val row = image.rowOf(held)
        image.assertFlatLineAt(xOf(4.5), row, "the stretch from beat 4 to beat 5") { it.record() }
        assertTrue(image.mostIn(xOf(5.0) + px(3.dp), 0f, image.width.toFloat(), image.height.toFloat()) { it.record() } < BARE, "the stretch runs on beyond its last sample")
        assertTrue(image.mostIn(0f, 0f, xOf(4.0) - px(3.dp), image.height.toFloat()) { it.record() } < BARE, "the stretch begins before its first sample")
        // The line of the setting's value is still there, dashed and grey, where the stretch is not.
        assertTrue(image.most(xOf(11.0), image.rowOf(-12f, VolumeScale), reach = px(6.dp).roundToInt()) { it.idle() } >= THIN, "the setting's own line is gone")

        // The hand moves on: a sample a frame, a quarter of a beat on and a little higher each time.
        val asked = source.asked
        val travels = scale.travels
        repeat(GROWN_FRAMES) { step ->
            runOnUiThread { source.samples += 5.25 + step * 0.25 to VolumeScale.travelOf(-24f + (step + 1)) }
            frames(1)
        }
        // Read in the draw phase, which follows the frame that asked for it: the last frame's may be still to come.
        assertTrue(source.asked >= asked + GROWN_FRAMES - 1, "the lane did not ask its source at every frame: ${source.asked - asked} times in $GROWN_FRAMES frames")
        assertEquals(travels, scale.travels, "the growing stretch composed the lane or wrote its line again")
        frames(1)
        image = picture()
        val last = source.samples.last()
        // Half way along the last quarter beat the line lies half way between its two samples.
        val before = source.samples[source.samples.size - 2]
        val middle = (image.rowOf(before.second) + image.rowOf(last.second)) / 2
        val stroke = assertNotNull(image.strokeAt(xOf((before.first + last.first) / 2).toInt(), middle) { it.record() }, "the stretch has not grown to beat ${last.first}")
        assertTrue(abs(stroke.first - middle) <= LINE_TOLERANCE + 0.5f, "the grown stretch is at row ${stroke.first}, its samples say $middle")
        assertTrue(image.mostIn(xOf(last.first) + px(3.dp), 0f, image.width.toFloat(), image.height.toFloat()) { it.record() } < BARE, "the stretch runs on beyond the hand")
    }

    /** Spec FR-035: the part of a played curve that the stretch replaces is drawn as a curve that is kept and not played, and the rest as ever. */
    @Test
    fun thePartOfTheCurveUnderTheStretchIsGreyAndTheRestKeepsTheRowsColour() = runComposeUiTest {
        val source = ScriptedStretch()
        val held = VolumeScale.travelOf(-3f)
        source.samples += 6.0 to held
        source.samples += 10.0 to held
        stretch = source
        val lane = volumeLane(rise).copy(armed = true)
        mainClock.autoAdvance = false
        setLane(lane)
        mainClock.autoAdvance = false
        frames(2)
        val image = picture()
        fun rowAt(beats: Double) = image.rowOf(rise.valueAt(Beats(beats), VolumeScale), VolumeScale)
        fun lineAt(beats: Double, share: (Color) -> Float) = image.strokeAt(xOf(beats).toInt(), rowAt(beats), share)

        image.assertFlatLineAt(xOf(7.0), image.rowOf(held), "the stretch from beat 6 to beat 10") { it.record() }
        // Before the stretch and after it the curve is the row's, with its tint under it.
        for (beats in listOf(5.0, 11.0)) {
            assertNotNull(lineAt(beats) { it.row() }, "at beat $beats, outside the stretch, the curve is not in the row's colour")
            assertTrue(image.at(xOf(beats), rowAt(beats) + px(8.dp)).row() >= TINT_LEAST, "at beat $beats the tint under the curve is gone")
        }
        // Under the stretch it is grey, without a tint, and so is the point there.
        for (beats in listOf(7.0, 9.0)) {
            assertNotNull(lineAt(beats) { it.idle() }, "at beat $beats, under the stretch, the old curve is not grey")
            assertTrue(image.mostIn(xOf(beats) - 1f, rowAt(beats) - px(3.dp), xOf(beats) + 1f, image.height.toFloat()) { it.row() } < BARE, "at beat $beats the replaced curve keeps the row's colour or its tint")
        }
        val point = image.rowOf(-24f, VolumeScale)
        assertTrue(image.at(xOf(8.0), point - px(3.dp)).idle() >= STROKE && image.at(xOf(8.0), point + px(3.dp)).idle() >= STROKE, "the point under the stretch is not grey")
        assertTrue(image.at(xOf(4.0), image.rowOf(-40f, VolumeScale) - px(3.dp)).row() >= STROKE, "the point before the stretch lost the row's colour")

        // Nothing is being written any more: the whole curve is the row's again.
        runOnUiThread { source.samples.clear() }
        frames(2)
        val after = picture()
        assertNotNull(after.strokeAt(xOf(7.0).toInt(), rowAt(7.0)) { it.row() }, "with no stretch the curve at beat 7 is not the row's")
        assertTrue(after.mostIn(0f, 0f, after.width.toFloat(), after.height.toFloat()) { it.record() } < BARE, "a stretch is still drawn")
    }

    /** A stretch that began before the view and runs past it is drawn across the lane, cut at its edges. */
    @Test
    fun aStretchLongerThanTheViewCrossesTheLane() = runComposeUiTest {
        val source = ScriptedStretch()
        val held = VolumeScale.travelOf(-3f)
        for (step in 0..80) source.samples += step * 0.5 to held
        stretch = source
        mainClock.autoAdvance = false
        setLane(volumeLane(null).copy(armed = true), at = SCROLLED)
        mainClock.autoAdvance = false
        frames(2)
        val image = picture()
        val row = image.rowOf(held)
        for (x in listOf(px(2.dp), px(WIDTH) / 2, px(WIDTH) - px(2.dp))) image.assertFlatLineAt(x, row, "the stretch at $x pixels across the lane") { it.record() }
    }

    // ---- What the lane is called ----

    /** Contracts/automation-ui.md §7: the lane is one node with its row's tag, named by its row, its setting, its points and its state. */
    @Test
    fun theLaneCarriesItsTagAndItsName() = runComposeUiTest {
        setLane(volumeLane(rise), row = 3)
        onNodeWithTag(AutomationTestTags.lane(3)).assertContentDescriptionEquals(AutomationCopy.lane(row = "Track 1", setting = AutomationCopy.volume, points = 3, on = true, unused = false))
        show(volumeLane(rise.copy(on = false)))
        onNodeWithTag(AutomationTestTags.lane(3)).assertContentDescriptionEquals(AutomationCopy.lane(row = "Track 1", setting = AutomationCopy.volume, points = 3, on = false, unused = false))
        show(volumeLane(curve = null))
        onNodeWithTag(AutomationTestTags.lane(3)).assertContentDescriptionEquals(AutomationCopy.lane(row = "Track 1", setting = AutomationCopy.volume, points = 0, on = false, unused = false))
        // The master's lane has the master's tag, whatever its row's place.
        val swell = curveOf(AutomationPoint(Beats(4.0), 20f), AutomationPoint(Beats(8.0), 60f), AutomationPoint(Beats(12.0), 90f))
        show(LaneUi(owner = RackTarget.Master, target = AutomationTarget.MasterVolume, title = AutomationCopy.masterVolume, ownerName = "Master", curve = swell, scale = MasterVolumeScale, plain = 80f, on = true))
        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertContentDescriptionEquals(AutomationCopy.lane(row = "Master", setting = AutomationCopy.masterVolume, points = 3, on = true, unused = false))
        onNodeWithTag(AutomationTestTags.lane(3)).assertDoesNotExist()
    }

    private fun assertInside(inner: DpRect, outer: DpRect, what: String) {
        assertTrue(
            inner.left >= outer.left && inner.right <= outer.right && inner.top >= outer.top && inner.bottom <= outer.bottom,
            "$what leaves the lane: $inner in $outer",
        )
    }

    private companion object {
        const val ROW = 0

        /** The frames a stretch grows over: enough to tell a lane that follows each frame from one that does not. */
        const val GROWN_FRAMES = 12
        val TAG = AutomationTestTags.lane(ROW)
        val READOUT = "$TAG.readout"

        /** A finger's width on the lane: the touch target's 44 dp. */
        val FINGER = 44.dp

        /** A phone's width less its margins, and a lane's height in the strip layout. */
        val WIDTH = 320.dp
        val HEIGHT = 168.dp
        val INSET = 12.dp
        val LEAD_IN = 24.dp
        val REST = View(dpPerBeat = 20.0)
        val SCROLLED = View(dpPerBeat = 48.0, scrollBeats = 5.0)

        /** The stand-ins for the lane's tokens. */
        val GROUND = Color(0xFF000000)
        val ROW_COLOUR = Color(0xFF00FF00)
        val IDLE = Color(0xFF0000FF)
        val REFERENCE = Color(0xFFFF0000)
        val GUIDE = Color(0xFFFFFF00)
        val RIM = Color(0xFF00FFFF)
        val RECORD = Color(0xFFFF00FF)
        val LaneColors = DawColors.Default.copy(
            record = RECORD,
            trackTints = List(DawColors.Default.trackTints.size) { ROW_COLOUR },
            gridOverlayFaint = Color(0x1F0000FF),
            lavenderPrimary = RIM,
            clipGlow = Color.Transparent,
        )

        /** The share of a pixel a 2 dp stroke or a disc covers where it passes, and a one-pixel line's wherever its pixel falls. */
        const val STROKE = 0.5f
        const val THIN = 0.3f

        /** Less of a colour than this is none of it; text has at least [INK] of its colour in some pixel. */
        const val BARE = 0.03f
        const val INK = 0.4f

        /** The tint is the row's colour at 12 %. */
        const val TINT_LEAST = 0.06f
        const val TINT_MOST = 0.2f

        /**
         * How far the middle of a line read from the picture may be from its value's row: the half pixel of the
         * contract, and a quarter for the picture's own sampling, which places an edge to a quarter of a pixel.
         */
        const val LINE_TOLERANCE = 0.75f

        /** Above and under a line's expected row, what is read as its column: wider than a 2 dp stroke at any slope here. */
        val STROKE_WINDOW = 5.dp

        /** The labels stand 4 dp from the lane's leading edge and from what they stand by; a line of them is at most 18 dp high, and the widest ends before 60 dp. */
        val GAP = 4.dp
        val LABEL_HEIGHT = 18.dp
        val LABEL_WIDTH = 44.dp
        val CLEAR_OF_LABELS = 64.dp

        /** Why a cut band's gain is not in use, as the lane says it. */
        const val CUT = "Not in use: this band is a cut"

        /** How far after the scale's top label the line that says why begins at the most. */
        val BESIDE = 16.dp

        /** How near a touch counts as on the line or on a point (`spacing.automationReach`). */
        val REACH = 22.dp
    }
}
