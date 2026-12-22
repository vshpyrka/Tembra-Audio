# Contract: engine C ABI revision 12 — drums, pad taps and the repeat

Revision 12 of `engine/include/tembra_engine.h` (`TEMBRA_ENGINE_ABI_VERSION 12u`; the header
stands at 11). Nothing of revision 11 changes its signature or its behaviour: with no drum table
and no repeat rule the engine renders bit for bit as it did. Spec FR-016, FR-026, FR-041,
FR-045 to FR-057; research R1, R6 to R8, R10 to R13. What the drums sound like and how exact
they are: [drum-sounds-and-timing.md](drum-sounds-and-timing.md).

## Constants and functions added

```c
#define TEMBRA_DRUM_SOUNDS      8u    /* kick, snare, clap, closed hat, open hat, low tom, high tom, crash */
#define TEMBRA_DRUM_KITS        4u    /* studio, vintage, electro, lo-fi */
#define TEMBRA_DRUM_MAX_CLIPS 256u
#define TEMBRA_DRUM_MAX_BARS    4u
#define TEMBRA_DRUM_MAX_STEPS  20u
#define TEMBRA_DRUM_SOFT 1u           /* NORMAL 2u, ACCENT 3u; 0 is an empty step */

int32_t tembra_drum_sound_load(uint32_t kit, uint32_t sound, const uint8_t* wav, uint32_t length);
int32_t tembra_transport_set_drums(const tembra_drum_table* table, uint32_t with_next_arrangement);  /* NULL removes the drums */
int32_t tembra_drum_trigger(uint32_t track, uint32_t sound, uint32_t level);
int32_t tembra_transport_set_repeat(const tembra_repeat_rule* rule, uint32_t at_span_end);  /* NULL clears */
void    tembra_drums_read(tembra_drum_state* out);
```

| Function | Thread and bound | Rules |
|---|---|---|
| `tembra_drum_sound_load` | any host thread, never the callback; takes the engine's `samples_` mutex; decodes with `WavDecoder`, resamples to 48 kHz with `SoundResampler` when the file is at another rate, allocates once | `kit < 4`, `sound < 8` (`TEMBRA_ERR_ARGUMENT`, as is a null `wav` with a length); a file that `WavDecoder` does not read (it reads 16-, 24- and 32-bit PCM and float WAV), is empty (`length` 0) or is longer than 6 s at its own rate is `TEMBRA_ERR_DECODE`. Allowed in every state. A slot is filled once: a second load of a filled slot is `TEMBRA_OK` and changes nothing, so a pointer the callback holds stays valid for the engine's life. The slot holds the sound at 48 kHz. A transport that opens at another rate gets a set of the loaded sounds at its rate, resampled once with `SoundResampler` by the host thread that opens it (as a custom click sample is) and kept beside the first for the engine's life; a sound loaded while such a transport is open joins both sets |
| `tembra_transport_set_drums` | any host thread; takes `commands_`; copies 52 504 bytes into the table's triple buffer and publishes; no allocation | `TEMBRA_ERR_STATE` outside the transport state. `TEMBRA_ERR_ARGUMENT`, with nothing published, when `clip_count > 256`, a clip's `track ≥ 64` or names a track that is not `is_drum`, `bars` is not 1, 2 or 4, `steps_per_bar` is 0 or above 20, `beats_per_step` is not a positive finite number, a drum track's `kit ≥ 4`, a `swing > 100`, or a gain is not a number or outside 0…2. What a track that is not `is_drum` holds is not looked at, nor a clip's start, length and offset (the scheduler yields nothing for beats that are not numbers). The state is checked before the arguments. Without `with_next_arrangement` the callback applies the table at its next block; with it, in the block in which it takes the arrangement published by the next `tembra_transport_set_arrangement`, never earlier (rule 1) |
| `tembra_drum_trigger` | any host thread; a host mutex of a few instructions on the producer side, then one push into an SPSC fifo of 64; never blocks the callback | `track < 64`, `sound < 8`, `level` 1…3 (`TEMBRA_ERR_ARGUMENT`); `TEMBRA_ERR_STATE` outside the transport state; a full fifo is `TEMBRA_ERR_STATE` and the tap is dropped. The arguments are checked before the state. The voice starts at the first frame of the next block, playing or stopped |
| `tembra_transport_set_repeat` | any host thread; takes `commands_`; publishes 40 bytes through a triple buffer and wakes the streamer | `TEMBRA_ERR_STATE` outside the transport state and while a take or a count-in runs; `TEMBRA_ERR_ARGUMENT` when `clip_end_beats ≤ clip_start_beats`, `period_beats < 1`, `offset_beats` is outside `[0, period_beats)` or a value is not finite. While the transport plays and the current rule is armed for the span at the playhead, the new one is held as pending and takes over when its heads are ready: in a block prologue with no jump when it has a span at the playhead and `at_span_end` is 0, otherwise at the armed rule's next span end by a jump to its clip's start (rule 16). In every other state the rule takes effect at once and is armed by rule 15. NULL clears the rule, and a pending one, at once |
| `tembra_drums_read` | any thread; a seqlock copy of 32 bytes; never blocks the callback | zeros while the transport is closed |

