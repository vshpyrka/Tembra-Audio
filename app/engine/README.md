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
  below). It stands at revision 13, engine version `0.9.0` (feature 013: effects and racks, revision 9; the
  live spectrum of a watched equaliser's input, `tembra_effects_read_spectrum`, revision 10; clips that follow the
  tempo, revision 11; feature 014: the drums, revision 12; feature 015: automation, revision 13, with
  `tembra_audio_health` at 80 bytes).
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
  (`tembra_audio_health`, 64 bytes since revision 9, 72 since revision 12, 80 since revision 13).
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

## Drums (feature 014, ABI revision 12)

```
host, any state, under EngineCore::samples_: tembra_drum_sound_load ─WavDecoder, SoundResampler─▶ DrumKits: 32 slots at 48 kHz, filled once
                                                                                                    └─ one further DrumSampleSet per other stream rate, built when a transport opens at it
host, under commands_: tembra_transport_set_drums ─validateDrumTable─▶ TripleBuffer<DrumSlot> (the table, 52 504 bytes, stamped with an arrangement serial)
host, any thread, its own mutex for the push: tembra_drum_trigger ─DrumTriggers (SpscFifo of 64)─▶ TransportRenderer::renderBlock:
   prologue: arrangement, tempo, the table once its arrangement is the one rendered (one copy), seek, play / pause, the taps (voices at frame 0)
   renderSegment, per stretch: DrumScheduler::collect (the hits of [a, b), at most 32 a track) ─▶ per drum track DrumVoices ─▶ one mono channel ─▶ the mono clip's path (rack, strip, meter, bus)
   stopped: renderStoppedDrums, only while a voice sounds or its rack rings
tembra_drums_read (UI thread, every frame) ◀─Seqlock<tembra_drum_state>─ the applied table's version and the taps served, once per block
```

The contract is `specs/014-drum-sequencer/contracts/engine-c-abi-v12.md` ("Renderer rules" 1 to 12; the repeat's rules
13 to 17 are the next section) and `contracts/drum-sounds-and-timing.md` §3 to §5 for the levels and the timing.

- **The table** (`src/drums/drum_table.h`) is the ABI's `tembra_drum_table` byte for byte, with the serial of the
  arrangement it belongs to in the reserved word. `TransportRenderer::setArrangement` numbers every arrangement;
  `setDrums` stamps a table with the last number, or the next one for `with_next_arrangement`, and the callback applies
  a table only when the arrangement it renders has that number or a later one. Until then it renders from its own copy
  of the last applied table, so a table never meets an arrangement whose track indices it does not name. A track's
  `token` is its identity: another token at an index releases the voices there in 3 ms; an index that stops being a
  drum track ends them. Closing the transport clears the table, the voices and the taps; the kits stay.
- **Hits** (`drum_scheduler.*`, compiled with `-ffp-contract=off`): a hit's beat is
  `origin + r × period + bar × beatsPerBar + step × beats_per_step` plus a third of a step times `swing / 100` on odd
  steps, always from the clip's origin with whole-number factors and never by adding to the hit before it; its frame is
  `TempoMap::beatsToFrame`, and it sounds when that frame is in the stretch and its beat is inside the clip. So ten
  minutes in, a hit is on the frame the closed form names (`drum_scheduler_test`). `beatsPerBar` is the table's
  `steps_per_bar × beats_per_step`. Hits of one frame are yielded in the order of the sounds, so a Closed Hat comes
  before the Open Hat of the same step.
- **Voices** (`drum_voices.*`): sixteen a track, a sounding and a releasing instance per sound. Levels 0.251, 0.631
  and 1.0; a re-hit moves the sounding instance to the releasing place under a 3 ms raised cosine; a Closed Hat
  releases the Open Hat; a sound's gain and its audible bit are targets ramped over 10 ms, and a sound that is not
  audible still runs at gain 0. A voice holds a pointer into the kit it started with, so a kit change is heard from the
  next hit. A tap is a voice with the audible bit taken as 1.
