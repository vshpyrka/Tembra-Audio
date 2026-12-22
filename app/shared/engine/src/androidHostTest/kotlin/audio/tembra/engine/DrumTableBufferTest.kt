package audio.tembra.engine

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The bytes [DrumTableBuffer] writes, held to the layout of `tembra_drum_table` as contracts/engine-c-abi-v12.md gives
 * it (feature 014): the sizes and offsets the engine's own `static_assert`s hold the struct to. The device test sends
 * the same buffer through the real engine.
 */
class DrumTableBufferTest {

    @Test
    fun theSizesAndOffsetsAreTheStructs() {
        assertEquals(52, DrumTableBuffer.TRACK_SIZE)
        assertEquals(192, DrumTableBuffer.CLIP_SIZE)
        assertEquals(3_352, DrumTableBuffer.CLIPS_OFFSET)
        assertEquals(52_504, DrumTableBuffer.SIZE)
        val buffer = DrumTableBuffer().buffer
        assertEquals(52_504, buffer.capacity())
        assertEquals(ByteOrder.nativeOrder(), buffer.order())
    }

    @Test
    fun aTableIsWrittenFieldByFieldWhereTheStructHasIt() {
        val table = DrumTable(
            version = 9,
            stepsPerBar = 12,
            beatsPerStep = 0.5,
            tracks = listOf(
                DrumTrackRender(index = 2, token = 41, kit = 3, swing = 66, gains = FloatArray(8) { 0.125f * (it + 1) }, audibleMask = 0xA5),
            ),
            clips = listOf(
                PatternClipRender(2, 0.0, 12.0, 0.0, 1, TestDrums.steps(DrumSound.Kick, HitLevel.Normal, 0)),
                PatternClipRender(2, 24.0, 36.0, 6.0, 4, TestDrums.steps(DrumSound.Crash, HitLevel.Accent, 79)),
            ),
        )
        val filled = DrumTableBuffer().apply { fill(table) }.buffer
        assertEquals(9, filled.getInt(0))
        assertEquals(2, filled.getInt(4))
        assertEquals(12, filled.getInt(8))
        assertEquals(0, filled.getInt(12))
        assertEquals(0.5, filled.getDouble(16))

        val track = 24 + 2 * 52
        assertEquals(1, filled.getInt(track), "is_drum")
        assertEquals(41, filled.getInt(track + 4))
        assertEquals(3, filled.getInt(track + 8))
        assertEquals(66, filled.getInt(track + 12))
        assertEquals(0xA5, filled.getInt(track + 16))
        assertEquals(0.125f, filled.getFloat(track + 20))
        assertEquals(1.0f, filled.getFloat(track + 20 + 7 * 4))
        assertEquals(0, filled.getInt(24), "track 0 is no drum track")
        assertEquals(0, filled.getInt(24 + 3 * 52), "nor is track 3: the gains before it did not run over")

        val second = 3_352 + 192
        assertEquals(24.0, filled.getDouble(second))
        assertEquals(36.0, filled.getDouble(second + 8))
        assertEquals(6.0, filled.getDouble(second + 16))
        assertEquals(2, filled.getInt(second + 24))
        assertEquals(4, filled.getInt(second + 28))
        assertEquals(0, filled.getShort(second + 32).toInt(), "bar 0, step 0")
        assertEquals(0xC000, filled.getShort(second + 32 + 79 * 2).toInt() and 0xFFFF, "bar 3, step 19: an accent on the crash")
        assertEquals(2, filled.getShort(3_352 + 32).toInt(), "the first clip's first step: a normal kick")
    }

    @Test
    fun aTrackThatWasADrumTrackInTheLastTableIsNoneInTheNext() {
        val buffer = DrumTableBuffer()
        buffer.fill(DrumTable(1, 16, 0.25, listOf(TestDrums.track(index = 5)), emptyList()))
        assertEquals(1, buffer.buffer.getInt(24 + 5 * 52))
        buffer.fill(DrumTable(2, 16, 0.25, listOf(TestDrums.track(index = 6)), emptyList()))
        assertEquals(0, buffer.buffer.getInt(24 + 5 * 52))
        assertEquals(1, buffer.buffer.getInt(24 + 6 * 52))
    }

    @Test
    fun theLargestTableFits() {
        val filled = DrumTableBuffer().apply { fill(TestDrums.full(version = 3)) }.buffer
        val last = 3_352 + 255 * 192
        assertEquals(63, filled.getInt(last + 24))
        assertEquals(0xFFFF, filled.getShort(last + 32 + 79 * 2).toInt() and 0xFFFF)
        assertEquals(52_504, last + 192)
    }
}
