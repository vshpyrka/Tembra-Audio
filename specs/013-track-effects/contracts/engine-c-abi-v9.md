# Contract: engine C ABI revision 9 — effects, racks, their settings and readings

Revision 9 of `engine/include/tembra_engine.h` (`TEMBRA_ENGINE_ABI_VERSION 9u`, engine version
`0.8.0`). Nothing of revision 8 changes its signature or its behaviour: a project without
effects renders bit for bit as it did. Spec FR-009 to FR-014, FR-050 to FR-056; research R5 to
R7, R13 to R15, R18. The effects' sound is in [effect-dsp.md](effect-dsp.md).

## Constants and functions added

```c
#define TEMBRA_RACK_MASTER_INDEX   64u   /* = TEMBRA_MIXER_MASTER_INDEX; tracks are 0…63 */
#define TEMBRA_RACK_MAX_EFFECTS     8u
#define TEMBRA_EFFECT_MAX_PARAMS   24u
#define TEMBRA_EFFECT_MAX_HANDLES 520u   /* 65 racks × 8 */
#define TEMBRA_EFFECT_WATCH_SLOTS   8u
#define TEMBRA_EFFECT_DISTORTION 1u      /* EQ 2u, COMPRESSOR 3u, REVERB 4u, DELAY 5u */

int32_t tembra_effect_create(uint32_t kind, const float* params, uint32_t count, uint32_t* out_handle);
int32_t tembra_effect_destroy(uint32_t handle);
int32_t tembra_rack_set(uint32_t target, const uint32_t* handles, uint32_t count);
int32_t tembra_rack_set_enabled(uint32_t target, uint32_t enabled);
int32_t tembra_effect_set_enabled(uint32_t handle, uint32_t enabled);
int32_t tembra_effect_set_param(uint32_t handle, uint32_t index, float value);
int32_t tembra_effect_set_params(uint32_t handle, const float* values, uint32_t count);
int32_t tembra_effects_watch(uint32_t slot, uint32_t handle);     /* handle 0 clears the slot */
void    tembra_effects_read(tembra_effect_levels* out);
```

