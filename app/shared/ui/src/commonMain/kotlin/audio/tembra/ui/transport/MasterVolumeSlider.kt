package audio.tembra.ui.transport

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.MasterVolumeScale
import audio.tembra.core.project.Percent
import audio.tembra.ui.automation.AutomatedControl
import audio.tembra.ui.automation.ControlAutomation
import audio.tembra.ui.automation.ControlAutomationUi
import audio.tembra.ui.automation.followsCurve
import audio.tembra.ui.automation.rememberDrawnValue
import audio.tembra.ui.curve.rememberGlidingSource
import audio.tembra.ui.curve.rememberValueGlide
import audio.tembra.ui.designsystem.TembraSlider
import audio.tembra.ui.designsystem.TembraSliderDefaults
import audio.tembra.ui.designsystem.TembraSliderThumb
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.roundToInt

/**
 * The master volume (spec FR-007): a Material slider over 0–100 % in whole steps on the design system's 6 dp track and
 * 16 dp `primary` handle ([TembraSliderThumb], as the tempo slider and the noise gate). Arrows move it 1 %, the page
 * keys 10 %; it reads "Master volume, 80 percent" and keeps Material's range semantics for `setProgress`. Changes
 * reach [onVolume] while dragging, so the engine's 10 ms ramp follows the finger (SC-006). The wide bar shows it inline
 * ([MasterVolumeInline]); the phone bar inside the speaker button's pop-up ([MasterVolumePopup]). The track's part
 * from its start to the handle's centre is drawn in `primary`, the rest stays `surfaceContainerHighest`.
 *
 * With [live] (feature 015, spec FR-040; contracts/automation-ui.md §10) the handle stands where the source says at
 * each frame, in percent, and nothing composes for it; what the slider says of itself stays the composed [percent],
 * and a drag owns the handle while it lasts ([TembraSlider]). The track's `primary` part ends under the handle
 * wherever that stands, so with a source it is drawn in the draw phase to the same value: the source's at this frame,
 * and what the hand reported last while a drag lasts. Without a source the slider is what it was.
 *
 * When the volume's automation goes on ([followsCurve]; spec FR-042, FR-057) the handle glides from where it stood to
 * the curve's value over the motion token's standard time, with the track's `primary` part under it, as the gain
 * slider's handle does and by the same means, and is there at once under reduce motion; a hand that sets a value ends
 * it. Nothing else glides, and when the automation goes off the handle stays where it is.
 */
