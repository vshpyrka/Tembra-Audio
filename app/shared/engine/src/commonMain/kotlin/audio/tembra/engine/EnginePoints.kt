package audio.tembra.engine

/**
 * The points of one curve as the engine reads them (feature 015, data-model.md §2; `tembra_automation_point`), in
 * order of place: [count] entries of each array. A point's value is in the unit of the setter the curve replaces (a
 * linear gain for a track's volume, −1…1 for a pan, 0…1 for the master, an effect parameter's own unit), its travel
 * is the control's 0…1 at that value, and its bend is that of the stretch that follows; `(0.5, 0.5)` is straight.
 *
 * Built by the session's mapper and never changed afterwards. Two instances are equal only when they are the same
 * one: the mapper hands out the same instance for a curve the document did not change, which is how the session
 * knows not to send it again.
 */
class EnginePoints(
    val count: Int,
    val beats: DoubleArray,
    val values: FloatArray,
    val travels: FloatArray,
    val bendX: FloatArray,
    val bendY: FloatArray,
) {
    init {
        require(count >= 0) { "count $count" }
        require(beats.size >= count && values.size >= count && travels.size >= count && bendX.size >= count && bendY.size >= count) { "an array holds fewer than $count points" }
    }

    companion object {
        /** No points: what [AutomationAudio.setAutomation] removes a curve with. */
        val None: EnginePoints = EnginePoints(0, DoubleArray(0), FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0))
    }
}
