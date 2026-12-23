package audio.tembra.ui.automation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.EffectSettingScale
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.project.Beats
import audio.tembra.core.project.FaderTaper
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.Track
import audio.tembra.core.project.TrackId
import audio.tembra.engine.MixSnapshot
import audio.tembra.engine.TransportSnapshot
import audio.tembra.ui.designsystem.Fader
import audio.tembra.ui.designsystem.FaderDefaults
import audio.tembra.ui.designsystem.FaderScale
import audio.tembra.ui.designsystem.Knob
import audio.tembra.ui.designsystem.KnobDefaults
import audio.tembra.ui.designsystem.PanKnob
import audio.tembra.ui.designsystem.averageColorAt
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.designsystem.isCloserTo
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.effects.KnobField
import audio.tembra.ui.mixer.MeterFeed
import audio.tembra.ui.mixer.MixerLevelMirror
import audio.tembra.ui.mixer.MixerStrip
import audio.tembra.ui.mixer.MixerTestTags
import audio.tembra.ui.mixer.StripForm
import audio.tembra.ui.mixer.StripUi
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.session.LiveReadout
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.timeline.components.GainReadout
import audio.tembra.ui.timeline.components.GainReadoutText
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf

/**
 * The controls of a setting that follows a curve (feature 015, contracts/automation-ui.md §10; spec FR-039, FR-040;
 * T050), under a frozen clock stepped frame by frame: with a source a [Fader]'s handle and a [GainReadout]'s text are
 * drawn from `live.read(frameNanos)`, the transport's script behind it, and nothing composes again between frames (a
 * counter on the control's own modifier says so); the readout's text is made again only when its last shown digit
 * changes; a drag starts from the value on show; without a source a control is what it was before this feature. A
 * mixer strip hands its fader the source only while the project plays, and says its mark after its value.
 * `Modifier.automationMark` draws a filled dot for a curve that is on, a ring for one that is off and nothing without
 * a curve, in the corner of what it is put on, and changes no bounds.
 */
@OptIn(ExperimentalTestApi::class)
class LiveControlTest {

    private val offered = mutableListOf<Float>()
    private val gains = mutableListOf<GainDb>()
    private var settled = 0
    private var pixelDensity: Density = Density(1f)
    private var slopPx = 0f
    private var ground = Color.Unspecified
    private var handleLine = Color.Unspecified

    /** Where the script has the listener, in beats; a test moves it between frames. */
    private var beats = 0.0
    private val transport = ScriptedTransportTelemetry {
        TransportSnapshot().apply {
            playing = true
            positionBeats = beats
            sampleRate = 48000
        }
    }

    /** The value of [curve] at the audible place the transport's script gives a frame: what the session hands a control. */
    private fun live(curve: (beats: Double) -> Float): LiveValue {
        val snapshot = TransportSnapshot()
        return LiveValue { frameNanos ->
            transport.read(frameNanos, snapshot)
            curve(snapshot.positionBeats)
        }
    }

    /**
     * A size that counts how often a chain is built on it. A control builds its chain on its caller's modifier each
     * time it composes, so [chains] tells how often it composed: what a test needs to say that a playing frame draws
     * and does not compose.
     */
    private class CountingSize(private val width: Dp, private val height: Dp) : LayoutModifier {
        var chains = 0
            private set

        override infix fun then(other: Modifier): Modifier {
            chains++
            return super.then(other)
        }

        override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
            val placeable = measurable.measure(Constraints.fixed(width.roundToPx(), height.roundToPx()))
            return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
    }

    private fun ComposeUiTest.frames(count: Int) = repeat(count) { mainClock.advanceTimeByFrame() }

