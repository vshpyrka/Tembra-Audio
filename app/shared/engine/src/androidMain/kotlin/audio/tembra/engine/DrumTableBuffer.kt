package audio.tembra.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer

/**
 * One direct `ByteBuffer` laid out as the C `tembra_drum_table` struct (contracts/engine-c-abi-v12.md), reused by every
 * [NativeAudioEngine.setDrums] so a table crosses JNI in one call, as [ArrangementBuffer] does for the arrangement.
 * Layout (natural alignment; ABI revision 12): `version` at 0, `clip_count` at 4, `steps_per_bar` at 8, a reserved
 * word at 12, `double beats_per_step` at 16; 64 `tembra_drum_track` from 24 (`uint32 is_drum`, `token`, `kit`,
 * `swing`, `audible_mask`, then eight `float` gains; 52 bytes each); 256 `tembra_pattern_clip` from 3 352 (`double
 * start_beats`, `length_beats`, `offset_beats`, `uint32 track`, `bars`, then `uint16 steps[4][20]`; 192 bytes each);
 * 52 504 bytes in all. The engine's own `static_assert`s hold the struct to these figures.
 */
internal class DrumTableBuffer {
    val buffer: ByteBuffer = ByteBuffer.allocateDirect(SIZE).order(ByteOrder.nativeOrder())

    /** The same memory as 16-bit words, for one bulk copy of a clip's steps. */
    private val words: ShortBuffer = buffer.asShortBuffer()

    /**
     * Writes [table] into the buffer. Every track entry is written, since a track that was a drum track in the last
     * table may be none in this one; the clip count bounds the clips the engine reads, the rest is left as it is.
     */
    fun fill(table: DrumTable) {
        buffer.putInt(VERSION_OFFSET, table.version)
        buffer.putInt(CLIP_COUNT_OFFSET, table.clips.size)
        buffer.putInt(STEPS_PER_BAR_OFFSET, table.stepsPerBar)
        buffer.putInt(RESERVED_OFFSET, 0)
        buffer.putDouble(BEATS_PER_STEP_OFFSET, table.beatsPerStep)
        for (index in 0 until DrumsAudio.MAX_TRACKS) buffer.putInt(TRACKS_OFFSET + index * TRACK_SIZE, 0)
        for (track in table.tracks) {
            val at = TRACKS_OFFSET + track.index * TRACK_SIZE
            buffer.putInt(at, 1)
            buffer.putInt(at + 4, track.token)
            buffer.putInt(at + 8, track.kit)
            buffer.putInt(at + 12, track.swing)
            buffer.putInt(at + 16, track.audibleMask)
            for (sound in 0 until DrumsAudio.SOUNDS) buffer.putFloat(at + TRACK_GAINS_OFFSET + sound * Float.SIZE_BYTES, track.gains[sound])
        }
        table.clips.forEachIndexed { index, clip ->
            val at = CLIPS_OFFSET + index * CLIP_SIZE
            buffer.putDouble(at, clip.startBeats)
            buffer.putDouble(at + 8, clip.lengthBeats)
            buffer.putDouble(at + 16, clip.offsetBeats)
            buffer.putInt(at + 24, clip.track)
            buffer.putInt(at + 28, clip.bars)
            words.position((at + CLIP_STEPS_OFFSET) / Short.SIZE_BYTES)
            words.put(clip.steps)
        }
    }

    companion object {
        const val VERSION_OFFSET = 0
        const val CLIP_COUNT_OFFSET = 4
        const val STEPS_PER_BAR_OFFSET = 8
        const val RESERVED_OFFSET = 12
        const val BEATS_PER_STEP_OFFSET = 16
        const val TRACKS_OFFSET = 24
        const val TRACK_SIZE = 52
        const val TRACK_GAINS_OFFSET = 20
        const val CLIP_SIZE = 192
        const val CLIP_STEPS_OFFSET = 32
        const val CLIPS_OFFSET = TRACKS_OFFSET + DrumsAudio.MAX_TRACKS * TRACK_SIZE
        const val SIZE = CLIPS_OFFSET + DrumsAudio.MAX_CLIPS * CLIP_SIZE
    }
}