| Function | Thread and bound | Rules |
|---|---|---|
| `tembra_effect_create` | any host thread; takes the engine's `effects_` mutex, never `commands_`; allocates and touches every page of the effect's memory, so the callback never faults (about 1 ms for a delay, the largest, on current phones: its two lines are 2.4 MB, asked from the kernel in one call where it has one, and the kernel takes about a microsecond a page; measured medians on 2026-11-24 and 25 of 0.9 to 1.4 ms on the Pixel Tablet and 1.2 ms on the Pixel 7 Pro, bounded at 3 ms by the facade test; a kernel before Linux 5.14 gives the pages one by one, 2.3 ms on the Redmi Note 5 and 3.8 ms on the OPPO CPH2239, bounded at 6 ms. This sentence said "under 1 ms on the reference devices" until the devices' lanes measured it) | `TEMBRA_ERR_STATE` without an open transport; `TEMBRA_ERR_ARGUMENT` for an unknown kind, a count above the kind's settings, a value that is not a number; the effect is prepared at the transport's rate and starts off no rack, on, at `params` (clamped) |
| `tembra_effect_destroy` | as above | allowed only once no published rack names the handle (`TEMBRA_ERR_STATE` otherwise); the memory is freed by a later host call two blocks after the callback last saw it (the rule of clip sources) |
| `tembra_rack_set` | as above; copies at most 8 handles into the rack table and publishes it through the table's triple buffer | every handle exists and is in no other rack; `count ≤ 8`; the callback applies the change as the renderer rules say |
| `tembra_rack_set_enabled`, `tembra_effect_set_enabled`, `tembra_effect_set_param`, `tembra_effect_set_params` | any thread, lock-free: atomic stores into the handle's settings block, then its version; under 1 µs | a stale or unknown handle, an index beyond the kind, a value that is not a number: `TEMBRA_ERR_ARGUMENT`, nothing stored; values are clamped to the DSP contract's ranges |
| `tembra_effects_watch` | any thread, lock-free | the callback writes the readings of the effect in slot `n` into entry `n`; a compressor has both readings, a distortion its input peak with a reduction of 0 (FR-075; amended 2026-11-24, T175: the card lights the part of its curve the wave reaches), any other kind reads 0 and −120 |
| `tembra_effects_read` | any thread; a seqlock copy of 80 bytes; never blocks the callback | zeros for an empty slot and while the transport is closed |

Closing the transport destroys every effect and clears every rack and slot; a new transport
starts with none (the session pushes them again, session contract).

## Structs added and appended fields

```c
typedef struct tembra_effect_levels {
    uint64_t block;                                   /* the render block that wrote it */
    float    reduction_db[TEMBRA_EFFECT_WATCH_SLOTS]; /* ≤ 0: the block's deepest gain reduction */
    float    input_db[TEMBRA_EFFECT_WATCH_SLOTS];     /* the block's input peak, −120 at silence */
    uint32_t active_mask;                             /* bit n: slot n's effect sounded this block */
    uint32_t _reserved;
} tembra_effect_levels;                               /* sizeof == 80 */
```

`tembra_audio_health` gains `uint32_t broken_output; uint32_t _reserved2;` after
`master_clips`: `sizeof == 64`, `offsetof(broken_output) == 56`. `broken_output` counts blocks
in which the output held a value that was not a number and was replaced by silence (FR-055).

## Engine structures behind the ABI (`engine/src/effects`)

| Type | Shape | Notes |
|---|---|---|
| `EffectParams` | `std::atomic<float> value[24]`, `std::atomic<uint32_t> enabled`, `std::atomic<uint32_t> version` (odd while a block of values is being written), `std::atomic<uint32_t> generation` | 520 of them live for the engine's life in `EffectPool`, so a setter never follows a pointer that could be freed; the handle is the slot plus the generation |
| `Effect` (abstract) | `prepare(rate)`, `reset()` (bounded: the delay's lines are cleared by a watermark, not a fill), `process(float* stereo, frames)`, `apply(const float* values)`, `ringSeconds()`, `readings(float& reductionDb, float& inputDb)` | one subclass per kind (DSP contract); real-time files, on the poison list |
| `EffectSlot` | the `Effect`, its `EffectParams*`, the presence ramp, the idle gate, the last version applied | owned by `EffectPool` on the host side, processed by the callback |
| `RackTable` | per target `uint8_t count; uint16_t slot[8]` (65 targets), a plain value | host writes under `effects_`, published by `TripleBuffer<RackTable>` (one writer) |
| `EffectRack` | the callback's view of one target: the current order, the pending order, the rack ramp, `idle()` | 65 in the renderer |
| `EffectLevelsRecord` | the struct above | one `Seqlock`, published once per render block while any slot is watched |
| `FlushDenormals` | a scope that sets flush-to-zero and denormals-are-zero (x86-64 `MXCSR`, AArch64 `FPCR`) and restores them | around the whole render in `EngineCore::onRender` |

## Renderer rules

1. **Where a track's rack runs.** For track `t` in a segment: if it has no active clip, is
   not the monitored track and its rack is idle, nothing changes (`strips_[t].advance`).
   If its rack is empty or off with its ramp at zero, the revision-8 path runs unchanged.
   Otherwise the clip's frames (or zeros) are written to a stereo scratch (a mono source
   duplicated), the monitored input is added when `t` is the armed track, the rack processes
   the scratch in place, and the strip applies its two ramps with the law of the track's
   source (constant power for a mono source, balance for a stereo one), so a mono track with
   effects is as loud at every pan position as without them. Then the meter and the bus, as
   before.
2. **Tracks ring out.** A track whose clip has ended is processed with zeros until its rack
   is idle (the idle gate of the DSP contract), so reverbs and echoes are not cut at a clip's
   end and cost nothing afterwards.
3. **The monitored input** joins the armed track before its rack (rule 1) instead of going
   to the bus through `MonitorStrip`; the 5 ms monitor fade stays, applied to the input. The
   input therefore follows the track's effects, fader, pan, mute and solo (FR-054). The take
   is captured from the device's input as before and holds no effect. The input takes the
   pan law of what the track plays (rule 1): its clip's while a clip plays, its own (mono or
   stereo) otherwise; off-centre, a mono input on a track whose stereo clip starts or ends
   changes level by at most 3 dB over the strip's 10 ms ramp, and never during a take (the
   armed track's clips are silent under it).
