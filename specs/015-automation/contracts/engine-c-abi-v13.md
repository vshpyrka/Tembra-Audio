# Contract: engine C ABI revision 13 — automation curves

Revision 13 of `engine/include/tembra_engine.h` (`TEMBRA_ENGINE_ABI_VERSION 13u`). It follows
revision 12, which feature 014 defines in `specs/014-drum-sequencer/contracts/engine-c-abi-v12.md`;
the header in this branch stands at 11 until 014's code is merged (research R1). Nothing of
revision 12 changes its signature or its behaviour: with no automation table the engine renders bit
for bit as it did. Spec FR-042, FR-045 to FR-052; research R9 to R13. What a curve's value is and
how exact the sound is: [automation-sound-and-timing.md](automation-sound-and-timing.md).

## Constants and functions added

```c
#define TEMBRA_AUTOMATION_MAX_CURVES 6400u   /* 64 x 98 + 97 = 6 369 is the most a project can hold */
#define TEMBRA_AUTOMATION_MAX_POINTS 4000u   /* in one curve */
#define TEMBRA_AUTOMATION_VOLUME 0u          /* kinds: PAN 1u, EFFECT 2u */
#define TEMBRA_LAW_LINEAR 0u                 /* laws: LOGARITHMIC 1u, RATIO_CUBIC 2u, FADER 3u */

int32_t tembra_automation_set(const tembra_automation_curve* curve,
                              const tembra_automation_point* points);
int32_t tembra_automation_replace(const tembra_automation_curve* curves, uint32_t count,
                                  const tembra_automation_point* points,
                                  uint32_t with_next_arrangement);
void    tembra_automation_read(tembra_automation_state* out);
```

| Function | Thread and bound | Rules |
|---|---|---|
| `tembra_automation_set` | Any thread but the callback. Allocates one curve object and copies its points and one table (about 102 KB); never waits for the callback | Sets, replaces or (with `point_count` 0) removes the curve of one setting. `TEMBRA_ERR_STATE` unless the transport is open. `TEMBRA_ERR_ARGUMENT` for a null pointer, a target above 64, an unknown kind or law, `PAN` on target 64, `EFFECT` with a parameter index of 24 or more, more than 4 000 points, places that go back, more than two points at one place, a value or a travel that is not finite, a travel or a bend outside 0…1, a logarithmic range that does not start above zero, or a table that is full; the previous curve stays |
| `tembra_automation_replace` | The same; allocates `count` objects | Replaces every curve. `points` holds the curves' points one after another in the order of `curves`. The same refusals, for the whole call. With `with_next_arrangement` not zero the table is paired with the next arrangement published (rule 1). `count` 0 removes all automation |
| `tembra_automation_read` | Any thread; wait-free (a seqlock read) | Fills the state; zeros while the transport is closed |

The table is empty when the transport opens, and every curve object is freed when it closes.

## Structs added

```c
typedef struct tembra_automation_curve {   /* 32 bytes */
    uint32_t target;       /* a track's index 0...63, or 64 for the master */
    uint32_t kind;         /* VOLUME, PAN or EFFECT */
    uint32_t effect;       /* the effect's handle; 0 unless kind is EFFECT */
    uint32_t param;        /* the parameter's index in the effect; 0 unless kind is EFFECT */
    uint32_t law;          /* how a travel becomes a value */
    float    low;          /* the range the travel spans, in the value's unit; unused by FADER */
    float    high;
    uint32_t point_count;  /* 0 removes the curve (tembra_automation_set only) */
} tembra_automation_curve;

typedef struct tembra_automation_point {   /* 24 bytes */
    double beats;          /* the place */
    float  value;          /* what the setting is here, in the unit of the setter it replaces */
    float  travel;         /* the same as the control's travel, 0...1 */
    float  bend_x;         /* the bend of the stretch that follows; 0.5, 0.5 is straight */
    float  bend_y;
} tembra_automation_point;

typedef struct tembra_automation_state {   /* 16 bytes */
    uint32_t published;    /* tables published since the transport opened */
    uint32_t applied;      /* the newest one the callback has taken */
    uint32_t curves;       /* entries in the applied table */
    uint32_t reserved;
} tembra_automation_state;
```

