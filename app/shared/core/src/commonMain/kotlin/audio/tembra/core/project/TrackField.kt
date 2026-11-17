package audio.tembra.core.project

/** A track's own fields in the document's order, as [ProjectChange.TrackChanged] names the one a step changed (feature 013, spec FR-015). */
enum class TrackField { Name, Label, Color, Gain, Muted, Soloed, Pan }
