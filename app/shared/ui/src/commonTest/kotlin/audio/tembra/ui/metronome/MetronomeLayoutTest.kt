package audio.tembra.ui.metronome

import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import audio.tembra.ui.posture.TabletopFold
import audio.tembra.ui.theme.WindowWidth
import kotlin.test.Test
import kotlin.test.assertEquals

/** The metronome's layout from the window (data-model.md §9): the tuner's bands. */
class MetronomeLayoutTest {

    private fun layoutOf(widthDp: Int, heightDp: Int): MetronomeLayout =
        MetronomeLayout.from(WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp, heightDp))

    @Test
    fun compactWindowsAreAlwaysPhone() {
        assertEquals(MetronomeLayout.Phone, MetronomeLayout.from(WindowWidth.Compact, isShort = false))
        assertEquals(MetronomeLayout.Phone, MetronomeLayout.from(WindowWidth.Compact, isShort = true))
    }

    @Test
    fun tallMediumWindowsAreStackedAndTallExpandedOnesWide() {
        assertEquals(MetronomeLayout.Stacked, MetronomeLayout.from(WindowWidth.Medium, isShort = false))
        assertEquals(MetronomeLayout.Wide, MetronomeLayout.from(WindowWidth.Expanded, isShort = false))
    }

    @Test
    fun shortWindowsFromMediumWidthAreLandscape() {
        assertEquals(MetronomeLayout.Landscape, MetronomeLayout.from(WindowWidth.Medium, isShort = true))
        assertEquals(MetronomeLayout.Landscape, MetronomeLayout.from(WindowWidth.Expanded, isShort = true))
    }

    @Test
    fun measuredWindows() {
        assertEquals(MetronomeLayout.Phone, layoutOf(360, 800))
        assertEquals(MetronomeLayout.Stacked, layoutOf(600, 900))
        assertEquals(MetronomeLayout.Wide, layoutOf(840, 500))
        assertEquals(MetronomeLayout.Landscape, layoutOf(900, 400))
        assertEquals(MetronomeLayout.Wide, layoutOf(1024, 768))
    }

    /**
     * Pocket wherever the stacked card over the dial would scroll (2026-12-05, the owner's request): the tablet survey's
     * desktop windows of 772 × 511, 560 × 480 and 420 × 380 dp (463, 368 and 268 dp of content), a 360 × 640 dp phone
     * (505 dp), the 795 × 568 dp desktop window (520 dp under its 48 dp caption) and a 360 × 720 dp phone with
     * three-button navigation (584 dp) all take Pocket; the survey's 700 × 708 dp window (660 dp) keeps the stacked card.
     */
    @Test
    fun aStackedScreenWithUnder618DpOfContentTakesThePocketForm() {
        for (form in listOf(MetronomeLayout.Stacked, MetronomeLayout.Phone)) {
            for (height in listOf(463, 368, 268, 505, 520, 584, 617)) {
                assertEquals(MetronomeLayout.Pocket, form.forContentHeight(height.dp), "$form $height dp")
            }
            for (height in listOf(618, 660, 800)) {
                assertEquals(form, form.forContentHeight(height.dp), "$form $height dp")
            }
        }
    }

    @Test
    fun onlyTheStackedAndPhoneFormsGiveWayToAShortScreen() {
        for (layout in listOf(MetronomeLayout.Wide, MetronomeLayout.Landscape, MetronomeLayout.Tabletop, MetronomeLayout.Pocket)) {
            assertEquals(layout, layout.forContentHeight(200.dp))
        }
    }

    @Test
    fun aCompactWindowOnTheIphoneDuoTakesThePocketForm() {
        val compact = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(360, 800)
        assertEquals(MetronomeLayout.Pocket, MetronomeLayout.from(compact, fold = null, iphoneDuo = true))
        assertEquals(MetronomeLayout.Phone, MetronomeLayout.from(compact, fold = null, iphoneDuo = false))
        val medium = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(600, 900)
        assertEquals(MetronomeLayout.Stacked, MetronomeLayout.from(medium, fold = null, iphoneDuo = true))
    }

    @Test
    fun aTabletopFoldWinsOverEveryBand() {
        val fold = TabletopFold(top = 1038f, bottom = 1038f)
        for ((width, height) in listOf(883 to 852, 360 to 800, 900 to 400, 1280 to 800)) {
            val sizeClass = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(width, height)
            assertEquals(MetronomeLayout.Tabletop, MetronomeLayout.from(sizeClass, fold), "$width x $height")
            assertEquals(MetronomeLayout.from(sizeClass), MetronomeLayout.from(sizeClass, fold = null), "$width x $height without a fold")
        }
    }
}
