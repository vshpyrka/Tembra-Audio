package audio.tembra.core.project

import audio.tembra.core.drums.KitRef

/**
 * A drum track's kit (feature 014, spec FR-045); a name this version does not know is kept as it is written.
 */
data class SetKit(val track: TrackId, val kit: KitRef) : DrumEdit
