package audio.tembra.core.automation

import audio.tembra.core.automation.AutomationFixture.compressor
import audio.tembra.core.automation.AutomationFixture.curve
import audio.tembra.core.automation.AutomationFixture.delay
import audio.tembra.core.automation.AutomationFixture.drive
import audio.tembra.core.automation.AutomationFixture.eq
import audio.tembra.core.automation.AutomationFixture.kept
import audio.tembra.core.automation.AutomationFixture.knob
import audio.tembra.core.automation.AutomationFixture.later
import audio.tembra.core.automation.AutomationFixture.master
import audio.tembra.core.automation.AutomationFixture.pan1
import audio.tembra.core.automation.AutomationFixture.point
import audio.tembra.core.automation.AutomationFixture.reverb
import audio.tembra.core.automation.AutomationFixture.track1
import audio.tembra.core.automation.AutomationFixture.track2
import audio.tembra.core.automation.AutomationFixture.volume1
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Percent
import audio.tembra.core.project.TrackId
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The addresses of the automatable settings and what a project answers for them (feature 015, spec FR-001 to FR-003;
 * data-model.md §1.4, §1.5).
 */
class ProjectAutomationTest {

    private val project = AutomationFixture.project()
    private val unknownTrack = TrackId("track-9")
    private val line = curve(point(0.0, 0f), point(4.0, 1f))

    // --- Addresses ------------------------------------------------------------------------------------------------------

    @Test
    fun aTargetsOwnerIsTheRowItsLaneOpensOn() {
        assertEquals(RackTarget.Track(track1), AutomationTarget.TrackVolume(track1).owner)
        assertEquals(RackTarget.Track(track1), AutomationTarget.TrackPan(track1).owner)
        assertEquals(RackTarget.Master, AutomationTarget.MasterVolume.owner)
        assertEquals(RackTarget.Track(track2), knob(delay, "feedback", rack = RackTarget.Track(track2)).owner)
        assertEquals(RackTarget.Master, knob(reverb, "mix", rack = RackTarget.Master).owner)
    }

    @Test
    fun aKeyHasABandForAnEqualisersSettingsAndNoneOtherwise() {
        for (type in EffectType.entries) {
            val keys = EffectSettings.settingsOf(type).map { SettingKey.of(it) }
            assertEquals(keys.size, keys.toSet().size, "$type: two settings share a key")
            for ((setting, key) in EffectSettings.settingsOf(type).zip(keys)) {
                assertEquals(setting.id, key.name)
                if (type == EffectType.ParametricEq) assertTrue(key.band in 0 until EqSettings.BANDS, "$key") else assertNull(key.band, "$type $key")
                assertSame(setting, key.settingOf(type))
            }
        }
        assertSame(EqSettings.gain(3), SettingKey("gain", 3).settingOf(EffectType.ParametricEq))
        assertNull(SettingKey("gain").settingOf(EffectType.ParametricEq), "an equaliser's setting needs its band")
        assertNull(SettingKey("gain", 4).settingOf(EffectType.ParametricEq))
        assertNull(SettingKey("ratio", 0).settingOf(EffectType.Compressor), "no other effect's setting has one")
        assertNull(SettingKey("ratio").settingOf(EffectType.Reverb))
    }

    @Test
    fun noAddressNamesASwitchOrAChoice() {
        val notAutomatable = listOf("on", "character", "type", "slope", "sync", "note", "pingPong", "bands", "muted", "soloed", "kit", "swing", "tempo")
        for (type in EffectType.entries) {
            for (name in notAutomatable) {
                assertNull(SettingKey(name).settingOf(type), "$type $name")
                for (band in 0 until EqSettings.BANDS) assertNull(SettingKey(name, band).settingOf(type), "$type $name $band")
            }
        }
        assertNull(project.scale(knob(eq, "type", 1)))
        assertNull(project.scale(knob(delay, "sync", rack = RackTarget.Track(track2))))
        assertNull(project.scale(knob(drive, "character", rack = RackTarget.Master)))
    }

