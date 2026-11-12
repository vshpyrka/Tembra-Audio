# Implementation Plan: Track and Master Effects

**Branch**: `013-track-effects` | **Date**: 2026-11-11 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/013-track-effects/spec.md` (clarified
2026-11-11: effects without automation; no Effects destination, a track's rack inside its
settings and the master's on a screen opened from the mixer's master strip; one card open at
a time on phones; built-in presets per effect; pause silences rings and echoes; amended
2026-11-12 after the analysis, see the post-design re-check below). The
constitution is v1.3.6 (effects 013, automation 014; Effects is not a destination).

## Summary

Every track and the master get a rack: an ordered chain of up to eight effects (distortion,
a four-band parametric equaliser, compressor, reverb, delay), edited as cards inside the
track settings, on a phone as a screen and on a tablet inline under the track, and for the
master on a nested screen opened by an "FX" button on the mixer's master strip. Each card
draws what its effect does as a curve the user can drag, and the curve glides when a setting
jumps. The engine gains effects as pooled objects prepared off the callback, a rack table
published through a triple buffer, a lock-free block of atomics per effect for settings, and
a presence ramp per effect that makes add, remove, move and the switch click-free; racks run
on a stereo scratch before each strip (the strip keeps the source's pan law, so a project
without effects renders bit for bit as before), tracks ring out after their clips, the
monitored input joins its track before the rack, the master's rack sits between the sum and
the master gain, and the click passes nothing. The curves come from a hand-written toolkit
in `:shared:core` (curves over flat arrays, with the abilities of the Bézier primer) drawn
through one reused `Path` per curve; a jump is a curve-space glide on one `Animatable`, read
in the draw phase and skipped under reduce motion. The mathematics exists three times (the
sound in C++, the plot in Kotlin, a Python oracle) and generated fixtures hold the first two
to the third, which is how "the curve is the sound" becomes a test. The document gains two
fields at format version 1, with an unknown effect kept as it was read; seven edits join the
three exhaustive `when`s, a drag being one undo step. Nine sections, two counters,
twenty-three anchors and an `effects` journey with a 26-effect load phase make it
measurable. Technology evidence: [research.md](research.md) R1–R28.

## Technical Context

**Language/Version**: Kotlin 2.4.21 (Multiplatform; Kotlin/Native for iOS); C++17 for the
engine (the effects, the racks, ABI 9); Swift for the iOS journey and screenshot states;
Python 3 (standard library) for the oracle, the fixture generator and the pipeline tables.

**Primary Dependencies** (research R28): none added. Already present and used: Compose
Multiplatform 1.12.2 (`Path`, `Animatable`, `AnimatedVisibility`, `FlowRow`), lifecycle
`ViewModel` 2.11.0, Navigation 3 1.2.0 (one more nested entry), Metro 1.5.1, DataStore (no
new key), `kotlinx.serialization` 1.12.0 (two fields, one hand-written serializer),
`kotlinx.collections.immutable` 0.5.2, coroutines 1.11.0, Catch2 3.16.0, Oboe and RemoteIO
(unchanged), the engine's `TripleBuffer`, `Seqlock` and `GainRamp`.
`androidx.graphics:graphics-shapes` was examined and not adopted (R3).

**Storage**: `project.json` gains `effects` per track (after `pan`) and `masterEffects`
(after `countIn`), format version 1, both defaulting to an empty rack; an effect of an
unknown type is kept verbatim; the demo golden, the fixture and 009's document contract
change with them. No preference; card state is kept for the open project only.

**Testing**: the Python oracle's own `unittest`; Catch2 on the host for the biquad, each
effect against the oracle, presence, the idle gate, a ten-thousand-change fuzz, the settings
block under four writer threads, the pool, the ABI (errors, sizes, setters within 1 ms while
`commands_` is held), the rack, the renderer (bit-exact without effects, rings past a clip,
the panned mono case, monitoring, the master's place, pause and seek, the guard) and the
timing bound; `kotlin.test` and `kotlinx-coroutines-test` in `commonTest` for the curve
toolkit's figures, the settings, the presets, the seven edits, the document and the unknown
effect, the plots against the oracle, the session's sync as exact fake-engine call lists,
the controller, the store, the ViewModels and the shortcut; `runComposeUiTest` in `uiTest`
for the knob, the handle, the glide with a frozen clock and under reduce motion, each plot,
the card, the section at 360, 600 and 840 dp and in landscape, the master's screen, the
changed settings screen, inline row, master strip and track menu, the gallery; device and
simulator tests for the engine through the facade and its cost; `uv run pytest` for the
pipeline; the listening, loopback, pointer, keyboard, screen-reader and screenshot checks of
[quickstart.md](quickstart.md) §5–§13.

**Target Platform**: Android 8.0+ phones, foldables, tablets and desktop windows; iOS 16+
iPhone and iPad; reference devices Pixel 6 Pro, Pixel 7 Pro, iPhone 14; every target of
quickstart §2.

**Project Type**: mobile app; C++ in `engine/`, the seam in `:shared:engine`, the curve
toolkit, the effect model, the plot mathematics and the edits in `:shared:core`, the golden
in `:shared:data`, the rack, the plots, the knob and the master's screen in `:shared:ui`,
journeys in `perf-benchmarks` and `TembraPerfTests`, the oracle in `tools/`.

**Performance Goals** (spec SC-002 to SC-006): a setting heard within 20 ms and a switch,
add, remove or move within 50 ms, without a click; every drag and glide within one frame
(16.7 ms at 60 Hz, 8.3 ms at 120 Hz) with the project playing; the 26-effect load project
for ten minutes with zero under-runs and a peak callback load under 70 % on both reference
devices; one 256-frame block through a rack of five under 10 % of its duration on the host;
no added delay beyond 0.25 ms per distortion; the monitoring delay still under 30 ms; every
effect call on the main thread under 50 µs at the median (a create under 1 ms); the startup
family unchanged within the gate.

**Constraints**: Principle I (the callback reads atomics, processes preallocated effects,
publishes seqlocks; no allocation, lock, I/O or trace in the effects' real-time files; any
frame count from 1 to 4096); Principle II (readings, glides and drags in draw and layout
lambdas, never through `StateFlow`); a project without effects renders bit for bit as ABI 8;
the click through no effect; no Effects destination, no navigation change (FR-001); no
automation, sends, buses, limiter, user presets or drag reordering (FR-072); tokens only, none
added; one type per file; zero warnings; Kotlin tests never link the engine; the owner's run
conditions on every device and no new emulator; the sounding steps announced.

**Scale/Scope**: about 27 new C++ files under `engine/src/effects` (`effect.h`,
`effect_params.h`, `presence.h`, `setting_smoother.h`, `idle_gate.h`, `biquad.h`,
`delay_line.h`, `oversampler.{h,cpp}`, the five effects, `effect_rack.{h,cpp}`,
`rack_table.h`, `effect_pool.{h,cpp}`, `effect_levels.h`, `flush_denormals.h`,
`effects_abi.cpp`) and 10 extended (`tembra_engine.h` ABI 9, `engine_info.cpp`,
`engine_core.*`, `audio_health.*`, `track_strip.*`, `master_bus.*`, `transport_renderer.*`,
the JNI shim, both CMake files) with 15 new and 6 extended Catch2 files; about 100 new Kotlin
files (core 51: `core.curve` 9, `core.effects` 23, `core.effects.plot` 11, the 7 edits and
`ProjectChange`, test fixtures; engine 2: `EffectsAudio`, `EffectLevels`; ui 45: `ui.curve`
4, `ui.effects` 31, `ui.designsystem` 3, `ui.mixer` 1, `ui.session` 2, `ui.devtools` 1,
`ui.projects` 2, navigation 1, the scripted telemetry) and about 45 extended; two Swift
journey files and thirteen matrix states; two Python tools with tests and nine pipeline
files; about 60 new test classes; six glyphs; the regenerated baseline profile and trace
names; the amended specs, contract and briefs; the Stitch upload of about ten states.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle | Check | Status |
|---|---|---|
| I. Real-Time Engine Isolation | The callback's new work is bounded: one triple-buffer read of the rack table and one version compare per effect per block, a copy of 24 atomics when a block changed, processing of preallocated effects that are skipped when off or idle, one seqlock store for readings, one finite check. Effects are created, prepared, page-touched and freed on host threads under a mutex the callback never takes and no long command holds; settings are atomic stores from any thread; nothing calls from C++ into Kotlin; denormals are flushed for the callback; the effects' real-time files join the poison list and an allocation hook fails any allocation inside `process()`; one engine, both shells (R5 to R7, R13; contracts/engine-c-abi-v9.md). | PASS |
| II. Shared Kotlin Control Plane, Compose UI | The toolkit, the model, the plot mathematics and the edits in `:shared:core` (no Compose); the seam `EffectsAudio` in `:shared:engine`; the rack, the plots and both hosts in `:shared:ui` `commonMain`; one ViewModel per screen kept (the track settings' own, a new one for the master's screen, a plain controller shared by both); readings, the glide's progress and drag positions read in `drawBehind`, `drawWithContent` and `offset { }` only, a 10 Hz mirror for semantics; no new expect/actual (`WindowCapabilities` stays an interface with bindings) (R1, R2, R4, R15). | PASS |
| III. Test-First | Every contract lists its failing tests first; the sound is proven offline in Catch2 against the oracle, the curves on the JVM and the simulator against the same oracle, the session as exact fake-engine call lists, the UI with scripted readings and a frozen clock, the cost on devices; Kotlin tests use `FakeAudioEngine` (extended). | PASS |
| IV. Adaptive, Input-Agnostic UI | The section's layout by its own width and the window's height (one or two columns, one or any open card, the plot beside the knobs in a short window); every target at least 44 dp (the 36 dp "FX" button and the 40 dp knob keep the platform's minimum touch target, as the strips' Solo and Mute and the pan knob do); hover, tooltips, the wheel, a secondary click, focus groups, keys on every knob and handle, `e`; semantics on every knob, handle, plot, switch and the meter; tokens only; screenshots at 360, 600 and 840 dp, landscape, tablet, fold, desktop window and the largest font on both platforms (contracts/effects-ui.md; quickstart §12). | PASS |
| V. Document Model in Beats | The document stays the truth and the engine a derived view re-pushed on every bind; a delay in time stores its note value and the engine converts it with its own tempo every block; the seven edits are pure and each gesture one snapshot; format version 1 with defaults, forward-compatible, an unknown effect preserved (R12, R16, R17). | PASS |
| VI. Simplicity | No dependency added; one controller instead of a third ViewModel; one presence ramp for add, remove, move and the switch; the mixer's readings pattern reused; no preference; FR-072's exclusions honoured. Built rather than reused: the curve toolkit (the owner's request; the one library examined cannot do it), the oracle, the hand-written serializer (Complexity #1, #4, #5). | PASS |
| VII. Code Organisation | One type per file; packages `core.curve`, `core.effects`, `core.effects.plot`, `core.project`, `engine`, `ui.curve`, `ui.effects` (the package the constitution names), `ui.designsystem`, `ui.session`, `ui.mixer`, `ui.tracksettings`, `ui.navigation`, `ui.devtools`; C++ under `engine/src/effects`; `internal` by default. | PASS |
| VIII. Skill-Guided Kotlin and Compose | Routed through `using-chrisbanes-skills` on 2026-11-11; `compose-animations`, `compose-performance` (deferred reads), `compose-component-design`, `compose-state-and-effects`, `compose-focus-navigation` and `kotlin-api-design` read for the plan. contracts/skills-and-audit.md names the owning skill and rules per package and adds a review task per phase. The choices follow them: `Animatable` only where interruption needs it (the glide, the knob's return) and `AnimatedVisibility` where content must leave composition (a card's body); frame-rate state read in draw and layout lambdas; `modifier` first, primitives and callbacks, no Boolean shape flags; the three screen seams for the master's screen; a focusable surface with role, semantics and its own keys per handle; members on the types they concern and no point objects in hot paths; exhaustive `when`s without `else`; one named launch owned by the ViewModel's scope; every Gradle command through `gradle-run`. | PASS |
| Technology & Architecture Constraints | KMP + Compose, multiplatform ViewModel, Navigation 3 (one nested entry, no destination: v1.3.6), Metro, DataStore untouched, `kotlinx.serialization`; engine C++ with a C ABI (revision 9), Oboe and RemoteIO unchanged; hand-written DSP as the constitution's engine stack says, nothing forbidden; design tokens from `DESIGN.md` and `theme.json` (none added); the transport bar on "the screens opened from" Timeline, the master's effects among them; the Metronome destination untouched; product name unchanged. | PASS |
| Development Workflow & Quality Gates | Build order (v1.3.6): … mixer (012), **effects (013)**, automation (014) … — this plan implements exactly step 013 and pulls nothing forward (no automation, sends, limiter). Instrumentation: nine sections, two counters, twenty-three anchors, the `effects` journey with its load phase, the regenerated profile, the labelled sessions on every available device (contracts/perf-instrumentation.md). Definition of done maps to the lanes on every target, the screenshots on both platforms, the compose report, the listening and loopback checks, the thread audit, the skill review and the Stitch sync (quickstart §2–§15). | PASS |

**Post-design re-check (after Phase 1)**: unchanged; five choices a reviewer could read as
deviations are in Complexity Tracking. No spec change was made during planning. Four points
were flagged for `/speckit-analyze` rather than changed here, and the analysis of 2026-11-12
settled them with the owner (spec, Clarifications, session 2026-11-12): (1) a distortion
delays its track by at most 0.25 ms while it is on, uncompensated (R10): FR-052 now states
that bound and SC-006 names a rack of one of each effect; (2) the monitored input follows
the armed track's pan as well as its effects, which FR-054 states ("as its clips do") and
feature 010 did not do (R6): confirmed, and 010's FR-016 is amended with the documents that
follow; (3) the compressor's ratio handle is offered only while the threshold is at most
−3 dB, since at 0 dB the curve's right end does not move with the ratio: FR-029 now says so
(the knob always works); (4) the `effects` journey moves one card up and down so that the
"card move" section is measured: the spec's journey now lists the step.

The same analysis changed four things in the design documents. FR-006 is narrowed: a drag in
progress continues while its control stays in place and otherwise ends as a release with its
value kept (a held control calls `onSettled` as it is disposed); no gesture is carried
between the two forms. The two columns follow the rack's own width (FR-063), as `RackLayout`
already did. Two controls of one effect held together are one undo step, which is the
coalescing of contracts/effects-session.md as it stands. `Knob` and `CurveHandle` gain a
second callback, `onStepped`, for key and wheel steps, so that a run of steps closes after
500 ms (FR-014) while `PanKnob` keeps settling every step; their keys are listed for the
shortcut sheet in a scope `Effects` (FR-065), each control being its own target.

## Project Structure

### Documentation (this feature)

```text
specs/013-track-effects/
├── plan.md              # This file
├── research.md          # Phase 0: decisions R1–R28 with evidence (code maps, the library examined, the DSP choices, the oracle)
├── data-model.md        # Phase 1: document, plot mathematics, engine seam, C++ structures, session/UI state, layout, perf names, transitions
├── quickstart.md        # Phase 1: targets, run conditions, lanes, every user story, the measurements, screenshots, perf, threads, the Stitch sync, the documents that follow
├── contracts/
│   ├── engine-c-abi-v9.md       # functions, structs, renderer rules, build, bindings, the Kotlin seam, Catch2 tests
│   ├── effect-dsp.md            # settings and laws, each effect's sound and curve, the presets' values, the oracle and its tolerances
│   ├── curve-toolkit.md         # the mathematics and its figures, drawing, the glide, handles, the gallery, tests
│   ├── effects-session.md       # document and wire shape, the seven edits, the session's sync, state holders, keys, tests
│   ├── effects-ui.md            # section, cards, plots, knobs, the master's screen, layout, gestures, keyboard, semantics, copy, tests
│   ├── perf-instrumentation.md  # catalogue, anchors, the effects journey and its load phase, engine timing, profile, sessions
│   └── skills-and-audit.md      # skill contracts per package, the per-phase review, the thread audit
├── checklists/requirements.md
├── evidence/            # created during implementation: listening.md, latency.md, motion.md, load.md, engine-timing.md, trial-round.md, main-thread-audit.md, skill-review.md, profile.md, perf-session.md, compose-report/
├── screenshots/         # created during implementation (quickstart §12) with NOTES.md
└── tasks.md             # Phase 2 output (/speckit-tasks)
```

### Source Code (repository root)

```text
app/
├── README.md                                        + rows: effects, the fixture tool, the gallery's argument
├── tools/effects_oracle.py, make-effect-fixtures.py (new), tests/test_effects_oracle.py; fetch-material-symbols.sh (run: six glyphs)
├── tracepulse.yml                                   journeys + effects
├── engine/
│   ├── CMakeLists.txt                               + src/effects glob, -O2 on those sources
│   ├── include/tembra_engine.h                      ABI 9 (contracts/engine-c-abi-v9.md); tembra_trace_names.h regenerated (63)
│   ├── src/engine_info.cpp                          version 0.8.0, ABI 9
│   ├── src/core/engine_core.{h,cpp}                 + effects_ mutex, createEffect/destroyEffect/setRack, lock-free setters, watch, readEffects, FlushDenormals in onRender
│   ├── src/core/audio_health.{h,cpp}                + broken_output (64 bytes)
│   ├── src/effects/ effect.h, effect_params.h, presence.h, setting_smoother.h, idle_gate.h, biquad.h, delay_line.h, oversampler.{h,cpp},
│   │               distortion_effect.{h,cpp}, eq_effect.{h,cpp}, compressor_effect.{h,cpp}, reverb_effect.{h,cpp}, delay_effect.{h,cpp},
│   │               effect_rack.{h,cpp}, rack_table.h, effect_pool.{h,cpp}, effect_levels.h, flush_denormals.h, effects_abi.cpp
│   ├── src/mixer/track_strip.{h,cpp}                + processStereo (the source's law)
│   ├── src/mixer/master_bus.{h,cpp}                 mix() before finish
│   ├── src/transport/transport_renderer.{h,cpp}     racks before the strips, rings after a clip, the monitored input into its track, the master's rack, reset on seek while stopped, the guard, readings
│   ├── android/src/main/cpp/tembra_jni.cpp          + nine natives, broken_output
│   └── tests/ CMakeLists.txt (+ tests, RT sources), renderer_harness.h (moved out of transport_renderer_test), fixtures/effect_fixtures.h (generated),
│              biquad_test, eq_effect_test, compressor_effect_test, distortion_effect_test, reverb_effect_test, delay_effect_test, effect_presence_test,
│              effect_idle_test, effect_fuzz_test, effect_timing_test, effect_params_test, effect_pool_test, effects_abi_test, effect_rack_test,
│              effects_renderer_test; audio_health_test, mixer_abi_test, engine_info_test, trace_shim_test, trace_poison, transport_renderer_test extended
├── shared/core/src/commonMain/kotlin/audio/tembra/core/
│   ├── curve/ Curve.kt, MutableCurve.kt, SegmentKind.kt, CurvePoint.kt, CurveBounds.kt, CurveNearest.kt, ThroughPoints.kt, CurveMorph.kt, HandleLimit.kt
│   ├── effects/ EffectId.kt, EffectType.kt, EffectRack.kt, Effect.kt, EffectSettings.kt, DistortionSettings.kt, DistortionCharacter.kt, EqSettings.kt, EqBand.kt,
│   │            EqBandType.kt, EqSlope.kt, CompressorSettings.kt, ReverbSettings.kt, DelaySettings.kt, NoteValue.kt, UnknownEffectSettings.kt, EffectSetting.kt,
│   │            SettingLaw.kt, SettingUnit.kt, EffectPreset.kt, EffectPresets.kt, RackTarget.kt, EffectSerializer.kt
│   ├── effects/plot/ PlotFrame.kt, PlotHandle.kt, PlotAxis.kt, Biquad.kt, Saturator.kt, CompressorCurve.kt, DistortionPlot.kt, EqPlot.kt, CompressorPlot.kt, ReverbPlot.kt, DelayPlot.kt
│   ├── project/ AddEffect.kt, RemoveEffect.kt, MoveEffect.kt, SetEffectOn.kt, SetRackOn.kt, SetEffectSettings.kt, AdjustEffect.kt, ProjectChange.kt;
│   │            Track.kt (+ effects), Project.kt (+ masterEffects), ProjectEditor.kt, ProjectValidator.kt, ValidationFailure.kt, EditRejection.kt, ProjectDerived.kt, IdGenerator.kt
│   └── commonTest/… curve/* (10; the JVM-only CurveAllocationTest is in :shared:ui's androidHostTest, since :shared:core has no JVM-only test set), effects/* incl. EffectFixtures.kt (generated), effects/plot/*, project/ProjectEditorEffectsTest, ProjectChangeTest, ProjectValidatorTest (+)
├── shared/engine/
│   ├── perf-catalogue.txt                           + 9 sections, 2 counters
│   ├── src/commonMain/kotlin/audio/tembra/engine/   EffectsAudio.kt, EffectLevels.kt, AudioEngine.kt (+ EffectsAudio), perf/AudioHealth.kt (+1), PerfSection.kt (+9), PerfCounter.kt (+2), AudioHealthPublisher.kt (+2), FakeAudioEngine.kt (+ effects)
│   ├── src/androidMain/…/NativeAudioEngine.android.kt (+ natives, reused arrays), src/iosMain/…/NativeAudioEngine.ios.kt (+ calls, one struct)
│   └── tests: commonTest FakeAudioEngineTest (+), PerfSectionCatalogueTest; androidDeviceTest + iosTest NativeAudioEngineEffectsTest, NativeAudioEngineEffectsCostTest, NativeAudioEngineBlockingDispatchTest (+), NativeAudioEngineTest (ABI 9)
├── shared/data/src/commonTest/…/projects/ DemoProjectGolden.kt (+ racks), ProjectDocumentCodecTest.kt (+), EffectSerializerTest.kt
├── shared/ui/
│   ├── src/commonMain/composeResources/drawable/ ic_bolt_24.xml, ic_equalizer_24.xml, ic_compress_24.xml, ic_waves_24.xml, ic_repeat_24.xml, ic_power_settings_new_24.xml
│   ├── src/commonMain/kotlin/audio/tembra/ui/
│   │   ├── curve/ PlotTransform.kt, CurvePath.kt, CurveGlide.kt, CurveHandle.kt
│   │   ├── designsystem/ Knob.kt, KnobDefaults.kt, KnobOrigin.kt; PanKnob.kt (a caller of Knob)
│   │   ├── effects/ RackController.kt, RackViewStore.kt, RackViewState.kt, RackUi.kt, EffectUi.kt, RackLayout.kt, RackCallbacks.kt, RackMessage.kt, EffectRackSection.kt, RackHeader.kt,
│   │   │            EffectCard.kt, EffectCardHeader.kt, EffectMiniature.kt, EffectCardMenu.kt, EffectPicker.kt, AddEffectButton.kt, EffectPlot.kt, PlotStyle.kt, EffectKnobs.kt, KnobField.kt,
│   │   │            EqBandRows.kt, ReductionMeter.kt, EffectLevelMirror.kt, MasterEffectsScreen.kt, MasterEffectsScreenContent.kt, MasterEffectsViewModel.kt, MasterEffectsUiState.kt,
│   │   │            MasterEffectsKey.kt, NestedTransport.kt, EffectsCopy.kt, EffectsTestTags.kt
│   │   ├── session/ EffectsEngineSync.kt, EffectTelemetry.kt; ProjectSession.kt (+ sync, coalescing, watch, overload, undo's change), SessionState.kt (+ effectsOverloaded)
│   │   ├── tracksettings/ TrackSettingsForm.kt (the section), TrackSettingsScreenContent.kt (+ snackbar, the section into view), TrackSettingsInlineRow.kt, TrackSettingsViewModel.kt (+ rack, history, messages),
│   │   │                  TrackSettingsUiState.kt, TrackSettingsKey.kt (+ section), TrackSettingsTestTags.kt; EffectsPlaceholder.kt removed
│   │   ├── timeline/ TimelineViewModel.kt (+ openTrackEffects, counts, the off-screen step message), TimelineCallbacks.kt (+2), TimelineScreen.kt, TrackUi.kt, TimelineViewState.kt, TimelineCopy.kt
│   │   ├── timeline/components/ TrackMenu.kt (+ Effects), TrackHeader.kt, TrackHeaderCompact.kt
│   │   ├── mixer/ FxButton.kt; MasterStrip.kt (+ button), MasterUi.kt, StripUi.kt, MixerStrip.kt (menu call site), MixerWindow.kt (+ the bridge)
│   │   ├── navigation/ ShellUiState.kt (nested), ShellViewModel.kt, TembraNavDisplay.kt (+ entry), NavigationShell.kt, NavigationShellContent.kt, DestinationContent.kt, Destination.kt (comment)
│   │   ├── shortcuts/ ShortcutAction.kt, ShortcutCatalogue.kt, ShortcutCopy.kt, TimelineShortcuts.kt, ShortcutDispatcher.kt, NestedTimelineShortcuts.kt,
│   │   │              ShortcutScope.kt (+ Effects), ShortcutTargets.kt (+ effects), EffectShortcuts.kt (the knob and handle keys' target)
│   │   ├── projects/ EffectsLoadProjectRequest.kt, EffectsLoadProjectSeeder.kt
│   │   ├── devtools/ DeveloperView.kt (+ CurveGallery), DeveloperViewScreen.kt, CurveGallery.kt
│   │   ├── platform/ WindowCapabilities.kt (+ openMasterEffects)
│   │   ├── theme/ TembraIcon.kt (+6)
│   │   └── perf/ PerfAnchors.kt (+23), EngineHealthJson.kt (+2), AudioHealthTicker.kt (+2)
│   ├── src/iosMain/… platform/IosWindowCapabilities.kt (+)
│   ├── src/commonTest/… effects/*, session/EffectsEngineSyncTest, ProjectSessionTest (+), tracksettings/TrackSettingsViewModelTest (+), timeline/TimelineViewModelTest (+),
│   │                   navigation/ShellViewModelTest (+), shortcuts/{ShortcutCatalogueTest (+), NestedTimelineShortcutsTest}, effects/RackAgreementTest (SC-012),
│   │                   projects/{EffectsLoadProjectRequestTest, EffectsLoadProjectSeederTest}, perf/PerfAnchorsCatalogueTest (90)
│   ├── src/androidHostTest/… curve/CurveAllocationTest, theme/IconAssetsTest (+)
│   └── src/uiTest/… designsystem/KnobTest, curve/{CurvePathTest,CurveGlideTest,CurveHandleTest}, effects/{EffectCardTest,EffectRackSectionTest,DistortionPlotTest,EqPlotTest,CompressorPlotTest,
│                     ReverbPlotTest,DelayPlotTest,ReductionMeterTest,MasterEffectsScreenTest,EffectsLargeFontTest,EffectsPointerTest,EffectsKeyboardTest,EffectsSemanticsTest,ScriptedEffectTelemetry}, devtools/CurveGalleryTest,
│                     tracksettings/{TrackSettingsScreenTest,TrackSettingsInlineRowTest}+, mixer/MasterStripTest+, navigation/TestViewModelFactory (+)
├── androidApp/
│   ├── src/main/kotlin/audio/tembra/android/ MainActivity.kt (+ the load argument, the window bridge), AndroidWindowCapabilities.kt (+)
│   ├── baseline-profile-coverage.txt                + effects
│   └── src/main/generated/baselineProfiles/{baseline-prof,startup-prof}.txt   regenerated
├── iosApp/ iosApp/ContentView.swift (+ the load argument); TembraPerfTests/ Anchors.swift (+23), Metrics.swift (+ effects), Journeys/EffectsJourney.swift, EffectsPerfTests.swift, ScreenshotMatrix.swift (+13 states), iosApp.xcodeproj
├── perf-benchmarks/src/main/kotlin/audio/tembra/perf/ journeys/Anchors.kt (+23), journeys/EffectsJourney.kt, EffectsJourneyBenchmark.kt, PerfMetrics.kt (+ effects), BaselineProfileGenerator.kt (+), ProfileComparisonBenchmark.kt (+ effects)
├── perf/tracepulse/ config.py, catalogue.py (+ journey, +2 audio rows), orchestrate_android.py, orchestrate_ios.py, collect_android.py, collect_ios.py, traces_android.py, report.py, schema/*.json; tests/*; README.md
└── (repository root) .github/workflows/ci.yml (+ the tools' unittest step), CLAUDE.md, design/stitch/{DESIGN.md, README.md, screens.json, screens/track-effects/*}, docs/research/kmp-code-architecture.md,
    specs/{002,009,010,012}/spec.md, specs/009-timeline-arranger/contracts/project-document.md, specs/009-timeline-arranger/fixtures/demo-project.json
```

**Structure Decision**: no new Gradle module. The curve toolkit, the effect model and the
plot mathematics go to `:shared:core`, where the next feature's lanes can use the curves
without Compose; the edits stay in `core.project` because `ProjectEdit` is sealed there. The
ABI and the seam go to `engine/` (a new `src/effects` directory with its own glob) and
`:shared:engine` (a new `EffectsAudio` interface the facade extends, beside `TimelineAudio`).
The rack's UI is the new `ui.effects` package the constitution's Principle VII names; the
drawing half of the toolkit is `ui.curve`; the rotary control is generalised in
`ui.designsystem`. The oracle and the fixture generator join `app/tools/` beside the
measurement scripts and their tests.

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|-------------------------------------|
| #1 A hand-written curve toolkit instead of a library (Principle VI "prefer the platform and the decided libraries over custom implementations") | The owner asked for separate logic that draws Bézier curves and is used to configure the effects; the next feature's automation lanes need the same mathematics in the model, without Compose (research R3). | `androidx.graphics:graphics-shapes`: its `Morph` takes only closed `RoundedPolygon`s, a `Cubic`'s evaluation and bounds are internal, and it has no height-at-position or nearest point; Compose's `Path` and `PathMeasure` draw and measure length but answer none of FR-040's questions in the model. |
| #2 A second mutex in the engine (`effects_`) and a per-effect block of atomics, beside `commands_`, the triple buffers and `MixParams` | A rack edit must not wait behind `commands_`, which record-stop holds for up to a second (feature 012's finding), and a knob drag from the main thread must be a few atomic stores; a triple buffer allows one writer, atomics allow any thread (research R6, R7). | Rack edits under `commands_` (FR-051's 50 ms fails during a record-stop); settings in the rack table's triple buffer (a second writer breaks its rule; a 4 KB copy per drag step). |
| #3 The effects' sources compiled at `-O2` in every configuration, unlike the rest of the engine | Debug apps and `engineHostTest` pass no optimisation flag; unoptimised per-sample DSP would make the timing test meaningless and a debug build crackle with a handful of effects (research R19). | A release build type for the whole host test (changes every existing test's build and its `assert`s); a second optimised test executable (two builds of the same sources to keep in step). |
| #4 The same formulas three times: C++, Kotlin and a Python oracle with generated fixtures | SC-003 compares a Kotlin curve with a C++ sound, and Kotlin tests must never link the engine (Principle III); an independent third statement gives both one expected table and is the readable reference for the presets (research R19). | Hand-typed golden numbers (unreviewable, stale after any preset change); a file written by the C++ tests and read by Kotlin tests (couples two lanes and their order). |
| #5 A hand-written serializer that keeps an effect of an unknown type, against rule 3 of 009's document contract ("unknown content is not preserved") | FR-038: a project carrying an effect a build does not know must open, play and keep it; a sealed hierarchy with the default discriminator throws, which the codec turns into a project that cannot be opened (research R16). | Dropping unknown effects (a project opened once by an older build loses them on its next save); a format version step (nothing to migrate, and an older build would refuse the whole project). |

## Workflow notes carried into `/speckit-tasks`

- **Order**: the oracle and its fixtures; the curve toolkit in `:shared:core` (tests first,
  no UI); the engine: the common pieces, the five effects each against the oracle, the pool,
  the rack, the renderer rules, ABI 9 and the bindings; the model, the seven edits and the
  document; the session's sync; `Knob` and `ui.curve`; the cards and plots inside the track
  settings; the master's screen, the button, the doors and the keys; presets, messages and
  the overload notice; the gallery; the instrumentation and journeys; the verification on
  every target; the documents that follow and the Stitch sync.
- **The smallest useful cut**: User Stories 1 and 2 (a track's rack on the settings screen
  with the five effects, their curves and the glide) stand without the master's screen, the
  doors beyond the menu entry, the presets and the gallery.
- **Bit-exactness first**: `effects_renderer_test`'s "a project without effects is bit-exact
  to revision 8" is written before the renderer is touched and stays green in every later
  task.
- **Threads**: the setters' timing test under a held `commands_` and the facade cost test
  are written before the ABI functions; the allocation hook lands with the first effect.
- **Skill review**: one review task closes each phase and writes `evidence/skill-review.md`;
  the last covers the whole diff and the compose report.
- **Every target**: one lane task per target of quickstart §2 (Sonnet-class sub-agents, one
  target each, through `gradle-run` and `tools/gradlew-device.sh`, run conditions first,
  exact failing test names back); the release build on every attached device and simulator;
  the screenshot set on every form factor; the labelled sessions after the merge; every
  skipped target named with the reason in `screenshots/NOTES.md`; no emulator created.
- **Sounding steps**: quickstart §5 to §9, announced before they start; everything else under
  the owner's run conditions.
- **With the owner**: the listening pass over the twenty-one presets and the first look at
  the cards (a design iteration, as the earlier features had); SC-001's five users.
- **Stitch**: the built states uploaded beside the two "Track Effects Suite" screens and the
  export re-pulled as the last implementation task (quickstart §15).
