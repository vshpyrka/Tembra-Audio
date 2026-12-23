package audio.tembra.core.timeline

/**
 * What a row of Timeline's list is (feature 015, data-model.md §5): a track's row as it has always been, a track's row
 * with its automation lane open, and the Master row, which exists only while the master's lane is open and is laid out
 * as a track's row with an open lane.
 */
enum class RowKind { Track, TrackWithLane, MasterLane }
