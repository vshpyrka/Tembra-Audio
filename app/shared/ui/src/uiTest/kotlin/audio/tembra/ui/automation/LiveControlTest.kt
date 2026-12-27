package audio.tembra.ui.automation

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.unit.width
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.EffectSettingScale
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.plot.EqPlot
import audio.tembra.core.effects.plot.PlotAxis
import audio.tembra.core.effects.plot.PlotFrame
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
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
import audio.tembra.ui.effects.EffectCard
import audio.tembra.ui.effects.EffectPlot
import audio.tembra.ui.effects.EffectsTestTags
import audio.tembra.ui.effects.KnobField
import audio.tembra.ui.effects.RackCallbacks
import audio.tembra.ui.effects.RackFixtures
import audio.tembra.ui.effects.RackLayout
import audio.tembra.ui.effects.fillPlot
import audio.tembra.ui.mixer.MasterStrip
import audio.tembra.ui.mixer.MasterUi
import audio.tembra.ui.mixer.MeterFeed
import audio.tembra.ui.mixer.MixerLevelMirror
import audio.tembra.ui.mixer.MixerStrip
import audio.tembra.ui.mixer.MixerTestTags
import audio.tembra.ui.mixer.StripForm
import audio.tembra.ui.mixer.StripUi
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.session.LiveReadout
import audio.tembra.ui.session.LiveSettings
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.DawColors
import audio.tembra.ui.theme.LocalDawColors
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.timeline.components.GainReadout
import audio.tembra.ui.timeline.components.GainReadoutText
import audio.tembra.ui.tracksettings.GainSlider
import audio.tembra.ui.tracksettings.MIN_DB
import audio.tembra.ui.tracksettings.PanSlider
import audio.tembra.ui.transport.MASTER_PERCENT_TAG
import audio.tembra.ui.transport.MASTER_POPUP_TAG
import audio.tembra.ui.transport.MasterVolumeInline
import audio.tembra.ui.transport.MasterVolumePercent
import audio.tembra.ui.transport.MasterVolumePopup
import audio.tembra.ui.transport.MasterVolumeSlider
import audio.tembra.ui.transport.TransportCopy
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf

