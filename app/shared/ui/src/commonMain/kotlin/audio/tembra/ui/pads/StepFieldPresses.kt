package audio.tembra.ui.pads

/**
 * How many pointers are down on the step fields now (feature 014, spec FR-034): Follow turns no bar while one is. Each
 * field adds the pointers it holds and takes them away when they lift or when its pointer handling ends, so a field
 * that leaves while another comes (a change of bar or of form) takes only its own. Written by the fields' pointer
 * handling and read once a frame by [FollowBar], both on the main thread; it is no snapshot state, because nothing is
 * composed or drawn from it.
 */
internal class StepFieldPresses {
    var down: Int = 0
        private set

    /** A field held [before] pointers and holds [now]. */
    fun changed(before: Int, now: Int) {
        down = (down + now - before).coerceAtLeast(0)
    }
}
