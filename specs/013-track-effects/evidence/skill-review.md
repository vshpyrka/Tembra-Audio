# Feature 013 — skill review (contracts/skills-and-audit.md §B)

One review of the whole feature after it was built, laid out by implementation phase (T073, T093, T105, T113, T119,
T127, T132, T138, and the review half of T169). The phases' own review tasks were not run while the phases were
built, so every row below comes from this one pass on 2026-11-23.

**What was reviewed.** The diff `9b5b3a1b..c7216962` on `:shared:core` `curve`, `effects`, `project`; `:shared:engine`
`src`; `:shared:ui` `curve`, `effects`, `session`, `designsystem/Knob*`, `tracksettings`, `timeline`, `mixer`,
`navigation`, `shortcuts`, `devtools`, `projects/EffectsLoad*`, `perf`, with their tests; and, for Principle I,
`engine/src/effects/*`, `transport_renderer.*`, `engine_core.*` and the JNI shim. Line numbers are of `c7216962`.

**How.** The files were routed through `using-chrisbanes-skills`; the nine owner skills' procedures were loaded
(`kotlin-api-design`, `kotlin-control-flow`, `kotlin-concurrency-and-flow`, `compose-state-and-effects`,
`compose-component-design`, `compose-performance`, `compose-animations`, `compose-focus-navigation`,
`compose-ui-testing-patterns`). I walked the engine (C++), the seam and `ui.session` myself (of `engine/src/effects`: the pool, the rack, the table, the settings block, the ABI file, the common helpers and the delay, the compressor and the reverb read whole; the equaliser, the distortion, the oversampler, `biquad.h` and `effect_kinds.h` swept for allocation, locks, I/O, traces, block-sized buffers and unbounded loops, their sound being the oracle tests') and read
`compose-performance`'s deferred-reads and stability references and `compose-state-and-effects`' side-effects
reference. Four slices were walked in parallel by forks of this review, read-only, each told to read its slice whole
and the focused references first: the Kotlin core; the drawing side (`ui.curve`, `Knob`, the plots, the gallery); the
state holders, cards and hosts; the tests. The third slice's report names the references it read (side-effects,
state-hoisting, structured-concurrency, flow-state-events); the other three do not list theirs. I read the cited
lines of every medium finding and of the low ones I name as checked; the rest of the low findings are recorded as
the slice reported them, by reading, not run.

**What was run.** `engineHostTest` (475 of 475 at `c7216962`, 477 of 477 with the fixes), `checkAndroidHost
--warning-mode all` after the fixes (core 717, engine 83, data 177, ui 817, zero warnings), the compose compiler
report. No uiTest, no device, no simulator: the three fixes touch the engine and `:shared:core` only.

**Severity.** High: a defect a user meets in ordinary use, or a broken rule of Principle I or of the thread audit.
Medium: behaviour that contradicts a requirement, or a test gap that lets one through. Low: everything else worth a
line. Fixed findings name their commit; the others say what the integrator would do.

**Counts.** 35 findings: 2 high (both fixed), 5 medium (none fixed by the review; all five fixed afterwards, on
2026-11-23 and 24, test-first on the simulator: commits `60357f21`, `3749d421`, `ebba8ff9`, `94e8c36e`, named in
their rows), 28 low (2 fixed).

## Phase 2 — Foundational (T073)

Files: `core/curve/*` (9), `core/effects/*` (23), `core/effects/plot/*` (12), `core/project/` (the seven edits,
`ProjectChange`, `ProjectDerived`, `ProjectField`, `TrackField`, `EditRejection`, `IdGenerator`, the diffs of
`ProjectEditor`, `Track`, `Project`), `data/projects/ProjectValidator.kt`; `engine/` `EffectsAudio`, `EffectLevels`,
`FakeAudioEngine`, `FakeEffect`, both `NativeAudioEngine` actuals, the JNI shim; `ui/session/` `EffectsEngineSync`,
`EffectWatchSlots`, `EffectTelemetry`, `ProjectSession` (diff), `SessionState`; `engine/src/effects/*` (30 files),
`engine/src/core/engine_core.*`, `audio_health.*`, `engine/src/transport/transport_renderer.*`.

Skills: `kotlin-api-design`, `kotlin-control-flow`, `kotlin-concurrency-and-flow`; "The callback" of §C.

