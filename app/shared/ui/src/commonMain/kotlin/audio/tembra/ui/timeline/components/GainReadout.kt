package audio.tembra.ui.timeline.components

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import audio.tembra.core.project.GainDb
import audio.tembra.ui.designsystem.TembraTooltipOverlay
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The gain readout of an expanded header and the settings form (spec FR-023; contracts/timeline-screen.md):
 * "−2.4dB" in `tabularParam` on `surfaceContainerHigh`; a vertical drag sets it ([DRAG_DB_PER_DP] per dp), the
 * arrow keys move it [ARROW_STEP_DB], the page keys [PAGE_STEP_DB], a double tap returns to 0 dB; below
 * [SILENCE_DB] it reads "−∞". Range semantics (`progressBarRangeInfo`, `setProgress`) over [SILENCE_DB]..+6 so
 * screen readers can adjust it. Named "Gain" with its readout as the state; the name is also its hover and focus tooltip.
 *
 * With [live] (feature 015, spec FR-040; contracts/automation-ui.md §10) the readout is written in the draw phase from
 * what the source says at each frame, in the composed text's place and its look, and made again only when its last
 * shown digit changes ([GainReadoutText]); nothing composes for it, and the state a screen reader is given stays the
 * composed [gain]. A drag and the keys then start from the value on show. At a frame where the source says no number
 * the composed readout is on show. Without a source the readout is what it was before.
 */
