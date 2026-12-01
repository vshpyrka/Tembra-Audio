package audio.tembra.ui.designsystem

/**
 * Where a [Knob]'s value rests on its 0…1 travel (feature 013, research R20; contracts/effects-ui.md "Knob"): the lit
 * part of the arc runs from there to the pointer. [Start] is the travel's beginning, for a setting that grows from
 * nothing (a level, a time, a share); [Centre] its middle, for one that turns to either side (the pan knob).
 */
internal enum class KnobOrigin(
    /** The origin's place on the travel. */
    val travel: Float,
) {
    Start(0f),
    Centre(0.5f),
    ;

    /**
     * The way from the origin to the farther end, as a share of the travel: what a drag of [KnobDefaults.DragDistance]
     * turns. A [Start] knob turns its whole travel in that distance (spec FR-018), a [Centre] knob either half of it,
     * which is the pan knob's 2 dp per percent.
     */
    val reach: Float get() = maxOf(travel, 1f - travel)
}