/**
 * The controls of a setting that follows a curve (feature 015, contracts/automation-ui.md §10; spec FR-039, FR-040;
 * T050), under a frozen clock stepped frame by frame: with a source a [Fader]'s handle and a [GainReadout]'s text are
 * drawn from `live.read(frameNanos)`, the transport's script behind it, and nothing composes again between frames (a
 * counter on the control's own modifier says so); the readout's text is made again only when its last shown digit
 * changes; a drag starts from the value on show; without a source a control is what it was before this feature. A
 * mixer strip hands its fader the source only while the project plays, and says its mark after its value.
 * `Modifier.automationMark` draws a filled dot for a curve that is on, a ring for one that is off and nothing without
 * a curve, in the corner of what it is put on, and changes no bounds.
 *
 * The settings' sliders and an effect's plot follow in the same way (T087; research R19): a [GainSlider]'s and a
 * [PanSlider]'s handle stand where their source says at each frame, and the pan's value is written from it, while the
 * words and the value a screen reader is given stay the composed ones and a hand that moves the slider owns its
 * handle until it lifts; an [EffectPlot] with a [LiveSettings] source fills its frame at each frame from the stored
 * settings with the source's values laid over them, so an equaliser's node travels along the plot with its curve,
 * asked once a frame and never eased, and on a card the selected band's Frequency knob turns with the node.
 *
 * When a setting's automation goes on its control glides to the curve (spec FR-042, FR-057; contracts/automation-ui.md
 * §10): a [Fader], a [Knob], a [GainSlider] and a [PanSlider] stand between the stored value and the curve's at the
 * middle of the motion token's standard time and at the curve's after it, at once under reduce motion, and stay where
 * they are when the automation goes off. A playing control joins its moving source without a jump, a hand under the
 * glide ends it, and no other change of a control's value glides. The motion token's easing is linear in these cases,
 * so the share of the time is the share of the way.
 *
 * The master volume's two controls follow as a track's do (spec FR-006, FR-008): the fader of the mixer's master strip
 * and the transport bar's [MasterVolumeSlider] draw the falling value of a fade with a scripted playback and carry the
 * volume's mark. The slider's rail is lit from its start to its handle, so its lit part is drawn from the source with
 * the handle: under a curve, under a hand and during the glide it ends under the handle's middle. The volume's
 * percentage, under the strip's fader, beside the bar's slider and in the phone bar's pop-up, is written from the same
 * source in the composed words' place and as they are written, and is the composed text alone without one. Given the
 * automation of a volume without a curve, the bar's inline form is measured, placed and drawn as it is without it,
 * and its pop-up's card, slider and percentage are measured and placed as they are without it.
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

    /** Whether the arc of the knob tagged [tag] is lit where a pointer at [travel] would end: a probe on the arc's centre line. */
    private fun ComposeUiTest.litAt(travel: Float, tag: String = KNOB): Boolean {
        val node = onNodeWithTag(tag)
        val bounds = node.getUnclippedBoundsInRoot()
        val size = minOf(bounds.width, bounds.height)
        val radius = size / 2 - KnobDefaults.ArcStroke
        val angle = (ARC_START + ARC_SWEEP * travel) * PI / 180.0
        val at = DpOffset(bounds.left + size / 2 + radius * cos(angle).toFloat(), bounds.top + size / 2 + radius * sin(angle).toFloat())
        return node.averageColorAt(node.captureToImage(), at, pixelDensity, radius = 0).isCloserTo(lit, unlit)
    }

    /** True when the arc, lit from the travel's start, ends at [travel]: lit a little before it and not a little after. */
    private fun ComposeUiTest.pointerAt(travel: Float, tag: String = KNOB): Boolean = litAt(travel - NEAR_TRAVEL, tag) && !litAt(travel + NEAR_TRAVEL, tag)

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

    // --- The settings' sliders (FR-040; T087) -------------------------------------------------------------------------

    /**
     * An element that counts how often the layout it is put on composes. A layout asks its modifier, element by
     * element, whether any of it is a composed one each time it composes, and at no other time: so [asked] tells how
     * often a control that hands its modifier on whole composed (a [PanSlider], to its row), where [CountingSize]
     * counts the chains of a control that builds on its modifier.
     */
    private class CountingElement : Modifier.Element {
        var asked = 0
            private set

        override fun all(predicate: (Modifier.Element) -> Boolean): Boolean {
            asked++
            return predicate(this)
        }
    }

    private val sliderSize = CountingSize(SLIDER_WIDTH, SLIDER_HEIGHT)
    private val panRow = CountingElement()
    private var rail = Color.Unspecified

    /** The gain the slider under test has composed: a hand's move is answered, as the slider's screen answers it. */
    private var composedGain by mutableStateOf(GainDb(FAR_DB))

    /**
     * True while the hand's moves are written in a pass: the recorder takes each one and the document keeps its value, so
     * the composed gain stays where it was however the hand moves (contracts/document-and-session.md §5).
     */
    private var writtenInAPass = false

    /** A gain slider that has composed [composed] until a hand moves it, so that where its handle stands tells the source from the composition. */
    private fun ComposeUiTest.setGainSlider(composed: Float, live: LiveValue?, rightToLeft: Boolean = false) {
        composedGain = GainDb(composed)
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                slopPx = LocalViewConfiguration.current.touchSlop
                ground = TembraTheme.colors.surface
                lit = TembraTheme.colors.primary
                rail = TembraTheme.colors.surfaceContainerHighest
                CompositionLocalProvider(LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Box(Modifier.background(ground)) {
                        GainSlider(
                            gain = composedGain,
                            onGain = {
                                gains += it
                                if (!writtenInAPass) composedGain = it
                            },
                            modifier = sliderSize,
                            testTag = SLIDER,
                            live = live,
                        )
                    }
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /** A pan slider with a source over one that shows [held] through composition, each as wide as the other. */
    private fun ComposeUiTest.setPanSliders(live: LiveValue?, held: Int) {
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                ground = TembraTheme.colors.surface
                lit = TembraTheme.colors.primary
                rail = TembraTheme.colors.surfaceContainerHighest
                Column(Modifier.width(SLIDER_WIDTH).background(ground)) {
                    PanSlider(pan = Pan(COMPOSED_PAN), onPan = { pans += it }, onSettled = { settled++ }, modifier = panRow, testTag = PLAYING, live = live)
                    PanSlider(pan = Pan(held), onPan = {}, onSettled = {}, testTag = STOPPED)
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /**
     * Where the handle of the slider tagged [tag] is seen along its track, 0 at the track's start and 1 at its end; null
     * when no handle or no rail is seen. It is measured in the slider's picture alone, on its middle line: the rail is
     * drawn from the handle's middle at one end of its way to its middle at the other (Material lays the track out so),
     * and the handle's disc is the lit run on it. Nothing is taken from the node's bounds, which are wider than the
     * slider's layout by Material's own margin and whose picture a device scales when they reach past the window
     * (seen on the Pixel 6 Pro, 2026-12-24: 260 dp of bounds around a slider of 240 dp). The cases here keep the handle
     * clear of the rail's two ends, where it would hide them.
     */
    private fun ComposeUiTest.thumbTravel(tag: String = SLIDER): Float? {
        val pixels = onNodeWithTag(tag).captureToImage().toPixelMap()
        val y = pixels.height / 2
        var drawnFirst = -1
        var drawnLast = -1
        var litFirst = -1
        var litLast = -1
        for (x in 0 until pixels.width) {
            val colour = pixels[x, y]
            val toGround = colour.distanceTo(ground)
            val toRail = colour.distanceTo(rail)
            val toLit = colour.distanceTo(lit)
            if (toGround <= toRail && toGround <= toLit) continue
            if (drawnFirst < 0) drawnFirst = x
            drawnLast = x
            if (toLit < toRail) {
                if (litFirst < 0) litFirst = x
                litLast = x
            }
        }
        if (litFirst < 0 || drawnLast <= drawnFirst) return null
        return ((litFirst + litLast + 1) / 2f - drawnFirst) / (drawnLast + 1 - drawnFirst)
    }

    /** True when the handle of the slider tagged [tag] stands at [travel] of its track, to within less than half its own width. */
    private fun ComposeUiTest.thumbAt(travel: Float, tag: String = SLIDER): Boolean {
        val seen = thumbTravel(tag) ?: return false
        return abs(seen - travel) <= NEAR_TRAVEL_OF_TRACK
    }

    /** Where the handle of the slider tagged [tag] is seen, for a failure's message. */
    private fun ComposeUiTest.thumbSeen(tag: String = SLIDER): String = thumbTravel(tag)?.let { "the handle is seen at $it of the track" } ?: "no handle is seen on the slider's middle line"

    /** Where [db] lies along the gain slider's track, and [percent] along the pan slider's. */
    private fun gainTravel(db: Float): Float = (db - MIN_DB) / (GainDb.MAX - MIN_DB)

    private fun panTravel(percent: Float): Float = (percent + Pan.MAX) / (2f * Pan.MAX)

    /** The picture of the place of the pan readout whose composed words are those of [percent]. */
    private fun ComposeUiTest.panWritten(percent: Int): ImageBitmap = onNodeWithText(Pan(percent).readout, useUnmergedTree = true).captureToImage()

    /**
     * The Phase 6 review's R11: read from right to left the slider runs the other way, and the handle its source moves
     * stands where Material lays a composed one out, as far from the right end as it stands from the left otherwise.
     */
    @Test
    fun readFromRightToLeftTheGainSlidersHandleFollowsItsSourceFromTheOtherEnd() = runComposeUiTest {
        val fade = { at: Double -> -3f * at.toFloat() }
        setGainSlider(composed = FAR_DB, live = live(fade), rightToLeft = true)
        frames(2)
        assertTrue(thumbAt(1f - gainTravel(0f)), "the handle does not stand at the source's value from the right, ${1f - gainTravel(0f)} of the picture: ${thumbSeen()}")
        beats += 4.0
        frames(2)
        assertTrue(thumbAt(1f - gainTravel(fade(beats))), "the handle did not follow its source to ${fade(beats)} dB from the right: ${thumbSeen()}")
        assertFalse(thumbAt(gainTravel(fade(beats))), "the handle travels as it does read from left to right")
    }

    @Test
    fun whilePlayingTheGainSlidersHandleIsDrawnFromItsSourceWithoutComposingAgain() = runComposeUiTest {
        // A fade of 3 dB a beat from unity; the composed value stands far below it.
        val fade = { at: Double -> -3f * at.toFloat() }
        setGainSlider(composed = FAR_DB, live = live(fade))
        frames(2)
        assertTrue(thumbAt(gainTravel(0f)), "the handle does not stand at the source's value, ${gainTravel(0f)} of the track: ${thumbSeen()}")
        assertFalse(thumbAt(gainTravel(FAR_DB)), "the handle stands at the composed value while a source is read")
        val composed = sliderSize.chains
        val read = transport.reads
        val frame = transport.lastFrameNanos
        assertTrue(composed > 0 && read > 0)
        repeat(FRAMES) {
            beats += 4.0 / FRAMES
            mainClock.advanceTimeByFrame()
        }
        assertTrue(transport.reads >= read + FRAMES - 1, "the source was not read once a frame: ${transport.reads - read} reads in $FRAMES frames")
        assertTrue(transport.lastFrameNanos > frame, "the source was not read with the frame's time")
        assertEquals(composed, sliderSize.chains, "the slider composed again while only its source's value changed")
        frames(1)
        assertTrue(thumbAt(gainTravel(fade(beats))), "the handle did not follow its source to ${fade(beats)} dB")
        assertFalse(thumbAt(gainTravel(0f)), "the handle stayed where the fade began")
        // The words and the value a screen reader is given stay the composed ones: no node speaks a change by itself.
        onNodeWithTag(SLIDER).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, GainDb(FAR_DB).readout))
        assertEquals(FAR_DB, onNodeWithTag(SLIDER).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current)
        assertTrue(gains.isEmpty(), "a slider that only shows its source reported a value: $gains")

        // A jump of the source is on show in the frame it is read in: nothing eases the handle behind it.
        beats += 4.0
        frames(2)
        assertTrue(thumbAt(gainTravel(fade(beats))), "the handle is eased behind its source after a jump to ${fade(beats)} dB")
        assertEquals(composed, sliderSize.chains, "the slider composed again for its source's jump")
    }

    @Test
    fun withoutASourceTheGainSliderStandsAtItsComposedValue() = runComposeUiTest {
        setGainSlider(composed = -12f, live = null)
        frames(2)
        val composed = sliderSize.chains
        frames(FRAMES)
        assertTrue(thumbAt(gainTravel(-12f)), "the handle does not stand at the composed value")
        assertEquals(0, transport.reads)
        assertEquals(composed, sliderSize.chains, "a slider without a source composed again as frames passed")
    }

    @Test
    fun aSourceThatSaysNoNumberLeavesTheSlidersHandleAtItsComposedValue() = runComposeUiTest {
        setGainSlider(composed = -12f, live = live { Float.NaN })
        frames(FRAMES)
        assertTrue(transport.reads > 0, "the slider's source was not asked")
        assertTrue(thumbAt(gainTravel(-12f)), "a source without a number moved the handle from its composed value")
    }

    @Test
    fun aHandThatMovesAPlayingSliderOwnsItsHandleUntilItLifts() = runComposeUiTest {
        // The source holds unity while the composition has the value far below it.
        setGainSlider(composed = FAR_DB, live = live { 0f })
        frames(2)
        assertTrue(thumbAt(gainTravel(0f)), "the handle does not stand at the source's value, ${gainTravel(0f)} of the track: ${thumbSeen()}")
        // A finger comes down on the slider's middle and moves toward its left end: past the slop, then as far again.
        val way = with(pixelDensity) { HAND_WAY.toPx() }
        onNodeWithTag(SLIDER).performTouchInput {
            down(center)
            moveBy(Offset(-(slopPx + way), 0f))
            moveBy(Offset(-way, 0f))
        }
        // Material's slider takes its drag in a coroutine of its own: it runs before the frames that show it.
        waitForIdle()
        frames(2)
        assertTrue(gains.isNotEmpty(), "the drag reported no value")
        val set = gains.last().value
        assertTrue(thumbAt(gainTravel(set)), "the handle does not stand where the finger set it, at $set dB")
        assertFalse(thumbAt(gainTravel(0f)), "the handle stayed on its source under the finger")
        // The finger lifts. Here the setting keeps its source, and the handle is the source's again.
        onNodeWithTag(SLIDER).performTouchInput { up() }
        waitForIdle()
        frames(2)
        assertTrue(thumbAt(gainTravel(0f)), "the handle did not return to its source once the finger lifted")
    }

    /**
     * Spec FR-041, the review's R1: while a pass writes the hand's moves the composed value stays the stored one, and
     * the handle is the hand's all the same. It stands where the drag reported last, not at the composed value, and
     * stays there when the finger lifts, where the source then holds what the hand left.
     */
    @Test
    fun aHandWhoseMovesAreWrittenInAPassMovesTheHandleThoughTheComposedValueStays() = runComposeUiTest {
        writtenInAPass = true
        // What the recorder shows of a setting it writes: the value the hand holds it at; unity until the hand moves.
        setGainSlider(composed = FAR_DB, live = live { gains.lastOrNull()?.value ?: 0f })
        frames(2)
        assertTrue(thumbAt(gainTravel(0f)), "the handle does not stand at the source's value, ${gainTravel(0f)} of the track: ${thumbSeen()}")
        val way = with(pixelDensity) { HAND_WAY.toPx() }
        onNodeWithTag(SLIDER).performTouchInput {
            down(center)
            moveBy(Offset(-(slopPx + way), 0f))
            moveBy(Offset(-way, 0f))
        }
        waitForIdle()
        frames(2)
        assertTrue(gains.isNotEmpty(), "the drag reported no value")
        assertEquals(GainDb(FAR_DB), composedGain, "the case's own ground: the composed value moved with the hand")
        val set = gains.last().value
        assertTrue(abs(gainTravel(set) - gainTravel(FAR_DB)) > 2 * NEAR_TRAVEL_OF_TRACK, "the case's own ground: the finger holds the handle at the composed value, $set dB")
        assertTrue(thumbAt(gainTravel(set)), "the handle does not stand where the finger holds it, at $set dB (${gainTravel(set)} of the track): ${thumbSeen()}")
        assertFalse(thumbAt(gainTravel(FAR_DB)), "the handle stands at the composed value under the finger")
        onNodeWithTag(SLIDER).performTouchInput { up() }
        waitForIdle()
        frames(2)
        assertTrue(thumbAt(gainTravel(set)), "the handle left the value the hand gave it once the finger lifted: ${thumbSeen()}")
    }

    @Test
    fun whilePlayingThePanSlidersHandleAndValueAreDrawnFromItsSourceWithoutComposingAgain() = runComposeUiTest {
        // Ten percent to the right a beat from where the slider under it stands; the composed pan is far left.
        val sweep = { at: Double -> HELD_PAN + 10f * at.toFloat() }
        setPanSliders(live(sweep), held = HELD_PAN)
        frames(2)
        assertTrue(thumbAt(panTravel(sweep(beats)), PLAYING), "the handle does not stand at the source's value")
        assertFalse(thumbAt(panTravel(COMPOSED_PAN.toFloat()), PLAYING), "the handle stands at the composed value while a source is read")
        val composed = panRow.asked
        val read = transport.reads
        assertTrue(composed > 0 && read > 0)
        val shown = panWritten(COMPOSED_PAN)
        val unlike = shown.differenceFrom(panWritten(HELD_PAN))
        assertTrue(unlike < SAME, "the playing value does not read as its source's value composed does: $unlike of the pixels differ")
        // The words a screen reader is given stay the composed ones: no node speaks a change by itself.
        onNodeWithTag(PLAYING).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, Pan(COMPOSED_PAN).readout))
        repeat(FRAMES) {
            beats += 4.0 / FRAMES
            mainClock.advanceTimeByFrame()
        }
        assertTrue(transport.reads >= read + FRAMES - 1, "the source was not read once a frame: ${transport.reads - read} reads in $FRAMES frames")
        assertEquals(composed, panRow.asked, "the pan slider composed again while only its source's value changed")
        frames(1)
        assertTrue(thumbAt(panTravel(sweep(beats)), PLAYING), "the handle did not follow its source to ${sweep(beats)} %, ${panTravel(sweep(beats))} of the track: ${thumbSeen(PLAYING)}")
        val moved = panWritten(COMPOSED_PAN).differenceFrom(shown)
        assertTrue(moved > CHANGED, "the value still shows what it had before its source changed: $moved of the pixels differ")
        assertEquals(composed, panRow.asked, "the pan slider composed again for its new words")
        assertTrue(pans.isEmpty(), "a pan slider that only shows its source reported a value: $pans")
    }

    @Test
    fun withoutASourceThePanSliderIsTheComposedOne() = runComposeUiTest {
        setPanSliders(live = null, held = COMPOSED_PAN)
        frames(2)
        val composed = panRow.asked
        frames(FRAMES)
        assertEquals(0, transport.reads)
        assertEquals(composed, panRow.asked, "a pan slider without a source composed again as frames passed")
        assertTrue(thumbAt(panTravel(COMPOSED_PAN.toFloat()), PLAYING), "the handle does not stand at the composed value")
        onAllNodesWithText(Pan(COMPOSED_PAN).readout, useUnmergedTree = true).assertCountEquals(2)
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

    // --- The master's fader and the bar's slider (FR-006, FR-008, FR-039, FR-040) ---------------------------------------

    private val masterVolume: AutomationTarget = AutomationTarget.MasterVolume

    /** A fade on the master: its volume falls from full to a fifth over eight beats, ten percent a beat. Its stored volume is the default. */
    private val fading: Project = Project.new(ProjectId("p"), "Mix")
        .withAutomation(masterVolume, AutomationCurve(on = true, points = persistentListOf(AutomationPoint(Beats(0.0), 100f), AutomationPoint(Beats(8.0), 20f))))
    private val masterPlace = TransportSnapshot()
    private val masterValues = AutomationTelemetry(project = { fading }) { frameNanos ->
        transport.read(frameNanos, masterPlace)
        masterPlace.positionBeats
    }

    /** The fade's volume in percent at [at] beats. */
    private fun fadeAt(at: Double): Float = 100f - 10f * at.toFloat()

    private val masterFollowed = ControlAutomationUi(masterVolume, mark = AutomationMark.On, hasCurve = true, on = true)

    /** What the master strip under test is told and whether the project plays: a case changes them on the strip it has set. */
    private var stripMaster by mutableStateOf(MasterUi())
    private var stripPlays by mutableStateOf(false)

    /**
     * Counts the compositions of the master strip's own body ([CountingElement]): the strip builds its column's chain
     * on its modifier, and asks in that body for its fader's source and for its percentage's words.
     */
    private val masterStripBody = CountingElement()

    /**
     * The mixer's master strip on the raised surface it stands on; its fader and its percentage read [masterValues]
     * while [playing]. Both are held as state ([stripMaster], [stripPlays]), so a case may change them afterwards.
     */
    private fun ComposeUiTest.setMasterStrip(master: MasterUi, playing: Boolean) {
        stripMaster = master
        stripPlays = playing
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                ground = TembraTheme.daw.surfaceLevel3
                handleLine = TembraTheme.colors.onSurface
                val feed = MeterFeed(
                    levels = remember { MixSnapshot() },
                    tick = rememberFrameTick(active = true),
                    mirror = remember { MixerLevelMirror() },
                    inputTelemetry = remember { InputTelemetry { _, _ -> } },
                )
                val plays = stripPlays
                val controls = remember(plays) { ControlAutomation(values = masterValues, playing = plays) }
                Box(Modifier.height(STRIP_HEIGHT)) {
                    MasterStrip(master = stripMaster, callbacks = TimelineCallbacks.None, feed = feed, modifier = masterStripBody, controls = controls)
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /** The picture of the place of the master strip's percentage whose composed words are those of [percent]. */
    private fun ComposeUiTest.stripPercentWritten(percent: Int): ImageBitmap =
        onNodeWithText(TransportCopy.masterVolumePercent(percent), useUnmergedTree = true).captureToImage()

    /** True when the handle of the master's fader stands where [percent] lies on its even throw: [handleAt] for a volume in percent. */
    private fun ComposeUiTest.masterHandleAt(percent: Float): Boolean {
        val node = onNodeWithTag(MixerTestTags.MASTER_FADER)
        val bounds = node.getUnclippedBoundsInRoot()
        val centre = FaderDefaults.HandleHeight / 2 + (bounds.height - FaderDefaults.HandleHeight) * (1f - FaderScale.Percent.throwOf(percent))
        val at = DpOffset(bounds.left + FaderDefaults.HandleWidth * HANDLE_LINE_AT, bounds.top + centre)
        return node.averageColorAt(node.captureToImage(), at, pixelDensity, radius = 0).isCloserTo(handleLine, ground)
    }

    @Test
    fun aPlayingMasterStripsFaderFollowsItsVolumesCurveAsItFalls() = runComposeUiTest {
        beats = 2.0
        setMasterStrip(MasterUi(percent = FAR_PERCENT, volume = masterFollowed), playing = true)
        frames(2)
        assertTrue(transport.reads > 0, "the playing master's fader read no source")
        assertTrue(masterHandleAt(fadeAt(beats)), "the master's fader does not stand at its curve's value, ${fadeAt(beats)} percent")
        assertFalse(masterHandleAt(FAR_PERCENT.toFloat()), "the master's fader stands at the composed volume while its curve plays")
        val before = fadeAt(beats)
        beats = 6.0
        frames(2)
        assertTrue(masterHandleAt(fadeAt(beats)), "the master's fader did not fall with its curve to ${fadeAt(beats)} percent")
        assertFalse(masterHandleAt(before), "the master's fader stayed where the fade stood before")
    }

    @Test
    fun aStoppedMasterStripsFaderStandsAtItsComposedValue() = runComposeUiTest {
        setMasterStrip(MasterUi(percent = FAR_PERCENT, volume = masterFollowed), playing = false)
        frames(FRAMES)
        assertEquals(0, transport.reads, "a stopped master's fader read the playing source")
        assertTrue(masterHandleAt(FAR_PERCENT.toFloat()), "the master's fader does not stand at its composed volume")
    }

    @Test
    fun theMastersFaderCarriesItsVolumesMarkAndSaysItAfterItsValue() = runComposeUiTest {
        setMasterStrip(MasterUi(percent = FAR_PERCENT, volume = masterFollowed), playing = false)
        frames(2)
        assertTrue(markedInItsCorner(MixerTestTags.MASTER_FADER), "the fader of a master volume that follows its curve carries no mark")
        onNodeWithTag(MixerTestTags.MASTER_FADER).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, AutomationCopy.marked(TransportCopy.masterVolumeState(FAR_PERCENT), AutomationMark.On, armed = false)),
        )
    }

    @Test
    fun aMasterStripWhoseVolumeHasNoCurveIsWhatItWas() = runComposeUiTest {
        setMasterStrip(MasterUi(percent = FAR_PERCENT), playing = true)
        frames(FRAMES)
        assertEquals(0, transport.reads, "a master's fader whose volume follows no curve read a source")
        assertFalse(markedInItsCorner(MixerTestTags.MASTER_FADER), "a master's fader without a curve carries a mark")
        assertTrue(masterHandleAt(FAR_PERCENT.toFloat()))
        onNodeWithTag(MixerTestTags.MASTER_FADER).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, TransportCopy.masterVolumeState(FAR_PERCENT)))
    }

    /**
     * Spec FR-040, the Phase 9 review's R2: the percentage under the master's fader is written from the volume's
     * source at each frame. The strip first composes, stopped, the volume the fade has at the script's place; playing,
     * it composes a volume far from it, and the words on show are the source's, written as the composed ones were and
     * in their place. The count is of the strip's own body ([masterStripBody]), where the words' source and their
     * drawing are asked for.
     */
    @Test
    fun whilePlayingTheMasterStripsPercentageIsDrawnFromItsVolumesSourceWithoutComposingAgain() = runComposeUiTest {
        // Two beats in, the fade has fallen to eighty percent: what the stopped strip has composed.
        beats = 2.0
        val heard = fadeAt(beats).roundToInt()
        setMasterStrip(MasterUi(percent = heard, volume = masterFollowed), playing = false)
        frames(2)
        val asComposed = stripPercentWritten(heard)
        assertEquals(0, transport.reads, "the stopped strip's percentage read the playing source")
        // The project plays, and what the strip composes is far from the fade.
        runOnUiThread {
            stripMaster = MasterUi(percent = FAR_PERCENT, volume = masterFollowed)
            stripPlays = true
        }
        frames(2)
        val composed = masterStripBody.asked
        val read = transport.reads
        assertTrue(composed > 0 && read > 0)
        // The composed words keep their place, where the source's are written: the node is found by them.
        val shown = stripPercentWritten(FAR_PERCENT)
        val unlike = shown.differenceFrom(asComposed)
        assertTrue(unlike < SAME, "the playing percentage does not read as its source's value composed does: $unlike of the pixels differ")
        repeat(FRAMES) {
            beats += 4.0 / FRAMES
            mainClock.advanceTimeByFrame()
        }
        assertTrue(transport.reads >= read + FRAMES - 1, "the source was not read once a frame: ${transport.reads - read} reads in $FRAMES frames")
        assertEquals(composed, masterStripBody.asked, "the master strip composed again while only its volume's source changed")
        // Other words, forty percent: another picture, still nothing composed.
        frames(1)
        val moved = stripPercentWritten(FAR_PERCENT).differenceFrom(shown)
        assertTrue(moved > CHANGED, "the percentage still shows what it had before its source changed: $moved of the pixels differ")
        assertEquals(composed, masterStripBody.asked, "the master strip composed again for its new words")
    }

    /**
     * Without a source the strip's percentage is the composed text alone: stopped under a curve that is on, and
     * playing with a volume that follows none, it reads no source, composes nothing as frames pass and shows the
     * composed words.
     */
    @Test
    fun withoutASourceTheMasterStripsPercentageIsTheComposedOne() = runComposeUiTest {
        // The fade stands at eighty percent here: a percentage that read it would not show the composed thirty.
        beats = 2.0
        setMasterStrip(MasterUi(percent = COMPOSED_PERCENT, volume = masterFollowed), playing = false)
        frames(2)
        val composed = masterStripBody.asked
        val shown = stripPercentWritten(COMPOSED_PERCENT)
        frames(FRAMES)
        assertEquals(0, transport.reads, "a stopped master strip's percentage read the playing source")
        assertEquals(composed, masterStripBody.asked, "a master strip without a source composed again as frames passed")
        val still = stripPercentWritten(COMPOSED_PERCENT).differenceFrom(shown)
        assertTrue(still < SAME, "the stopped strip's percentage changed as frames passed: $still of the pixels differ")
        // A volume that follows no curve has no source while the project plays either.
        runOnUiThread {
            stripMaster = MasterUi(percent = COMPOSED_PERCENT)
            stripPlays = true
        }
        frames(2)
        val composedPlaying = masterStripBody.asked
        frames(FRAMES)
        assertEquals(0, transport.reads, "the percentage of a volume that follows no curve read a source")
        assertEquals(composedPlaying, masterStripBody.asked, "a playing master strip whose volume follows no curve composed again as frames passed")
        val unlike = stripPercentWritten(COMPOSED_PERCENT).differenceFrom(shown)
        assertTrue(unlike < SAME, "the percentage of a volume that follows no curve is not the composed one: $unlike of the pixels differ")
    }

    private val masterSliderSize = CountingSize(SLIDER_WIDTH, SLIDER_HEIGHT)
    private val volumes = mutableListOf<Int>()

    /** The volume the slider under test has composed: a hand's move is answered, as the slider's screen answers it. */
    private var composedPercent by mutableIntStateOf(FAR_PERCENT)

    /** Whether the master volume follows its curve, as the slider is told for its glide; null for a volume without a curve. */
    private var masterFollows by mutableStateOf<Boolean?>(null)

    /**
     * The bar's master volume slider by itself, composed at [composed] percent until a hand moves it. The motion token's
     * time runs evenly, as in the glides above.
     */
    private fun ComposeUiTest.setMasterSlider(composed: Int, live: LiveValue?, follows: Boolean? = null, rightToLeft: Boolean = false) {
        composedPercent = composed
        masterFollows = follows
        mainClock.autoAdvance = false
        setContent {
            GlideTheme(reduceMotion = false) {
                pixelDensity = LocalDensity.current
                slopPx = LocalViewConfiguration.current.touchSlop
                ground = TembraTheme.colors.surface
                lit = TembraTheme.colors.primary
                rail = TembraTheme.colors.surfaceContainerHighest
                CompositionLocalProvider(LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Box(Modifier.background(ground)) {
                        MasterVolumeSlider(
                            percent = composedPercent,
                            onVolume = {
                                volumes += it
                                composedPercent = it
                            },
                            modifier = masterSliderSize,
                            testTag = SLIDER,
                            live = live,
                            followsCurve = masterFollows,
                        )
                    }
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /**
     * What is seen of a master volume slider in its own picture, each in shares of its rail from the rail's left end:
     * where the handle's middle stands, how much of the rail half the handle takes, and from where to where the rail is
     * lit on its middle line, with whether that is one run without a gap.
     */
    private class MasterSliderSeen(val handle: Float, val half: Float, val litFrom: Float, val litTo: Float, val unbroken: Boolean) {
        /**
         * True when the rail is lit in one run from its start to the far side of the handle and no further: the lit part
         * ends under the handle. Read from right to left ([fromEnd]) the rail starts at its right end.
         */
        fun litToTheHandle(fromEnd: Boolean): Boolean {
            val from = if (fromEnd) handle - half else 0f
            val to = if (fromEnd) 1f else handle + half
            return unbroken && abs(litFrom - from) <= FILL_EDGE && abs(litTo - to) <= FILL_EDGE
        }

        override fun toString(): String = "the handle at $handle of the rail, which is lit from $litFrom to $litTo" + if (unbroken) "" else " with a gap"
    }

    /**
     * The slider tagged [tag] as its picture shows it; null when no rail or no handle is seen. As for [thumbTravel]
     * everything is measured in the picture alone. The rail and its lit part are read on the middle line, where the
     * handle's disc and the lit part are one colour; the handle by itself on a line above the rail, where nothing but
     * its disc is lit: the middle of that chord is the handle's middle, and its length with the line's height gives the
     * disc's radius.
     */
    private fun ComposeUiTest.masterSliderSeen(tag: String = SLIDER): MasterSliderSeen? {
        val pixels = onNodeWithTag(tag).captureToImage().toPixelMap()
        val middle = pixels.height / 2
        var drawnFirst = -1
        var drawnLast = -1
        var litFirst = -1
        var litLast = -1
        var litCount = 0
        for (x in 0 until pixels.width) {
            val colour = pixels[x, middle]
            val toGround = colour.distanceTo(ground)
            val toRail = colour.distanceTo(rail)
            val toLit = colour.distanceTo(lit)
            if (toGround <= toRail && toGround <= toLit) continue
            if (drawnFirst < 0) drawnFirst = x
            drawnLast = x
            if (toLit < toRail) {
                if (litFirst < 0) litFirst = x
                litLast = x
                litCount++
            }
        }
        val above = with(pixelDensity) { ABOVE_THE_RAIL.toPx() }.roundToInt()
        var discFirst = -1
        var discLast = -1
        for (x in 0 until pixels.width) {
            if (!pixels[x, middle - above].isCloserTo(lit, ground)) continue
            if (discFirst < 0) discFirst = x
            discLast = x
        }
        if (drawnLast <= drawnFirst || discFirst < 0 || litFirst < 0) return null
        val length = (drawnLast + 1 - drawnFirst).toFloat()
        val chord = (discLast + 1 - discFirst) / 2f
        return MasterSliderSeen(
            handle = ((discFirst + discLast + 1) / 2f - drawnFirst) / length,
            half = sqrt(chord * chord + above * above) / length,
            litFrom = (litFirst - drawnFirst) / length,
            litTo = (litLast + 1 - drawnFirst) / length,
            unbroken = litCount == litLast + 1 - litFirst,
        )
    }

    /** The slider tagged [tag] shows [percent]: its handle stands there along the rail, and the rail is lit up to it. */
    private fun ComposeUiTest.assertMasterSliderShows(percent: Float, what: String, tag: String = SLIDER, fromEnd: Boolean = false) {
        val seen = assertNotNull(masterSliderSeen(tag), "no rail or no handle is seen on the master volume's slider $what")
        val at = if (fromEnd) 1f - percent / 100f else percent / 100f
        assertTrue(abs(seen.handle - at) <= NEAR_TRAVEL_OF_TRACK, "the handle does not stand at $percent percent, $at of the rail, $what: $seen")
        assertTrue(seen.litToTheHandle(fromEnd), "the rail's lit part does not end under the handle $what: $seen")
    }

    /**
     * The count is of [MasterVolumeSlider]'s own body, which builds its chain on the counting size: it holds that the
     * slider does not compose again as its source's value changes, and it does not hold that for the slider's `track`
     * slot, where the rail's lit part is drawn and which that count does not reach.
     */
    @Test
    fun whilePlayingTheMasterSlidersHandleAndItsRailsLitPartAreDrawnFromItsSourceWithoutComposingAgain() = runComposeUiTest {
        beats = 2.0
        setMasterSlider(composed = FAR_PERCENT, live = live(::fadeAt))
        frames(2)
        assertMasterSliderShows(fadeAt(beats), "at its source's value")
        val composed = masterSliderSize.chains
        val read = transport.reads
        val frame = transport.lastFrameNanos
        assertTrue(composed > 0 && read > 0)
        repeat(FRAMES) {
            beats += 4.0 / FRAMES
            mainClock.advanceTimeByFrame()
        }
        assertTrue(transport.reads >= read + FRAMES - 1, "the source was not read once a frame: ${transport.reads - read} reads in $FRAMES frames")
        assertTrue(transport.lastFrameNanos > frame, "the source was not read with the frame's time")
        assertEquals(composed, masterSliderSize.chains, "the slider composed again while only its source's value changed")
        frames(1)
        assertMasterSliderShows(fadeAt(beats), "after the fade fell to ${fadeAt(beats)} percent")
        // The words and the value a screen reader is given stay the composed ones: no node speaks a change by itself.
        onNodeWithTag(SLIDER).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, TransportCopy.masterVolumeState(FAR_PERCENT)))
        assertEquals(FAR_PERCENT.toFloat(), onNodeWithTag(SLIDER).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current)
        assertTrue(volumes.isEmpty(), "a slider that only shows its source reported a volume: $volumes")
    }

    @Test
    fun withoutASourceTheMasterSliderIsTheComposedOne() = runComposeUiTest {
        setMasterSlider(composed = COMPOSED_PERCENT, live = null)
        frames(2)
        val composed = masterSliderSize.chains
        frames(FRAMES)
        assertMasterSliderShows(COMPOSED_PERCENT.toFloat(), "without a source")
        assertEquals(0, transport.reads)
        assertEquals(composed, masterSliderSize.chains, "a slider without a source composed again as frames passed")
    }

    @Test
    fun readFromRightToLeftTheMasterSlidersLitPartFollowsItsSourceFromTheOtherEnd() = runComposeUiTest {
        beats = 2.0
        setMasterSlider(composed = FAR_PERCENT, live = live(::fadeAt), rightToLeft = true)
        frames(2)
        assertMasterSliderShows(fadeAt(beats), "read from right to left", fromEnd = true)
        beats = 6.0
        frames(2)
        assertMasterSliderShows(fadeAt(beats), "read from right to left, after the fade fell", fromEnd = true)
    }

    /**
     * Contracts/automation-ui.md §10: while a hand holds a slider that has a source, its handle stands at the value
     * the hand reported last. The rail's lit part ends under that handle, and both are the source's again once the
     * finger lifts where the volume keeps its source.
     */
    @Test
    fun aHandThatMovesAPlayingMasterSliderHasItsHandleAndItsLitPartUntilItLifts() = runComposeUiTest {
        // The source holds eighty percent whatever the hand does.
        setMasterSlider(composed = FAR_PERCENT, live = live { HELD_PERCENT })
        frames(2)
        assertMasterSliderShows(HELD_PERCENT, "at its source's value")
        // A finger comes down on the slider's middle and moves toward its left end: past the slop, then as far again.
        val way = with(pixelDensity) { HAND_WAY.toPx() }
        onNodeWithTag(SLIDER).performTouchInput {
            down(center)
            moveBy(Offset(-(slopPx + way), 0f))
            moveBy(Offset(-way, 0f))
        }
        // Material's slider takes its drag in a coroutine of its own: it runs before the frames that show it.
        waitForIdle()
        frames(2)
        assertTrue(volumes.isNotEmpty(), "the drag reported no volume")
        val set = volumes.last().toFloat()
        assertTrue(abs(set - HELD_PERCENT) > 10f, "the case's own ground: the finger holds the handle at the source's value, $set percent")
        assertMasterSliderShows(set, "under the finger")
        onNodeWithTag(SLIDER).performTouchInput { up() }
        waitForIdle()
        frames(2)
        assertMasterSliderShows(HELD_PERCENT, "once the finger lifted")
    }

    /** Spec FR-042: the handle glides to the curve's value when the volume's automation goes on, and the rail's lit part with it. */
    @Test
    fun whenItsAutomationGoesOnTheMasterSliderGlidesToItsCurveWithItsRailsLitPart() = runComposeUiTest {
        val from = HELD_PERCENT / 100f
        val to = COMPOSED_PERCENT / 100f
        setMasterSlider(composed = HELD_PERCENT.roundToInt(), live = null, follows = false)
        frames(2)
        assertMasterSliderShows(HELD_PERCENT, "at the stored volume")
        // The automation goes on while the project is stopped: the slider has composed the curve's value.
        runOnUiThread {
            composedPercent = COMPOSED_PERCENT
            masterFollows = true
        }
        frames(2)
        val first = assertNotNull(masterSliderSeen(), "no handle is seen as the glide sets out")
        assertTrue(settingOut(wayGone(first.handle, from, to)), "the handle did not set out from the stored volume: $first")
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        val midway = assertNotNull(masterSliderSeen(), "no handle is seen half the standard time in")
        assertTrue(wellOnItsWay(wayGone(midway.handle, from, to)), "half the standard time in the handle is not about half of its way: $midway")
        assertTrue(midway.litToTheHandle(fromEnd = false), "the rail's lit part went ahead of the gliding handle: $midway")
        mainClock.advanceTimeBy(GLIDE_MILLIS)
        assertMasterSliderShows(COMPOSED_PERCENT.toFloat(), "once the glide is over")
        assertTrue(volumes.isEmpty(), "a slider that glides to its curve reported a volume: $volumes")
    }

    /**
     * What the bar's master volume is told, inline and in its pop-up: the volume it composes, its volume's automation
     * (null on a bar that offers none), whether the project plays, and what its bar shares for its automation where a
     * case says that itself; where none does, the fade's values, read while the project plays, and no commands.
     */
    private var barPercent by mutableIntStateOf(FAR_PERCENT)
    private var barAutomation by mutableStateOf<ControlAutomationUi?>(ControlAutomationUi(AutomationTarget.MasterVolume))
    private var barPlaying by mutableStateOf(false)
    private var barControls by mutableStateOf<ControlAutomation?>(null)

    /**
     * Counts the compositions of the inline form's own body ([CountingElement]): the form hands its modifier to its row,
     * and asks in that body for its percentage's source.
     */
    private val inlineRow = CountingElement()

    /** A menu's commands that do nothing: with them a bar offers its volume's automation, and the slider stands in its own menu. */
    private val commands = AutomationCallbacks.None.copy(onShow = {})

    /**
     * The two ways a bar hands its master volume its automation, each with its words for a failure: with no commands,
     * where the slider stands in a plain box, and with its menu's commands, where it stands in its menu.
     */
    private val shared = listOf(
        "on a bar that gives no commands" to ControlAutomation.None,
        "on a bar that gives its menu's commands" to ControlAutomation(callbacks = commands),
    )

    /**
     * The two bars whose master volume has no source although the project plays, each with its words for a failure:
     * one whose volume follows no curve, and one that offers no automation.
     */
    private val sourceless = listOf(
        "of a volume that follows no curve, while the project plays" to ControlAutomationUi(masterVolume),
        "of a bar that offers no automation" to null,
    )

    /** The wide bar's master volume, the slider with its percentage, as the bar hands it its volume's automation. */
    private fun ComposeUiTest.setInlineMaster() {
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                ground = TembraTheme.colors.surface
                lit = TembraTheme.colors.primary
                rail = TembraTheme.colors.surfaceContainerHighest
                val playing = barPlaying
                val following = remember(playing) { ControlAutomation(values = masterValues, playing = playing) }
                Box(Modifier.width(INLINE_WIDTH).background(ground)) {
                    MasterVolumeInline(
                        percent = barPercent,
                        onVolume = { volumes += it },
                        modifier = inlineRow.testTag(INLINE),
                        automation = barAutomation,
                        controls = barControls ?: following,
                    )
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /** Where the node tagged [tag] stands on the screen and how large it is, in pixels: its own layout, whichever window holds it. */
    private fun ComposeUiTest.screenBounds(tag: String): Rect {
        val node = onNodeWithTag(tag).fetchSemanticsNode()
        return Rect(node.positionOnScreen, node.size.toSize())
    }

    /**
     * The bar's slider carries its volume's mark as every control does, in the top corner of its own room, which is
     * where the inline form begins: nothing else of the form changes for it. Stopped it reads no source; while the
     * project plays its handle and its rail's lit part fall with the fade.
     */
    @Test
    fun theBarsSliderCarriesItsVolumesMarkAndFallsWithItsCurveWhileTheProjectPlays() = runComposeUiTest {
        beats = 2.0
        setInlineMaster()
        frames(2)
        val plain = onNodeWithTag(INLINE).captureToImage().toPixelMap()
        runOnUiThread { barAutomation = masterFollowed }
        frames(2)
        val marked = onNodeWithTag(INLINE).captureToImage().toPixelMap()
        assertEquals(plain.width to plain.height, marked.width to marked.height, "the mark changed the inline form's size")
        val corner = with(pixelDensity) { (AutomationMarkDefaults.Inset * 2 + AutomationMarkDefaults.Size).roundToPx() }
        val drawn = mutableListOf<Pair<Int, Int>>()
        for (y in 0 until plain.height) {
            for (x in 0 until plain.width) {
                if (marked[x, y].distanceTo(plain[x, y]) > PIXEL_TOLERANCE) drawn += x to y
            }
        }
        assertTrue(drawn.isNotEmpty(), "the bar's slider carries no mark of a volume that follows its curve")
        assertTrue(drawn.all { (x, y) -> x < corner && y < corner }, "more than the top corner of the slider's room changed for its mark: ${drawn.filterNot { (x, y) -> x < corner && y < corner }.take(8)}")
        assertEquals(0, transport.reads, "the stopped bar's slider read the playing source")

        runOnUiThread { barPlaying = true }
        frames(2)
        assertTrue(transport.reads > 0, "the playing bar's slider read no source")
        assertMasterSliderShows(fadeAt(beats), "while the project plays", tag = PerfAnchors.TRANSPORT_MASTER)
        beats = 6.0
        frames(2)
        assertMasterSliderShows(fadeAt(beats), "after the fade fell", tag = PerfAnchors.TRANSPORT_MASTER)
        assertTrue(volumes.isEmpty(), "a slider that only shows its curve reported a volume: $volumes")
    }

    /**
     * The Phase 9 review's R5: given its volume's automation the inline form holds its slider in a box, or in its
     * menu, that carries the slider's room, where without it the slider carries that room itself. For a volume without
     * a curve, which shows no mark, nothing of the form differs from the form of a bar that offers no automation: the
     * slider and the percentage are measured and placed as they were, and the form's picture is the same to the pixel.
     */
    @Test
    fun givenItsVolumesAutomationTheBarsInlineFormIsMeasuredPlacedAndDrawnAsItWasWithoutIt() = runComposeUiTest {
        barAutomation = null
        setInlineMaster()
        frames(2)
        val plain = capture(INLINE)
        val slider = screenBounds(PerfAnchors.TRANSPORT_MASTER)
        val percent = screenBounds(MASTER_PERCENT_TAG)
        for ((onBar, handed) in shared) {
            runOnUiThread {
                barAutomation = ControlAutomationUi(masterVolume)
                barControls = handed
            }
            frames(2)
            assertEquals(slider, screenBounds(PerfAnchors.TRANSPORT_MASTER), "the slider is measured or placed anew $onBar")
            assertEquals(percent, screenBounds(MASTER_PERCENT_TAG), "the percentage is measured or placed anew $onBar")
            val unlike = capture(INLINE).differenceFrom(plain)
            assertEquals(0f, unlike, "the inline form is drawn otherwise $onBar: $unlike of its pixels differ")
        }
        assertEquals(0, transport.reads, "a stopped bar read the playing source")
        assertTrue(volumes.isEmpty(), "a bar that was only shown reported a volume: $volumes")
    }

    /**
     * Spec FR-040, the Phase 9 review's R2: the percentage beside the bar's slider is written from the volume's source
     * at each frame, as the handle beside it is drawn. The form first composes, stopped, the volume the fade has at
     * the script's place; playing, it composes a volume far from it, and the words on show are the source's, written
     * as the composed ones were at the end of the same room. What the text holds stays the composed words, which a
     * screen reader skips as before. The count is of the inline form's own body ([inlineRow]), which asks for the
     * percentage's source; the percentage's own body is counted in
     * [theMasterVolumesPercentageIsWrittenFromItsSourceWithoutItsOwnBodyComposingAgain].
     */
    @Test
    fun whilePlayingTheBarsPercentageIsDrawnFromItsVolumesSourceWithoutComposingAgain() = runComposeUiTest {
        // Two beats in, the fade has fallen to eighty percent: what the stopped bar has composed.
        beats = 2.0
        val heard = fadeAt(beats).roundToInt()
        barPercent = heard
        barAutomation = masterFollowed
        setInlineMaster()
        frames(2)
        val asComposed = capture(MASTER_PERCENT_TAG)
        assertEquals(0, transport.reads, "the stopped bar's percentage read the playing source")
        // The project plays, and what the bar composes is far from the fade.
        runOnUiThread {
            barPercent = FAR_PERCENT
            barPlaying = true
        }
        frames(2)
        val composed = inlineRow.asked
        val read = transport.reads
        assertTrue(composed > 0 && read > 0)
        val shown = capture(MASTER_PERCENT_TAG)
        val unlike = shown.differenceFrom(asComposed)
        assertTrue(unlike < SAME, "the playing percentage does not read as its source's value composed does: $unlike of the pixels differ")
        repeat(FRAMES) {
            beats += 4.0 / FRAMES
            mainClock.advanceTimeByFrame()
        }
        assertTrue(transport.reads >= read + FRAMES - 1, "the source was not read once a frame: ${transport.reads - read} reads in $FRAMES frames")
        assertEquals(composed, inlineRow.asked, "the inline form composed again while only its volume's source changed")
        // Other words, forty percent: another picture, still nothing composed.
        frames(1)
        val moved = capture(MASTER_PERCENT_TAG).differenceFrom(shown)
        assertTrue(moved > CHANGED, "the percentage still shows what it had before its source changed: $moved of the pixels differ")
        assertEquals(composed, inlineRow.asked, "the inline form composed again for its new words")
        // The words the text holds stay the composed ones, and a screen reader still skips them.
        onNodeWithTag(MASTER_PERCENT_TAG)
            .assertTextEquals(TransportCopy.masterVolumePercent(FAR_PERCENT))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
        assertTrue(volumes.isEmpty(), "a bar that only shows its volume's curve reported a volume: $volumes")
    }

    /**
     * Without a source the bar's percentage is the composed text alone, exactly what it was: stopped under a curve
     * that is on, playing with a volume that follows no curve, and on a bar that offers no automation, it reads no
     * source and shows the composed words, in one and the same picture, and stopped nothing composes as frames pass.
     */
    @Test
    fun withoutASourceTheBarsPercentageIsTheComposedOne() = runComposeUiTest {
        // The fade stands at eighty percent here: a percentage that read it would not show the composed thirty.
        beats = 2.0
        barPercent = COMPOSED_PERCENT
        barAutomation = masterFollowed
        setInlineMaster()
        frames(2)
        val composed = inlineRow.asked
        val shown = capture(MASTER_PERCENT_TAG)
        frames(FRAMES)
        assertEquals(0, transport.reads, "a stopped bar's percentage read the playing source")
        assertEquals(composed, inlineRow.asked, "an inline form without a source composed again as frames passed")
        val still = capture(MASTER_PERCENT_TAG).differenceFrom(shown)
        assertTrue(still < SAME, "the stopped bar's percentage changed as frames passed: $still of the pixels differ")
        for ((what, automation) in sourceless) {
            runOnUiThread {
                barAutomation = automation
                barPlaying = true
            }
            frames(FRAMES)
            assertEquals(0, transport.reads, "the percentage $what read a source")
            val unlike = capture(MASTER_PERCENT_TAG).differenceFrom(shown)
            assertTrue(unlike < SAME, "the percentage $what is not the composed one: $unlike of the pixels differ")
            onNodeWithTag(MASTER_PERCENT_TAG)
                .assertTextEquals(TransportCopy.masterVolumePercent(COMPOSED_PERCENT))
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
        }
    }

    private val percentSize = CountingSize(PERCENT_WIDTH, PERCENT_HEIGHT)

    /**
     * The master volume's percentage by itself, composed at [FAR_PERCENT]. The text builds its chain on the counting
     * size, so [CountingSize.chains] tells how often its own body composed: a count that nothing takes of it inside
     * the inline form or the pop-up, which hand it no modifier.
     */
    private fun ComposeUiTest.setMasterPercent(live: LiveValue?) {
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                Box(Modifier.background(TembraTheme.colors.surface)) {
                    MasterVolumePercent(percent = FAR_PERCENT, modifier = percentSize, live = live)
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /**
     * The count the bar's two forms cannot take of their percentage (the Phase 9 review's R2): the body of
     * [MasterVolumePercent] does not compose again as its source's words change, and the words the text holds stay
     * the composed ones.
     */
    @Test
    fun theMasterVolumesPercentageIsWrittenFromItsSourceWithoutItsOwnBodyComposingAgain() = runComposeUiTest {
        // Two beats in, the fade stands at eighty percent; the text has composed ten.
        beats = 2.0
        setMasterPercent(live(::fadeAt))
        frames(2)
        val composed = percentSize.chains
        val read = transport.reads
        assertTrue(composed > 0 && read > 0)
        val shown = capture(MASTER_PERCENT_TAG)
        repeat(FRAMES) {
            beats += 4.0 / FRAMES
            mainClock.advanceTimeByFrame()
        }
        assertTrue(transport.reads >= read + FRAMES - 1, "the source was not read once a frame: ${transport.reads - read} reads in $FRAMES frames")
        assertEquals(composed, percentSize.chains, "the percentage composed again while only its source's value changed")
        // Other words, forty percent for eighty: another picture, still nothing composed.
        frames(1)
        val moved = capture(MASTER_PERCENT_TAG).differenceFrom(shown)
        assertTrue(moved > CHANGED, "the percentage still shows what it had before its source changed: $moved of the pixels differ")
        assertEquals(composed, percentSize.chains, "the percentage composed again for its new words")
        onNodeWithTag(MASTER_PERCENT_TAG).assertTextEquals(TransportCopy.masterVolumePercent(FAR_PERCENT))
    }

    /**
     * The phone bar's pop-up above an anchor at the window's bottom start, where the speaker button stands in the bar,
     * told what the inline form is told ([barPercent], [barAutomation], [barPlaying], [barControls]). The pop-up is a
     * window of its own: it opens and takes its place while the clock runs by itself, as the bar's own tests open it,
     * and the clock is stopped then. A frame's tick that started before that would be ended, as a test ends every
     * endless animation that starts while its clock runs by itself: so a case sets the pop-up for a stopped project,
     * which has no tick, and starts the playback afterwards.
     */
    private fun ComposeUiTest.setPopupMaster() {
        setContent {
            TembraTheme {
                val playing = barPlaying
                val following = remember(playing) { ControlAutomation(values = masterValues, playing = playing) }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
                    Box(Modifier.padding(start = POPUP_ANCHOR_START, bottom = POPUP_ANCHOR_BOTTOM).size(POPUP_ANCHOR)) {
                        MasterVolumePopup(
                            percent = barPercent,
                            onVolume = { volumes += it },
                            onDismiss = {},
                            clearance = POPUP_CLEARANCE,
                            automation = barAutomation,
                            controls = barControls ?: following,
                        )
                    }
                }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
    }

    /**
     * Waits until the picture of the pop-up's percentage is one that [shows] what a case expects, and gives that
     * picture; fails with [what] when none comes. A pop-up's picture is the display's, which follows the frame that
     * asked for it and not the clock's step. Nothing here moves the frozen clock or composes anything.
     */
    private fun ComposeUiTest.awaitPopupPercent(what: String, shows: (ImageBitmap) -> Boolean): ImageBitmap {
        lateinit var seen: ImageBitmap
        try {
            waitUntil(timeoutMillis = DRAW_TIMEOUT_MILLIS) {
                seen = capture(MASTER_PERCENT_TAG)
                shows(seen)
            }
        } catch (timeout: ComposeTimeoutException) {
            fail(what)
        }
        return seen
    }

    /**
     * Spec FR-040, the Phase 9 review's R2: the percentage in the phone bar's pop-up is written from the volume's
     * source at each frame, as the handle beside it is drawn. The pop-up first composes, stopped, the volume the fade
     * has at the script's place; playing, it composes a volume far from it, and the words on show are the source's,
     * written as the composed ones were, and change with the source while the words the text holds stay the composed
     * ones. No counter reaches into the pop-up, which takes no modifier: that its text's body does not compose again
     * is held by [theMasterVolumesPercentageIsWrittenFromItsSourceWithoutItsOwnBodyComposingAgain].
     */
    @Test
    fun whilePlayingThePopUpsPercentageIsDrawnFromItsVolumesSourceWhileItsOwnWordsStayTheComposedOnes() = runComposeUiTest {
        // Two beats in, the fade has fallen to eighty percent: what the stopped bar's pop-up has composed.
        beats = 2.0
        val heard = fadeAt(beats).roundToInt()
        barPercent = heard
        barAutomation = masterFollowed
        setPopupMaster()
        frames(2)
        val asComposed = capture(MASTER_PERCENT_TAG)
        assertEquals(0, transport.reads, "the stopped pop-up read the playing source")
        // The project plays, and what the pop-up composes is far from the fade.
        runOnUiThread {
            barPercent = FAR_PERCENT
            barPlaying = true
        }
        frames(2)
        onNodeWithTag(MASTER_PERCENT_TAG).assertTextEquals(TransportCopy.masterVolumePercent(FAR_PERCENT))
        val read = transport.reads
        assertTrue(read > 0, "the playing pop-up read no source")
        val shown = awaitPopupPercent("the playing percentage does not read as its source's value composed does") { it.differenceFrom(asComposed) < SAME }
        repeat(FRAMES) {
            beats += 4.0 / FRAMES
            mainClock.advanceTimeByFrame()
        }
        assertTrue(transport.reads >= read + FRAMES - 1, "the source was not read once a frame: ${transport.reads - read} reads in $FRAMES frames")
        // Other words, forty percent: another picture, and the words the text holds are the composed ones still.
        frames(1)
        awaitPopupPercent("the percentage still shows what it had before its source changed") { it.differenceFrom(shown) > CHANGED }
        onNodeWithTag(MASTER_PERCENT_TAG)
            .assertTextEquals(TransportCopy.masterVolumePercent(FAR_PERCENT))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
        assertTrue(volumes.isEmpty(), "a pop-up that only shows its volume's curve reported a volume: $volumes")
    }

    /**
     * Without a source the pop-up's percentage is the composed text alone, exactly what it was: stopped under a curve
     * that is on, playing with a volume that follows no curve, and on a bar that offers no automation, it reads no
     * source and shows the composed words, in one and the same picture.
     */
    @Test
    fun withoutASourceThePopUpsPercentageIsTheComposedOne() = runComposeUiTest {
        // The fade stands at eighty percent here: a percentage that read it would not show the composed thirty.
        beats = 2.0
        barPercent = COMPOSED_PERCENT
        barAutomation = masterFollowed
        setPopupMaster()
        frames(FRAMES)
        assertEquals(0, transport.reads, "a stopped pop-up read the playing source")
        val shown = capture(MASTER_PERCENT_TAG)
        for ((what, automation) in sourceless) {
            runOnUiThread {
                barAutomation = automation
                barPlaying = true
            }
            frames(FRAMES)
            assertEquals(0, transport.reads, "the percentage $what read a source")
            awaitPopupPercent("the percentage $what is not the composed one") { it.differenceFrom(shown) < SAME }
            onNodeWithTag(MASTER_PERCENT_TAG)
                .assertTextEquals(TransportCopy.masterVolumePercent(COMPOSED_PERCENT))
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
        }
    }

    /**
     * The Phase 9 review's R5 for the pop-up: given its volume's automation the pop-up holds its slider in a box, or in
     * its menu, that carries the slider's 200 dp, where without it the slider carries them itself. For a volume
     * without a curve the card, the slider and the percentage are measured and placed as on a bar that offers no
     * automation.
     */
    @Test
    fun givenItsVolumesAutomationThePopUpsSliderAndPercentageAreMeasuredAndPlacedAsTheyWereWithoutIt() = runComposeUiTest {
        barAutomation = null
        setPopupMaster()
        frames(2)
        val card = screenBounds(MASTER_POPUP_TAG)
        val slider = screenBounds(PerfAnchors.TRANSPORT_MASTER)
        val percent = screenBounds(MASTER_PERCENT_TAG)
        for ((onBar, handed) in shared) {
            runOnUiThread {
                barAutomation = ControlAutomationUi(masterVolume)
                barControls = handed
            }
            frames(2)
            assertEquals(card, screenBounds(MASTER_POPUP_TAG), "the pop-up's card is measured or placed anew $onBar")
            assertEquals(slider, screenBounds(PerfAnchors.TRANSPORT_MASTER), "the pop-up's slider is measured or placed anew $onBar")
            assertEquals(percent, screenBounds(MASTER_PERCENT_TAG), "the pop-up's percentage is measured or placed anew $onBar")
        }
        assertTrue(volumes.isEmpty(), "a pop-up that was only shown reported a volume: $volumes")
    }

    // --- An effect's plot (FR-040; research R19; T087) -----------------------------------------------------------------

    private val plotSize = CountingSize(PLOT_WIDTH, PLOT_HEIGHT)

    /** The plot's unit square lies this far inside its box at the sides and at the bottom, and this far at the top. */
    private var plotSide = 0.dp
    private var plotTop = 0.dp

    /**
     * An equaliser whose third band is a bell 12 dB up, stored at 10 kHz; the other three stand at the plot's two
     * ends, clear of where the bell is taken and of where its curve is read.
     */
    private val equaliser = EqSettings.Default
        .withBand(0) { it.copy(frequencyHz = 22f) }
        .withBand(1) { it.copy(frequencyHz = 30f) }
        .withBand(BAND) { it.copy(frequencyHz = STORED_HZ, gainDb = BELL_DB) }
        .withBand(3) { it.copy(frequencyHz = 18_000f) }
    private val bell = EqSettings.frequency(BAND)

    /** The equaliser's values as the session hands them to its plot: the stored ones, and over them the bell's frequency from [sweep] at the audible place. */
    private fun liveEqualiser(sweep: (beats: Double) -> Float): LiveSettings {
        val snapshot = TransportSnapshot()
        val stored = equaliser.values(TimeSignature.Default)
        val parameters = EffectType.ParametricEq.parameters
        val bellAt = BAND * parameters.size + parameters.indexOf(bell.id)
        return LiveSettings { frameNanos, into ->
            transport.read(frameNanos, snapshot)
            stored.copyInto(into, endIndex = minOf(stored.size, into.size))
            if (bellAt < into.size) into[bellAt] = sweep(snapshot.positionBeats)
        }
    }

    /** The equaliser's plot alone, as its card gives it its size, under the plot tests' stand-ins for its curve and its ground. */
    private fun ComposeUiTest.setPlot(live: LiveSettings?) {
        val effect = RackFixtures.effect(CARD, EffectType.ParametricEq, settings = equaliser)
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalDawColors provides PlotColors) {
                    pixelDensity = LocalDensity.current
                    plotSide = TembraTheme.spacing.lg
                    plotTop = TembraTheme.spacing.md
                    Box(Modifier.background(TembraTheme.colors.surface)) {
                        EffectPlot(
                            effect = effect,
                            callbacks = RackCallbacks.None,
                            telemetry = RackFixtures.NoTelemetry,
                            spectrum = RackFixtures.NoSpectrum,
                            tempo = Tempo.Default,
                            signature = TimeSignature.Default,
                            modifier = plotSize,
                            owner = RackFixtures.OWNER,
                            live = live,
                        )
                    }
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /** Where the middle of the bell's node stands along the plot's unit square: 0 at its left edge, 1 at its right. */
    private fun ComposeUiTest.nodeAlong(): Float {
        val plot = onNodeWithTag(EffectsTestTags.plot(CARD)).getUnclippedBoundsInRoot()
        val node = onNodeWithTag(EffectsTestTags.handle(CARD, EqPlot.nodeId(BAND))).getUnclippedBoundsInRoot()
        return ((node.left + node.right) / 2 - plot.left - plotSide) / (plot.width - plotSide * 2)
    }

    /**
     * The height of the plot's curve in the pixel column of [x] of its unit square, 0 at the square's bottom and 1 at
     * its top: the middle of the rows the curve's stroke covers there, not a number where it covers none. For a column
     * clear of every node.
     */
    private fun ComposeUiTest.curveDrawnAt(x: Float): Float {
        val image = onNodeWithTag(EffectsTestTags.plot(CARD)).captureToImage().toPixelMap()
        val side = with(pixelDensity) { plotSide.toPx() }
        val top = with(pixelDensity) { plotTop.toPx() }
        val bottom = image.height - side
        val column = (side + x * (image.width - 2 * side)).toInt().coerceIn(0, image.width - 1)
        var rows = 0
        var sum = 0f
        for (row in top.toInt().coerceAtLeast(0)..bottom.toInt().coerceAtMost(image.height - 1)) {
            val pixel = image[column, row]
            if (pixel.green - maxOf(pixel.red, pixel.blue) < CURVE_STROKE) continue
            rows++
            sum += row + 0.5f
        }
        return if (rows == 0) Float.NaN else (bottom - sum / rows) / (bottom - top)
    }

    /** The height the plot mathematics give the curve of [settings] at [x] of the unit square. */
    private fun curveOf(settings: EqSettings, x: Float): Float =
        PlotFrame().also { settings.fillPlot(Tempo.Default, TimeSignature.Default, it) }.curves[0].toCurve().yAt(x)

    /** The bell's node stands at [hz], and the curve a little to its left is the curve of the equaliser with the bell there. */
    private fun ComposeUiTest.assertPlotShowsTheBellAt(hz: Float, what: String) {
        val x = PlotAxis.frequency(hz)
        val node = nodeAlong()
        assertTrue(abs(node - x) < NODE_TOLERANCE, "$what: the node stands at $node of the plot, not at $x, where $hz Hz lies")
        val beside = x - BESIDE_NODE
        val expected = curveOf(equaliser.withBand(BAND) { it.copy(frequencyHz = hz) }, beside)
        val drawn = curveDrawnAt(beside)
        assertTrue(abs(drawn - expected) < CURVE_TOLERANCE, "$what: the curve beside the node is drawn at $drawn, not at $expected")
    }

    @Test
    fun whilePlayingAnEqualisersNodeAndCurveAreDrawnFromItsLiveSettingsWithoutComposingAgain() = runComposeUiTest {
        // An octave up a beat from 100 Hz; the stored bell stands far above, at 10 kHz.
        val sweep = { at: Double -> SWEPT_FROM_HZ * 2f.pow(at.toFloat()) }
        setPlot(liveEqualiser(sweep))
        frames(2)
        assertPlotShowsTheBellAt(sweep(beats), "at the script's start")
        assertFalse(abs(nodeAlong() - PlotAxis.frequency(STORED_HZ)) < NODE_TOLERANCE, "the node stands at the stored frequency while a source is read")
        val composed = plotSize.chains
        val read = transport.reads
        val frame = transport.lastFrameNanos
        assertTrue(composed > 0 && read > 0)
        repeat(FRAMES) {
            beats += 2.0 / FRAMES
            mainClock.advanceTimeByFrame()
        }
        // The nodes' places and the two drawings of one frame ask the source once between them.
        val asked = transport.reads - read
        assertTrue(asked >= FRAMES - 1 && asked <= FRAMES + 1, "the source was not read once a frame: $asked reads in $FRAMES frames")
        assertTrue(transport.lastFrameNanos > frame, "the source was not read with the frame's time")
        assertEquals(composed, plotSize.chains, "the plot composed again while only its source's values changed")
        frames(1)
        assertPlotShowsTheBellAt(sweep(beats), "two beats on")

        // A jump of the source is on show in the frame it is read in: the plot's glide is for composed changes.
        beats += 1.5
        frames(2)
        assertPlotShowsTheBellAt(sweep(beats), "two frames after a jump of the source")
        assertEquals(composed, plotSize.chains, "the plot composed again for its source's jump")
    }

    @Test
    fun withoutASourceThePlotShowsItsComposedSettings() = runComposeUiTest {
        setPlot(live = null)
        // An opening plot draws its curve in over the standard time.
        mainClock.advanceTimeBy(DRAWN_IN_MS)
        val composed = plotSize.chains
        frames(FRAMES)
        assertEquals(0, transport.reads)
        assertEquals(composed, plotSize.chains, "a plot without a source composed again as frames passed")
        assertPlotShowsTheBellAt(STORED_HZ, "without a source")
    }

    private val swept = AutomationTarget.EffectKnob(RackFixtures.Track, RackFixtures.id(CARD), SettingKey.of(bell))

    /** The track's equaliser in its rack, the bell's frequency following a curve from 100 Hz to 1.6 kHz over eight beats. */
    private val equalised: Project = Project.new(ProjectId("p"), "Mix")
        .copy(tracks = persistentListOf(Track.new(track, "Drums", 0).copy(effects = EffectRack(chain = persistentListOf(Effect(id = swept.effect, settings = equaliser))))))
        .withAutomation(swept, AutomationCurve(on = true, points = persistentListOf(AutomationPoint(Beats(0.0), SWEPT_FROM_HZ), AutomationPoint(Beats(8.0), SWEPT_TO_HZ))))
    private val equaliserValues = AutomationTelemetry(project = { equalised }) { frameNanos ->
        transport.read(frameNanos, place)
        place.positionBeats
    }

    /** The equaliser's card on a screen whose project plays, the bell's band selected: its plot and the band's knobs are given their sources by the card. */
    private fun ComposeUiTest.setCard() {
        val effect = RackFixtures.effect(CARD, EffectType.ParametricEq, settings = equaliser, selectedBand = BAND, id = swept.effect)
            .copy(automation = persistentMapOf(swept.key to ControlAutomationUi(swept, mark = AutomationMark.On, hasCurve = true, on = true)))
        val controls = ControlAutomation(values = equaliserValues, playing = true)
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                plotSide = TembraTheme.spacing.lg
                lit = TembraTheme.colors.primary
                unlit = TembraTheme.colors.outlineVariant
                Box(Modifier.width(CARD_WIDTH)) {
                    EffectCard(
                        effect = effect,
                        index = CARD,
                        callbacks = RackCallbacks.None,
                        telemetry = RackFixtures.NoTelemetry,
                        spectrum = RackFixtures.NoSpectrum,
                        layout = RackLayout.from(CARD_WIDTH, CARD_WINDOW),
                        tempo = Tempo.Default,
                        signature = TimeSignature.Default,
                        owner = RackFixtures.OWNER,
                        controls = controls,
                        rack = swept.rack,
                    )
                }
            }
        }
        mainClock.autoAdvance = false
    }

    @Test
    fun onAPlayingCardTheNodeTravelsAndTheSelectedBandsFrequencyKnobTurnsWithIt() = runComposeUiTest {
        val knob = EffectsTestTags.knob(CARD, bell.id)
        setCard()
        frames(3)
        assertTrue(transport.reads > 0, "the playing card read no source")
        var node = nodeAlong()
        assertTrue(abs(node - PlotAxis.frequency(SWEPT_FROM_HZ)) < NODE_TOLERANCE, "the node stands at $node of the plot, not where the curve begins")
        assertTrue(pointerAt(bell.travelOf(SWEPT_FROM_HZ), knob), "the Frequency knob does not stand where the curve begins")
        // The curve's end: the node and the knob are there in the frames that follow, neither eased.
        beats = 8.0
        frames(2)
        node = nodeAlong()
        assertTrue(abs(node - PlotAxis.frequency(SWEPT_TO_HZ)) < NODE_TOLERANCE, "the node stands at $node of the plot, not at the curve's end")
        assertTrue(pointerAt(bell.travelOf(SWEPT_TO_HZ), knob), "the Frequency knob did not turn to the curve's end with the node")
        assertFalse(litAt(bell.travelOf(STORED_HZ) - NEAR_TRAVEL, knob), "the Frequency knob is lit up to the stored frequency while its curve plays")
    }

    // --- The glide to the curve when automation goes on (FR-042, FR-057) ------------------------------------------------

    /** Whether the setting of the control under test follows its curve, as its screen's state says it. */
    private var follows by mutableStateOf(false)

    /** What that control has composed: the stored value until the automation goes on, the curve's at the playhead from then on. */
    private var composedValue by mutableFloatStateOf(0f)

    /** That control's source: none while the project is stopped, and none for a setting that follows no curve. */
    private var playingSource by mutableStateOf<LiveValue?>(null)

    /**
     * The theme with the motion token's standard time run evenly, as the knob's own tests run it, so that the share of
     * the time is the share of the way, and with reduce motion as given whatever the device says.
     */
    @Composable
    private fun GlideTheme(reduceMotion: Boolean, content: @Composable () -> Unit) {
        TembraTheme {
            CompositionLocalProvider(LocalTembraMotion provides TembraMotion(standardEasing = LinearEasing, reduceMotion = reduceMotion), content = content)
        }
    }

    /**
     * The automation goes on, in one step of the screen's state: the setting follows its curve and its control has
     * composed the curve's value, [curve]. With [source] the project plays and the control is given its source too.
     */
    private fun ComposeUiTest.automationGoesOn(curve: Float, source: LiveValue? = null) = runOnUiThread {
        composedValue = curve
        playingSource = source
        follows = true
    }

    /** How much of the way from [from] to [to] a handle seen at [seen] has gone; not a number when none was seen. */
    private fun wayGone(seen: Float, from: Float, to: Float): Float = (seen - from) / (to - from)

    /** True for a handle that has not left where it stood by more than a glide's first frames take it. */
    private fun settingOut(way: Float): Boolean = abs(way) < SET_OUT

    /** True for a handle that stands between the two ends of its way and clear of both. */
    private fun wellOnItsWay(way: Float): Boolean = way > WELL_INSIDE && way < 1f - WELL_INSIDE

    /** A fader that has composed [stored] and whose setting has a curve: followed or not as [following] says. A hand's move is answered as its screen answers it. */
    private fun ComposeUiTest.setGlidingFader(stored: Float, reduceMotion: Boolean = false, following: Boolean = false) {
        composedValue = stored
        follows = following
        playingSource = null
        mainClock.autoAdvance = false
        setContent {
            GlideTheme(reduceMotion) {
                pixelDensity = LocalDensity.current
                slopPx = LocalViewConfiguration.current.touchSlop
                ground = TembraTheme.colors.surface
                handleLine = TembraTheme.colors.onSurface
                Box(Modifier.background(ground)) {
                    Fader(
                        value = composedValue,
                        // The hand wins (spec FR-041): the value is the hand's and the setting's automation goes off.
                        onValue = {
                            offered += it
                            composedValue = it
                            follows = false
                            playingSource = null
                        },
                        onSettled = { settled++ },
                        description = "Drums, gain",
                        readout = FaderScale.Gain.gainOf(composedValue).readout,
                        modifier = Modifier.size(FaderDefaults.HandleWidth, FADER_HEIGHT),
                        testTag = FADER,
                        live = playingSource,
                        followsCurve = follows,
                    )
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /**
     * Where the handle of the fader tagged [tag] is seen along its throw, 0 at the bottom and 1 at the top; not a number
     * when no handle is seen. The middle of the handle's line, read in the fader's own picture in the column
     * [handleAt] probes, where nothing else of a fader is light.
     */
    private fun ComposeUiTest.handleThrow(tag: String = FADER): Float {
        val pixels = onNodeWithTag(tag).captureToImage().toPixelMap()
        val x = (pixels.width * HANDLE_LINE_AT).toInt()
        var first = -1
        var last = -1
        for (y in 0 until pixels.height) {
            if (!pixels[x, y].isCloserTo(handleLine, ground)) continue
            if (first < 0) first = y
            last = y
        }
        if (first < 0) return Float.NaN
        val handle = with(pixelDensity) { FaderDefaults.HandleHeight.toPx() }
        return 1f - ((first + last + 1) / 2f - handle / 2f) / (pixels.height - handle)
    }

    @Test
    fun whenAutomationGoesOnTheFaderGlidesToItsCurveAndWhenItGoesOffItStaysWhereItIs() = runComposeUiTest {
        val from = FaderScale.Gain.throwOf(FAR_DB)
        val to = FaderScale.Gain.throwOf(CURVE_DB)
        setGlidingFader(stored = FAR_DB)
        frames(2)
        assertTrue(handleAt(FAR_DB), "the handle does not stand at the stored value")
        automationGoesOn(CURVE_DB)
        // The glide sets out from where the handle stood: the curve's value is shown in neither of the first two frames.
        repeat(2) { frame ->
            frames(1)
            val first = wayGone(handleThrow(), from, to)
            assertTrue(settingOut(first), "the handle did not set out from the stored value: it has gone $first of the way after frame ${frame + 1}")
        }
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        val way = wayGone(handleThrow(), from, to)
        assertTrue(wellOnItsWay(way), "half the standard time in the handle has gone $way of the way, not about half of it")
        mainClock.advanceTimeBy(GLIDE_MILLIS)
        assertTrue(handleAt(CURVE_DB), "the handle did not arrive at the curve's value: it stands at ${handleThrow()} of its throw")
        assertTrue(offered.isEmpty(), "a fader that glides to its curve reported a value: $offered")
        // The automation goes off: the setting keeps the value it has there, and the handle its place.
        runOnUiThread { follows = false }
        frames(2)
        assertTrue(handleAt(CURVE_DB), "the handle moved when the automation went off")
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        assertTrue(handleAt(CURVE_DB), "the handle glided away after the automation went off")
    }

    @Test
    fun underReduceMotionTheFaderStandsAtItsCurveAtOnce() = runComposeUiTest {
        setGlidingFader(stored = FAR_DB, reduceMotion = true)
        frames(2)
        automationGoesOn(CURVE_DB)
        // The frame that composes the change and the one that shows it: where a glide has only set out.
        frames(2)
        assertTrue(handleAt(CURVE_DB), "under reduce motion the handle was eased to the curve's value: it stands at ${handleThrow()} of its throw")
    }

    /** An undo, a preset, the playhead moved while stopped: the value changes and the automation's switch does not go on. */
    @Test
    fun aChangeOfAFadersValueThatIsNotAutomationGoingOnIsShownAtOnce() = runComposeUiTest {
        setGlidingFader(stored = FAR_DB, following = true)
        frames(2)
        assertTrue(handleAt(FAR_DB), "a fader that comes on show following its curve does not stand at its value")
        runOnUiThread { composedValue = CURVE_DB }
        frames(2)
        assertTrue(handleAt(CURVE_DB), "a change of the value of a setting that follows its curve glided: the handle stands at ${handleThrow()} of its throw")
        // The same under a curve that is switched off, and the switch going off with a new value.
        runOnUiThread {
            follows = false
            composedValue = OTHER_DB
        }
        frames(2)
        assertTrue(handleAt(OTHER_DB), "a change of the value as the automation went off glided: the handle stands at ${handleThrow()} of its throw")
        runOnUiThread { composedValue = FAR_DB }
        frames(2)
        assertTrue(handleAt(FAR_DB), "a change of the value of a setting whose curve is off glided: the handle stands at ${handleThrow()} of its throw")
    }

    @Test
    fun whileTheProjectPlaysTheFaderGlidesToItsMovingCurveAndJoinsItWithoutAJump() = runComposeUiTest {
        // From unity down, 3 dB a beat; the stored gain stands far below.
        val fade = { at: Double -> -3f * at.toFloat() }
        val from = FaderScale.Gain.throwOf(FAR_DB)
        setGlidingFader(stored = FAR_DB)
        frames(2)
        automationGoesOn(fade(beats), live(fade))
        repeat(2) { frame ->
            frames(1)
            val first = wayGone(handleThrow(), from, FaderScale.Gain.throwOf(fade(beats)))
            assertTrue(settingOut(first), "the handle jumped to its source: it has gone $first of the way after frame ${frame + 1}")
        }
        // The curve moves on under the glide: half the time in the handle is between where it stood and where the curve now is.
        beats = 2.0
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        val way = wayGone(handleThrow(), from, FaderScale.Gain.throwOf(fade(beats)))
        assertTrue(wellOnItsWay(way), "half the standard time in the handle has gone $way of the way to its moving source")
        beats = 4.0
        mainClock.advanceTimeBy(GLIDE_MILLIS)
        assertTrue(handleAt(fade(beats)), "the handle did not join its source at ${fade(beats)} dB: it stands at ${handleThrow()} of its throw")
        // From here it is the source's, frame by frame and never eased.
        beats = 6.0
        frames(2)
        assertTrue(handleAt(fade(beats)), "after the glide the handle does not follow its source to ${fade(beats)} dB")
        assertTrue(offered.isEmpty(), "a fader that glides to its curve reported a value: $offered")
    }

    @Test
    fun aFaderThatAlreadyDrawsFromItsSourceGlidesWhenItsAutomationGoesOn() = runComposeUiTest {
        // A setting that is armed has its source while its automation is off: it says the stored value until the curve is followed.
        var says = FAR_DB
        val source = LiveValue { says }
        val from = FaderScale.Gain.throwOf(FAR_DB)
        val to = FaderScale.Gain.throwOf(0f)
        setGlidingFader(stored = FAR_DB)
        runOnUiThread { playingSource = source }
        frames(2)
        assertTrue(handleAt(FAR_DB), "the handle does not stand at its source's value: it stands at ${handleThrow()} of its throw")
        says = 0f
        automationGoesOn(0f, source)
        // The source says the curve's value from the first frame on; the handle sets out from where it stood all the same.
        repeat(2) { frame ->
            frames(1)
            val first = wayGone(handleThrow(), from, to)
            assertTrue(settingOut(first), "the handle jumped to its source: it has gone $first of the way after frame ${frame + 1}")
        }
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        val way = wayGone(handleThrow(), from, to)
        assertTrue(wellOnItsWay(way), "half the standard time in the handle has gone $way of the way, not about half of it")
        mainClock.advanceTimeBy(GLIDE_MILLIS)
        assertTrue(handleAt(0f), "the handle did not arrive at the curve's value: it stands at ${handleThrow()} of its throw")
        assertTrue(offered.isEmpty(), "a fader that glides to its curve reported a value: $offered")
    }

    @Test
    fun aDragThatStartsUnderAFadersGlideEndsItAndTakesTheHandleFromWhereItStands() = runComposeUiTest {
        val from = FaderScale.Gain.throwOf(FAR_DB)
        val to = FaderScale.Gain.throwOf(CURVE_DB)
        setGlidingFader(stored = FAR_DB)
        frames(2)
        automationGoesOn(CURVE_DB)
        frames(2)
        mainClock.advanceTimeBy(GLIDE_MILLIS / 3)
        val stood = handleThrow()
        assertTrue(wellOnItsWay(wayGone(stood, from, to)), "the case's own ground: the handle is not on its way, it stands at $stood of its throw")
        val throwPx = with(pixelDensity) { (FADER_HEIGHT - FaderDefaults.HandleHeight).toPx() }
        onNodeWithTag(FADER).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slopPx + DRAGGED_THROW * throwPx)))
            up()
        }
        // From the stored value the same drag ends some 15 dB lower, from the curve's some 10 dB higher.
        val expected = FaderTaper.dbOf(stood + DRAGGED_THROW).value
        assertTrue(offered.isNotEmpty(), "the drag reported no value")
        val set = offered.last()
        assertTrue(abs(set - expected) < NEAR_DB, "the drag landed at $set dB, not near $expected: it did not start from where the handle stood")
        assertEquals(1, settled, "one gesture settles once")
        // The hand has the handle: nothing of the glide carries it on.
        frames(2)
        assertTrue(handleAt(set), "the handle does not stand where the hand left it, at $set dB: it stands at ${handleThrow()} of its throw")
        mainClock.advanceTimeBy(GLIDE_MILLIS)
        assertTrue(handleAt(set), "the glide went on after the hand took the handle: it stands at ${handleThrow()} of its throw")
    }

    /** A knob that has composed [stored] and whose setting has a curve that is switched off. */
    private fun ComposeUiTest.setGlidingKnob(stored: Float, reduceMotion: Boolean = false) {
        composedValue = stored
        follows = false
        playingSource = null
        mainClock.autoAdvance = false
        setContent {
            GlideTheme(reduceMotion) {
                pixelDensity = LocalDensity.current
                ground = TembraTheme.colors.surface
                lit = TembraTheme.colors.primary
                unlit = TembraTheme.colors.outlineVariant
                Box(Modifier.background(ground)) {
                    Knob(
                        travel = composedValue,
                        onTravel = { travels += it },
                        onSettled = { settled++ },
                        description = "Drums, Distortion, Tone",
                        readout = "",
                        modifier = Modifier.size(KnobDefaults.Size),
                        testTag = KNOB,
                        live = playingSource,
                        followsCurve = follows,
                    )
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /** Stopped, the curve's value is a new composed travel, and the knob's own turn is the glide. */
    @Test
    fun whenAutomationGoesOnTheKnobTurnsToItsCurveAndWhenItGoesOffItStaysWhereItIs() = runComposeUiTest {
        setGlidingKnob(stored = STORED_TRAVEL)
        frames(2)
        assertTrue(pointerAt(STORED_TRAVEL), "the pointer does not stand at the stored value")
        automationGoesOn(CURVE_TRAVEL)
        repeat(2) { frame ->
            frames(1)
            assertFalse(litAt(LEFT_BEHIND_TRAVEL), "the pointer jumped toward the curve's value in frame ${frame + 1}")
        }
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        assertTrue(litAt(LEFT_BEHIND_TRAVEL), "half the standard time in the pointer has not left the stored value")
        assertFalse(litAt(NOT_YET_TRAVEL), "half the standard time in the pointer is at the curve's value already")
        mainClock.advanceTimeBy(GLIDE_MILLIS)
        assertTrue(pointerAt(CURVE_TRAVEL), "the pointer did not arrive at the curve's value")
        assertTrue(travels.isEmpty(), "a knob that turns to its curve reported a value: $travels")
        // The automation goes off: the setting keeps the value it has there, and the pointer its place.
        runOnUiThread { follows = false }
        frames(2)
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        assertTrue(pointerAt(CURVE_TRAVEL), "the pointer moved when the automation went off")
    }

    @Test
    fun underReduceMotionTheKnobStandsAtItsCurveAtOnce() = runComposeUiTest {
        setGlidingKnob(stored = STORED_TRAVEL, reduceMotion = true)
        frames(2)
        automationGoesOn(CURVE_TRAVEL)
        frames(2)
        assertTrue(pointerAt(CURVE_TRAVEL), "under reduce motion the pointer was eased to the curve's value")
    }

    /** Playing, the pointer is drawn from its source, which no turn eases: the glide is laid over the source's place. */
    @Test
    fun whileTheProjectPlaysTheKnobGlidesToItsMovingCurveAndJoinsItWithoutAJump() = runComposeUiTest {
        // From six tenths of the travel up, a twentieth a beat; the stored value stands far below.
        val rise = { at: Double -> 0.6f + 0.05f * at.toFloat() }
        setGlidingKnob(stored = STORED_TRAVEL)
        frames(2)
        automationGoesOn(rise(beats), live(rise))
        repeat(2) { frame ->
            frames(1)
            assertFalse(litAt(LEFT_BEHIND_TRAVEL), "the pointer jumped to its source in frame ${frame + 1}")
        }
        // The curve moves on under the glide: half the time in the pointer is between where it stood and where the curve now is.
        beats = 2.0
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        assertTrue(litAt(LEFT_BEHIND_TRAVEL), "half the standard time in the pointer has not left the stored value")
        assertFalse(litAt(rise(beats) - NEAR_TRAVEL), "half the standard time in the pointer is at its source already")
        beats = 4.0
        mainClock.advanceTimeBy(GLIDE_MILLIS)
        assertTrue(pointerAt(rise(beats)), "the pointer did not join its source at ${rise(beats)}")
        // From here it is the source's, frame by frame and never eased.
        beats = 6.0
        frames(2)
        assertTrue(pointerAt(rise(beats)), "after the glide the pointer does not follow its source to ${rise(beats)}")
        assertTrue(travels.isEmpty(), "a knob that glides to its curve reported a value: $travels")
    }

    /** A gain slider that has composed [stored] decibels and whose setting has a curve that is switched off. A hand's move is answered as its screen answers it. */
    private fun ComposeUiTest.setGlidingGainSlider(stored: Float, reduceMotion: Boolean = false) {
        composedValue = stored
        follows = false
        playingSource = null
        mainClock.autoAdvance = false
        setContent {
            GlideTheme(reduceMotion) {
                pixelDensity = LocalDensity.current
                slopPx = LocalViewConfiguration.current.touchSlop
                ground = TembraTheme.colors.surface
                lit = TembraTheme.colors.primary
                rail = TembraTheme.colors.surfaceContainerHighest
                Box(Modifier.background(ground)) {
                    GainSlider(
                        gain = GainDb(composedValue),
                        // The hand wins (spec FR-041): the value is the hand's and the setting's automation goes off.
                        onGain = {
                            gains += it
                            composedValue = it.value
                            follows = false
                            playingSource = null
                        },
                        modifier = Modifier.size(SLIDER_WIDTH, SLIDER_HEIGHT),
                        testTag = SLIDER,
                        live = playingSource,
                        followsCurve = follows,
                    )
                }
            }
        }
        mainClock.autoAdvance = false
    }

    /** Where the handle of the slider tagged [tag] is seen along its track; not a number when none is seen. */
    private fun ComposeUiTest.thumbSeenAt(tag: String = SLIDER): Float = thumbTravel(tag) ?: Float.NaN

    @Test
    fun whenAutomationGoesOnTheGainSliderGlidesToItsCurveAndWhenItGoesOffItStaysWhereItIs() = runComposeUiTest {
        val from = gainTravel(SLIDER_STORED_DB)
        val to = gainTravel(SLIDER_CURVE_DB)
        setGlidingGainSlider(stored = SLIDER_STORED_DB)
        frames(2)
        assertTrue(thumbAt(from), "the handle does not stand at the stored value: ${thumbSeen()}")
        automationGoesOn(SLIDER_CURVE_DB)
        // The glide sets out from where the handle stood: the curve's value is shown in neither of the first two frames.
        repeat(2) { frame ->
            frames(1)
            val first = wayGone(thumbSeenAt(), from, to)
            assertTrue(settingOut(first), "the handle did not set out from the stored value: it has gone $first of the way after frame ${frame + 1}")
        }
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        val way = wayGone(thumbSeenAt(), from, to)
        assertTrue(wellOnItsWay(way), "half the standard time in the handle has gone $way of the way, not about half of it")
        mainClock.advanceTimeBy(GLIDE_MILLIS)
        assertTrue(thumbAt(to), "the handle did not arrive at the curve's value, $to of the track: ${thumbSeen()}")
        // The words and the value a screen reader is given are the curve's from the first frame; nothing was reported.
        onNodeWithTag(SLIDER).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, GainDb(SLIDER_CURVE_DB).readout))
        assertTrue(gains.isEmpty(), "a slider that glides to its curve reported a value: $gains")
        // The automation goes off: the setting keeps the value it has there, and the handle its place.
        runOnUiThread { follows = false }
        frames(2)
        assertTrue(thumbAt(to), "the handle moved when the automation went off: ${thumbSeen()}")
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        assertTrue(thumbAt(to), "the handle glided away after the automation went off: ${thumbSeen()}")
        // A change that is not the automation going on is shown as it comes.
        runOnUiThread { composedValue = SLIDER_OTHER_DB }
        frames(2)
        assertTrue(thumbAt(gainTravel(SLIDER_OTHER_DB)), "a plain change of the value glided: ${thumbSeen()}")
    }

    @Test
    fun underReduceMotionTheGainSliderStandsAtItsCurveAtOnce() = runComposeUiTest {
        setGlidingGainSlider(stored = SLIDER_STORED_DB, reduceMotion = true)
        frames(2)
        automationGoesOn(SLIDER_CURVE_DB)
        frames(2)
        assertTrue(thumbAt(gainTravel(SLIDER_CURVE_DB)), "under reduce motion the handle was eased to the curve's value: ${thumbSeen()}")
    }

    @Test
    fun whileTheProjectPlaysTheGainSliderGlidesToItsMovingCurveAndJoinsItWithoutAJump() = runComposeUiTest {
        // From far down up, 6 dB a beat; the stored gain stands at unity.
        val swell = { at: Double -> SLIDER_CURVE_DB + 6f * at.toFloat() }
        val from = gainTravel(SLIDER_STORED_DB)
        setGlidingGainSlider(stored = SLIDER_STORED_DB)
        frames(2)
        automationGoesOn(swell(beats), live(swell))
        repeat(2) { frame ->
            frames(1)
            val first = wayGone(thumbSeenAt(), from, gainTravel(swell(beats)))
            assertTrue(settingOut(first), "the handle jumped to its source: it has gone $first of the way after frame ${frame + 1}")
        }
        // The curve moves on under the glide: half the time in the handle is between where it stood and where the curve now is.
        beats = 2.0
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        val way = wayGone(thumbSeenAt(), from, gainTravel(swell(beats)))
        assertTrue(wellOnItsWay(way), "half the standard time in the handle has gone $way of the way to its moving source")
        beats = 4.0
        mainClock.advanceTimeBy(GLIDE_MILLIS)
        assertTrue(thumbAt(gainTravel(swell(beats))), "the handle did not join its source at ${swell(beats)} dB: ${thumbSeen()}")
        // From here it is the source's, frame by frame and never eased.
        beats = 6.0
        frames(2)
        assertTrue(thumbAt(gainTravel(swell(beats))), "after the glide the handle does not follow its source to ${swell(beats)} dB: ${thumbSeen()}")
        assertTrue(gains.isEmpty(), "a slider that glides to its curve reported a value: $gains")
    }

    @Test
    fun aGainSliderThatAlreadyDrawsFromItsSourceGlidesWhenItsAutomationGoesOn() = runComposeUiTest {
        // A setting that is armed has its source while its automation is off: it says the stored value until the curve is followed.
        var says = SLIDER_STORED_DB
        val source = LiveValue { says }
        val from = gainTravel(SLIDER_STORED_DB)
        val to = gainTravel(SLIDER_CURVE_DB)
        setGlidingGainSlider(stored = SLIDER_STORED_DB)
        runOnUiThread { playingSource = source }
        frames(2)
        assertTrue(thumbAt(from), "the handle does not stand at its source's value: ${thumbSeen()}")
        says = SLIDER_CURVE_DB
        automationGoesOn(SLIDER_CURVE_DB, source)
        // The source says the curve's value from the first frame on; the handle sets out from where it stood all the same.
        repeat(2) { frame ->
            frames(1)
            val first = wayGone(thumbSeenAt(), from, to)
            assertTrue(settingOut(first), "the handle jumped to its source: it has gone $first of the way after frame ${frame + 1}")
        }
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        val way = wayGone(thumbSeenAt(), from, to)
        assertTrue(wellOnItsWay(way), "half the standard time in the handle has gone $way of the way, not about half of it")
        mainClock.advanceTimeBy(GLIDE_MILLIS)
        assertTrue(thumbAt(to), "the handle did not arrive at the curve's value, $to of the track: ${thumbSeen()}")
        assertTrue(gains.isEmpty(), "a slider that glides to its curve reported a value: $gains")
    }

    @Test
    fun aHandThatMovesTheGainSliderUnderItsGlideEndsIt() = runComposeUiTest {
        setGlidingGainSlider(stored = SLIDER_STORED_DB)
        frames(2)
        automationGoesOn(SLIDER_CURVE_DB)
        frames(2)
        mainClock.advanceTimeBy(GLIDE_MILLIS / 4)
        // A finger comes down on the slider's middle and moves toward its left end: past the slop, then as far again.
        val way = with(pixelDensity) { HAND_WAY.toPx() }
        onNodeWithTag(SLIDER).performTouchInput {
            down(center)
            moveBy(Offset(-(slopPx + way), 0f))
            moveBy(Offset(-way, 0f))
        }
        // Material's slider takes its drag in a coroutine of its own: it runs before the frames that show it.
        waitForIdle()
        frames(2)
        assertTrue(gains.isNotEmpty(), "the drag reported no value")
        val set = gains.last().value
        assertTrue(abs(gainTravel(set) - gainTravel(SLIDER_CURVE_DB)) > 2 * NEAR_TRAVEL_OF_TRACK, "the case's own ground: the finger holds the handle at the curve's value, $set dB")
        assertTrue(thumbAt(gainTravel(set)), "the handle does not stand where the finger set it, at $set dB (${gainTravel(set)} of the track): ${thumbSeen()}")
        onNodeWithTag(SLIDER).performTouchInput { up() }
        waitForIdle()
        frames(2)
        // The hand has the handle: nothing of the glide carries it on to the curve's value.
        mainClock.advanceTimeBy(GLIDE_MILLIS)
        assertTrue(thumbAt(gainTravel(set)), "the glide went on after the hand took the handle: ${thumbSeen()}")
    }

    /** A pan slider that has composed [stored] percent and whose pan has a curve that is switched off. */
    private fun ComposeUiTest.setGlidingPanSlider(stored: Int, reduceMotion: Boolean = false) {
        composedValue = stored.toFloat()
        follows = false
        playingSource = null
        mainClock.autoAdvance = false
        setContent {
            GlideTheme(reduceMotion) {
                pixelDensity = LocalDensity.current
                ground = TembraTheme.colors.surface
                lit = TembraTheme.colors.primary
                rail = TembraTheme.colors.surfaceContainerHighest
                Column(Modifier.width(SLIDER_WIDTH).background(ground)) {
                    PanSlider(
                        pan = Pan(composedValue.roundToInt()),
                        onPan = { pans += it },
                        onSettled = { settled++ },
                        testTag = SLIDER,
                        live = playingSource,
                        followsCurve = follows,
                    )
                }
            }
        }
        mainClock.autoAdvance = false
    }

    @Test
    fun whenAutomationGoesOnThePanSliderGlidesToItsCurveAndWhenItGoesOffItStaysWhereItIs() = runComposeUiTest {
        val from = panTravel(STORED_PAN.toFloat())
        val to = panTravel(CURVE_PAN.toFloat())
        setGlidingPanSlider(stored = STORED_PAN)
        frames(2)
        assertTrue(thumbAt(from), "the handle does not stand at the stored value: ${thumbSeen()}")
        automationGoesOn(CURVE_PAN.toFloat())
        // The glide sets out from where the handle stood, while the readout says the curve's value from the first frame.
        repeat(2) { frame ->
            frames(1)
            val first = wayGone(thumbSeenAt(), from, to)
            assertTrue(settingOut(first), "the handle did not set out from the stored value: it has gone $first of the way after frame ${frame + 1}")
        }
        onNodeWithText(Pan(CURVE_PAN).readout, useUnmergedTree = true).assertExists()
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        val way = wayGone(thumbSeenAt(), from, to)
        assertTrue(wellOnItsWay(way), "half the standard time in the handle has gone $way of the way, not about half of it")
        mainClock.advanceTimeBy(GLIDE_MILLIS)
        assertTrue(thumbAt(to), "the handle did not arrive at the curve's value, $to of the track: ${thumbSeen()}")
        assertTrue(pans.isEmpty(), "a slider that glides to its curve reported a value: $pans")
        // The automation goes off: the pan keeps the value it has there, and the handle its place.
        runOnUiThread { follows = false }
        frames(2)
        mainClock.advanceTimeBy(GLIDE_MILLIS / 2)
        assertTrue(thumbAt(to), "the handle moved when the automation went off: ${thumbSeen()}")
    }

    @Test
    fun underReduceMotionThePanSliderStandsAtItsCurveAtOnce() = runComposeUiTest {
        setGlidingPanSlider(stored = STORED_PAN, reduceMotion = true)
        frames(2)
        automationGoesOn(CURVE_PAN.toFloat())
        frames(2)
        assertTrue(thumbAt(panTravel(CURVE_PAN.toFloat())), "under reduce motion the handle was eased to the curve's value: ${thumbSeen()}")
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
        const val SLIDER = "slider"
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

        /** A settings slider as its form gives it room, and how far a finger moves it after its slop, twice. */
        val SLIDER_WIDTH = 240.dp

        /** How near its place along the track a handle is taken to stand: 6 dp of the gain slider's 224 dp of track here and less of the pan slider's, under half the handle's 16 dp. */
        const val NEAR_TRAVEL_OF_TRACK = 0.027f

        val SLIDER_HEIGHT = 48.dp
        val HAND_WAY = 16.dp

        /** What the playing pan slider has composed, and what its source reads at the script's start: "L 80" and "R 20". */
        const val COMPOSED_PAN = -80
        const val HELD_PAN = 20

        /**
         * A master volume composed far from every volume the fade gives here; one composed without a source, which is also
         * the curve's value a glide ends at; and the volume a source that does not move holds, which a glide sets out from.
         */
        const val FAR_PERCENT = 10
        const val COMPOSED_PERCENT = 30
        const val HELD_PERCENT = 80f

        /** How far above the rail's middle line the handle is read by itself: outside the rail's 6 dp, inside the disc's 16 dp. */
        val ABOVE_THE_RAIL = 5.dp

        /** What the ends of the rail's lit part may be off by, in shares of the rail: the rounding of a rounded end and of the disc's edge. */
        const val FILL_EDGE = 0.02f

        /** The wide bar's inline master volume: its tag here, and room enough for the slider at its widest and its percentage. */
        const val INLINE = "inline"
        val INLINE_WIDTH = 280.dp

        /** The room the master volume's percentage is given where it stands by itself: more than its widest words take. */
        val PERCENT_WIDTH = 40.dp
        val PERCENT_HEIGHT = 20.dp

        /**
         * The pop-up's anchor, as the phone bar has its speaker button: 44 dp at the window's bottom start, and the bar's
         * clearance, half of 64 − 44 dp from the button's top to the bar's plus the 8 dp the card keeps above the bar.
         */
        val POPUP_ANCHOR = 44.dp
        val POPUP_ANCHOR_START = 4.dp
        val POPUP_ANCHOR_BOTTOM = 10.dp
        val POPUP_CLEARANCE = 18.dp

        /** How long a pop-up's picture may take to follow the frame that asked for it: many frames of any display. */
        const val DRAW_TIMEOUT_MILLIS = 2_000L

        /** The equaliser's card, and the band whose frequency follows: the third, a bell. */
        const val CARD = 0
        const val BAND = 2

        /** Where the bell is stored, far from every frequency a source gives here, how far it is raised, and the ends of its curve. */
        const val STORED_HZ = 10_000f
        const val BELL_DB = 12f
        const val SWEPT_FROM_HZ = 100f
        const val SWEPT_TO_HZ = 1_600f

        /** How near its frequency a node stands, how far to its left the curve is read, clear of the node, and how near the mathematics' height it is drawn: all in parts of the unit square. */
        const val NODE_TOLERANCE = 0.01f
        const val BESIDE_NODE = 0.06f
        const val CURVE_TOLERANCE = 0.05f

        /** The share of a pixel the curve's two-dp stroke covers where it passes, as the plots' own tests read it. */
        const val CURVE_STROKE = 0.5f

        /** Longer than the standard time, over which an opening plot draws its curve in. */
        const val DRAWN_IN_MS = 1_000L

        /** A plot as a phone's card gives it its size, that card, and the window it stands in. */
        val PLOT_WIDTH = 328.dp
        val PLOT_HEIGHT = 160.dp
        val CARD_WIDTH = 360.dp
        val CARD_WINDOW = 800.dp

        /** The motion token's standard time, over which a control glides to its curve. */
        val GLIDE_MILLIS = TembraMotion().standardDuration.toLong()

        /** Where a fader's curve stands in the glides here, far from the stored gain ([FAR_DB]), and a third gain apart from both. */
        const val CURVE_DB = 0f
        const val OTHER_DB = -12f

        /**
         * How near the gain it is expected at a drag from a measured place lands: room for the frame or two a glide goes on
         * between the picture and the finger, and well under the distance to the same drag from either end of the glide.
         */
        const val NEAR_DB = 4.5f

        /** A knob's stored travel and its curve's, and two places between them: one a pointer on its way has left behind, one it has not reached at the middle of the time. */
        const val STORED_TRAVEL = 0.1f
        const val CURVE_TRAVEL = 0.9f
        const val LEFT_BEHIND_TRAVEL = 0.3f
        const val NOT_YET_TRAVEL = 0.75f

        /** A gain slider's stored gain, its curve's, and a third apart from both: each clear of the rail's two ends. */
        const val SLIDER_STORED_DB = 0f
        const val SLIDER_CURVE_DB = -54f
        const val SLIDER_OTHER_DB = -20f

        /** A pan slider's stored pan and its curve's. */
        const val STORED_PAN = -80
        const val CURVE_PAN = 40

        /**
         * The most of its way a glide has gone in the two frames after the change that starts it, and how far from both ends
         * of its way a handle stands at the middle of the standard time: the glide's first frame is the one after the
         * composition that starts it.
         */
        const val SET_OUT = 0.2f
        const val WELL_INSIDE = 0.25f

        /** The stand-ins for the plot's tokens, as the plots' own tests have them: a curve of pure green on a black ground, the grid a faint blue. */
        val PlotColors = DawColors.Default.copy(
            canvasLevel0 = Color(0xFF000000),
            lavenderPrimary = Color(0xFF00FF00),
            gridOverlayFaint = Color(0x1F0000FF),
            gridOverlay = Color(0x330000FF),
        )
    }
}