    /** The part of the pixels in which two captures differ by more than a rounding; all of them when their sizes differ. */
    private fun ImageBitmap.differenceFrom(other: ImageBitmap): Float {
        if (width != other.width || height != other.height) return 1f
        val mine = toPixelMap()
        val theirs = other.toPixelMap()
        var differing = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (mine[x, y].distanceTo(theirs[x, y]) > PIXEL_TOLERANCE) differing++
            }
        }
        return differing.toFloat() / (width * height)
    }

    // --- The fader (FR-040) -------------------------------------------------------------------------------------------

    private val faderSize = CountingSize(FaderDefaults.HandleWidth, FADER_HEIGHT)

    /** A fader whose composed value stays [composed], so that where its handle stands tells the source from the composition. */
    private fun ComposeUiTest.setFader(composed: Float, live: LiveValue?) {
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                slopPx = LocalViewConfiguration.current.touchSlop
                ground = TembraTheme.colors.surface
                handleLine = TembraTheme.colors.onSurface
                Box(Modifier.background(ground)) {
                    Fader(
                        value = composed,
                        onValue = { offered += it },
                        onSettled = { settled++ },
                        description = "Drums, gain",
                        readout = FaderScale.Gain.gainOf(composed).readout,
                        modifier = faderSize,
                        testTag = FADER,
                        live = live,
                    )
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /**
     * True when the handle of the fader tagged [tag] stands where [db] lies on the taper: the line through the
     * handle's middle is drawn there, beside the rail, where nothing else of a fader is light.
     */
    private fun ComposeUiTest.handleAt(db: Float, tag: String = FADER): Boolean {
        val node = onNodeWithTag(tag)
        val bounds = node.getUnclippedBoundsInRoot()
        val centre = FaderDefaults.HandleHeight / 2 + (bounds.height - FaderDefaults.HandleHeight) * (1f - FaderScale.Gain.throwOf(db))
        val at = DpOffset(bounds.left + FaderDefaults.HandleWidth * HANDLE_LINE_AT, bounds.top + centre)
        return node.averageColorAt(node.captureToImage(), at, pixelDensity, radius = 0).isCloserTo(handleLine, ground)
    }

    @Test
    fun whilePlayingTheFadersHandleIsDrawnFromItsSourceWithoutComposingAgain() = runComposeUiTest {
        // A fade of 3 dB a beat from unity; the composed value stands far below it.
        val fade = { at: Double -> -3f * at.toFloat() }
        setFader(composed = FAR_DB, live = live(fade))
        frames(2)
        assertTrue(handleAt(0f), "the handle does not stand at the source's value")
        assertFalse(handleAt(FAR_DB), "the handle stands at the composed value while a source is read")
        val composed = faderSize.chains
        val read = transport.reads
        val frame = transport.lastFrameNanos
        assertTrue(composed > 0 && read > 0)
        repeat(FRAMES) {
            beats += 4.0 / FRAMES
            mainClock.advanceTimeByFrame()
        }
        // The source is read in the draw phase, which follows the frame that asked for it: the last frame's may be still to come.
        assertTrue(transport.reads >= read + FRAMES - 1, "the source was not read once a frame: ${transport.reads - read} reads in $FRAMES frames")
        assertTrue(transport.lastFrameNanos > frame, "the source was not read with the frame's time")
        assertEquals(composed, faderSize.chains, "the fader composed again while only its source's value changed")
        assertTrue(handleAt(fade(beats)), "the handle did not follow its source to ${fade(beats)} dB")
        assertFalse(handleAt(0f), "the handle stayed where the fade began")
        assertTrue(offered.isEmpty(), "a fader that only shows its source reported a value: $offered")
    }

    @Test
    fun withoutASourceTheFaderStandsAtItsComposedValue() = runComposeUiTest {
        setFader(composed = -12f, live = null)
        frames(2)
        val composed = faderSize.chains
        frames(FRAMES)
        assertTrue(handleAt(-12f), "the handle does not stand at the composed value")
        assertEquals(0, transport.reads)
        assertEquals(composed, faderSize.chains, "a fader without a source composed again as frames passed")
    }

    @Test
    fun aDragOnAPlayingFaderStartsFromTheValueOnShow() = runComposeUiTest {
        // The source holds unity while the composition still has the value far below it.
        setFader(composed = FAR_DB, live = live { 0f })
        frames(2)
        val throwPx = with(pixelDensity) { (FADER_HEIGHT - FaderDefaults.HandleHeight).toPx() }
        onNodeWithTag(FADER).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slopPx + DRAGGED_THROW * throwPx)))
            up()
        }
        val expected = FaderTaper.dbOf(FaderTaper.throwOf(GainDb.Unity) + DRAGGED_THROW).value
        assertTrue(offered.isNotEmpty(), "the drag reported no value")
        assertTrue(abs(offered.last() - expected) < 0.3f, "the drag landed at ${offered.last()} dB, not at $expected: it did not start from the value on show")
        assertEquals(1, settled, "one gesture settles once")
    }

    // --- The knob and the pan knob (FR-040; T067) ----------------------------------------------------------------------

    private val knobSize = CountingSize(KnobDefaults.Size, KnobDefaults.Size)
    private val travels = mutableListOf<Float>()
    private val pans = mutableListOf<Pan>()
    private var lit = Color.Unspecified
    private var unlit = Color.Unspecified

    /** A knob, or with [pan] a pan knob, whose composed value stays as given, so that where its arc ends tells the source from the composition. */
    private fun ComposeUiTest.setKnob(composed: Float, live: LiveValue?, pan: Boolean = false) {
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                slopPx = LocalViewConfiguration.current.touchSlop
                ground = TembraTheme.colors.surface
                lit = TembraTheme.colors.primary
                unlit = TembraTheme.colors.outlineVariant
                Box(Modifier.background(ground)) {
                    if (pan) {
                        PanKnob(
                            pan = Pan(composed.roundToInt()),
                            onPan = { pans += it },
                            onSettled = { settled++ },
                            description = "Drums, pan",
                            modifier = knobSize,
                            testTag = KNOB,
                            live = live,
                        )
                    } else {
                        Knob(
                            travel = composed,
                            onTravel = { travels += it },
                            onSettled = { settled++ },
                            description = "Drums, Distortion, Tone",
                            readout = "",
                            modifier = knobSize,
                            testTag = KNOB,
                            live = live,
                        )
                    }
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /** Whether the knob's arc is lit where a pointer at [travel] would end: a probe on the arc's centre line. */
    private fun ComposeUiTest.litAt(travel: Float): Boolean {
        val node = onNodeWithTag(KNOB)
        val bounds = node.getUnclippedBoundsInRoot()
        val size = minOf(bounds.width, bounds.height)
        val radius = size / 2 - KnobDefaults.ArcStroke
        val angle = (ARC_START + ARC_SWEEP * travel) * PI / 180.0
        val at = DpOffset(bounds.left + size / 2 + radius * cos(angle).toFloat(), bounds.top + size / 2 + radius * sin(angle).toFloat())
        return node.averageColorAt(node.captureToImage(), at, pixelDensity, radius = 0).isCloserTo(lit, unlit)
    }

    /** True when the arc, lit from the travel's start, ends at [travel]: lit a little before it and not a little after. */
    private fun ComposeUiTest.pointerAt(travel: Float): Boolean = litAt(travel - NEAR_TRAVEL) && !litAt(travel + NEAR_TRAVEL)

    @Test
    fun whilePlayingTheKnobsPointerIsDrawnFromItsSourceWithoutComposingAgain() = runComposeUiTest {
        // A rise of a tenth of the travel a beat from three tenths; the composed value stands far above it.
        val rise = { at: Double -> 0.3f + 0.1f * at.toFloat() }
        setKnob(composed = FAR_TRAVEL, live = live(rise))
        frames(2)
        assertTrue(pointerAt(0.3f), "the pointer does not stand at the source's value")
        assertFalse(litAt(FAR_TRAVEL - NEAR_TRAVEL), "the arc is lit up to the composed value while a source is read")
        val composed = knobSize.chains
        val read = transport.reads
        assertTrue(composed > 0 && read > 0)
        repeat(FRAMES) {
            beats += 2.0 / FRAMES
            mainClock.advanceTimeByFrame()
        }
        assertTrue(transport.reads >= read + FRAMES - 1, "the source was not read once a frame: ${transport.reads - read} reads in $FRAMES frames")
        assertEquals(composed, knobSize.chains, "the knob composed again while only its source's value changed")
        assertTrue(pointerAt(rise(beats)), "the pointer did not follow its source to ${rise(beats)}")
        assertTrue(travels.isEmpty(), "a knob that only shows its source reported a value: $travels")

        // A jump of the source is on show in the frame it is read in: the knob's own turn is for composed changes.
        beats += 3.0
        frames(2)
        assertTrue(pointerAt(rise(beats)), "the pointer is eased behind its source after a jump to ${rise(beats)}")
        assertEquals(composed, knobSize.chains, "the knob composed again for its source's jump")
    }

    @Test
    fun withoutASourceTheKnobStandsAtItsComposedValue() = runComposeUiTest {
        setKnob(composed = 0.4f, live = null)
        frames(2)
        val composed = knobSize.chains
        frames(FRAMES)
        assertTrue(pointerAt(0.4f), "the pointer does not stand at the composed value")
        assertEquals(0, transport.reads)
        assertEquals(composed, knobSize.chains, "a knob without a source composed again as frames passed")
    }

    @Test
    fun aDragOnAPlayingKnobStartsFromTheValueOnShow() = runComposeUiTest {
        // The source holds three tenths while the composition still has the value far above it.
        setKnob(composed = FAR_TRAVEL, live = live { 0.3f })
        frames(2)
        val dragPx = with(pixelDensity) { KnobDefaults.DragDistance.toPx() }
        onNodeWithTag(KNOB).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slopPx + DRAGGED_THROW * dragPx)))
            up()
        }
        val expected = 0.3f + DRAGGED_THROW
        assertTrue(travels.isNotEmpty(), "the drag reported no value")
        assertTrue(abs(travels.last() - expected) < 0.03f, "the drag landed at ${travels.last()}, not at $expected: it did not start from the value on show")
        assertEquals(1, settled, "one gesture settles once")
    }

    @Test
    fun whenItsSourceGoesTheKnobStandsAtItsComposedValueAgain() = runComposeUiTest {
        var source by mutableStateOf<LiveValue?>(live { 0.3f })
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                ground = TembraTheme.colors.surface
                lit = TembraTheme.colors.primary
                unlit = TembraTheme.colors.outlineVariant
                Box(Modifier.background(ground)) {
                    Knob(travel = 0.8f, onTravel = { travels += it }, onSettled = {}, description = "Tone", readout = "", testTag = KNOB, live = source)
                }
            }
        }
        frames(2)
        assertTrue(pointerAt(0.3f), "the pointer does not stand at the source's value")
        source = null
        mainClock.autoAdvance = true
        waitForIdle()
        assertTrue(pointerAt(0.8f), "the pointer did not come to the composed value once its source went")
        assertTrue(travels.isEmpty(), "the knob reported a value for its source's going: $travels")
    }

    @Test
    fun whilePlayingThePanKnobsPointerIsDrawnFromItsSourceInPercent() = runComposeUiTest {
        // From the centre to 40 % right over four beats; the composed pan is far left.
        val sweep = { at: Double -> 10f * at.toFloat() }
        setKnob(composed = -80f, live = live(sweep), pan = true)
        frames(2)
        // At the centre nothing is lit: the lit part runs from the centre to the pointer.
        assertFalse(litAt(0.3f) || litAt(0.6f), "the pan knob does not stand at its source's centre")
        val composed = knobSize.chains
        repeat(FRAMES) {
            beats += 4.0 / FRAMES
            mainClock.advanceTimeByFrame()
        }
        frames(1)
        // 40 % right is seven tenths of the travel.
        assertTrue(litAt(0.6f) && !litAt(0.8f), "the pan knob's pointer did not follow its source to 40 % right")
        assertFalse(litAt(0.3f), "the pan knob is lit toward its composed value")
        assertEquals(composed, knobSize.chains, "the pan knob composed again while only its source's value changed")
        assertTrue(pans.isEmpty(), "a pan knob that only shows its source reported a value: $pans")
    }

    // --- The gain readout (FR-040) ------------------------------------------------------------------------------------

    private val readoutSize = CountingSize(READOUT_WIDTH, READOUT_HEIGHT)

    /** A readout with a source beside one that shows [HELD_DB] through composition, each as large as the other. */
    private fun ComposeUiTest.setReadouts(live: LiveValue?) {
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                slopPx = LocalViewConfiguration.current.touchSlop
                ground = TembraTheme.colors.surface
                Row(Modifier.background(ground)) {
                    GainReadout(gain = GainDb(COMPOSED_DB), onGain = { gains += it }, modifier = readoutSize, testTag = PLAYING, live = live)
                    GainReadout(gain = GainDb(HELD_DB), onGain = {}, modifier = Modifier.size(READOUT_WIDTH, READOUT_HEIGHT), testTag = STOPPED)
                }
            }
        }
        mainClock.autoAdvance = false
    }

    private fun ComposeUiTest.capture(tag: String): ImageBitmap = onNodeWithTag(tag).captureToImage()

    @Test
    fun whilePlayingTheReadoutsTextIsDrawnFromItsSourceWithoutComposingAgain() = runComposeUiTest {
        // One decibel down a beat: at this place the source reads what the readout beside it has composed.
        beats = -HELD_DB.toDouble()
        setReadouts(live { at -> -at.toFloat() })
        frames(2)
        val composed = readoutSize.chains
        val read = transport.reads
        val frame = transport.lastFrameNanos
        assertTrue(composed > 0 && read > 0)
        val shown = capture(PLAYING)
        val unlike = shown.differenceFrom(capture(STOPPED))
        assertTrue(unlike < SAME, "the playing readout does not read as its source's value composed does: $unlike of the pixels differ")
        // The words a screen reader is given stay the composed ones: no node speaks a change by itself.
        onNodeWithTag(PLAYING).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, GainDb(COMPOSED_DB).readout))
        // Twelve frames inside one tenth of a decibel: read each frame, the same picture, nothing composed.
        repeat(FRAMES) {
            beats += 0.002
            mainClock.advanceTimeByFrame()
        }
        // The source is read in the draw phase, which follows the frame that asked for it: the last frame's may be still to come.
        assertTrue(transport.reads >= read + FRAMES - 1, "the source was not read once a frame: ${transport.reads - read} reads in $FRAMES frames")
        assertTrue(transport.lastFrameNanos > frame, "the source was not read with the frame's time")
        assertEquals(composed, readoutSize.chains, "the readout composed again while only its source's value changed")
        val still = capture(PLAYING).differenceFrom(shown)
        assertTrue(still < SAME, "the readout changed while its last shown digit did not: $still of the pixels differ")
        // Other digits: another picture, still nothing composed.
        beats = 9.7
        frames(1)
        val moved = capture(PLAYING).differenceFrom(shown)
        assertTrue(moved > CHANGED, "the readout still shows the value it had before its source changed: $moved of the pixels differ")
        assertEquals(composed, readoutSize.chains, "the readout composed again for its new digits")
    }

    @Test
    fun theReadoutsTextIsMadeAgainOnlyWhenItsLastShownDigitChanges() {
        val text = GainReadoutText()
        val first = text.of(-6.02f)
        assertEquals(GainDb(-6f).readout, first)
        assertSame(first, text.of(-6.04f), "the same tenth was written again")
        assertSame(first, text.of(-5.96f), "the same tenth was written again")
        val next = text.of(-6.06f)
        assertEquals(GainDb(-6.1f).readout, next)
        assertNotSame(first, next)
        assertSame(next, text.of(-6.14f), "the same tenth was written again")
        // Either side of nothing reads the same, as the readout of a stored gain does.
        assertEquals(GainDb.Unity.readout, text.of(0.04f))
        assertSame(text.of(0.04f), text.of(-0.04f))
        // At the bottom of the throw and below it the control is silent, as its own values are.
        val silent = text.of(Float.NEGATIVE_INFINITY)
        assertEquals(GainDb.Silence.readout, silent)
        assertSame(silent, text.of(FaderScale.Gain.SILENCE_DB))
        assertEquals(GainDb(GainDb.MAX).readout, text.of(GainDb.MAX + 3f), "a value above the range reads as its top")
    }

    @Test
    fun withoutASourceTheReadoutIsTheComposedOne() = runComposeUiTest {
        setReadouts(live = null)
        frames(2)
        val composed = readoutSize.chains
        val shown = capture(PLAYING)
        frames(FRAMES)
        assertEquals(0, transport.reads)
        assertEquals(composed, readoutSize.chains, "a readout without a source composed again as frames passed")
        assertTrue(capture(PLAYING).differenceFrom(shown) < SAME)
        onNodeWithTag(PLAYING).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, GainDb(COMPOSED_DB).readout))
    }

    @Test
    fun aDragOnAPlayingReadoutStartsFromTheValueOnShow() = runComposeUiTest {
        // The source holds 20 dB down while the composition still has 6.
        setReadouts(live { -20f })
        frames(2)
        // Eight dp up is two decibels more.
        val dragged = with(pixelDensity) { 8.dp.toPx() }
        onNodeWithTag(PLAYING).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slopPx + dragged)))
            up()
        }
        assertTrue(gains.isNotEmpty(), "the drag reported no value")
        assertTrue(abs(gains.first().value + 18f) < 1f, "the drag began at ${gains.first().value} dB, not near −18: it did not start from the value on show")
    }

    // --- The value under an effect's knob (FR-040) --------------------------------------------------------------------

    private val fieldSize = CountingSize(FIELD_WIDTH, FIELD_HEIGHT)
    private val tone = DistortionSettings.Tone

    /**
     * A knob's field whose value has a source beside one that shows [held] through composition. Both knobs stand at
     * the playing field's composed value, so the two differ by their values' words alone.
     */
    private fun ComposeUiTest.setFields(source: LiveValue?, held: Float) {
        val written = source?.let { LiveReadout(it, EffectSettingScale.of(tone)) }
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                ground = TembraTheme.colors.surface
                Row(Modifier.background(ground)) {
                    KnobField(
                        name = tone.name,
                        readout = tone.format(COMPOSED_HZ),
                        travel = tone.travelOf(COMPOSED_HZ),
                        onTravel = {},
                        onSettled = {},
                        onStepped = {},
                        description = "Drums, Distortion, Tone",
                        home = tone.travelOf(tone.default),
                        modifier = fieldSize,
                        testTag = PLAYING,
                        words = tone.words(COMPOSED_HZ),
                        written = written,
                    )
                    KnobField(
                        name = tone.name,
                        readout = tone.format(held),
                        travel = tone.travelOf(COMPOSED_HZ),
                        onTravel = {},
                        onSettled = {},
                        onStepped = {},
                        description = "Bass, Distortion, Tone",
                        home = tone.travelOf(tone.default),
                        modifier = Modifier.size(FIELD_WIDTH, FIELD_HEIGHT),
                        testTag = STOPPED,
                    )
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /** The picture of the place of the value whose composed words are [composed]. */
    private fun ComposeUiTest.valueWritten(composed: Float): ImageBitmap = onNodeWithText(tone.format(composed), useUnmergedTree = true).captureToImage()

    @Test
    fun whilePlayingTheValueUnderAKnobIsDrawnFromItsSourceWithoutComposingAgain() = runComposeUiTest {
        // A hertz up a beat from what the field beside it has composed; far along the script the tone is at its foot.
        setFields(live { at -> if (at < FAR_BEATS) HELD_HZ + at.toFloat() else tone.range.start }, held = HELD_HZ)
        frames(2)
        val composed = fieldSize.chains
        val read = transport.reads
        assertTrue(composed > 0 && read > 0)
        val shown = valueWritten(COMPOSED_HZ)
        val unlike = shown.differenceFrom(valueWritten(HELD_HZ))
        assertTrue(unlike < SAME, "the playing value does not read as its source's value composed does: $unlike of the pixels differ")
        // The words a screen reader is given stay the composed ones: no node speaks a change by itself.
        onNodeWithTag(PLAYING).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, tone.words(COMPOSED_HZ)))
        // Twelve frames inside one figure of the readout: read each frame, the same picture, nothing composed.
        repeat(FRAMES) {
            beats += 0.002
            mainClock.advanceTimeByFrame()
        }
        assertTrue(transport.reads >= read + FRAMES - 1, "the source was not read once a frame: ${transport.reads - read} reads in $FRAMES frames")
        assertEquals(composed, fieldSize.chains, "the field composed again while only its source's value changed")
        val still = valueWritten(COMPOSED_HZ).differenceFrom(shown)
        assertTrue(still < SAME, "the value changed while its last shown figure did not: $still of the pixels differ")
        // Other words: another picture, still nothing composed.
        beats = FAR_BEATS
        frames(1)
        val moved = valueWritten(COMPOSED_HZ).differenceFrom(shown)
        assertTrue(moved > CHANGED, "the value still shows what it had before its source changed: $moved of the pixels differ")
        assertEquals(composed, fieldSize.chains, "the field composed again for its new words")
    }

    @Test
    fun withoutASourceTheValueUnderAKnobIsTheComposedOne() = runComposeUiTest {
        setFields(source = null, held = COMPOSED_HZ)
        frames(2)
        val composed = fieldSize.chains
        frames(FRAMES)
        assertEquals(0, transport.reads)
        assertEquals(composed, fieldSize.chains, "a field without a source composed again as frames passed")
        onAllNodesWithText(tone.format(COMPOSED_HZ), useUnmergedTree = true).assertCountEquals(2)
    }

    @Test
    fun aSourceThatSaysNoNumberLeavesTheComposedValueUnderTheKnob() = runComposeUiTest {
        // Both fields have composed the same words; the playing one's source has nothing to say.
        setFields(live { Float.NaN }, held = COMPOSED_HZ)
        frames(2)
        val both = onAllNodesWithText(tone.format(COMPOSED_HZ), useUnmergedTree = true)
        both.assertCountEquals(2)
        val unlike = both[0].captureToImage().differenceFrom(both[1].captureToImage())
        assertTrue(unlike < SAME, "a source without a number changed the value on show: $unlike of the pixels differ")
    }

    // --- A mixer strip's fader (FR-039, FR-040) -----------------------------------------------------------------------

    private val track = TrackId("t1")
    private val volume = AutomationTarget.TrackVolume(track)

    /** One track whose volume follows a curve that holds unity; its stored gain stands far below. */
    private val held: Project = Project.new(ProjectId("p"), "Mix")
        .copy(tracks = persistentListOf(Track.new(track, "Drums", 0)))
        .withAutomation(volume, AutomationCurve(on = true, points = persistentListOf(AutomationPoint(Beats(0.0), 0f), AutomationPoint(Beats(8.0), 0f))))
    private val place = TransportSnapshot()
    private val values = AutomationTelemetry(project = { held }) { frameNanos ->
        transport.read(frameNanos, place)
        place.positionBeats
    }

    private fun strip(control: ControlAutomationUi) = StripUi(
        id = track, index = 0, number = 1, name = "Drums", colorIndex = 0, gainDb = GainDb(FAR_DB), pan = Pan.Centre,
        muted = false, soloed = false, audible = true, volume = control,
    )

    private val followed = ControlAutomationUi(volume, mark = AutomationMark.On, hasCurve = true, on = true)

    private fun ComposeUiTest.setStrip(strip: StripUi, playing: Boolean) {
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                ground = TembraTheme.colors.surface
                handleLine = TembraTheme.colors.onSurface
                val feed = MeterFeed(
                    levels = remember { MixSnapshot() },
                    tick = rememberFrameTick(active = true),
                    mirror = remember { MixerLevelMirror() },
                    inputTelemetry = remember { InputTelemetry { _, _ -> } },
                )
                Box(Modifier.height(STRIP_HEIGHT).background(ground)) {
                    MixerStrip(strip = strip, form = StripForm.Compact, selected = false, callbacks = TimelineCallbacks.None, feed = feed, values = values, playing = playing)
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /** True when something is drawn where a mark's middle lies in the top corner of the node tagged [tag]. */
    private fun ComposeUiTest.markedInItsCorner(tag: String): Boolean {
        val node = onNodeWithTag(tag)
        val bounds = node.getUnclippedBoundsInRoot()
        val middle = AutomationMarkDefaults.Inset + AutomationMarkDefaults.Size / 2
        val seen = node.averageColorAt(node.captureToImage(), DpOffset(bounds.left + middle, bounds.top + middle), pixelDensity, radius = 0)
        return seen.distanceTo(ground) > PIXEL_TOLERANCE
    }

    @Test
    fun aPlayingStripsFaderFollowsItsCurve() = runComposeUiTest {
        setStrip(strip(followed), playing = true)
        frames(2)
        assertTrue(transport.reads > 0, "the playing strip's fader read no source")
        assertTrue(handleAt(0f, MixerTestTags.fader(0)), "the fader does not stand at its curve's value")
        assertFalse(handleAt(FAR_DB, MixerTestTags.fader(0)), "the fader stands at the stored gain while its curve plays")
    }

    @Test
    fun aStoppedStripsFaderStandsAtItsComposedValue() = runComposeUiTest {
        setStrip(strip(followed), playing = false)
        frames(FRAMES)
        assertEquals(0, transport.reads, "a stopped strip's fader read the playing source")
        assertTrue(handleAt(FAR_DB, MixerTestTags.fader(0)), "the fader does not stand at its composed value")
    }

    @Test
    fun aStripsFaderCarriesItsVolumesMarkAndSaysItAfterItsValue() = runComposeUiTest {
        setStrip(strip(followed), playing = false)
        frames(2)
        assertTrue(markedInItsCorner(MixerTestTags.fader(0)), "the fader of a volume that follows its curve carries no mark")
        onNodeWithTag(MixerTestTags.fader(0)).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, AutomationCopy.marked(GainDb(FAR_DB).readout, AutomationMark.On, armed = false)),
        )
    }

    @Test
    fun aStripWithoutACurveIsWhatItWas() = runComposeUiTest {
        setStrip(strip(ControlAutomationUi(volume)), playing = true)
        frames(FRAMES)
        assertEquals(0, transport.reads, "a fader whose volume follows no curve read a source")
        assertFalse(markedInItsCorner(MixerTestTags.fader(0)), "a fader without a curve carries a mark")
        assertTrue(handleAt(FAR_DB, MixerTestTags.fader(0)))
        onNodeWithTag(MixerTestTags.fader(0)).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, GainDb(FAR_DB).readout))
    }

    // --- The mark (FR-039) --------------------------------------------------------------------------------------------

    /** A label with room before its words, once for each mark; the node is tagged with the mark's name. */
    private fun ComposeUiTest.setMarks() {
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                ground = TembraTheme.colors.surface
                Row(Modifier.background(ground)) {
                    for (mark in AutomationMark.entries) {
                        Box(Modifier.testTag(mark.name).automationMark(mark)) {
                            Text("Volume", style = TembraTheme.typography.labelMedium, color = TembraTheme.colors.onSurface, modifier = Modifier.padding(start = LABEL_START, top = LABEL_TOP))
                        }
                    }
                }
            }
        }
    }

    /** What is drawn in the corner a mark has, before the label's words: every pixel that is not the ground, as x to y. */
    private fun ComposeUiTest.drawnInTheCorner(mark: AutomationMark): List<Pair<Int, Int>> {
        val pixels = onNodeWithTag(mark.name).captureToImage().toPixelMap()
        val corner = with(pixelDensity) { (AutomationMarkDefaults.Inset * 2 + AutomationMarkDefaults.Size).roundToPx() }
        val drawn = mutableListOf<Pair<Int, Int>>()
        for (y in 0 until minOf(corner, pixels.height)) {
            for (x in 0 until minOf(corner, pixels.width)) {
                if (pixels[x, y].distanceTo(ground) > PIXEL_TOLERANCE) drawn += x to y
            }
        }
        return drawn
    }

    /** True when every pixel of [drawn] lies in the mark's own square, a pixel's rounding allowed. */
    private fun inTheMarksSquare(drawn: List<Pair<Int, Int>>): Boolean {
        val from = with(pixelDensity) { AutomationMarkDefaults.Inset.toPx() } - 1f
        val to = with(pixelDensity) { (AutomationMarkDefaults.Inset + AutomationMarkDefaults.Size).toPx() } + 1f
        return drawn.all { (x, y) -> x + 1 > from && x < to && y + 1 > from && y < to }
    }

    /** The pixel at the middle of the mark's square. */
    private fun middle(): Pair<Int, Int> {
        val at = with(pixelDensity) { (AutomationMarkDefaults.Inset + AutomationMarkDefaults.Size / 2).toPx() }.roundToInt()
        return at to at
    }

    @Test
    fun aCurveThatIsOnIsMarkedWithAFilledDot() = runComposeUiTest {
        setMarks()
        val drawn = drawnInTheCorner(AutomationMark.On)
        assertTrue(drawn.isNotEmpty(), "no mark is drawn for a curve that is on")
        assertTrue(inTheMarksSquare(drawn), "the mark is drawn outside its corner: $drawn")
        assertTrue(middle() in drawn, "the dot of a curve that is on is hollow")
    }

    @Test
    fun aCurveThatIsOffIsMarkedWithARing() = runComposeUiTest {
        setMarks()
        val drawn = drawnInTheCorner(AutomationMark.Off)
        assertTrue(drawn.isNotEmpty(), "no mark is drawn for a curve that is off")
        assertTrue(inTheMarksSquare(drawn), "the mark is drawn outside its corner: $drawn")
        assertFalse(middle() in drawn, "the mark of a curve that is off is filled: it differs from the other by more than its colour")
    }

    @Test
    fun aSettingWithoutACurveShowsNoMark() = runComposeUiTest {
        setMarks()
        assertTrue(drawnInTheCorner(AutomationMark.None).isEmpty(), "something is drawn for a setting without a curve")
    }

    @Test
    fun aMarkChangesNoBoundsAndIsNoTarget() = runComposeUiTest {
        setMarks()
        // In whole pixels: the same width in dp from two places in the row differs in its last bit (64.666664 and 64.66667).
        val plain = onNodeWithTag(AutomationMark.None.name).fetchSemanticsNode().size
        for (mark in listOf(AutomationMark.On, AutomationMark.Off)) {
            assertEquals(plain, onNodeWithTag(mark.name).fetchSemanticsNode().size, "the mark $mark changed its label's size")
            onNodeWithTag(mark.name).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        }
    }

    private companion object {
        const val FADER = "fader"
        const val KNOB = "knob"
        const val PLAYING = "playing"
        const val STOPPED = "stopped"
        const val FRAMES = 12

        /** A composed value far from every value a source gives here, so the handle's place tells the two apart. */
        const val FAR_DB = -40f

        /** What the playing readout has composed, and what the readout beside it holds: as many figures each. */
        const val COMPOSED_DB = -6f
        const val HELD_DB = -3.2f

        /** A composed travel far from every value a source gives here, and how near its end a knob's arc is probed. */
        const val FAR_TRAVEL = 0.95f
        const val NEAR_TRAVEL = 0.06f

        /** The knob's arc, as `Knob` draws it: from 135° over three quarters of a turn. */
        const val ARC_START = 135f
        const val ARC_SWEEP = 270f

        /** The part of the throw a drag covers after its slop. */
        const val DRAGGED_THROW = 0.2f

        /** Where along a fader's width its handle's line is probed: on the line and clear of the rail. */
        const val HANDLE_LINE_AT = 0.3f

        /** Two captures of the same drawing agree to well within this distance in colour. */
        const val PIXEL_TOLERANCE = 0.1f

        /** The part of a readout's pixels that may differ between two pictures of the same words, and the least two changed figures change. */
        const val SAME = 0.002f
        const val CHANGED = 0.004f

        val FADER_HEIGHT = 300.dp
        val STRIP_HEIGHT = 400.dp
        val READOUT_WIDTH = 72.dp
        val READOUT_HEIGHT = 44.dp

        /** A knob's field with its name and value, and room to spare. */
        val FIELD_WIDTH = 96.dp
        val FIELD_HEIGHT = 112.dp

        /** What the playing field has composed, and what its source reads at the script's start: "8 kHz" and "1.4 kHz". */
        const val COMPOSED_HZ = 8_000f
        const val HELD_HZ = 1_400f

        /** The place of the script from which a source that changes its words holds other ones. */
        const val FAR_BEATS = 1_000.0

        /** The room a label keeps before and above its words, where its mark stands. */
        val LABEL_START = 20.dp
        val LABEL_TOP = 4.dp
    }
}