4. **The master's rack.** `MasterBus::finish` is split: after the tracks are summed the
   master's rack processes the bus buffer in place, then the master ramp and the clamp run
   as before. The click is still added after the clamp and passes no effect (FR-010).
5. **Settings.** Once per render block, for every slot whose version changed and is even,
   the callback copies the 24 values and calls `apply`; the effect smooths toward them (DSP
   contract). A value read during a write is caught by the version and read again next block.
6. **A new rack table** is taken once per render block. For each target: effects that leave
   or change their place among the others ramp their presence to zero; when they have, the
   new order is adopted and the entering and moved effects ramp to one (if on). Effects that
   keep their place among the others keep running without a ramp. The whole change takes at
   most 20 ms (FR-051).
7. **Pause and seek.** While the transport is stopped the racks are not processed (their
   state stands still), except the armed track's and the master's while the input is
   monitored (the device's input present in the block). A rack that starts working while
   stopped is reset first, so a pause silences its clips' rings and echoes (FR-053) and the
   input never meets an old ring; when monitoring stops it rings out on silence (no cut) and
   then stands still, the master's working as long as any of them does. A seek that arrives
   while stopped resets every rack at the next play except those working on the input (they
   hold nothing from before the jump); a seek during playback resets nothing (FR-053).
   `silence()` resets every rack. (Amended 2026-11-16 after the Phase 8 review: the clips'
   echoes came back after a pause while monitoring, a reverb was cut when monitoring stopped,
   and the input's ring was cleared at play. A rack that worked on the input during a pause
   cannot also continue its clips' rings at play: FR-053's "continue them" holds for the
   others.)
8. **Guard.** After the master's rack, if any sample of the block is not a number the block
   is replaced by zeros, every rack is reset and `broken_output` is counted; the revision-8
   clamp bounds the output as before (FR-055).
9. **Readings.** After the mix, the callback writes each watched effect's readings and
   publishes the record.

## Build

`engine/CMakeLists.txt` gains the `src/effects/*.cpp` glob. Those sources are compiled at
`-O2` in every configuration (a source property), because debug and host-test builds pass no
optimisation flag and unoptimised per-sample DSP would make both the device lanes and the
timing test meaningless. The real-time files join `TEMBRA_RT_SOURCES`; `effects_abi.cpp` does
not (it carries the `engine.settingApply` trace scope).

## Bindings

- **Android** (`engine/android/src/main/cpp/tembra_jni.cpp`): `nativeEffectCreate(kind,
  FloatArray, count): Int` (the handle, or a negative error), `nativeEffectDestroy`,
  `nativeRackSet(target, IntArray, count)`, `nativeRackSetEnabled`, `nativeEffectSetEnabled`,
  `nativeEffectSetParam`, `nativeEffectSetParams(handle, FloatArray, count)`,
  `nativeEffectsWatch`, `nativeEffectsRead(FloatArray, FloatArray, IntArray, LongArray)`
  filling the caller's reused arrays; `master_clips`'s reader gains `broken_output`.
- **iOS** (`NativeAudioEngine.ios.kt`): the same calls through cinterop; one
  `tembra_effect_levels` allocated once; the `.def` is unchanged.

## Kotlin seam (`EffectsAudio`, session contract)

`createEffect`, `destroyEffect`, `setRack`, `setRackOn`, `setEffectOn`, `setEffectParam`,
`setEffectParams`, `watchEffect`, `readEffects(into: EffectLevels)`; none suspends: each is
bounded as the table above says. `AudioEngine` extends it; `FakeAudioEngine` records the calls.

## Catch2 tests (first)

`effect_params_test` (stores from four threads while a reader copies: every copy is one
whole write; a stale handle is refused), `effect_pool_test` (create, rack, destroy; refused
while racked; freed two blocks later; a closed transport frees all), `effects_abi_test`
(arguments and errors; every setter returns within 1 ms while another thread holds
`commands_`, the mixer's test extended; `tembra_effect_levels` and `tembra_audio_health`
sizes and offsets), `effect_rack_test` (order of processing; add, remove and move without a
step; a rack that is off costs no `process` call), `effects_renderer_test` on the renderer
harness moved to `tests/renderer_harness.h`: a project without effects is bit-exact to
revision 8; a clip's reverb rings past the clip's end and then stops being processed; a
panned mono track with an equaliser at 0 dB equals the same track without it; the monitored
input passes the armed track's rack and the take does not; the master's rack is before the
master gain and the click is after everything; pause freezes, play continues, a seek while
stopped resets; the guard replaces a broken block; a click through a rack of one of each
effect set to pass arrives `L` frames (at most 12) after the same click on a plain track
(SC-006); a track's and the master's meters read the level after their racks (FR-010); racks
driven hard never pass full scale at the output (SC-008); a reference chain's steady level is
the constant the device and simulator tests compare with (SC-007). `audio_health_test`, `engine_info_test`
(9, `0.8.0`), `trace_shim_test` (63 names) and `trace_poison` extended.

## Revision 10: the live spectrum of a watched equaliser

Added 2026-11-24 (spec Clarifications "Session 2026-11-24", FR-073, FR-076; tasks T176, T177).
`TEMBRA_ENGINE_ABI_VERSION 10u`, engine version `0.9.0`. Nothing of revision 9 changes its signature or
its behaviour, and no sample of the output changes: the engine only hands a copy of a sound over.

```c
#define TEMBRA_EFFECT_SPECTRUM_MAX_BANDS 256u

int32_t tembra_effects_read_spectrum(uint32_t slot, float* out_db, uint32_t count);
```

**Which slots.** There is no new watch call. For each of the eight watch slots
(`tembra_effects_watch`) whose effect is an equaliser in a rack that is being processed, the callback
hands over the sound that *enters* that equaliser: before the equaliser, whatever its switch or
presence, as the mono sum `(L + R) / 2`. What the equaliser does to it is known to the host (its
settings), which adds the curve to the picture. A slot that is empty or names another kind of effect
hands over nothing; neither does a slot whose equaliser's rack is not processed (the transport
stopped without monitoring, renderer rule 7; the track idle, rules 1 and 2; the rack off or empty of
sounding effects).

