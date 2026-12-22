package audio.tembra.engine.perf

/**
 * The families of the section catalogue (spec FR-012); startup has none, the platforms' launch metrics measure it.
 * TRANSPORT (feature 009) is the project transport's own play and seek paths; SHELL (feature 011) is the navigation
 * shell's window relayout and shortcut navigation; PADS (feature 014) is the drum sequencer's destination;
 * AUTOMATION (feature 015) is the automation lanes, their points and the passes that record moves.
 */
enum class PerfFamily { TUNER, METRONOME, TIMELINE, TRANSPORT, ENGINE, SHELL, PADS, AUTOMATION }
