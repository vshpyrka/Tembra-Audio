package audio.tembra.ui.effects

/**
 * What is written on a plot besides its values (feature 013, spec FR-035), kept as data so tests assert the exact text.
 * The values' readouts and the grid's labels are the plot mathematics' own.
 */
internal object PlotCopy {
    /** The two sides of a delay's ping-pong, above and below the middle line (spec FR-035). */
    const val left = "L"
    const val right = "R"
}