| Function | Thread and bound | Rules |
|---|---|---|
| `tembra_effects_read_spectrum` | any **one** host thread at a time, off the main thread: the analysis runs on the calling thread under the engine's `spectrum_` mutex, which only this function takes; it never takes `commands_` or `effects_`, never blocks the callback (a triple-buffer read) and allocates nothing. One read with sound in hand measured 22 µs median, 33 µs worst of 400 on the development Mac (`effect_spectrum_test`, printed by the lane), so thirty a second are under 0.1 % of a core there; a read of a slot without sound is a few loads. Returns within 1 ms while another thread holds `commands_` | writes `count` levels in dB, `1 ≤ count ≤ 256` (the equaliser's plot asks for 96); `TEMBRA_ERR_ARGUMENT` for a slot ≥ 8, a null `out_db` or a count out of range, and then nothing is written; while the transport is closed, the slot is empty or holds no equaliser, every level is −120 and the result is `TEMBRA_OK` |

**The levels.** The newest window of 4 096 samples `x[n]` taken at the stream's rate `R`:

1. a Hann window, `w[n] = 0.5 − 0.5·cos(2πn / 4096)`;
2. a radix-2 transform of 4 096 points written in the engine (no library): `X[k]`, bin `k` at
   `k·R / 4096` Hz (11.7 Hz apart at 48 kHz);
3. band `i` of `count` runs from `20·1000^(i/count)` Hz to `20·1000^((i+1)/count)` Hz (the low edge
   included, the high one not), so the bands span 20 Hz to 20 kHz by equal ratios; it reads the largest
   `|X[k]|` of the bins whose frequency lies in it. A band that holds no bin, being narrower than one
   (the lowest bands), reads the bin nearest its centre `20·1000^((i+½)/count)` Hz. Bin 0 and the bins
   from `R / 2` up are never read: a band wholly above them (a stream below 40 kHz) reads −120;
4. the level is `20·log10(|X[k]|·4 / 4096)` dB: a sine of full scale at a bin's frequency reads 0 dB
   (between two bins the window reads up to 1.42 dB less), floored at −120, which silence also reads. A
   window that holds a value that is not a number reads −120 everywhere.

### Engine structures (`engine/src/effects`)