`value` is in the unit of the setter the curve replaces: the linear gain of
`tembra_mixer_set_track` (0…2) for a track's volume, −1…1 for pan, 0…1 for the master
(`tembra_mixer_set_master`), the parameter's own unit for an effect (`tembra_effect_set_param`).

`tembra_audio_health` grows from 72 bytes (revision 12) to 80:

| Offset | Field | Meaning |
|---|---|---|
| 72 | `uint32_t automation_late` | Sudden changes of sounding settings whose first written value came more than 48 frames after their place (rule 13). Expected zero |
| 76 | `uint32_t automation_curves_max` | The most entries in a table the callback applied since the transport opened |

Both are cleared when the transport opens.

## Engine structures behind the ABI

Sources under `engine/src/automation/`, which gets its own glob in `engine/CMakeLists.txt` and is
compiled at `-O2` as `src/effects` is; the files the callback runs are listed in
`TEMBRA_RT_SOURCES` (the build that poisons allocation, locks and I/O).

| File | Holds |
|---|---|
| `automation_curve.h` | The immutable curve object: header and points |
| `automation_table.h` | The table by value: entries sorted by target, kind, effect and parameter; each target's first entry and count; the serial |
| `automation_host.{h,cpp}` | The host's map from a setting to its live object, validation, the table's rebuild and publish, the retire list |
| `curve_eval.h` | `valueAt`, `movesIn`, `nextJump` and the cursor |
| `travel_laws.h` | The four laws |
| `correction.h` | A strip's and the master's offset that falls to zero over 10 ms |
| `strip_automation.{h,cpp}` | A strip's or the master's two curves, stepped on the 32-frame grid |
| `effect_feed.h` | An effect's fed parameters, and for each whether a way to its curve is left |
| `automation_abi.cpp` | The three functions |

Changed: `mixer/gain_ramp.h` (`rampTo(target, frames)`), `mixer/track_strip.{h,cpp}` and
`mixer/master_bus.{h,cpp}` (stepped processing), `effects/effect.h` (the feed) and the five
effects' control steps, `effects/effect_rack.cpp` (the values handed to `apply`),
`transport/transport_renderer.{h,cpp}` (the prologue and `renderSegment`), `core` (the health
fields).

## Renderer rules

1. **The table.** The callback takes the newest table in the block prologue, after the arrangement
   and the mix parameters. A table carries the serial of the arrangement it belongs to (the current
   one, or the next one for `with_next_arrangement`) and is applied only when the arrangement being
   rendered has that serial or a later one (014's rule 1). Taking a table walks the old and the new
   entries together: every setting whose entry is another object, new or gone is marked changed
   (rule 9), and `automation_curves_max` is raised.
2. **Followers.** A setting with an entry follows its curve. A setting without one is its plain
   parameter, exactly as before this revision. The plain parameters (`MixParams`, the master's
   gain, `EffectParams`) keep being stored while an entry stands before them; a setting returns to
   its plain parameter when its entry goes. An entry whose effect handle is stale (the slot's
   generation has moved on) is passed over.
3. **The place.** The place of frame `f` is `f / frames_per_beat` with the tempo being rendered.
   Frames before zero (a count-in) lie before every point. At a tempo change the playhead keeps its
   beat, as it does today, so every point keeps its beat (FR-049) and nothing is recomputed.
4. **The value** at a place is `curve_eval`'s `valueAt`, the definition of
   `automation-sound-and-timing.md` §1. Each entry has a cursor the callback owns: the stretch the
   playhead is in. It moves forward with the place and is found again by a binary search after the
   place jumps or the entry changes.
5. **Rest or move.** For every segment `[a, b)` that `renderSegment` renders, a follower rests when
   its curve has one value from the place of `a` to the place of `b` (before the first point, after
   the last, on a stretch between equal values, with no point inside), and moves otherwise.
6. **A follower at rest** is given its value as a target, the way a setter gives one, and only when
   it differs from the last one given: a strip's and the master's `setTarget` (the 10 ms ramp), an
   effect's `apply` with the resting values laid over its plain ones. A curve at rest costs one
   comparison a segment (FR-052), and the value is the point's stored number, so a band resting at
   0 dB still takes its stage out as 013 defines.
7. **A strip that moves** (its volume or its pan curve moves in the segment, or a correction is
   running) is rendered in steps on the transport's own grid: a step ends at the next frame that is
   a multiple of 32, at a sudden change inside it (rule 8), or at the segment's end. For each step
   the fader gain and the pan are read at the step's end (from their curves, or their plain
   values), the two side gains are the pan law's times the fader gain times audibility plus the
   corrections, and both ramps go to them in a straight line over the step (`GainRamp::rampTo`).
   The pan law's sine and cosine run only in steps where the pan moves. The master is a strip with
   one side.
