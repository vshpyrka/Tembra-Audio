package audio.tembra.engine

/**
 * Mutable mirror of `tembra_automation_state`, one per reader, filled by [AutomationAudio.readAutomation] without
 * allocation from the engine's seqlock: what the callback last said of the automation table. Zeros while the
 * transport is closed.
 */
class AutomationSnapshot {
    /** Tables published since the transport opened. */
    var published: Int = 0

    /** The newest one the callback has taken. */
    var applied: Int = 0

    /** The curves in the applied table. */
    var curves: Int = 0

    fun copyFrom(other: AutomationSnapshot) {
        published = other.published
        applied = other.applied
        curves = other.curves
    }
}