@Composable
internal fun MasterVolumeSlider(
    percent: Int,
    onVolume: (Int) -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    testTag: String = TAG,
    /** The volume's playing value while it follows a curve: the handle and the track's lit part are drawn from it, once a frame (spec FR-040). */
    live: LiveValue? = null,
    /**
     * Whether the volume follows its curve now (feature 015, spec FR-042; contracts/automation-ui.md §10): false while
     * its curve is switched off, null for a volume without a curve. When it turns from false to true while the slider
     * is on show, the automation has gone on and the handle glides to the curve's value.
     */
    followsCurve: Boolean? = null,
) {
    val colors = TembraTheme.colors
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val current by rememberUpdatedState(percent)
    val currentOnVolume by rememberUpdatedState(onVolume)
    val value = percent.toFloat()
    // The glide to the curve when the volume's automation goes on, in percent; a volume without a curve has none.
    val glide = if (followsCurve != null) rememberValueGlide(follows = followsCurve, composed = value) else null
    // What moves the handle: the volume's source, and for a glide's time the gliding value over it.
    val handleLive = if (glide != null && followsCurve != null) rememberGlidingSource(glide, followsCurve, live, value) else live
    // No tick without a source: a slider that follows no curve asks for no frame, and its track is the composed one.
    val frame = if (handleLive != null) rememberFrameTick(active = true) else null
    // What the hand that holds the slider reported last, for the track's lit part while there is a source: the handle
    // stands there while the drag lasts. Not a number between gestures, and anew for each source.
    val reported = remember(handleLive) { mutableFloatStateOf(Float.NaN) }

    fun offer(next: Int) {
        val clamped = next.coerceIn(0, 100)
        if (clamped != current) {
            // A hand has the handle: a glide to the curve is over (contracts/automation-ui.md §10).
            glide?.take(sourced = live != null)
            currentOnVolume(clamped)
        }
    }

    TembraSlider(
        tooltip = TransportCopy.masterVolume,
        value = value,
        onValueChange = { raw ->
            if (handleLive != null) reported.floatValue = raw
            offer(raw.roundToInt())
        },
        modifier = modifier
            .testTag(testTag)
            .semantics {
                contentDescription = TransportCopy.masterVolume
                stateDescription = TransportCopy.masterVolumeState(percent)
            }
            .onPreviewKeyEvent { event ->
                val delta = when {
                    event.type != KeyEventType.KeyDown -> 0
                    event.key == Key.PageUp -> PAGE_STEP
                    event.key == Key.PageDown -> -PAGE_STEP
                    else -> 0
                }
                if (delta != 0) offer(current + delta)
                delta != 0
            },
        valueRange = VolumeRange,
        steps = 99,
        // With a source the gesture's end is noted, so that the next one starts with nothing reported; without one the
        // slider is given none, as before.
        onValueChangeFinished = if (handleLive != null) {
            { reported.floatValue = Float.NaN }
        } else {
            null
        },
        interactionSource = source,
        live = handleLive,
        thumb = { TembraSliderThumb(source) },
        track = { sliderState ->
            if (handleLive == null || frame == null) {
                // Material lays the track out between the handle's centre at 0 % and at 100 %, so a fraction of the track's
                // width ends under the handle's centre on both platforms; the value is read from the slider's own state, so
                // the fill follows the finger without a frame's lag.
                val fraction = masterFillFraction(sliderState.value, VolumeRange)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(TembraSliderDefaults.TrackHeight)
                        .background(colors.surfaceContainerHighest, CircleShape),
                ) {
                    if (fraction > 0f) {
                        Box(
                            Modifier
                                .fillMaxWidth(fraction)
                                .height(TembraSliderDefaults.TrackHeight)
                                .background(colors.primary, CircleShape),
                        )
                    }
                }
            } else {
                // The handle is moved in its layer to the source's value and the composed one stays, so the fill is drawn
                // here to where the handle stands: the frame's tick is read in the draw phase, and a frame composes nothing.
                val lit = colors.primary
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(TembraSliderDefaults.TrackHeight)
                        .background(colors.surfaceContainerHighest, CircleShape)
                        .drawBehind {
                            val read = handleLive.read(frame.longValue)
                            val held = reported.floatValue
                            // As the handle's layer places it: the hand's value while a drag lasts, else the source's,
                            // and the composed one for a source that has no number to say.
                            val stands = when {
                                sliderState.isDragging && !held.isNaN() -> held
                                read.isNaN() -> sliderState.value
                                else -> read
                            }
                            val width = size.width * masterFillFraction(stands, VolumeRange)
                            if (width > 0f) {
                                // The fill's own pill: as round as its shorter side allows, from the track's start.
                                val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                                drawRoundRect(lit, topLeft = Offset(left, 0f), size = Size(width, size.height), cornerRadius = CornerRadius(minOf(width, size.height) / 2))
                            }
                        },
                )
            }
        },
    )
}

/** The share of the track in `primary`: [value] in [range] as a fraction, 0 at the start and 1 at the end. */
internal fun masterFillFraction(value: Float, range: ClosedFloatingPointRange<Float>): Float {
    val span = range.endInclusive - range.start
    return if (span <= 0f) 0f else ((value - range.start) / span).coerceIn(0f, 1f)
}

/**
 * The wide bar's master volume (spec FR-004, FR-007): the slider, from [MasterSliderMinWidth] up to
 * [MasterSliderMaxWidth] of the room the bar gives it, and its percentage after it. The bar reserves
 * [rememberMasterInlineMinWidth] for it.
 *
 * Given the volume's [automation] (feature 015, spec FR-008, FR-039) the slider is the volume's control
 * ([AutomatedMasterVolume]) in the room it has, and while the project plays and the volume follows a curve or is
 * being written the percentage is drawn from the volume's source as the handle is (spec FR-040); without it the form
 * is what it was.
 */
@Composable
internal fun MasterVolumeInline(
    percent: Int,
    onVolume: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** What the slider needs for its mark and its menu; null on a bar that offers none. */
    automation: ControlAutomationUi? = null,
    /** What the bar's master volume shares for its automation: its menu's commands, its live value, the two facts of the moment. */
    controls: ControlAutomation = ControlAutomation.None,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(masterPercentGap()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val room = Modifier
            .widthIn(min = MasterSliderMinWidth, max = MasterSliderMaxWidth)
            .weight(1f, fill = false)
        if (automation == null) {
            MasterVolumeSlider(percent = percent, onVolume = onVolume, modifier = room)
        } else {
            AutomatedMasterVolume(percent = percent, onVolume = onVolume, automation = automation, controls = controls, modifier = room)
        }
        // The percentage's source is the volume's, asked for as the slider asks for its own: the two read one value at
        // every frame. None on a bar that offers no automation: the text is the composed one, as it was.
        val live = remember(controls, automation) { automation?.let { controls.liveOf(it) } }
        MasterVolumePercent(percent = percent, live = live)
    }
}

