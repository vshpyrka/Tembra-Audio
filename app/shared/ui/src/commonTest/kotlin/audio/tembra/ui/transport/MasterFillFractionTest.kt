package audio.tembra.ui.transport

import kotlin.test.Test
import kotlin.test.assertEquals

/** The master volume track's `primary` part ends under the handle's centre: 0, half and all of the track at 0, 50 and 100 %. */
class MasterFillFractionTest {
    private val range = 0f..100f

    @Test
    fun theFillGrowsFromNothingToTheWholeTrack() {
        assertEquals(0f, masterFillFraction(0f, range))
        assertEquals(0.5f, masterFillFraction(50f, range))
        assertEquals(0.8f, masterFillFraction(80f, range))
        assertEquals(1f, masterFillFraction(100f, range))
    }

    @Test
    fun aValueOutsideTheRangeIsClamped() {
        assertEquals(0f, masterFillFraction(-5f, range))
        assertEquals(1f, masterFillFraction(120f, range))
        assertEquals(0f, masterFillFraction(3f, 5f..5f))
    }
}
