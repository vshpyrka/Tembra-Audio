package audio.tembra.ui.pads

import androidx.compose.runtime.Immutable
import audio.tembra.core.project.TrackId
import kotlinx.collections.immutable.ImmutableList

/** A drum track's pattern clips in the picker, in time order (feature 014, spec FR-030); the tracks in their own order. */
@Immutable
data class PatternGroupUi(val track: TrackId, val trackName: String, val patterns: ImmutableList<PatternEntryUi>)
