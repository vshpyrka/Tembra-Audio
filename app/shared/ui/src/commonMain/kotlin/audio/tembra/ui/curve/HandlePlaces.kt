package audio.tembra.ui.curve

/**
 * Where the handles of a plot stand that a readout keeps clear of (feature 013, spec FR-026, FR-046, SC-010): how many
 * there are and the place of each in the plot's unit square, `x` from the left and `y` from the bottom. A readout by a
 * handle is given the plot's other handles; a readout by a pointer all of them.
 *
 * The places are read while a readout is placed, each frame of a drag or a glide, so an implementation answers from
 * what the plot already holds and allocates nothing.
 */
internal interface HandlePlaces {
    val count: Int

    fun x(index: Int): Float

    fun y(index: Int): Float

    companion object {
        /** A plot without other handles: a readout has only its own place to mind. */
        val None: HandlePlaces = object : HandlePlaces {
            override val count: Int = 0

            override fun x(index: Int): Float = Float.NaN

            override fun y(index: Int): Float = Float.NaN
        }
    }
}
