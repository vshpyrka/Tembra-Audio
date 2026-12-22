package audio.tembra.core.project

/**
 * "Add pattern" (feature 014, spec FR-024): a clip on the drum track [track], placed from [atBeats] by `PatternPlacement`,
 * holding an empty one-bar pattern and named "Pattern N"; [clipId] is its identity.
 */
data class AddPatternClip(val track: TrackId, val atBeats: Beats, val clipId: ClipId = IdGenerator.clipId()) : DrumEdit
