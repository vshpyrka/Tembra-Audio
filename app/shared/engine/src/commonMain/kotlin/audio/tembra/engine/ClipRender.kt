package audio.tembra.engine

/**
 * One clip as the engine schedules it (`tembra_clip_state`): [startBeats] is converted to frames by the engine's tempo
 * map at render time; [offsetFrames] and [lengthFrames] are at the source's own rate (data-model.md §3). [tempoBpm] is
 * 40..240 when the clip follows the project tempo and was made at that one (the engine plays it at `project bpm /
 * tempoBpm` times its own speed, pitch kept), 0 when it plays at its own speed (contracts/clip-tempo.md).
 */
data class ClipRender(
    val trackIndex: Int,
    val source: ClipSourceHandle,
    val startBeats: Double,
    val offsetFrames: Long,
    val lengthFrames: Long,
    val sourceRate: Int,
    val tempoBpm: Int = 0,
)