/**
 * The master volume's slider as the control of its setting (feature 015, spec FR-008, FR-039, FR-040;
 * contracts/automation-ui.md §10), for the inline form and the pop-up alike: in its own menu where [controls] offer
 * automation's commands, with the volume's mark and the ring of an armed volume drawn over the top corner of the
 * slider's own room as on every other control, its handle drawn from the volume's source while the project plays, and
 * the glide to the curve when the volume's automation goes on. [modifier] is the room the slider had by itself, which
 * the slider fills as before: nothing is measured or placed anew.
 */
@Composable
internal fun AutomatedMasterVolume(
    percent: Int,
    onVolume: (Int) -> Unit,
    automation: ControlAutomationUi,
    controls: ControlAutomation,
    modifier: Modifier = Modifier,
) {
    // The slider's source while the project plays and the volume follows a curve or is being written: asked for here,
    // once for the setting, and read by the slider in its layer and its draw phase alone (spec FR-040).
    val live = remember(controls, automation) { controls.liveOf(automation) }
    AutomatedControl(automation = automation, controls = controls, modifier = modifier) {
        MasterVolumeSlider(
            percent = percent,
            onVolume = onVolume,
            modifier = Modifier.fillMaxWidth(),
            live = live,
            // When the volume's automation goes on, the slider glides to its curve (spec FR-042).
            followsCurve = automation.followsCurve,
        )
    }
}

/**
 * The master volume as text ("80%", spec FR-007) in `tabularParam` and `onSurfaceVariant`, beside the inline slider and
 * in the pop-up. It is as wide as "100%" at every value, so the slider beside it never shifts, and screen readers skip
 * it: the slider's own state already reads "80 percent".
 *
 * With [live] (feature 015, spec FR-040; contracts/automation-ui.md §10) the words are drawn from the source at each
 * frame, in the composed text's place and as it writes them ([MasterPercentWords]), so the percentage moves with the
 * handle beside it and nothing composes for it; the composed text keeps its room, its tag and what it says of itself.
 * Without a source the text is the composed one alone.
 */
@Composable
internal fun MasterVolumePercent(
    percent: Int,
    modifier: Modifier = Modifier,
    /** The volume's playing value while it follows a curve or is being written, in percent; null at every other time. The caller remembers it. */
    live: LiveValue? = null,
) {
    val style = TembraTheme.typographyExtras.tabularParam
    val color = TembraTheme.colors.onSurfaceVariant
    // No tick and no second layout without a source: a volume that follows no curve is the composed text alone.
    val drawn = if (live != null) {
        rememberDrawnValue(live, MasterVolumeScale, style, color, align = TextAlign.End, words = MasterPercentWords)
    } else {
        null
    }
    Text(
        text = TransportCopy.masterVolumePercent(percent),
        modifier = modifier
            .width(rememberMasterPercentWidth())
            .testTag(MASTER_PERCENT_TAG)
            .semantics { hideFromAccessibility() }
            .then(drawn?.modifier ?: Modifier),
        color = color,
        textAlign = TextAlign.End,
        softWrap = false,
        maxLines = 1,
        style = style,
    )
}

/**
 * The words of a master volume that is drawn from its source (feature 015, spec FR-040): the whole percent the
 * composed text shows for the same value, written as that text writes it ("80%"; the volume's scale writes "80 %").
 * One object for every text that draws with it: a value drawn with other words is made anew ([rememberDrawnValue]).
 */
internal val MasterPercentWords: (Float) -> String = { value -> TransportCopy.masterVolumePercent(Percent.clamped(value.roundToInt()).value) }

/** The least the inline master volume takes in the wide bar: the slider's floor, the gap and the widest percentage. */
@Composable
internal fun rememberMasterInlineMinWidth(): Dp = MasterSliderMinWidth + masterPercentGap() + rememberMasterPercentWidth()

/**
 * Between the slider and its percentage: Material's slider lays its node out about 10 dp past its slot on each side
 * (the room of its inset focus ring), so the gap is wider than that and neither the ring nor the slider's accessibility
 * bounds cover the label.
 */
@Composable
@ReadOnlyComposable
internal fun masterPercentGap(): Dp = TembraTheme.spacing.md

/** "100%" measured in the label's style at the current density and font scale. */
@Composable
private fun rememberMasterPercentWidth(): Dp {
    val style = TembraTheme.typographyExtras.tabularParam
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    return remember(style, density, measurer) {
        with(density) { measurer.measure(TransportCopy.masterVolumePercent(100), style).size.width.toDp() }
    }
}

internal const val TAG = PerfAnchors.TRANSPORT_MASTER
internal const val MASTER_PERCENT_TAG = "transport.master.percent"

/** The slider's range in percent. */
private val VolumeRange = 0f..100f

/** The page keys move the volume by ten, the arrows by one. */
private const val PAGE_STEP = 10

/** The inline slider's floor and cap in the wide bar. */
private val MasterSliderMinWidth = 72.dp
private val MasterSliderMaxWidth = 160.dp