| Phase | File:line | Skill | Finding | Fix (commit) or why not |
|---|---|---|---|---|
| 2 | `engine/src/effects/effect_rack.cpp:171-183` (`tryAdopt`), with `ui/session/EffectsEngineSync.kt:264-273` | Principle I (bounded work), rule 6 | **2-1, high.** Two racks that exchange effects never adopt. After two tracks with effects change places, `pushRacks` empties both racks and gives each the other's effect in one burst; the callback sees only the last table. Each rack then waits in `tryAdopt` for the other to release its effect's `owner`, which only `adopt()` clears: both wait for ever. The leaving effects stay at zero, so both tracks play dry; `changingRacks_` never returns to zero, so the callback never calls the table settled and no destroyed effect is freed until the transport closes. Any rotation of tracks that all hold effects does the same. `effect_rack_test` had the one-way move only. | **Fixed, `423c9509`.** A rack lets go of the effects that leave it for good as soon as they are out (`letGo`), before the owner check. New case "racks that exchange their effects in one table each let go of their own and take the other's" (two racks, three racks), red before, green after |
| 2 | `engine/src/core/engine_core.cpp:374`, with `ui/perf/AudioHealthTicker.kt:36` and `ui/App.kt` (the ticker composed in every build) | §C part 1 ("none takes `commands_`"), `kotlin-concurrency-and-flow` | **2-2, high.** The feature made the one-second health read part of every build (the overload watch). `readAudioHealth` took `commands_` for the capture counters; record-stop holds it for up to a second and play, open and close for tens of milliseconds, so the main thread could stall behind them. Measured: 203 ms behind a 200 ms hold | **Fixed, `e42590fb`.** The mutex is tried; a read that finds it held keeps the capture counters of the reading before. New case "the health read of the overload watch returns within a millisecond while another thread holds the command mutex". An alternative the integrator may prefer: read the health off the main thread; the Android actual's scratch array is shared, which is why I did not |
| 2 | `core/effects/EffectSerializer.kt:32`, `:55-56` | `kotlin-api-design` | **2-3, low.** The comment said only a missing `id` or `type` is refused; an `on` that is neither true nor false throws too, for any type, so `{"id":…,"type":"shimmer","on":1}` makes the project unreadable although FR-038 keeps unknown effects. `EffectSerializerTest` pins the refusal | **Comment fixed, `a2a5e59f`.** Whether such an effect should be kept whole as `UnknownEffectSettings` instead is a choice for the owner |
| 2 | `core/effects/plot/DelayPlot.kt:97` | Principle VI | **2-4, low.** `fill(settings, tempo, signature, into)` never reads `tempo`; callers must still supply one, and it is why `tempo` travels down through `EffectPlot`, the card and the miniature for the delay | Not changed: data-model.md asked for the parameter. Drop it, or record it as the plan's |
| 2 | `engine/src/iosMain/…/NativeAudioEngine.ios.kt` (`createEffect`, `setRack`, `setEffectParams`) | §A, row `engine` | **2-5, low.** "The actuals allocate nothing per call" does not hold for three calls on iOS: each copies its array into a `memScoped` arena. They happen a few times per edit, never per frame; the frame-rate calls allocate nothing | Not changed: a shared scratch would be touched by the bind's thread and the main thread at once. The contract's sentence should say "per frame-rate call" |
| 2 | `core/curve/MutableCurve.kt:322-326` (`mouldAxis`) | arithmetic | **2-6, low.** For `0 < t < ~3e-8`, `1f - t == 1f`, so `ratio == 0f` and the handle becomes ±Infinity or NaN while `mould` returns true. `CurveMouldTest` tries t = 0, 1, −0.5, 1.5 only. One caller, the debug gallery | Not changed. Return false when `ratio == 0f`, with that case in the test |
| 2 | `core/effects/plot/CompressorPlot.kt:50-53`, `ReverbPlot.kt:76-79`, `DelayPlot.kt:99-105`, `EqPlot.kt:105-106`, `:354-366`, `DistortionPlot.kt:248-253` | `kotlin-api-design` ("closed types own their ranges") | **2-7, low.** The plots restate every range and fallback as literals (`held(settings.thresholdDb, -60f, 0f, -18f)`) instead of asking the settings' own `EffectSetting`. Two fallbacks already differ from the defaults (Drive 0 against 0.35; a band's frequency 20 Hz against its own place). Unreachable from a valid document | Not changed: the literals may be what keeps the fill free of boxing (unmeasured). Add a test that pins them to `EffectSetting.range` |
| 2 | `core/effects/plot/DistortionPlot.kt:179` | arithmetic | **2-8, low.** `share()` calls `roundToInt()` on a value that throws for NaN; the other plots' hover text goes through `SettingUnit.format`, which gives "—". Unreachable today (`PlotState` returns early outside 0…1) | Not changed. Return "—" for NaN |
| 2 | `engine/src/effects/effect_pool.h:223-251`, `effect_pool.cpp:87-104` | Principle I, resources | **2-9, low.** A destroyed effect is freed only on the callback's word (`settled_`, `blocks_`), which moves only while `renderBlock` runs. If the stream stalls while the transport stays open (an interruption), every add-and-remove keeps a slot, and at 520 the pool refuses creates until the callback runs again or the transport closes | Not changed: it is the safe side of the retire rule. Recorded so that a refused create during an interruption is not a surprise |
| 2 | `core/curve/*` | `kotlin-api-design` | Each ability is a member of the type it concerns (`Curve.kt:88`, `:109`, `:153`, `:175`, `:200`, `:224`; `MutableCurve.kt:141`, `:155`, `:170`); one immutable value type and one scratch (`Curve.kt:20`, `MutableCurve.kt:17`); no helper object but `ThroughPoints` and `CurveMorph`'s companion, which the contract names; `into:` forms over flat arrays in hot paths, `CurvePoint` only where a test or a tool reads a result | by construction |
| 2 | `core/effects/*`, `core/project/*` | `kotlin-control-flow` | A sealed `EffectSettings` with an explicit `UnknownEffectSettings`; exhaustive `when`s without `else` (`EffectSerializer.kt:72-91`, `EffectSettings.kt:33-48`, `Biquad.kt:189-228`, `ProjectEditor.kt:28-58`, `ProjectSession.kt:882-898` and `:1006-1015`, `EffectsEngineSync.kt:115-135`); every `else` left in the slice is over a string or a Boolean condition. No `require`, `check`, `!!` or `error()` under `core/effects`; ranges are the validator's. Every rejection is a named case (`EditRejection.kt:47-65`) | by construction |
| 2 | `engine/…/EffectsAudio.kt`, both actuals, `tembra_jni.cpp` | `kotlin-api-design`, `kotlin-concurrency-and-flow` | Nine member functions on the seam, none suspending; `EffectLevels` a mutable scratch for one reader; the shim checks every array's length against the count before it copies to its stack and keeps handles positive | by construction |
| 2 | `ui/session/EffectsEngineSync.kt`, `EffectWatchSlots.kt`, `ProjectSession.kt:715-750` | `kotlin-concurrency-and-flow` | No new launch site in the session. The bind's creates run inside the transport's bind on `EngineDispatchers.blocking`, which is also where `closeTransport` runs, so a close queued during a bind runs after it. While a bind runs the main thread leaves the sync alone (`effectsBinding`, set and read on the main thread only) and the bind ends with the difference (`:731`). A watched effect's slot is emptied before its destroy (`beforeDestroy`). The health watcher uses the ticker that exists | by construction |
| 2 | `engine/src/effects/effect_params.h:63-74` | Principle I | The settings block is a seqlock over 24 atomics: release stores by the writer of a whole set, an acquire fence before the reader's second look at the version, so a reader that saw one value of a set in progress also sees the odd version. Four-thread tests in `effect_params_test` | by construction |
| 2 | `engine/src/effects/effect_pool.*`, `effect_rack.*` | Principle I (use after free) | Walked for a window in which the callback could touch a freed effect: a rack runs only slots a published table named; a destroy is refused while the host's table names the handle; the free waits for the callback's settled version and two ended blocks; the watch path resolves the generation first and reads an effect only if it sounded in this block. `open`, `close`, `silence` and `bind` run while no callback can reach the renderer (`callbackTransport_` is null and the output closed, or not yet set). I found no such window | by construction |
| 2 | `engine/src/effects/*` but the pool and the ABI file | Principle I | No allocation, lock, I/O or trace: a search finds one `assign`, in `DelayLine::prepare` (host thread). Every `process` walks the block in control periods of 32 frames with no block-sized scratch, so any frame count is taken; the rack's two dry buffers hold 4096 frames and the renderer cuts larger callbacks. Proven by the allocation hook and the poison build (main-thread-audit.md, part 2) | by construction |

