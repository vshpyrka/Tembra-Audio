package audio.tembra.ui.automation

/**
 * What a lane's draw reads of a stretch that is being written into its curve (feature 015, data-model.md §4.2; spec
 * FR-035): the samples taken so far, each a place in beats and a travel from 0 to 1, in the order they were taken. The
 * lane asks once a frame in its draw block and draws what it is given, so a growing curve recomposes nothing; an
 * implementation answers from memory it keeps and allocates nothing. Main thread only.
 */
interface WritingSource {
    /** How many samples the stretch holds at the frame that began at [frameNanos]; 0 while nothing is written. */
    fun count(frameNanos: Long): Int

    /** The place of the sample at [index], in beats; valid below the last [count]. */
    fun beatsAt(index: Int): Double

    /** The travel of the sample at [index], from 0 at the scale's lowest value to 1 at its highest. */
    fun travelAt(index: Int): Float
}
