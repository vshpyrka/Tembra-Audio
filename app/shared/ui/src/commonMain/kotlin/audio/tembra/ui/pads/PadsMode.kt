package audio.tembra.ui.pads

/**
 * What a tap on a step does (feature 014, spec FR-039): in [Steps] it adds a hit at Normal or removes the hit; in
 * [Level] it gives a hit its next level and leaves an empty step as it is. `Steps` whenever the sequencer opens; never
 * saved.
 */
enum class PadsMode { Steps, Level }
