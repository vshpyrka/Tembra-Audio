package audio.tembra.ui.pads

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The density [PadsHost] lays its box out at ([fittedDensity]): the platform's where the window holds the box, else
 * one that fits it, and always one at which the box's whole pixels read back as at least its dp, which the layout's
 * rules count with. The windows are those of the targets the lanes run on.
 */
class PadsHostTest {

    private fun readBack(dp: Float, density: Float): Float = (dp * density).roundToInt() / density

    @Test
    fun aBoxTheWindowHoldsKeepsThePlatformsDensity() {
        // The desktop window of the Android 17 emulator, 1 280 × 800 dp at 1.5.
        assertEquals(1.5f, fittedDensity(1.5f, 1920, 1200, DpSize(1012.dp, 700.dp)))
    }

    @Test
    fun onTheFoldsInnerScreenTheGridsBoxReadsBackAtItsWidth() {
        // 2 076 px across at 2.4375: 1 012 dp fit at 2.0513835, where 2 076 px read back as 1 011.99994 dp.
        val fit = fittedDensity(2.4375f, 2076, 2152, DpSize(1012.dp, 700.dp))
        assertTrue(fit <= 2076 / 1012f, "the density $fit does not fit the box into 2 076 px")
        assertTrue((1012 * fit).roundToInt() <= 2076, "the box is wider than the window at $fit")
        assertTrue(readBack(1012f, fit) >= 1012f, "1 012 dp read back as ${readBack(1012f, fit)} dp at $fit")
        assertTrue(readBack(700f, fit) >= 700f, "700 dp read back as ${readBack(700f, fit)} dp at $fit")
    }

    @Test
    fun aDensityWhoseRoundingFallsShortStepsDownUntilItReadsBack() {
        // At 2.2 px a dp, 1 012 dp are 2 226.4 px, made 2 226, which read back as 1 011.8 dp: the box asks for less.
        val fit = fittedDensity(2.2f, 4000, 4000, DpSize(1012.dp, 700.dp))
        assertTrue(fit < 2.2f && fit > 2.19f, "the density is $fit")
        assertTrue(readBack(1012f, fit) >= 1012f && readBack(700f, fit) >= 700f, "the box reads back short at $fit")
    }

    @Test
    fun aDensityTheTestAsksForIsKeptWhereTheWindowHoldsTheBox() {
        // The Android 14 desktop emulator's test window, 824 × 706 px: 336 × 288 dp at 2.4375 are 819 × 702 px.
        assertEquals(2.4375f, fittedDensity(2.4375f, 824, 706, DpSize(336.dp, 288.dp)))
    }
}
