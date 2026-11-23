package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import audio.tembra.core.effects.SettingUnit
import audio.tembra.engine.EffectLevels
import audio.tembra.ui.designsystem.testTagIfSet
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.tuner.LevelSmoother
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A compressor's gain-reduction meter (feature 013, contracts/effects-ui.md "ReductionMeter"; spec FR-030, FR-048,
 * FR-066; research R15): a bar from 0 dB at its top to −24 dB at its foot, as tall as the unit square of the plot it
 * stands in, with marks at 0, −3, −6, −12, −18 and −24 dB and the current reduction as a number under it. The colours
 * are the mixer's meter's: `meter_body` down to −12 dB and `meter_warning` beyond.
 *
 * Every frame reads [telemetry] inside `drawBehind` through [tick], on a layer of its own, so nothing recomposes for a
 * reading and the plot beside it is not drawn again (Constitution II): one read a frame, the 30 ms smoothing of the
 * mixer's meters between frames (dropped under reduce motion: the reading is information and keeps moving), the number
 * written from figures measured once. Without a [slot] (the effect does not sound, or a ninth card is watching), and
 * while the engine reports the effect as not sounding, the meter rests at 0 and reads nothing.
 *
 * It says "Gain reduction" and its value in decibels, from a mirror that reads the same telemetry ten times a second,
 * so what it says does not depend on the bar being drawn.
 */
@Composable
internal fun ReductionMeter(
    slot: Int,
    telemetry: EffectTelemetry,
    tick: LongState,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    val style = rememberPlotStyle()
    val reduceMotion = TembraTheme.motion.reduceMotion
    val measurer = rememberTextMeasurer()
    val digits = remember(style, measurer) { PlotDigits(measurer, style.labelStyle) }
    val marks = remember(style, measurer) { MarkDb.map { measurer.measure(SettingUnit.Width.format(it), style.labelStyle) } }
    val levels = remember { EffectLevels() }
    val smoother = remember(slot) { LevelSmoother() }
    val watching = slot in 0 until EffectLevels.SLOTS
    val mirror = rememberEffectLevelMirror(slot, telemetry)
    val said = mirror.reductionDb.floatValue
    Box(
        modifier = modifier
            .width(PlotDefaults.MeterWidth)
            .graphicsLayer()
            .drawBehind {
                val frameNanos = tick.longValue
                if (watching) telemetry.read(frameNanos, levels)
                val reading = if (watching) EffectLevelMirror.reductionOf(levels, slot) else 0f
                val reduction = if (reduceMotion) reading else smoother.advance(reading, frameNanos)

                val top = style.paddingTop
                val foot = size.height - style.paddingBottom
                val height = (foot - top).coerceAtLeast(0f)
                val right = size.width - style.meterInset
                val left = right - style.meterBarWidth
                val radius = CornerRadius(style.meterBarWidth / 2f)
                drawRoundRect(style.meterTrack, topLeft = Offset(left, top), size = Size(style.meterBarWidth, height), cornerRadius = radius)
                val filled = height * (reduction / EffectLevelMirror.FLOOR_DB).coerceIn(0f, 1f)
                val warningFrom = height * (WARNING_FROM_DB / EffectLevelMirror.FLOOR_DB)
                if (filled > 0f) {
                    drawRoundRect(style.meterBody, topLeft = Offset(left, top), size = Size(style.meterBarWidth, min(filled, warningFrom)), cornerRadius = radius)
                }
                if (filled > warningFrom) {
                    drawRect(style.meterWarning, topLeft = Offset(left, top + warningFrom), size = Size(style.meterBarWidth, filled - warningFrom))
                }

                val tickLeft = left - style.meterTick
                for (index in MarkDb.indices) {
                    val y = crispLine(top + height * (MarkDb[index] / EffectLevelMirror.FLOOR_DB), style.lineWidth)
                    drawLine(style.reference, Offset(tickLeft, y), Offset(left, y), style.lineWidth)
                    // Each mark's figure beside it, level with it; the last one ends at the bar's foot, above the number.
                    val label = marks[index]
                    val labelTop = (y - label.size.height / 2f).coerceAtMost(foot - label.size.height)
                    drawText(label, color = style.label, topLeft = Offset(tickLeft - style.labelGap - label.size.width, labelTop))
                }

                val tenths = (-reduction * TENTHS).roundToInt().coerceAtLeast(0)
                digits.draw(this, tenths, negative = tenths > 0, right = right, top = foot + style.labelGap, color = style.reading)
            }
            .semantics {
                contentDescription = EffectsCopy.gainReduction
                stateDescription = EffectsCopy.reduction(said)
            }
            .testTagIfSet(testTag),
    )
}

/** The meter's marks, in dB, from its top to its foot (spec FR-030). */
private val MarkDb = floatArrayOf(0f, -3f, -6f, -12f, -18f, -24f)

/** Reduction deeper than this is drawn in the warning colour. */
private const val WARNING_FROM_DB = -12f

private const val TENTHS = 10f
