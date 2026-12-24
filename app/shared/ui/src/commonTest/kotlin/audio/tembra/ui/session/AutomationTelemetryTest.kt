package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.scale
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.Project
import audio.tembra.core.project.SetAutomationOn
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.rack
import audio.tembra.ui.session.AutomationProjects.with
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The values of the settings that follow a curve, at display rate (feature 015, T023; spec FR-040, research R19):
 * a setting that follows no curve has no live value; one that does reads the document's curve at the audible place;
 * an effect's values come in the ABI's order with the followed ones laid over the stored. The session gives the
 * place: the stopped playhead, or where the listener is while the project plays, read from the engine once a frame.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AutomationTelemetryTest {
    private val dispatcher = StandardTestDispatcher()
    private var harness: DrumsTestSession? = null

    private var project: Project? = AutomationProjects.automated()
    private var place = 0.0
    private var placeReads = 0
    private val telemetry = AutomationTelemetry(project = { project }) {
        placeReads++
        place
    }

    @AfterTest
    fun tearDown() {
        harness?.close()
    }

    private fun open(): Project = checkNotNull(project)

    private fun travelAt(target: AutomationTarget, value: Float): Float = checkNotNull(open().scale(target)).travelOf(value)

    private fun assertNear(expected: Float, actual: Float, what: String) = assertTrue(abs(expected - actual) < 1e-4f, "$what: expected $expected, was $actual")

    // --- One setting ---------------------------------------------------------------------------------------------------

    @Test
    fun aSettingThatFollowsNoCurveHasNoLiveValue() {
        assertNull(telemetry.valueOf(AutomationTarget.TrackVolume(AutomationProjects.keys)), "no curve")
        assertNull(telemetry.valueOf(AutomationProjects.bassVolume), "a curve that is off")
        assertNull(telemetry.valueOf(AutomationProjects.tone), "a knob without a curve")
        assertNull(telemetry.valueOf(AutomationTarget.TrackPan(TrackId("gone"))), "a track the project does not hold")
        assertNull(telemetry.valueOf(AutomationTarget.EffectKnob(RackTarget.Master, EffectId("gone"), SettingKey("mix"))))
        project = null
        assertNull(telemetry.valueOf(AutomationProjects.drumsVolume), "no project is open")
    }

    @Test
    fun aKnobItsEffectIsNotUsingReadsItsStoredValueUntilTheEffectUsesIt() {
        // The engine plays no such curve (spec FR-050), so the control shows the stored value. It is given a reader all
        // the same: its control asks once, and the setting may come into use while the project plays (the Phase 6
        // review's R5).
        val bell = open()
        val equaliser = checkNotNull(bell.rack(AutomationProjects.drumsRack)).chain[1]
        val settings = equaliser.settings as EqSettings
        val cut = settings.copy(bands = settings.bands.replacingAt(1, settings.bands[1].copy(type = EqBandType.LowCut)))
        val rack = checkNotNull(bell.rack(AutomationProjects.drumsRack))
        project = bell.copy(tracks = bell.tracks.replacingAt(0, bell.tracks[0].copy(effects = rack.copy(chain = rack.chain.replacingAt(1, equaliser.copy(settings = cut))))))
        val gain = assertNotNull(telemetry.valueOf(AutomationProjects.bandGain), "a knob whose curve is on, in a band that is a cut")
        place = 2.0
        assertEquals(settings.bands[1].gainDb, gain.read(1L), "the stored gain while the band is a cut")
        // The band is a bell again while the control still holds its reader: it follows the curve from then on.
        project = bell
        assertNear(9f, gain.read(2L), "the curve's gain once the band uses it")
        assertNotNull(telemetry.valueOf(AutomationProjects.drive))
    }

    @Test
    fun aLiveValueIsTheCurvesAtTheAudiblePlace() {
        // The drums' volume rises from a quarter of the fader's travel at beat 0 to three quarters at beat 8.
        val volume = assertNotNull(telemetry.valueOf(AutomationProjects.drumsVolume))
        val curve = checkNotNull(open().automation(AutomationProjects.drumsVolume))
        val scale = checkNotNull(open().scale(AutomationProjects.drumsVolume))
        for (beats in listOf(0.0, 2.0, 4.0, 6.5, 8.0, 20.0)) {
            place = beats
            assertEquals(curve.valueAt(Beats(beats), scale), volume.read(frameNanos = 1L), "at beat $beats")
        }
        place = 4.0
        assertNear(0.5f, travelAt(AutomationProjects.drumsVolume, volume.read(2L)), "half way, the fader is at half its travel")

        // A pan, the master and a knob, each in its control's unit.
        place = 4.0
        assertEquals(100f, assertNotNull(telemetry.valueOf(AutomationProjects.drumsPan)).read(3L))
        place = 16.0
        assertEquals(50f, assertNotNull(telemetry.valueOf(AutomationProjects.master)).read(4L))
        place = 2.0
        assertNear(0.5f, assertNotNull(telemetry.valueOf(AutomationProjects.drive)).read(5L), "the drive half way from 0.2 to 0.8")
    }

    @Test
    fun aLiveValueFollowsTheProjectAsItChanges() {
        val pan = assertNotNull(telemetry.valueOf(AutomationProjects.drumsPan))
        place = 4.0
        assertEquals(100f, pan.read(1L))
        // The curve is edited: the reader a control already holds shows the new one.
        project = open().with(AutomationProjects.drumsPan, 0.0 to 0.5f, 4.0 to 0.25f)
        assertEquals(-50f, pan.read(2L))
        // Switched off, the setting is its stored value, which a hand may then change.
        project = open().withAutomation(AutomationProjects.drumsPan, checkNotNull(open().automation(AutomationProjects.drumsPan)).copy(on = false))
        assertEquals(0f, pan.read(3L))
        assertNull(telemetry.valueOf(AutomationProjects.drumsPan))
        // No project: the last value known.
        project = null
        assertEquals(0f, pan.read(4L))
    }

    // --- An effect's settings --------------------------------------------------------------------------------------------

    @Test
    fun anEffectNoneOfWhoseKnobsFollowsACurveHasNoLiveSettings() {
        assertNull(telemetry.settingsOf(AutomationProjects.bassRack, AutomationProjects.delay))
        assertNull(telemetry.settingsOf(RackTarget.Master, AutomationProjects.reverb))
        assertNull(telemetry.settingsOf(AutomationProjects.drumsRack, EffectId("gone")))
        assertNotNull(telemetry.settingsOf(AutomationProjects.drumsRack, AutomationProjects.distortion))
    }

    @Test
    fun liveSettingsLayTheFollowedValuesOverTheStoredOnesInTheAbisOrder() {
        val distortion = checkNotNull(open().rack(AutomationProjects.drumsRack)).chain[0]
        val stored = distortion.settings.values(open().timeSignature)
        val live = assertNotNull(telemetry.settingsOf(AutomationProjects.drumsRack, AutomationProjects.distortion))
        val into = FloatArray(stored.size)
        place = 2.0
        live.read(1L, into)
        // Character, drive, tone, mix, output: the drive follows its curve, the others are the stored ones.
        assertNear(0.5f, into[1], "the drive")
        assertEquals(listOf(stored[0], stored[2], stored[3], stored[4]), listOf(into[0], into[2], into[3], into[4]))
        place = 4.0
        live.read(2L, into)
        assertNear(0.8f, into[1], "the drive at its last point")

        // An equaliser: the second band's gain is parameter 9 of 24.
        val bands = assertNotNull(telemetry.settingsOf(AutomationProjects.drumsRack, AutomationProjects.equaliser))
        val equaliser = checkNotNull(open().rack(AutomationProjects.drumsRack)).chain[1].settings.values(open().timeSignature)
        val all = FloatArray(24)
        place = 2.0
        bands.read(3L, all)
        assertNear(9f, all[9], "the gain at three quarters of its travel from -18 to 18 dB")
        assertEquals(equaliser.toList().filterIndexed { index, _ -> index != 9 }, all.toList().filterIndexed { index, _ -> index != 9 })

        // A caller's array that is too short takes what it holds and nothing is written past it.
        val short = FloatArray(1) { -1f }
        live.read(4L, short)
        assertEquals(stored[0], short[0])
    }

    @Test
    fun liveSettingsFollowTheProjectAsItChanges() {
        project = open().with(AutomationProjects.delayTime, 0.0 to 0f, 4.0 to 1f)
        val live = assertNotNull(telemetry.settingsOf(AutomationProjects.bassRack, AutomationProjects.delay))
        val into = FloatArray(7)
        place = 4.0
        live.read(1L, into)
        assertTrue(abs(into[1] - 2000f) < 0.5f, "the free time at the top of its travel: ${into[1]}")
        // "Sync" on: the delay reads its note, the free time's curve is not followed, the stored time shows.
        val rack = checkNotNull(open().rack(AutomationProjects.bassRack))
        val inTime = rack.chain[0].copy(settings = (rack.chain[0].settings as DelaySettings).copy(sync = true))
        project = open().copy(tracks = open().tracks.replacingAt(1, open().tracks[1].copy(effects = rack.copy(chain = rack.chain.replacingAt(0, inTime)))))
        live.read(2L, into)
        assertEquals(DelaySettings().timeMs, into[1])
        assertEquals(1f, into[0], "the switch is the stored one")
    }

    @Test
    fun anEffectWhoseOnlyCurveIsNotInUseHasLiveSettingsThatFollowItOnceItIs() {
        // "Sync" is on when the card asks for its plot's source: the free time's curve is on and not followed.
        val free = open().with(AutomationProjects.delayTime, 0.0 to 0f, 4.0 to 1f)
        val rack = checkNotNull(free.rack(AutomationProjects.bassRack))
        val inTime = rack.chain[0].copy(settings = (rack.chain[0].settings as DelaySettings).copy(sync = true))
        project = free.copy(tracks = free.tracks.replacingAt(1, free.tracks[1].copy(effects = rack.copy(chain = rack.chain.replacingAt(0, inTime)))))
        val live = assertNotNull(telemetry.settingsOf(AutomationProjects.bassRack, AutomationProjects.delay), "an effect whose one curve is on and not in use")
        val into = FloatArray(7)
        place = 4.0
        live.read(1L, into)
        assertEquals(DelaySettings().timeMs, into[1], "the stored time while the delay is synced")
        // "Sync" goes off while the project plays: the source the plot already holds follows the curve.
        project = free
        live.read(2L, into)
        assertTrue(abs(into[1] - 2000f) < 0.5f, "the free time at the top of its travel once it is used: ${into[1]}")
    }

    // --- The place, from the session -------------------------------------------------------------------------------------

    @Test
    fun thePlaceIsTheStoppedPlayheadAndWhilePlayingWhereTheListenerIs() = runTest(dispatcher) {
        val automated = AutomationProjects.automated()
        val t = DrumsTestSession(dispatcher, automated).also { harness = it }
        try {
            t.open(this, automated)
            val values = t.session.automationValues
            val volume = assertNotNull(values.valueOf(AutomationProjects.drumsVolume))
            val pan = assertNotNull(values.valueOf(AutomationProjects.drumsPan))
            val curve = checkNotNull(automated.automation(AutomationProjects.drumsVolume))
            val scale = checkNotNull(automated.scale(AutomationProjects.drumsVolume))

            // Stopped at the start, then at beat 6: no engine read is needed for the place.
            val readsBefore = t.engine.readTransportCount
            assertEquals(curve.valueAt(Beats.Zero, scale), volume.read(1L))
            t.session.seek(Beats(6.0))
            runCurrent()
            assertEquals(curve.valueAt(Beats(6.0), scale), volume.read(2L))
            assertEquals(readsBefore, t.engine.readTransportCount)
            assertEquals(Beats(6.0), t.session.audiblePosition())

            // Playing at 120 BPM, one second in: beat 2, wherever the last block began.
            t.session.play()
            runCurrent()
            t.engine.nextTransport.audiblePositionSeconds = 1.0
            t.engine.nextTransport.positionBeats = 2.4
            val reads = t.engine.readTransportCount
            assertEquals(curve.valueAt(Beats(2.0), scale), volume.read(10L))
            assertEquals(50f, pan.read(10L), "the pan half way from the centre at beat 0 to the right at beat 4")
            assertEquals(reads + 1, t.engine.readTransportCount, "one engine read for every reader of one frame")
            volume.read(11L)
            assertEquals(reads + 2, t.engine.readTransportCount)
            assertEquals(Beats(2.0), t.session.audiblePosition())

            // A setting switched off through the session has no live value any more.
            t.session.edit(SetAutomationOn(AutomationProjects.drumsPan, on = false, at = t.session.audiblePosition()))
            assertNull(values.valueOf(AutomationProjects.drumsPan))
        } finally {
            t.close()
        }
    }
}
