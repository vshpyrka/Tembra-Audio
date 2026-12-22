package audio.tembra.ui.pads

/**
 * The pulse of a sounding hit and of a sound's pad (feature 014, spec FR-043; contracts/pads-ui.md §6.1): full as the
 * sound begins and gone 120 ms later. A function of time alone, so it is drawn from the transport's telemetry and
 * never held as state.
 */
internal object PadsPulse {
    const val SECONDS = 0.12

    /** 1 as the sound begins, falling evenly to 0 at [SECONDS]; 0 before it and after. */
    fun at(secondsSince: Double): Float = if (secondsSince < 0.0 || secondsSince >= SECONDS) 0f else (1.0 - secondsSince / SECONDS).toFloat()
}
