package audio.tembra.engine

/**
 * Which setting of its target a curve belongs to (feature 015, contracts/engine-c-abi-v13.md): the entries stand in
 * the order of `TEMBRA_AUTOMATION_VOLUME`, `_PAN` and `_EFFECT`, so an entry's ordinal is the engine's number. The
 * master's volume is [Volume] on target 64; the master has no [Pan].
 */
enum class EngineCurveKind { Volume, Pan, Effect }
