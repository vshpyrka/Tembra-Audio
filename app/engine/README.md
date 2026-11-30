# Tembra engine (C++)

The shared real-time audio engine. One CMake project built three ways:

| Target | Built by | Output |
|---|---|---|
| Android (arm64-v8a, x86_64) | `:engine:android` (`com.android.library`, `externalNativeBuild`, NDK 29, CMake 3.31.6, Prefab Oboe) | `libtembra_engine.so` = core + JNI shim (`android/src/main/cpp/tembra_jni.cpp`) |
| iOS device and simulator | `:shared:engine` Gradle `Exec` tasks (`buildEngineIosArm64`, `buildEngineIosSimulatorArm64`) using the SDK's CMake with `-DCMAKE_SYSTEM_NAME=iOS` | `libtembra_engine.a`, embedded into the cinterop klib (`staticLibraries`) |
| macOS host (tests) | `./gradlew engineHostTest` or the commands below | `tembra_engine_tests` (Catch2 v3.16.0 via FetchContent) |

## Rules

- `include/tembra_engine.h` is the only interface Kotlin sees: plain C (`extern "C"`), no C++ types, no
  callbacks into the host, returned pointers have static storage and are never freed by the caller. The
  header carries `TEMBRA_ENGINE_ABI_VERSION`; every added, removed or changed function bumps it (revision 1:
  descriptor functions, feature 001; revision 2: the tuner's capture, tone and sample functions, feature 003;
  revision 3: the metronome's `tembra_metronome_*` functions, feature 004; revisions 6 to 9 in the sections
  below). It stands at revision 10, engine version `0.9.0` (feature 013: effects and racks, revision 9; the
  live spectrum of a watched equaliser's input, `tembra_effects_read_spectrum`, revision 10).
- Nothing Kotlin runs on the audio thread; Kotlin pushes commands and reads telemetry from ordinary
  threads (Constitution I). The audio callbacks in `src/platform/` only copy frames; no allocation, lock,
  logging or blocking call is allowed there, in `TunerAnalyzer::push`, `ToneGenerator::render`,
  `SamplePlayer::render` or `MetronomeRenderer::render`.
- The core is a static library named `tembra_engine_core` (archive `libtembra_engine.a`). Oboe is linked
  only under `if(ANDROID)`, AudioToolbox and CoreAudio only under `if(IOS)`.
- Third-party code is vendored under `third_party/` with its licence; see `third_party/README.md`.

## The tuner pipeline (feature 003)

```
platform input callback ─copy─▶ SpscRingBuffer ─hop─▶ analysis thread: BandPass → McLeodPitchDetector → PitchSmoother
                                                                          └─▶ Seqlock<tembra_pitch_reading> ◀─read─ tembra_tuner_read (UI thread, every frame)
```

- `src/platform/audio_device.h` is the I/O seam: `OboeAudioDevice` (Android, `platform/android/`),
  `RemoteIoAudioDevice` (iOS, `platform/apple/`, Core Audio C API), `NullAudioDevice` (macOS host) and
  `SyntheticAudioDevice` (all platforms: renders the harmonic test tone of `tembra_tuner_start_test_signal`
  on its own thread in 256-frame blocks so the whole capture path can be verified without a microphone).
- `EngineCore` (`src/core/engine_core.cpp`, moved from `src/tuner/tuner_engine` in feature 004) is the state machine behind
  the C ABI and the owner of the device and every renderer: at most one stream
  open, `LISTENING` and `TONE` never overlap, a privacy watchdog on the analysis thread stops capture when
  `tembra_tuner_read` is not called for `watchdog_seconds` (5 by default), a lost device drops to `IDLE`.
- The output side (`ToneGenerator`, `SamplePlayer`, `WavDecoder`) renders reference tones and drop-in
  recordings; commands are atomics, the callback applies the 5 ms ramps itself.

## The metronome (feature 004)

```
host: tembra_metronome_set_grid / select_sound / load_custom_sound ─TripleBuffer─▶ MetronomeRenderer::render (output callback)
                                                                                   ├─ framePos, lastTickFrame (double), one voice + one releasing voice
tembra_metronome_read (UI thread, every frame) ◀─Seqlock<MetronomeTick>─────────────┘
```

- `src/metronome/`: `ClickSynth` renders the five built-in sounds at the stream rate when the output opens;
  `CustomSoundLoader` (dr_wav, first 30 s) and `ClickSampleBuilder` (onset, 2 s cap, fades, levels) prepare a custom WAV,
  `SoundResampler` (miniaudio's `ma_resampler`, whose one implementation unit is `src/core/miniaudio_impl.cpp`) brings it to
  the stream rate. `MetronomeRenderer` schedules ticks per research R1/R5 and publishes telemetry per R7.
- `EngineCore` adds the `METRONOME` state (it refuses listening, tones, samples and previews); the metronome ignores
  `deviceLost()` because `OboeAudioDevice` reopens a disconnected output itself.

## The transport, timeline and mixer (feature 009)

```
host: tembra_transport_set_tempo / set_arrangement / set_track / set_master / set_metronome ─TripleBuffer─▶ TransportRenderer::render
      tembra_transport_play / pause / seek_beats (atomics, a seek sequence)                                 │  (output callback)
      DiskStreamer thread: prime(position) then refill each ClipSource's SpscFifo<float>  ─SPSC─▶ ClipSource::pop ─▶ TrackStrip (gain ramp, audible) ─▶ MasterBus (gain, metronome voice)
tembra_transport_read (UI thread, every frame) ◀─Seqlock<TransportRecord>───────────────────────────────────┘
```

- `src/transport/`: `TempoMap` (beats ↔ frames at the stream rate), `TransportClock` (frame position, playing, a
  pending seek applied at a block boundary), `TransportRenderer` (the arrangement's clips at their beat positions,
  the strips, the master bus and the metronome voice anchored to the beat grid), `TransportRecord` (what `read` copies).
- `src/timeline/`: `AudioDecoder` (miniaudio over WAV, FLAC and MP3, resampling to the stream rate; MP3 seek points),
  `ClipSource` (one decoder, one `SpscFifo<float>`, `primedFrom`, `eof`, `starved`; `pop` is RT-safe),
  `DiskStreamer` (one `std::thread` named `tembra-streamer` at audio priority — nice −16 on Android, user-interactive QoS on Apple — so the app's own decoding, overview and UI threads cannot stall it: a synchronous `prime` of two seconds, then a refill loop that sleeps 10 ms when
  every fifo is full; `TEMBRA_TRACE_ENGINE_PRIME`), `ArrangementSnapshot` (the published arrangement with the clip-source
  table), `OverviewBuilder` (the `.peaks` file: `TPK1`, four levels of int8 min/max pairs, a partial header while it writes).
- `src/mixer/`: `GainRamp` (10 ms linear ramps), `TrackStrip` (gain target and audibility from the solo/mute table,
  computed by Kotlin), `MasterBus` (the strips' sum, the master gain, a hard clamp to ±1.0; the renderer adds the click
  after it, so the click is neither turned down by the master nor part of the clamp).
- `EngineCore` adds the `TRANSPORT` state (it refuses listening, tones, samples, the standalone metronome and previews):
  `openTransport` opens the output at the device rate, re-opens every clip source at that rate and starts the streamer;
  `closeTransport` pauses with the 5 ms release, joins the streamer and closes the stream. Sources opened while idle decode
  for the preferred rate; the stream's rate wins. `set_track` needs an arrangement published first.
- The RT-source list in `tests/CMakeLists.txt` (`TEMBRA_RT_SOURCES`, compiled with the allocation and locking poison)
  gained `clip_source.cpp`, `track_strip.cpp`, `master_bus.cpp` and `transport_renderer.cpp`; `disk_streamer.cpp`,
  `audio_decoder.cpp` and `overview_builder.cpp` stay off it (they allocate and block, on their own thread).
- Health (`tembra_audio_health`, 40 bytes since revision 6) adds `avg_us`, `starvation` and `clips_active`; the
  perf pipeline publishes them as `audio.avg_us`, `audio.starvation` and `audio.clips_active`.

## Recording (feature 010)

```
output callback (one device callback): read the input block ─▶ CaptureSource::measure / capture ─SPSC fifo (4 s)─▶ "tembra-recorder" thread ─▶ WavWriter (24-bit WAV)
                                                       │                                                                └─▶ PeakRing (256-frame buckets) ─▶ host polls
                                                       └─▶ MonitorStrip ─▶ MasterBus (when monitoring)
```

- The duplex rule: the input block is read inside the output callback, immediately before the output is rendered.
  There is no second callback. On Android `OboeAudioDevice` opens an input stream beside the output and the output
  callback calls a non-blocking `read` on it (`inputForCallback_`); on iOS `RemoteIoAudioDevice` enables the input bus
  of the same RemoteIO unit and `renderProc` calls `AudioUnitRender` on bus 1. Capture, playback, monitoring and the
  meter therefore share one callback and one clock.
- On the callback (`src/capture/capture_source.*`, `src/mixer/monitor_strip.*`, both in `TEMBRA_RT_SOURCES`):
  the per-block peak and the sticky clip latch, the discard of the first frames of a take for latency alignment,
  the push into the ordered `SpscFifo` (about four seconds), overrun counters, and the monitor strip's sum into the
  master bus. No allocation, lock, I/O or tracing.
- On the recorder thread (`src/capture/take_recorder.*`, named `tembra-recorder`, not real-time: nice 0 on Android,
  user-initiated QoS on Apple, a 10 ms idle wait): pops the fifo, converts to 24-bit PCM, appends to the file through
  `WavWriter`, rewrites the header sizes and flushes every second so an abrupt end leaves a readable file, and
  publishes 256-frame peak buckets that the host polls. Once a second it checks the frame cap and the free space on the
  file's volume and ends the take itself with `MAX_LENGTH` (the host passes 30 minutes in `max_frames`),
  `DISK_FULL` (below `min_free_bytes`, 50 MB in the contract) or `WRITE_FAILED`.
- A reopen of the input stream (`OboeAudioDevice` reopens it after a disconnect and bumps its generation) ends a running
  take with `INPUT_LOST`; the arm stays. A reopen of the output clears monitoring; the input stays.
- `WavWriter` is the engine's own writer (a 44-byte header, 24-bit samples). dr_wav's writer is not used in the engine.
- Tests: `capture_source_test`, `take_recorder_test`, `wav_writer_test`, `peak_ring_test`, `monitor_strip_test`.
  Contract: `specs/010-timeline-recording/contracts/engine-c-abi-v7.md`.

## The mixer (feature 012, ABI revision 8)

```
host (any thread, no lock): tembra_mixer_set_track / set_pan / set_master / set_metering ─atomics (MixParams, version)─▶ TransportRenderer::renderBlock
                            tembra_transport_set_track / set_master forward to the same block                           │  applyMix once per changed version → TrackStrip (two ramps: fader × PanLaw × audible)
                            tembra_mixer_reset_clip ─atomic request─▶ MixMeter                                          │  measureStrip after each strip, measureMaster after the clamp (metering on only)
tembra_mixer_read (UI thread, every frame) ◀─Seqlock<MixRecord>──────────────────────────────────────────────────────────┘  publish once per block
```

- The lock-free parameter path (`src/mixer/mix_params.h`): per track `gain`, `pan` and `audible` as atomics with a
  version word; the setters validate and store from any host thread and never take `EngineCore::commands_`, so a fader
  step from the main thread cannot wait behind play's prime or record-stop's drain. The callback loads the version once
  per block and re-targets the strips when it changed. The revision-6 `TrackTable` now only seeds the block (gain and
  audibility; the pans are kept) when an arrangement is published; `tembra_transport_set_track` keeps its rule that the
  index names a track of the arrangement (an atomic count), the revision-8 setters accept any index under 64.
- The pan law (`src/mixer/pan_law.h`): mono sources follow the centre-compensated constant-power law (θ = (pan + 1)·π/4,
  L = √2·cos θ, R = √2·sin θ: 1/1 at the centre so every older project plays unchanged, √2/0 at the extremes, L² + R² = 2
  everywhere); stereo sources are balanced (the same curve capped at 1). `TrackStrip` carries one 10 ms ramp per side
  whose targets are fader gain × side gain × audibility, re-targeted when the source kind changes between blocks.
- The meter (`src/mixer/mix_meter.*`, `recent_peak.h`, `mix_record.h`, all in `TEMBRA_RT_SOURCES`): runs only while
  metering is on; per strip and side a 64 ms peak history (16 per-block peaks) and a 300 ms exponential mean square,
  the master the same after the clamp, a sticky clip latch per strip (|x| ≥ 0.9999) and for the master (the clamp
  engaged or full scale reached), cleared by `tembra_mixer_reset_clip` at the next block; one `Seqlock<MixRecord>`
  store per block; a zeroed record once when metering turns off. The renderer counts clamped blocks (`master_clips`,
  revision 8's health field, 52 bytes in; `sizeof` stays 56) whether or not metering is on.
- `mixer_abi.cpp` (not real-time) holds the forwarders and the `engine.panApply` trace scope.
- Tests: `pan_law_test`, `mix_params_test`, `mix_meter_test`, `mixer_abi_test` (the command mutex held from another
  thread while the setters return within a millisecond), the extended `track_strip_test`, `master_bus_test`,
  `transport_renderer_test`, `audio_health_test`, `engine_core_state_test`. Contract:
  `specs/012-mixer/contracts/engine-c-abi-v8.md`.

## Effects and racks (feature 013, ABI revision 9)

```
host, under EngineCore::effects_ (never commands_): tembra_effect_create / destroy, tembra_rack_set ─TripleBuffer<RackTable>─▶ TransportRenderer::renderBlock, once per block:
host, any thread, no lock: tembra_effect_set_param / set_params / set_enabled, tembra_rack_set_enabled ─atomics (EffectParams, version)─▶   the table, then per rack the switches, the tempo, apply() on a changed even version
                                                                                                                                             │
clip (or zeros while a ring dies away) + the monitored input ─▶ stereo scratch ─▶ the track's EffectRack ─▶ TrackStrip (the source's pan law) ─▶ meter ─▶ MasterBus sum
                                                                    MasterBus sum ─▶ the master's EffectRack ─▶ not-a-number guard ─▶ master gain ─▶ clamp ─▶ meter ─▶ + click
tembra_effects_read (UI thread, every frame) ◀─Seqlock<tembra_effect_levels>─ the watched effects' readings, once per block
```

- Sixty-five racks, one per track and one for the master (`TEMBRA_RACK_MASTER_INDEX` 64), of at most eight effects
  each: 520 handles. A handle is a slot and a generation; a stale one is refused. A project without effects renders bit
  for bit as revision 8 did (`effects_renderer_test`'s first case; its checksums are never re-recorded).
- The five effects (`src/effects/*_effect.*`; their sound is `specs/013-track-effects/contracts/effect-dsp.md`):
  `DistortionEffect` (a saturator at four times the rate through `Oversampler`, the only one with latency: 11 frames,
  the dry side delayed to match), `EqEffect` (four bands of one or two cookbook biquads, `biquad.h`; a flat one does not
  touch its input), `CompressorEffect` (feed-forward in decibels, both sides one gain, readings for the card's meter),
  `ReverbEffect` (pre-delay, four all-pass diffusers, eight lines with Householder feedback and one absorption filter
  each), `DelayEffect` (two lines of 6.2 s read at a gliding time; in time with the project it multiplies its beats
  by the frames per beat the rack hands in every block, so a tempo change needs no call). Each smooths its continuous
  settings over 5 ms at a control rate of 32 frames (`setting_smoother.h`, `log_smoother.h`, `control_clock.h`) and
  cross-fades its choices over 10 ms.
- `Effect` (`effect.h`) is what the five implement: `prepare(rate)` on a host thread allocates and fills every buffer,
  so the callback never meets an untouched page; `reset()`, `apply()`, `setFramesPerBeat()`, `process()` and
  `readings()` belong to the callback and allocate nothing.
- `EffectPool` (`effect_pool.*`): the 520 settings blocks (`EffectParams`: 24 atomic floats, a switch, a version that
  is odd while a whole set is written) live for the engine's life, so a setter never follows a pointer that could be
  freed. `create` prepares on the calling thread; `destroy` is refused while a published rack names the handle, and the
  memory is freed by a later host call two render blocks after the callback let the effect go. Closing the transport
  frees everything.
- `EffectRack` (`effect_rack.*`) is one rack on the callback: per effect a presence ramp (`presence.h`: 10 ms,
  `out = in + p·(fx(in) − in)`; at zero the effect is reset and skipped) and an idle gate (`idle_gate.h`: after silence
  for the effect's `ringSeconds()` plus half a second it fades 20 ms to exact zeros, resets the effect and skips it
  until sound returns), and one more ramp for the rack's own switch. A new order fades the leaving and moved effects
  out, adopts the order and fades the entering ones in, 20 ms in all; effects that keep their place never notice. An
  effect whose lines hold the sound (`Effect::holdsSound`: the delay, the reverb) and that comes in while sound passes
  is given that sound faded in with its presence, and its output is divided by the same, so its lines never hold a
  sound that begins in the middle of a wave (it would come back as a click one echo later).
- The renderer's rules (`specs/013-track-effects/contracts/engine-c-abi-v9.md`): a track's rack runs before its strip,
  which keeps the pan law of the track's source; a track whose clip has ended is processed with zeros until its rack
  is idle and costs nothing afterwards; the monitored input joins the armed track before its rack (the take holds the
  input alone); the master's rack is before the master gain; no rack is processed while stopped (but those working on
  the monitored input), a seek while stopped resets them at the next play, a seek while playing resets none; a block
  holding a value that is not a number leaves as silence, every rack is reset and `broken_output` is counted
  (`tembra_audio_health`, 64 bytes since revision 9).
- `FlushDenormals` (`flush_denormals.h`) sets flush-to-zero and denormals-are-zero around the whole render in
  `EngineCore::onRender` and restores what it found.
- Build: the sources under `src/effects` are compiled at `-O2` in every configuration (a source property), since debug
  and host-test builds pass no optimisation flag. All of them but `effects_abi.cpp` (the forwarders, with the
  `engine.settingApply` trace scope) and `effect_pool.cpp` (the host side) are in `TEMBRA_RT_SOURCES`.
- Tests: `biquad_test` and one test per effect against the oracle's fixtures (`tests/fixtures/effect_fixtures.h`,
  written by `tools/make-effect-fixtures.py`); `effect_params_test`, `effect_pool_test` (also: `create` has touched
  every page of a delay's lines, asked of the kernel), `effects_abi_test`, `effect_rack_test`, `effect_presence_test`,
  `effect_idle_test`, `effect_fuzz_test` (ten thousand random setting changes: finite, bounded, and no allocation),
  `effect_timing_test` (one block of a rack of five within a tenth of the block's duration; its table is
  `specs/013-track-effects/evidence/engine-timing.md`), `effects_renderer_test` (the rules above, the reference
  chain's level `REFERENCE_CHAIN_RMS_DB` that the device and simulator tests compare with). `tests/test_effects.h`
  holds effects whose sound is known exactly, `tests/real_effects.h` what the tests need around the real ones, and
  `tests/alloc_hook.*` the test binary's one replacement of `operator new`: a test arms it on its own thread around
  the callback's calls and requires that nothing was allocated or freed.

## Host build and tests

```bash
CM="$HOME/Library/Android/sdk/cmake/3.31.6/bin"
"$CM/cmake" -S app/engine -B app/engine/build/host -G Ninja -DCMAKE_MAKE_PROGRAM="$CM/ninja" -DTEMBRA_BUILD_TESTS=ON
"$CM/cmake" --build app/engine/build/host
"$CM/ctest" --test-dir app/engine/build/host --output-on-failure
```

`./gradlew engineHostTest` runs the same three commands (build dir `app/shared/engine/build/engine/host`) and passes
`-DTEMBRA_TUNER_RECORDINGS_DIR=<repo>/app/shared/ui/src/commonMain/composeResources/files/tuner` so
`recordings_on_pitch_test` checks every drop-in recording within 1 cent of its note (it passes vacuously, and says so,
when the folder is empty). Feature 009's tests: `tempo_map_test`, `transport_clock_test`, `spsc_fifo_test`, `clip_source_test`
(with `fake_decoder.h`), `disk_streamer_test`, `audio_decoder_test` (the `specs/009-timeline-arranger/fixtures` files),
`overview_builder_test`, `track_strip_test`, `master_bus_test`, `transport_renderer_test` and the extended
`engine_core_state_test`, `audio_health_test` and `trace_shim_test`. Tests run with `TEMBRA_BUILD_TESTS`, which compiles the `EngineCore::setDevice` hook that
swaps the platform device for `tests/fake_audio_device.h`.

## Adding a function

1. Write the Catch2 test in `tests/` (it must fail first).
2. Declare the function in `include/tembra_engine.h`, bump `TEMBRA_ENGINE_ABI_VERSION` if the ABI changes.
   Revision 6 (feature 009) put the transport functions in `src/transport/transport_abi.cpp` and the clip-source,
   inspector and overview functions in `src/timeline/timeline_abi.cpp`: thin forwarders with argument checks, never
   called on an audio callback; a new transport or timeline function goes beside them.
3. Implement it under `src/`, add the JNI forwarder in `android/src/main/cpp/tembra_jni.cpp`, and the
   Kotlin side in `:shared:engine` (`NativeAudioEngine.android.kt`, `NativeAudioEngine.ios.kt`,
   `FakeAudioEngine`). The cinterop picks up the header automatically.
