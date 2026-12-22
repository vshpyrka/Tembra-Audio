package audio.tembra.ui.session

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.Swing
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.DeleteClip
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.MoveClip
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.Project
import audio.tembra.core.project.SetHit
import audio.tembra.core.project.SetPatternClipLength
import audio.tembra.core.project.SetPatternLength
import audio.tembra.core.project.SetSwing
import audio.tembra.core.project.SetTempo
import audio.tembra.core.project.SetTimeSignature
import audio.tembra.engine.RepeatRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The session's rule for the repeat (feature 014, T086; contracts/document-and-session.md §4.3; spec FR-054 to
 * FR-057): the rule derived from the clip on repeat and the grid, sent again whenever an edit, an undo or the
 * signature alters it, with `atSpanEnd` for another pattern on show while it plays and without it otherwise; Play's
 * seek to the clip's start from outside; Pause and Stop keeping the rule; leaving Pads clearing it, and the app's
 * lifecycle leaving it alone. Against the fake engine, on virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectSessionRepeatTest {

    private val dispatcher = StandardTestDispatcher()
    private val first = DrumProjects.pattern
    private val second = ClipId("pattern-2")
    private val track = DrumProjects.drumTrack

    /** Two pattern clips on the drum track: one bar of pattern over beats 8 to 24, then two bars of pattern over 24 to 40. */
    private val beat = DrumProjects.withDrums(
        clips = arrayOf(
            DrumProjects.patternClip(first, start = 8.0, length = 16.0),
            DrumProjects.patternClip(second, start = 24.0, length = 16.0, pattern = Pattern.empty(2)),
        ),
    )
    private var harness: DrumsTestSession? = null

    @AfterTest
    fun tearDown() {
        harness?.close()
    }

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            harness?.close()
        }
    }

    private suspend fun TestScope.opened(project: Project = beat): DrumsTestSession {
        val t = DrumsTestSession(dispatcher, project).also { harness = it }
        t.open(this, project)
        t.session.padsVisible(true) // the shell's navigation: Pads is on show, where alone a pattern repeats
        return t
    }

    /** The engine's `setRepeat` calls from call number [from] on. */
    private fun DrumsTestSession.repeats(from: Int = 0): List<String> = engine.calls.drop(from).filter { it.startsWith("setRepeat") }

    /** The transport calls that move or start the playhead, from call number [from] on. */
    private fun DrumsTestSession.transport(from: Int): List<String> =
        engine.calls.drop(from).filter { it == "play" || it == "pause" || it.startsWith("seek(") || it.startsWith("setRepeat") }

    // --- The rule ------------------------------------------------------------------------------------------------------

    @Test
    fun theRuleIsDerivedFromTheClipAndTheGrid() = test {
        val t = opened()
        assertEquals(emptyList(), t.repeats(), "no rule before Pads asks for one")
        t.session.setRepeat(first)
        assertEquals(listOf("setRepeat(8.0..24.0 period 4.0 offset 0.0)"), t.repeats())
        assertEquals(RepeatRule(clipStartBeats = 8.0, clipEndBeats = 24.0, periodBeats = 4.0, offsetBeats = 0.0), t.engine.lastRepeat)
        val from = t.mark()
        t.session.setRepeat(first)
        assertEquals(emptyList(), t.repeats(from), "the same clip again: the engine holds that rule")
    }

    @Test
    fun thePeriodIsThePatternsBarsAndTheOffsetTheBarTheClipBeginsIn() = test {
        val offset = DrumProjects.withDrums(clips = arrayOf(DrumProjects.patternClip(first, start = 4.0, length = 32.0, offsetBars = 1, pattern = Pattern.empty(4))))
        val t = opened(offset)
        t.session.setRepeat(first)
        assertEquals(listOf("setRepeat(4.0..36.0 period 16.0 offset 4.0)"), t.repeats())
    }

    @Test
    fun aClipThatDoesNotExistGivesNoRule() = test {
        val t = opened()
        t.session.setRepeat(ClipId("nowhere"))
        assertEquals(emptyList(), t.repeats())
        assertNull(t.engine.lastRepeat)
        t.session.setRepeat(null)
        assertEquals(emptyList(), t.repeats(), "nothing to clear")
    }

    // --- Kept in step with the project ---------------------------------------------------------------------------------

    @Test
    fun anEditThatAltersTheRuleSendsItAgainAndOneThatDoesNotSendsNothing() = test {
        val t = opened()
        t.session.setRepeat(first)
        var from = t.mark()
        assertNull(t.session.edit(SetPatternClipLength(first, Beats(8.0))))
        assertEquals(listOf("setRepeat(8.0..16.0 period 4.0 offset 0.0)"), t.repeats(from), "the clip's length")
        from = t.mark()
        assertNull(t.session.edit(MoveClip(first, track, Beats(0.0))))
        assertEquals(listOf("setRepeat(0.0..8.0 period 4.0 offset 0.0)"), t.repeats(from), "the clip's start")
        from = t.mark()
        assertNull(t.session.edit(SetPatternLength(first, 2)))
        assertEquals(listOf("setRepeat(0.0..8.0 period 8.0 offset 0.0)"), t.repeats(from), "the period")
        from = t.mark()
        assertNull(t.session.edit(SetHit(first, DrumSound.Snare, bar = 0, step = 4, level = HitLevel.Normal)))
        assertNull(t.session.edit(SetSwing(track, Swing(50))))
        assertNull(t.session.edit(SetTempo(Tempo(90))))
        assertNull(t.session.edit(SetPatternClipLength(second, Beats(8.0))))
        runCurrent()
        assertEquals(emptyList(), t.repeats(from), "a hit, the swing, the tempo and another clip leave the rule as it is")
    }

    @Test
    fun undoAndRedoSendTheRuleTheyRestore() = test {
        val t = opened()
        t.session.setRepeat(first)
        assertNull(t.session.edit(SetPatternClipLength(first, Beats(8.0))))
        var from = t.mark()
        t.session.undo()
        assertEquals(listOf("setRepeat(8.0..24.0 period 4.0 offset 0.0)"), t.repeats(from))
        from = t.mark()
        t.session.redo()
        assertEquals(listOf("setRepeat(8.0..16.0 period 4.0 offset 0.0)"), t.repeats(from))
        // A step that leaves the clip where it was sends nothing.
        assertNull(t.session.edit(SetHit(first, DrumSound.Snare, bar = 0, step = 4, level = HitLevel.Normal)))
        from = t.mark()
        t.session.undo()
        assertEquals(emptyList(), t.repeats(from))
    }

    @Test
    fun aSignatureChangeAltersThePeriod() = test {
        val t = opened()
        t.session.setRepeat(first)
        val from = t.mark()
        assertNull(t.session.edit(SetTimeSignature(TimeSignature.ThreeFour)))
        assertEquals(listOf("setRepeat(8.0..24.0 period 3.0 offset 0.0)"), t.repeats(from), "a bar is three beats now; the clip keeps its beats")
    }

    @Test
    fun aClipThatCeasesToExistClearsTheRule() = test {
        val t = opened()
        t.session.setRepeat(first)
        var from = t.mark()
        assertNull(t.session.edit(DeleteClip(first)))
        assertEquals(listOf("setRepeat(null)"), t.repeats(from))
        assertNull(t.engine.lastRepeat)
        // The rule is gone with the clip: an undo brings the clip back, and Pads asks again when it shows it.
        from = t.mark()
        t.session.undo()
        assertEquals(emptyList(), t.repeats(from))

        t.session.setRepeat(second)
        from = t.mark()
        assertNull(t.session.edit(DeleteTrack(track)))
        assertEquals(listOf("setRepeat(null)"), t.repeats(from), "the track went, and its clips with it")
    }

    // --- Another pattern on show ---------------------------------------------------------------------------------------

    @Test
    fun anotherPatternWhileItPlaysWaitsForTheSpansEndAndEveryOtherSendDoesNot() = test {
        val t = opened()
        t.session.setRepeat(first)
        t.session.play()
        runCurrent()
        assertEquals(PlaybackState.Playing, t.session.state.value.playback)
        var from = t.mark()
        t.session.setRepeat(second)
        assertEquals(listOf("setRepeat(24.0..40.0 period 8.0 offset 0.0, atSpanEnd)"), t.repeats(from), "the pattern on show changed while a span sounds")
        from = t.mark()
        assertNull(t.session.edit(SetPatternClipLength(second, Beats(8.0))))
        assertEquals(listOf("setRepeat(24.0..32.0 period 8.0 offset 0.0)"), t.repeats(from), "the same clip, altered: in place")
        from = t.mark()
        t.session.setRepeat(second)
        assertEquals(emptyList(), t.repeats(from))
        t.session.pause()
        runCurrent()
        from = t.mark()
        t.session.setRepeat(first)
        assertEquals(listOf("setRepeat(8.0..24.0 period 4.0 offset 0.0)"), t.repeats(from), "stopped, nothing sounds: the rule at once")
    }

    @Test
    fun theFirstRuleWhileItPlaysDoesNotWait() = test {
        val t = opened()
        t.session.play()
        runCurrent()
        val from = t.mark()
        t.session.setRepeat(first)
        assertEquals(listOf("setRepeat(8.0..24.0 period 4.0 offset 0.0)"), t.repeats(from), "no span sounded before it")
        t.session.pause()
        runCurrent()
    }

    // --- Play, Pause, Stop ---------------------------------------------------------------------------------------------

    @Test
    fun playFromOutsideTheClipSeeksToItsStartFirst() = test {
        val t = opened()
        t.session.setRepeat(first)
        var from = t.mark()
        t.session.play()
        runCurrent()
        assertEquals(listOf("seek(8.0)", "play"), t.transport(from), "the playhead stood before the clip")
        t.session.pause()
        runCurrent()

        t.session.seek(Beats(30.0))
        runCurrent()
        from = t.mark()
        t.session.play()
        runCurrent()
        assertEquals(listOf("seek(8.0)", "play"), t.transport(from), "and after it")
        t.session.pause()
        runCurrent()
    }

    @Test
    fun playInsideTheClipStartsWhereItIs() = test {
        val t = opened()
        t.session.setRepeat(first)
        t.session.seek(Beats(13.0))
        runCurrent()
        var from = t.mark()
        t.session.play()
        runCurrent()
        assertEquals(listOf("play"), t.transport(from))
        t.session.pause()
        runCurrent()
        // The clip's first beat is inside it; its end is not.
        t.session.seek(Beats(8.0))
        runCurrent()
        from = t.mark()
        t.session.play()
        runCurrent()
        assertEquals(listOf("play"), t.transport(from))
        t.session.pause()
        runCurrent()
        t.session.seek(Beats(24.0))
        runCurrent()
        from = t.mark()
        t.session.play()
        runCurrent()
        assertEquals(listOf("seek(8.0)", "play"), t.transport(from))
        t.session.pause()
        runCurrent()
    }

    @Test
    fun withoutARulePlayStartsWhereItIs() = test {
        val t = opened()
        t.session.seek(Beats(2.0))
        runCurrent()
        val from = t.mark()
        t.session.play()
        runCurrent()
        assertEquals(listOf("play"), t.transport(from))
        t.session.pause()
        runCurrent()
    }

    @Test
    fun pauseAndStopSendNoRuleAndKeepIt() = test {
        val t = opened()
        t.session.setRepeat(first)
        val rule = t.engine.lastRepeat
        t.session.play()
        runCurrent()
        val from = t.mark()
        t.session.pause()
        runCurrent()
        t.session.skipToStart()
        runCurrent()
        assertEquals(emptyList(), t.repeats(from))
        assertEquals(rule, t.engine.lastRepeat)
        // Play arms it again in the engine; the session sends nothing for that either.
        t.session.play()
        runCurrent()
        assertEquals(emptyList(), t.repeats(from))
        t.session.pause()
        runCurrent()
    }

    // --- Leaving Pads, and what is not a leave -------------------------------------------------------------------------

    @Test
    fun leavingPadsClearsTheRuleAndTheAppsLifecycleLeavesItAlone() = test {
        val t = opened()
        t.session.padsVisible(true)
        t.session.setRepeat(first)
        var from = t.mark()
        t.session.flushSave() // what the app does on ON_STOP: the screen locked, or the app went behind another
        runCurrent()
        assertEquals(emptyList(), t.repeats(from))
        assertEquals(RepeatRule(8.0, 24.0, 4.0, 0.0), t.engine.lastRepeat)
        t.session.padsVisible(true)
        assertEquals(emptyList(), t.repeats(from), "coming back to Pads sends nothing by itself")

        from = t.mark()
        t.session.padsVisible(false)
        assertEquals(listOf("setRepeat(null)"), t.repeats(from))
        assertNull(t.engine.lastRepeat)
        from = t.mark()
        t.session.padsVisible(false)
        assertEquals(emptyList(), t.repeats(from), "nothing left to clear")
        // A clip named after the shell said that Pads left (its screen still fades out) is not repeated.
        t.session.setRepeat(first)
        assertEquals(emptyList(), t.repeats(from), "Timeline has no rule")
        assertNull(t.engine.lastRepeat)
        t.session.setRepeat(null)
        // And an edit of the clip that was on repeat sends nothing any more.
        assertNull(t.session.edit(SetPatternClipLength(first, Beats(8.0))))
        assertEquals(emptyList(), t.repeats(from))
    }

    @Test
    fun aNewTransportIsGivenTheRuleAgain() = test {
        val t = opened()
        t.session.setRepeat(first)
        // Another screen takes the audio device and gives it back: a closed transport holds no rule.
        t.session.transportHostVisible(false)
        runCurrent()
        val from = t.mark()
        t.session.transportHostVisible(true)
        runCurrent()
        assertTrue("openTransport" in t.engine.calls.drop(from))
        assertEquals(listOf("setRepeat(8.0..24.0 period 4.0 offset 0.0)"), t.repeats(from))
    }

    // --- A take ----------------------------------------------------------------------------------------------------------

    @Test
    fun noRuleIsSetWhileACountInOrATakeRuns() = test {
        val t = opened()
        t.startTake(this)
        val from = t.mark()
        t.session.setRepeat(first)
        assertEquals(emptyList(), t.repeats(from))
        assertNull(t.engine.lastRepeat)
    }

    @Test
    fun aRuleIsClearedBeforeACountInStarts() = test {
        val t = opened()
        t.session.setRepeat(first)
        val from = t.mark()
        t.startTake(this)
        val calls = t.engine.calls.drop(from)
        val cleared = calls.indexOf("setRepeat(null)")
        val started = calls.indexOfFirst { it.startsWith("recordStart") }
        assertTrue(cleared >= 0, "the rule is cleared: $calls")
        assertTrue(started > cleared, "before the count-in is asked for: $calls")
    }
}
