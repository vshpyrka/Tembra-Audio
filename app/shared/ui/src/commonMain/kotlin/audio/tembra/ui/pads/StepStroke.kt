package audio.tembra.ui.pads

/**
 * One pointer on the step field from its press to its lift (feature 014, contracts/pads-ui.md §6.2): the step it went
 * down on, in which [row], and whether that step was empty, which decides what a paint does ([adding]: it adds hits to
 * empty steps; otherwise it removes hits). Each pointer has its own, so two fingers tap and paint side by side.
 * [touch] is false for a mouse, which paints without a slop and gives no haptic tick (spec FR-042).
 */
internal class StepStroke(
    val pointer: Long,
    val row: Int,
    val firstStep: Int,
    val adding: Boolean,
    val startX: Float,
    val startY: Float,
    val touch: Boolean,
) {
    /** True once the pointer has moved along the row: every step it reaches is painted, and the press is no tap. */
    var painting: Boolean = false

    /**
     * True once this press can change nothing any more: the pointer moved across the rows first, which scroll; it left
     * the slop in the Level mode, where nothing is painted; or it was held on a hit and opened the level menu.
     */
    var abandoned: Boolean = false

    /** The last step the paint reached. */
    var lastStep: Int = firstStep

    /** True once this paint has asked for its one sound (spec FR-041). */
    var auditioned: Boolean = false
}