8. **A sudden change** (two points at one place) inside a strip's step ends the step at its frame:
   the ramp reaches the value before the change there, and the next step starts from the value
   after it through a correction (rule 9). So a strip's sudden change begins on its sample at any
   block size.
9. **The correction.** A follower's value is `exact + correction`. When what a follower is given is
   not continuous with what it was given last (its entry changed, its curve has a sudden change,
   the place jumped while it sounds, its plain value or its audibility changed beside a moving
   curve), the correction becomes the last value written minus the exact value now, and falls to
   zero as the same control does under a hand. For a strip and the master that is a straight line
   over 480 frames at 48 kHz (10 ms, `GainRamp`). For an effect's parameter it is the way of the
   parameter's own smoother (`SettingSmoother`, a time constant of 5 ms): at each control tick the
   correction loses the part a step towards a target covers, in the quantity the smoother runs
   along (the logarithm of a frequency or a width, the slope of a ratio, the inverse of a decay),
   and it lands as a step does. So a sudden change by a curve is the sound of the same change by
   hand, within 2 % of its way after 20 ms (FR-047), and no step of it is larger than a hand's
   (SC-005; a straight line of 10 ms in the parameter's own unit steps up to seventeen times
   harder on a change across the whole range, T131). A correction that is still running is
   replaced the same way, so the written value never jumps.
10. **An effect that moves.** Before each call of an effect's `process` the renderer gives its feed
    the place of the call's first frame and the beats per frame. At each of its control ticks
    (013's `ControlClock`, every 32 frames) the effect asks the feed for each fed parameter: the
    answer is the exact value at the end of the tick's period and whether it continues what the
    parameter was given last. The parameter's smoother follows it (`SettingSmoother::follow`) in
    place of a step towards a target: its value is the exact value plus what is left of its
    correction (rule 9), kept within the parameter's range, and its target is the exact value, as
    a hand's would be. What an effect does inside a period is 013's and does not change. A delay's time and
    a reverb's pre-delay take the answer as the target of their 60 ms glide. A compressor's attack
    and release, which have no smoother, take it as they take a setter's value. A parameter that is
    not fed steps as before.
11. **Asleep.** A strip whose track renders nothing in a segment (no clip, no voice, no monitored
    input) and an effect its rack passes over (switched off, or behind its idle gate) are asleep:
    they are given nothing. The first segment in which they sound again starts from the exact value
    with no correction.
12. **Stopped, paused, jumped.** While the transport is stopped, every follower rests at the
    stopped playhead's place, so what sounds through a strip or a rack then (the monitored input,
    014's pad taps) sounds with the values the controls show. The 5 ms tail of a pause is rendered
    with the values of its own frames. A seek while playing and the wrap of 014's repeat (its rule
    14) are jumps of the place: every sounding follower takes a correction, every sleeping one the
    exact value. Play from a stopped transport is no jump: the followers already rest at that
    place.
13. **Late changes.** `automation_late` counts a sudden change that was in the applied table before
    its block began, belongs to a sounding follower, and is first written more than 48 frames after
    its place. Rules 8 and 10 bound that at 0 and 32 frames, so the counter is zero by construction
    and proves it on devices. A table that arrives with a sudden change already behind the playhead
    is a changed entry (rule 9), not a late change.
