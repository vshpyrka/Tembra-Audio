package audio.tembra.ui.pads

/** Where the focus form sets its eight sound pads (feature 014, data-model §5). */
internal enum class PadsPlace {
    /** In lines across the form's width, above everything else: four to a line, or all eight in one. */
    Above,

    /** In a column of two by four at the form's start, beside the overview and the steps: a form wider than tall. */
    Beside,
}
