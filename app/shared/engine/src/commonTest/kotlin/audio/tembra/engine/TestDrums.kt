package audio.tembra.engine

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel

/**
 * The drum tables the device and simulator tests send through the real engine (feature 014): written out from the
 * engine's contract, since these tests prove the binding, not the session's mapper.
 */
internal object TestDrums {
    /** A table of sixteen steps a bar in 4/4 (a sixteenth is a quarter of a beat). */
    const val STEPS_PER_BAR = 16
    const val BEATS_PER_STEP = 0.25

    /** A clip's words with [sound] at [level] at each of [steps] (bar × 20 + step), packed as the engine reads them: two bits a sound. */
    fun steps(sound: DrumSound, level: HitLevel, vararg steps: Int): ShortArray = ShortArray(DrumsAudio.STEP_WORDS).also { words ->
        for (step in steps) words[step] = (level.code shl (2 * sound.ordinal)).toShort()
    }

    /** A drum track at arrangement index [index], every sound at unity gain and heard. */
    fun track(index: Int = 0, kit: Int = 0) =
        DrumTrackRender(index = index, token = index + 1, kit = kit, swing = 0, gains = FloatArray(DrumsAudio.SOUNDS) { 1f }, audibleMask = 0xFF)

    /** One drum track at index 0 with one clip of one bar from beat 0, four bars long, holding [steps]. */
    fun oneClip(version: Int, steps: ShortArray): DrumTable = DrumTable(
        version = version,
        stepsPerBar = STEPS_PER_BAR,
        beatsPerStep = BEATS_PER_STEP,
        tracks = listOf(track()),
        clips = listOf(PatternClipRender(track = 0, startBeats = 0.0, lengthBeats = 16.0, offsetBeats = 0.0, bars = 1, steps = steps)),
    )

    /** The largest table the struct holds: 64 drum tracks and 256 clips of four bars, the last on the last track. */
    fun full(version: Int): DrumTable = DrumTable(
        version = version,
        stepsPerBar = DrumsAudio.MAX_STEPS,
        beatsPerStep = 0.5,
        tracks = List(DrumsAudio.MAX_TRACKS) { track(index = it, kit = it % DrumsAudio.KITS) },
        clips = List(DrumsAudio.MAX_CLIPS) { clip ->
            PatternClipRender(
                track = clip % DrumsAudio.MAX_TRACKS,
                startBeats = (clip / DrumsAudio.MAX_TRACKS) * 40.0,
                lengthBeats = 40.0,
                offsetBeats = 10.0,
                bars = DrumsAudio.MAX_BARS,
                steps = ShortArray(DrumsAudio.STEP_WORDS) { 0xFFFF.toShort() },
            )
        },
    )
}