## Phase 3 — User Story 1, the rack in the track settings (T093)

Files: `designsystem/` `Knob`, `KnobDefaults`, `KnobOrigin`, `PanKnob`, `PanKnobDefaults`; `curve/` `PlotTransform`,
`CurvePath`, `CurveHandle`, `ReadoutPlace`; `effects/` `RackController`, `RackViewStore`, `RackViewState`, `RackUi`,
`EffectUi`, `RackLayout`, `RackCallbacks`, `EffectRackSection`, `RackHeader`, `EffectCard`, `EffectCardDefaults`,
`EffectCardHeader`, `EffectKnobs`, `KnobField`, `EqBandRows`, `EffectPicker`, `AddEffectButton`, `EffectLabels`,
`EffectsCopy`; `tracksettings/*`; the diffs of `timeline/*` and `timeline/components/*`; tests `KnobTest`,
`CurvePathTest`, `CurveHandleTest`, `EffectCardTest`, `EffectRackSectionTest`, `TrackSettingsScreenTest`,
`TrackSettingsInlineRowTest`, `RackControllerTest`, `RackViewStoreTest`, `CurveAllocationTest`.

Skills: `compose-component-design`, `compose-performance`, `compose-state-and-effects`, `compose-animations`,
`compose-ui-testing-patterns`.

