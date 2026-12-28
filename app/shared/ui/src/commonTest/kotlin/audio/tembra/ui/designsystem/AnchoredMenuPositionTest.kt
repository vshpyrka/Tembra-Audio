package audio.tembra.ui.designsystem

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertEquals

/** Where a dropdown list lies next to its control ([AnchoredMenuPosition]). */
class AnchoredMenuPositionTest {
    private val window = IntSize(1000, 2000)
    private val list = IntSize(400, 300)

    private fun place(anchor: IntRect, direction: LayoutDirection = LayoutDirection.Ltr, size: IntSize = list, window: IntSize = this.window) =
        AnchoredMenuPosition(margin = 100).calculatePosition(anchor, window, direction, size)

    @Test
    fun withRoomUnderItsControlTheListDropsFromIt() {
        assertEquals(IntOffset(100, 600), place(IntRect(100, 500, 300, 600)))
    }

    @Test
    fun withoutRoomUnderItsControlTheListStandsOnIt() {
        assertEquals(IntOffset(100, 1400), place(IntRect(100, 1700, 300, 1800)))
    }

    /** The metronome sheet's style row on the fold's screen, 2152 px tall with 214 px of system bars. */
    @Test
    fun aControlBelowTheBottomLimitKeepsItsListAtIt() {
        val placed = AnchoredMenuPosition(margin = 117).calculatePosition(IntRect(1525, 1913, 1779, 2030), IntSize(2076, 1938), LayoutDirection.Ltr, IntSize(390, 390))
        assertEquals(IntOffset(1525, 1913 - 390), placed)
    }

    @Test
    fun withRoomOnNeitherSideTheListStaysInsideTheLimits() {
        assertEquals(IntOffset(100, 100), place(IntRect(100, 200, 300, 300), window = IntSize(1000, 500)))
        assertEquals(IntOffset(100, 50), place(IntRect(100, 200, 300, 300), window = IntSize(1000, 400)))
    }

    @Test
    fun atTheWindowsSideTheListEndsAtItsControlsOtherEdge() {
        assertEquals(500, place(IntRect(700, 500, 900, 600)).x)
        assertEquals(100, place(IntRect(100, 500, 300, 600), LayoutDirection.Rtl).x)
        assertEquals(500, place(IntRect(700, 500, 900, 600), LayoutDirection.Rtl).x)
    }
}
