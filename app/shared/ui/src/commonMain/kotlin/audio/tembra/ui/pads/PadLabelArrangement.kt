package audio.tembra.ui.pads

/**
 * How a sound pad arranges its glyph and its name (feature 014; spec FR-036: nothing clips at any supported window
 * size). Decided in the pad's layout from the room it is given, so the same pad serves a tall pad of the focus form
 * and a low row of the grid.
 */
internal enum class PadLabelArrangement {
    /** The glyph over the name, both centred. */
    Stacked,

    /** The glyph, smaller, before the name on one line. */
    Inline,

    /** The name alone: the glyph beside it would cut the name short. */
    NameAlone,
    ;

    companion object {
        /**
         * The arrangement for a label of [width] by [height] pixels ([height] null where the pad gives none):
         * [stackedHeight] is what the glyph over the name needs with its breath above and under, [inlineWidth] what
         * the small glyph, its gap and the whole name need on one line.
         */
        fun of(width: Int, height: Int?, stackedHeight: Int, inlineWidth: Int): PadLabelArrangement = when {
            height == null || stackedHeight <= height -> Stacked
            inlineWidth <= width -> Inline
            else -> NameAlone
        }
    }
}
