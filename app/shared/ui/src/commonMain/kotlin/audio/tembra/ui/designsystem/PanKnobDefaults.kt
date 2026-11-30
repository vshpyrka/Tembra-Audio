package audio.tembra.ui.designsystem

import androidx.compose.ui.unit.Dp
import audio.tembra.core.project.Pan

/**
 * The pan knob's fixed sizes (feature 012, research R2, R3): a 40 dp dial, 2 dp of drag per percent. Since feature 013
 * they are the [Knob]'s own ([KnobDefaults]), named here for the mixer.
 */
internal object PanKnobDefaults {
    val Size: Dp = KnobDefaults.Size
    val ArcStroke: Dp = KnobDefaults.ArcStroke
    val PointerStroke: Dp = KnobDefaults.PointerStroke

    /**
     * A vertical drag turns the knob one percent per this distance (research R3): 2 dp, the knob's drag from the centre
     * to hard left or hard right ([KnobOrigin.Centre]) over the hundred percent of one side.
     */
    val DpPerPercent: Dp = KnobDefaults.DragDistance / Pan.MAX
}