| Phase | File:line | Skill | Finding | Fix (commit) or why not |
|---|---|---|---|---|
| 3 | `designsystem/Knob.kt:175-189` | `compose-animations`, spec FR-043 | **3-1, medium.** A knob eases behind a change it does not hold. While a plot handle is dragged, the matching knob's `travel` changes every frame; once one change exceeds 1.5 steps (`FOLLOWED_STEPS`), `turn.animateTo` restarts a 300 ms tween from the lagging pointer each frame, so the knob trails the finger until the drag rests. FR-043 names the knob among what is never eased behind a drag. The same reaches `PanKnob` when the pan is dragged from another surface. `KnobTest` has a jump from outside and a held knob, nothing continuous from outside | Fixed after the review, `60357f21`: the card's knobs and its plot share one `CardHold`, which counts the controls a pointer holds, plot handles included; a knob asks it (`Knob.followsAtOnce`) and snaps to a change from outside while one is held. Frozen-clock tests first: `EffectCardPlotTest.aHeldHandleMakesTheKnobOfItsSettingFollowInTheSameFrame`, `KnobTest.aChangeFromOutsideIsShownAtOnceWhileAnotherControlHoldsTheValue`. The wire is the card's own, not `EffectUi.held`, which 3-5 still describes. Not done: `PanKnob` passes no `followsAtOnce`, so the mixer's pan knob still turns after a pan dragged on another surface |
| 3 | `tracksettings/TrackSettingsInlineRow.kt:60-73`, `:90-98` | `compose-state-and-effects` | **3-2, medium.** The inline rows share one ViewModel, which keeps its last track. The row's first composition reads `viewModel.uiState` before `DisposableEffect { viewModel.open(trackId) }` has run and the content has no `state.trackId == trackId` guard: opening track B's row after A draws A's name, gain, pan and whole rack in B's row for one frame, takes and drops A's compressor slots, and marks the "rack open" perf section on the stale rack. The mechanism is feature 009's; this feature puts the rack into it. The screen guards the same case (`TrackSettingsScreen.kt:50`, `shown`) | Fixed after the review, `94e8c36e`: confirmed on the simulator frame by frame (the second track's row read the first's name and held its rack for one frame), then the row shows the ViewModel's state only once it is this track's; until then a form of its own track with nothing in it and no rack, the section request kept. The same stale frame carried `closed`: a row opened after a track was deleted from its inline row collapsed at once; fixed by the same guard. `TrackSettingsInlineRowTest.aRowOpenedAfterAnotherTracksNeverShowsThatTracksNameOrRack`, `.aRowOpenedAfterADeletedTracksIsNotCollapsed` |
| 3 | `designsystem/Knob.kt:111`, `:130-138` | `compose-state-and-effects` | **3-3, low.** `offer` and `stepBy` compare with and step from `current`, the composition's copy, which lags the last report by a frame: two wheel notches or key repeats inside one frame move one step. `CurveHandle` keeps what it last reported (`:204-207`). Inherited from 012's pan knob | Not changed. Keep the last offered travel in a remembered holder |
| 3 | `designsystem/Knob.kt:191-193` | `compose-component-design` | **3-4, low.** `modifier` lands on the dial inside `TembraTooltip`, not on the component's root; a parent-data modifier from a caller would be lost. No caller passes one, and `PanKnob` passes semantics that must merge with the dial's node. Inherited | Not changed |
| 3 | `effects/EffectUi.kt:43-53`, `RackController.kt:231`, `:409-410`, `:472-475` | Principle VI | **3-5, low.** `EffectUi.held` and `EffectUi.reveal` are computed and tested and no composable reads either: the card counts its held knobs itself (`EffectCard.kt:84`) and the section brings an added card into view through its own latch (`EffectRackSection.kt:88`). The comment "a host keys its effect on it" is not true | Not changed: either wire them (3-1 wants `held`) or remove them with their tests |
| 3 | `core/effects/EqSettings.kt:104`, called at `effects/EffectKnobs.kt:146` | `compose-performance` (stability) | **3-6, low.** `settingsOf(band)` built a new list on every call, in a composable body; `SettingKnobs` takes it as an unstable `List` parameter, so the band's knobs could never be skipped | **Fixed, `a2a5e59f`.** The lists are built once per band; `EqSettingsTest.aBandsThreeSettingsAreTheSameListEveryTime` |
| 3 | `uiTest/…/tracksettings/TrackSettingsScreenTest.kt:123-127`, `uiTest/…/effects/MasterEffectsScreenTest.kt:91-94` | `compose-ui-testing-patterns` (one wiring smoke test per state holder) | **3-7, medium.** Both screens' message tests drive a copy of the collector written in the test host. The real collectors (`TrackSettingsScreen.kt:55-59`, `MasterEffectsScreen.kt:43-47`) are composed only in tests that send no message, so deleting or mis-keying one leaves every test green while no screen shows a removal's Undo (FR-012) or the overload notice (FR-056) | Fixed after the review, `3749d421`: three cases per screen over `TestViewModelFactory` and the real screen (`TrackSettingsScreenTest`, `MasterEffectsScreenTest`, "theWiring…"): a removal through the card's menu shows "… removed" and its Undo restores the effect; a step that is not the rack's on show, undone with the section's Undo, is named; the overload notice is shown once and reported. All six passed on the code as it stood: the gap was in the tests |
| 3 | `uiTest/…/effects/PlotTest.kt` (`picture()`, `miniature()`), `EffectCardTest.kt:209`, `:213`, `:440`, `EffectRackSectionTest.kt:487-500`, `:727`, `mixer/MasterStripTest.kt:139-147`, `curve/CurveHandleTest.kt:839-866` | `compose-ui-testing-patterns` | **3-8, low.** About two dozen static pixel probes capture after `waitForIdle()` with the clock running; the row's "a frozen clock before every visual assertion" holds for every motion assertion, not for these. Two files type `DURATION_MILLIS = 300L` where the others read `TembraMotion().standardDuration` | Not changed: deterministic today (no endless animation; most hosts use reduce motion). Freeze inside the two capture helpers |
| 3 | `androidHostTest/…/curve/CurveAllocationTest.kt:87-98`, `EffectPlotAllocationTest.kt:113-126` | test that can pass on a broken build | **3-9, low.** The meter takes the least of five rounds after 20 000 warm-up calls with no JVM flag; by then HotSpot can scalar-replace a temporary that does not escape, which ART and Kotlin/Native would allocate per frame. The positive control stores into a field, so it shows only that an escaping allocation is seen. No such temporary was found in the fill paths | Not changed. Run the two classes with `-XX:-DoEscapeAnalysis` and add a non-escaping control |
| 3 | `effects/RackController.kt`, the two ViewModels | `compose-state-and-effects`, `kotlin-concurrency-and-flow` | Durable state and intents in one `UiState` per ViewModel (`combine(…).stateIn(viewModelScope, Eagerly, current)`: `TrackSettingsViewModel.kt:65-66`); `RackCallbacks` built once (`RackController.kt:91-108`); atomic updates (`marks.update`, `view.update`); one named launch, `closeStepRun` (`:315`), owned by the ViewModel's scope and ended by `settled`, `point`, `hidden` and a first press; none in a constructor or `init` | by construction |
| 3 | `effects/EffectCard.kt`, `EffectRackSection.kt`, `KnobField.kt` | `compose-component-design`, `compose-animations`, `compose-focus-navigation` | `modifier` first and on the root in every composable but 3-4; a card's body leaves composition through `AnimatedVisibility` (`EffectCard.kt:121`); cards keyed by effect id (`EffectRackSection.kt:203`); the dim read in `graphicsLayer { }` (`EffectCard.kt:103`); a `focusGroup` per card (`:98`); a knob that leaves under the finger settles once (`Knob.kt:148-156`, `KnobTest.aKnobRemovedWhileItIsHeldSettlesOnce`). `showHistory: Boolean` adds two fixed buttons, as the UI contract prescribes for `RackHeader`: not a shape flag over caller content | by construction |
| 3 | `uiTest/…` | `compose-ui-testing-patterns` | The plain content composables are driven with controlled state (`EffectRackSectionTest.kt:105-121`); injected interaction sources for the two primitives (`KnobTest.kt:531-546`, `CurveHandleTest.kt:789-802`); semantics before pixels as a suite; no `Thread.sleep` or real-time delay; the 500 ms step close on virtual time (`RackControllerTest.kt:395-418`); no test of `:shared:ui` links the real engine | by construction |

## Phase 4 — User Story 2, the plots (T105)

Files: `curve/CurveGlide.kt`, `CurveHandle.kt`; `effects/` `EffectPlot`, `PlotState`, `PlotDrawing`,
`PlotPointerInput`, `PlotReadout`, `PlotSettings`, `PlotStyle`, `PlotCanvas`, `PlotCurveHeight`, `PlotDefaults`,
`PlotDigits`, `EffectMiniature`, `ReductionMeter`, `EffectLevelMirror`, `WatchOpenCompressors`;
`core/effects/plot/*`; tests `CurveGlideTest`, the five plot tests, `EffectCardPlotTest`, `ReductionMeterTest`.

Skills: `compose-performance` (deferred reads), `compose-animations`, `compose-focus-navigation`,
`kotlin-api-design`.

