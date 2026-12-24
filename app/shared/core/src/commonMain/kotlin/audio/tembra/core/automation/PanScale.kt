package audio.tembra.core.automation

import audio.tembra.core.project.Pan
import kotlin.math.roundToInt

/**
 * A track's pan (feature 015, data-model.md §1.5): −100 (full left) through 0 (the centre) to 100 (full right), in
 * equal parts. A point may lie between two whole figures; the readout and the track's own pan are whole.
 */
data object PanScale : SettingScale {
    override val range: ClosedFloatingPointRange<Float> = -FULL..FULL
    override val default: Float = 0f
    override val law: TravelLaw = TravelLaw.Linear
    override val settlesOnDefault: Boolean = true
    override val centred: Boolean = true

    override fun travelOf(value: Float): Float = (held(value) + Pan.MAX) / SPAN

    override fun valueAt(travel: Float): Float = if (travel.isNaN()) default else travel.coerceIn(0f, 1f) * SPAN - Pan.MAX

    override fun step(value: Float, steps: Int): Float = held(held(value) + steps * STEP)

    override fun page(value: Float, pages: Int): Float = held(held(value) + pages * PAGE)

    override fun format(value: Float): String = Pan(held(value).roundToInt()).readout

    override fun shownAs(value: Float): Int = held(value).roundToInt()

    override fun words(value: Float): String {
        val percent = held(value).roundToInt()
        return when {
            percent == 0 -> "centre"
            percent < 0 -> "${-percent} percent left"
            else -> "$percent percent right"
        }
    }

    /**
     * [value] inside the range; the default for a value that is not a number. Held against the two figures themselves:
     * read through [range] each end comes boxed, and a pan that follows a curve is converted for every frame.
     */
    internal fun held(value: Float): Float = if (value.isNaN()) default else value.coerceIn(-FULL, FULL)

    private const val FULL = Pan.MAX.toFloat()

    private const val SPAN = 2f * Pan.MAX
    private const val STEP = 1f
    private const val PAGE = 10f
}
