package audio.tembra.core.effects.plot

import audio.tembra.core.curve.HandleLimit
import audio.tembra.core.effects.EffectSetting

/**
 * A point of a plot that is dragged to change the effect (feature 013, spec FR-022, FR-027, FR-029, FR-032, FR-035;
 * contracts/effect-dsp.md "Handles"). A plot's handles are listed by its `handles`, in the contract's order, and
 * stand in that order at the start of [PlotFrame.points]; its `drag`, `step`, `page` and `readout` take one of them.
 *
 * [id] names the handle within its plot, in lower camel case, and ends its test tag `effects.handle.<i>.<id>`.
 * [horizontal] is the setting the handle changes when it moves sideways and [vertical] the one it changes when it
 * moves up and down; one that is null is a direction the handle does not move in. A delay's time handle names the
 * free time as its [horizontal] setting also while the delay is in time with the project and moves from note value
 * to note value, so the readout of that handle is the plot's `readout`, not the setting's.
 *
 * [limit] states where a pointer's position is held before the handle's settings are read from it, in the plot's
 * unit square: the plot's `drag` gives the same result for a position and for what [limit] makes of it. For a handle
 * that moves in one direction the other coordinate is not read at all, so the limit leaves it alone where the
 * handle's own place along it depends on the settings (the frame's point has it).
 */
class PlotHandle(
    val id: String,
    val horizontal: EffectSetting?,
    val vertical: EffectSetting?,
    val limit: HandleLimit,
) {
    /**
     * [value] of the [horizontal] setting moved by [count] steps of an arrow key or a wheel notch, or by as many
     * pages when [page] (spec FR-019); unchanged for no step and for a handle that does not move sideways.
     */
    internal fun sideways(value: Float, count: Int, page: Boolean): Float = moved(horizontal, value, count, page)

    /** As [sideways], for the [vertical] setting. */
    internal fun upward(value: Float, count: Int, page: Boolean): Float = moved(vertical, value, count, page)

    override fun toString(): String = id

    private fun moved(setting: EffectSetting?, value: Float, count: Int, page: Boolean): Float = when {
        setting == null || count == 0 -> value
        page -> setting.page(value, count)
        else -> setting.step(value, count)
    }
}