| Phase | File:line | Skill | Finding | Fix (commit) or why not |
|---|---|---|---|---|
| 4 | `effects/PlotState.kt:319-328` (`show`), with `EffectCard.kt:84`, `KnobField.kt:76-91` | `compose-animations`, spec FR-044 | **4-1, medium.** A single key or wheel step on a card's knob makes the plot glide for 300 ms. `show` snaps for the plot's own steps and while `dragging`, `holds > 0` or `cardHeld()`; `cardHeld` is the knobs' pointer-down count, which a key or a wheel notch never raises. FR-044 ends with "Single key and wheel steps follow at once"; with key repeat the curve trails the knob. NOTES.md records the rule as kept, which is true for the plot's own handles only. `EffectCardTest`'s key cases assert callbacks, not the picture | Fixed after the review, `60357f21`: `Knob.onSingleStep` is told for an arrow key or a wheel notch that moved the knob, not for a page or a return home; the card's `CardHold` keeps what that step asked for and `PlotState.show` draws exactly that change at once. Frozen-clock test first: `EffectCardPlotTest.aKnobsSingleStepIsOnThePlotAtOnceAndItsPageGlides` (the delay's Time knob by key, by wheel and by page), `KnobTest.onlyAnArrowOrANotchThatMovedTheKnobIsToldAsASingleStep` |
| 4 | `effects/EffectPlot.kt:223-232`, with `curve/CurveHandle.kt:366-370`, `PlotPointerInput.kt:57-66` | `compose-state-and-effects` | **4-2, low.** A pinch whose second finger lands on another band's node selects that band: the plot consumes the second down and starts the pinch on the selected band, but the node's `awaitFirstDown(requireUnconsumed = false)` still reports a press, and the collector selects on a press. Band A's width changes while chips and knobs switch to band B. `EqPlotTest`'s pinch puts both fingers away from the nodes | Not fixed (by reading). `PlotState.select` and `press` ignore a press while a pinch runs |
| 4 | `curve/CurveHandle.kt:137`, `:179`, `effects/EffectPlot.kt:184-185` | `compose-performance`, §C "The draw phase" | **4-3, low.** §C's "the only per-frame composition is the text of the readout a finger is changing" is not what is built: each drag step changes `effect.settings`, so `EffectPlot`'s body, the dragged `PlotHandleItem` and the whole `CurveHandle` body are composed again. The positions, the glide and the readings are still read in draw and placement only. It is a real data change, not a stray read; its cost is unmeasured | Not changed. The sentence cannot be cited as holding; the labelled round's `timeline.handleDrag` section will say whether it matters |
| 4 | `curve/CurveGlide.kt:89-98`, `effects/EffectPlot.kt:152`, `:295-304`, `curve/CurveHandle.kt:306-312`, `designsystem/Knob.kt:216`, `effects/ReductionMeter.kt:64-68` | `compose-performance` (deferred reads) | The glide's progress, a drag's position, the knob's pointer and the compressor's readings are read in `drawBehind`, `offset { }` and a `graphicsLayer` of the meter's own; the meter's words come from a 10 Hz mirror (`EffectLevelMirror.kt:86-96`). One reused `Path` per curve (`PlotCanvas.kt:14-16`, `CurvePath.kt:34`); no allocation found in a draw lambda | by construction |
| 4 | `curve/CurveGlide.kt:67-73`, `effects/PlotState.kt:324` | `compose-animations` | One `Animatable` for the glide; a new target continues from the frame on screen; reduce motion snaps; the meter and the marker keep moving under it, being readings | by construction |
| 4 | `curve/CurveHandle.kt:221-249`, `:426-448`, `effects/EffectPlot.kt:148`, `:235-237` | `compose-focus-navigation` | A handle is a focusable surface with role, description, state, range and `setProgress`; it consumes exactly its keys and declines the arrows of a direction it lacks, which the plot then ends; a handle that leaves under the finger settles once (three tests). No `requestFocus` in the slice; the four `pointerInput(Unit)` blocks read only `rememberUpdatedState` values | by construction |
| 4 | `effects/WatchOpenCompressors.kt:22-27` | `compose-state-and-effects` | Watch and unwatch are paired in one `DisposableEffect(effect.id, watch, unwatch)`; the hosts pass remembered references | by construction |

## Phase 5 — User Story 3, the master's rack (T113)

Files: `effects/` `MasterEffectsScreen`, `MasterEffectsScreenContent`, `MasterEffectsViewModel`,
`MasterEffectsUiState`, `MasterEffectsKey`, `NestedTransport`; the diffs of `navigation/*`, `mixer/*`
(`FxButton` new), `platform/WindowCapabilities`, `IosWindowCapabilities`, `AndroidWindowCapabilities`,
`MainActivity`; tests `MasterEffectsScreenTest`, `MasterEffectsViewModelTest`, `MasterStripTest`,
`ShellViewModelTest`.

Skills: `compose-state-and-effects`, `compose-component-design`, `kotlin-concurrency-and-flow`.

| Phase | File:line | Skill | Finding | Fix (commit) or why not |
|---|---|---|---|---|
| 5 | `androidApp/…/MainActivity.kt:55` | `compose-state-and-effects` | **5-1, low.** `androidWindowCapabilities.deliver(intent)` has no `savedInstanceState == null` guard, unlike line 52: an activity created by the mixer window's "FX" intent opens the master effects screen again after a restore from process death | Not changed (rare). The same guard |
| 5 | `mixer/FxButton.kt:74` | Principle IV (semantics) | **5-2, low.** The button says its name ("Master effects") and shows the count as text; that it is lit, which means an effect of the master's rack sounds, has no semantic form. `MasterStripTest.kt:139` therefore samples a pixel for it | Not changed. A `stateDescription` |
| 5 | `tracksettings/TrackSettingsScreen.kt:56`, `effects/MasterEffectsScreen.kt:44` | `kotlin-concurrency-and-flow` | **5-3, low.** With `collectLatest`, any newer message takes the place of "… removed · Undo", the overload notice included, and the notice counts as shown even when replaced a moment later | For the owner: the last message wins, or the removal's stays |
| 5 | `effects/MasterEffectsScreen.kt:30-75`, `MasterEffectsViewModel.kt`, `MasterEffectsScreenContent.kt:54-66` | `compose-state-and-effects` | The three seams: a wiring composable, the state holder, a plain content composable the tests drive. Messages are a buffered `Channel` as a flow with one collector (`RackController.kt:71`, `:85-88`); `hidden()` drains what was not shown | by construction |
| 5 | `navigation/ShellUiState.kt:17-27`, `ShellViewModel.kt:96-98` | `compose-state-and-effects` | The nested key is in the shell's single state; Back pops it once; selecting a destination clears it. `NestedTransport`'s one launch is named (`pollPosition`, `:54`) and started by `shown()`, not by construction | by construction |

## Phase 6 — User Story 4, presets, moves and the card's menu (T119)

Files: `effects/` `EffectCardMenu`, `EffectMenuState`, `RackMessage`, `ShowRackMessage`, `ScrollAtRestEffect`, and
the parts of `RackController`, `EffectRackSection` and `EffectCard` that move, remove, reset and animate.

Skills: `compose-animations`, `compose-component-design`, `compose-state-and-effects`.

| Phase | File:line | Skill | Finding | Fix (commit) or why not |
|---|---|---|---|---|
| 6 | `effects/RackController.kt:243`, `:339-343`, `ShowRackMessage.kt:17-18` | spec FR-012 | **6-1, medium.** The removal message's Undo is `session.undo()`: the latest step, not the removal. Remove an effect, turn any knob while the snackbar stands, tap Undo: the knob's turn is undone and the effect stays removed. `RackControllerTest` covers the immediate case only | Fixed after the review, `ebba8ff9`, both ways: `SessionState.historyStep` counts the history's steps; the message's `passed` returns when the count moves (an edit, an undo or a redo from any screen), the snackbar takes the message down then (`showOffer`, on the two screens and on the Timeline for a removal forwarded from the inline row), and its action does nothing once the count has moved. `RackControllerTest` (three cases), `ProjectSessionTest`, both screens' tests, `ShowTimelineMessageTest` |
| 6 | `effects/RackController.kt:313-319` | `kotlin-concurrency-and-flow` | **6-2, low.** `closeStepRun` closes the session's edit group 500 ms after a key or wheel step if this rack holds nothing; it does not know of gestures outside the rack. A step on a knob followed within 500 ms by a drag of the pan slider, a fader or the master volume ends that drag's group in the middle: two undo steps | Not changed. Cancel `stepRun` from the session's other coalescing edits, or close only if the last edit is still the rack's |
| 6 | `effects/RackController.kt:272-277` | spec FR-014 | **6-3, low.** A run of key or wheel steps is one undo step per effect, not per control: Up on Drive, Tab, Up on Tone within 500 ms is one step. FR-014 says "on one control"; `onAdjust` carries no control | For the owner |
| 6 | `effects/EffectRackSection.kt:88`, `:189-192`, `:244-247`, `:305-306` | `compose-performance` (deferred reads, step 3), `compose-state-and-effects` | **6-4, low.** `picked` and `moved` are remembered one-element `BooleanArray`s passed as parameters and written in a composable body (`:190`), in an effect (`:247`) and in a layout (`:306`), and `RackCards` sets a `MutableTransitionState`'s target in its body (`:192`). Not snapshot state, so nothing is invalidated and a discarded composition leaves the latch set. Idempotent today; no failing path found | Not changed. Fragile rather than wrong; an effect or the unused `EffectUi.reveal` token would carry the same |
| 6 | `effects/ScrollAtRestEffect.kt:24-27` | `compose-state-and-effects`, FR-007 | **6-5, low.** The offset is told 150 ms after the last movement and nothing is told when the effect is cancelled: scroll, then Back within 150 ms, and the rack opens again at the earlier place | Not changed. Tell the current offset on cancellation |
| 6 | `effects/EffectRackSection.kt:263`, `EffectCard.kt:121` | `compose-animations` | Card enter, exit and body through `AnimatedVisibility`; moves through `animateBounds` inside a `LookaheadScope`, keyed by effect id; reduce motion at once | by construction |

## Phase 7 — User Story 5, the doors, the keys, the messages and the overload notice (T127)

Files: `shortcuts/` (`EffectShortcuts`, `NestedTimeline*` new; the diffs of the catalogue, copy, dispatcher, scope,
targets), `timeline/` (`NestedScreenRequest` new; the diffs of the ViewModel, callbacks, messages, key handling),
`tracksettings/TrackSettingsKey`, `SettingsSection`, `perf/*`, `projects/EffectsLoad*`, `App.kt`, `di/*`,
`MainViewController`; tests `EffectsKeyboardTest`, `EffectsPointerTest`, `EffectsSemanticsTest`,
`EffectsLargeFontTest`, `NestedTimelineShortcutsTest`, `ShortcutCatalogueTest`.

Skills: `compose-focus-navigation`, `compose-state-and-effects`, `kotlin-control-flow`, `kotlin-api-design`.

| Phase | File:line | Skill | Finding | Fix (commit) or why not |
|---|---|---|---|---|
| 7 | `tracksettings/TrackSettingsScreen.kt:39-43`, `TrackSettingsScreenContent.kt:106-121` | `compose-state-and-effects` | **7-1, low.** `DisposableEffect(viewModel, trackId, section) { viewModel.open(trackId, section) }` raises a new section token each time the effect starts, while `sectionShown` is restored by `rememberSaveable`. When the Activity is created again with the ViewModel kept (a font-scale or locale change), a screen opened through "Effects" scrolls to the section's header again and loses the user's place. The inline row guards the case (`TrackSettingsInlineRow.kt:66-72`) | Not changed. The same saveable guard |
| 7 | `uiTest/…/effects/EffectsKeyboardTest.kt:272-293` | `compose-focus-navigation` | **7-2, low.** The case's comment says "Add effect" opens its list by key; no key is ever pressed on `EffectsTestTags.ADD`, a picker row, a menu entry or the delay's two chips. SC-011 is unproven for those; they are plain `clickable`s | Not changed. Add the four presses |
| 7 | `uiTest/…/effects/EffectsKeyboardTest.kt:299`, `:333`, `:427`, `:455` | `compose-ui-testing-patterns` | **7-3, low.** The knob and handle key cases, and the only proof that a handle's keys do not reach the Timeline's map, return on the Android lane through the declared lane helper (`NavigationItemFixtures.kt:58-63`). A declared choice, not a silent skip; knobs and handles take focus without keyboard mode, as the plot tests show, so the coverage is given up without need | Not changed |
| 7 | `uiTest/…/effects/EffectsPointerTest.kt:95-168` | `compose-ui-testing-patterns` (interaction state) | **7-4, low.** Two cases reach hover with `performMouseInput { moveTo(center) }` over sixteen controls and compare captures, against "never by simulating pointer input". The class comment says why: a card's controls own their sources, and each control's states are proven through injected sources in its own test. Drags, the wheel, a secondary click and position-dependent hover readouts need a real pointer and are fine | Not changed: a declared wiring check. Keep its tooltip half; the pixel half may flake on a device |
| 7 | `shortcuts/NestedTimelineKeyHandling.kt:26`, `timeline/TimelineViewModel.kt:140`, `:435-443`, `tracksettings/TrackSettingsViewModel.kt:101-104` | `compose-focus-navigation`, `compose-state-and-effects` | The one `requestFocus()` of the diff is inside `LaunchedEffect(root)`. The request to bring the section into view carries a token (`showSection`, `expandedSection`), never `Unit`; no effect of the diff is keyed by `Unit`. New callbacks are fields of the existing callback types with inert defaults (`TimelineCallbacks.kt:121-125`, `RackCallbacks.None`) | by construction |
| 7 | `perf/AudioHealthTicker.kt:22-38`, `session/ProjectSession.kt:549-577` | `kotlin-concurrency-and-flow` | The overload watch has no loop of its own: the ticker's `LaunchedEffect(engine, session)` is the named launch and hands each reading in on the main thread. What that read cost the main thread is 2-2 | by construction |

## Phase 8 — User Story 6, the monitored input through the rack (T132)

Files: `engine/src/transport/transport_renderer.*`, `engine/src/mixer/monitor_strip.*`, `track_strip.*`,
`master_bus.h`; tests `effects_renderer_test` (the monitor cases).

Against "The callback" of §C.

| Phase | File:line | Skill | Finding | Fix (commit) or why not |
|---|---|---|---|---|
| 8 | `engine/src/transport/transport_renderer.cpp` (`renderInput`: the branch `t < trackCount` and the loop over `other != t`) | Principle I (rule 5: each rack processed or advanced in every stretch) | **8-1, low.** While stopped with racks working on the input, if the input's track index is no longer a track (it was deleted), rack `t` is neither processed nor advanced: the loop skips it and the branch does not reach it. A change of order pending on it does not complete until the master's rack is idle, and nothing is freed meanwhile. It ends by itself | Not changed. `racks_[t].advance(frames)` in the `else` |
| 8 | `transport_renderer.cpp` (`prepareRacks`, `renderSegment`, `renderInput`, `finishBus`, `renderBlock`) | Principle I | No allocation, lock, I/O or trace in the changed paths: they use vectors sized at construction (`preFader_`, the scratches) and call the racks and the strips. `prepareRacks` runs once per render block and `endBlock` once, with no early return between them (`:452`, `:723`). The file is in the poison list (`tests/CMakeLists.txt:108`), and the poison build is green | by construction |
| 8 | `transport_renderer.cpp` (`renderInput`, `racksAtStart`) | Principle I | The racks working on the input are reset before they start and when the input leaves them; `silence()` clears every rack while no callback can run | by construction |

## Phase 9 — User Story 8, the curve gallery (T138)

Files: `devtools/` `CurveGallery`, `CurveGalleryCopy`, `CurveGalleryDefaults`, `CurveGalleryTestTags`,
`EffectShapesPanel`, `FreeCurvePanel`, `FreeCurveState`, `GalleryPanel`, `GallerySlider`, `GlidePanel`, `GlideShapes`,
the diffs of `DeveloperView` and `DeveloperViewScreen`; tests `CurveGalleryTest`, `FreeCurveStateTest`.

The three lanes of T138 and quickstart §11 by hand were not run by this review; the lanes NOTES.md records are of
2026-11-23.

| Phase | File:line | Skill | Finding | Fix (commit) or why not |
|---|---|---|---|---|
| 9 | `devtools/FreeCurveState.kt:366`, through `FreeCurvePanel.kt:79`, read at `:208` | `compose-performance` (deferred reads: a layout result written into state that composition reads) | **9-1, low, debug only.** `onSizeChanged` leads to `measure()`, which writes the snapshot state `pieceCount` that `PiecesReadout` reads in composition: one extra composition after the first layout and after a resize, and a first frame that reads "0 straight pieces" | Not changed |
| 9 | `devtools/FreeCurveState.kt:264` | arithmetic | The gallery is the one caller of `MutableCurve.mould`, finding 2-6; it restores handles that leave the unit square, which is why the NaN does not show | see 2-6 |
| 9 | `devtools/*` | `compose-component-design` | `modifier` first and on the root; the gallery composes the toolkit and the plot builders and no effect card, so it shows the toolkit apart from the feature, as the contract asks | by construction |

## Final review of the whole diff (T169)

- **The compose compiler report** is in `compose-report/` with its README. Every new composable of the feature is
  skippable but four that return a value (`rememberEffectLevelMirror`, `rememberEffectMenuState`,
  `rememberPlotStyle`, `nestedTimelineKeyHandling`); `RackUi`, `EffectUi`, `RackLayout` and `RackCallbacks` are
  stable. No unskippable composable and no unstable class among the four: nothing of the report is a finding by the
  contract's rule. One unstable parameter was churned by its caller (3-6, fixed); two are mutable latches (6-4).
- **Sweeps over the 137 changed or added `commonMain` files of `:shared:ui`.** `LaunchedEffect(Unit)` or
  `DisposableEffect(Unit)`: one, `NavigationShell.kt:26`, which this feature's diff did not touch. A launch in a
  constructor or `init`: one, `ShellViewModel.kt:77`, feature 011's and not in this diff. `GlobalScope`,
  `runBlocking`, `Thread.sleep`: none. `requestFocus()`: one, inside a keyed `LaunchedEffect`. New launch sites:
  `closeStepRun`, `pollPosition` (`NestedTransport`) and `seedEffectsLoadProject`, each named, each started by a call
  and owned by a scope its caller hands in.
- **One type per file (Principle VII).** Not walked file by file. The nested subtypes of `RackTarget`,
  `ProjectChange`, `RackMessage` and `NestedScreenRequest` are small data holders of sealed types, as `EditRejection`
  already is.
- **Not reviewed.** `:shared:data`'s codec and `ValidationFailure`, the Swift journeys and screenshot states,
  `perf-benchmarks`, the pipeline's Python, the oracle and its tool. Of the tests, `DistortionPlotTest`,
  `ReverbPlotTest`, `DelayPlotTest`, `CurveGalleryTest`, `MasterEffectsViewModelTest`, `RackViewStoreTest` and most of
  `RackControllerTest`, `TimelineViewModelTest` and `TrackSettingsViewModelTest` were swept by pattern, not read; the
  tests of `:shared:core`, `:shared:data` and `:shared:engine` were checked for existence against the contracts only.

## The findings NOTES.md already records

Not repeated above. I checked these against the code and they still hold: the health ticker runs in every build
(the cause of 2-2); a rack's switch is sent before its chain (`EffectsEngineSync.kt:98-99`, `:254-255`); a rack whose
handles another target takes is emptied first (`:268-270`; the cause of 2-1); a setter stalled across a close and a
reopen can land one stale store, which the callback clamps (`effect_rack.cpp:124-127`), still open; a set of settings
is taken whole behind the fence (`effect_params.h:63-74`); the longest common run of two orders is not ramped
(`effect_rack.cpp:90-114`); the guard catches infinities and resets the meter (`transport_renderer.cpp`, `allFinite`
and `finishBus`); an effect that holds sound hears it fade in (`effect_rack.cpp:38-48`, `:252-257`); the reverb's
fourth diffuser exists once per side (`reverb_effect.cpp:235-242`); a delay holds 4.19 MB (`delay_line.h:24-28`);
the equaliser's tinted area is closed with two `lineTo` after `writeTo` (`PlotDrawing.kt:133-136`); `onHeld` carries
no effect id; a card's header row is its first stop; a compressor switched on mid-sound starts from zero reduction
at its make-up gain (`compressor_effect.cpp:50-57`), still not fixed and still the owner's.

One row is out of date: "Plot: above about 83 % Mix … the reverb's Mix handle overlaps the Pre-delay handle … not
resolved" is answered by the later row "the marker's handle sits at the top of the plot up to 50 % Mix and at its
foot above" (commit `e555a2eb`); I did not verify the fix on a screen. The row "a single key or wheel step is shown
at once" holds for the plot's own handles and not for a card's knobs (4-1). The other rows (the oracle, the
effects' sound, the anchors' count, the look at the largest font, what screen readers say) were not checked again.

