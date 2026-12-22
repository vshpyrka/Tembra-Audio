package audio.tembra.ui.pads

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import audio.tembra.core.drums.DrumSound
import audio.tembra.ui.designsystem.averageColorAt
import audio.tembra.ui.designsystem.distanceTo
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** The bounds, in the root's pixels, of the node tagged [tag]. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.boundsOf(tag: String, useUnmergedTree: Boolean = false): Rect = onNodeWithTag(tag, useUnmergedTree).fetchSemanticsNode().boundsInRoot

/** A step's centre as a position inside the step field: where a pointer of the field's own input goes for it. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.stepCentre(step: Int, sound: DrumSound = DrumSound.Kick): Offset =
    boundsOf(PadsTestTags.step(sound, step)).center - boundsOf(PadsTestTags.STEPS).topLeft

/**
 * The colour in [image], a capture of the root, inside the node tagged [tag]: at [fx] of its width and [fy] of its
 * height from its top left corner, moved by ([dx], [dy]) pixels.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.colorIn(
    image: ImageBitmap,
    tag: String,
    fx: Float,
    fy: Float,
    dx: Float = 0f,
    dy: Float = 0f,
    radius: Int = 1,
    useUnmergedTree: Boolean = false,
): Color {
    val bounds = boundsOf(tag, useUnmergedTree)
    return image.averageColorAt((bounds.left + bounds.width * fx + dx).roundToInt(), (bounds.top + bounds.height * fy + dy).roundToInt(), radius)
}

/**
 * True when the step tagged [tag] carries a 2 dp stroke of [playhead] along the middle of its top edge in [image], a
 * capture of the root: the sounding step's outline, or the focus ring when [playhead] is the ring's colour. The stroke
 * is drawn where the step's edge falls, while the step's node sits on whole pixels, so it starts within half a pixel of
 * the node's top: the probe reads every pixel row it can touch and takes the one closest to [playhead]. A stroke two
 * pixels wide covers one row whole. A narrower one, where a host lowered the density to fit its box into the window
 * ([dp] pixels to a dp, 0.75 in the Android 14 desktop's test window), may cover no row whole, though one by at least
 * half its width: the tolerance grows by the share that row leaves of the farthest ground's distance. A node inside a
 * merged one, as a bar chip's drawn surface is, is found in the unmerged tree ([useUnmergedTree]).
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.outlinedIn(image: ImageBitmap, tag: String, playhead: Color, dp: Float, useUnmergedTree: Boolean = false): Boolean {
    val bounds = boundsOf(tag, useUnmergedTree)
    val stroke = OUTLINE_DP * dp
    val x = bounds.center.x.roundToInt()
    val rows = floor(bounds.top - 0.5f).toInt()..<ceil(bounds.top + stroke + 0.5f).toInt()
    val closest = rows.minOf { y -> image.averageColorAt(x, y, radius = 0).distanceTo(playhead) }
    val uncovered = 1f - (stroke / 2f).coerceAtMost(1f)
    return closest < OUTLINE_TOLERANCE + uncovered * FARTHEST_GROUND
}

/** The sounding step's outline, the bar chip's and the focus ring are each 2 dp wide. */
private const val OUTLINE_DP = 2f

/** How far a pixel the stroke covers whole may lie from its colour. */
private const val OUTLINE_TOLERANCE = 0.12f

/**
 * The farthest a stroke's colour lies from a ground it is drawn over: the ring's `primary` from `canvasLevel0`, 1.38
 * (the playhead's violet, 1.24). Every colour a step shows near its top edge without the stroke lies at least 0.64 from
 * either (the hit's wine), the rose of an Accent's mark and a pulse lying 7 and 3 dp further down.
 */
private const val FARTHEST_GROUND = 1.38f

/** The x of every pixel of [image] inside [bounds] that has [color], within [tolerance]. */
internal fun ImageBitmap.columnsOf(color: Color, bounds: Rect, tolerance: Float = 0.12f): List<Int> {
    val pixels = toPixelMap()
    val found = ArrayList<Int>()
    for (y in bounds.top.roundToInt().coerceAtLeast(0) until bounds.bottom.roundToInt().coerceAtMost(pixels.height)) {
        for (x in bounds.left.roundToInt().coerceAtLeast(0) until bounds.right.roundToInt().coerceAtMost(pixels.width)) {
            if (pixels[x, y].distanceTo(color) < tolerance) found += x
        }
    }
    return found
}
