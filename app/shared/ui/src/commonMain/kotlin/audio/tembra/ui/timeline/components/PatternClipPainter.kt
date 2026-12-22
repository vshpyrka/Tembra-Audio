package audio.tembra.ui.timeline.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.isSpecified
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.PatternMiniature
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.timeline.PatternClipUi
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Draws one pattern clip into a drum track's lane (feature 014, spec FR-017; contracts/pads-ui.md §10): the block,
 * the caption band and the selection outline as [drawClip] draws a clip's, the Pads glyph before the name, and in the
 * body the miniature of the pattern, a mark for every hit in eight rows in the kit's order. An Accent fills its row in
 * the track's colour, a Normal hit is lower and a little lighter, a Soft one lower still at 40 %. The pattern is drawn
 * again for every repetition the clip plays, with a thin divider where each one after the first begins. Where a step is
 * narrower than [MIN_STEP_PX], neighbouring steps share a column that shows the strongest of their hits.
 *
 * [left] and [right] are the clip's edges in lane pixels and [pixelsPerBeat] the lane's zoom in device pixels; what
 * lies outside the lane is skipped, so the cost follows the lane's width and not the clip's length. Measured as
 * `PerfSection.TIMELINE_PATTERN_CLIP_DRAW`.
 */
internal fun DrawScope.drawPatternClip(
    clip: PatternClipUi,
    left: Float,
    right: Float,
    tint: Color,
    selected: Boolean,
    style: ClipStyle,
    measurer: TextMeasurer,
    pixelsPerBeat: Double,
    hovered: Boolean = false,
) = PerfTrace.section(PerfSection.TIMELINE_PATTERN_CLIP_DRAW) {
    val width = right - left
    val visibleLeft = max(left, 0f)
    val visibleRight = min(right, size.width)
    if (width <= 0f || visibleRight <= visibleLeft) return@section
    val top = CLIP_INSET
    val height = size.height - CLIP_INSET * 2
    val radius = CornerRadius(style.cornerRadiusPx)
    val blockSize = Size(width, height)
    drawRoundRect(tint.copy(alpha = if (hovered) CLIP_HOVER_ALPHA else BLOCK_ALPHA), topLeft = Offset(left, top), size = blockSize, cornerRadius = radius)
    // The caption: the glyph, where it fits, then the name in the room it leaves.
    val room = visibleRight - visibleLeft - CAPTION_PADDING * 2
    val fontSize = style.captionStyle.fontSize
    val glyphSide = if (fontSize.isSpecified) fontSize.toPx() * GLYPH_SCALE else GLYPH_FALLBACK
    val glyph = style.patternGlyph?.takeIf { room >= glyphSide }
    val nameStart = if (glyph != null) glyphSide + GLYPH_GAP else 0f
    val caption = measurer.measure(
        text = clip.name,
        style = style.captionStyle,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        constraints = Constraints(maxWidth = max(0f, room - nameStart).toInt()),
    )
    val bandHeight = caption.size.height + CAPTION_PADDING
    clipRect(left, top, right, top + bandHeight) {
        drawRoundRect(style.captionBand, topLeft = Offset(left, top), size = blockSize, cornerRadius = radius)
    }
    if (glyph != null) {
        translate(left = visibleLeft + CAPTION_PADDING, top = top + (bandHeight - glyphSide) / 2) {
            with(glyph) { draw(Size(glyphSide, glyphSide), colorFilter = style.captionTint) }
        }
    }
    drawText(caption, color = style.captionColor, topLeft = Offset(visibleLeft + CAPTION_PADDING + nameStart, top + CAPTION_PADDING / 2))
    drawMiniature(clip.miniature, left, visibleLeft, visibleRight, top + bandHeight, top + height, tint, pixelsPerBeat)
    if (selected) {
        val inset = style.outlineWidthPx / 2
        drawRoundRect(
            style.selectionOutline,
            topLeft = Offset(left + inset, top + inset),
            size = Size(width - style.outlineWidthPx, height - style.outlineWidthPx),
            cornerRadius = radius,
            style = Stroke(style.outlineWidthPx),
        )
    }
}

/**
 * The pattern's hits between [bodyTop] and [bodyBottom] for the part of the clip the lane shows, [visibleLeft] to
 * [visibleRight]; [left] is where the clip begins. The first repetition begins the clip's offset before [left].
 */
