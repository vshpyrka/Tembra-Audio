package audio.tembra.core.curve

/**
 * A position read from the curve toolkit as one value, for tests and tools (contracts/curve-toolkit.md §A). Code that
 * runs every frame passes `Float` pairs and writes `into` a caller's array instead, since a point per call would
 * allocate.
 */
data class CurvePoint(val x: Float, val y: Float)
