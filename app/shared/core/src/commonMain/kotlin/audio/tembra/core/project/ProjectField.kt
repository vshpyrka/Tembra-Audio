package audio.tembra.core.project

/**
 * The project's own fields in the order [ProjectChange.between] looks at them (feature 013, spec FR-015): tempo,
 * signature and master volume first, then the rest in the document's order.
 */
enum class ProjectField { Tempo, TimeSignature, MasterVolume, Name, Description, Key, CountIn, Metronome }