14. **Bounds.** Per segment: one comparison for each entry of the track being rendered. Per 32
    frames and moving curve: one evaluation (at most one square root and one exponential). No
    allocation, lock, I/O or log, and no loop whose length depends on a curve's length other than
    the binary search of rule 4 (at most 12 steps for 4 000 points), which runs only after a jump
    or a new entry.
15. **Without automation** every path above is behind "this target has an entry": a project without
    curves renders bit for bit as revision 12 does, and the existing checksum tests are not
    re-recorded.

## Build, bindings, Kotlin seam

| Place | Change |
|---|---|
| `engine/include/tembra_engine.h` | Revision 13, its history line, the constants, functions and structs above |
| `engine/README.md` | The revision and the automation section |
| `engine/android/src/main/cpp/tembra_jni.cpp` | `nativeSetAutomation(curve: ByteBuffer, points: ByteBuffer)`, `nativeSetAutomationTable(curves, count, points, withNext)`, `nativeReadAutomation(out: IntArray)`; the health fields |
| `shared/engine/src/androidMain/…/NativeAudioEngine.android.kt` | `AutomationAudio` over two direct buffers it keeps and grows (`AutomationBuffer`, the pattern of `ArrangementBuffer`) |
| `shared/engine/src/iosMain/…/NativeAudioEngine.ios.kt` | The same over pinned arrays through cinterop |
| `shared/engine/src/commonMain/…/engine/` | `AutomationAudio`, `EngineCurve`, `EngineCurveKind`, `EnginePoints`, `AutomationSnapshot`, `AudioHealth` (two fields), `FakeAudioEngine` |
| `shared/engine/src/androidDeviceTest/`, `iosTest/` | `NativeAudioEngineAutomationTest`: the crossing itself (the packed structs' layout, every refusal's code, the state record), beside `NativeAudioEngineTest`; timing and sound stay with Catch2 |

## Catch2 tests (`engine/tests/`, listed in `CMakeLists.txt`)

| File | Proves |
|---|---|
| `automation_eval_test.cpp` | `valueAt` against `fixtures/automation_fixtures.h` for the four laws, bends, sudden changes, the ends; the cursor after jumps |
| `automation_abi_test.cpp` | Revision 13, the struct sizes (32, 24, 16, health 80), every refusal, `set` and `replace`, the state |
| `automation_table_test.cpp` | A table paired with the next arrangement is applied with it and not before; a stale handle is passed over; a retired curve is freed two rendered blocks later and never earlier |
| `automation_strip_test.cpp` | A ramp's gain at every step boundary equals the fixture's; a sudden change begins on its frame; the correction lasts 480 frames; pan and volume together; audibility beside a moving curve; no step larger than a hand's |
| `automation_effect_test.cpp` | For one setting of each effect: the fed value at each tick; a sudden change within one tick and reached tick for tick as the same change by hand; the two glides keep 60 ms; a band at rest on 0 dB keeps its stage out; every knob of the five effects across its range by a curve steps no harder than by hand |
| `automation_timing_test.cpp` | The same project rendered at block sizes 96, 256, 1 024 and 4 096 gives the same strip output sample for sample and effect output within 013's bound; chase at a start inside a ramp, at a seek while playing, at the repeat's wrap; stopped values; a tempo change keeps the beats; `automation_late` stays zero |
| `automation_realtime_test.cpp` | No allocation on the callback with a full table (`alloc_hook.h`); a flat curve costs no stepped strip and no feed |
| `automation_render_timing_test.cpp` | `engine.automationRender`: one block of a track with curves on volume, pan and eight effect settings (the pattern of `effect_timing_test.cpp`) |
| Existing | `engine_info_test.cpp`, `audio_health_test.cpp`, `mixer_abi_test.cpp`, `effects_abi_test.cpp` and 014's assert revision 13 and the health struct's 80 bytes; `effects_renderer_test.cpp`'s checksums stand |
