package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.AutomationWrite
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.scale
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.AddTrack
import audio.tembra.core.project.AdjustEffect
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClearAutomation
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.core.project.MoveDirection
import audio.tembra.core.project.MoveEffect
import audio.tembra.core.project.MoveTrack
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Percent
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.RecordAutomation
import audio.tembra.core.project.RemoveAutomationPoints
import audio.tembra.core.project.RemoveEffect
import audio.tembra.core.project.SetAutomationBend
import audio.tembra.core.project.SetAutomationOn
import audio.tembra.core.project.SetEffectOn
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetMasterVolume
import audio.tembra.core.project.SetMuted
import audio.tembra.core.project.SetPan
import audio.tembra.core.project.SetRackOn
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.rack
import audio.tembra.engine.EngineCurveKind
import audio.tembra.ui.session.AutomationProjects.with
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The engine in step with the project's automation (feature 015, T023): the table of
 * contracts/document-and-session.md §5 call by call on the fake engine, for the seven edits, the five edits by hand
 * that switch a curve off, the edits of tracks and effects, a change that makes an effect use or stop using a
 * setting, undo, redo and a transport that opens. Driven through the session, which is where the order against the
 * arrangement and the settings' own setters is decided.
 *
 * The mix of [AutomationProjects.automated]: the drums are track 0 with a distortion (the engine's handle 1) and an
 * equaliser (2), the bass track 1 with a delay (3), the master has a reverb (4). Five curves play.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AutomationEngineSyncTest {

    private val dispatcher = StandardTestDispatcher()
    private val automated = AutomationProjects.automated()
    private var harness: DrumsTestSession? = null

    @AfterTest
    fun tearDown() {
        harness?.close()
    }

    private fun harness(vararg projects: Project): DrumsTestSession = DrumsTestSession(dispatcher, *projects).also { harness = it }

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            harness?.close()
        }
    }

    /** The session with [project] open and bound to the fake engine. */
    private suspend fun TestScope.opened(project: Project = automated): DrumsTestSession = harness(project).also { it.open(this, project) }

    /** Makes [edit] through the session, which must apply it, and lets everything it started run. */
    private fun TestScope.edit(t: DrumsTestSession, edit: ProjectEdit) {
        assertNull(t.session.edit(edit), "$edit was refused")
        t.session.closeEditGroup()
        runCurrent()
    }

    /** The engine's calls from call number [from] on that carry automation, a setting's own value, the arrangement or a rack. */
    private fun DrumsTestSession.calls(from: Int): List<String> = engine.calls.drop(from).filter { call -> WATCHED.any(call::startsWith) }

    /** The calls [edit] makes. */
    private fun TestScope.callsOf(t: DrumsTestSession, edit: ProjectEdit): List<String> {
        val from = t.mark()
        edit(t, edit)
        return t.calls(from)
    }

    private fun DrumsTestSession.project(): Project = checkNotNull(session.state.value.project)

    private fun DrumsTestSession.assertInStep() {
        assertEquals(emptyList(), engine.refusedAutomationCalls, "the engine refused an automation call")
        assertEquals(emptyList(), engine.refusedEffectCalls, "the engine refused an effect call")
    }

    private fun point(target: AutomationTarget, beats: Double, travel: Float, bend: Bend? = null): AutomationPoint =
        AutomationPoint(Beats(beats), checkNotNull(automated.scale(target)).valueAt(travel), bend)

    // --- A transport opens -----------------------------------------------------------------------------------------------

    @Test
    fun aTransportThatOpensGetsTheStripsCurvesWithItsArrangementAndTheKnobsOnceTheRacksAreBound() = test {
        val t = opened()
        val calls = t.calls(0).filter { it.startsWith("setAutomation") || it.startsWith("setArrangement") || it.startsWith("createEffect") }
        assertEquals(
            listOf(
                "setAutomationTable(n=3,paired)", // the drums' volume and pan and the master's volume: no effect has a handle yet
                "setArrangement(tracks=3,clips=0)",
                "createEffect(1)=1",
                "createEffect(2)=2",
                "createEffect(5)=3",
                "createEffect(4)=4",
                "setAutomationTable(n=5)", // with the drive and the band's gain
            ),
            calls,
        )
        assertEquals(5, t.engine.automation.size)
        assertNotNull(t.engine.automationOf(0, EngineCurveKind.Volume))
        assertNotNull(t.engine.automationOf(0, EngineCurveKind.Pan))
        assertNotNull(t.engine.automationOf(64, EngineCurveKind.Volume))
        assertNotNull(t.engine.automationOf(0, EngineCurveKind.Effect, effect = 1, param = 1))
        assertNotNull(t.engine.automationOf(0, EngineCurveKind.Effect, effect = 2, param = 9))
        t.assertInStep()
    }

    @Test
    fun aProjectWithoutACurveSendsNoAutomationAtAll() = test {
        val plain = AutomationProjects.mix()
        val t = opened(plain)
        assertEquals(emptyList(), t.engine.calls.filter { it.startsWith("setAutomation") })
        // Nor do the edits that change the tracks or a rack, or a value by hand.
        val from = t.mark()
        edit(t, AddTrack(TrackId("more")))
        edit(t, MoveTrack(AutomationProjects.drums, MoveDirection.Down))
        edit(t, SetGain(AutomationProjects.drums, GainDb(-3f)))
        edit(t, RemoveEffect(AutomationProjects.drumsRack, AutomationProjects.distortion))
        assertEquals(emptyList(), t.calls(from).filter { it.startsWith("setAutomation") })
    }

    @Test
    fun aProjectWhoseCurvesAreAllOfStripsSendsOneTable() = test {
        val strips = AutomationProjects.mix("strips").with(AutomationProjects.drumsPan, 0.0 to 0f, 4.0 to 1f)
        val t = opened(strips)
        assertEquals(listOf("setAutomationTable(n=1,paired)"), t.engine.calls.filter { it.startsWith("setAutomation") })
    }

    @Test
    fun aTransportThatOpensAgainGetsTheTableAgainAndNothingIsSentMeanwhile() = test {
        val t = opened()
        t.session.transportHostVisible(false)
        runCurrent()
        assertEquals(emptyList(), t.engine.automation, "the closed transport took the table with it")

        // Rule 4: nothing is sent to a transport another screen holds.
        var from = t.mark()
        edit(t, AddAutomationPoint(AutomationProjects.drumsVolume, Beats(2.0)))
        edit(t, SetAutomationOn(AutomationProjects.drumsPan, on = false, at = Beats.Zero))
        edit(t, SetGain(AutomationProjects.bass, GainDb(-3f)))
        assertEquals(emptyList(), t.calls(from).filter { it.startsWith("setAutomation") })

        from = t.mark()
        t.session.transportHostVisible(true)
        runCurrent()
        assertEquals(listOf("setAutomationTable(n=2,paired)", "setAutomationTable(n=4)"), t.calls(from).filter { it.startsWith("setAutomation") })
        assertEquals(3, t.engine.automationOf(0, EngineCurveKind.Volume)?.points?.count)
        assertNull(t.engine.automationOf(0, EngineCurveKind.Pan))
        t.assertInStep()
    }

    // --- The seven edits -------------------------------------------------------------------------------------------------

    @Test
    fun anEditOfACurvesPointsSendsThatCurveAlone() = test {
        val t = opened()
        val volume = AutomationProjects.drumsVolume
        assertEquals(listOf("setAutomation(0,volume,0,0,n=3)"), callsOf(t, AddAutomationPoint(volume, Beats(2.0))))
        assertEquals(
            listOf("setAutomation(0,volume,0,0,n=3)"),
            callsOf(t, MoveAutomationPoints(volume, first = 1, points = persistentListOf(point(volume, 3.0, 0.9f)))),
        )
        assertEquals(listOf("setAutomation(0,volume,0,0,n=3)"), callsOf(t, SetAutomationBend(volume, index = 0, bend = Bend(0.25f, 0.75f))))
        assertEquals(listOf("setAutomation(0,volume,0,0,n=2)"), callsOf(t, RemoveAutomationPoints(volume, first = 1, count = 1, at = Beats.Zero)))
        assertEquals(listOf(0.0, 8.0), assertNotNull(t.engine.automationOf(0, EngineCurveKind.Volume)).points.beats.toList())

        // A knob's curve goes to its effect's handle and parameter.
        assertEquals(listOf("setAutomation(0,effect,1,1,n=3)"), callsOf(t, AddAutomationPoint(AutomationProjects.drive, Beats(1.0))))
        assertEquals(listOf("setAutomation(64,volume,0,0,n=3)"), callsOf(t, AddAutomationPoint(AutomationProjects.master, Beats(1.0))))
        t.assertInStep()
    }

    @Test
    fun anUntouchedCurveIsNotSentAgain() = test {
        // Rule 3: after an edit of one curve the others are the objects the engine was given.
        val t = opened()
        val before = t.engine.automation.associate { Triple(it.target, it.kind, it.param) to it.points }
        edit(t, AddAutomationPoint(AutomationProjects.drumsPan, Beats(2.0)))
        edit(t, SetGain(AutomationProjects.bass, GainDb(-3f)))
        val after = t.engine.automation.associate { Triple(it.target, it.kind, it.param) to it.points }
        assertEquals(before.keys, after.keys)
        for ((key, points) in after) {
            if (key == Triple(0, EngineCurveKind.Pan, 0)) assertEquals(3, points.count) else assertSame(before[key], points, "$key was sent again")
        }
    }

    @Test
    fun anEditOfACurveThatIsOffSendsNothing() = test {
        val t = opened()
        val off = AutomationProjects.bassVolume
        assertEquals(emptyList(), callsOf(t, AddAutomationPoint(off, Beats(2.0))))
        assertEquals(emptyList(), callsOf(t, SetAutomationBend(off, index = 0, bend = Bend(0.3f, 0.6f))))
        // Cleared while off, the setting keeps the value it has: no value is sent either.
        assertEquals(emptyList(), callsOf(t, ClearAutomation(off, at = Beats(1.0))))
    }

    @Test
    fun theLastPointRemovedSendsTheValueTheSettingTookAndThenTheCurvesEnd() = test {
        val t = opened()
        val calls = callsOf(t, RemoveAutomationPoints(AutomationProjects.drumsVolume, first = 0, count = 2, at = Beats(8.0)))
        // The curve stood at three quarters of the fader's travel at beat 8: the track's gain is that value now.
        val gain = t.project().tracks[0].gainDb
        assertEquals(checkNotNull(automated.scale(AutomationProjects.drumsVolume)).valueAt(0.75f), gain.value)
        assertEquals(2, calls.size)
        assertTrue(calls[0].startsWith("setTrack(0,"), calls[0])
        assertEquals("setAutomation(0,volume,0,0,n=0)", calls[1])
        assertNull(t.engine.automationOf(0, EngineCurveKind.Volume))
        assertNull(t.project().automation(AutomationProjects.drumsVolume))
        t.assertInStep()
    }

    @Test
    fun aCurveSwitchedOffOrClearedSendsThePlainValueByItsOwnSetterFirst() = test {
        val t = opened()
        // Rule 2, for each kind of setting: the value the curve had at the playhead, then the curve's end.
        var calls = callsOf(t, SetAutomationOn(AutomationProjects.drumsPan, on = false, at = Beats(4.0)))
        assertEquals(listOf("setPan(0,1.0)", "setAutomation(0,pan,0,0,n=0)"), calls)
        assertEquals(Pan(100), t.project().tracks[0].pan)

        calls = callsOf(t, ClearAutomation(AutomationProjects.master, at = Beats(16.0)))
        assertEquals(listOf("setMaster(0.5)", "setAutomation(64,volume,0,0,n=0)"), calls)
        assertEquals(Percent(50), t.project().masterVolume)

        calls = callsOf(t, SetAutomationOn(AutomationProjects.drive, on = false, at = Beats(4.0)))
        assertEquals(listOf("setEffectParam(1,1,0.8)", "setAutomation(0,effect,1,1,n=0)"), calls)

        calls = callsOf(t, ClearAutomation(AutomationProjects.drumsVolume, at = Beats.Zero))
        assertEquals(2, calls.size)
        assertTrue(calls[0].startsWith("setTrack(0,"), calls[0])
        assertEquals("setAutomation(0,volume,0,0,n=0)", calls[1])

        // Switched on again, the curve is the engine's again, and no value is sent.
        assertEquals(listOf("setAutomation(0,pan,0,0,n=2)"), callsOf(t, SetAutomationOn(AutomationProjects.drumsPan, on = true, at = Beats.Zero)))
        assertEquals(listOf("setAutomation(0,effect,1,1,n=2)"), callsOf(t, SetAutomationOn(AutomationProjects.drive, on = true, at = Beats.Zero)))
        t.assertInStep()
    }

    @Test
    fun aRecordedPassSendsEachWrittenCurve() = test {
        val t = opened()
        val pan = AutomationProjects.drumsPan
        val tone = AutomationProjects.tone
        val writes = persistentListOf(
            AutomationWrite(pan, Beats(1.0), Beats(2.0), persistentListOf(point(pan, 1.0, 0.2f), point(pan, 2.0, 0.4f))),
            AutomationWrite(tone, Beats(1.0), Beats(3.0), persistentListOf(point(tone, 1.0, 0.1f), point(tone, 3.0, 0.9f))),
        )
        val calls = callsOf(t, RecordAutomation(writes))
        assertEquals(2, calls.size)
        assertTrue(calls[0].startsWith("setAutomation(0,pan,0,0,n="), calls[0])
        assertTrue(calls[1].startsWith("setAutomation(0,effect,1,2,n="), calls[1]) // the tone had no curve before the pass
        assertNotNull(t.engine.automationOf(0, EngineCurveKind.Effect, effect = 1, param = 2))
        t.assertInStep()
    }

    // --- A setting changed by hand ---------------------------------------------------------------------------------------

    @Test
    fun aValueSetByHandSendsItsSetterAndThenTheEndOfTheCurveItSwitchedOff() = test {
        val t = opened()
        assertEquals(listOf("setTrack(0,0.708,true)", "setAutomation(0,volume,0,0,n=0)"), callsOf(t, SetGain(AutomationProjects.drums, GainDb(-3f))))
        assertEquals(listOf("setPan(0,-0.3)", "setAutomation(0,pan,0,0,n=0)"), callsOf(t, SetPan(AutomationProjects.drums, Pan(-30))))
        assertEquals(listOf("setMaster(0.6)", "setAutomation(64,volume,0,0,n=0)"), callsOf(t, SetMasterVolume(Percent(60))))
        assertEquals(false, t.project().automation(AutomationProjects.drumsVolume)?.on)

        // A knob: the settings name what the hand moved.
        val distortion = DistortionSettings(drive = 0.5f)
        assertEquals(
            listOf("setEffectParam(1,1,0.5)", "setAutomation(0,effect,1,1,n=0)"),
            callsOf(t, AdjustEffect(AutomationProjects.drumsRack, AutomationProjects.distortion, distortion, moved = persistentSetOf(SettingKey("drive")))),
        )
        val equaliser = (checkNotNull(t.project().rack(AutomationProjects.drumsRack)).chain[1].settings as EqSettings)
        val louder = equaliser.copy(bands = equaliser.bands.replacingAt(1, equaliser.bands[1].copy(gainDb = 6f)))
        assertEquals(
            listOf("setEffectParam(2,9,6.0)", "setAutomation(0,effect,2,9,n=0)"),
            callsOf(t, SetEffectSettings(AutomationProjects.drumsRack, AutomationProjects.equaliser, louder, moved = persistentSetOf(SettingKey("gain", band = 1)))),
        )
        assertEquals(emptyList(), t.engine.automation)

        // A second move of each is the setter alone: the curves are off already.
        assertEquals(listOf("setTrack(0,0.501,true)"), callsOf(t, SetGain(AutomationProjects.drums, GainDb(-6f))))
        assertEquals(listOf("setPan(0,0.1)"), callsOf(t, SetPan(AutomationProjects.drums, Pan(10))))
        assertEquals(listOf("setMaster(0.7)"), callsOf(t, SetMasterVolume(Percent(70))))
        t.assertInStep()
    }

    @Test
    fun aValueSetByHandOnASettingWithoutAPlayingCurveSendsItsSetterAlone() = test {
        val t = opened()
        // The bass's curve is off, the keys have none.
        assertEquals(listOf("setTrack(1,0.708,true)"), callsOf(t, SetGain(AutomationProjects.bass, GainDb(-3f))))
        assertEquals(listOf("setTrack(2,0.708,true)"), callsOf(t, SetGain(AutomationProjects.keys, GainDb(-3f))))
        // A knob moved beside one that follows a curve leaves that curve alone.
        val brighter = DistortionSettings(toneHz = 4000f)
        assertEquals(
            listOf("setEffectParam(1,2,4000.0)"),
            callsOf(t, AdjustEffect(AutomationProjects.drumsRack, AutomationProjects.distortion, brighter, moved = persistentSetOf(SettingKey("tone")))),
        )
        assertEquals(5, t.engine.automation.size)
    }

    // --- Tracks and effects ----------------------------------------------------------------------------------------------

    @Test
    fun aTrackThatMovesTakesItsCurvesAlongInTheBlockOfItsArrangement() = test {
        val t = opened()
        val calls = callsOf(t, MoveTrack(AutomationProjects.drums, MoveDirection.Down)).filter { it.startsWith("setAutomation") || it.startsWith("setArrangement") }
        assertEquals(listOf("setAutomationTable(n=5,paired)", "setArrangement(tracks=3,clips=0)"), calls)
        assertNotNull(t.engine.automationOf(1, EngineCurveKind.Volume))
        assertNotNull(t.engine.automationOf(1, EngineCurveKind.Effect, effect = 1, param = 1))
        assertNull(t.engine.automationOf(0, EngineCurveKind.Volume))
        t.assertInStep()
    }

    @Test
    fun aTrackAddedAtTheEndSendsNoTableAndADeletedOneTakesItsCurvesAway() = test {
        val t = opened()
        // No address changed: the engine holds exactly these curves already.
        assertEquals(emptyList(), callsOf(t, AddTrack(TrackId("more"))).filter { it.startsWith("setAutomation") })
        val calls = callsOf(t, DeleteTrack(AutomationProjects.drums)).filter { it.startsWith("setAutomation") || it.startsWith("setArrangement") }
        assertEquals(listOf("setAutomationTable(n=1,paired)", "setArrangement(tracks=3,clips=0)"), calls)
        assertEquals(listOf(64), t.engine.automation.map { it.target })
        t.assertInStep()
    }

    @Test
    fun anEffectThatLeavesTakesItsCurvesAndOneThatComesOrMovesChangesNone() = test {
        val t = opened()
        assertEquals(emptyList(), callsOf(t, AddEffect(AutomationProjects.drumsRack, EffectType.Reverb, EffectId("more"))).filter { it.startsWith("setAutomation") })
        assertEquals(emptyList(), callsOf(t, MoveEffect(AutomationProjects.drumsRack, AutomationProjects.equaliser, MoveDirection.Up)).filter { it.startsWith("setAutomation") })
        val calls = callsOf(t, RemoveEffect(AutomationProjects.drumsRack, AutomationProjects.distortion))
        assertEquals("setAutomationTable(n=4)", calls.last { it.startsWith("setAutomation") })
        assertEquals(1, calls.count { it.startsWith("setAutomation") })
        assertNull(t.engine.automationOf(0, EngineCurveKind.Effect, effect = 1, param = 1))
        t.assertInStep()
    }

    @Test
    fun aSwitchOfABandAnEffectARackOrATrackTakesNoCurveFromTheEngine() = test {
        val t = opened()
        val from = t.mark()
        edit(t, SetEffectOn(AutomationProjects.drumsRack, AutomationProjects.distortion, on = false))
        edit(t, SetRackOn(AutomationProjects.drumsRack, on = false))
        edit(t, SetMuted(AutomationProjects.drums, muted = true))
        assertEquals(emptyList(), t.calls(from).filter { it.startsWith("setAutomation") })
        assertEquals(5, t.engine.automation.size)
    }

    @Test
    fun aChangeThatMakesAnEffectStopUsingASettingOrUseItAgainSendsTheTable() = test {
        val t = opened()
        val equaliser = checkNotNull(t.project().rack(AutomationProjects.drumsRack)).chain[1].settings as EqSettings
        val cut = equaliser.copy(bands = equaliser.bands.replacingAt(1, equaliser.bands[1].copy(type = EqBandType.LowCut)))
        // A band that becomes a cut has no gain: the curve stays in the document, on, and leaves the engine.
        assertEquals(listOf("setAutomationTable(n=4)"), callsOf(t, SetEffectSettings(AutomationProjects.drumsRack, AutomationProjects.equaliser, cut)).filter { it.startsWith("setAutomation") })
        assertEquals(true, t.project().automation(AutomationProjects.bandGain)?.on)
        assertEquals(listOf("setAutomationTable(n=5)"), callsOf(t, SetEffectSettings(AutomationProjects.drumsRack, AutomationProjects.equaliser, equaliser)).filter { it.startsWith("setAutomation") })

        // "Sync": a delay in time does not read its free time.
        edit(t, AddAutomationPoint(AutomationProjects.delayTime, Beats(1.0)))
        assertNotNull(t.engine.automationOf(1, EngineCurveKind.Effect, effect = 3, param = 1))
        assertEquals(listOf("setAutomationTable(n=5)"), callsOf(t, SetEffectSettings(AutomationProjects.bassRack, AutomationProjects.delay, DelaySettings(sync = true))).filter { it.startsWith("setAutomation") })
        assertNull(t.engine.automationOf(1, EngineCurveKind.Effect, effect = 3, param = 1))
        t.assertInStep()
    }

    // --- Undo and redo ---------------------------------------------------------------------------------------------------

    @Test
    fun undoAndRedoOfACurvesEditSendTheTableAfterTheValuesTheStepRestored() = test {
        val t = opened()
        edit(t, ClearAutomation(AutomationProjects.master, at = Beats(16.0)))
        var from = t.mark()
        assertNotNull(t.session.undo())
        runCurrent()
        var calls = t.calls(from).filter { it.startsWith("setAutomation") || it.startsWith("setMaster") || it.startsWith("setArrangement") }
        // The master's stored volume, the project's 80 %, then the table with its curve again.
        assertEquals(listOf("setMaster(0.8)", "setArrangement(tracks=3,clips=0)", "setAutomationTable(n=5)"), calls)

        from = t.mark()
        assertNotNull(t.session.redo())
        runCurrent()
        calls = t.calls(from).filter { it.startsWith("setAutomation") || it.startsWith("setMaster") || it.startsWith("setArrangement") }
        // Rule 2: the value the master took goes before the table without its curve.
        assertEquals(listOf("setMaster(0.5)", "setArrangement(tracks=3,clips=0)", "setAutomationTable(n=4)"), calls)
        t.assertInStep()
    }

    @Test
    fun undoOfAMovedTrackPairsTheTableWithItsArrangement() = test {
        val t = opened()
        edit(t, MoveTrack(AutomationProjects.drums, MoveDirection.Down))
        val from = t.mark()
        assertNotNull(t.session.undo())
        runCurrent()
        assertEquals(
            listOf("setAutomationTable(n=5,paired)", "setArrangement(tracks=3,clips=0)"),
            t.calls(from).filter { it.startsWith("setAutomation") || it.startsWith("setArrangement") },
        )
        assertNotNull(t.engine.automationOf(0, EngineCurveKind.Volume))
        t.assertInStep()
    }

    @Test
    fun undoOfADeletedTrackBringsItsEffectsCurvesBackOnceTheyHaveHandles() = test {
        val t = opened()
        edit(t, DeleteTrack(AutomationProjects.drums))
        assertEquals(listOf(64), t.engine.automation.map { it.target })
        val from = t.mark()
        assertNotNull(t.session.undo())
        runCurrent()
        val calls = t.calls(from).filter { it.startsWith("setAutomation") || it.startsWith("setArrangement") || it.startsWith("createEffect") }
        assertEquals(
            listOf(
                "setAutomationTable(n=3,paired)", // the strips' curves, in the block of the arrangement that brings the track back
                "setArrangement(tracks=3,clips=0)",
                "createEffect(1)=5",
                "createEffect(2)=6",
                "setAutomationTable(n=5)", // the knobs' curves, at the handles the effects have now
            ),
            calls,
        )
        assertNotNull(t.engine.automationOf(0, EngineCurveKind.Effect, effect = 5, param = 1))
        assertNotNull(t.engine.automationOf(0, EngineCurveKind.Effect, effect = 6, param = 9))
        t.assertInStep()
    }

    @Test
    fun undoOfAStepThatTouchedNoCurveSendsNoTable() = test {
        val t = opened()
        edit(t, SetGain(AutomationProjects.keys, GainDb(-3f)))
        val from = t.mark()
        assertNotNull(t.session.undo())
        runCurrent()
        assertEquals(emptyList(), t.calls(from).filter { it.startsWith("setAutomation") })
    }

    private companion object {
        val WATCHED = listOf("setAutomation", "setTrack", "setPan", "setMaster", "setEffectParam", "setArrangement", "createEffect", "destroyEffect", "setRack(")
    }
}
