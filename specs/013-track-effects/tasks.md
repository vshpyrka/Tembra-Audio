---

description: "Task list for feature 013, Track and Master Effects"
---

# Tasks: Track and Master Effects

**Input**: Design documents from `/specs/013-track-effects/`

**Prerequisites**: plan.md, spec.md (clarified 2026-11-11, amended 2026-11-12
after `/speckit-analyze`, FR-001–FR-072), research.md
(R1–R28), data-model.md (§1–§9), contracts/ (engine-c-abi-v9.md, effect-dsp.md,
curve-toolkit.md, effects-session.md, effects-ui.md, perf-instrumentation.md,
skills-and-audit.md), quickstart.md. Constitution v1.3.6 (effects are feature 013; Effects is
not a destination).

**Tests**: Required. Constitution III (test-first, non-negotiable): every implementation task
is preceded by the test that fails without it. Lanes, always with `--warning-mode all` from
`app/` and always through the `gradle-run` skill wrapper (Constitution VIII): `python3 -m
unittest discover -s app/tools/tests` (the oracle and the fixtures), `./gradlew
engineHostTest` (Catch2, host), `./gradlew checkAndroidHost` (JVM), `./gradlew checkIos
-Ptembra.iosSimulator="iPhone 18 Pro"` (simulator; also the iPad and the Duo),
`app/tools/gradlew-device.sh <serial> checkAndroidDevice` (one Android target per agent), `cd
app/perf && uv run pytest`. Kotlin tests never link the engine: `FakeAudioEngine` (extended
with the effects half), `FakeProjectRepository`, `ScriptedEffectTelemetry` (new). **Every
device run applies quickstart §3 first** (`tools/apply-device-run-conditions.sh <serial>`; the
black `Theme.Tembra.DeviceTest` window); the steps that make a sound are quickstart §5 to §9,
announced before they start. Serials are those of quickstart §2, checked on the day with `adb
devices -l`; no emulator is created.

**Bit-exactness** (plan, workflow notes): T008's "a project without effects is bit-exact to
revision 8" is written before the renderer is touched and stays green in every later task.

**Threads** (contracts/skills-and-audit.md §C): every effect call from the main thread is an
atomic store, an 80-byte seqlock copy or a create under a millisecond; the setters' timing
test under a held `commands_` (T024) and the facade cost test (T036) are written before the
ABI functions; the allocation hook lands with the first effect (T021); the audit file is T168.

**Skills** (Constitution VIII; contracts/skills-and-audit.md §A, §B): before writing or
reviewing any Kotlin or Compose task below, route through `using-chrisbanes-skills` and load
the owner named for the task's package: `kotlin-api-design` for `core.curve`, `core.effects`
and the seam; `kotlin-control-flow` for the edits and the three exhaustive `when`s;
`kotlin-concurrency-and-flow` for the session, `EffectsEngineSync`, `RackController` and the
ViewModels (one named launch, none in a constructor); `compose-state-and-effects` for the
state holders and screen wiring; `compose-component-design`, `compose-performance`,
`compose-animations`, `compose-focus-navigation` for every composable in `ui.effects`,
`ui.curve` and `ui.designsystem`; `compose-ui-testing-patterns` for every `uiTest` class;
`gradle-run` for every Gradle command. Each phase ends with a review task that records its
findings in `specs/013-track-effects/evidence/skill-review.md`.

**Delegation**: lane runs per target, screenshot captures and per-device perf rounds are
tasks for Sonnet-class sub-agents, one target each, given the serial, the exact commands,
quickstart §3 and the instruction to report failing test names verbatim; the engine, the
toolkit, the session, the plots and every review stay with the main agent; the five effects
(T048–T052) and the five plot tests (T096) may be split across agents in detached worktrees on
disjoint files with one integrator.

**Organization**: Setup fixes the names, the glyphs, the build lists, the copy, the oracle and
the bit-exactness guard. Foundational builds what every story needs behind tests: the curve
toolkit's mathematics, the five effects and the racks in the engine under C ABI revision 9,
the Kotlin seam, the effect model, the plot mathematics, the seven edits, the document and the
session's sync. Each user story is then an independently testable increment: US1 (a track's
rack in its settings, every effect usable by its knobs, a curve that follows them) is the MVP;
US2 the handles, the glide and the live readings; US3 the master; US4 chains; US5 the doors
and the two forms; US6 monitoring through effects; US7 the gallery; US8 presets; US9 windows,
pointer, keyboard and screen readers; US10 load and the overload notice. Polish carries the
journeys, the pipeline, the profile, the lanes and release builds on every target, the
measurements, the audit and review evidence, the documents that follow, the Stitch sync and
the labelled sessions.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an unfinished task)
- **[Story]**: US1–US10 from spec.md
- Every task names its files; paths are repository-relative

## Path Conventions

Gradle root `app/`. `CORE` = `app/shared/core/src/commonMain/kotlin/audio/tembra/core`,
`CORE_TEST` = `app/shared/core/src/commonTest/kotlin/audio/tembra/core`; `ENG` =
`app/shared/engine/src/commonMain/kotlin/audio/tembra/engine`, `ENG_TEST` =
`app/shared/engine/src/commonTest/kotlin/audio/tembra/engine`, `ENG_DEVTEST` =
`app/shared/engine/src/androidDeviceTest/kotlin/audio/tembra/engine`, `ENG_IOSTEST` =
`app/shared/engine/src/iosTest/kotlin/audio/tembra/engine`, `ENG_ANDROID` =
`app/shared/engine/src/androidMain/kotlin/audio/tembra/engine`, `ENG_IOS` =
`app/shared/engine/src/iosMain/kotlin/audio/tembra/engine`; `DATA_TEST` =
`app/shared/data/src/commonTest/kotlin/audio/tembra/data`; `UI` =
`app/shared/ui/src/commonMain/kotlin/audio/tembra/ui`, `UI_TEST` =
`app/shared/ui/src/commonTest/kotlin/audio/tembra/ui`, `UI_UITEST` =
`app/shared/ui/src/uiTest/kotlin/audio/tembra/ui`, `UI_HOSTTEST` =
`app/shared/ui/src/androidHostTest/kotlin/audio/tembra/ui`, `UI_IOS` =
`app/shared/ui/src/iosMain/kotlin/audio/tembra/ui`; `ENGINE` = `app/engine`; `FX` =
`app/engine/src/effects`; `ETEST` = `app/engine/tests`; `TOOLS` = `app/tools`; `PERF` =
`app/perf-benchmarks/src/main/kotlin/audio/tembra/perf`; `IOSPERF` =
`app/iosApp/TembraPerfTests`; `PIPE` = `app/perf/tracepulse`; `ANDROID` =
`app/androidApp/src/main/kotlin/audio/tembra/android`; `EVID` =
`specs/013-track-effects/evidence`; `SHOTS` = `specs/013-track-effects/screenshots`.

---

## Phase 1: Setup (base, catalogue, anchors, glyphs, build lists, copy, oracle, bit-exactness guard)

**Purpose**: the fixed names and lists every later task depends on, the oracle that both
languages are tested against, and the guard that the renderer without effects never changes
(research R19, R23, R25; contracts/perf-instrumentation.md, effect-dsp.md).

- [X] T001 Confirm the base: `git fetch origin`; if `origin/main` has moved past `dd057318`, merge it into `013-track-effects` keeping `.specify/memory/constitution.md` v1.3.6 and `specs/013-track-effects/`; run `./gradlew engineHostTest` and `./gradlew checkAndroidHost` green through `gradle-run` before any other task; create `SHOTS/NOTES.md` with the base commit and the attached targets (`adb devices -l`, `xcrun simctl list devices booted`), naming any target of quickstart §2 that is missing
- [X] T002 In `app/shared/engine/perf-catalogue.txt` add `TIMELINE_RACK_OPEN timeline timeline.rackOpen`, `TIMELINE_MASTER_RACK_OPEN timeline timeline.masterRackOpen`, `TIMELINE_EFFECT_ADD timeline timeline.effectAdd`, `TIMELINE_CURVE_DRAG timeline timeline.curveDrag`, `TIMELINE_KNOB_DRAG timeline timeline.knobDrag`, `TIMELINE_CURVE_GLIDE timeline timeline.curveGlide`, `TIMELINE_CARD_MOVE timeline timeline.cardMove`, `ENGINE_SETTING_APPLY engine engine.settingApply`, `ENGINE_RACK_PROCESS engine engine.rackProcess`, `AUDIO_BROKEN_OUTPUT counter audio.brokenOutput`, `AUDIO_OVERLOAD_NOTICES counter audio.overloadNotices`; add the nine entries to `ENG/perf/PerfSection.kt` and the two to `ENG/perf/PerfCounter.kt`; regenerate `ENGINE/include/tembra_trace_names.h` with `./gradlew :shared:engine:generateTraceNames -Ptembra.updateTraceNames=true`; set `ETEST/trace_shim_test.cpp` to expect 63 names; `PerfSectionCatalogueTest` green
- [X] T003 [P] In `UI/perf/PerfAnchors.kt` add the twenty-three anchors of contracts/perf-instrumentation.md (`timeline.track.menu.effects`, `mixer.master.fx`, `effects.section`, `effects.rack.on`, `effects.undo`, `effects.redo`, `effects.add`, `effects.picker.<type>`, `effects.card.<i>`, `effects.card.header.<i>`, `effects.card.on.<i>`, `effects.card.menu.<i>`, `effects.card.menu.<i>.<entry>`, `effects.plot.<i>`, `effects.handle.<i>.<handle>`, `effects.knob.<i>.<setting>`, `effects.chip.<i>.<choice>`, `effects.band.<i>.<b>`, `effects.band.on.<i>.<b>`, `effects.reduction.<i>`, `screen.masterEffects`, `masterEffects.close`, `projects.card.effectsLoad`; indexed ones as functions) and to its `all` list; set `UI_TEST/perf/PerfAnchorsCatalogueTest.kt` to 90
- [X] T004 [P] Run `app/tools/fetch-material-symbols.sh bolt equalizer compress waves repeat power_settings_new`; add `TembraIcon.Bolt`, `Equalizer`, `Compress`, `Waves`, `Repeat`, `Power` in `UI/theme/TembraIcon.kt`; add the six files to `UI_HOSTTEST/theme/IconAssetsTest.kt` (a glyph the pinned commit lacks is replaced by the nearest bundled one and noted in `SHOTS/NOTES.md`)
- [X] T005 [P] In `ENGINE/CMakeLists.txt` add `file(GLOB TEMBRA_EFFECTS_SOURCES CONFIGURE_DEPENDS src/effects/*.cpp)` to `target_sources` and `set_source_files_properties(${TEMBRA_EFFECTS_SOURCES} PROPERTIES COMPILE_OPTIONS "-O2")` (contracts/engine-c-abi-v9.md "Build"); in `ETEST/CMakeLists.txt` add to the test list `biquad_test.cpp`, `eq_effect_test.cpp`, `compressor_effect_test.cpp`, `distortion_effect_test.cpp`, `reverb_effect_test.cpp`, `delay_effect_test.cpp`, `effect_presence_test.cpp`, `effect_idle_test.cpp`, `effect_fuzz_test.cpp`, `effect_timing_test.cpp`, `effect_params_test.cpp`, `effect_pool_test.cpp`, `effects_abi_test.cpp`, `effect_rack_test.cpp`, `effects_renderer_test.cpp` (create each as a stub with its header comment and the Catch2 include so the list configures), and add every `src/effects/*.cpp` except `effects_abi.cpp` and `effect_pool.cpp` to `TEMBRA_RT_SOURCES` through a filtered glob; set `ETEST/engine_info_test.cpp` to expect ABI 9 and version "0.8.0" (red until T058)
- [X] T006 Add `UI/effects/EffectsCopy.kt` (every string of contracts/effects-ui.md "Copy": "Effects", "All effects", "Add effect", "A rack holds eight effects", the two empty-rack sentences, "Master", "Presets", "Default", "Custom", "Move up", "Move down", "Reset to default", "Remove", "%s removed", "Undo", "Undone: %s", "Redone: %s", "Unavailable effect", the overload sentence, the five names with their lines of FR-011, the setting names, the choices, the ten note values, "Effects · %d", "Master effects", "Open effects") and `UI/effects/EffectsTestTags.kt` (aliases of the T003 anchors with the helpers `card(i)`, `cardOn(i)`, `cardMenu(i)`, `menuEntry(i, entry)`, `plot(i)`, `handle(i, handle)`, `knob(i, setting)`, `chip(i, choice)`, `band(i, b)`, `bandOn(i, b)`, `reduction(i)`, dotted like `MixerTestTags`) (after T003)
- [X] T007 [P] Add `TOOLS/effects_oracle.py` (standard library only: the cookbook biquad coefficients and the magnitude formula, the compressor's gain computer, the saturator `S` and level factor `k`, the reverb's ring and highs levels, the delay's echo times and heights, the ten note values, the preset table, all exactly as contracts/effect-dsp.md states them) and `TOOLS/make-effect-fixtures.py` (cases: every default, every preset, the extremes of every setting; writes `ETEST/fixtures/effect_fixtures.h` and `CORE_TEST/effects/EffectFixtures.kt`; `--check` exits non-zero when either is stale); add `TOOLS/tests/test_effects_oracle.py` (a flat EQ is 0 dB at 31 third-octave frequencies; ratio 1 is the identity; drive 0 is the identity; for the three characters the −12 dB tone's level stays within −0.6…+2.6 dB over drive 0…1 in steps of 0.05 (FR-023); echo `n` is `mix·feedback^(n−1)`; both fixture files are up to date); run `python3 -m unittest discover -s app/tools/tests`; add the tool's row to `app/README.md`; add a step that runs the same command to the Linux job of `.github/workflows/ci.yml` (read `app/README.md` § CI and dependency updates first), so a stale fixture fails a pull request
- [X] T008 Move `Harness` out of `ETEST/transport_renderer_test.cpp` into `ETEST/renderer_harness.h` unchanged (`transport_renderer_test` green); in `ETEST/effects_renderer_test.cpp` write the first case, "a project without effects is bit-exact to revision 8": render feature 009's fixture arrangement (three tracks with different pans and gains, a master gain, one pause and resume, one seek) for 2 s at block sizes 96, 256 and 1024 and compare the output with checksums recorded now from the untouched renderer and stored in the test; it must stay green through every later task (after T005)

---

## Phase 2: Foundational (curve toolkit, effects and racks in the engine, ABI 9, seam, model, edits, document, session)

**Purpose**: everything more than one story needs, each guarded by a test written first. No
stream opens on a host machine: effects are tested as objects and the renderer runs against
`FakeAudioDevice`; the device and simulator lanes cover the real engine (research R3, R5 to
R19; contracts/curve-toolkit.md §A, engine-c-abi-v9.md, effect-dsp.md, effects-session.md).

**⚠️ CRITICAL**: no user story work starts until T074, T075 and T076 are green.

### Tests (write first, watch them fail)

