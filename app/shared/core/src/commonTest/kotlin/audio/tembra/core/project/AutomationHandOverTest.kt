package audio.tembra.core.project

import audio.tembra.core.automation.AutomationFixture
import audio.tembra.core.automation.AutomationFixture.compressor
import audio.tembra.core.automation.AutomationFixture.curve
import audio.tembra.core.automation.AutomationFixture.delay
import audio.tembra.core.automation.AutomationFixture.drive
import audio.tembra.core.automation.AutomationFixture.eq
import audio.tembra.core.automation.AutomationFixture.knob
import audio.tembra.core.automation.AutomationFixture.master
import audio.tembra.core.automation.AutomationFixture.pan1
import audio.tembra.core.automation.AutomationFixture.point
import audio.tembra.core.automation.AutomationFixture.reverb
import audio.tembra.core.automation.AutomationFixture.track1
import audio.tembra.core.automation.AutomationFixture.track2
import audio.tembra.core.automation.AutomationFixture.volume1
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automatedTargets
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.rack
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentSet
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A setting changed by hand switches its automation off in the same edit and the same undo step (feature 015, spec
 * FR-041; SC-009; data-model.md §1.8). The caller names the settings the hand changed (`moved`): a knob its own, a
 * plot's handle dragged to the side the frequency alone, a preset and "Reset to default" every setting whose value on
 * show differs, a double tap to the default its setting even when the stored value is the default already.
 */
class AutomationHandOverTest {

    private val trackRack = RackTarget.Track(track1)

    /** Every setting of the fixture with a two-point curve that is on. */
    private fun automated(): Project {
        var project = AutomationFixture.project()
        val knobs = project.rackTargets.flatMap { rack ->
            project.rack(rack)?.chain.orEmpty().flatMap { effect ->
                effect.type?.let { type -> EffectSettings.settingsOf(type).map { AutomationTarget.EffectKnob(rack, effect.id, SettingKey.of(it)) } }.orEmpty()
            }
        }
        val tracks = project.tracks.flatMap { listOf(AutomationTarget.TrackVolume(it.id), AutomationTarget.TrackPan(it.id)) }
        for (target in tracks + master + knobs) {
            val scale = assertNotNull(project.scale(target))
            project = project.withAutomation(target, curve(point(0.0, scale.valueAt(0.25f)), point(8.0, scale.valueAt(0.75f))))
        }
        return project
    }

    private fun applied(project: Project, edit: ProjectEdit): Project = assertIs<EditResult.Applied>(ProjectEditor.apply(project, edit), "$edit").project

    private fun effect(project: Project, target: AutomationTarget.EffectKnob): Effect = assertNotNull(project.rack(target.rack)).chain.first { it.id == target.effect }

    /** The curves of [changed] are off with their points kept, every other curve is the object it was. */
    private fun assertHandedOver(before: Project, after: Project, changed: Set<AutomationTarget>, what: String) {
        for (target in before.automatedTargets) {
            val was = assertNotNull(before.automation(target))
            val now = assertNotNull(after.automation(target), "$what removed the curve of $target")
            if (target in changed) {
                assertFalse(now.on, "$what left $target on")
                assertEquals(was.points, now.points, "$what changed the points of $target")
            } else {
                assertSame(was, now, "$what touched the curve of $target")
            }
        }
    }

    @Test
    fun aFaderAPanAndTheMasterVolumeByHandSwitchTheirCurvesOff() {
        val before = automated()
        val gain = applied(before, SetGain(track1, GainDb(-3f)))
        assertHandedOver(before, gain, setOf(volume1), "SetGain")
        assertEquals(-3f, gain.plain(volume1))
        val pan = applied(before, SetPan(track1, Pan(25)))
        assertHandedOver(before, pan, setOf(pan1), "SetPan")
        val volume = applied(before, SetMasterVolume(Percent(55)))
        assertHandedOver(before, volume, setOf(master), "SetMasterVolume")
        assertEquals(Percent(55), volume.masterVolume)
    }

    @Test
    fun aValueThatIsStoredAlreadyStillHandsTheSettingOver() {
        val before = automated()
        // A double tap to a default that is already stored: the value on show was the curve's.
        assertHandedOver(before, applied(before, SetGain(track1, GainDb.Unity)), setOf(volume1), "SetGain to the stored value")
        assertHandedOver(before, applied(before, SetPan(track1, Pan.Centre)), setOf(pan1), "SetPan to the stored value")
        assertHandedOver(before, applied(before, SetMasterVolume(before.masterVolume)), setOf(master), "SetMasterVolume to the stored value")
        val ratio = knob(compressor, "ratio")
        val same = applied(before, SetEffectSettings(trackRack, compressor, effect(before, ratio).settings, moved = persistentSetOf(ratio.key)))
        assertHandedOver(before, same, setOf(ratio), "SetEffectSettings to the stored value")
    }

    @Test
    fun aKnobHandsOverItsOwnSettingAndNoOther() {
        val before = automated()
        val ratio = knob(compressor, "ratio")
        val settings = EffectSettings.settingsOf(checkNotNull(effect(before, ratio).type)).first { it.id == "ratio" }.withValue(effect(before, ratio).settings, 8f)
        val after = applied(before, AdjustEffect(trackRack, compressor, settings, moved = persistentSetOf(ratio.key)))
        assertHandedOver(before, after, setOf(ratio), "AdjustEffect")
        assertEquals(8f, after.plain(ratio))
    }