| Type | Shape | Notes |
|---|---|---|
| `SpectrumWindow` | `uint64_t number` (the slot's running window count), `uint32_t handle` (the equaliser whose input it is; 0 for a window of zeros), `float samples[4096]` oldest first | a plain value, published whole |
| `SpectrumTap` (`effect_spectrum.h`) | a ring of the latest 4 096 mono samples, a `TripleBuffer<SpectrumWindow>` (the callback writes, the reading host thread reads), the frames since the last window | eight live in `EffectPool` for the engine's life (about 0.5 MB, allocated and written by the pool's constructor); callback-only but for the windows' reading side |
| `SpectrumAnalyzer` (`spectrum_analyzer.{h,cpp}`) | the window, the transform's tables and work arrays, the bins of each band for the layout last asked for | one in `EffectPool`, allocated by its constructor; used under `spectrum_` only; not a real-time unit |
| `TripleBuffer::writeInPlace` | fills the writer's own slot and publishes it | so the callback never builds a 16 KB window on its stack |

### Renderer rule 10

10. **The spectrum's tap.** Once per render block, with the rack table (rule 6), the callback reads
    the eight watch slots and aims each slot's tap at the equaliser the slot names, or at nothing. In
    `EffectRack::process`, while any tap is aimed, every effect's input is offered to the pool before
    the effect touches it (at most eight compares per effect and stretch); a tap aimed at that effect
    takes the stretch's mono sum into its ring, and every 1 024 frames copies the ring in order into
    its triple buffer with the next window number (16 KB about 47 times a second per watched equaliser
    at 48 kHz). A tap that held sound and was given none in a whole render block, or whose slot now
    names another effect or none, publishes **one window of zeros** and forgets its ring, so a picture
    sinks away when its sound ends and the next one starts from nothing. No allocation, no lock, no
    trace; bounded by the block. Opening and closing the transport clear the taps while no callback
    runs.

The host's read answers −120 without a transform when the newest window is not of the equaliser the
slot names now (the callback has not run a block since the watch changed), so a card never shows the
sound of the effect that held its slot before.

### Bindings and Kotlin seam

- **Android**: `nativeEffectsReadSpectrum(slot, FloatArray): Int`, the array's size being the band
  count; the shim analyses into a stack array of 256 floats and copies it into the caller's array
  with `SetFloatArrayRegion` (no allocation, no pinned array).
- **iOS**: the cinterop call with the caller's array pinned.
- **Seam**: `EffectsAudio.readSpectrum(slot: Int, into: FloatArray): Boolean` fills `into`, whose
  size is the band count; false and −120 everywhere when the engine refuses. Any one thread, off the
  main thread. `FakeAudioEngine` scripts it (`scriptedSpectrum`) and counts the reads
  (`readSpectrumCount`).
- **Session** (`ui/session/SpectrumTelemetry.kt`, `SpectrumPoller.kt`): while a watched slot's
  effect is an equaliser the open transport holds, one named loop (`spectrumPolling`) reads each
  such slot every 34 ms (at most thirty times a second, also across a release and a new watch) on
  the I/O dispatcher and swaps the bands in on the session's thread; it ends with the last holder,
  a removed equaliser, a closed transport or project. Not the engine's serial dispatcher: there a
  read would queue behind a long command, which the engine's read is built never to wait for.
  `ProjectSession.spectrumTelemetry.read(slot, into)` copies the latest 96 bands
  (`SpectrumTelemetry.BANDS`) in the draw phase without an engine call and answers false, at
  −120, for a slot that has none (012 FR-015; Constitution II: never through `StateFlow`).

### Catch2 tests (first)

`effect_spectrum_test`: a full-scale sine at a bin reads 0 dB; the bands equal the rule above
worked out by the transform's definition, for four rates and five counts; a 1 kHz tone through a
watched equaliser peaks in the band that holds 1 kHz and is at least 40 dB lower two octaves away;
it is the entering sound (the equaliser's cut, its switch and what follows it change nothing, a gain
before it does; stereo is summed); silence, a compressor's slot, an empty slot and a closed
transport read the floor; a window every 1 024 frames whatever the block size, the latest 4 096 in
order; one window of zeros when the rack is not processed or the slot names another effect; the
arguments (nothing written when refused); the callback's part and the read under the allocation
hook; a host thread reading while the callback fills; through the ABI with the monitored input as
the sound, the read within 1 ms while `commands_` is held, and its cost printed.
`triple_buffer_test` (a value filled in place), `engine_info_test`, `audio_health_test`,
`mixer_abi_test` and `effects_abi_test` (10, `0.9.0`).
