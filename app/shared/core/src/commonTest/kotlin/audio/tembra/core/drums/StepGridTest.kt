package audio.tembra.core.drums

import audio.tembra.core.metronome.TimeSignature
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** The grid of sixteenth notes a signature gives a bar (data-model §1.6; spec FR-026). */
class StepGridTest {

    private data class Row(val signature: TimeSignature, val beatsPerBar: Int, val stepsPerBeat: Int, val beatsPerStep: Double, val stepsPerBar: Int)

    private val rows = listOf(
        Row(TimeSignature.FourFour, beatsPerBar = 4, stepsPerBeat = 4, beatsPerStep = 0.25, stepsPerBar = 16),
        Row(TimeSignature.ThreeFour, beatsPerBar = 3, stepsPerBeat = 4, beatsPerStep = 0.25, stepsPerBar = 12),
        Row(TimeSignature.TwoFour, beatsPerBar = 2, stepsPerBeat = 4, beatsPerStep = 0.25, stepsPerBar = 8),
        Row(TimeSignature.FiveFour, beatsPerBar = 5, stepsPerBeat = 4, beatsPerStep = 0.25, stepsPerBar = 20),
        Row(TimeSignature.SixEight, beatsPerBar = 6, stepsPerBeat = 2, beatsPerStep = 0.5, stepsPerBar = 12),
        Row(TimeSignature.SevenEight, beatsPerBar = 7, stepsPerBeat = 2, beatsPerStep = 0.5, stepsPerBar = 14),
    )

    @Test
    fun everySignatureHasItsRow() {
        assertEquals(TimeSignature.entries.toSet(), rows.map { it.signature }.toSet())
        for (row in rows) {
            val grid = StepGrid.of(row.signature)
            assertEquals(row.beatsPerBar, grid.beatsPerBar, row.signature.label)
            assertEquals(row.stepsPerBeat, grid.stepsPerBeat, row.signature.label)
            assertEquals(row.beatsPerStep, grid.beatsPerStep, row.signature.label)
            assertEquals(row.stepsPerBar, grid.stepsPerBar, row.signature.label)
        }
    }

    /**
     * One instance per signature: the grid reaches composables from a module without the Compose compiler, so it is
     * compared by instance there, and a new one on every state would keep them from skipping (T163's report).
     */
    @Test
    fun aSignatureAlwaysGivesTheSameGrid() {
        for (signature in TimeSignature.entries) {
            assertSame(StepGrid.of(signature), StepGrid.of(signature), signature.label)
        }
    }

    @Test
    fun noSignatureNeedsMoreStepsThanABarStores() {
        for (signature in TimeSignature.entries) {
            val grid = StepGrid.of(signature)
            assertEquals(true, grid.stepsPerBar <= StepGrid.MAX_STEPS, signature.label)
            assertEquals(0, grid.stepsPerBar % 2, "${signature.label}: swing pairs the steps")
        }
    }

    @Test
    fun anOddStepIsDelayedByAThirdOfAStepAtFullSwing() {
        val grid = StepGrid.of(TimeSignature.FourFour)
        assertEquals(0.0, grid.swingDelay(step = 0, swing = Swing(100)))
        assertEquals(0.25 / 3, grid.swingDelay(step = 1, swing = Swing(100)))
        assertEquals(0.5 * 0.25 / 3, grid.swingDelay(step = 3, swing = Swing(50)))
        assertEquals(0.0, grid.swingDelay(step = 5, swing = Swing.None))
        assertEquals(0.5 / 3, StepGrid.of(TimeSignature.SixEight).swingDelay(step = 11, swing = Swing(100)))
    }

    @Test
    fun theLevelsCycleNormalAccentSoft() {
        assertEquals(HitLevel.Accent, HitLevel.Normal.next())
        assertEquals(HitLevel.Soft, HitLevel.Accent.next())
        assertEquals(HitLevel.Normal, HitLevel.Soft.next())
        assertEquals(listOf(0.251f, 0.631f, 1.0f), HitLevel.entries.map { it.gain })
        assertEquals(listOf(1, 2, 3), HitLevel.entries.map { it.code })
    }

    @Test
    fun theFixedSetsKeepTheirOrderAndWireNames() {
        assertEquals(listOf("kick", "snare", "clap", "closedHat", "openHat", "lowTom", "highTom", "crash"), DrumSound.entries.map { it.wireName })
        assertEquals(listOf("studio", "vintage", "electro", "lofi"), DrumKit.entries.map { it.wireName })
        assertEquals(DrumKit.Vintage, KitRef("vintage").kit)
        assertEquals(null, KitRef("tape").kit)
        assertEquals(DrumKit.Studio, KitRef("tape").playing)
        assertEquals(KitRef("lofi"), KitRef.of(DrumKit.LoFi))
        assertEquals(KitRef("studio"), KitRef.Default)
    }

    @Test
    fun aSwingKnowsItsRange() {
        assertEquals(true, Swing(0).inRange)
        assertEquals(true, Swing(100).inRange)
        assertEquals(false, Swing(101).inRange)
        assertEquals(false, Swing(-1).inRange)
        assertEquals(Swing(100), Swing.clamped(140))
        assertEquals(Swing(0), Swing.clamped(-3))
    }
}