    // --- Lookups --------------------------------------------------------------------------------------------------------

    @Test
    fun aSettingAnswersItsScale() {
        assertSame(VolumeScale, project.scale(volume1))
        assertSame(PanScale, project.scale(pan1))
        assertSame(MasterVolumeScale, project.scale(master))
        assertSame(EffectSettingScale.of(EqSettings.frequency(2)), project.scale(knob(eq, "frequency", 2)))
        assertSame(EffectSettingScale.of(CompressorSettings.Ratio), project.scale(knob(compressor, "ratio")))
    }

    @Test
    fun aSettingAnswersItsStoredValueInTheUnitOfItsScale() {
        val changed = project.copy(
            masterVolume = Percent(64),
            tracks = project.tracks.replacingAt(0, project.tracks[0].copy(gainDb = GainDb(-6.5f), pan = Pan(-35))),
        )
        assertEquals(-6.5f, changed.plain(volume1))
        assertEquals(-35f, changed.plain(pan1))
        assertEquals(64f, changed.plain(master))
        assertEquals(4f, changed.plain(knob(compressor, "ratio")))
        assertEquals(2500f, changed.plain(knob(eq, "frequency", 2)))
        assertEquals(Float.NEGATIVE_INFINITY, changed.copy(tracks = changed.tracks.replacingAt(0, changed.tracks[0].copy(gainDb = GainDb.Silence))).plain(volume1))
    }

    @Test
    fun anAddressThatDoesNotResolveAnswersNull() {
        val unresolved = listOf(
            AutomationTarget.TrackVolume(unknownTrack),
            AutomationTarget.TrackPan(unknownTrack),
            knob(eq, "gain", 1, rack = RackTarget.Track(unknownTrack)),
            knob(EffectId("fx-gone"), "gain", 1),
            knob(eq, "gain", 1, rack = RackTarget.Track(track2)),
            knob(eq, "gain", 1, rack = RackTarget.Master),
            knob(eq, "gain"),
            knob(eq, "ratio"),
            knob(compressor, "gain", 1),
            knob(later, "amount"),
        )
        for (target in unresolved) {
            assertNull(project.scale(target), "$target")
            assertNull(project.plain(target), "$target")
            assertNull(project.automation(target), "$target")
            assertSame(project, project.withAutomation(target, line), "$target")
            assertSame(project, project.withPlain(target, 1f), "$target")
        }
    }

    // --- Holding a curve ------------------------------------------------------------------------------------------------

    @Test
    fun aCurveIsHeldAtItsAddressAndNowhereElse() {
        val targets = listOf(volume1, pan1, master, knob(eq, "gain", 3), knob(eq, "frequency", 0), knob(delay, "timeMs", rack = RackTarget.Track(track2)), knob(reverb, "mix", rack = RackTarget.Master))
        for (target in targets) {
            val with = project.withAutomation(target, line)
            assertSame(line, with.automation(target), "$target")
            for (other in targets - target) assertNull(with.automation(other), "$target leaked to $other")
            assertTrue(with.hasAutomation)
            assertEquals(project, with.withAutomation(target, null), "$target: no empty holder is left behind")
        }
        assertFalse(project.hasAutomation)
    }

    @Test
    fun aHolderLeftWithNothingIsNotKept() {
        val both = project.withAutomation(volume1, line).withAutomation(pan1, line)
        assertEquals(TrackAutomation(volume = line, pan = line), both.tracks[0].automation)
        assertEquals(TrackAutomation(pan = line), both.withAutomation(volume1, null).tracks[0].automation)
        assertNull(both.withAutomation(volume1, null).withAutomation(pan1, null).tracks[0].automation)
        assertNull(project.withAutomation(master, line).withAutomation(master, null).masterAutomation)
        val knob = knob(eq, "gain", 3)
        assertSame(EffectAutomation.None, project.withAutomation(knob, line).withAutomation(knob, null).tracks[0].effects.chain[0].automation)
    }

