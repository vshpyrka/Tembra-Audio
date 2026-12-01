package audio.tembra.core.effects

import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.IdGenerator
import kotlinx.collections.immutable.persistentListOf
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A rack: at most eight effects in order behind one switch (feature 013, spec FR-009, FR-013; data-model.md §1). */
class EffectRackTest {

    private fun effect(n: Int, on: Boolean = true, settings: EffectSettings = CompressorSettings()): Effect = Effect(EffectId("effect-$n"), on, settings)

    private val unknown = UnknownEffectSettings("limiter", JsonObject(mapOf("id" to JsonPrimitive("effect-9"), "type" to JsonPrimitive("limiter"))))

    @Test
    fun theEmptyRackIsOnAndHoldsNothing() {
        assertTrue(EffectRack.Empty.on)
        assertTrue(EffectRack.Empty.chain.isEmpty())
        assertEquals(EffectRack.Empty, EffectRack())
        assertEquals(0, EffectRack.Empty.sounding)
    }

    @Test
    fun aRackHoldsEight() {
        assertEquals(8, EffectRack.MAX)
    }

    @Test
    fun soundingCountsTheEffectsThatAreOn() {
        val rack = EffectRack(chain = persistentListOf(effect(1), effect(2, on = false), effect(3, settings = ReverbSettings()), effect(4, on = false)))
        assertEquals(2, rack.sounding)
        assertEquals(4, rack.chain.size)
    }

    @Test
    fun nothingSoundsWhileTheRackIsOff() {
        val rack = EffectRack(on = false, chain = persistentListOf(effect(1), effect(2)))
        assertEquals(0, rack.sounding)
        // The rack's switch leaves each effect's own switch alone (spec FR-013).
        assertTrue(rack.chain.all { it.on })
        assertEquals(2, rack.copy(on = true).sounding)
    }

    @Test
    fun anEffectOfAnUnknownTypeNeverSounds() {
        val rack = EffectRack(chain = persistentListOf(effect(1), effect(9, settings = unknown)))
        assertEquals(1, rack.sounding)
    }

    @Test
    fun anEffectIsOnByDefaultAndItsTypeIsItsSettings() {
        val fresh = Effect(id = EffectId("effect-1"), settings = DelaySettings())
        assertTrue(fresh.on)
        assertEquals(EffectType.Delay, fresh.type)
        assertEquals(EffectType.Distortion, effect(1, settings = DistortionSettings()).type)
        assertEquals(EffectType.ParametricEq, effect(1, settings = EqSettings()).type)
        assertNull(effect(9, settings = unknown).type)
    }

    @Test
    fun freshEffectIdsAreDistinctUuids() {
        val ids = List(64) { IdGenerator.effectId() }
        assertEquals(64, ids.toSet().size)
        assertTrue(ids.all { it.value.length == 36 && it.value.count { char -> char == '-' } == 4 })
    }

    @Test
    fun anUnknownEffectHasNoValuesForTheEngineAndIsAlwaysAsItWasRead() {
        assertNull(unknown.type)
        assertEquals(0, unknown.values(TimeSignature.FourFour).size)
        assertSame(unknown, unknown.clamped())
        assertTrue(unknown.inRange)
        assertEquals("limiter", unknown.wireType)
        assertFalse(unknown.raw.isEmpty())
    }

    @Test
    fun theTypesCarryTheirWireNamesAndTheAbisKinds() {
        assertEquals(listOf(EffectType.Distortion, EffectType.ParametricEq, EffectType.Compressor, EffectType.Reverb, EffectType.Delay), EffectType.entries.toList())
        assertEquals(listOf("distortion", "eq", "compressor", "reverb", "delay"), EffectType.entries.map { it.wire })
        assertEquals(listOf(1, 2, 3, 4, 5), EffectType.entries.map { it.kind })
        for (type in EffectType.entries) assertEquals(type, EffectType.fromWire(type.wire))
        assertNull(EffectType.fromWire("limiter"))
        assertNull(EffectType.fromWire("Distortion"))
    }

    @Test
    fun theTypesNameTheirParametersInTheAbisOrder() {
        assertEquals(listOf("character", "drive", "tone", "mix", "output"), EffectType.Distortion.parameters)
        assertEquals(listOf("on", "type", "frequency", "gain", "width", "slope"), EffectType.ParametricEq.parameters)
        assertEquals(listOf("threshold", "ratio", "attack", "release", "knee", "makeup"), EffectType.Compressor.parameters)
        assertEquals(listOf("decay", "preDelay", "damping", "mix"), EffectType.Reverb.parameters)
        assertEquals(listOf("sync", "timeMs", "note", "feedback", "damping", "pingPong", "mix"), EffectType.Delay.parameters)
        // An equaliser's six repeat for each of its four bands.
        assertEquals("on", EffectType.ParametricEq.parameterAt(0))
        assertEquals("gain", EffectType.ParametricEq.parameterAt(6 * 2 + 3))
        assertEquals("slope", EffectType.ParametricEq.parameterAt(23))
        assertEquals("note", EffectType.Delay.parameterAt(2))
        for (type in EffectType.entries) {
            val count = EffectSettings.defaultOf(type).values(TimeSignature.FourFour).size
            assertEquals(0, count % type.parameters.size, type.wire)
        }
    }
}