@Composable
internal fun GainReadout(
    gain: GainDb,
    onGain: (GainDb) -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
    /** A second, smaller line under the readout (feature 012: the expanded header's pan, "L 35"); read after the gain. */
    caption: String? = null,
    /** The gain in decibels while the project plays and the gain follows a curve; null at every other time. The caller remembers it. */
    live: LiveValue? = null,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val current by rememberUpdatedState(gain)
    val currentOnGain by rememberUpdatedState(onGain)
    val fill = if (hovered) colors.surfaceContainerHighest else colors.surfaceContainerHigh
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    val readout = gain.readout
    val readoutStyle = TembraTheme.typographyExtras.tabularParam
    // No tick and no second layout without a source: a readout that follows no curve is the composed text alone.
    val drawn = if (live != null) rememberDrawnGain(live, readoutStyle, colors.onSurface) else null
    val currentDrawn by rememberUpdatedState(drawn)

    fun offer(valueDb: Float) {
        val next = if (valueDb <= SILENCE_DB) GainDb.Silence else GainDb.clamped(valueDb)
        if (next != current) currentOnGain(next)
    }

    fun numeric(value: GainDb): Float = if (value == GainDb.Silence) SILENCE_DB else value.value

    /** The gain on show, as the drag and the keys count it: the source's at the last drawn frame while there is one, else the composed one. */
    fun onShow(): Float {
        val shown = currentDrawn?.shownDb ?: Float.NaN
        return if (shown.isNaN()) numeric(current) else shown
    }

    Box(
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .widthIn(min = MinWidthDp.dp)
            .height(spacing.touchTargetMin)
            .hoverable(source)
            .focusable(interactionSource = source)
            .drawBehind {
                val radius = CornerRadius(TembraShapes.small.toPx())
                drawRoundRect(fill, cornerRadius = radius)
                if (focused) drawFocusRing(ringColor, ring.toPx(), radius)
            }
            .pointerInput(Unit) {
                // Without a source each move counts from the composed gain, as ever. While a source is read the value on
                // show does not follow the finger, so the drag counts from where it began: the gain it began from and how
                // far it has gone since, kept in step with what was last offered so that a source that comes or goes in
                // the middle of a drag (the first value hands the setting over) moves nothing by itself.
                var from = 0f
                var travelled = 0f
                detectVerticalDragGestures(
                    onDragStart = {
                        from = onShow()
                        travelled = 0f
                    },
                ) { change, dragAmount ->
                    change.consume()
                    if (currentDrawn == null) {
                        from = numeric(current) - dragAmount / density * DRAG_DB_PER_DP
                        travelled = 0f
                    } else {
                        travelled += dragAmount
                    }
                    offer(from - travelled / density * DRAG_DB_PER_DP)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { offer(0f) })
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val delta = when (event.key) {
                    Key.DirectionUp, Key.DirectionRight -> ARROW_STEP_DB
                    Key.DirectionDown, Key.DirectionLeft -> -ARROW_STEP_DB
                    Key.PageUp -> PAGE_STEP_DB
                    Key.PageDown -> -PAGE_STEP_DB
                    else -> 0f
                }
                if (delta == 0f) return@onKeyEvent false
                offer(onShow() + delta)
                true
            }
            .semantics(mergeDescendants = true) {
                contentDescription = GAIN_DESCRIPTION
                stateDescription = if (caption == null) readout else "$readout, $caption"
                progressBarRangeInfo = ProgressBarRangeInfo(numeric(gain), SILENCE_DB..GainDb.MAX, 0)
                setProgress { value ->
                    offer((value * 2).roundToInt() / 2f)
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // The composed text keeps its room in either case; with a source it is not drawn and the source's is, in its place.
        val written = drawn?.modifier ?: Modifier
        if (caption == null) {
            Text(readout, modifier = written, style = readoutStyle, color = colors.onSurface, maxLines = 1)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(readout, modifier = written, style = readoutStyle, color = colors.onSurface, maxLines = 1)
                Text(caption, style = TembraTheme.typographyExtras.microLabel, color = colors.onSurfaceVariant, maxLines = 1)
            }
        }
        TembraTooltipOverlay(text = GAIN_DESCRIPTION, interactionSource = source)
    }
}

/**
 * The readout of a gain that is read again each frame (feature 015, contracts/automation-ui.md §10): the words are
 * made again only when their last shown digit changes, so a frame in which the gain moved by less than a tenth writes
 * nothing. At or below [SILENCE_DB] it reads as silence and above the range as its top, as the control's own values do.
 */
internal class GainReadoutText {
    private var digits = NOTHING_SHOWN
    private var words = ""

    /** The readout of [db]: the same words as at the last call unless a shown digit differs. No number reads as unity. */
    fun of(db: Float): String {
        val gain = if (db.isNaN()) 0f else db
        val next = digitsOf(gain)
        if (next != digits) {
            digits = next
            words = (if (gain <= SILENCE_DB) GainDb.Silence else GainDb.clamped(gain)).readout
        }
        return words
    }

    /** What a readout shows of [db] as one number: its tenths with their sign, and a number of its own for silence. */
    private fun digitsOf(db: Float): Int {
        if (db <= SILENCE_DB) return SILENT
        val held = db.coerceAtMost(GainDb.MAX)
        val tenths = (abs(held) * 10f).roundToInt()
        return if (held < 0f) -tenths else tenths
    }

    private companion object {
        const val NOTHING_SHOWN = Int.MAX_VALUE
        const val SILENT = Int.MIN_VALUE
    }
}

/**
 * A gain written in the draw phase in the composed readout's place (feature 015, spec FR-040): [modifier] goes on the
 * composed text, which then keeps its room and is not drawn, and writes what [live] says at each frame over the
 * middle of that room. The text is laid out again only when its words change. [shownDb] is what was written last, in
 * decibels with the bottom of the throw for silence, for a drag to start from; NaN before the first frame and while
 * the source says no number, when the composed readout is on show.
 */
private class DrawnGain(
    private val live: LiveValue,
    private val frame: LongState,
    private val measurer: TextMeasurer,
    private val style: TextStyle,
    private val color: Color,
) {
    private val text = GainReadoutText()
    private var laidOut: String? = null
    private var layout: TextLayoutResult? = null

    var shownDb = Float.NaN
        private set

    val modifier: Modifier = Modifier.drawWithContent {
        // The frame's tick is read here, in the draw phase: a frame redraws the readout and composes nothing.
        val db = live.read(frame.longValue)
        if (db.isNaN()) {
            // A source that has no number to say: the composed readout stands, and a drag starts from it.
            shownDb = Float.NaN
            drawContent()
            return@drawWithContent
        }
        shownDb = db.coerceIn(SILENCE_DB, GainDb.MAX)
        val written = layoutOf(text.of(db))
        // Whole pixels, as a composed text is placed.
        drawText(
            textLayoutResult = written,
            color = color,
            topLeft = Offset(((size.width - written.size.width) / 2f).roundToInt().toFloat(), ((size.height - written.size.height) / 2f).roundToInt().toFloat()),
        )
    }

    private fun layoutOf(words: String): TextLayoutResult {
        val held = layout
        // The words are the same object until a shown digit changes ([GainReadoutText]).
        if (held != null && words === laidOut) return held
        return measurer.measure(words, style, maxLines = 1).also {
            laidOut = words
            layout = it
        }
    }
}

/** [DrawnGain] for [live], kept while the source, the style and the colour are the same; its frames tick only while it is composed. */
@Composable
private fun rememberDrawnGain(live: LiveValue, style: TextStyle, color: Color): DrawnGain {
    val frame = rememberFrameTick(active = true)
    // The one text on show is kept by the readout itself: the measurer's own cache would hold what is never asked again.
    val measurer = rememberTextMeasurer(cacheSize = 0)
    return remember(live, frame, measurer, style, color) { DrawnGain(live, frame, measurer, style, color) }
}

internal const val GAIN_DESCRIPTION = "Gain"

/** Below this the readout reads "−∞" and the strip is silent (spec FR-023). */
internal const val SILENCE_DB = -60f
internal const val ARROW_STEP_DB = 0.5f
internal const val PAGE_STEP_DB = 6f
private const val DRAG_DB_PER_DP = 0.25f

/** The room "−2.4dB" needs in `tabularParam`; the expanded header's second row gives it exactly this beside its toggles. */
private const val MinWidthDp = 56
private val Int.dp get() = androidx.compose.ui.unit.Dp(this.toFloat())