## Summary by phase

| Phase | Review task | High | Medium | Low | Fixed here | Left for the integrator or the owner |
|---|---|---|---|---|---|---|
| 2 Foundational | T073 | 2 (2-1, 2-2) | 0 | 7 (2-3 to 2-9) | 2-1 `423c9509`, 2-2 `e42590fb`, 2-3's comment `a2a5e59f` | 2-3's choice, 2-4 to 2-9 |
| 3 US1 the rack in the track settings | T093 | 0 | 3 (3-1, 3-2, 3-7) | 6 (3-3 to 3-6, 3-8, 3-9) | 3-6 `a2a5e59f`; after the review 3-1 `60357f21`, 3-2 `94e8c36e`, 3-7 `3749d421` | 3-3 to 3-5, 3-8, 3-9 |
| 4 US2 the plots | T105 | 0 | 1 (4-1) | 2 (4-2, 4-3) | after the review 4-1 `60357f21` | 4-2, 4-3 |
| 5 US3 the master's rack | T113 | 0 | 0 | 3 (5-1 to 5-3) | | all three |
| 6 US4 presets, moves, the menu | T119 | 0 | 1 (6-1) | 4 (6-2 to 6-5) | after the review 6-1 `ebba8ff9` | 6-2 to 6-5 |
| 7 US5 doors, keys, messages, overload | T127 | 0 | 0 | 4 (7-1 to 7-4) | | all four |
| 8 US6 the monitored input | T132 | 0 | 0 | 1 (8-1) | | 8-1 |
| 9 US8 the gallery | T138 | 0 | 0 | 1 (9-1) | | 9-1 |
| Final, the whole diff | T169 | 0 | 0 | 0 | | the compose report: nothing unskippable or unstable |
| **Total** | | **2** | **5** | **28** | **4**, and 5 after the review | **26** |

The three to act on first, after the two that are fixed: 3-1 and 4-1, which are the two halves of one missing wire
between a card's knobs and its plot (FR-043 and FR-044), and 3-2. Each needs a frozen-clock uiTest on the simulator
before its change, which this review did not run.

**After the review (2026-11-23 and 24).** The five medium findings are closed, each with its test written and seen
to fail on the iPhone 18 Pro simulator first: 3-1 and 4-1 by one wire (`60357f21`), 3-7 by the missing tests
(`3749d421`), 6-1 (`ebba8ff9`) and 3-2 (`94e8c36e`). Two things came out of that work that the review had not
named: 3-2's stale frame also carried `closed`, so a row opened after a track had been deleted from its inline row
collapsed at once (fixed with 3-2); and a removal forwarded from the inline row to the Timeline's snackbar had
6-1's defect too (fixed with 6-1). One part of 3-1 is left: the mixer's `PanKnob` does not yet use the knob's new
`followsAtOnce`.
