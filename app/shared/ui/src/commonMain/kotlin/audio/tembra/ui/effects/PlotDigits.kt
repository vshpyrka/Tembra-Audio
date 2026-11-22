package audio.tembra.ui.effects

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText

/**
 * The figures of a number that is written again each frame (feature 013, spec FR-030: a compressor's reduction), each
 * measured once, so that writing the number in the draw phase measures no text and allocates nothing. The style has
 * tabular figures: every digit is as wide as the next, and the number does not jitter as it changes.
 */
internal class PlotDigits(measurer: TextMeasurer, style: TextStyle) {
    private val digits = Array(DIGITS) { measurer.measure(it.toString(), style) }
    private val minus = measurer.measure(MINUS, style)
    private val point = measurer.measure(POINT, style)

    /**
     * Writes [tenths] tenths with one decimal, "12.5", ending at [right] with its top at [top], and the true minus
     * before it when [negative]. Allocates nothing.
     */
    fun draw(scope: DrawScope, tenths: Int, negative: Boolean, right: Float, top: Float, color: Color) {
        var edge = scope.put(digits[tenths % DIGITS], right, top, color)
        edge = scope.put(point, edge, top, color)
        var whole = tenths / DIGITS
        do {
            edge = scope.put(digits[whole % DIGITS], edge, top, color)
            whole /= DIGITS
        } while (whole > 0)
        if (negative) scope.put(minus, edge, top, color)
    }

    /** Writes [glyph] ending at [right] and returns where it begins. */
    private fun DrawScope.put(glyph: TextLayoutResult, right: Float, top: Float, color: Color): Float {
        val left = right - glyph.size.width
        drawText(glyph, color = color, topLeft = Offset(left, top))
        return left
    }

    private companion object {
        const val DIGITS = 10
        const val MINUS = "−"
        const val POINT = "."
    }
}