- **Taps** start at the first frame of the block after the push, playing or stopped. One for an index that holds no
  drum track in the table the callback renders, or another track than the host's newest table had there when it was
  sent, is dropped; one whose sound has no sample is counted in `late_hits`. `triggers_served` counts the voices
  started. A tap sent inside the 5 ms of a pause's release waits for the block after it.
- **Stopped**, a track with a sounding voice is worked on as the armed track is for the monitored input: its rack and
  the master's are reset as they start, process the voices and ring out; every other rack stands still. Without a
  voice the stopped path is the one it was, to the bit. **Pause** ends every voice when the bus's 5 ms release is over;
  a **seek** releases them in 3 ms; nothing returns on resume.
- **The counters** join `tembra_audio_health` (72 bytes): `late_hits` (hits dropped by a full list of 32 and hits or
  taps whose sound has no sample), `inexact_passages` (the repeat's, below) and `drum_voices_max` (the most voices in
  one stretch of a block since the transport opened). They start at zero with every transport.
- **Kits** (`drum_kits.*`, host only): a slot is filled once and never freed or rewritten, which is what lets the
  callback hold a bare pointer; a second load of a filled slot is `TEMBRA_OK` without a look at the file. A file at
  another rate is resampled into the 48 kHz slot; a transport at another rate plays a set of its own, built once on
  the thread that opens it, and a sound loaded while it is open joins both.
- A project without a drum track takes none of the drums' branches and renders bit for bit as revision 11 did
  (`drums_renderer_test`'s first case; its checksums in `tests/fixtures/revision11_checksums.h` are never re-recorded).
- Build: `src/drums/*.cpp` is globbed into the core. `drum_scheduler.cpp` and `drum_voices.cpp` are in
  `TEMBRA_RT_SOURCES` (no trace scope; the drain of the taps and the rest of the callback's part are in
  `transport_renderer.cpp`, which is on that list already); `drum_kits.cpp` and `drums_abi.cpp` are host code.
- Tests: `drum_table_test` (the structs, the argument checks, a table and its arrangement at every interleaving, the
  token), `drum_scheduler_test`, `drum_voices_test` (the voices alone, then a kit change, pause, resume and seek
  through the renderer), `drum_trigger_test` (the taps, the fifo, the stopped path), `drum_kits_test`,
  `drums_abi_test` (the state errors, `tembra_drums_read`, the health struct, late hits, an edit behind the playhead)
  and `drum_alloc_test` (the allocation hook around every render call). `tests/drum_fixtures.h` builds tables and the
  test kits, whose sounds name their kit and sound by their height; `tests/drum_harness.h` holds the two stages, the
  renderer alone and the engine behind the ABI on the fake device.

## The repeat (feature 014, ABI revision 12)

```
host, under commands_: tembra_transport_set_repeat ─validateRepeatRule─▶ TripleBuffer<RepeatRule> (40 bytes: the rule, its sequence, what a publish the callback never took would have meant)
TransportRenderer::renderBlock, prologue (prepareRepeat): the newest rule ─▶ rule_ or pendingRule_ │ the span at the playhead (repeatSpanAt) │ the heads handed over │ will this span wrap?
   └─ RepeatExchange::order ─TripleBuffer<RepeatOrders>─▶ DiskStreamer::serviceLocked ─▶ RepeatHeadBuilder::service: per need a decoder (and stretcher) of its own, min(16 384, E − S) frames from S
        ◀─SpscFifo<const RepeatHeads*>─ deliver                                              tembra_transport_play ─▶ DiskStreamer::buildRepeatHeads, before the clock starts
        ─SpscFifo<const RepeatHeads*>─▶ retire (the builder frees)
renderPlaying: … │ cut at E − 240, E, S + 240 │ at E: wrapRepeat ─▶ the clock at S, ++passes, each source takes its entry (takeHead) and its stream is asked for what follows (follow), the click anchored to S's beat
renderSegment: pop(frame, …, headEpoch) reads the head while the frame is inside it, then the stream │ fadeClip: the clip's audio down to 0 before E and up from 0 after S, before the rack
tembra_drums_read ◀─ repeat_armed, passes, span_start_beats, span_end_beats │ tembra_transport_read ◀─ TransportRecord's last wrap (EngineCore::audibleSeconds)
```

The repeat of a pattern's bars on Pads: while the playhead is inside the rule's clip, playback that reaches the end of
the pattern's repetition it is in goes back to that repetition's start inside the same block. The contract is
`specs/014-drum-sequencer/contracts/engine-c-abi-v12.md`, "Renderer rules" 13 to 17, and
`contracts/drum-sounds-and-timing.md` §6. The callback's part is `src/transport/transport_repeat.cpp` (in
`TEMBRA_RT_SOURCES`), the builder's `src/transport/repeat_heads.cpp`; `repeat_rule.h`, `repeat_span.h` and
`repeat_heads.h` are shared by both.

