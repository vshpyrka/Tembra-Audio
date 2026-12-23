package audio.tembra.core.timeline

/**
 * The form a row with an open automation lane takes (feature 015, data-model.md §5; research R21), chosen from the
 * window and never stored: [Column] where the track headers are pinned in a column (at least 840 dp wide and 480 dp
 * tall), with the lane's controls in that column under the track's header; [Strip] in a narrower window at least
 * 480 dp tall, with the controls in a strip between the track's header and the lane; [Short] in a window shorter than
 * that, where the same strip takes the place of the track's header.
 */
enum class LaneLayout { Column, Strip, Short }
