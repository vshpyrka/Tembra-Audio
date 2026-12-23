package audio.tembra.ui.automation

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Everything a lane draws and measures is made through the curve toolkit (feature 015, contracts/automation-ui.md §3,
 * contracts/curve-toolkit-additions.md §4 "One implementation"; spec FR-015, SC-014): the static check over the
 * sources of `ui.automation`. It reads the code without its comments and refuses
 *
 * - a path made or built there (`Path(`, a path's own `quadraticTo`, `relative…To`, `arcTo`, `addPath`, `close()`): a
 *   line is written into a `MutableCurve` and reaches a path through `CurvePath.writeTo` alone;
 * - `drawLine` for the curve: the call is allowed only in the colours of the lane's two straight lines, the default's
 *   reference line and a readout's guide line, and no points are joined into lines;
 * - distance arithmetic and interpolation beside the toolkit's calls (`hypot`, `sqrt`, a square, `pow`, `atan`,
 *   `getDistance`, `lerp`, a value plus a share of a difference): a touch is measured by `Curve.nearest` and a value
 *   between two points by the toolkit's bend.
 *
 * It also holds the lane to the calls it is to make instead. Runs on the JVM host because it reads repository files.
 */
class AutomationToolkitOnlyTest {

    private val sources = File(System.getProperty("tembra.repoRoot"), "app/shared/ui/src/commonMain/kotlin/audio/tembra/ui/automation")

    /** Every source of the package as its code alone, by its file name. */
    private val code: Map<String, String> by lazy {
        sources.listFiles { file -> file.isFile && file.extension == "kt" }.orEmpty().sortedBy { it.name }.associate { it.name to codeOf(it.readText()) }
    }

    @Test
    fun theLanesSourcesAreAmongThoseRead() {
        assertTrue(sources.isDirectory, "the package has moved: $sources")
        for (name in LANE_SOURCES) assertTrue(name in code, "$name is not among the sources read: ${code.keys}")
    }

    @Test
    fun noPathIsMadeOrBuiltBesideTheToolkit() {
        assertEquals(emptyList(), found(PATHS), "a path is made or built in ui.automation, beside CurvePath")
    }

    @Test
    fun noLineIsDrawnForTheCurve() {
        assertEquals(emptyList(), found(CURVE_LINES), "a line is drawn in ui.automation that is not the reference line or the guide line")
    }

    @Test
    fun nothingIsMeasuredOrInterpolatedBesideTheToolkit() {
        assertEquals(emptyList(), found(MEASURES), "ui.automation measures or interpolates beside the toolkit's calls")
    }

    @Test
    fun theLaneDrawsAndMeasuresThroughTheToolkit() {
        val draw = code.getValue("LaneDraw.kt")
        for (call in listOf("MutableCurve()", ".bendTo(", ".slice(", ".writeTo(", "drawCurveHandle(", "PlotTransform()")) {
            assertTrue(call in draw, "LaneDraw.kt does not call the toolkit's $call")
        }
        val gestures = code.getValue("LaneGestures.kt")
        for (call in listOf(".nearest(", "CurveNearest()", "dragByPointer(")) assertTrue(call in gestures, "LaneGestures.kt does not call $call")
        assertTrue("PlotReadout(" in code.getValue("AutomationLane.kt"), "the lane's readout is not the plots', which `readoutPlace` places")
    }

    @Test
    fun theCheckRefusesWhatItIsFor() {
        val refused = listOf(
            PATHS to "val outline = Path()",
            PATHS to "outline.quadraticTo(x1, y1, x2, y2)",
            PATHS to "outline.close()",
            CURVE_LINES to "drawLine(style.curve, Offset(x0, y0), Offset(x1, y1), width)",
            CURVE_LINES to "drawLine(color, from, to)",
            CURVE_LINES to "drawPoints(points, PointMode.Polygon, color)",
            MEASURES to "val distance = hypot(x - pointX, y - pointY)",
            MEASURES to "val distance = sqrt(dx * dx + dy * dy)",
            MEASURES to "if (dx * dx + dy * dy <= reach) select()",
            MEASURES to "val distance = (touch - point).getDistance()",
            MEASURES to "val value = from + (to - from) * fraction",
            MEASURES to "val value = lerp(from, to, fraction)",
        )
        for ((rules, line) in refused) assertTrue(rules.any { it.containsMatchIn(codeOf(line)) }, "not refused: $line")
        val allowed = listOf(
            "drawLine(style.reference, Offset(0f, row), Offset(size.width, row), style.lineWidth, pathEffect = style.dotted)",
            "drawLine(style.guide, Offset(column, 0f), Offset(column, centre.y), style.lineWidth)",
            "drawPath(canvas.curve, style.curve, style = style.curveStroke)",
            "frame.curve.writeTo(canvas.curve, frame.pixels)",
            "whole.lineTo(x, flipped(row))",
            "// a comment may say Path( and hypot( and drawLine(color",
            "/* and so may this one: sqrt(x * x) */ val index = place * 2",
            "val high = max(low, heldTravel + (1f - highest))",
        )
        for (line in allowed) {
            val hit = (PATHS + CURVE_LINES + MEASURES).firstOrNull { it.containsMatchIn(codeOf(line)) }
            assertTrue(hit == null, "refused by $hit: $line")
        }
    }

    /** Every line of the package's code that one of [rules] refuses, as "File.kt: the line". */
    private fun found(rules: List<Regex>): List<String> = code.flatMap { (name, text) ->
        text.lines().filter { line -> rules.any { it.containsMatchIn(line) } }.map { "$name: ${it.trim()}" }
    }

    /** [source] without its comments: the block comments, the documentation among them, and what follows `//` on a line. */
    private fun codeOf(source: String): String = source.replace(BLOCK_COMMENT, " ").lines().joinToString("\n") { it.substringBefore("//") }

    private companion object {
        val LANE_SOURCES = listOf("AutomationLane.kt", "LaneDraw.kt", "LaneGestures.kt")

        val BLOCK_COMMENT = Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL)

        /** A path made, and the calls only a path has; `drawPath` and a `MutableCurve`'s `moveTo`, `lineTo` and `quadTo` are the toolkit's way. */
        val PATHS = listOf(
            Regex("""\bPath\("""),
            Regex("""\.quadraticTo\(|\.quadraticBezierTo\(|\.relative\w+To\(|\.arcTo\(|\.arcToRad\(|\.addPath\(|\.addOval\(|\.addArc\("""),
            Regex("""\.close\(\)"""),
        )

        /** `drawLine` in any colour but the two straight lines' own, and points joined into lines. */
        val CURVE_LINES = listOf(
            Regex("""\bdrawLine\((?!style\.(reference|guide)\b)"""),
            Regex("""PointMode\.(Lines|Polygon)"""),
        )

        /** Distances and interpolation written out by hand. */
        val MEASURES = listOf(
            Regex("""\b(hypot|sqrt|cbrt|atan|atan2|lerp)\("""),
            Regex("""\.pow\(|\bgetDistance(Squared)?\b"""),
            // A square: the same name on both sides of a product.
            Regex("""\b([A-Za-z_]\w*) \* \1\b"""),
            // A value plus a share of a difference.
            Regex("""\+ \([\w.]+ - [\w.]+\) \*"""),
        )
    }
}