- **The span** (`repeat_span.h`, rule 13): with `origin = clip_start − offset` and `k = floor((p − origin) / period)`,
  `[max(clip_start, origin + k × period), min(clip_end, origin + (k + 1) × period))`, in frames by
  `TempoMap::beatsToFrame`. None outside the clip, during a count-in or a take, or under 480 frames. The host never
  reads the clock: it publishes the rule's four numbers and the callback derives the span in every block.
- **Armed** means that the heads named by the span's start beat have been handed over. A wrap is decided in a block's
  prologue, never in its middle: `committed_` says the playhead will go back at `wrapEnd_`, and from 240 frames before
  that frame the clips' audio fades out. A span whose last 240 frames begin without that decision is played straight
  through, unless the playhead was just put there (a seek, a new tempo, play), which interrupts the clips by itself.
  A decision that is taken back while the fade runs (Loop off, another rule in place with another end) brings the
  clips up again from the level the fade had reached (`fadeInStart_ = 2 × position − E`), so nothing steps.
- **The wrap** (rule 14) cuts the block at `E`, also when `E` is the block's last frame: the clock is set to `S`, the
  click is anchored to the beat of `S` at that frame of the block, `passes` goes up and the rest is rendered from `S`.
  Drum voices and racks are not touched, so a crash and a reverb's tail ring across it; a hit at `S` sounds on every
  pass and one at or after `E` never.
- **Heads** (rule 15) are what makes a wrap exact for the audio of clips, whose fifos hold the stream after `E`. For
  every source the arrangement needs within `kFifoFrames` of `S` the builder decodes `min(kFifoFrames, E − S)` frames
  from `S` into one `RepeatHeads` object, through a decoder of its own and, for a clip that follows the tempo, a
  stretcher of its own, read in the calls a prime makes, so the entry is sample for sample what a prime at `S` puts into
  the fifo. An entry is named by the source's serial (a handle closed and opened again has another), its frame at `S`
  and its speed, and is taken only when all three are the callback's own. At the wrap a source with an entry is read
  from it and its stream is asked for what follows: a plain stream for the frame after the head, a stretched one for
  the head's first frame with the head's length to drop (`ClipSource::prime(origin, speed, discard)`), so head and
  continuation are one run of the stretcher. A source first needed later than a fifo's length after `S` is asked for
  as after a seek and is ready before it sounds. A source without a matching entry parks, is heard again when its prime
  is served, and the wrap is counted in `inexact_passages` unless a seek, a new tempo or a new arrangement was taken
  within the 9 600 frames before it. The sources' views of a head are good for one epoch, from a wrap to the next;
  an object goes back to the builder once neither the armed slot, the pending slot nor the views name it.
