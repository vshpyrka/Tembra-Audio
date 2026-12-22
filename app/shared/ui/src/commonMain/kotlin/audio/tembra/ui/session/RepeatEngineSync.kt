package audio.tembra.ui.session

import audio.tembra.core.drums.PatternClip
import audio.tembra.core.drums.RepeatSpan
import audio.tembra.core.drums.StepGrid
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.Project
import audio.tembra.core.project.findPatternClip
import audio.tembra.core.project.stepGrid
import audio.tembra.engine.RepeatRule
import audio.tembra.engine.TimelineAudio

/**
 * Keeps the engine's repeat in step with the open project (feature 014; contracts/document-and-session.md §4.3; spec
 * FR-054 to FR-057). Pads says which pattern clip repeats ([hold]); this derives the engine's rule from that clip and
 * the signature's grid, and sends it whenever it is another rule than the one the transport holds: after an edit, an
 * undo, a redo or a signature change that altered the clip's start, its length, its offset or the pattern's length
 * ([sync]), and to a transport that opened a moment ago ([bind]). A clip that ceases to exist takes the rule with it,
 * and is forgotten: Pads asks again for what it shows then.
 *
 * The engine decides when a rule takes over; nothing here waits for it or reads the clock. The one thing said with a
 * rule is `atSpanEnd`, for another pattern on show while the project plays: the repetition that sounds ends first
 * (FR-055). Every other send goes without it.
 *
 * Nothing is sent between [unbind] and [bind]: a closed transport holds no rule. Main thread only; every member is a
 * bounded call on the caller's thread, the session's. `kotlin-concurrency-and-flow`: this class owns no scope and
 * launches nothing.
 */
internal class RepeatEngineSync(private val audio: TimelineAudio) {
    private var bound = false

    /** The clip Pads holds on repeat. */
    private var clip: ClipId? = null

    /** The rule the bound transport holds; null when it holds none. */
    private var sent: RepeatRule? = null

    /** The clip on repeat in [project], or null when none is held or [project] no longer has it. */
    fun clip(project: Project?): PatternClip? = clip?.let { project?.findPatternClip(it) }

    /**
     * [clipId] of [project] repeats from now on, or nothing does (null, a clip [project] does not hold, and any clip
     * while a count-in or a take runs, [capturing]). [playing] says whether a repetition may be sounding: another clip
     * than the one held then takes over when that repetition ends.
     */
    fun hold(clipId: ClipId?, project: Project?, playing: Boolean, capturing: Boolean) {
        val next = clipId?.takeIf { !capturing && project?.findPatternClip(it) != null }
        val another = next != null && clip != null && next != clip
        clip = next
        sync(project, atSpanEnd = another && playing)
    }

    /** [project] changed, or may have: the transport gets the rule of the clip on repeat when it is not the one it holds. */
    fun sync(project: Project?, atSpanEnd: Boolean = false) {
        val held = clip(project)
        if (held == null) clip = null
        val rule = if (held == null || project == null) null else rule(held, project.stepGrid)
        if (!bound || rule == sent) return
        sent = rule
        audio.setRepeat(rule, atSpanEnd && rule != null)
    }

    /** A transport opened for [project]: it holds no rule yet. */
    fun bind(project: Project?) {
        bound = true
        sent = null
        sync(project)
    }

    /** The transport is closing, and its rule with it; the clip stays held for the transport that opens next. */
    fun unbind() {
        bound = false
        sent = null
    }

    /** The project is closing: nothing repeats in the next one until Pads says so. */
    fun forget() {
        clip = null
    }

    private companion object {
        /**
         * The engine's rule for [clip] on the bar lines of [grid], or null for a clip that has no length or no bar:
         * what the engine would refuse is [RepeatRule]'s to say.
         */
        fun rule(clip: PatternClip, grid: StepGrid): RepeatRule? = RepeatRule.orNull(
            clipStartBeats = clip.startBeats.value,
            clipEndBeats = clip.endBeats.value,
            periodBeats = RepeatSpan.periodBeats(clip, grid),
            offsetBeats = RepeatSpan.offsetBeats(clip, grid),
        )
    }
}