private fun DrawScope.drawMiniature(
    miniature: PatternMiniature,
    left: Float,
    visibleLeft: Float,
    visibleRight: Float,
    bodyTop: Float,
    bodyBottom: Float,
    tint: Color,
    pixelsPerBeat: Double,
) {
    val rowsTop = bodyTop + BODY_INSET
    val rowHeight = (bodyBottom - BODY_INSET - rowsTop) / SOUNDS.size
    val stepPx = (miniature.beatsPerStep * pixelsPerBeat).toFloat()
    val periodPx = (miniature.periodBeats * pixelsPerBeat).toFloat()
    if (rowHeight < MIN_ROW_PX || !(stepPx > 0f) || !(periodPx > 0f) || periodPx.isInfinite()) return
    // Below three pixels a step, as many steps share a column as make it three pixels wide again.
    val merged = if (stepPx >= MIN_STEP_PX) 1 else ceil(MIN_STEP_PX / stepPx).toInt()
    val columnPx = stepPx * merged
    val steps = miniature.bars * miniature.stepsPerBar
    val offsetPx = ((miniature.offsetBeats % miniature.periodBeats) * pixelsPerBeat).toFloat()
    val origin = left - offsetPx
    val rowGap = if (rowHeight >= ROW_GAP_FROM) ROW_GAP_PX else 0f
    clipRect(visibleLeft, bodyTop, visibleRight, bodyBottom) {
        var repetition = max(0, floor((visibleLeft - origin) / periodPx).toInt())
        while (true) {
            val start = origin + repetition * periodPx
            if (start >= visibleRight) break
            if (repetition > 0 && start > left) {
                drawRect(tint.copy(alpha = DIVIDER_ALPHA), topLeft = Offset(floor(start), bodyTop), size = Size(DIVIDER_PX, bodyBottom - bodyTop))
            }
            var step = 0
            while (step < steps) {
                val x = start + step * stepPx
                if (x >= visibleRight) break
                if (x + columnPx > visibleLeft) {
                    val markLeft = floor(x) + MARK_GAP_PX
                    val markWidth = max(MIN_MARK_PX, floor(x + columnPx) - markLeft)
                    val last = min(step + merged, steps)
                    for (row in SOUNDS.indices) {
                        var code = 0
                        for (at in step until last) code = max(code, miniature.levelCode(SOUNDS[row], at / miniature.stepsPerBar, at % miniature.stepsPerBar))
                        if (code == 0) continue
                        // The share of the row's height a hit of this level takes, and how solid it is.
                        val share: Float
                        val color: Color
                        when (code) {
                            ACCENT -> {
                                share = 1f
                                color = tint
                            }
                            NORMAL -> {
                                share = NORMAL_SHARE
                                color = tint.copy(alpha = NORMAL_ALPHA)
                            }
                            // Soft, the lowest level a step holds.
                            else -> {
                                share = SOFT_SHARE
                                color = tint.copy(alpha = SOFT_ALPHA)
                            }
                        }
                        val markHeight = max(MIN_MARK_PX, (rowHeight - rowGap) * share)
                        val markTop = rowsTop + row * rowHeight + (rowHeight - markHeight) / 2
                        drawRect(color, topLeft = Offset(markLeft, markTop), size = Size(markWidth, markHeight))
                    }
                }
                step += merged
            }
            repetition++
        }
    }
}

/** The eight sounds in the kit's order, the rows from the top; held so the draw allocates no list. */
private val SOUNDS = DrumSound.entries
private val ACCENT = HitLevel.Accent.code
private val NORMAL = HitLevel.Normal.code

/** A step narrower than this many pixels shares its column with its neighbours (spec FR-017). */
private const val MIN_STEP_PX = 3f
private const val MIN_ROW_PX = 1f
private const val MIN_MARK_PX = 1f

/** The pixel left free before every mark, so hits on neighbouring steps stay apart. */
private const val MARK_GAP_PX = 1f
private const val ROW_GAP_PX = 1f
private const val ROW_GAP_FROM = 4f
private const val BODY_INSET = 3f
private const val DIVIDER_PX = 1f
private const val DIVIDER_ALPHA = 0.6f
private const val NORMAL_SHARE = 0.7f
private const val NORMAL_ALPHA = 0.8f
private const val SOFT_SHARE = 0.45f

/** A Soft hit's mark at 40 % (spec FR-017). */
private const val SOFT_ALPHA = 0.4f

/** The glyph's side against the caption's font size, and the gap between it and the name. */
private const val GLYPH_SCALE = 1.2f
private const val GLYPH_FALLBACK = 14f
private const val GLYPH_GAP = 4f