- **The builder** (`RepeatHeadBuilder`, under the streamer's work mutex, never `commands_`): works from the two orders
  the callback publishes (the rule's span and the place a pending rule takes over at), a few sources a pass so the
  fifos are refilled between them; an order that asks for the same work keeps its id and is not built twice, and what
  `tembra_transport_play` built is recognised when the callback's first block orders it. At most 8 objects are alive.
  The streamer's thread has stopped when a transport closes; `silence()` then forgets the pointers and the builder's
  destructor frees them. `tembra_transport_set_repeat`, called on the main thread under `commands_`, wakes the
  streamer through an atomic flag and never waits for a pass in progress; a wake lost between the loop's check and its
  wait costs that wait, 10 ms at most.
- **A replacing rule** (rule 16): beside a rule that is armed for the span at the playhead a new one waits. It takes
  over in place, with nothing jumping and `passes` going on, in the first prologue with heads for its own span at the
  playhead (at once when that span starts where the armed one does); with `at_span_end`, or without a span at the
  playhead, by a jump to its clip's start at the armed rule's first span end at which the heads for that place are
  there, `passes` starting again. Until then the armed span repeats. In every other state the new rule is the rule at
  once. `TransportRenderer::setRepeat` adds to a publish what one the callback never took would have meant: a clear in
  between, or a rule that was to wait for a span end.
- **Pause and stop** disarm: the heads go back, a pending rule becomes the rule, and `tembra_transport_play` arms
  again by building the heads for the span at the position before it starts the clock, also when the position is
  already primed. Closing the transport clears the rule.
- **The position** (rule 17): `TransportRecord` carries the last wrap (`wrapFrom`, `wrapTo`, and `wrapOffset`, where
  in the rendered stream it lay, counted from the block's first frame). `EngineCore::audibleSeconds` walks the
  latency back along that path, so the audible position is right in the span's last milliseconds and its first ones.
  A seek, a tempo change and four seconds forget the wrap.
- Without a rule none of this runs: no cut, no fade, no order, and the render is what it was to the bit.
- Tests: `repeat_span_test` (the span, the struct, the argument and state checks), `repeat_wrap_test` (500 passes on
  the frame, the other tracks against the unwrapped render, a tempo-following clip, a late clip, tails, the click),
  `repeat_heads_test` (the entries, the builder, arming on play and while playing, the replacing rule and a hundred
  replacements at random distances from a span's end, the grace, Loop off inside the fade, the audible position) and
  `drum_alloc_test` (a hundred wraps with replacements allocate nothing on the callback).

## Automation (feature 015, ABI revision 13)

```
host, under AutomationHost's own mutex: tembra_automation_set / tembra_automation_replace ─validate─▶ an immutable AutomationCurve per setting (header and points, copied)
                                           └─ the table by value (6 400 entries of 16 bytes, sorted by target, kind, effect, parameter; stamped with an arrangement serial) ─TripleBuffer<AutomationTable>─▶
TransportRenderer::renderBlock, prologue, after the arrangement and the mix parameters: takeAutomation (the old and the new entries walked together, one copy)
   ├─ a strip's volume and pan entries ─▶ StripAutomation, one per strip and one for the master
   └─ an effect's entries ─▶ EffectFeed, one in every slot of the effect pool
per stretch (renderSegment, the stopped paths): Span{frame, frames per beat, clock, still} ─▶ TrackStrip::process / MasterBus::finish with the follower, EffectRack::process with the span
tembra_automation_read (any thread): the tables published (the host's count) and ◀─Seqlock─ the table the callback applied last and its entries
host, on its next call: the retire list ─▶ a curve is freed once the callback applied a table without it and two blocks ended
```

The contract is `specs/015-automation/contracts/engine-c-abi-v13.md` ("Renderer rules" 1 to 15) and
`contracts/automation-sound-and-timing.md` (§1 the value at a place, §4 what is heard). A curve's formula exists three
times, here, in Kotlin's `core.automation` and in the oracle `tools/automation_oracle.py`; the generated
`tests/fixtures/automation_fixtures.h` holds this one to the oracle (`python3 tools/make-automation-fixtures.py`, never
edited by hand).

- **The value** (`curve_eval.h`, `travel_laws.h`): between two points the travel moves along the stretch's bend
  (`t = p / (x + √(x² + (1 − 2x)p))`, `s = 2(1 − t)t·y + t²`) and the law turns travel into the setting's value
  (linear, logarithmic, the compressor ratio's cubic, the fader's knots). At rest (before the first point, after the
  last, between equal values) the value is the point's stored number, bit for bit. Each follower has a `CurveCursor`:
  it walks forward with the place and is found again by a binary search (at most 12 halvings for 4 000 points) after
  a jump or a new entry. `movesIn` and `nextJump` look at most four points ahead; a denser stretch simply counts as
  moving. A follower reads a curve at a frame with `valueAtFrame`, which finds the stretch with the same millionth of
  a frame of slack: a point that lies on a frame is in force on that frame, although the frame divided by the frames
  of a beat can come out one step of a double before the point (frame 72 000 at 130 BPM is beat 3.25 to the last bit,
  and its quotient is a hair less). Without that a sudden change on such a frame would be written as one step of 32
  frames on a strip and at once in an effect, and a playhead standing on it would rest on the value before.
- **The table** (`automation_host.*`, `automation_table.h`): `set` replaces one setting's curve, `replace` all of
  them; every call builds new objects and publishes a new table, and the callback applies a table only when the
  arrangement it renders has the table's serial or a later one (the drums' rule). Taking it compares the old and the
  new entries' pointers and never follows an old one: a setting whose curve is another object is marked changed. The
  plain parameters (`MixParams`, the master's gain, `EffectParams`) go on being stored behind the curves, and a
  setting returns to its plain value in 10 ms when its entry goes. An entry whose effect handle is 0, unknown or stale
  is passed over.
- **A strip that follows** (`strip_automation.*`, `TrackStrip::follow`, `MasterBus::finish`): at rest it is given its
  values as a setter gives them, and only when they differ, so a flat curve is the plain setting at that value, bit
  for bit and at the same cost. Moving, it is rendered in steps on the transport's grid: a step ends at the next frame
  that is a multiple of 32, at a sudden change inside it, or where a running correction reaches zero; both ramps go
  in a straight line to the side gains of the step's end (`GainRamp::rampTo`), which the step's last sample holds.
  Rest or move is asked over the stretch widened to the grid steps it touches, and a step runs on across the ends of
  the stretches the renderer cuts, so a strip's output is the same sample for sample at every block size
  (`automation_timing_test`). The pan law's sine and cosine run only where the pan's value changed. The master is a
  strip with one side.
- **The correction** (`correction.h`): whatever is not continuous with what was written last (another curve object, a
  sudden change, a place that jumped while the follower sounds, a plain value or the audibility changed beside a
  moving curve) becomes an offset, the value written minus the exact one, that falls to zero in a straight line over
  480 frames at 48 kHz. A sudden change therefore begins on its own sample on a strip and is complete 10 ms later.
- **An effect that follows** (`effect_feed.h`, `Effect::stepSetting`, `EffectRack::follow`): the rack tells the feed
  the place of the first frame of each call of `process()`; at rest the feed has the effect's settings applied again
  with the resting values laid over the plain ones, only when one differs. At each control tick (every 32 frames) a
  setting a curve moves takes the exact value of the period's end plus the correction as its smoother's value
  (`SettingSmoother::snap`) in place of a step; what an effect does inside a period is feature 013's. A delay's time
  and a reverb's pre-delay take the exact value as the target of their 60 ms glide, a compressor's attack and release
  as a setter's value. The feed does not ask how a setting came to hold what it holds: at the first tick of a moving
  curve it compares the smoother's value with the curve and starts a correction only when they differ, so an effect
  that sounded before its entry came is taken up without a step and one that starts from `reset()` is on the curve
  from its first sample. An equaliser band whose gain a curve is moving stays in the sound where the curve passes
  0 dB; at rest on 0 dB its stage is out as under a hand. Choices and switches take a curve's value only at rest.
- **Asleep, stopped, jumped**: a strip whose track renders nothing in a stretch and an effect its rack passes over
  are given nothing and start from the exact value (the renderer's clock of frames put out tells who was heard up to
  here). While the transport stands every follower rests at the stopped playhead's place, so the monitored input and
  a pad tap sound with the values the controls show; a pause's 5 ms tail is rendered with the values of its own
  frames; frames before zero (a count-in) lie before every point; a seek while playing, the repeat's wrap and a tempo
  change (the playhead keeps its beat, so every point keeps its beat) are jumps of the place.
- **The counters** join `tembra_audio_health` (80 bytes): `automation_late` and `automation_curves_max`, the most
  entries in a table the callback applied since the transport opened. Closing the transport frees every curve and
  empties the table, the followers and the feeds.
- **`automation_late`** (rule 13) is measured where a follower writes: each cursor keeps the stretch of the last
  value its follower wrote (`CurveCursor::seen`), and at every value a follower writes from a curve (a strip's step
  and the correction that takes up a sudden change, `StripAutomation::exactAt`; an effect's tick and the settings it
  is given at rest, `EffectFeed::wrote`) `lateChanges` looks whether a sudden change, two points at one place with
  two values, lies between that stretch and the one the value is from. Such a change is written there for the first
  time, and it is counted when its place is more than 48 frames before the sample the value is written for. A strip's
  steps bound that at one frame and an effect's ticks write a change before its place, so the count stays at zero
  unless a step or a tick is not what rules 8 and 10 say. A cursor that is new (another entry: so a table that
  arrives with a sudden change behind the playhead), a jump of the place (a seek, the repeat's wrap, a tempo change,
  play and stop) and a follower that slept begin again without counting, and two points at one place with one value
  are no change. The work is one comparison a value written, and a look at no more than four points when a point was
  passed; where a follower passed more in one write the count is at least right. The followers hand their counts to
  the renderer after each stretch (`takeLate`, a rack for its effects' feeds), which adds them to the health record's
  number. Only the tests' build can make it count: `holdBackForTest` on a follower or a feed (under
  `TEMBRA_BUILD_TESTS`) lets a number of samples pass without a step or a tick being asked, and
  `automation_timing_test` reads exactly the changes that were passed more than 48 frames before the hold ended.
- A project without automation takes none of these branches: a strip, a rack and the master without an entry get the
  call they always got, and the render is bit for bit revision 12's (`automation_timing_test`'s first case; its
  checksums in `tests/fixtures/revision12_checksums.h` were recorded before any automation code existed and are never
  re-recorded).
- Build: `src/automation/*.cpp` is globbed into the core and compiled at `-O2` in every configuration, as the
  effects are. `strip_automation.cpp` is in `TEMBRA_RT_SOURCES`; the header-only real-time files (`curve_eval.h`,
  `travel_laws.h`, `correction.h`, `span.h`, `effect_feed.h`) are poisoned through the units that include them (that
  one, the renderer, the effects); `automation_host.cpp` and `automation_abi.cpp` are host code.
- Tests: `automation_eval_test` (the 57 fixture curves through three cursors, the laws, the cursor's search, a
  frame's value where a point lies on the frame, the late count by itself),
  `automation_abi_test` (revision 13, the sizes 32, 24, 16 and 80, every refusal, the state), `automation_table_test`
  (a table and its arrangement, changed entries, plain values behind curves, a stale handle, the retire rule),
  `automation_strip_test` (the follower alone: the fixtures at every step's end, segmentation, a sudden change on its
  frame, the 480-frame line, pan with volume, audibility, sleep, the master, the click after the bus),
  `automation_effect_test` (the feed alone with an effect that writes down its ticks, then one setting of each of the
  five effects, flat curves and block sizes), `automation_timing_test` (revision 12's bits without automation; with
  curves the four block sizes, a start inside a ramp, a seek, the repeat's wrap, stopped, a pause's tail, a count-in,
  a tempo change; the late counter at zero, counting under the seam for a strip, the master and an effect, and not
  counting a table that arrived late, a seek or a sleep; a sudden change on a frame whose quotient rounds below it at
  130 BPM) and `automation_realtime_test` (the allocation hook around every render call with
  a full table of 6 400 entries, and a flat curve's cost). `tests/automation_harness.h` builds curves in a line and
  holds the two stages, the renderer alone with a pool and a host of its own (`AutomationRig`) and the engine behind
  the ABI on the fake device (`AutomationSession`). `automation_render_timing_test` (the `engine.automationRender`
  section) arrives with the feature's performance instrumentation.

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