    @Test
    fun aPlotsHandleDraggedToTheSideLeavesTheGainsCurveOn() {
        val before = automated()
        val frequency = knob(eq, "frequency", 2)
        val settings = EqSettings.frequency(2).withValue(effect(before, frequency).settings, 5000f)
        val after = applied(before, AdjustEffect(trackRack, eq, settings, moved = persistentSetOf(frequency.key)))
        assertHandedOver(before, after, setOf(frequency), "a handle dragged to the side")
        assertTrue(assertNotNull(after.automation(knob(eq, "gain", 2))).on)
    }

    @Test
    fun movedEmptyChangesNoSwitch() {
        val before = automated()
        val settings = EqSettings.gain(1).withValue(effect(before, knob(eq, "gain", 1)).settings, 6f)
        assertHandedOver(before, applied(before, AdjustEffect(trackRack, eq, settings)), emptySet(), "AdjustEffect without moved")
        assertHandedOver(before, applied(before, SetEffectSettings(trackRack, eq, settings)), emptySet(), "SetEffectSettings without moved")
        // A key the effect does not have, or whose setting has no curve, switches nothing either.
        val odd = applied(before, AdjustEffect(trackRack, eq, settings, moved = persistentSetOf(SettingKey("ratio"), SettingKey("gain", 9))))
        assertHandedOver(before, odd, emptySet(), "moved naming no setting of the effect")
    }

    @Test
    fun aSettingWithoutACurveOrWithOneThatIsOffIsAnOrdinaryEdit() {
        val plain = AutomationFixture.project()
        assertEquals(plain.copy(masterVolume = Percent(10)), applied(plain, SetMasterVolume(Percent(10))))
        val off = plain.withAutomation(volume1, curve(point(0.0, -6f), on = false))
        val after = applied(off, SetGain(track1, GainDb(-9f)))
        assertSame(off.automation(volume1), after.automation(volume1))
        assertEquals(off, applied(off, SetGain(track1, GainDb.Unity)), "nothing changed")
    }

    @Test
    fun twoHundredRandomChangesByHandAlwaysLeaveTheChangedSettingsOff() {
        val random = Random(20261222)
        val start = automated()
        val knobs = start.automatedTargets.filterIsInstance<AutomationTarget.EffectKnob>().groupBy { it.rack to it.effect }
        repeat(200) { round ->
            val before = start
            val changed: Set<AutomationTarget>
            val edit: ProjectEdit
            when (random.nextInt(8)) {
                0 -> {
                    val track = if (random.nextBoolean()) track1 else track2
                    edit = SetGain(track, GainDb(random.nextInt(-60, 7).toFloat()))
                    changed = setOf(AutomationTarget.TrackVolume(track))
                }
                1 -> {
                    val track = if (random.nextBoolean()) track1 else track2
                    edit = SetPan(track, Pan(random.nextInt(-100, 101)))
                    changed = setOf(AutomationTarget.TrackPan(track))
                }
                2 -> {
                    edit = SetMasterVolume(Percent(random.nextInt(0, 101)))
                    changed = setOf(master)
                }
                else -> {
                    // A knob, a handle (one or two settings of a band), a preset or a reset (any number of settings).
                    val (address, targets) = knobs.entries.elementAt(random.nextInt(knobs.size))
                    val (rack, id) = address
                    val moved = targets.shuffled(random).take(random.nextInt(1, targets.size + 1))
                    val current = assertNotNull(before.rack(rack)).chain.first { it.id == id }
                    var settings = current.settings
                    for (target in moved) {
                        val setting = checkNotNull(target.key.settingOf(checkNotNull(current.type)))
                        // Now and then the value stays the stored one: a double tap to a default that is stored already.
                        if (random.nextInt(4) != 0) settings = setting.withValue(settings, setting.valueOf(random.nextFloat()))
                    }
                    val keys = moved.map { it.key }.toPersistentSet()
                    edit = if (random.nextBoolean()) AdjustEffect(rack, id, settings, keys) else SetEffectSettings(rack, id, settings, keys)
                    changed = moved.toSet()
                }
            }
            val after = applied(before, edit)
            assertHandedOver(before, after, changed, "round $round: $edit")
            // One undo restores the value and the switch together: the step is one snapshot.
            val history = EditHistory.start(before).push(after)
            assertSame(before, history.undo().present)
            for (target in changed) assertTrue(assertNotNull(history.undo().present.automation(target)).on, "round $round")
            assertSame(after, history.undo().redo().present)
        }
    }

    @Test
    fun theMastersKnobsHandOverAsATracksDo() {
        val before = automated()
        val mix = knob(reverb, "mix", rack = RackTarget.Master)
        val tone = knob(drive, "tone", rack = RackTarget.Master)
        val time = knob(delay, "timeMs", rack = RackTarget.Track(track2))
        val reverbSettings = checkNotNull(mix.key.settingOf(checkNotNull(effect(before, mix).type))).withValue(effect(before, mix).settings, 0.9f)
        assertHandedOver(before, applied(before, AdjustEffect(RackTarget.Master, reverb, reverbSettings, persistentSetOf(mix.key))), setOf(mix), "the master's reverb")
        assertHandedOver(before, applied(before, SetEffectSettings(RackTarget.Master, drive, effect(before, tone).settings, persistentSetOf(tone.key))), setOf(tone), "the master's distortion")
        assertHandedOver(before, applied(before, SetEffectSettings(RackTarget.Track(track2), delay, effect(before, time).settings, persistentSetOf(time.key))), setOf(time), "a delay's time while it follows the tempo")
    }
}
