package audio.tembra.core.project

/**
 * The thirteen edits of the drum sequencer (feature 014; data-model §1.9): those that add a drum track or a pattern
 * clip, change a pattern or a pattern clip's length, or change a drum track's kit, swing or a sound's setting. Named
 * as a group because one rule holds for all of them and for no other edit: none is made while a count-in or a take
 * runs (spec FR-013). The edits of clips of either kind ([SplitClip], [MoveClip], [DeleteClip]) are not among them.
 */
sealed interface DrumEdit : ProjectEdit
