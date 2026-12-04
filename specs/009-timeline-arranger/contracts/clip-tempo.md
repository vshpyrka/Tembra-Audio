# Contract: clips follow the project tempo (iteration D2, 2026-12-04)

Amends FR-027, FR-036 and the edge case "a tempo change makes clips overlap" of `../spec.md`.
Constitution v1.3.7 pulls this part of "loops and speed" forward. This file wins over older text
in this folder where they disagree.

## Behaviour

1. Every clip has a **clip tempo**: the project tempo at which its audio plays at its own speed. It
   is the project's tempo when the clip is created (import, recording, demo).
2. Every clip has a **Follow tempo** switch, on by default. On: the clip keeps its length in beats
   at every project tempo, and its audio is time-stretched with the pitch kept. Off: the clip keeps
   its start in beats and its own speed, as every clip did before; only such clips can overlap
   after a tempo change, and the later start is heard.
3. The switch is a checked row "Follow tempo" in the clip's context menu, between Split and Delete,
   with no new visual design. It is one undo step and is disabled while a take runs. Turning it off
   and on again restores the clip exactly: the clip tempo is never changed by the switch.
4. A tempo change keeps the **playhead on its beat**, playing or stopped.
5. When the project tempo equals the clip tempo the audio is bit-identical to the source (no
   stretching runs).

## Domain (`:shared:core`)

```kotlin
data class Clip(id, assetId, startBeats, offsetFrames, lengthFrames, name,
    @SerialName("tempo") val tempo: Tempo,                   // TempoSerializer
    @SerialName("followsTempo") val followsTempo: Boolean = true)

/** The tempo the clip's audio is measured at: its own while it follows, the project's otherwise. */
fun Project.clipTempoMap(clip: Clip): TempoMap
data class SetFollowsTempo(val clipId: ClipId, val follows: Boolean) : ProjectEdit
fun ClipTemplate.toClip(id, startBeats, tempo: Tempo): Clip
```

- `clipLengthBeats(clip) = clipTempoMap(clip).framesToBeats(lengthFrames, rate)`.
- Every conversion between a position **inside** a clip and frames of its audio uses
  `clipTempoMap(clip)`: split, the parts a take leaves, the card overview, the waveform. Positions
  on the timeline (clip starts, the playhead, seconds shown to the user) keep `project.tempoMap`.
  The 0.01 s split edge is measured in timeline seconds.
- A split's halves and a take's remaining parts keep the clip's `tempo` and `followsTempo`.
- `SetFollowsTempo` on an unknown clip: `UnknownClip`. It may create an overlap (rule 2); it moves nothing.

## Document (`:shared:data`)

`formatVersion` stays 1 (project-document.md rule 7: new fields are optional). Before the typed
decode the codec gives a clip without `tempo`: 124 when its asset is one of the bundled demo loops
(`DemoProject.BUNDLED_ASSET_IDS`), the project's `tempo` otherwise, so an old project sounds as it
did. `followsTempo` absent = true. `tempo` outside 40..240 refuses the document like the project's.

## Engine ABI revision 11

```c
typedef struct tembra_clip_state {   /* 40 bytes */
    uint32_t track; int32_t source; double start_beats; int64_t offset_frames; int64_t length_frames;
    uint32_t tempo_bpm;   /* 40..240: the clip follows the tempo and was made at this one; 0: plays at its own speed */
    uint32_t reserved;    /* 0 */
} tembra_clip_state;
```

- Kotlin: `ClipRender.tempoBpm: Int` (0 when `!followsTempo`), written by `ArrangementBuffer`
  (Android) and `NativeAudioEngine.ios.kt`.
- `speed = project bpm / tempo_bpm` (1 when 0). The stretching (Signalsmith Stretch, MIT) runs on
  the streamer thread and the control thread's prime, never on the callback (Principle I). The
  callback only compares the speed a source was primed for and asks for another prime.
- `tembra_transport_set_tempo` keeps the beat position (rule 4), except while a take or its
  count-in runs (the app refuses tempo changes then).

## Session and UI (`:shared:ui`)

- `ArrangementMapper`: clip ends and source sharing are measured in timeline time
  (`clipEndBeats` through `project.tempoMap`). Two clips continue one source only when they meet in
  time **and** in the audio **and** play at the same speed.
- The same "Follow tempo" row is in the toolbar's overflow menu while a clip is selected, after "Snap": a
  clip's own menu opens on a right-click only, so this is the way on a touchscreen.
- `SetFollowsTempo` pushes the arrangement; it never coalesces.
- While playing, a tempo drag reaches the engine once, 150 ms after the dial's last step: the sound
  plays on at the old tempo until then, and the ruler and the clips follow the dial at once. A pause
  and the start of a take send a waiting tempo first. Stopped, every step is sent at once.

## Performance (constitution, "Every feature instruments itself")

- Section `ENGINE_STRETCH engine engine.stretch` around one stretched prime.
- Journey: `timeline` on both platforms changes the tempo of the demo project to 160 and plays four
  bars. Counter watched: the existing `audio.starvation`. A tempo change while playing adds to it
  (the clips are silent for a moment while they are re-positioned); it must not grow after that.
