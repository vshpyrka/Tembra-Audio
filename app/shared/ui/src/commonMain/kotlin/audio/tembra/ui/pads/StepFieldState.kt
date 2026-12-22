package audio.tembra.ui.pads

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.StepGrid
import audio.tembra.engine.perf.PerfSection

/**
 * What a step field keeps between frames (feature 014, contracts/pads-ui.md §6.2; spec FR-037): where its steps lie,
 * the pointers that are down on it, and the **overlay**, the result of a tap or a paint that the session has not
 * answered yet. The pointer handler writes the overlay and the draw lambda reads it in the same frame, so a step
 * shows its new state at the touch; the state that follows from the session takes its place ([accept]).
 *
 * Nothing here is read by composition. The overlay is announced through one snapshot state that only the draw lambda
 * reads, so a touch redraws the field and recomposes nothing.
 */
internal class StepFieldState {
    /** Written by the layout pass; the draw lambda and the pointer handler run after it. */
    var geometry: StepFieldGeometry? = null

    /** The pointers that are down on the field, each with its own stroke. */
    val strokes: ArrayList<StepStroke> = ArrayList(INITIAL_STROKES)

    /** The strokes that are painting: the group of one undo step is open while it is above 0. */
    var painters: Int = 0

    private var overlay: ByteArray by mutableStateOf(ByteArray(DrumSound.entries.size * StepGrid.MAX_STEPS) { NONE }, neverEqualPolicy())
    private var pending = 0
    private var armed: PerfSection? = null

    /** The overlay as the draw lambda reads it, once a draw: the read is what redraws the field when a touch changes it. */
    val cells: ByteArray get() = overlay

    /** The level's code a pointer finds at [step] of [sound]: the overlay's, or what [steps] holds. */
    fun code(steps: BarSteps, sound: DrumSound, step: Int): Int = code(overlay, steps, sound, step)

    /** Shows [code] at [step] of [sound] from the next draw on, whose work is recorded as [section]'s second slice. */
    fun show(sound: DrumSound, step: Int, code: Int, section: PerfSection) {
        val cells = overlay
        val index = index(sound, step)
        if (cells[index] == NONE) pending++
        cells[index] = code.toByte()
        armed = section
        overlay = cells
    }

    /** The session's state has arrived: what the overlay said and [steps] now says too needs the overlay no longer. */
    fun accept(steps: BarSteps) {
        if (pending == 0) return
        val cells = overlay
        for (sound in DrumSound.entries) {
            for (step in 0 until StepGrid.MAX_STEPS) {
                val index = index(sound, step)
                if (cells[index] != NONE && cells[index].toInt() == steps.code(sound, step)) {
                    cells[index] = NONE
                    pending--
                }
            }
        }
    }

    /** What the session never answered is shown no longer: an edit it refused must not stay on screen. */
    fun forget() {
        if (pending == 0) return
        val cells = overlay
        cells.fill(NONE)
        pending = 0
        overlay = cells
    }

    /** The section the handler armed for the next draw, taken once. */
    fun takeArmed(): PerfSection? {
        val section = armed
        armed = null
        return section
    }

    fun stroke(pointer: Long): StepStroke? = strokes.firstOrNull { it.pointer == pointer }

    companion object {
        private const val NONE: Byte = -1
        private const val INITIAL_STROKES = 4

        private fun index(sound: DrumSound, step: Int): Int = sound.ordinal * StepGrid.MAX_STEPS + step

        /** The code the draw lambda shows at [step] of [sound]: the overlay's in [cells], or what [steps] holds. */
        fun code(cells: ByteArray, steps: BarSteps, sound: DrumSound, step: Int): Int {
            val own = cells[index(sound, step)]
            return if (own == NONE) steps.code(sound, step) else own.toInt()
        }
    }
}
