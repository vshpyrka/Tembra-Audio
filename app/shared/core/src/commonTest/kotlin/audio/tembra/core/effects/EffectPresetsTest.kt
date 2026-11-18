package audio.tembra.core.effects

import audio.tembra.core.metronome.TimeSignature
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The built-in presets (feature 013, spec FR-061, FR-062; contracts/effect-dsp.md "Presets"): "Default" first, then
 * the names of FR-061 in its order, each with the contract's values in the ABI's parameter order.
 */
class EffectPresetsTest {

    private val four = TimeSignature.FourFour

    private fun values(type: EffectType, name: String): FloatArray = EffectPresets.of(type).first { it.name == name }.settings.values(four)

    @Test
    fun everyTypeListsDefaultFirstThenTheNamesOfTheSpecInItsOrder() {
        assertEquals(listOf("Default", "Warm Tube", "Tape Glue", "Crunch", "Hard Clip"), EffectPresets.of(EffectType.Distortion).map { it.name })
        assertEquals(listOf("Default", "Vocal Presence", "Guitar Cut", "Bass Boost", "Low Cut", "Air"), EffectPresets.of(EffectType.ParametricEq).map { it.name })
        assertEquals(listOf("Default", "Gentle Glue", "Vocal Leveller", "Punchy", "Limit Peaks"), EffectPresets.of(EffectType.Compressor).map { it.name })
        assertEquals(listOf("Default", "Small Room", "Plate", "Large Hall", "Dreamy Space"), EffectPresets.of(EffectType.Reverb).map { it.name })
        assertEquals(listOf("Default", "Slapback", "Quarter Echo", "Dotted Eighth", "Ping-Pong"), EffectPresets.of(EffectType.Delay).map { it.name })
        assertEquals("Default", EffectPresets.DEFAULT)
    }

    @Test
    fun defaultIsANewEffectsSettings() {
        for (type in EffectType.entries) assertEquals(EffectSettings.defaultOf(type), EffectPresets.of(type).first().settings, type.wire)
    }

    @Test
    fun everyPresetIsOfItsTypeAndInsideTheRanges() {
        for (type in EffectType.entries) {
            for (preset in EffectPresets.of(type)) {
                assertEquals(type, preset.settings.type, preset.name)
                assertTrue(preset.settings.inRange, preset.name)
            }
        }
    }

    @Test
    fun everyPresetDiffersFromDefaultAndFromEveryOther() {
        for (type in EffectType.entries) {
            val presets = EffectPresets.of(type)
            for (preset in presets.drop(1)) assertNotEquals(presets.first().settings, preset.settings, preset.name)
            assertEquals(presets.size, presets.map { it.settings }.toSet().size, type.wire)
            assertEquals(presets.size, presets.map { it.name }.toSet().size, type.wire)
        }
    }

    @Test
    fun nameOfReadsThePresetWhoseValuesTheSettingsHold() {
        for (type in EffectType.entries) {
            assertEquals("Default", EffectPresets.nameOf(EffectSettings.defaultOf(type)), type.wire)
            for (preset in EffectPresets.of(type)) assertEquals(preset.name, EffectPresets.nameOf(preset.settings), preset.name)
        }
        assertEquals("Plate", EffectPresets.nameOf(ReverbSettings(decaySeconds = 2.4f, preDelayMs = 35f, damping = 0.45f, mix = 0.38f)))
    }

    @Test
    fun nameOfAnythingElseIsNull() {
        assertNull(EffectPresets.nameOf(DistortionSettings(drive = 0.36f)))
        assertNull(EffectPresets.nameOf(EqSettings().withBand(2) { it.copy(gainDb = 0.5f) }))
        assertNull(EffectPresets.nameOf(CompressorSettings(ratio = 4.5f)))
        assertNull(EffectPresets.nameOf(ReverbSettings(mix = 0.26f)))
        assertNull(EffectPresets.nameOf(DelaySettings(pingPong = true)))
        assertNull(EffectPresets.nameOf(UnknownEffectSettings("limiter", JsonObject(emptyMap()))))
    }

    /**
     * The oracle's preset tables, which the engine's renders are driven by as well (contracts/effect-dsp.md "The oracle
     * and the fixtures": every preset equals the oracle's table). A delay's note value is written there in quarter
     * notes, which are the beats of 4/4.
     */
    @Test
    fun everyPresetHoldsTheValuesOfTheOraclesTable() {
        for (type in EffectType.entries) {
            val rows = when (type) {
                EffectType.Distortion -> EffectFixtures.distortionPresets
                EffectType.ParametricEq -> EffectFixtures.eqPresets
                EffectType.Compressor -> EffectFixtures.compressorPresets
                EffectType.Reverb -> EffectFixtures.reverbPresets
                EffectType.Delay -> EffectFixtures.delayPresets
            }
            val presets = EffectPresets.of(type)
            assertEquals(rows.map { it.name }, presets.map { it.name }, type.wire)
            for ((index, row) in rows.withIndex()) {
                assertContentEquals(row.values, presets[index].settings.values(four), "${type.wire}: ${row.name}")
            }
        }
    }

    // --- The values of contracts/effect-dsp.md "Presets", in the ABI's parameter order ------------------------------