    @Test
    fun keptObjectsStayWhateverHappensToTheCurves() {
        val objects = persistentListOf(kept("width"))
        val held = project.copy(
            masterAutomation = MasterAutomation(kept = objects),
            tracks = project.tracks.replacingAt(0, project.tracks[0].copy(automation = TrackAutomation(kept = objects))),
        )
        val with = held.withAutomation(volume1, line).withAutomation(master, line)
        assertEquals(TrackAutomation(volume = line, kept = objects), with.tracks[0].automation)
        assertEquals(MasterAutomation(volume = line, kept = objects), with.masterAutomation)
        assertEquals(held, with.withAutomation(volume1, null).withAutomation(master, null))
        assertTrue(held.hasAutomation, "a kept object alone makes the document version 3")
        assertTrue(held.automatedTargets.isEmpty(), "and is not listed")
    }

    @Test
    fun theAutomatedSettingsAreListedInTheOrderTheyAreReported() {
        val master2 = knob(drive, "tone", rack = RackTarget.Master)
        val master1 = knob(reverb, "mix", rack = RackTarget.Master)
        val delayTime = knob(delay, "timeMs", rack = RackTarget.Track(track2))
        val ordered = listOf(volume1, pan1, knob(eq, "frequency", 0), knob(eq, "gain", 0), knob(eq, "width", 3), knob(compressor, "threshold"), knob(compressor, "makeup"), delayTime, master, master1, master2)
        val filled = ordered.reversed().fold(project) { held, target -> held.withAutomation(target, line) }
        assertEquals(ordered, filled.automatedTargets)
        assertEquals(ordered.take(7), filled.automated(RackTarget.Track(track1)))
        assertEquals(listOf(delayTime), filled.automated(RackTarget.Track(track2)))
        assertEquals(listOf(master, master1, master2), filled.automated(RackTarget.Master))
        assertTrue(filled.automated(RackTarget.Track(unknownTrack)).isEmpty())
    }

    // --- A value taken from a curve ---------------------------------------------------------------------------------------

    @Test
    fun aPlainPanAndMasterVolumeTakenFromACurveAreWholeNumbers() {
        assertEquals(Pan(35), project.withPlain(pan1, 35.4f).tracks[0].pan)
        assertEquals(Pan(36), project.withPlain(pan1, 35.6f).tracks[0].pan)
        assertEquals(Pan(-36), project.withPlain(pan1, -35.6f).tracks[0].pan)
        assertEquals(Percent(64), project.withPlain(master, 64.4f).masterVolume)
        assertEquals(Percent(65), project.withPlain(master, 64.6f).masterVolume)
    }

    @Test
    fun aPlainGainAndAnEffectsSettingKeepTheNumber() {
        assertEquals(GainDb(-6.25f), project.withPlain(volume1, -6.25f).tracks[0].gainDb)
        assertEquals(GainDb.Silence, project.withPlain(volume1, Float.NEGATIVE_INFINITY).tracks[0].gainDb)
        val ratio = knob(compressor, "ratio")
        assertEquals(7.3125f, project.withPlain(ratio, 7.3125f).plain(ratio))
        val frequency = knob(eq, "frequency", 2)
        val moved = project.withPlain(frequency, 1234.5f)
        assertEquals(1234.5f, moved.plain(frequency))
        assertEquals(EqSettings.Default.bands[1], (moved.tracks[0].effects.chain[0].settings as EqSettings).bands[1], "only the named band's setting moved")
    }

    @Test
    fun aPlainValueIsHeldToItsRange() {
        assertEquals(GainDb(GainDb.MAX), project.withPlain(volume1, 24f).tracks[0].gainDb)
        assertEquals(Pan(100), project.withPlain(pan1, 250f).tracks[0].pan)
        assertEquals(Percent(0), project.withPlain(master, -3f).masterVolume)
        val ratio = knob(compressor, "ratio")
        assertEquals(20f, project.withPlain(ratio, 99f).plain(ratio))
        assertNotNull(project.withPlain(pan1, Float.NaN).tracks[0].pan)
    }
}
