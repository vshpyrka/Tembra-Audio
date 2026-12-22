package audio.tembra.core.project

/**
 * "+ Track", "Drum track", and Pads' "Add drum track" (feature 014, spec FR-008): appends a drum track named "Drums" or "Drums N" at
 * the defaults, with one pattern clip placed from [atBeats] by `PatternPlacement` and holding an empty one-bar pattern.
 * [trackId] and [clipId] are the new identities.
 */
data class AddDrumTrack(val atBeats: Beats, val trackId: TrackId = IdGenerator.trackId(), val clipId: ClipId = IdGenerator.clipId()) : DrumEdit