Closing the transport clears the table, the rule and every voice; the kits stay. A new
transport starts without drums (the session pushes them again).

## Structs added

```c
typedef struct tembra_drum_track {      /* 52 bytes */
    uint32_t is_drum;        /* 1: the track at this index plays the kit */
    uint32_t token;          /* the track's identity; a change at an index releases its voices */
    uint32_t kit;            /* 0…3 */
    uint32_t swing;          /* 0…100 */
    uint32_t audible_mask;   /* bit n: sound n is neither muted nor silenced by a solo */
    float    gains[8];       /* linear, 0…2 (silence … +6 dB) */
} tembra_drum_track;

typedef struct tembra_pattern_clip {    /* 192 bytes */
    double   start_beats;
    double   length_beats;
    double   offset_beats;   /* into the pattern: whole bars, sent in beats */
    uint32_t track;          /* 0…63 */
    uint32_t bars;           /* 1, 2 or 4 */
    uint16_t steps[4][20];   /* [bar][step]; bits 2n, 2n+1: the level of sound n */
} tembra_pattern_clip;

typedef struct tembra_drum_table {      /* 52 504 bytes */
    uint32_t version;        /* the host's counter; acknowledged in tembra_drum_state */
    uint32_t clip_count;     /* 0…256 */
    uint32_t steps_per_bar;  /* 8…20 */
    uint32_t _reserved;      /* 0 */
    double   beats_per_step; /* 0.25 or 0.5 */
    tembra_drum_track   tracks[64];
    tembra_pattern_clip clips[256];
} tembra_drum_table;

typedef struct tembra_repeat_rule {     /* 32 bytes */
    double clip_start_beats;
    double clip_end_beats;
    double period_beats;     /* the pattern's length */
    double offset_beats;     /* the clip's offset into the pattern */
} tembra_repeat_rule;

typedef struct tembra_drum_state {      /* 32 bytes */
    uint32_t table_version;    /* the version of the table the last block rendered with */
    uint32_t triggers_served;  /* taps started since the transport opened */
    uint32_t repeat_armed;     /* 1 while the next span end will wrap */
    uint32_t passes;           /* wraps made since the rule was set */
    double   span_start_beats; /* the span the playhead is in; 0, 0 when it is in none */
    double   span_end_beats;
} tembra_drum_state;
```

`tembra_audio_health` grows from 64 to 72 bytes: `late_hits` takes the free word at offset 60,
`inexact_passages` (offset 64) and `drum_voices_max` (offset 68) follow. The first 60 bytes are
unchanged.

## Engine structures behind the ABI

