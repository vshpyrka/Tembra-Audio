package audio.tembra.engine

/**
 * Mutable mirror of `tembra_drum_state`, one per reader, filled by [DrumsAudio.readDrums] without allocation from the
 * engine's seqlock: what the callback last said of the drums.
 */
class DrumsSnapshot {
    /** The [DrumTable.version] the callback plays; 0 before any table and while the transport is closed. */
    var tableVersion: Int = 0

    /** Taps of [DrumsAudio.triggerDrum] the callback has started since the transport opened. */
    var triggersServed: Int = 0

    /** True while a repeat rule is armed: the playhead wraps inside a pattern clip. */
    var repeatArmed: Boolean = false

    /** Wraps of the armed rule since it was armed. */
    var passes: Int = 0

    /** The span the armed rule repeats, in beats; zeros without one. */
    var spanStartBeats: Double = 0.0
    var spanEndBeats: Double = 0.0

    fun copyFrom(other: DrumsSnapshot) {
        tableVersion = other.tableVersion
        triggersServed = other.triggersServed
        repeatArmed = other.repeatArmed
        passes = other.passes
        spanStartBeats = other.spanStartBeats
        spanEndBeats = other.spanEndBeats
    }
}