- [X] T009 [P] `CORE_TEST/curve/CurveBuildTest.kt` and `CORE_TEST/curve/CurvePointTest.kt`: `moveTo`/`lineTo`/`quadTo`/`cubicTo` give the kinds and point counts, `toCurve()` is equal by content and never exposes its arrays, `isLeftToRight`, `smoothJoin` mirrors the incoming handle; `pointAt` at t = 0, 0.5, 1 of a known line, quadratic and cubic; a quarter circle from one cubic segment (handle length `4/3·tan(π/8)`) stays within 0.03 % of its radius at 1 000 fractions; `yAt(x)` agrees with `pointAt` within 10⁻⁴ on every left-to-right fixture; `directionAt` has unit length
- [X] T010 [P] `CORE_TEST/curve/CurveSplitTest.kt` and `CORE_TEST/curve/CurveBoundsTest.kt`: split anywhere then joined equals the original within 10⁻⁴ of the curve's size (200 seeded random curves, 20 fractions each); `slice(fromX, toX)` is the part between; `bounds` contains every point and touches the curve on each side within 10⁻⁴
- [X] T011 [P] `CORE_TEST/curve/CurveNearestTest.kt` and `CORE_TEST/curve/CurveFlattenTest.kt`: `nearest` is within 10⁻³ of the brute-force nearest (10 000 fractions) at 500 seeded positions and reports segment, t and distance; `flatten(tolerance)` never leaves the curve by more than the tolerance at 1, 0.25 and 0.05
- [X] T012 [P] `CORE_TEST/curve/ThroughPointsTest.kt`, `CORE_TEST/curve/HandleLimitTest.kt` and `CORE_TEST/curve/CurveMouldTest.kt`: `ThroughPoints.smooth` passes within 10⁻⁴ of each point for rows of 3 to 64 points; `ThroughPoints.monotone` never leaves the range of two neighbours and a falling row stays falling; `HandleLimit.box`, `axis`, `between`, `snap` and their combination in the order given; `movePoint` under a limit; `mould(segment, t, x, y)` puts the curve through the target at `t` for a quadratic and a cubic
- [X] T013 [P] `CORE_TEST/curve/CurveMorphTest.kt` (`at(0)` and `at(1)` are bit-exact to the raised forms; pairs with different segment counts and kinds; a 60-frame glide never moves a point by more than the largest end-to-end move divided by 20 between frames; two left-to-right curves stay left-to-right at every progress) and `UI_HOSTTEST/curve/CurveAllocationTest.kt` (JVM only, the one host-only test set that sees the toolkit: 10 000 calls of every `into:` member allocate nothing, measured with the thread's allocated bytes)
- [X] T014 [P] `ETEST/biquad_test.cpp`: the cookbook coefficients of the six band types (Low cut with one and two sections, Low shelf, Bell, Notch, High shelf, High cut) equal `fixtures/effect_fixtures.h` within 10⁻⁹; the magnitude at 31 third-octave frequencies is within 0.01 dB of the oracle; a linear path of 64 steps between two stable filters keeps its poles inside the unit circle; `interpolateTo` lands on the target exactly
- [X] T015 [P] `ETEST/eq_effect_test.cpp`: the swept-sine response of every equaliser fixture case is within 0.5 dB at the 31 frequencies (SC-003); a flat equaliser passes its input bit-exactly (bands at 0 dB and bands that are off are skipped); a band switch and a type change add no sample step above the input's own largest step plus 10⁻³; 24 dB/oct uses two sections (`Q` 0.5412 and 1.3066)
- [X] T016 [P] `ETEST/compressor_effect_test.cpp`: a steady tone after 2 s, for inputs −60…0 dB in 6 dB steps, is within 0.5 dB of every compressor fixture case; attack and release reach 63 % within 15 % of their times; a loud left and a quiet right get the same gain; ratio 1 is the identity within 0.01 dB; `readings()` returns the block's deepest reduction and its input peak
- [X] T017 [P] `ETEST/distortion_effect_test.cpp`: a slow ramp of 41 inputs with Tone at 20 kHz is within 2 % of full scale of the fixtures for Tube, Tape and Clip at drive 0.25, 0.5 and 1; a −12 dB sine keeps its positive peak within 0.5 dB and its level within −0.6…+2.6 dB at every drive step of 0.05 (FR-023); at drive 0, and at mix 0, the output is the input delayed by exactly `L` frames with `L` an integer ≤ 12 at 48 kHz; Tube leaves no DC (mean below 10⁻⁴ after 1 s)
- [X] T018 [P] `ETEST/reverb_effect_test.cpp`: after an impulse the 1 kHz octave band falls by 60 dB within 15 % of decay for 0.2 s, 1.8 s and 10 s; the 6 kHz band falls sooner as damping grows and at the same rate at damping 0; the first wet frame is within 2 ms of pre-delay for 0, 20 and 200 ms; a mono input gives different left and right (correlation below 0.9); mix 0 is the dry signal bit-exactly
- [X] T019 [P] `ETEST/delay_effect_test.cpp`: echo times within 1 ms for free times 110, 350 and 2 000 ms and for 0.25, 1 and 2 beats at 120 BPM and 4 beats at 40 BPM (6 s); the echo-to-echo drop within 0.5 dB at damping 0 for feedback 0.35 and 0.95; ping-pong alternates sides; a change of time and a change of tempo while echoes sound add no sample step above the signal's own largest step plus 10⁻³; feedback above 0.95 is clamped
- [X] T020 [P] `ETEST/effect_presence_test.cpp`: for each of the five effects on a 220 Hz sine, off, on and the 10 ms presence ramp add no sample step above the larger of the effect's own steady step and the sine's own, plus 10⁻³ *(restated 2026-11-18: an effect's own sound steps further than the plain sine, the distortion's 1.16 times at its default Drive; the case runs each kind at settings that are heard, the equaliser's defaults being flat)*; at presence 0 `process` is not called (a counting test effect, and a counting wrapper around each of the five); an effect switched on after being off starts from `reset()` with nothing from before; an effect whose lines hold the sound hears a passing sound come in with it and every other effect hears the whole of it (contracts/effect-dsp.md "Presence" as amended); the rack's ramp behaves the same
- [X] T021 [P] `ETEST/effect_idle_test.cpp` and `ETEST/effect_fuzz_test.cpp`: after input silence for `ringSeconds() + 0.5 s` and the 20 ms fade the output is exactly 0.0f and the effect's `process` is skipped until sound returns; ten thousand seeded random setting changes across the five effects on pink noise keep every sample finite and within ±4.0 *(restated 2026-11-18: each effect alone, on noise at a peak of −14 dBFS, the equaliser's at −66 dBFS; at full scale the settings' own ranges pass 4.0: a compressor's make-up is ×15.8, a delay at 95 % adds up to ×20, four bands at +18 dB to ×3981. That the output never passes full scale at any level is asserted through the renderer, SC-008's own words)*; an allocation hook active around `process()`, `apply()`, `reset()`, `setFramesPerBeat()` and `readings()` fails the test on any allocation (contracts/skills-and-audit.md "The callback"; `ETEST/alloc_hook.{h,cpp}`, the test binary's one `operator new`)
- [X] T022 [P] `ETEST/effect_timing_test.cpp` (`[effects][timing]`): one 256-frame block through a rack of the five effects at their defaults, 2 000 blocks of pink noise, timed with a steady clock inside `TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_RACK_PROCESS)`: the median under 10 % of the block's duration (0.53 ms) and no block over 50 % (each block at its quickest of up to three passes, so that a block the scheduler interrupted does not count), four times those bounds when `GITHUB_ACTIONS` is set, and the same bounds for the reference chain's presets (the default equaliser is flat and does no work); a second case times each effect alone and prints the table
- [X] T023 [P] `ETEST/effect_params_test.cpp` and `ETEST/effect_pool_test.cpp`: with four threads writing whole blocks while a reader copies, every copy is one whole write and the version is even after each; a stale generation and an unknown handle are refused; create, rack, destroy: destroy is refused while a published rack names the handle, the memory is freed two rendered blocks after the callback last saw it, at most 520 handles exist, closing the transport frees all, and `create` has touched every page of a delay's lines
- [X] T024 [P] `ETEST/effects_abi_test.cpp`: `TEMBRA_ERR_STATE` for every function without an open transport; `TEMBRA_ERR_ARGUMENT` for an unknown kind, a count above the kind's settings, a value that is not a number, an index beyond the kind, more than 8 handles in `tembra_rack_set`, a handle already in another rack; with `EngineCore::holdCommandsForTest()` held on a second thread for 200 ms every one of the nine functions returns within 1 ms (20 ms when `GITHUB_ACTIONS` is set); `sizeof(tembra_effect_levels) == 80`; extend `ETEST/audio_health_test.cpp` (`sizeof == 64`, `offsetof(broken_output) == 56`) and the size assertions of `ETEST/mixer_abi_test.cpp`
- [X] T025 [P] `ETEST/effect_rack_test.cpp`: effects process in table order (two marker effects); a new table ramps the leaving and moved effects out, adopts the order and ramps the entering and moved ones in within 20 ms with no step above the signal's own; effects that keep their place among the others are not ramped (a reverb's ring continues); a rack that is off or empty makes no `process` call; `idle()` only when every slot is idle; settings are applied once per render block from an even version
- [X] T026 [P] Extend `ETEST/effects_renderer_test.cpp` (with `renderer_harness.h`; each rule with the tests' own effects, and the cases that name an effect also with the engine's own, `[real]`; `REFERENCE_CHAIN_RMS_DB = −17.63`): a clip with a reverb rings past the clip's end and its track stops being processed once the rack is idle (a counter); a mono track panned hard left with an equaliser at 0 dB equals the same track without it within 10⁻⁶ (the source's pan law); the master's rack is before the master gain (a compressor's reduction does not depend on the master gain) and the click is after everything (click samples identical with a delay on the master); no rack is processed while stopped, play continues a ring, a seek while stopped resets every rack, a seek while playing resets none; a block holding a value that is not a number (a test effect) leaves as zeros with every rack reset and `broken_output` counted; a watched compressor's readings are published once per render block; a delay in beats follows a tempo change without a call; a one-sample click on a track carrying one of each effect set to pass the sound unchanged (drive 0, a flat equaliser, ratio 1, reverb and delay at mix 0) arrives exactly `L` frames (at most 12, under 1 ms) after the same click on a track without effects, and on the same frame once the distortion is switched off (SC-006, FR-052); with a +6 dB bell at the tone's frequency a track's meter reads 6 dB ± 0.1 higher, and the master's meter follows the master's rack (FR-010); with a distortion at Output +12 dB and a compressor at Make-up +24 dB on every track and on the master no output sample exceeds full scale (SC-008); the reference chain (a 220 Hz tone at −12 dB through one of each effect at the presets Warm Tube, Vocal Presence, Punchy, Small Room and Slapback) reaches a steady level after 5 s, which the test prints and holds as the constant `REFERENCE_CHAIN_RMS_DB` (SC-007)
- [X] T027 [P] Extend `ETEST/engine_core_state_test.cpp`: the nine effect functions return `TEMBRA_ERR_STATE` before `openTransport`; closing the transport clears every rack and watch slot and frees every effect; `FlushDenormals` is in force inside `onRender` (a test effect reads the floating-point control register) and restored after it
- [X] T028 [P] `CORE_TEST/effects/EffectRackTest.kt` (`Empty`, `MAX = 8`, `sounding` counts the effects that are on and is 0 while the rack is off), `DistortionSettingsTest.kt`, `EqSettingsTest.kt`, `CompressorSettingsTest.kt`, `ReverbSettingsTest.kt`, `DelaySettingsTest.kt` (the defaults of data-model §1; `values()` in the parameter order of contracts/effect-dsp.md; `clamped()` to its ranges), `NoteValueTest.kt` (the ten values in quarter notes; `beatsOf` doubles where the signature counts eighths; `nearest`), `EffectSettingTest.kt` (the laws Linear, Logarithmic and RatioCubic `1 + 19·u³`; `travelOf(valueOf(u)) == u` within 10⁻⁴; steps 0.5 dB, 1 %, one semitone, a hundredth of the travel; pages 6 dB, 10 %, one octave, a tenth; `format` gives "450 Hz", "3.2 kHz", "12 ms", "2.4 s", "+4.2dB", "−3.1dB", "4:1", "2.5:1", "64 %"); in `DelaySettingsTest.kt` also `withSync`: on from 350 ms at 120 BPM takes the triplet quarter (333 ms), off from a quarter at 120 BPM keeps 500 ms, off from a half note at 40 BPM keeps 2 000 ms (FR-034)
- [X] T029 [P] `CORE_TEST/effects/EffectPresetsTest.kt`: for each type "Default" first, then exactly the names of FR-061 in its order; every preset's values equal `EffectFixtures`' table; every preset differs from Default; `nameOf(default) == "Default"`, `nameOf(a preset) ==` its name, `nameOf(anything else) == null`
- [X] T030 [P] `CORE_TEST/effects/plot/BiquadTest.kt` (coefficients and magnitudes within 0.05 dB of `EffectFixtures` at 31 frequencies), `SaturatorTest.kt` (the 41-input ramp within 10⁻⁴; the identity at drive 0), `CompressorCurveTest.kt` (within 0.01 dB), `PlotAxisTest.kt` (`frequency` 20 Hz → 0 and 20 kHz → 1, `decibel`, the square-root `time` and `beats` axes and their inverses), and one `…PlotMathTest.kt` per effect for `fill`: `EqPlotMathTest` (241 points plus the bands' frequencies; a flat equaliser at y = 0.5; a node per band, on y = 0.5 for a type without gain), `DistortionPlotMathTest` (a line, one quadratic knee and a flat top per side; on the diagonal at drive 0 or mix 0), `CompressorPlotMathTest` (line, one quadratic with its control point at (T, T + M), line; cut at the top edge), `ReverbPlotMathTest` (the ring from pre-delay at height mix to pre-delay + decay, 24 falling points; the highs sooner with damping and equal at 0), `DelayPlotMathTest` (bars at n·time of height `mix·feedback^(n−1)`, dropped below 0.001; beat lines when in time; ping-pong sides)
- [X] T031 [P] `CORE_TEST/project/ProjectEditorEffectsTest.kt`: each of the seven edits applies as contracts/effects-session.md says and each rejection occurs (`UnknownTrack`, `UnknownEffect`, `RackFull` at the ninth effect, `EffectAtEnd`, `EffectTypeMismatch`, `EffectSettingOutOfRange`); an unknown effect accepts only remove and move; 200 seeded random edits followed by 200 undos through `EditHistory` return the first document exactly (SC-007)
- [X] T032 [P] `CORE_TEST/project/ProjectChangeTest.kt` (`between` names `EffectAdded`, `EffectRemoved`, `EffectMoved`, `EffectSwitched`, `RackSwitched`, `EffectSettingChanged` with the first setting that differs, then clips, tracks, tempo, signature, master volume and the project's fields in that order; null for equal documents) and extend `CORE_TEST/project/ProjectValidatorTest.kt` (`RackTooLong` above 8, `EffectSettingOutOfRange`, `EqBandCount` for other than four bands, a duplicate effect id)
- [X] T033 [P] Extend `DATA_TEST/projects/ProjectDocumentCodecTest.kt` (a document without the keys reads empty racks; a rack holding one of each type round-trips; `fieldOrderIsTheContractsWireOrder` ends Track with "pan", "effects" and Project with "countIn", "masterEffects"; the golden gains `"effects": { "on": true, "chain": [] }` on every track and `"masterEffects"`: update `DATA_TEST/projects/DemoProjectGolden.kt` and `specs/009-timeline-arranger/fixtures/demo-project.json`) and add `DATA_TEST/projects/EffectSerializerTest.kt` (the wire shape of contracts/effects-session.md; an effect of an unknown `type` survives a round trip with its object unchanged; unknown keys inside a known effect are ignored; a missing `settings` object reads the defaults; an out-of-range value makes the document `Invalid`, never `Malformed`)
- [X] T034 [P] Extend `ENG_TEST/FakeAudioEngineTest.kt`: `createEffect(3)=1`, `destroyEffect(1)`, `setRack(0,[1,2])`, `setRackOn(64,false)`, `setEffectOn(1,false)`, `setEffectParam(1,0,-18.0)`, `setEffectParams(1,n=24)`, `watchEffect(0,1)` and `readEffects` are recorded in `calls`; `scriptedEffects` fills `EffectLevels`
- [X] T035 [P] `ENG_DEVTEST/NativeAudioEngineEffectsTest.kt` and `ENG_IOSTEST/NativeAudioEngineEffectsTest.kt`: with the transport open, each kind is created; a 220 Hz clip through a compressor at threshold −30 dB on track 0 reads `readEffects` slot 0 reduction below −1 dB within 500 ms; `destroyEffect` is refused while racked and succeeds after `setRack(0, empty)`; the reference chain of T026 on track 0 reads `MixSnapshot.rmsDb(0, side)` within 0.1 dB of `REFERENCE_CHAIN_RMS_DB` after 5 s on both platforms (FR-068, SC-007; the constant is copied into both files, with the Catch2 case named as its source, when T056 makes T026 green, and the case fails on the missing reference until then); set both `NativeAudioEngineTest.kt` files to `abiVersion() == 9`
- [X] T036 [P] `ENG_DEVTEST/NativeAudioEngineEffectsCostTest.kt` and `ENG_IOSTEST/NativeAudioEngineEffectsCostTest.kt`: on the main thread 1 000 `setEffectParam` and 1 000 `readEffects` have a median under 50 µs and a maximum under 1 ms; ten `createEffect` of a delay have a median under 1 ms and none over 8 ms; extend `NativeAudioEngineBlockingDispatchTest` on both: none of the nine calls dispatches
- [X] T037 [P] `UI_TEST/session/EffectsEngineSyncTest.kt`: every row of the sync table of contracts/effects-session.md as the exact list of `FakeAudioEngine` calls: a bind clears the old handles, creates every effect and sets racks and switches; `AddEffect` → `createEffect`, `setRack`; `RemoveEffect` → `setRack` then `destroyEffect`; `MoveEffect` → `setRack`; `SetEffectOn`, `SetRackOn`; one knob → one `setEffectParam`; an equaliser node → two; more than four values (a preset) → one `setEffectParams`; a track move → `setRack` for the targets whose index changed, after `setArrangement`; `restore(before, after)` → the difference only; `SetTimeSignature` with a changed beat unit → the beats of every delay in time; `SetTempo` → nothing; an effect of an unknown type is never created and is left out of every `setRack` (FR-038)
- [X] T038 [P] Extend `UI_TEST/session/ProjectSessionTest.kt`: `aRunOfAdjustmentsOnOneEffectIsOneUndoStepUntilTheGroupCloses`, `adjustmentsOfTwoEffectsAreTwoSteps`, `interleavedAdjustmentsOfTwoSettingsOfOneEffectAreOneStepUntilTheGroupCloses` (two knobs of one card held together), `aChoiceIsItsOwnStep` (`SetEffectSettings`), `undoReturnsTheChange` (`ProjectChange`), `undoOfARemoveRestoresTheEffectAndRecreatesItInTheEngine`, `racksArePushedWhenATransportBindsOffTheMainDispatcher`

### Implementation

- [X] T039 [P] `CORE/curve/SegmentKind.kt` (`Line`, `Quad`, `Cubic`), `CORE/curve/CurvePoint.kt`, `CORE/curve/CurveBounds.kt`, `CORE/curve/CurveNearest.kt` (mutable, reused) and `CORE/curve/HandleLimit.kt` (`box`, `axis`, `between`, `snap`, `apply(x, y, into)`) per contracts/curve-toolkit.md §A
- [X] T040 `CORE/curve/MutableCurve.kt` (`kinds: ByteArray`, `coords: FloatArray` with a capacity; `reset`, `moveTo`, `lineTo`, `quadTo`, `cubicTo`, `set`, `toCurve`, `smoothJoin`) and `CORE/curve/Curve.kt` (immutable, equal by content; `segmentCount`, `kind`, `x`, `y`, `isLeftToRight`, `pointAt` by de Casteljau, `yAt` by binary search on the segments then 24 bisection steps, `directionAt`) (T009 green)
- [X] T041 `CORE/curve/Curve.kt`: `split(segment, t, left, right)`, `slice(fromX, toX, into)`, `bounds(into)` from the end points and the derivative's roots (T010 green)
- [X] T042 `CORE/curve/Curve.kt`: `nearest(x, y, into)` (the box as a fast reject, a coarse search, five-point refinement to an interval under 0.001) and `flatten(tolerance, into)` (recursive halving); `CORE/curve/MutableCurve.kt`: `movePoint(point, x, y, limit)` and `mould(segment, t, x, y)` (T011, T012's limit and mould parts green)
- [X] T043 [P] `CORE/curve/ThroughPoints.kt`: `smooth(xs, ys, count, into)` (Catmull-Rom tangents converted to cubic segments) and `monotone(xs, ys, count, into)` (Fritsch–Carlson tangents) (T012 green; after T040)
- [X] T044 `CORE/curve/CurveMorph.kt`: `prepare(from, to)` (both raised to cubics; split at each other's boundaries when both are left-to-right, otherwise the longest segment of the shorter halved until the counts match) and `at(progress, into)` allocating nothing (T013 green)
- [X] T045 [P] `FX/effect.h` (abstract `Effect`: `prepare(rate)`, `reset()`, `process(float* stereo, uint32_t frames)`, `apply(const float* values)`, `ringSeconds()`, `readings(float& reductionDb, float& inputDb)`), `FX/effect_params.h` (`EffectParams`: 24 `std::atomic<float>`, `enabled`, `version` odd while a block is written, `generation`; `static_assert` that `std::atomic<float>` is always lock-free), `FX/presence.h` (a 10 ms linear ramp with `target`, `value`, `atZero`), `FX/setting_smoother.h` (one-pole, 5 ms, stepped every 32 frames across calls), `FX/idle_gate.h` (silence against `ringSeconds() + 0.5 s`, a 20 ms fade), `FX/flush_denormals.h` (x86-64 `MXCSR` flush-to-zero and denormals-are-zero, AArch64 `FPCR` FZ; restored on scope exit), `FX/effect_levels.h` (the 80-byte record)
- [X] T046 [P] `FX/biquad.h`: coefficients and two `double` states per channel in transposed direct form II; the cookbook factories of contracts/effect-dsp.md "Parametric EQ"; `interpolateTo(other, frames)` (T014 green)
- [X] T047 [P] `FX/delay_line.h` (a power-of-two ring, linear-interpolated read, a cleared-from watermark so `reset()` is constant time) and `FX/oversampler.{h,cpp}` (two half-band linear-phase stages up and down; the round-trip latency `L` an integer ≤ 12 frames at 48 kHz, reported)
- [X] T048 [P] `FX/eq_effect.{h,cpp}`: four bands of one or two biquads, skipped at 0 dB or off, coefficients interpolated toward each new target, per contracts/effect-dsp.md "Parametric EQ" (T015 green; after T045, T046)
- [X] T049 [P] `FX/compressor_effect.{h,cpp}`: the gain computer and the stereo-linked detector of contracts/effect-dsp.md "Compressor", `readings()` (T016 green; after T045)
- [X] T050 [P] `FX/distortion_effect.{h,cpp}`: the saturator `S`, the level factor `k`, the path up → shaper → down → DC blocker (Tube) → Tone → mix with the dry input delayed by `L` → Output, the shaper skipped at drive 0, per contracts/effect-dsp.md "Distortion" (T017 green; after T045, T046, T047)
- [X] T051 [P] `FX/reverb_effect.{h,cpp}`: pre-delay, four all-pass diffusers, the eight-line network with Householder feedback and one absorption filter per line from decay and the highs' decay, the diffusers' direct path in the wet output, per contracts/effect-dsp.md "Reverb" (T018 green; after T045, T047)
- [X] T052 [P] `FX/delay_effect.{h,cpp}`: two 6.2 s lines, the time smoothed over 60 ms (free milliseconds or beats times the frames per beat given each block), damped feedback clamped at 0.95, ping-pong, per contracts/effect-dsp.md "Delay" (T019 green; after T045, T047)
- [X] T053 `FX/rack_table.h` (per target `count` and eight slot numbers for 65 targets, a plain value) and `FX/effect_pool.{h,cpp}` (520 `EffectParams` for the engine's life; `EffectSlot` with the `Effect`, its params, `Presence`, `IdleGate`, the last version applied; create with `prepare` and a touch of every page; retire and free two blocks after the last use; generations; free all on close) (T023 green)
- [X] T054 `FX/effect_rack.{h,cpp}`: the current and pending order, the rack's `Presence`, per slot once per block the settings from an even changed version, the presence ramp, the idle gate, `process(stereo, frames)` for any frame count 1…4096, `idle()`, `reset()`, the new-table choreography of renderer rule 6 (T020, T021, T025 green)
- [X] T055 [P] `ENGINE/src/mixer/track_strip.{h,cpp}`: `processStereo(in, balanceLaw, out, frames)` beside `process` (the source's law after a stereo rack); `ENGINE/src/mixer/master_bus.{h,cpp}`: `mix()` exposing the summed buffer before `finish` (the existing strip and bus tests green)
- [X] T056 `ENGINE/src/transport/transport_renderer.{h,cpp}`: renderer rules 1, 2 and 4 to 9 of contracts/engine-c-abi-v9.md (65 `EffectRack`s; the stereo pre-fader scratch and each track's last law; a track without a clip processed until its rack is idle; the master's rack on `bus_.mix()` before the master gain; settings and the rack table once per render block; the reset-on-next-play flag set by a seek while stopped; the finite guard and `broken_output`; the readings' seqlock; the tempo's frames per beat to the delays); rule 3 (the monitored input) is T130 (T026 green; T008 still green)
- [X] T057 `ENGINE/src/core/engine_core.{h,cpp}`: the `effects_` mutex, `createEffect`, `destroyEffect`, `setRack`, the lock-free setters, `watchEffect`, `readEffects`, none taking `commands_`; `FlushDenormals` around `onRender`; everything freed when the transport closes; `ENGINE/src/core/audio_health.{h,cpp}`: `broken_output` and `_reserved2` appended (64 bytes) (T024's sizes and T027 green)
- [X] T058 `ENGINE/include/tembra_engine.h`: revision 9 with the constants, the nine functions and `tembra_effect_levels` of contracts/engine-c-abi-v9.md and the two health fields; `FX/effects_abi.cpp`: the forwarders with their argument checks and `TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_SETTING_APPLY)` in the setters; `ENGINE/src/engine_info.cpp`: version 0.8.0, ABI 9 (T005's `engine_info_test`, T022 and T024 green)
- [X] T059 [P] `ENG/EffectsAudio.kt` (the nine members of data-model §2, each with its thread and bound in KDoc), `ENG/EffectLevels.kt` (`block: Long`, `reductionDb: FloatArray(8)`, `inputDb: FloatArray(8)`, `activeMask: Int`, `copyFrom`, `clear`), `ENG/AudioEngine.kt` (extends `EffectsAudio`), `ENG/perf/AudioHealth.kt` (`brokenOutput: Long`), `ENG/perf/AudioHealthPublisher.kt` (the two counters), `ENG/FakeAudioEngine.kt` (`effects`, `racks`, `rackOn`, `watched`, `scriptedEffects`, the `calls` entries), `UI/di/AppBindings.kt` (binds `EffectsAudio` from `AudioEngine`) (T034 green)
- [X] T060 `ENGINE/android/src/main/cpp/tembra_jni.cpp`: `nativeEffectCreate`, `nativeEffectDestroy`, `nativeRackSet`, `nativeRackSetEnabled`, `nativeEffectSetEnabled`, `nativeEffectSetParam`, `nativeEffectSetParams`, `nativeEffectsWatch`, `nativeEffectsRead(FloatArray, FloatArray, IntArray, LongArray)` filling the caller's arrays, and `broken_output` in the health reader; `ENG_ANDROID/NativeAudioEngine.android.kt`: the externs, the reused arrays and the nine overrides (after T058, T059)
- [X] T061 [P] `ENG_IOS/NativeAudioEngine.ios.kt`: one `nativeHeap.alloc<tembra_effect_levels>()`, the nine calls through cinterop, `brokenOutput` (after T058, T059)
- [X] T062 [P] `CORE/effects/EffectId.kt` (`@JvmInline @Serializable value class EffectId(val value: String)`), `EffectType.kt` (`Distortion`, `ParametricEq`, `Compressor`, `Reverb`, `Delay` with `wire` = `distortion`, `eq`, `compressor`, `reverb`, `delay` and `kind` = 1…5), `RackTarget.kt` (`Track(id: TrackId)`, `Master`), `DistortionCharacter.kt` (`Tube`, `Tape`, `Clip`), `EqBandType.kt` (`LowCut`, `LowShelf`, `Bell`, `Notch`, `HighShelf`, `HighCut` with `hasGain`, `hasWidth`, `hasSlope`), `EqSlope.kt` (`Db12`, `Db24`), `NoteValue.kt` (the ten of FR-034 with `quarterNotes`, `label`, `beatsOf(signature)`, `nearest`), `SettingLaw.kt` (`Linear`, `Logarithmic`, `RatioCubic`), `SettingUnit.kt` (`Percent`, `Hertz`, `Decibel`, `Milliseconds`, `Seconds`, `Ratio`, `Width`), `EffectSetting.kt` (`id`, `name`, `range`, `default`, `law`, `unit`, `travelOf`, `valueOf`, `step`, `page`, `format`); `CORE/project/IdGenerator.kt`: `effectId()`
- [X] T063 `CORE/effects/EffectSettings.kt` (sealed interface: `type: EffectType?`, `values(): FloatArray` in the ABI's order, `clamped()`, `settingsOf(type)`) and its six implementations, no `require` on any value: `DistortionSettings.kt` (`character: DistortionCharacter = Tube`, `drive: Float = 0.35f` in 0…1, `toneHz: Float = 8000f` in 500…20 000, `mix: Float = 1f` in 0…1, `outputDb: Float = 0f` in −24…+12), `EqBand.kt` (`on: Boolean = true`, `type: EqBandType`, `frequencyHz: Float` in 20…20 000, `gainDb: Float = 0f` in −18…+18, `width: Float = 1f` in 0.3…12, `slope: EqSlope = Db12`), `EqSettings.kt` (`bands: PersistentList<EqBand>` of exactly four; `Default` = Low shelf 100 Hz, Bell 400 Hz, Bell 2 500 Hz, High shelf 8 000 Hz, every gain 0 dB, every band on), `CompressorSettings.kt` (`thresholdDb = -18f` in −60…0, `ratio = 4f` in 1…20, `attackMs = 10f` in 0.1…200, `releaseMs = 150f` in 10…2 000, `kneeDb = 6f` in 0…24, `makeupDb = 0f` in 0…+24), `ReverbSettings.kt` (`decaySeconds = 1.8f` in 0.2…10, `preDelayMs = 20f` in 0…200, `damping = 0.4f` in 0…1, `mix = 0.25f` in 0…1), `DelaySettings.kt` (`sync: Boolean = true`, `note: NoteValue = Quarter`, `timeMs: Float = 350f` in 1…2 000, `feedback = 0.35f` in 0…0.95, `damping = 0.3f` in 0…1, `pingPong = false`, `mix = 0.3f` in 0…1; `withSync(on, tempo, signature)`: on takes `NoteValue.nearest` of the current time, off keeps the note's time at the project's tempo, at most 2 000 ms, FR-034), `UnknownEffectSettings.kt` (`wireType: String`, `raw: JsonObject`, no values for the engine) (after T062)
- [X] T064 `CORE/effects/Effect.kt` (`id: EffectId`, `on: Boolean = true`, `settings: EffectSettings`), `EffectRack.kt` (`on: Boolean = true`, `chain: PersistentList<Effect> = persistentListOf()`, `Empty`, `MAX = 8`, `sounding`), `EffectSerializer.kt` (reads `{id, type, on, settings}` as a `JsonObject`; the five known types through their own serializers with defaults; anything else to `UnknownEffectSettings`, written back as read), `EffectPreset.kt` (`name`, `settings`), `EffectPresets.kt` (`of(type)` with "Default" first and the values of contracts/effect-dsp.md "Presets"; `nameOf(settings)`) (T028, T029 green)
- [X] T065 [P] `CORE/effects/plot/PlotFrame.kt` (mutable, reused: at most 2 `MutableCurve`s, `points`, at most 7 `bars`, `markers`, `grid`, their counts), `PlotHandle.kt` (`id`, `horizontal`, `vertical`, `limit`), `PlotAxis.kt` (`frequency`, `decibel`, the square-root `time` and `beats`, their inverses), `Biquad.kt` (the cookbook factories and `magnitudeDb`), `Saturator.kt` (`shape`, `level`), `CompressorCurve.kt` (`outDb`) (after T040, T043, T063)
- [X] T066 `CORE/effects/plot/DistortionPlot.kt`, `EqPlot.kt`, `CompressorPlot.kt`, `ReverbPlot.kt`, `DelayPlot.kt`: `fill(settings, into: PlotFrame)` exactly as contracts/effect-dsp.md "Curve" states for each effect (`DelayPlot.fill` also takes the tempo and signature); handles, drags, steps and descriptions are T098 (T030 green)
- [X] T067 `CORE/project/AddEffect.kt` (`target`, `type`, `id: EffectId = IdGenerator.effectId()`), `RemoveEffect.kt`, `MoveEffect.kt` (`direction: MoveDirection`), `SetEffectOn.kt`, `SetRackOn.kt`, `SetEffectSettings.kt`, `AdjustEffect.kt`, `ProjectChange.kt`; `Track.kt` (`effects: EffectRack = EffectRack.Empty` appended after `pan`), `Project.kt` (`masterEffects: EffectRack = EffectRack.Empty` appended after `countIn`), `EditRejection.kt` (`UnknownEffect`, `RackFull`, `EffectAtEnd`, `EffectTypeMismatch`, `EffectSettingOutOfRange`), `ProjectEditor.kt` (the seven branches, no `else`), `ProjectValidator.kt` and `ValidationFailure.kt` (`RackTooLong`, `EffectSettingOutOfRange`, `EqBandCount`; effect ids in the duplicate set), `ProjectDerived.kt` (`rack(target)`, `effectCount(target)`, `effectsSounding(target)`, `anyEffectSounding`) (T031, T032, T033 green)
- [X] T068 [P] In `specs/009-timeline-arranger/contracts/project-document.md` add the fields `effects` (Track, after `pan`) and `masterEffects` (Project, after `countIn`) with the wire shape of contracts/effects-session.md, and the one exception to rule 3 (an effect of an unknown type is kept as it was read; feature 013); add a line to the document section of `app/README.md`
- [X] T069 `UI/session/EffectsEngineSync.kt`: `handles: MutableMap<EffectId, Int>` and the values last sent per handle; `bind(project)`, `apply(before, after, edit)`, `afterArrangement(project)`, `restore(before, after)`, `unbind()` per the sync table of contracts/effects-session.md, no coroutine of its own; an effect of an unknown type gets no handle (T037 green)
- [X] T070 `UI/session/ProjectSession.kt`: `coalesces` gains the seven branches (only `AdjustEffect` coalesces, with a preceding `AdjustEffect` of the same target and effect); `applyToEngine` gains them and calls the sync; `pushEngine` runs `bind` on `EngineDispatchers.blocking` inside the existing bind; `pushArrangement` calls `afterArrangement`; `restore` calls the sync's `restore`; `undo()` and `redo()` return `ProjectChange?`; `SetTimeSignature` re-sends the beats of delays in time (T038 green)
- [X] T071 Run `python3 -m unittest discover -s app/tools/tests`, `./gradlew engineHostTest` and `./gradlew checkAndroidHost` through `gradle-run`; fix until green with zero warnings
- [ ] T072 Run `./gradlew checkIos -Ptembra.iosSimulator="iPhone 18 Pro"` and `tools/gradlew-device.sh <pixel6 serial> checkAndroidDevice` (run conditions first) through `gradle-run` (T035, T036 on both); fix until green
- [X] T073 Skill review of Phase 2 (contracts/skills-and-audit.md §B): route `CORE/curve/*`, `CORE/effects/**`, `CORE/project/*`, `ENG/*`, `UI/session/*` through `using-chrisbanes-skills` (`kotlin-api-design`, `kotlin-control-flow`, `kotlin-concurrency-and-flow`); walk `FX/*` against "The callback" of §C; record findings and fixes in `EVID/skill-review.md` (created)
- [X] T074 Checkpoint gate: the oracle's tests and `engineHostTest` green (T007, T008, T014–T027), `effect_timing_test` inside its bounds with its per-effect table copied to `EVID/engine-timing.md`
- [X] T075 Checkpoint gate: `checkAndroidHost` green (T009–T013, T028–T034, T037, T038)
- [ ] T076 Checkpoint gate: `checkIos` on the iPhone 18 Pro and `checkAndroidDevice` on the Pixel 6 Pro green (T035, T036)

**Checkpoint**: curves can be built, measured and morphed; the engine plays the five effects in
racks on tracks and the master behind ABI 9 on both platforms, bit-exact without them; the
document holds racks; the session edits them and keeps the engine in step — user stories can
begin.

---

## Phase 3: User Story 1 - Put an effect on a track and hear it (Priority: P1) 🎯 MVP

**Goal**: "Effects" in a track's menu opens the track's settings at a section that holds the
rack; "Add effect" lists the five effects; each card has its switch, its knobs and chips and a
curve that follows them; the sound follows at once without clicks; each gesture is one undo
step with Undo and Redo in the section's header; the rack is saved with the project (spec
US1; FR-001, FR-002, FR-003, FR-008, FR-009, FR-011, FR-013 for the effect's switch, FR-014,
FR-016 to FR-021, FR-024, FR-026, FR-028, FR-031, FR-034, FR-050, FR-051, FR-057 for the menu
entry, FR-068).

**Independent Test**: quickstart §5 steps 1 to 3, 6 and 7 on the Pixel 6 Pro and the iPhone
18 Pro simulator: a distortion added from the track's menu, Drive turned, the switch, two
undo steps, the project reopened with the rack kept.

### Tests for User Story 1 (write first, watch them fail)

- [X] T077 [P] [US1] `UI_UITEST/designsystem/KnobTest.kt`: a vertical drag turns the whole travel in 200 dp and calls `onSettled` once per gesture; a double tap calls `onTravel(home)` and turns the pointer through an `Animatable` (frozen clock), jumping under reduce motion; the wheel moves one `step`; Up, Right, Down, Left, Page Up, Page Down and Home; a key or wheel step ends with `onStepped`, which is `onSettled` unless given (`PanKnob` keeps settling every step), and a knob disposed while it is held calls `onSettled` (FR-006, FR-014); `progressBarRangeInfo` and `setProgress`; `stateDescription` is the readout; `KnobOrigin.Centre` lights the arc from the centre (a pixel probe); hover and focus through an injected `MutableInteractionSource`; a 44 dp touch area; `UI_UITEST/designsystem/PanKnobTest.kt` stays unchanged and green
- [X] T078 [P] [US1] `UI_UITEST/curve/CurvePathTest.kt`: a `Curve` written twice into the same `Path` has the same bounds; a pixel probe on the stroke of a known cubic; `PlotTransform` maps the unit square to pixels and back within half a pixel
- [X] T079 [P] [US1] `UI_TEST/effects/RackControllerTest.kt` (the mapping to `RackUi`: title, `on`, each `EffectUi` with name, caption "Default" or "Custom", `on`, `sounds`, `open`, `isFirst`, `isLast`, `canAdd` false at eight, tempo and signature; `add`, `setOn`, `adjust`, `choose`, `settled`, `toggleCard`, `selectBand`, `undo`, `redo` produce exactly the session calls of contracts/effects-session.md; undo and redo refused while a take runs; `stepSettled` closes the edit group 500 ms after the last key or wheel step, so a run of steps is one undo step, FR-014), `UI_TEST/effects/RackViewStoreTest.kt` (a state per target, its scroll offset included; cleared when another project opens; an added card opens; where `singleOpen` holds, opening one collapses the other and the latest opened stays), `UI_TEST/effects/RackLayoutTest.kt` (the four rows of the layout table of contracts/effects-ui.md)
- [X] T080 [P] [US1] `UI_UITEST/effects/EffectCardTest.kt` (the open form: header with glyph, name, caption and switch, the plot, the knobs; the collapsed form: one 56 dp row with the miniature; a tap on the header toggles; an effect that does not sound is dimmed and stays editable; tags) and `UI_UITEST/effects/EffectRackSectionTest.kt` (an empty rack shows its sentence and "Add effect"; the picker lists the five types with their lines; adding opens the card and brings it into view; at 360 dp one card is open at a time; Undo and Redo show when `showHistory`; every effect's knobs are present in the order of contracts/effect-dsp.md; the equaliser's rows select a band, its Frequency, Gain and Width knobs act on that band, a knob the band's type does not use is disabled; the chips for the character, the band's type and slope, Sync and Ping-pong; the Sync chip switches through `withSync` with the rack's tempo and signature), and in `EffectCardTest` for each of the five types a pixel probe finds the curve of the default settings on the plot and, after one changed setting (Drive 80 %, a band's gain +6 dB, Threshold −30 dB, Decay 4 s, Feedback 60 %), the new curve and no longer the old one (US1 scenario 3)
- [X] T081 [P] [US1] Extend `UI_TEST/tracksettings/TrackSettingsViewModelTest.kt` (`uiState.rack` follows the project; `canUndo` and `canRedo`; a knob gesture is one undo step; `open(trackId)` re-points the controller), `UI_UITEST/tracksettings/TrackSettingsScreenTest.kt` (the rack in place of the sentence, the old "no clickable descendant" assertion replaced; opened with `section = Effects` the section's header is at the top of the viewport; shown again without a door, on the hand-off from the inline form, the screen is where its rack was last scrolled to, FR-007) and `UI_UITEST/tracksettings/TrackSettingsInlineRowTest.kt` (the section in the inline row; with `section = Effects` it is brought into the track list's view)
- [X] T082 [P] [US1] Extend `UI_TEST/timeline/TimelineViewModelTest.kt` (`openTrackEffects(id)` selects the track; under 840 dp it asks the shell for `TrackSettingsKey(id, Effects)`; from 840 dp it sets `expandedTrack` and bumps `expandedSection`), `UI_TEST/navigation/ShellViewModelTest.kt` (the key carries its `section`) and `UI_UITEST/timeline/TrackHeaderTest.kt` and `UI_UITEST/mixer/MixerStripTest.kt` (the menu shows "Effects" after "Track settings" with tag `timeline.track.menu.effects` and calls `onTrackEffects`)

### Implementation for User Story 1

- [X] T083 [US1] `UI/designsystem/Knob.kt`, `KnobDefaults.kt`, `KnobOrigin.kt` per contracts/effects-ui.md (`Knob(travel, onTravel, onSettled, description, readout, modifier, origin, step, page, home, onStepped = onSettled, enabled, interactionSource, testTag, section = TIMELINE_KNOB_DRAG)` with `PanKnob`'s drawing, gestures, wheel, keys, hover, focus ring, tooltip and semantics over a 0…1 travel, the animated pointer on a jump, `onStepped` after a key or wheel step and `onSettled` from a held knob as it is disposed); `UI/designsystem/PanKnob.kt` becomes a caller of `Knob` with `KnobOrigin.Centre` and `TIMELINE_PAN_TURN` (T077 green)
- [X] T084 [P] [US1] `UI/curve/PlotTransform.kt` and `UI/curve/CurvePath.kt` (`Curve.writeTo(path, transform)` and the same for `MutableCurve`: `rewind`, `moveTo`, `lineTo`, `quadraticTo`, `cubicTo`) (T078 green)
- [X] T085 [P] [US1] `UI/effects/RackUi.kt`, `EffectUi.kt` (both `@Immutable`, the fields of data-model §4), `RackViewState.kt`, `RackLayout.kt` (`columns`, `singleOpen`, `plotBeside`, `from(width, height)`), `RackCallbacks.kt` (the sixteen lambdas of data-model §4 and `None`), `RackMessage.kt`
- [X] T086 [US1] `UI/effects/RackViewStore.kt` (`@SingleIn(AppScope)`; a state per target for the open project; cleared on another project) and `UI/effects/RackController.kt` (the mapping and the intents `add`, `setOn`, `adjust`, `choose`, `settled`, `stepSettled` (the 500 ms close, launched in the owner's scope as the one named launch), `toggleCard`, `selectBand`, `undo`, `redo`; no launch in its constructor) (T079 green)
- [X] T087 [US1] `UI/effects/PlotStyle.kt` (strokes, colours and pixel sizes resolved once per theme and density, the tokens of contracts/effects-ui.md "Design conformance"), `UI/effects/EffectPlot.kt` (grid and labels measured once, the curves of the effect's `PlotFrame` through one reused `Path` each, bars, markers and the equaliser's area, redrawn from the settings in the draw phase; handles and the glide are T102) and `UI/effects/EffectMiniature.kt` (72 × 24 dp, no handles, no grid) (after T084, T085)
- [X] T088 [US1] `UI/effects/KnobField.kt` (a `Knob` over its name and value, at least 64 dp wide, `onStepped` passed on), `UI/effects/EffectKnobs.kt` (a `FlowRow` of `KnobField`s from `EffectSettings.settingsOf(type)` and the type's `TembraChipRow`s; a knob's `onStepped` is the rack's `onStepSettled`, and the Sync chip chooses `withSync`) and `UI/effects/EqBandRows.kt` (one row per band with number, type, values and the band's switch) (after T083)
- [X] T089 [US1] `UI/effects/EffectCardHeader.kt`, `EffectCard.kt` (`TembraCard`; the body inside `AnimatedVisibility(expandVertically / shrinkVertically)`; the dim through `graphicsLayer { alpha }`), `EffectPicker.kt` (`TembraMenu` of the five types), `AddEffectButton.kt`, `RackHeader.kt` (the title and, when `showHistory`, Undo and Redo as `TransportButton`s; the rack's switch is T115) and `EffectRackSection.kt` (the header, the cards, the button; never scrolls by itself) (T080 green)
- [X] T090 [US1] `UI/tracksettings/TrackSettingsForm.kt` (the section in the placeholder's place before "Delete track"; remove `UI/tracksettings/EffectsPlaceholder.kt` and `TimelineCopy.effectsLater`), `TrackSettingsUiState.kt` (`rack`, `canUndo`, `canRedo`, `showSection`), `TrackSettingsCallbacks.kt` (`rack: RackCallbacks`), `TrackSettingsViewModel.kt` (a `RackController` re-pointed by `open`, the history flags), `TrackSettingsScreen.kt`, `TrackSettingsScreenContent.kt` and `TrackSettingsInlineRow.kt` (the section brought into view when `showSection` changes; the screen's scroll offset written to the `RackViewStore` and restored when the screen is shown without a door), `TrackSettingsKey.kt` (`section: SettingsSection = Top`), `TrackSettingsTestTags.kt`; `Modifier.traceFirstDraw(TIMELINE_RACK_OPEN)` on the section's header and `TIMELINE_EFFECT_ADD` from `add` to the new card's first draw (T081 green)
- [X] T091 [US1] `UI/timeline/components/TrackMenu.kt` (the "Effects" entry after "Track settings", id `effects`, an `onEffects` lambda) and its three call sites `TrackHeader.kt`, `TrackHeaderCompact.kt` and `UI/mixer/MixerStrip.kt`; `UI/timeline/TimelineCallbacks.kt` (`onTrackEffects`), `TimelineViewModel.kt` (`openTrackEffects`), `TimelineViewState.kt` (`expandedSection`), `TimelineScreen.kt` (the routing by `layout.inlineSettings`); `UI/navigation/ShellViewModel.kt` (`openTrackSettings(trackId, section)`) with its plumbing through `NavigationShell.kt`, `NavigationShellContent.kt`, `TembraNavDisplay.kt` and `DestinationContent.kt` (T082 green)
- [ ] T092 [US1] Run `checkAndroidHost`, `checkIos` (iPhone 18 Pro) and `checkAndroidDevice` (Pixel 6 Pro) through `gradle-run`; quickstart §5 steps 1 to 3, 6 and 7 by hand on the Pixel 6 Pro and the simulator (the listening announced); capture `SHOTS/android/pixel6pro/effects-distortion-360.png` and `effects-rack-360.png` with `android screen capture`
- [X] T093 [US1] Skill review of Phase 3: `UI/designsystem/Knob.kt`, `UI/curve/*`, `UI/effects/*`, `UI/tracksettings/*`, `UI/timeline/*` through `using-chrisbanes-skills` (`compose-component-design`, `compose-performance`, `compose-state-and-effects`, `compose-animations`, `compose-ui-testing-patterns`); findings into `EVID/skill-review.md`

**Checkpoint**: a track carries effects on both platforms, every setting is reachable by a
knob or a chip, each gesture is one undo step and the rack is saved — the MVP.

---

## Phase 4: User Story 2 - See the sound as a curve and shape it by touch (Priority: P1)

**Goal**: every plot has the handles of contracts/effect-dsp.md, dragged under the finger
within the same frame; a jump (a chip, a double tap, undo) glides the curve from the shape on
screen; reduce motion snaps; the compressor shows its live reduction and a marker on its curve
(spec US2; FR-022, FR-025, FR-027, FR-029, FR-030, FR-032, FR-035, FR-037, FR-043 to FR-049).

**Independent Test**: quickstart §6 on the Pixel 6 Pro and the iPhone 18 Pro simulator with
one of each effect in a rack and the project playing.

### Tests for User Story 2 (write first, watch them fail)

- [X] T094 [P] [US2] `UI_UITEST/curve/CurveGlideTest.kt` (with a frozen clock the middle frame lies between the two shapes; a new target during a glide continues from the frame then on screen; `snapTo` shows the target on the next frame; under reduce motion `glideTo` jumps) and `UI_UITEST/curve/CurveHandleTest.kt` (a drag in two directions after the touch slop; a `HandleLimit`; `onSettled` once, also when a held handle is disposed; `onStepped` after a key or wheel step; the arrow keys, Page Up, Page Down and Home, each consumed; `progressBarRangeInfo`, `setProgress` and custom actions; hover and focus through an injected interaction source; a 44 dp box placed at its point)
- [X] T095 [P] [US2] Extend the five `CORE_TEST/effects/plot/…PlotMathTest.kt`: `handles` (ids, their settings and limits as contracts/effect-dsp.md "Handles"); `drag` changes exactly the handle's settings, clamped to their ranges (an equaliser node sets frequency and gain inside the plot; the threshold handle sideways; the ratio handle present only while the threshold is at most −3 dB; the ring's end, the marker and the ring's start; the first echo stepping through the ten note values when in time; the second echo's feedback; the distortion's handle by bisection); `step` moves by FR-019's steps along each direction; `describe` gives the settings in words
- [X] T096 [P] [US2] `UI_UITEST/effects/DistortionPlotTest.kt`, `EqPlotTest.kt`, `CompressorPlotTest.kt`, `ReverbPlotTest.kt`, `DelayPlotTest.kt`: each handle's drag reports the right settings through `onAdjust` and `onSettled` once; a drag that starts off a handle reports nothing and is not consumed (the host scrolls); a double tap on a handle returns its settings to their defaults (an equaliser node: the gain to 0 dB); a pinch and the wheel set the selected band's width; a pressed, dragged or focused handle shows its readout bubble; a pixel probe on the curve; with a frozen clock a chip's jump shows a middle frame and, under reduce motion, the end frame at once; while a control of the card is held the plot snaps; an opening card draws its curve in from the plain shape; in `EqPlotTest` a tap on a node selects its band, the node of a band that is off is hollow (a pixel probe at its centre), and a pinch or the wheel on a selected cut band toggles its slope (FR-025 to FR-027); in `CompressorPlotTest` the ratio handle is absent above a threshold of −3 dB (FR-029)
- [X] T097 [P] [US2] `UI_UITEST/effects/ReductionMeterTest.kt` with the new `UI_UITEST/effects/ScriptedEffectTelemetry.kt` (the bar follows scripted readings from 0 to −24 dB, rests at 0 without sound, `stateDescription` from the mirror, one read per frame; the compressor's marker at the scripted input level and absent when the effect does not sound); extend `UI_TEST/session/ProjectSessionTest.kt` (`watchEffect` hands out slots 0…7 and −1 to a ninth; holders are counted; `unwatchEffect` clears the engine's slot; `effectTelemetry` reads the engine once per frame time) and `UI_TEST/effects/RackControllerTest.kt` (`EffectUi.watchSlot` for an open compressor; `onHeld` marks the card whose control is held)

### Implementation for User Story 2

- [X] T098 [US2] `CORE/effects/plot/DistortionPlot.kt`, `EqPlot.kt`, `CompressorPlot.kt`, `ReverbPlot.kt`, `DelayPlot.kt`: `handles`, `drag(settings, handle, x, y)`, `step(settings, handle, dx, dy)` and `describe(settings)` (T095 green)
- [X] T099 [P] [US2] `UI/curve/CurveGlide.kt`: an `Animatable<Float>` progress, the prepared `CurveMorph`s, the start and end points, bars and markers, one scratch `MutableCurve` per curve; `glideTo(frame)` with `tween(motion.standardDuration, motion.standardEasing)`, `snapTo(frame)`, `frame()` read in the draw phase
- [X] T100 [P] [US2] `UI/curve/CurveHandle.kt`: a 44 dp focusable box at a point of the frame through `offset { }`, its pointer input (touch slop in any direction, then drag, inside `PerfTrace.animation(TIMELINE_CURVE_DRAG)`), hover, focus ring, tooltip, readout bubble, keys and adjustable semantics; `onSettled` at a release and from a held handle as it is disposed, `onStepped` after a key or wheel step (T094 green with T099)
- [X] T101 [US2] `UI/session/EffectTelemetry.kt` (`fun interface`, one read per distinct frame time); `UI/session/ProjectSession.kt` (`effectTelemetry`, `watchEffect(id): Int`, `unwatchEffect(slot)`); `UI/effects/RackController.kt` (`onHeld`, the watch slot of an open compressor) (T097's session and controller parts green)
- [X] T102 [US2] `UI/effects/EffectPlot.kt`: one `CurveGlide` per plot with `LaunchedEffect(effect.settings)` gliding on a jump inside `PerfTrace.animation(TIMELINE_CURVE_GLIDE)` and snapping while a control of the card is held or under reduce motion; the `CurveHandle` children of the type's `PlotHandle`s calling `drag` and `step`; the draw-in on opening (FR-045); the double tap; the equaliser's pinch and wheel; the selected band's readout (T096 green)
- [X] T103 [P] [US2] `UI/effects/ReductionMeter.kt` (the bar, six marks and the number, read in `drawBehind` on its own `graphicsLayer` with `rememberFrameTick`), `UI/effects/EffectLevelMirror.kt` (10 Hz, semantics only), the compressor's marker in `UI/effects/EffectPlot.kt`, and the `DisposableEffect(effect.id)` that takes and releases the watch slot (T097 green)
- [ ] T104 [US2] Run the three lanes through `gradle-run`; quickstart §6 steps 1 to 6 by hand on the Pixel 6 Pro and the simulator (the listening announced); step 7: a 120 fps screen capture of steps 1 to 3 with `show_touches` on, stepped through frame by frame, the result in `EVID/motion.md` (FR-043); capture the five open cards at 360 dp into `SHOTS/android/pixel6pro/`
- [X] T105 [US2] Skill review of Phase 4: `UI/curve/*`, `UI/effects/EffectPlot.kt`, `ReductionMeter.kt`, `CORE/effects/plot/*` through `using-chrisbanes-skills` (`compose-performance` with its deferred-reads reference, `compose-animations`, `compose-focus-navigation`, `kotlin-api-design`); findings into `EVID/skill-review.md`

**Checkpoint**: the curve is the control: handles, glides, readings, on both platforms.

---

## Phase 5: User Story 3 - Polish the whole mix on the master (Priority: P2)

**Goal**: an "FX" button on the mixer's master strip opens a screen titled "Master" with the
master's rack, the transport bar and the same rules as the track settings screen (spec US3;
FR-004, FR-005, FR-010, FR-059, FR-060).

**Independent Test**: quickstart §7 step 1 on the Pixel 6 Pro and the iPhone 18 Pro simulator.

### Tests for User Story 3 (write first, watch them fail)

- [X] T106 [P] [US3] `UI_TEST/effects/MasterEffectsViewModelTest.kt` (`uiState.rack` is the master's with the title "Master"; the transport intents; the history flags; opening and leaving the screen changes neither the arm, the monitoring nor a running take, 010 FR-001 and FR-022), `UI_UITEST/effects/MasterEffectsScreenTest.kt` (a back button and the title, the section, the transport bar reachable, tag `screen.masterEffects`; opened again it is where it was last scrolled to, FR-007), extend `UI_UITEST/mixer/MasterStripTest.kt` (the "FX" button in the 36 dp row with its count, lit when an effect sounds, tag `mixer.master.fx`, a touch target of at least 44 dp as the strips' Solo and Mute have, calling `onMasterEffects`; the fader still at least `MinThrow` in the 400 dp box; the "nothing else" assertion replaced), `UI_TEST/navigation/ShellViewModelTest.kt` (`nested` holds either key; `back()` pops it first; `select()` drops it; `openMasterEffects()` is ignored off Timeline; with either nested screen on top, choosing another destination while the project plays asks feature 009's question, and `back()` leaves the mixer sheet open as it was, FR-005 and FR-060), `UI_TEST/timeline/TimelineViewModelTest.kt` (`MasterUi.effects` and `effectsSounding`); `UI_TEST/tracksettings/TrackSettingsViewModelTest.kt` stays green across T107

### Implementation for User Story 3

- [X] T107 [US3] `UI/effects/NestedTransport.kt`: the `TransportUiState` mapping and the transport intents extracted unchanged from `UI/tracksettings/TrackSettingsViewModel.kt`, which now uses it
- [X] T108 [P] [US3] `UI/effects/MasterEffectsKey.kt` (a `NavKey` data object), `MasterEffectsUiState.kt`, `MasterEffectsViewModel.kt` (`@Inject @ContributesIntoMap(AppScope::class) @ViewModelKey`; a `RackController` on `RackTarget.Master`, `NestedTransport`); its entry in `UI_UITEST/navigation/TestViewModelFactory.kt`
- [X] T109 [US3] `UI/effects/MasterEffectsScreenContent.kt` (the settings screen's frame: back and "Master", the section in `verticalScrollWithScrollbar` with its scroll offset kept in the `RackViewStore`, the `TransportBar`) and `MasterEffectsScreen.kt` (the wiring; `Modifier.traceFirstDraw(TIMELINE_MASTER_RACK_OPEN)` on the section's header)
- [X] T110 [US3] `UI/navigation/ShellUiState.kt` (`nested: NavKey?` in place of `trackSettings`), `ShellViewModel.kt` (`openMasterEffects()`, `closeNested()`, `back()`), `TembraNavDisplay.kt` (`entry<MasterEffectsKey>`), `NavigationShell.kt`, `NavigationShellContent.kt`, `DestinationContent.kt` and `UI/timeline/TimelineScreen.kt` (`onOpenMasterEffects`)
- [X] T111 [US3] `UI/mixer/FxButton.kt` (36 dp, "FX" and the count, lit when any effect sounds), `UI/mixer/MasterStrip.kt` (the button in the spacer row), `UI/mixer/MasterUi.kt` (`effects`, `effectsSounding`), `UI/timeline/TimelineCallbacks.kt` (`onMasterEffects`), `UI/timeline/TimelineViewModel.kt` (the counts; `openMasterEffects`) (T106 green)
- [ ] T112 [US3] Run the three lanes through `gradle-run`; quickstart §7 step 1 by hand (the listening announced: every track tightens, the click is unchanged, the master volume still sets the level); capture `effects-master-360.png` and `mixer-fx-360.png`
- [X] T113 [US3] Skill review of Phase 5: `UI/effects/Master*`, `NestedTransport.kt`, `UI/navigation/*`, `UI/mixer/*` through `using-chrisbanes-skills` (`compose-state-and-effects`, `compose-component-design`, `kotlin-concurrency-and-flow`); findings into `EVID/skill-review.md`

**Checkpoint**: the whole mix can be shaped; the click stays clean.

---

## Phase 6: User Story 4 - Build a chain and decide its order (Priority: P2)

**Goal**: the card's menu moves, resets and removes an effect; a removal offers Undo; a rack
holds eight and says so; the rack's switch turns everything off and on (spec US4; FR-009,
FR-012, FR-013, FR-045, FR-051).

**Independent Test**: quickstart §5 steps 4 and 5.

### Tests for User Story 4 (write first, watch them fail)

- [X] T114 [P] [US4] Extend `UI_UITEST/effects/EffectCardTest.kt` (the menu's Move up, Move down, Reset to default and Remove; Move up unavailable on the first card and Move down on the last; an unknown effect reads "Unavailable effect" and offers the moves and Remove only), `UI_UITEST/effects/EffectRackSectionTest.kt` (at eight "Add effect" is disabled and reads "A rack holds eight effects"; the rack's switch dims every card while each keeps its own switch's state; a second equaliser is its own card; with a frozen clock a moved card is between its two places at half time, and in its place at once under reduce motion), `UI_TEST/effects/RackControllerTest.kt` (`remove` emits `RackMessage.Removed(name)` whose action undoes; `move`; `setRackOn`; `reset`) and `UI_UITEST/tracksettings/TrackSettingsScreenTest.kt` (the snackbar "Distortion removed" with "Undo")

### Implementation for User Story 4

- [X] T115 [US4] `UI/effects/EffectCardMenu.kt` (`TembraMenu`: Move up, Move down, Reset to default, Remove) with the menu `TransportButton` in `EffectCardHeader.kt`; `UI/effects/RackController.kt` (`remove`, `move`, `reset`, `setRackOn`, the messages); `UI/effects/RackHeader.kt` (the rack's `TembraToggle`, "All effects"); `UI/effects/AddEffectButton.kt` (the reason as its text at eight)
- [X] T116 [US4] `UI/effects/EffectRackSection.kt`: cards keyed by effect id inside a `LookaheadScope` with `Modifier.animateBounds` (a per-card `Animatable` offset if that API is not in the pinned common Compose line, recorded in `EVID/skill-review.md`), enter and exit for an added and a removed card, `TIMELINE_CARD_MOVE` from `move` to the settled layout; none of it under reduce motion
- [X] T117 [US4] Messages: `UI/tracksettings/TrackSettingsViewModel.kt` and `UI/effects/MasterEffectsViewModel.kt` expose `messages`; a `SnackbarHost` in `UI/tracksettings/TrackSettingsScreenContent.kt` and `UI/effects/MasterEffectsScreenContent.kt`; `UI/tracksettings/TrackSettingsInlineRow.kt` forwards its messages to the Timeline's host through `UI/timeline/TimelineScreen.kt` (T114 green)
- [ ] T118 [US4] Run the three lanes through `gradle-run`; quickstart §5 steps 4 and 5 by hand (the listening announced: the order's difference, no click on a move, a removal or the rack's switch)
- [X] T119 [US4] Skill review of Phase 6: the changed `UI/effects/*` through `using-chrisbanes-skills` (`compose-animations`, `compose-component-design`, `compose-state-and-effects`); findings into `EVID/skill-review.md`

**Checkpoint**: chains are built, reordered and compared with the plain track.

---

## Phase 7: User Story 5 - Reach a track's effects from the track (Priority: P2)

**Goal**: the inline form on wide windows, the count in the menu's entry, the `e` key, the
keys and messages on the nested screens, the master's door from the mixer's own window, and
the rack surviving a change of form (spec US5; FR-006, FR-007, FR-015, FR-057, FR-058,
FR-059's last sentence, FR-060).

**Independent Test**: quickstart §7 steps 2 to 6 on the Pixel 6 Pro, the Pixel Tablet and the
desktop emulator.

### Tests for User Story 5 (write first, watch them fail)

- [X] T120 [P] [US5] Extend `UI_TEST/timeline/TimelineViewModelTest.kt` (inline, `openTrackEffects` closes an open mixer sheet and releases its metering; `TrackUi.effectCount`; the menu label "Effects · 2" and "Effects" with none; undoing an effect's setting while that track's settings are closed emits "Undone: Drive, Track 1"), `UI_TEST/shortcuts/ShortcutCatalogueTest.kt` with `UI_TEST/shortcuts/RecordingTargets.kt` (`e` maps to `TrackEffects` in the Timeline scope, listed once, reaching its target; the seven actions of the `Effects` scope are listed once, reach the `effects` target and share no chord with `Everywhere`), `UI_UITEST/timeline/TimelineKeyboardTest.kt` (`e` opens the selected track's effects; declared per lane), a new `UI_TEST/shortcuts/NestedTimelineShortcutsTest.kt` (undo, redo, play and skip-to-start are handled, every other action declined), `UI_UITEST/tracksettings/TrackSettingsScreenTest.kt` and `UI_UITEST/effects/MasterEffectsScreenTest.kt` (the undo chord works on the screen; undoing a clip move there shows "Undone: …" naming it), `UI_UITEST/tracksettings/TrackSettingsInlineRowTest.kt` (a resize across 840 dp keeps the open card and the selected band; a handle held through it ends as a release with its value kept as one undo step; a change of width that keeps the form leaves the drag held, FR-006), a new `UI_TEST/effects/RackAgreementTest.kt` (200 seeded random edits, the seven effect edits with track adds, deletes and moves, undo and redo: after each, the `RackUi` of every track's settings and of the master, `TrackUi.effectCount` with the menu's label, and `MasterUi.effects` and `effectsSounding` equal the project's own racks and counts, SC-012) and `app/androidApp/src/androidTest/kotlin/audio/tembra/android/AndroidWindowCapabilitiesTest.kt` (`openMasterEffects()` brings the main window forward with the request)

### Implementation for User Story 5

- [X] T121 [US5] `UI/timeline/TimelineViewModel.kt` (the inline branch of `openTrackEffects` closes the mixer sheet; `effectCount` into `TrackUi` and `StripUi`), `UI/timeline/TrackUi.kt`, `UI/mixer/StripUi.kt`, `UI/timeline/components/TrackMenu.kt` (the label with its count), `UI/timeline/components/TrackList.kt` (the inline row scrolled into view when `expandedSection` changes)
- [X] T122 [P] [US5] `UI/shortcuts/ShortcutAction.kt` (`TrackEffects`), `ShortcutCatalogue.kt` (`e`, Timeline scope), `ShortcutCopy.kt` ("Open effects"), `TimelineShortcuts.kt`, `ShortcutDispatcher.kt` (the new branch, no `else`), `UI/timeline/TimelineKeyHandling.kt` (`TimelineKeyTargets`); for the shortcut sheet (FR-065) `ShortcutScope.kt` gains `Effects` after `Mixer` with the actions `EffectStepUp`, `EffectStepDown`, `EffectStepLeft`, `EffectStepRight`, `EffectPageUp`, `EffectPageDown` and `EffectHome`, their copy, a new `UI/shortcuts/EffectShortcuts.kt` (`step(dx, dy)`, `page(direction)`, `home()`) as the `effects` entry of `ShortcutTargets.kt` and the dispatcher's seven branches; `UI/designsystem/Knob.kt` and `UI/curve/CurveHandle.kt` resolve their own keys through the catalogue and dispatch them with themselves as that target, so the sheet lists exactly the keys the controls answer (`KnobTest`, `PanKnobTest` and `CurveHandleTest` stay green)
- [X] T123 [P] [US5] `UI/shortcuts/NestedTimelineShortcuts.kt` and the key handling on the roots of `UI/tracksettings/TrackSettingsScreenContent.kt` and `UI/effects/MasterEffectsScreenContent.kt` (undo, redo, play, skip-to-start through the catalogue)
- [X] T124 [US5] The step messages of FR-015: `RackMessage.Undone` and `Redone` from the `ProjectChange` returned by `undo()` and `redo()`, shown by the settings screen and the master's screen for a step that is not their rack's, and by `UI/timeline/TimelineViewModel.kt` for an effect step whose track's settings are closed; the wording in `UI/effects/EffectsCopy.kt`
- [X] T125 [US5] `UI/platform/WindowCapabilities.kt` (`openMasterEffects()`), `ANDROID/AndroidWindowCapabilities.kt` and `ANDROID/MainActivity.kt` (the request brought to `ShellViewModel.openMasterEffects()`), `UI_IOS/platform/IosWindowCapabilities.kt` (no-op), `UI/mixer/MixerWindow.kt` (`onMasterEffects` through the capabilities) (T120 green)
- [ ] T126 [US5] Run the three lanes through `gradle-run` and `tools/gradlew-device.sh <tablet serial> checkAndroidDevice`; quickstart §7 steps 2 to 6 by hand on the Pixel Tablet and the desktop emulator `Tembra_Desktop_API37`; capture `effects-inline-tablet.png`
- [X] T127 [US5] Skill review of Phase 7: `UI/shortcuts/*`, `UI/timeline/*`, `UI/platform/*`, the nested screens through `using-chrisbanes-skills` (`compose-focus-navigation`, `compose-state-and-effects`, `kotlin-control-flow`, `kotlin-api-design`); findings into `EVID/skill-review.md`

**Checkpoint**: a rack is one step from its track on every window, and nothing is lost when
the form changes.

---

## Phase 8: User Story 6 - Hear the effects while I play (Priority: P2)

**Goal**: the monitored input of the armed track passes that track's rack, fader, pan, mute
and solo, then the master's rack; the take holds the plain input (spec US6; FR-054, FR-052).

**Independent Test**: quickstart §8 with wired headphones on the Pixel 6 Pro and the iPhone 14.

### Tests for User Story 6 (write first, watch them fail)

- [X] T128 [P] [US6] Extend `ETEST/effects_renderer_test.cpp`: with a delay on the armed track the monitored input comes back as echoes; the input follows the track's gain, mute, solo and pan (hard left silences the right) and the master's rack; the captured take equals the device's input bit-exactly; while stopped with monitoring on only the armed track's and the master's racks are processed; the 5 ms monitor fade applies to the input; adjust the monitor cases of `ETEST/transport_renderer_test.cpp` for the pan
- [X] T129 [P] [US6] Extend `ENG_DEVTEST/NativeAudioEngineEffectsTest.kt` and `ENG_IOSTEST/NativeAudioEngineEffectsTest.kt`: with the synthetic input device and a delay on the armed track, `readMix` shows the armed track's level after the input has stopped (the echoes)

### Implementation for User Story 6

- [X] T130 [US6] `ENGINE/src/transport/transport_renderer.{h,cpp}`: renderer rule 3 of contracts/engine-c-abi-v9.md (the monitored input added to the armed track's scratch before its rack, also while stopped); `ENGINE/src/mixer/monitor_strip.{h,cpp}` reduced to the input's 5 ms fade (T128, T129 green; T008 still green)
- [ ] T131 [US6] Run `engineHostTest`, `checkIos` and `checkAndroidDevice` (Pixel 6 Pro) through `gradle-run`; quickstart §8 by hand with wired headphones on the Pixel 6 Pro and the iPhone 14 (announced); the monitoring delay with a rack of five on the armed track and two effects on the master by the loopback step (`tools/measure-take-alignment.py --monitor loopback.wav`, below 30 ms on both) into `EVID/latency.md` (SC-006)
- [X] T132 [US6] Review of Phase 8 against "The callback" of contracts/skills-and-audit.md §C (no allocation, lock or trace in the changed real-time files; the poison build green); findings into `EVID/skill-review.md`

**Checkpoint**: a tone can be set with the instrument in hand; takes stay plain.

---

## Phase 9: User Story 7 - The curve toolkit stands on its own (Priority: P2)

**Goal**: a developer-only gallery shows the toolkit without any effect or sound (spec US7;
FR-039 to FR-042).

**Independent Test**: quickstart §10 on the Pixel 6 Pro and the iPhone 18 Pro simulator.

### Tests for User Story 7 (write first, watch them fail)

- [X] T133 [P] [US7] Extend `UI_TEST/devtools/DeveloperViewRequestTest.kt` (`"curve-gallery"` parses to `CurveGallery`) and `UI_UITEST/AppContentTest.kt` (the gallery is shown when requested); add `UI_UITEST/devtools/CurveGalleryTest.kt` (dragging a point moves the curve through it and keeps the joins smooth; dragging a handle changes only the bend near it; a touch within 22 dp marks the nearest point with its distance and a farther one marks nothing; the straight pieces follow the tolerance slider; the glide slider between a sharp corner and a rounded one equals each shape at its end; the five effect shapes follow their sliders; tag `devtools.curveGallery`)

### Implementation for User Story 7

- [X] T134 [US7] `UI/devtools/DeveloperView.kt` (`CurveGallery("curve-gallery")`), `UI/devtools/DeveloperViewScreen.kt` (the branch) and `UI/devtools/CurveGallery.kt` (the three panels of contracts/curve-toolkit.md §C, built only on `core.curve`, `core.effects.plot` and `ui.curve`, with no session and no engine) (T133 green)
- [ ] T135 [US7] Run the three lanes through `gradle-run`; quickstart §10 by hand on the Pixel 6 Pro (`--es tembra.developer.view curve-gallery`) and the simulator (`--tembra-developer-view=curve-gallery`); a release build ignores the argument; capture `curve-gallery.png` on both; skill review of `UI/devtools/CurveGallery.kt` into `EVID/skill-review.md`; confirm with a search that no curve, handle or reference line of the feature is drawn outside `ui.curve` (SC-009) and record the result

**Checkpoint**: the toolkit is proven apart from the effects.

---

## Phase 10: User Story 8 - Start from a preset (Priority: P3)

**Goal**: the card's menu offers the type's built-in presets; choosing one is one undo step,
glides the curve and names itself in the caption (spec US8; FR-061, FR-062).

**Independent Test**: quickstart §11.

### Tests for User Story 8 (write first, watch them fail)

- [X] T136 [P] [US8] Extend `UI_UITEST/effects/EffectCardTest.kt` (the menu's "Presets" lists the type's presets with "Default" first and the current one checked), `UI_TEST/effects/RackControllerTest.kt` (`preset` is one `SetEffectSettings` that keeps the switch; the caption reads the preset, "Custom" after an adjustment and the preset again after undoing it; "Default" equals "Reset to default") and `UI_UITEST/effects/ReverbPlotTest.kt` (with a frozen clock a preset shows a middle frame between the two rings)

### Implementation for User Story 8

- [X] T137 [US8] `UI/effects/EffectCardMenu.kt` (the "Presets" submenu), `UI/effects/RackController.kt` (`preset(id, name)`), `UI/effects/EffectUi.kt` (`presets`) (T136 green)
- [ ] T138 [US8] Run the three lanes through `gradle-run`; quickstart §11 by hand (the listening announced); skill review of the changed files into `EVID/skill-review.md`

**Checkpoint**: an effect can be set in one tap and adjusted from there.

---

## Phase 11: User Story 9 - Fits every window, pointer, keyboard and screen reader (Priority: P3)

**Goal**: two columns from 840 dp, the plot beside the knobs in a short window, the largest
font, hover, wheel and secondary click, the traversal order and keys, complete semantics, and
the screenshot set on every form factor (spec US9; FR-063 to FR-067, FR-070; SC-010, SC-011).

**Independent Test**: quickstart §12.

### Tests for User Story 9 (write first, watch them fail)

- [X] T139 [P] [US9] Extend `UI_UITEST/effects/EffectRackSectionTest.kt` (two columns with several cards open at 840 dp; at 360 dp of window height the open card's plot is beside its knobs and both fit between the header and the transport bar; a plot at least 120 dp tall; a change of layout keeps the open cards, the latest opened where one may stay; a control held on a card that collapses in that change ends as a release with its value kept, FR-006) and `UI_UITEST/effects/MasterEffectsScreenTest.kt` (two columns at 840 dp); add `UI_UITEST/effects/EffectsLargeFontTest.kt` (at the largest font scale no text of a card, the header, the picker or the band rows is clipped or overlaps, at 360 dp)
- [X] T140 [P] [US9] `UI_UITEST/effects/EffectsPointerTest.kt`: a hover state and a tooltip on a knob, a handle, a switch, a chip and the menu button (injected interaction sources); the wheel over a knob and over a handle is one step and over an equaliser node the width; a secondary click on a card opens its menu at the pointer; under a hovering pointer each plot shows the values at the pointer
- [X] T141 [P] [US9] `UI_UITEST/effects/EffectsKeyboardTest.kt` (declared per lane with `supportsKeyboardInputMode`): Tab traverses the settings' fields, the rack's switch, Undo and Redo, then per card the switch, the menu, the handles, the chips and the knobs, then "Add effect"; the arrow keys, Page Up, Page Down and Home on a knob and on a handle; in the inline row Space, the arrows, Home and Delete pressed on a focused handle do not reach the Timeline's map; the shortcut sheet lists "Open effects" under Timeline and the knob and handle keys under Effects (FR-065)
- [X] T142 [P] [US9] `UI_UITEST/effects/EffectsSemanticsTest.kt`: a knob's and a handle's `contentDescription` ("Track 1, Parametric EQ, band 3") and `stateDescription` in words; an equaliser node's "Raise gain" and "Lower gain" actions; each plot's description of its settings; the switches' role and names ("All effects" for the rack's); the meter's value from the mirror; a card's header is a heading; focus identities unique within Timeline

### Implementation for User Story 9

- [X] T143 [US9] `RackLayout` from the hosts' own size (`BoxWithConstraints` in `UI/tracksettings/TrackSettingsScreenContent.kt`, `UI/effects/MasterEffectsScreenContent.kt` and the inline row from `TimelineLayout`), the two-column arrangement in `UI/effects/EffectRackSection.kt`, the plot-beside-knobs form in `UI/effects/EffectCard.kt`, and the fixes the largest font needs (T139 green)
- [X] T144 [US9] Pointer: the hover readout in `UI/effects/EffectPlot.kt`, the secondary click on `UI/effects/EffectCard.kt`, the wheel on `UI/curve/CurveHandle.kt` and on the equaliser's width, tooltips on every icon-only control (T140 green)
- [X] T145 [US9] Keyboard and semantics: a `focusGroup` per card and the traversal order in `UI/effects/EffectCard.kt` and `EffectRackSection.kt`; the descriptions, actions, roles and headings in `UI/effects/*` and `UI/curve/CurveHandle.kt` (T141, T142 green)
- [X] T146 [US9] The screenshot set of FR-070: add the states `effects-distortion`, `effects-eq`, `effects-compressor`, `effects-reverb`, `effects-delay`, `effects-rack`, `effects-picker`, `effects-master`, `effects-landscape`, `effects-inline`, `effects-largest-font`, `mixer-fx`, `curve-gallery` to `IOSPERF/ScreenshotMatrix.swift` and capture them on the iPhone 18 Pro, the iPad Pro 13-inch and the iPhone Duo into `SHOTS/ios/`; capture the same on the Pixel 6 Pro at 360, 600 and 840 dp (`wm density`), the Pixel Tablet, the fold emulator in both postures and a desktop window into `SHOTS/android/`; review every image against SC-010 and list the targets, with any skipped and why, in `SHOTS/NOTES.md`
- [ ] T147 [US9] By ear (not an agent's task unless the owner delegates it): TalkBack on the Pixel 6 Pro and VoiceOver on the iPhone 14 read a rack of two, adjust the equaliser's third node and give the gain-reduction value on request (SC-011); findings into `SHOTS/NOTES.md`
- [ ] T148 [US9] Run the three lanes and `tools/gradlew-device.sh <tablet serial> checkAndroidDevice` through `gradle-run`; quickstart §12's pointer pass and keyboard pass by hand on the desktop emulator `Tembra_Desktop_API37` (every control of one card of each effect with the pointer alone, then with the keyboard alone, SC-011), the result in `SHOTS/NOTES.md`; skill review of Phase 11 (`compose-focus-navigation`, `compose-component-design`, `compose-ui-testing-patterns`) into `EVID/skill-review.md`

**Checkpoint**: the rack works on every window and with every input.

---

## Phase 12: User Story 10 - Stays smooth and safe under load (Priority: P3)

**Goal**: the 26-effect project plays on the reference devices; a device that cannot keep up
is told so once; the seeded load project exists for the journey (spec US10; FR-055, FR-056;
SC-005, SC-008).

**Independent Test**: quickstart §13 steps 2 and 3.

### Tests for User Story 10 (write first, watch them fail)

- [X] T149 [P] [US10] Extend `UI_TEST/session/ProjectSessionTest.kt` (three under-runs within ten seconds while an effect sounds set `effectsOverloaded`; two do not; none while no effect sounds; `overloadNoticeShown()` counts `audio.overloadNotices` and no second notice follows until another project opens; nothing is switched off), add `UI_TEST/projects/EffectsLoadProjectRequestTest.kt` (`parse("1")` and `parse(" 1 ")` give the request; null, "", "0" and any other text give none, the pattern of `StressProjectRequestTest`) and `UI_TEST/projects/EffectsLoadProjectSeederTest.kt` (eight tracks each with a demo loop; an equaliser and a compressor on every track; a reverb on tracks 1, 4 and 7, a delay on 2, 5 and 8, a distortion on 3 and 6; an equaliser and a compressor on the master: 26 effects; a fixed id; seeding twice changes nothing) and extend `UI_UITEST/tracksettings/TrackSettingsScreenTest.kt` (the overload sentence appears once)

### Implementation for User Story 10

- [X] T150 [US10] `UI/session/ProjectSession.kt` (the under-run window on the health it already reads once a second; `SessionState.effectsOverloaded`; `overloadNoticeShown()`), `UI/session/SessionState.kt`, `RackMessage.Overloaded` shown by the settings screen, the master's screen and the Timeline; `UI/perf/AudioHealthTicker.kt` and `UI/perf/EngineHealthJson.kt` (the two counters)
- [X] T151 [P] [US10] `UI/projects/EffectsLoadProjectRequest.kt` and `EffectsLoadProjectSeeder.kt` (`parse` and the seeder, the pattern of `StressProjectRequest` and `StressProjectSeeder`); the launch argument in `ANDROID/MainActivity.kt` (extra `tembra.effects.load=1`) and `app/iosApp/iosApp/ContentView.swift` (`--tembra-effects-load=1`); the card anchor `projects.card.effectsLoad` (T149 green)
- [ ] T152 [US10] Quickstart §13 steps 2 and 3 on release builds: the load project for ten minutes with a rack open on the Pixel 6 Pro and the iPhone 14 (zero under-runs, a peak callback load under 70 %; a rack switched off costs at most one point of load) into `EVID/load.md`; on the Redmi Note 5 add effects until the sound breaks up and confirm the notice appears once and nothing is switched off
- [ ] T153 [US10] Run `checkAndroidHost`, `checkIos` (iPhone 18 Pro) and `checkAndroidDevice` (Pixel 6 Pro) through `gradle-run`; skill review of the changed session and projects files (`kotlin-concurrency-and-flow`) into `EVID/skill-review.md`

**Checkpoint**: the feature holds under the load it invites.

---

## Phase 13: Polish & Cross-Cutting (journeys, pipeline, profile, every target, measurements, audit, docs, Stitch, sessions)

**Purpose**: the measurement the constitution demands, the proof on every available target,
the audit and review evidence, the amended documents and the pull request
(contracts/perf-instrumentation.md, skills-and-audit.md; quickstart §2–§4, §9, §13–§15).

- [X] T154 [P] `PERF/journeys/EffectsJourney.kt` (the ten steps of the `effects` phase and the `effects-load` phase of contracts/perf-instrumentation.md, inside `withShortIdleWaits`, waiting for `effects.plot.<i>` before touching a card), `PERF/EffectsJourneyBenchmark.kt` (`trace("journey.effects")` and, launched with the extra `tembra.effects.load=1`, `trace("journey.effectsLoad")`), `PERF/PerfMetrics.kt`, `PERF/journeys/Anchors.kt` (+23), `PERF/BaselineProfileGenerator.kt` (the first phase), `PERF/ProfileComparisonBenchmark.kt` (`effects()`); `IOSPERF/Journeys/EffectsJourney.swift`, `IOSPERF/EffectsPerfTests.swift` (the second phase launched with `--tembra-effects-load=1`), `IOSPERF/Metrics.swift`, `IOSPERF/Anchors.swift` (+23), `app/iosApp/iosApp.xcodeproj/project.pbxproj`; `app/tracepulse.yml` (the journey)
- [X] T155 [P] Pipeline: `PIPE/config.py`, `PIPE/catalogue.py` (the journey; `_AUDIO` rows `brokenOutput` gated above zero and `overloadNotices` informational; the audio counters attached to `effects` as well as `stress`), `PIPE/orchestrate_android.py`, `PIPE/orchestrate_ios.py` (`JOURNEY_TEST_CLASSES`), `PIPE/collect_android.py` (`_REQUIRED`: the seven `timeline.*` sections and `engine.settingApply`), `PIPE/collect_ios.py` (`_REQUIRED_SECTIONS`, `_HEALTH_KEYS`), `PIPE/traces_android.py` (`AUDIO_COUNTER_KEYS`), `PIPE/report.py`, the two schemas under `app/perf/schema/`, their tests under `app/perf/tests/`, the checklist rows of `app/perf/README.md`; `cd app/perf && uv run pytest` green
- [X] T156 Build the measurement artefacts (`./gradlew -Ptembra.perf=true :androidApp:assemblePerf :perf-benchmarks:assemblePerf` through `gradle-run`) and run the trial round `uv run tracepulse run --device pixel6 --label 013-track-effects --rounds 1 --no-publish --no-build --apk … --test-apk …` (the SD card mounted): both phases complete, every required section present, `audio.brokenOutput = 0`; `EVID/trial-round.md`
- [X] T157 `uv run tracepulse profile generate --device pixel6`; commit `app/androidApp/src/main/generated/baselineProfiles/{baseline-prof,startup-prof}.txt`; add `effects Laudio/tembra/ui/effects/EffectRackSectionKt;` to `app/androidApp/baseline-profile-coverage.txt`; `profile verify`; `profile compare --journeys effects` into `EVID/profile.md`
- [ ] T158 [P] The listening pass of SC-002 (quickstart §9, announced) on the Pixel 6 Pro and the iPhone 14: a one-second sweep of every knob of every effect and every switch, add, remove and move while a 220 Hz tone and then the demo play; findings into `EVID/listening.md`
- [X] T159 [P] Device lanes on the two reference phones, one sub-agent each: the Pixel 6 Pro (its final run after the last code change, not while T158 uses the phone) and the Pixel 7 Pro: `tools/apply-device-run-conditions.sh <serial>` then `tools/gradlew-device.sh <serial> checkAndroidDevice`; results and any skipped test with its reason into `SHOTS/NOTES.md`
- [X] T160 [P] Device lane, Pixel Tablet (as T159)
- [X] T161 [P] Device lane, OPPO CPH2239 (brightness by hand; the effects tests must run)
- [X] T162 [P] Device lane, Redmi Note 5 (refuses do-not-disturb; Play Protect "Don't send")
- [X] T163 [P] Device lane, the fold emulator `Pixel_9_Pro_Fold` (booted with audio; PixelCopy flakes retried once)
- [X] T164 [P] Device lane, the desktop emulator `Tembra_Desktop_API37` (user 10) and `:androidApp:connectedDebugAndroidTest` on `Tembra_Desktop_API34`; one desktop emulator at a time
- [X] T165 [P] Simulator lanes: `./gradlew checkIos -Ptembra.iosSimulator="iPhone 18 Pro"`, `="iPad Pro 13-inch (M5)"` and the iPhone Duo by UDID through `gradle-run`; results into `SHOTS/NOTES.md`
- [X] T166 Release builds on every attached target: `tools/release-android.sh` and `tools/release-ios.sh`; on each, launch, open a track's effects, add a reverb and play; the table of targets, OS versions and outcomes in `SHOTS/NOTES.md`, every skipped target named with its reason
- [X] T167 [P] The documents that follow (quickstart §15): `specs/009-timeline-arranger/spec.md` (FR-026, FR-035, FR-041, FR-042 and FR-049 amended, dated and naming feature 013), `specs/010-timeline-recording/spec.md` (FR-016: the monitored input passes the armed track's effects and pan), `specs/012-mixer/spec.md` (FR-011: the "FX" button; FR-033's exclusion of inserts and EQ ended), `specs/002-adaptive-navigation-shell/spec.md` (the assumption that Effects joins the navigation marked superseded by constitution v1.3.6), `docs/research/kmp-code-architecture.md` (the `Effects` and `EffectDetail` keys and the destinations line corrected), the `hostsTransport` comment in `UI/navigation/Destination.kt`, `app/engine/README.md` (revision 9, the effects, the mixer line corrected to "hard clamp, the click added after it"), `app/README.md` (effects, the gallery's argument), `CLAUDE.md` (the fixture tool and the gallery's launch argument in the command list), `design/stitch/DESIGN.md` (an "Effects" component entry: cards, plots, handles, knobs, the reduction meter; prose only)
- [X] T168 [P] `EVID/main-thread-audit.md` (contracts/skills-and-audit.md §C): the construction table of every engine call this feature makes with its thread and bound; the results of T024 and T036 per target; the `StrictMode` log read during the Pixel 6 Pro's device lane and a five-minute effects session (no line caused by this feature; earlier ones reported); the query's place filled by T172
- [X] T169 Final skill review of the whole diff against `main` (contracts/skills-and-audit.md §B) with the compose compiler report (`./gradlew :shared:ui:assembleRelease -PcomposeReports=true` into `EVID/compose-report/`: every new composable skippable; `RackUi`, `EffectUi`, `RackLayout`, `RackCallbacks` stable); `EVID/skill-review.md` closed with a summary table
- [X] T170 Stitch sync (quickstart §15): upload the built states (the five cards, the rack on a phone, the inline form on a tablet, the master's screen, the picker, the mixer with "FX") as new screens of project `12040171611712589599` with the `stitch-design:upload-to-stitch` script; place them beside the two "Track Effects Suite" screens with `PATCH /v1/projects/{p}?updateMask=screenInstances`; re-pull `design/stitch/screens.json` and `design/stitch/screens/track-effects/*`; note the slugs in `design/stitch/README.md`
- [ ] T171 Owner checks (not an agent's task): the listening pass over the twenty-one presets (a changed value is changed in contracts/effect-dsp.md's table and `TOOLS/effects_oracle.py`, the fixtures regenerated and T071 rerun); the first look at the cards on the owner's phone (one card open at a time, a knob for every setting, the plots' look); SC-001 with five users; TalkBack and VoiceOver (T147); decisions appended to `spec.md`'s Clarifications as a design-iteration session and turned into tasks here
- [ ] T172 Pull request and, after the merge, the labelled sessions: the pull request names the principle behind each non-obvious decision (plan.md's Constitution Check and Complexity Tracking), the four points flagged for `/speckit-analyze`, the skill contracts, the screenshots, the compose report and the evidence files; after the merge `uv run tracepulse run --device pixel6 --label 013-track-effects --rounds 5`, then `iphone14`, the Pixel 7 Pro, the Pixel Tablet and the desktop emulator, `sync`, `report --open`, every onset explained in `EVID/perf-session.md`; the main-thread query of contracts/perf-instrumentation.md on the labelled Android round into `EVID/main-thread-audit.md`. State on 2026-12-04: the pull request (#31) merged; the Pixel 6 Pro and iPhone 14 sessions done (five rounds each), `sync`, the onsets and the query written up in `EVID/perf-session.md` and `EVID/main-thread-audit.md` §5; open: the Pixel 7 Pro, the Pixel Tablet and the desktop emulator sessions, and a Pixel 6 Pro round with the callback hint (#33)

---

## Phase 14: The owner's session of 2026-11-24 (fixes from the findings; the playing sound on the plots)

**Purpose**: spec.md, Clarifications, session 2026-11-24; FR-073 to FR-076. Tests first, as
everywhere. The contracts are amended with each task (effect-dsp.md for the detector, the
absorption and the readings; engine-c-abi-v9.md gains a "Revision 10" section; effects-ui.md
for the three pictures).

- [X] T173 [P] Compressor: `ETEST/compressor_effect_test.cpp` first (a steady SINE after 2 s, inputs −60…0 dB in 6 dB steps, within 0.5 dB of every fixture case, SC-003; attack and release still reach 63 % within 15 %; a compressor that starts from `reset()` in the middle of a −6 dB tone at Make-up +24 dB never passes a sample above the settled level plus 1 dB), then `FX/compressor_effect.{h,cpp}`: the detector follows the peaks of the reduction (release only) before the attack smooths them, and the first frames after `reset()` prime it to the level they hold; contracts/effect-dsp.md "Compressor" amended
- [X] T174 [P] Reverb: `ETEST/reverb_effect_test.cpp` first (the 1 kHz octave band falls by 60 dB within 15 % of Decay at Damping 0, 0.4 and 1 for Decay 0.5 s, 1.8 s and 10 s and for the four presets; the 6 kHz band still falls in `decayHigh` within 15 %), then `FX/reverb_effect.{h,cpp}`: the absorption per line becomes a second-order shelf that leaves 1 kHz at the Decay's rate; contracts/effect-dsp.md "Reverb", the oracle and the fixtures amended where they state the filter
- [X] T175 [P] Distortion readings: `DistortionEffect::readings` gives the input's peak (reduction 0); the ABI's comment and contracts/engine-c-abi-v9.md say so; a Catch2 case
- [X] T176 Engine, C ABI revision 10: `ETEST/effect_spectrum_test.cpp` first (a 1 kHz tone through a watched equaliser peaks in the band that holds 1 kHz and is at least 40 dB lower two octaves away; silence reads the floor; a slot whose effect is not an equaliser, an empty slot and a closed transport read the floor; the read returns within 1 ms while `commands_` is held; the callback's part allocates nothing), then the tap in `FX/effect_rack.*` and `FX/effect_pool.*` (the mono sum of what ENTERS a watched equaliser, handed over through a triple buffer every 1 024 frames as the latest 4 096), a host-side analysis (Hann window, radix-2 transform written here, the level in dB per band for 96 bands from 20 Hz to 20 kHz spaced by equal ratios, the largest bin of each band), `tembra_effects_read_spectrum(slot, out_db, count)` in `ENGINE/include/tembra_engine.h` (`TEMBRA_ENGINE_ABI_VERSION 10u`, engine 0.9.0) and `FX/effects_abi.cpp`; the version tests follow
- [X] T177 Seam: `EffectsAudio.readSpectrum(slot: Int, into: FloatArray): Boolean`, both actuals (`nativeEffectsReadSpectrum`, cinterop) and `FakeAudioEngine` (`scriptedSpectrum`); `UI/session/SpectrumTelemetry.kt` (`fun interface`; the engine read at most thirty times a second off the main thread while any holder watches, the latest bands handed to the draw phase) and `ProjectSession.spectrumTelemetry`; tests in `ENG_TEST`, `UI_TEST/session`, and the device and simulator cases; `T129` with it (the monitored input comes back as echoes through the armed track's delay)
- [X] T178 `UI/effects/RackController.kt`: an open card that sounds takes a watch slot when it is a compressor, an equaliser or a distortion (`RackControllerTest` first)
- [X] T179 `UI/effects/EffectPlot.kt` and its parts: the equaliser's spectrum behind its curve (FR-073: the entering sound's bands plus the curve's own level change at each band, a tilt of 4.5 dB per octave about 1 kHz, a level scale of −84…0 dB over the plot's height, at once upward and 18 dB a second downward, through `ThroughPoints` and `CurvePath`, a faint fill in the area's tint); `EqPlotTest` first with a scripted spectrum. Built as `CORE/effects/plot/EqSpectrumShape.kt` (the rules as plain numbers, `EqSpectrumShapeTest`) and `UI/effects/EqSpectrum.kt` (a layer of its own between the plot's ground and its picture); `SpectrumTelemetry` handed down beside `EffectTelemetry`; contracts/effects-ui.md "The equaliser's spectrum"; the three live pictures captured by `ScreenshotMatrix.testEffectsPlayingStates`
- [X] T180 [P] `UI/effects`: the compressor's input level along its input axis with a mark held for two seconds (FR-074); `CompressorPlotTest` first
- [X] T181 [P] `UI/effects` and `CORE/effects/plot/DistortionPlot.kt`: the lit part of the distortion's curve between the two points the recent peak reaches, through `Curve.slice` (FR-075); `DistortionPlotTest` and `DistortionPlotMathTest` first
- [X] T182 [P] `CORE/effects/plot/DistortionPlot.kt`: the handle's drag sets Drive over its whole range (the travel of the finger over the plot's height, the handle staying on the curve); `DistortionPlotMathTest` and `DistortionPlotTest` first
- [X] T183 [P] `UI/effects/EffectCardHeader.kt`: a collapsed card's name is fitted before it is wrapped and never broken inside a word (`EffectsLargeFontTest` first)
- [X] T184 `UI/navigation` and `UI/timeline`: a window that grows past 840 dp while the track settings screen is on top moves the settings inline with the open card and the selected band kept (FR-006); `NavigationShellTest`/`TrackSettingsInlineRowTest` first
- [X] T186 `FX/delay_line.h`: found by the Pixel Tablet's device lane on 2026-11-24 (`NativeAudioEngineEffectsCostTest`: a delay's create took a median of 4.8 ms on the main thread against the contract's 1 ms). `ETEST/delay_line_test.cpp` first (the ring is exactly its longest delay and two samples; every delay reads its sample across every wrap; the watermark; no allocation), then the ring at its exact length with a compare for the mask (2.38 MB a delay instead of 4.19 MB), no fill (the watermark already keeps every read inside what was written) and the pages asked for in one call where the kernel has one (`MADV_POPULATE_WRITE`); `effect_pool_test`'s pages case follows. Measured on the tablet afterwards: median 0.90 ms
- [ ] T185 The lanes on every target with the final code (T159 to T166 as written, the Pixel 6 Pro last), the screenshot set's remaining targets (T146), the baseline profile and its coverage line (T157), a trial round and a labelled session on the Pixel 6 Pro and the iPhone 14 (T156, T172's sessions)

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: T001 first, then T002–T005 and T007 in parallel with T006 after T003,
  then T008 (after T005).
- **Foundational (Phase 2)**: depends on Setup; tests T009–T038 in parallel; then the toolkit
  chain T039 → T040 → T041 → T042 with T043 beside them → T044; the engine chain
  T045/T046/T047 → T048–T052 → T053 → T054 with T055 beside them → T056 → T057 → T058 →
  T060/T061; the Kotlin chain T059 and T062 → T063 → T064 → T065 → T066 with T067 after T064,
  then T069 → T070; the gates T071–T076. **Blocks every user story.**
- **User stories (Phases 3–12)**: US1 after the gates; US2 after US1 (the plot and the card);
  US3 after US1 (the section) and may run beside US2 on disjoint files; US4 after US1 and,
  for the master's snackbar, US3; US5 after US1, US2 (the handle, whose keys join the
  catalogue) and US3 (the master's door); US6 after the gates only (engine files) and may run
  beside any UI story; US7 after US2 (the glide and the handle); US8 after US4 (the menu) and
  US2 (the glide); US9 after US1–US5 (it completes them); US10 after US1.
- **Polish (Phase 13)**: T154–T155 after US10 (the load project); T156–T158 after every
  story; T159–T166 after the last code change; T167–T171 after everything; T172 last.

### Within Each User Story

- Tests are written first and fail before implementation.
- Core and engine types before the session, the session before the state holders, the state
  holders before the composables, the composables before the screen wiring, the lanes before
  the skill review, the review closes the phase.

### Parallel Opportunities

- Setup: T002–T005 and T007 together after T001; T006 after T003.
- Foundational tests T009–T038 together; T045, T046, T047 together; the five effects
  T048–T052 together; T055 beside T053 and T054; T059, T062 and T068 beside the engine chain;
  T060 and T061 together.
- US1: T077–T082 together; T083, T084 and T085 together, then T087 (after T084, T085) beside
  T088 (after T083).
- US2: T094–T097 together; T099, T100 and T103 together.
- US3: T108 beside T107; US6 (T128–T132) beside any of US2 to US5.
- US5: T122 and T123 together.
- US9: T139–T142 together.
- US10: T151 beside T150.
- Polish: T154 and T155 together; T158–T165 one target per sub-agent at the same time
  (different devices; one desktop emulator at a time; the Pixel 6 Pro's lane of T159 after
  T158's listening pass); T167 and T168 together.

---

## Parallel Example: User Story 1

```bash
# Tests first, together:
Task: "KnobTest in UI_UITEST/designsystem/KnobTest.kt"
Task: "CurvePathTest in UI_UITEST/curve/CurvePathTest.kt"
Task: "RackControllerTest, RackViewStoreTest and RackLayoutTest in UI_TEST/effects/"
Task: "EffectCardTest and EffectRackSectionTest in UI_UITEST/effects/"
Task: "Track settings and Timeline test additions in UI_TEST and UI_UITEST"

# Then the pieces on disjoint files together:
Task: "Knob in UI/designsystem/Knob.kt"
Task: "PlotTransform and CurvePath in UI/curve/"
Task: "RackUi, EffectUi, RackViewState, RackLayout, RackCallbacks, RackMessage in UI/effects/"

# Then, once those three are in:
Task: "PlotStyle, EffectPlot and EffectMiniature in UI/effects/"
Task: "KnobField, EffectKnobs and EqBandRows in UI/effects/"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Phase 1 (the names, the oracle, the bit-exactness guard) and Phase 2 (the toolkit, the
   engine, the model, the session, with the gates green on the host, the simulator and the
   Pixel 6 Pro).
2. Phase 3: a track's rack in its settings with the five effects.
3. **STOP and VALIDATE**: quickstart §5 steps 1 to 3, 6 and 7 on the Pixel 6 Pro and the
   iPhone 18 Pro simulator; the three lanes green; T008 still green.

### Incremental Delivery

1. US1 → effects on a track (MVP).
2. US2 → the curves by touch, the glide, the live readings.
3. US3 → the master; US4 → chains; US5 → the doors and the two forms; US6 → playing through
   the effects (the engine half may land any time after the gates).
4. US7 → the gallery; US8 → presets.
5. US9 → every window, pointer, keyboard and screen reader, with the screenshot set; US10 →
   load and the notice.
6. Polish → journeys, profile, every target, the measurements, the audit and review files,
   the documents that follow, Stitch, the pull request and the labelled sessions.

### Parallel Team Strategy

- The main agent: the toolkit, the engine, the session, the plots, the state holders, every
  review.
- Sonnet-class sub-agents: one target each for the lanes (T072, T092, T104, T112, T118, T126,
  T131, T148, T159–T165), the release builds (T166), the captures (T146) and the perf rounds
  (T156, T172); the five effects (T048–T052) and the five plot tests (T096) may be split
  across agents in detached worktrees on disjoint files with one integrator.

---

## Notes

- [P] tasks = different files, no dependencies.
- Every device run applies quickstart §3 first; the sounding steps (§5 to §9) are announced.
- T008's bit-exactness case stays green in every task that touches the engine.
- Commit after each task or logical group with a conventional message; the after-implement
  hook commits the rest.
- Stop at any checkpoint to validate the story independently.
- No emulator is created for this feature; a missing target is asked for or named as skipped.
- Avoid: vague tasks, same-file conflicts, cross-story dependencies that break independence.
