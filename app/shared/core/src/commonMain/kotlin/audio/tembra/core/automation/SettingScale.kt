package audio.tembra.core.automation

/**
 * The scale of a setting that can follow a curve (feature 015, spec FR-002; data-model.md §1.5): everything a lane, a
 * point's keys and a readout need to know about the unit a curve's values are in. A lane's height is the control's
 * travel, so a curve is drawn, dragged and heard through [travelOf] and [valueAt]; nothing here throws.
 */
interface SettingScale {
    /** The values a point may hold. */
    val range: ClosedFloatingPointRange<Float>

    /** Where the control rests when it is reset: the line a lane draws through. */
    val default: Float

    /** How the travel maps to the value; what the engine is told. */
    val law: TravelLaw

    /** True when a value released within 2 % of the travel of [default] rests on it (spec FR-022). */
    val settlesOnDefault: Boolean

    /** True for a setting that swings to both sides of [default]: a lane tints it up to the default's line (spec FR-014). */
    val centred: Boolean

    /** The control's travel 0…1 at [value]; a value outside the range reads as the nearer end. */
    fun travelOf(value: Float): Float

    /** The value at [travel], which is held inside 0…1. */
    fun valueAt(travel: Float): Float

    /** [value] moved by [steps] steps of an arrow key, held inside the range. */
    fun step(value: Float, steps: Int): Float

    /** [value] moved by [pages] pages (Page Up, Page Down), held inside the range. */
    fun page(value: Float, pages: Int): Float

    /** The readout of [value], as the setting's own control writes it. */
    fun format(value: Float): String

    /**
     * A number that is the same for two values exactly when [format] writes them alike: the value counted in the
     * readout's last figure. A readout that is drawn at every frame compares it before it writes its words again, so
     * a value that glides writes them only when a figure changes (spec FR-040).
     */
    fun shownAs(value: Float): Int

    /** [value] as a screen reader says it. */
    fun words(value: Float): String
}
