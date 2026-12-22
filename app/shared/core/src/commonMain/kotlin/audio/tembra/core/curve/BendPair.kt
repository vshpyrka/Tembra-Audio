package audio.tembra.core.curve

/**
 * The two parts of a stretch that was cut (feature 015; contracts/curve-toolkit-additions.md §1): scratch that
 * [Bend.split] fills, so a path that cuts a stretch every frame keeps one of these and allocates nothing. Not safe for
 * use from two threads at once.
 */
class BendPair {
    var leftX: Float = HALF
    var leftY: Float = HALF
    var rightX: Float = HALF
    var rightY: Float = HALF

    /** The bend of the part before the cut. */
    val left: Bend get() = Bend(leftX, leftY)

    /** The bend of the part after the cut. */
    val right: Bend get() = Bend(rightX, rightY)

    private companion object {
        const val HALF = 0.5f
    }
}
