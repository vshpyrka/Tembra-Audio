# Contract: the Chris Banes skill contracts, the review, and what runs on which thread

Constitution Principles I, II and VIII. The plan's choices were routed through
`using-chrisbanes-skills` on 2026-11-11; `compose-animations`, `compose-performance` (with its
deferred-reads reference), `compose-component-design`, `compose-state-and-effects`,
`compose-focus-navigation` and `kotlin-api-design` were read for it. Research R26.

## A. Skill contracts by package

| Package / files | Owning skill | Rules the implementation is held to |
|---|---|---|
| `core.curve`: `Curve`, `MutableCurve`, `CurveMorph`, `ThroughPoints`, `HandleLimit` | `kotlin-api-design` | each ability is a member of the type it concerns; one immutable value type and one scratch type, no helper objects for what a type can do itself; plain `Float` pairs in hot paths (a point type would allocate per call), a data class only where a caller reads a result |
| `core.effects`: the settings classes, `EffectRack`, `Effect`, `EffectPresets`, `NoteValue`, the plot builders | `kotlin-api-design`, `kotlin-control-flow` | closed types own their ranges, defaults and formatting; a sealed `EffectSettings` with an explicit `UnknownEffectSettings` and exhaustive `when`s without `else`; no `require` on a value read from a document |
| `core.project`: the seven edits, `ProjectEditor`, `ProjectChange`, `ProjectValidator` | `kotlin-control-flow` | every edit handled in the three exhaustive `when`s; every rejection a named case |
| `engine`: `EffectsAudio`, `EffectLevels`, both actuals, `FakeAudioEngine` | `kotlin-api-design`, `kotlin-concurrency-and-flow` | member functions on the seam; none suspends because each is bounded (ABI contract); `EffectLevels` a mutable scratch owned by one reader; the actuals allocate nothing per call |
| `ui.session`: `EffectsEngineSync`, `EffectTelemetry`, `ProjectSession` | `kotlin-concurrency-and-flow`, `kotlin-control-flow` | no new launch site in the session; the bind's creates run inside the existing blocking bind; a setting is a synchronous store; the health watcher uses the ticker that exists |
| `ui.effects`: `RackController`, `RackViewStore`, the two ViewModels, `RackUi`, `EffectUi`, `RackCallbacks` | `compose-state-and-effects`, `kotlin-concurrency-and-flow` | durable state and intents in the ViewModel's single `UiState`; immutable UI types; callbacks built once; the one launch (`stepSettled`'s 500 ms close) named and owned by the ViewModel's scope; no launch in a constructor or `init` |
| `ui.effects`: `EffectRackSection`, `EffectCard`, `EffectPlot`, `EffectKnobs`, `KnobField`, `EqBandRows`, `ReductionMeter`, the master's screen | `compose-component-design`, `compose-performance`, `compose-animations`, `compose-focus-navigation` | `modifier` first and on the root; primitives and callbacks, no Boolean shape flags (the plot's per-type drawing is chosen by the settings' type); the wiring, state-holder and plain-content seams for the master's screen; frame-rate state read in `drawBehind`, `drawWithContent` and `offset { }` only; `AnimatedVisibility` for a card's body (it must leave composition), `Animatable` for the glide and the knob's return (interruption), nothing custom where a target-state API fits; a `focusGroup` per card |
| `ui.curve`: `CurvePath`, `CurveGlide`, `CurveHandle`, `PlotTransform` | `compose-performance`, `compose-animations`, `compose-focus-navigation` | one reused `Path` per curve; the glide's progress and a drag's position never read in a composable body; a new target continues from the frame on screen; a handle is a focusable surface with role, semantics and its own keys, consuming exactly what it handles |
| `ui.designsystem`: `Knob`, `PanKnob` | `compose-component-design`, `compose-animations` | one rotary control with semantic primitives; `PanKnob` a caller, its public contract unchanged |
| `ui.navigation`, `ui.timeline`, `ui.mixer`, `ui.tracksettings` (the changed files) | `compose-state-and-effects`, `compose-component-design` | the nested key in the shell's single state; new callbacks as fields of the existing callback types with inert defaults; effects keyed by the input that restarts them (the request to bring the section into view carries a token, never `Unit`) |
| `uiTest`, `commonTest` | `compose-ui-testing-patterns` | the plain content composables driven with controlled state; scripted readings; injected interaction sources; a frozen clock before every visual assertion; semantics before pixels; keyboard tests declared per lane |
| every Gradle invocation | `gradle-run` | the wrapper, `--warning-mode all`, the ledger |

## B. The review procedure (one task per implementation phase)

As feature 012's: list the phase's files, route them through `using-chrisbanes-skills`, read
the owning skill's procedure and the focused reference for the observed signal, walk the
files, and record every finding in `evidence/skill-review.md` as `| phase | file:line | skill
| finding | fix (commit) or why not |`. Findings are fixed test-first in the same phase unless
they are a spec-level choice, which is recorded for the owner. The last review covers the
whole diff against `main` and the compose compiler report (every new composable skippable;
`RackUi`, `EffectUi`, `RackLayout`, `RackCallbacks` stable).

## C. Threads (the audit feature 012 began, continued)

| Part | Deliverable | Pass condition |
|---|---|---|
| 1. Construction | `evidence/main-thread-audit.md`: every engine call this feature makes, its thread and its bound | settings, switches, watch and read: atomic stores or an 80-byte seqlock copy on the main thread; create, destroy and rack: under a millisecond on the main thread for one edit, except the create of a delay, which pays the kernel for 2.4 MB of pages: about 1 ms on current phones (bounded at 3 ms) and 2 to 4 ms on a kernel before Linux 5.14 (bounded at 6 ms), amended 2026-11-25 from the devices' lanes; on the blocking dispatcher for the bind; none takes `commands_` |
| 2. Engine tests | `effects_abi_test` (setters within 1 ms while `commands_` is held), `effect_params_test`, the poison build with the new real-time files | green in `engineHostTest` |
| 3. Facade tests | `NativeAudioEngineEffectsCostTest` on every Android target and simulator; `NativeAudioEngineBlockingDispatchTest` extended | the medians of the session contract |
| 4. Debug guard | the `StrictMode` log of 012 read during the device lane and a five-minute effects session on the Pixel 6 Pro | no line caused by this feature |
| 5. Traces | the query of the perf contract on the labelled round | no main-thread slice over 8 ms from this feature's sections |

**The callback** (Principle I): every file under `engine/src/effects` except `effects_abi.cpp`
and `effect_pool.cpp` is real-time code: no allocation, no lock, no I/O, no trace, any frame
count from 1 to 4096. `prepare()` and `reset()` are the only places memory is touched for the
first time, and `prepare()` runs on a host thread. The poison build proves the trace rule; the
allocation rule is proven by `effect_rack_test` running every effect under a counting
allocator hook that fails the test on any allocation inside `process()`.

**The draw phase** (Principle II): the compressor's readings, the glide's progress and every
drag position are read in draw or layout lambdas; the only per-frame composition is the text
of the readout a finger is changing, which is one `Text` per held control.
