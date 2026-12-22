package audio.tembra.ui.pads

import kotlinx.collections.immutable.ImmutableList

/**
 * What the controls of the controls row show (feature 014, contracts/pads-ui.md §4): the part of the sequencer's state
 * their slots are made from, so the slots are made again when one of these changes and only then. [editable] is false
 * while a take runs: the kit, the swing, the pattern's length, Beats, the placement and Clear pattern then show what
 * they show and take nothing; the mode, Loop and Follow, which are the view's, still switch. [beats] are the project
 * signature's.
 */
internal data class PatternControlsUi(
    val kit: KitUi,
    val mode: PadsMode,
    val loop: Boolean,
    val swing: Int,
    val editable: Boolean,
    val bars: Int,
    val beats: ImmutableList<BeatUi>,
    val placement: PlacementUi,
    val follow: Boolean,
) {
    companion object {
        fun of(state: PadsUiState.Sequencer): PatternControlsUi =
            PatternControlsUi(state.kit, state.mode, state.loop, state.swing, state.editable, state.bars, state.beats, state.placement, state.follow)
    }
}
