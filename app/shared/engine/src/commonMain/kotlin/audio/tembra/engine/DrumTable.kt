package audio.tembra.engine

/**
 * The derived real-time view of a project's drums (`tembra_drum_table`, ABI revision 12): the grid the signature gives
 * a bar, every drum track and every pattern clip, bounded as the engine's fixed-size struct is. Built by the session's
 * mapper, never the authority (Constitution V). [version] rises by one with every table sent, and the engine says
 * back which one the callback plays (`DrumsSnapshot.tableVersion`).
 *
 * [stepsPerBar] is the count of sixteenths the signature shows (8 to 20) and [beatsPerStep] a sixteenth in beats of
 * the signature's unit (0.25 or 0.5): the callback converts a step to frames through the tempo map (Constitution III).
 */
data class DrumTable(
    val version: Int,
    val stepsPerBar: Int,
    val beatsPerStep: Double,
    val tracks: List<DrumTrackRender>,
    val clips: List<PatternClipRender>,
) {
    init {
        require(tracks.size <= DrumsAudio.MAX_TRACKS) { "at most ${DrumsAudio.MAX_TRACKS} drum tracks, was ${tracks.size}" }
        require(clips.size <= DrumsAudio.MAX_CLIPS) { "at most ${DrumsAudio.MAX_CLIPS} pattern clips, was ${clips.size}" }
        require(stepsPerBar in 1..DrumsAudio.MAX_STEPS) { "a bar holds 1..${DrumsAudio.MAX_STEPS} steps, was $stepsPerBar" }
        require(beatsPerStep > 0.0) { "a step must last, was $beatsPerStep beats" }
    }
}
