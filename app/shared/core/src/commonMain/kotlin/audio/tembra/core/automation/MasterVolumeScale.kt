package audio.tembra.core.automation

import audio.tembra.core.project.Project
import kotlin.math.roundToInt

/**
 * The master volume (feature 015, data-model.md §1.5): a percentage 0…100 in equal parts, resting at feature 009's
 * default of 80. It does not settle on its default: no figure of a master volume is a centre.
 */
data object MasterVolumeScale : SettingScale {
    override val range: ClosedFloatingPointRange<Float> = 0f..FULL
    override val default: Float = Project.DEFAULT_MASTER_VOLUME.toFloat()
    override val law: TravelLaw = TravelLaw.Linear
    override val settlesOnDefault: Boolean = false
    override val centred: Boolean = false

    override fun travelOf(value: Float): Float = held(value) / FULL

    override fun valueAt(travel: Float): Float = if (travel.isNaN()) default else travel.coerceIn(0f, 1f) * FULL

    override fun step(value: Float, steps: Int): Float = held(held(value) + steps * STEP)

    override fun page(value: Float, pages: Int): Float = held(held(value) + pages * PAGE)

    override fun format(value: Float): String = "${held(value).roundToInt()} %"

    override fun shownAs(value: Float): Int = held(value).roundToInt()

    override fun words(value: Float): String = "${held(value).roundToInt()} percent"

    /**
     * [value] inside the range; the default for a value that is not a number. Held against the two figures themselves:
     * read through [range] each end comes boxed, and a volume that follows a curve is converted for every frame.
     */
    internal fun held(value: Float): Float = if (value.isNaN()) default else value.coerceIn(0f, FULL)

    private const val FULL = 100f
    private const val STEP = 1f
    private const val PAGE = 10f
}
