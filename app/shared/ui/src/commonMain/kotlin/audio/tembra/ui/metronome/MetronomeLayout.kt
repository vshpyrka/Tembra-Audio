package audio.tembra.ui.metronome

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import audio.tembra.ui.posture.TabletopFold
import audio.tembra.ui.theme.WindowWidth

/**
 * The form the metronome takes, derived from the window and never stored (data-model.md §9): the tuner's bands.
 * [Phone] under 600 dp, [Stacked] in the medium band of a tall window, [Wide] from 840 dp when the window is at least
 * 480 dp tall, and [Landscape] from 600 dp when it is shorter than that.
 */
enum class MetronomeLayout {
    /**
     * The compact-width form: [Stacked] with the dial card running edge to edge (no side margin, square corners); the
     * settings and the tap and play row keep the page margin.
     */
    Phone,
    Stacked,
    Wide,
    Landscape,

    /** A foldable in tabletop posture: watched content above the fold, settings below it (feature 005, research R5). */
    Tabletop,

    /**
     * The dial-first form for a screen too short for the [Stacked] or [Phone] card over the dial: the accent cells over the dial
     * card, which fills the height, the tap and play row under it, and the other settings in a sheet. Born as the
     * iPhone Duo experiment (its closed screen); since 2026-10-16 also any [Stacked] or [Phone] screen under [PocketBelow] of
     * content (a short desktop window, a split-screen half), where the dial gives way to a tempo row in the shortest.
     */
    Pocket;

    /** [Pocket] in place of [Stacked] or [Phone] when the screen's content is under [PocketBelow] tall; every other form stays. */
    fun forContentHeight(height: Dp): MetronomeLayout =
        if ((this == Stacked || this == Phone) && height < PocketBelow) Pocket else this

    companion object {
        /**
         * The content height under which [Stacked] gives way to [Pocket]: where [Stacked] stops fitting whole. Its bar-shape
         * card, sound pill, dial card at the 160 dp dial and the pinned tap and play row need 617.3 dp at the default
         * font (up to 620.3 dp, at 260 dpi, where the parts round up to whole pixels, hence 621 since 2026-12-31) while the
         * accent cells keep one row (every time signature from about 380 dp wide, the whole medium band beside the rail
         * included; 7/8 on a 360 dp phone wraps into two rows and needs 717 dp, so it still scrolls),
         * so under 621 dp it would scroll and cut the dial at the viewport. Since 2026-12-05 (the owner's request after a
         * 795 × 568 dp desktop window, 520 dp under its caption, showed half the dial) that is the line, so the
         * 772 × 511 dp survey window (463 dp), that window and a 360 × 720 dp phone with three-button navigation
         * (584 dp) take [Pocket], and the survey's 700 × 708 dp window (660 dp) keeps [Stacked]. It was 506 dp from
         * 2026-10-16 (450 dp under the shell's former 56 dp top bar), which left [Stacked] scrolling between the two.
         * Larger fonts can still make [Stacked] scroll above the line.
         */
        val PocketBelow: Dp = 621.dp

        fun from(width: WindowWidth, isShort: Boolean): MetronomeLayout = when (width) {
            WindowWidth.Compact -> Phone
            WindowWidth.Medium -> if (isShort) Landscape else Stacked
            WindowWidth.Expanded -> if (isShort) Landscape else Wide
        }

        /** The layout of a measured window size class (breakpoints 600 dp and 840 dp wide, 480 dp tall). */
        fun from(windowSizeClass: WindowSizeClass): MetronomeLayout = from(
            width = WindowWidth.from(windowSizeClass),
            isShort = !windowSizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND),
        )

        /** [Tabletop] whenever the window has a tabletop [fold], at any size class; otherwise the window's band. */
        fun from(windowSizeClass: WindowSizeClass, fold: TabletopFold?): MetronomeLayout =
            if (fold != null) Tabletop else from(windowSizeClass)

        /** As [from], with [Pocket] in place of a compact-width [Phone] form on the iPhone Duo (the experiment). */
        fun from(windowSizeClass: WindowSizeClass, fold: TabletopFold?, iphoneDuo: Boolean): MetronomeLayout {
            val layout = from(windowSizeClass, fold)
            val compact = WindowWidth.from(windowSizeClass) == WindowWidth.Compact
            return if (iphoneDuo && compact && layout == Phone) Pocket else layout
        }
    }
}