    @Test
    fun theDistortionPresetsHoldTheContractsValues() {
        // character (0 Tube, 1 Tape, 2 Clip), drive, tone, mix, output
        assertContentEquals(floatArrayOf(0f, 0.25f, 5000f, 0.8f, 0f), values(EffectType.Distortion, "Warm Tube"))
        assertContentEquals(floatArrayOf(1f, 0.2f, 12_000f, 1f, 0f), values(EffectType.Distortion, "Tape Glue"))
        assertContentEquals(floatArrayOf(0f, 0.6f, 6500f, 1f, -2f), values(EffectType.Distortion, "Crunch"))
        assertContentEquals(floatArrayOf(2f, 0.75f, 9000f, 1f, -3f), values(EffectType.Distortion, "Hard Clip"))
    }

    @Test
    fun theEqualiserPresetsHoldTheContractsValues() {
        // per band: on, type (0 Low cut, 1 Low shelf, 2 Bell, 3 Notch, 4 High shelf, 5 High cut), frequency, gain, width, slope
        assertContentEquals(
            floatArrayOf(
                1f, 0f, 90f, 0f, 1f, 0f,
                1f, 2f, 300f, -2.5f, 1.2f, 0f,
                1f, 2f, 3500f, 3.5f, 1f, 0f,
                1f, 4f, 10_000f, 2f, 1f, 0f,
            ),
            values(EffectType.ParametricEq, "Vocal Presence"),
        )
        assertContentEquals(
            floatArrayOf(
                1f, 0f, 80f, 0f, 1f, 1f,
                1f, 2f, 450f, -3f, 1.4f, 0f,
                1f, 2f, 3200f, 4f, 1f, 0f,
                1f, 4f, 10_000f, 1.5f, 1f, 0f,
            ),
            values(EffectType.ParametricEq, "Guitar Cut"),
        )
        assertContentEquals(
            floatArrayOf(
                1f, 1f, 90f, 6f, 1f, 0f,
                1f, 2f, 250f, -2f, 1f, 0f,
                1f, 2f, 2500f, 0f, 1f, 0f,
                1f, 4f, 8000f, 0f, 1f, 0f,
            ),
            values(EffectType.ParametricEq, "Bass Boost"),
        )
        assertContentEquals(
            floatArrayOf(
                1f, 0f, 80f, 0f, 1f, 1f,
                1f, 2f, 400f, 0f, 1f, 0f,
                1f, 2f, 2500f, 0f, 1f, 0f,
                1f, 4f, 8000f, 0f, 1f, 0f,
            ),
            values(EffectType.ParametricEq, "Low Cut"),
        )
        assertContentEquals(
            floatArrayOf(
                1f, 1f, 100f, 0f, 1f, 0f,
                1f, 2f, 400f, 0f, 1f, 0f,
                1f, 2f, 5000f, 1.5f, 0.7f, 0f,
                1f, 4f, 12_000f, 5f, 1f, 0f,
            ),
            values(EffectType.ParametricEq, "Air"),
        )
    }

    @Test
    fun theCompressorPresetsHoldTheContractsValues() {
        // threshold, ratio, attack, release, knee, make-up
        assertContentEquals(floatArrayOf(-20f, 2f, 30f, 250f, 12f, 2f), values(EffectType.Compressor, "Gentle Glue"))
        assertContentEquals(floatArrayOf(-24f, 3f, 5f, 120f, 8f, 5f), values(EffectType.Compressor, "Vocal Leveller"))
        assertContentEquals(floatArrayOf(-18f, 5f, 30f, 80f, 3f, 4f), values(EffectType.Compressor, "Punchy"))
        assertContentEquals(floatArrayOf(-6f, 20f, 0.5f, 60f, 0f, 0f), values(EffectType.Compressor, "Limit Peaks"))
    }

    @Test
    fun theReverbPresetsHoldTheContractsValues() {
        // decay, pre-delay, damping, mix
        assertContentEquals(floatArrayOf(0.5f, 5f, 0.55f, 0.18f), values(EffectType.Reverb, "Small Room"))
        assertContentEquals(floatArrayOf(2.4f, 35f, 0.45f, 0.38f), values(EffectType.Reverb, "Plate"))
        assertContentEquals(floatArrayOf(4.5f, 40f, 0.35f, 0.3f), values(EffectType.Reverb, "Large Hall"))
        assertContentEquals(floatArrayOf(8f, 80f, 0.15f, 0.5f), values(EffectType.Reverb, "Dreamy Space"))
    }

    @Test
    fun theDelayPresetsHoldTheContractsValues() {
        // sync, time (free, ms), time (in time, beats of 4/4), feedback, damping, ping-pong, mix
        assertContentEquals(floatArrayOf(0f, 110f, 1f, 0f, 0.2f, 0f, 0.35f), values(EffectType.Delay, "Slapback"))
        assertContentEquals(floatArrayOf(1f, 350f, 1f, 0.55f, 0.4f, 0f, 0.25f), values(EffectType.Delay, "Quarter Echo"))
        assertContentEquals(floatArrayOf(1f, 350f, 0.75f, 0.4f, 0.3f, 0f, 0.3f), values(EffectType.Delay, "Dotted Eighth"))
        assertContentEquals(floatArrayOf(1f, 350f, 0.5f, 0.45f, 0.25f, 1f, 0.35f), values(EffectType.Delay, "Ping-Pong"))
    }
}