| Structure | Where | Rule |
|---|---|---|
| `DrumTable` | `src/drums/drum_table.h` | The ABI struct with the arrangement serial in its reserved word; the renderer keeps the applied copy |
| `DrumKits` | `src/drums/drum_kits.{h,cpp}`, host | 32 slots of mono float PCM at 48 kHz, filled once, and one further set for every other rate a transport has opened at, built once; nothing is freed while the engine lives; the callback reads the set of its stream's rate through `const float*` and a length |
| `DrumScheduler` | `src/drums/drum_scheduler.{h,cpp}`, callback | From a table, a tempo map and a segment `[a, b)`: at most 32 `DrumEvent { uint32_t offset; uint8_t sound, level; }` per track, ordered by offset. Its translation unit is compiled with `-ffp-contract=off` |
| `DrumVoices` | `src/drums/drum_voices.{h,cpp}`, callback; one per track, preallocated for 64 | 16 voices: per sound one sounding and one releasing; per sound a gain ramp and an audible ramp of 10 ms |
| `DrumTriggers` | `src/drums/drum_triggers.h` | `SpscFifo` of 64 commands of 12 bytes |
| `RepeatSpan` | `src/transport/repeat_span.h`, pure | The span for a rule and a beat; used by the callback and by the heads' builder, so both agree |
| `RepeatHeads` | `src/transport/repeat_heads.{h,cpp}` | Built on the streamer thread for one span start; immutable; an entry per source handle: the source's serial, its frame at `S`, its speed and up to `kFifoFrames` frames; handed over through a fifo of pointers and given back by the callback, through a second fifo, in the block in which nothing of the renderer's names it any more (the armed heads, a pending rule's, the ones the sources still read from), then freed by the builder on the streamer thread; at most `RepeatExchange::kMaxAlive` (8) exist at a time. `ClipSource` gains the serial, a number given when the source is opened and never used again (a handle is, after a close). `kRepeatGraceFrames` = 9 600 (200 ms at 48 kHz); `kRepeatMinSpanFrames` = 480 (the two fades of rule 14) |

The real-time files (`drum_scheduler.cpp`, `drum_voices.cpp`, the headers they include and
`repeat_span.h`) join `TEMBRA_RT_SOURCES`; `drums_abi.cpp` and `drum_kits.cpp` do not.

## Renderer rules

1. **The table.** The callback takes the newest table in the block prologue, after the
   arrangement and the tempo, and writes its `version` into the drum state when the block is
   done. The engine stamps every table with the serial of the arrangement it belongs to (the
   current one, or the next for `with_next_arrangement`); the callback applies a table only when
   the arrangement it renders has that serial or a later one, and renders with its own copy of
   the last applied table until then (one copy of 52 504 bytes in a block that applies a table).
   So an added, moved or deleted track never meets, even for one block, a table that names the
   old indices. A track index whose `token` differs from the one its voices hold releases those
   voices (3 ms) and takes the new token; an index that holds no drum track any more ends its
   voices with the table, as a clip that an arrangement no longer holds ends with the
   arrangement, and so do the voices of an index beyond the arrangement's tracks. A paired table
   whose arrangement never comes is never applied: the next table takes its place. `version` 0
   is what the state reads while no table was applied, so the host numbers its tables from 1.
2. **A drum track's source.** In `renderSegment` a track with `is_drum` takes its frames from
   its voices instead of a clip: one mono channel in `clipScratch_`, then the path of a mono
   clip (rack when it sounds, strip with the pan law, meter, bus). A drum track with no sounding
   voice and no event in the segment takes the idle path, as a track without a clip does.
3. **Hits.** While the transport plays, for every segment `[a, b)` that `renderPlaying` cuts
   and every pattern clip that overlaps it, the scheduler yields the hits whose frame
   `f = tempo.beatsToFrame(beat)` satisfies `a ≤ f < b`, with
   `beat = origin + r × period + bar × beatsPerBar + step × beats_per_step + swingDelay(step)`,
   `origin = start_beats − offset_beats`, `beatsPerBar = steps_per_bar × beats_per_step`,
   `period = bars × beatsPerBar`, and
   only for `step < steps_per_bar` and `start_beats ≤ beat < start_beats + length_beats`. Every
   beat is computed from `origin` with whole-number factors, never by adding to the beat before
   it. `swingDelay(step) = swing / 100 × beats_per_step / 3` for an odd step, 0 for an even one.
4. **Bounds.** A segment is at most 4 096 frames and the shortest step is 3 000 frames (a
   sixteenth at 240 BPM), 2 000 from a fully swung step to the next: at most three step times
   and 24 hits per track fall in a segment. The list holds 32, in the order of the frames and,
   within one frame, of the sounds; a hit that does not fit is dropped and counted as late. The
   scheduler looks at no more than 16 step times of one clip for one segment, which only bounds
   the work for a grid finer than any the app sends; what the cap cuts off counts one late hit.
5. **A voice.** A hit starts its sound's voice at its offset with `gain = level × ramped sound
   gain × ramped audible`, the level being 0.251 (Soft), 0.631 (Normal) or 1.0 (Accent). If that
   sound's voice is sounding, it moves to the releasing slot with a 3 ms raised-cosine release
   (whatever was releasing there ends) and the new one starts at position 0. A voice ends at its
   sample's end. No voice of one sound ever ends a voice of another, except by rule 6.
6. **The hats.** A Closed Hat that starts, from a pattern or a tap, releases the Open Hat
   voices of its track in 3 ms.
7. **Sound settings.** `gains[n]` and bit `n` of `audible_mask` are targets; each ramps over
   10 ms. A sound that is not audible still runs its voices (at gain 0), so unmuting is heard at
   once without a jump.
8. **A kit change.** New hits take their sample from the track's current `kit`; a sounding
   voice keeps the sample it started with to its end.
9. **Taps.** In the block prologue the callback drains the fifo and starts each tap's voice at
   frame 0 of the block, by rule 5 with `audible` taken as 1 (a muted sound is heard when
   tapped, FR-046), and adds to `triggers_served` for every tap whose voice began. A tap carries
   the token that the newest published table gives its index, and is dropped when the applied
   table has no drum track there or one with another token: it never sounds on another track
   than the one it was sent for. A tap whose sound has no sample yet begins nothing and counts
   in `late_hits` (rule 12); a dropped tap counts in neither, so whoever waits for
   `triggers_served` waits with a timeout. Inside the 5 ms of a pause's release (rule 11) the
   fifo is not drained: a tap sent with the pause waits for the block after it and is heard.
10. **Stopped.** While the transport is stopped, a drum track with a sounding voice is worked
    on as the armed track is for the monitored input (feature 013, rule 7), not through
    `renderSegment`: its rack and the master's are reset as they start, process the voices and
    ring out on silence, and every other rack stands still, so a tap never lets out the echoes
    that paused tracks hold. The monitored input goes on beside the voices exactly as it is
    rendered without them, and when no voice sounds and no rack rings from one the stopped path
    is exactly today's.
11. **Pause, seek, close.** Pause applies the existing 5 ms release to the bus and then ends
    every voice, also when Play or a record start cuts that release short; a seek releases every
    voice in 3 ms (a tempo change while stopped arrives as a seek and does the same to a
    ringing tap); neither returns when playback resumes (FR-052). A hit whose frame is the frame playback starts at sounds (rule 3's `a ≤ f`).
12. **Edits and late hits.** A table that arrives with a new hit inside a block that is
    already rendered does not sound that hit in this pass: an edit reaches the sound from the
    next block on (FR-041). `late_hits` counts the hits that could not begin at their frame:
    those dropped by rule 4 and those whose sound has no sample loaded. It is zero by
    construction once the kits are ready, and the counter proves it on devices.
    `drum_voices_max` is the largest number of voices, summed over the tracks, that sounded in
    one rendered stretch since the transport opened.
13. **The rule and the span.** With a rule and the playhead at beat `p` in
    `[clip_start, clip_end)`: `k = floor((p − origin) / period)` with
    `origin = clip_start − offset`, and the span is
    `[max(clip_start, origin + k × period), min(clip_end, origin + (k + 1) × period))`. Its
    frames are `S` and `E` by `beatsToFrame`. Outside the clip there is no span and nothing
    wraps. No span exists while a count-in or a take runs. A span shorter than
    `kRepeatMinSpanFrames` (480 frames, the two fades) is no span either: playback runs
    straight through it. A block of `n` frames therefore holds at most `n / 480 + 1` wraps, and
    the callback's work is bounded whatever rule the ABI is given; the session's own spans are
    whole sixteenth notes and far longer.
14. **The wrap.** While armed (rule 15), `renderPlaying` cuts the block at `E`; there the clock
    is set to `S`, the click is re-anchored to the beat of `S` in the same block, `passes` is
    incremented and the rest of the block is rendered from `S`. Drum voices and racks are state
    and are not touched. Clip audio is faded out over the 240 frames before `E` and in over the
    240 frames after `S`, before the rack. A hit at `S` sounds on every pass; a hit at or after
    `E` in the span's own repetition does not.
15. **Arming and the heads.** For every source that `planPrime` needs within `kFifoFrames` of
    `S`, the streamer thread decodes `min(kFifoFrames, E − S)` frames from `S`, at the clip's
    speed, through a decoder of its own (and, for a clip that follows the tempo, a stretcher of
    its own), into one `RepeatHeads` object for that `S`, with an entry per source: its serial,
    the source frame the entry begins at and the speed. The builder works from the newest rule,
    arrangement and tempo and builds again when the span's start, the tempo or the arrangement
    changes. A rule is armed for a span once heads for its `S` have been handed over. One that
    is set while the transport is stopped or paused is armed by `tembra_transport_play`, which
    builds the heads for the span at the position before it starts the clock, whether or not
    it primes the sources (it skips that prime when the position is already primed); while the
    callback still reads (a release tail) the build is the streamer's, as while playing. Pause
    and stop disarm: the heads are retired, and a pending rule (rule 16) becomes the rule. A
    span that ends before its rule is armed does not wrap. At the wrap the callback computes,
    for each source the arrangement needs from `S` on, when it is first needed, the frame and
    the speed, as `requestSources` does:
    - **A source needed within `kFifoFrames` of `S`** takes its entry when the serial, the
      frame and the speed are the same. It is then read from the entry and parked with a
      request for what follows, which the existing prime path serves (a span no longer than a
      head is played from heads alone). For a clip that follows the tempo the entry is the
      stretcher's output from a prime at that frame, and what follows MUST continue it as the
      same run of the stretcher: the request names the entry's first frame, and the streamer
      serves it by priming there and discarding the entry's length, because a prime at the
      frame after the entry would restart the stretcher in the middle of the sound.
    - **A source first needed later** (a clip that begins inside the span) has no entry and
      needs none: it is parked with a request for its first frame, as after a seek, and the
      prime path serves it before it sounds. The wrap is not counted for it.

    A change that leaves a clip where it was leaves its entry good: an edit to a pattern, a
    rule with the same span start, an edit to another clip. A source of the first kind without
    a matching entry parks as after a seek and is heard again when its prime is served; the
    drums, the click and the clock are exact all the same. Such a wrap is counted in
    `inexact_passages`, unless it is made within `kRepeatGraceFrames` after the block in which
    the callback took a seek, a new tempo or a new arrangement: each of those parks the sources
    it moves by itself (`requestSources`), repeat or not, so the passage carries on an
    interruption the user's own action made (FR-056). The counter is therefore the engine's
    own failures alone, and zero is its gate.
16. **A replacing rule.** A rule set while the transport plays and the current rule is armed
    for the span at the playhead is held as pending beside it; the armed rule and its heads
    stay, and it keeps wrapping, exactly. In every other state (stopped, paused, the playhead
    outside the current rule's spans, the current rule not yet armed) the new rule is the rule
    at once and is armed by rule 15. A second pending rule replaces the first and keeps its
    `at_span_end` when the first had it: a change that was waiting for a span end still waits
    for one. Clearing the rule drops both. A pending rule takes over in one of two ways, and
    which one is decided anew in every block prologue from where the playhead is, so that none
    is ever left waiting:
    - **In place**, when it was set without `at_span_end` and has a span at the playhead (the
      same clip with another period, length or offset). The builder builds the heads for that
      span (again, when the playhead has left it before they are done), and the pending rule
      becomes the rule in the first block prologue in which heads for that span's `S` are
      there; nothing jumps, and `passes` goes on. A rule whose span starts where the armed
      one's does (a longer or shorter pattern from the same bar, another end of the clip) is
      therefore the rule in the next block.
    - **By the jump**, when it was set with `at_span_end` (another pattern on show) or has no
      span at the playhead (its clip was shortened or moved away from under the playhead). The
      builder builds the heads for the frame of its `clip_start_beats`, and the pending rule
      takes over at the first span end of the armed rule at which they are there: the clock is
      set to that frame in place of `S`, it becomes the rule, and `passes` starts at 0.

    No rule change therefore costs a passage: one that comes inside the build time before `E`
    may take effect one repetition later (FR-057, at most 200 ms on the reference devices,
    `evidence/head-build.md`), and until it does the armed rule's span repeats, also when that
    span no longer lies in the clip.
17. **The position.** `TransportRecord` carries the last wrap (`from`, `to` and the frames
    rendered since), and `tembra_transport_read` moves the rendered position back by the
    latency along that path: the audible position is right in the span's last milliseconds and
    its first ones.

## Build, bindings, Kotlin seam

- `engine/CMakeLists.txt` gains the glob for `src/drums`; `engine/tests/CMakeLists.txt` lists
  the new tests and the real-time sources. `engine/README.md` documents revision 12 and gains
  "Drums" and "The repeat" sections.
- JNI (`engine/android/src/main/cpp/tembra_jni.cpp`): `nativeLoadDrumSound(kit, sound,
  byte[])`, `nativeSetDrums(ByteBuffer, boolean)` (a direct buffer of 52 504 bytes laid out as
  the struct, filled by `DrumTableBuffer`), `nativeTriggerDrum(track, sound, level)`,
  `nativeSetRepeat(double, double, double, double, boolean, boolean)` (the last flag: clear),
  `nativeReadDrums(long[] ints, double[] beats)`; the health array grows from 14 to 17.
- cinterop (iOS): one `tembra_drum_table` and one `tembra_drum_state` from `nativeHeap`,
  allocated once; `loadDrumSound` pins the byte array for the call.
- Kotlin: `DrumsAudio` and `TimelineAudio.setRepeat` (data-model §2); `loadDrumSound` runs on
  the blocking dispatcher; the other calls return without suspending.

## Catch2 tests

| Test | Holds |
|---|---|
| `drum_table_test` | The four struct sizes and the offsets (`static_assert`), the argument checks, a NULL table; a paired table is not applied before its arrangement at any interleaving of the two publishes and the block |
| `drum_scheduler_test` | Hit frames equal `beatsToFrame` for six signatures, tempos 40, 97.3, 120 and 240, swings 0, 33, 50 and 100, at block sizes 96, 256 and 1 024; the offset; the cut end; a hidden step is silent; the hit at the start frame sounds; no hit is yielded twice across segments; ten minutes at 120 BPM: the last hit's frame equals the closed form |
| `drum_voices_test` | The three levels within 0.5 dB; a re-hit without a discontinuity above the release's own slope; the hat rule; no other sound cut; the 10 ms ramps; 16 voices at most; a kit change mid-voice; a token change |
| `drum_trigger_test` | A tap while stopped and while playing starts at the next block's first frame; a muted sound is heard; 65 taps without a block between: 64 served, one refused; the stopped path without voices is bit for bit today's |
| `drum_kits_test` | Load, a second load, a bad file, a 44.1 kHz file; a transport at 44.1 kHz sounds a kit at pitch from its own set (44 100 / 48 000 of the length) and a sound loaded while it is open joins both sets; the 48 kHz set's pointers are unchanged by it |
| `repeat_span_test` | Every case of FR-054 and FR-055: inside, before and after the clip, a cut last repetition, an offset, a span shorter than a head, a span shorter than 480 frames (no span); the rule's size; `tembra_transport_set_repeat`'s argument errors (`clip_end_beats ≤ clip_start_beats`, `period_beats < 1`, an offset outside `[0, period_beats)`, a value that is not finite) and its state errors (outside the transport state, during a take and a count-in) |
| `repeat_wrap_test` | 500 passes with two audio tracks, a clip that begins inside the span, a stretched clip, a rack and the click: each pass of the plain clips is sample for sample the unwrapped render (outside the fades' windows); each pass of the stretched clip after the first is sample for sample the render that starts at `S`, with no discontinuity where its head ends; the clip that begins inside the span sounds on every pass and is not counted; a rule whose spans are under 480 frames never wraps and the block returns; the first hit of each pass is exactly `E − S` frames after the one before; `inexact_passages` is 0; block sizes 96, 256, 1 024 |
| `repeat_heads_test` | Arming while stopped and while playing; a span that ends before its rule is armed does not wrap; an entry is taken only when serial, frame and speed match, and a reopened handle's entry is not; a replacing rule with the same span start is the rule in the next block, one with another start when its heads are there, the armed rule wrapping sample for sample meanwhile (100 replacements at random distances from `E`, a builder held back by the test included: `inexact_passages` 0); `at_span_end`: the jump at the first span end with heads there; a pending rule with no span at the playhead (the clip shortened from under it) takes the jump too, and one that replaces a pending `at_span_end` rule keeps the flag; pause disarms and a pending rule becomes the rule; a rule set while stopped, paused, unarmed or with the playhead outside the current rule's spans is the rule at once; `tembra_transport_play` arms before the clock starts, also when the position is already primed; a seek and a new tempo 1 ms before `E`: the wrap is made, the first hit of the pass is at its frame, the moved sources park, nothing is counted; the same source without an entry outside the grace is counted once; an arrangement that moves one clip parks that clip alone; Loop off near the end leaves a linear stream |
| `drums_abi_test` | State errors of the drum functions; the health struct at 72 bytes; `tembra_drums_read`; rule 12: a table published between two blocks with a new hit behind the rendered position does not sound it in this pass, one ahead sounds at its frame, and neither is counted in `late_hits` |
| `drum_alloc_test` | With the allocation hook on: a full table of four drum tracks, taps and 100 wraps allocate nothing on the render path |
| `drum_timing_test` | `engine.patternRender`: one block of a drum track with every step filled at 240 BPM, traced for the engine family |

The existing size asserts for `tembra_audio_health` (`audio_health_test`, `mixer_abi_test`,
`effects_abi_test`) and `engine_info_test`'s revision move to 72 and 12.
