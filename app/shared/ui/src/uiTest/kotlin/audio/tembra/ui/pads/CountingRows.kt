package audio.tembra.ui.pads

import kotlinx.collections.immutable.ImmutableList

/**
 * The rows of a step field that count how often they are walked from first to last: the field walks them when it
 * composes its steps, and reads them by index when it measures and draws. So [walks] tells how often the field
 * composed, which a test needs to say that a playing frame draws and does not recompose.
 */
internal class CountingRows(private val rows: ImmutableList<SoundUi>) : ImmutableList<SoundUi> by rows {
    var walks: Int = 0
        private set

    override fun iterator(): Iterator<SoundUi> {
        walks++
        return rows.iterator()
    }
}
