# Tembra Audio Constitution

Tembra Audio is a free, open-source mobile digital audio workstation for Android and iOS,
built as a Kotlin Multiplatform control plane and Compose Multiplatform UI on top of one shared
C++ real-time audio engine. This constitution states the rules every specification, plan, task
and pull request MUST satisfy. The research behind each rule lives in `docs/research/`; when a
rule and a research brief disagree, this document wins until it is amended.

## Core Principles

### I. Real-Time Engine Isolation (NON-NEGOTIABLE)

- Nothing Kotlin (JVM or Native) MUST ever execute on the audio callback thread. The C++ engine
  owns that thread; Kotlin only produces commands and reads telemetry.
- The two sides MUST communicate exclusively through lock-free single-producer/single-consumer
  FIFOs and atomics exposed by a plain C ABI. No callbacks from C++ into Kotlin.
- Inside the audio callback there MUST be no allocation, locks, blocking I/O, logging or
  unbounded work. The engine MUST accept a variable frame count per callback at 48 kHz.
- There is exactly one engine, shared by both platforms (Oboe on Android, AVAudioEngine or
  RemoteIO on iOS). Per-platform DSP is forbidden.

Rationale: Kotlin is garbage collected; a single GC pause on the render thread is an audible
dropout. This rule is the reason the engine is C++ at all.

### II. Shared Kotlin Control Plane, Compose Multiplatform UI

- The app MUST be built with Kotlin Multiplatform for Android and iOS, and every screen MUST be
  implemented once in Compose Multiplatform in `commonMain`. Platform code is limited to a thin
  I/O shell, the engine bridge actuals and OS entry points.
- The module graph is fixed as `:shared:core` (pure domain, no Compose, no platform APIs),
  `:shared:engine` (the `expect class AudioEngine` facade and its JNI / cinterop actuals),
  `:shared:data` (persistence), `:shared:ui` (Compose, ViewModels, navigation, DI graph), plus
  thin `:androidApp` and `iosApp`. Dependencies MUST point inward toward `:shared:core`; the
  domain module MUST never depend on engine, data or UI.
- Native build-helper modules (for example a `com.android.library` module that compiles the C++
  engine) MAY sit below `:shared:engine`; they contain no Kotlin business logic and nothing
  depends on them except `:shared:engine`.
- Presentation MUST follow MVVM with unidirectional data flow: one `ViewModel` per destination
  that holds state, exposing a single immutable `UiState` via `StateFlow`; a destination whose
  content is static (a placeholder) has none. Intents are plain functions. Screens MUST NOT
  talk to the engine directly.
- High-frequency telemetry (playhead, meters, at 60–120 Hz) MUST be read inside Compose draw or
  layout lambdas and MUST NOT flow through `StateFlow`, `mutableStateOf` at screen level, or any
  reducer.
- `expect`/`actual` is reserved for platform SDK access (`AudioEngine`, file paths). Business
  logic MUST use interfaces and dependency injection.

Rationale: one UI and one domain keep the two platforms identical and testable; the telemetry
rule prevents recomposition storms that would defeat the engine's low latency.

### III. Test-First (NON-NEGOTIABLE)

- Every change MUST follow red-green-refactor: write the failing test, make it pass, then
  refactor. Production code without a preceding failing test MUST NOT be merged.
- Every functionality MUST be covered by an automated test at the level where it can fail: pure
  logic by unit tests in `commonTest` run on the JVM and on the iOS simulator; engine DSP and
  FIFOs by C++ unit and offline-render tests; screens by Compose UI tests; behaviour that depends
  on real audio hardware, window resizing or pointer input by a test on a real device or
  emulator.
- Kotlin tests MUST NOT link the real engine; they use the fake `AudioEngine`. The engine has its
  own test target that runs without an audio device. The one exception is `:shared:engine`'s
  device and simulator tests (the `androidDeviceTest` and `iosTest` source sets), whose subject
  the fake cannot stand in for: the bridge's own tests (the `NativeAudioEngine…Test` classes),
  which show that a call, its arguments, its error codes and its records cross JNI and cinterop
  intact and that a call which must not block its caller does not, and the end-to-end tests of
  behaviour that depends on real audio hardware, which the rule above sends to a device or
  emulator. Neither kind replaces the engine's own tests: DSP, scheduling and timing arithmetic
  MUST be proven there first.
- A pull request that lowers coverage of a touched module, or adds a public function with no
  test exercising it, MUST NOT be merged.

Rationale: a DAW has no tolerance for regressions in timing, mixing or state; tests written
first are the only proof that a behaviour was specified before it was coded.

### IV. Adaptive, Input-Agnostic UI

- Every screen MUST adapt to window size classes, not device types: compact width uses the
  bottom navigation bar, expanded width uses the left rail and may show two panes. Layouts
  MUST be driven by the available window, so the same build works on phones, tablets,
  foldables and Android desktop mode (free-form resizable windows, external displays).
- Pointer and keyboard input MUST be first-class: every interactive control MUST show a hover
  state, every icon-only control MUST show a tooltip on hover, scroll wheel and trackpad
  gestures MUST scroll and zoom the timeline, and focus MUST be visible and traversable with a
  keyboard. Touch targets MUST be at least 44 dp.
- Nothing MUST overlap or misalign at any supported width: no clipped text, no controls hidden
  behind the transport bar, no content under system bars. Spacing, radii, typography and colour
  MUST come from the design tokens in `design/stitch/DESIGN.md` and `theme.json`; hard-coded
  values are defects.
- Layout correctness MUST be verified visually, not assumed: rendered screenshots of the
  composables at compact and expanded widths, captured on an emulator or device with the
  `android` CLI (`android screen`, `android layout`) or by host-side screenshot tests, MUST be
  compared against the design reference before a UI change is accepted.
- Every custom control MUST expose semantics (`contentDescription`, `stateDescription`,
  `testTag`) so screen readers and UI tests can reach it on both platforms.

Rationale: users run the same app on a phone in one hand and on a desk with a mouse; a DAW that
only works with fingers on a 6-inch screen is half a product.

### V. Document Model in Beats

- The Kotlin project document is the single source of truth. The engine holds a derived
  real-time view and MUST never be the authority for what the project contains.
- Everything musical MUST be stored in beats (clip starts, lengths, automation points, loop
  positions, markers) and converted to samples through the tempo map at render time.
- One kind of position is stored as a count of a fixed note value in place of beats (amended
  2026-12-08, feature 014): a place inside a drum pattern is a pair of whole numbers, the bar
  within the pattern and the step within that bar, a step being one sixteenth note, and a
  pattern clip's offset into its pattern is a whole number of bars. These counts are musical
  time. They MUST be converted to beats through the time signature, and from beats to samples
  through the tempo map, at render time, and they MUST NOT be stored in samples or seconds. A
  pattern clip's start and length are stored in beats like every clip's. No other position
  may be stored as such a count without an amendment.
- Document edits MUST be pure functions from state to state; undo/redo MUST be a history of
  immutable snapshots. The project file format MUST be versioned and forward-compatible
  (unknown keys ignored, explicit migrations).

Rationale: tempo changes, time-stretch and collaboration all break if positions are stored in
samples; a pure editor makes undo, autosave and sync mechanical. A drum pattern's steps are
counted because the beat follows the time signature's lower figure (a sixteenth note is a
quarter of a beat in x/4 and half a beat in x/8) and a hit stays on the same step of its bar
when the signature changes: a stored beat value could keep that only by rewriting every
pattern at each change of signature.

### VI. Simplicity

- Build only what the current specification requires. Speculative abstractions, unused
  parameters, feature flags without a consumer, and "future-proofing" layers MUST NOT be added.
- A new third-party dependency MUST be justified in the plan against the decided stack in
  `docs/research/kmp-code-architecture.md` and MUST carry a permissive licence (MIT, Apache-2.0,
  BSD, ISC, Zlib, public domain). GPL, AGPL and commercial libraries MUST NOT be linked into the
  shipped binary; LGPL only if unavoidable and dynamically linked.
- One exception to the licence rule (amended 2026-12-07, crash reporting): the Android app MAY
  ship the closed-source Google client libraries that Firebase Crashlytics (Apache-2.0) requires
  and that Google distributes under the Android Software Development Kit License, which are the
  `com.google.android.gms:play-services-*` libraries and
  `com.google.firebase:firebase-measurement-connector`. They MUST reach the app only as
  transitive dependencies of Crashlytics, the Firebase dependencies MUST be declared in
  `:androidApp` alone (never in the C++ engine or a `:shared:*` module), and each of them MUST
  be listed with its licence in `THIRD_PARTY_LICENSES.md`. Any other closed-source library, and
  any other SDK that brings one in, needs its own amendment. The iOS Firebase SDK is open source
  and needs no exception.
- Prefer the platform and the decided libraries over custom implementations; prefer deleting
  code over adding configuration.

Rationale: an open-source project with a small team survives on a small surface area and clean
licensing. Crash reports from users' devices are worth one fenced closed-source dependency; the
fence keeps the engine and the shared code free of it.

### VII. Code Organisation

- Every class, interface, object and enum MUST live in its own file named after it. Nested or
  inner classes are permitted only for private implementation details of the enclosing type
  (for example a private `State` holder); public or internal types MUST NOT be nested.
- Sealed hierarchies MAY keep their subtypes in one file only when each subtype is a small data
  holder with no behaviour; otherwise each subtype gets its own file.
- Files are grouped by feature package (`timeline`, `tuner`, `effects`, `pads`, `projects`,
  `transport`) inside the owning module, with `internal` visibility by default.
- No commented-out code, no TODO without an issue reference, no wildcard imports.

Rationale: one type per file keeps diffs reviewable, tests discoverable and navigation
predictable for humans and agents.

### VIII. Skill-Guided Kotlin and Compose Implementation

- Kotlin and Compose code MUST follow the Chris Banes skills installed under `.claude/skills/`
  (`chrisbanes/skills`, installed 2026-09-27; refreshed with `npx skills update`). The rule
  binds every phase that touches the codebase: a plan's technology choices, task preparation,
  implementation and review. Specifications and clarifications MUST NOT mention the skills or
  use their vocabulary; they stay technology-free (Development Workflow).
- Before writing or reviewing Kotlin or Compose code, the agent MUST route the concern through
  `using-chrisbanes-skills` and load the skill that owns it: one cluster per concern, a second
  only when it owns an independent decision in the same change.
- Reusable composables MUST follow `compose-component-design`: `modifier` is the first optional
  parameter and is applied to the root layout; caller-controlled content arrives through slots,
  never through Boolean shape flags; semantic and design-system constraints stay primitive
  parameters.
- Screens MUST follow the three seams of `compose-state-and-effects`: a small wiring composable
  that owns the state holder and the lifecycle effects; a plain content composable that takes
  immutable state and callbacks and is what tests and previews drive; effects keyed by the
  semantic input that restarts or disposes them, never `Unit` to hide a changing identity.
- Coroutine and Flow code MUST follow `kotlin-concurrency-and-flow`: every launch has a named
  site and a visible owner; constructors and `init` blocks MUST NOT launch; state and event
  primitives are chosen from their replay, fan-out and `.value` contract, and that contract is
  written in the API's documentation.
- Branching and API shape MUST follow `kotlin-control-flow` and `kotlin-api-design`: a subject
  `when` with guards over closed types and no `else` that hides a case; parsing owned by the
  target type; platform detail behind a common interface with a platform binding.
- Compose UI tests MUST follow `compose-ui-testing-patterns`: drive the plain content composable
  with controlled state; reach hover, press and focus through an injected
  `MutableInteractionSource`, never by simulating pointer input; freeze the clock before any
  visual assertion; assert semantics before pixels; declare per test lane whether keyboard-driven
  tests can run, never skip them with a silent return.
- Every agent-initiated Gradle command MUST run through the `gradle-run` wrapper.

Rationale: the skills encode the contracts that keep composables caller-placeable, state
ownership visible and coroutine lifetimes explicit, and they give a reviewer one named contract
per component instead of taste. Binding them only to the phases that touch code keeps
specifications technology-free and the test-first loop of Principle III intact.

## Technology & Architecture Constraints

- Targets: Android (phones, tablets, desktop mode) and iOS (iPhone, iPad). Desktop and web are
  out of scope.
- Stack (decided 2026-09-17, details and versions in `docs/research/kmp-code-architecture.md`):
  Kotlin Multiplatform, Compose Multiplatform, multiplatform `androidx.lifecycle.ViewModel`,
  Jetpack Navigation 3 multiplatform with Material 3 adaptive, Metro for dependency injection,
  Room KMP for the library index, DataStore for preferences, `kotlinx.serialization` JSON
  project files, Okio for file I/O, `kotlinx.collections.immutable` for the document model.
- Engine stack (details in `docs/research/kmp-architecture-tools.md`): C++ with a C ABI, Oboe
  (Android), AVAudioEngine / RemoteIO (iOS), miniaudio and dr_libs for files, Signalsmith
  Stretch for time-stretch, KissFFT or pffft for spectral work, hand-written DSP with STK and
  Maximilian as references. JUCE, Tracktion, Rubber Band, KFR, Superpowered and élastique are
  forbidden.
- Crash reporting (amended 2026-12-07): Firebase Crashlytics, set up in the two app shells
  (`:androidApp` and the Xcode app `iosApp`) only. No `:shared:*` module and no engine code
  depends on Firebase.
- Design source of truth: `design/stitch/DESIGN.md` and `theme.json`. Primary DAW destinations are
  Timeline, Tuner, Pads and Projects; the navigation also carries Metronome and Profile. Pads
  joins the navigation with feature 014 as the fourth of six items: Timeline, Tuner, Metronome,
  Pads, Projects, Profile (amended 2026-12-07; the Pads paragraph below states what it is). Effects
  is not a destination (amended 2026-11-11, feature 013, by the owner's decision in that feature's
  clarification session): a track's effects are part of that track's settings, and the master's
  effects open on a screen reached from the mixer's master strip. Until then Effects was listed
  among the primary destinations and was never built as one. The amendment invalidates no spec or
  plan: `specs/013-track-effects/spec.md` is written to it, the requirements of
  `specs/002-adaptive-navigation-shell/spec.md` already list the navigation without Effects, and
  that spec's assumption that Effects would join the navigation with its feature, like the
  `Effects` and `EffectDetail` navigation keys of `docs/research/kmp-code-architecture.md`, is
  superseded. Timeline, the first destination, is the start destination. The navigation items show
  icons only: each item's name is its accessible name and its hover tooltip, and the bar and the
  rail are the platform design system's standard components, sized by it (amended 2026-10-17:
  Home, the earlier start destination, is removed and the items lost their visible labels; specs
  002, 003, 004, 007 and 008 were amended the same day). The transport bar is present on every DAW
  screen: the Timeline and Pads destinations and the screens opened from them (such as a track's
  settings and the master's effects); Tuner, Metronome, Projects and Profile carry none (clarified
  2026-10-13, feature 009: Tuner and Metronome own their audio, and Projects opens a project into
  Timeline rather than playing it in place). Fonts are Space Grotesk and Inter, bundled; live
  numbers use tabular figures.
- The Metronome destination is a global, standalone metronome for playing along (amended
  2026-09-29). It runs on its own tempo and settings, kept in the app's preferences, and is not
  part of any recording session, project or timeline session: a project's tempo map never drives
  it and it never drives a project. Its parts MUST be built for reuse by the transport and
  timeline feature: the click sound set and its configuration (the built-in sounds, the custom
  sound import and preparation, the Accent, Click and Sub levels), the tempo and tempo-name
  model, the time signature, subdivision and accent-pattern model, and the engine's
  sample-accurate click scheduler. When the transport and timeline feature lands, its transport
  bar metronome toggle MUST drive that same click from the project tempo map, it takes over the
  tempo and time signature from the project, and it MUST NOT duplicate the sound set, the models
  or the scheduler.
- The Pads destination is the drum sequencer of the open project (amended 2026-12-07, feature
  014, by the owner's decisions in that feature's clarification session). It has no tempo, time
  signature or content of its own: a project gains drum tracks, whose pattern clips lie on the
  timeline beside the audio clips, and Pads edits those patterns; no beat is kept outside a
  project. It takes the tempo, the time signature, the transport and the click from the project
  and MUST NOT duplicate their models. It carries Timeline's transport bar, as this constitution
  requires of every DAW screen, driving the same transport, without Record: recording and arming
  belong to Timeline. Moving between Timeline and Pads MUST NOT stop playback. Drum sounds are
  scheduled by the engine under Principle I. A pattern's hits are stored as bar and step counts,
  and the pattern clips that hold them in beats, under Principle V (amended 2026-12-08: until
  then this paragraph said the hits themselves were stored in beats, which the principle now
  states otherwise). Until the amendment of 2026-12-07 Pads was named among the primary
  destinations and described nowhere. The concept screens' "Record to Timeline", a beat made
  apart from the project and then recorded into it, is not followed.
- Product name is "Tembra Audio".

## Development Workflow & Quality Gates

- All feature work flows through spec-kit: `/speckit-specify` (what, user-facing),
  `/speckit-plan` (how, technology), `/speckit-tasks`, `/speckit-implement`. Specifications
  MUST NOT contain technology choices; plans MUST cite this constitution's principles in their
  Constitution Check and justify any deviation.
- Build order is fixed: project scaffold, navigation shell, tuner, metronome, audio spine with
  transport and timeline (one feature), recording, mixer, effects, drum sequencer, automation,
  loops and speed,
  collaboration. A plan MUST NOT pull later work forward without amending this order here. The
  tuner precedes the audio spine (amended 2026-09-26): it is the first feature to capture audio
  and produce sound, and its input and output paths MUST obey Principle I so the audio spine can
  grow from them. The metronome follows the tuner (amended 2026-09-29): it is the second feature
  to produce sound and the first to schedule it sample-accurately, and its click path MUST obey
  Principle I so the audio spine and the transport can grow from it. The audio spine and the
  transport and timeline are one feature, and recording precedes effects (amended 2026-10-13,
  feature 009): the spine's only user-facing proof is a project that plays, so the engine's first
  multi-clip playback, the transport bar and the timeline ship together; recording moves ahead of
  effects and automation because the owner wants the microphone as a track source before effects;
  loops and speed stay after effects. Recording precedes the mixer (amended 2026-10-27, feature
  010): the owner chose recording as the feature after the timeline, with the input level meter on
  the armed track's header, so recording no longer waits for the mixer's meters and the mixer
  reuses that meter; recording is feature 010. The amendment of 2026-10-13 had been lost from this
  file when `main` was merged into the 009 branch on 2026-10-17 (merge 18460a5) and is restored
  here. Large screens and desktop sit between recording and the mixer (amended 2026-11-03, feature
  011): while recording awaited its merge the owner started feature 011, Large Screens and
  Desktop, which carries Principle IV's existing promise (windows of any size, pointer and
  keyboard as first-class input) to real Chromebooks, Googlebooks and Android desktop windowing,
  to devices without a touchscreen or a microphone, to iPad windows with a keyboard and a
  trackpad, to drag and drop of audio files and to the app's Google Play presence on those
  devices. It adds no musical capability, so it is not later work in the sense of this order and
  pulls nothing forward; the order stands and only the numbering moves: recording is feature 010,
  large screens and desktop feature 011, the mixer feature 012, and effects and automation, loops
  and speed and collaboration follow the mixer in that order. Effects and automation are two
  features (amended 2026-11-11, feature 013): the owner specified effects alone (the effect racks
  of the tracks and of the master, the first five effects and the curve toolkit that draws them)
  and confirmed in that feature's clarification session that automation follows as its own
  feature, which records and plays changes of the settings the effects introduce and draws its
  lanes with the same curve toolkit. The step this order called "effects and automation" is
  therefore two consecutive steps, effects (feature 013) and automation (feature 014, and
  feature 015 since 2026-12-07); nothing is pulled forward, and loops and speed and
  collaboration follow automation in that order. Clips
  follow the project tempo (amended 2026-12-04, feature 009): the owner found the demo project's
  clips overlapping and out of time after a tempo change and pulled one part of loops and speed
  forward into the timeline, the time-stretch that keeps a clip on its bars at its own pitch, with
  a switch per clip; `specs/009-timeline-arranger` is amended in place. The rest of loops and speed
  (the loop library, loop regions, playback speed) keeps its place and automation stays the next
  feature. The drum sequencer follows effects (amended 2026-12-07, feature 014): the owner asked
  for a drum sequencer that opens in the app and is a track of the timeline, a step this order
  did not name although Pads has been a primary destination from the first version. It is a new
  step between effects and automation: the drum sequencer is feature 014 and automation becomes
  feature 015, so automation is no longer the next feature; loops and speed and collaboration
  follow automation as before. One narrow part of loops and speed is pulled forward with it, by
  the owner's decision in that feature's clarification session: playback that repeats the bars
  of the pattern on show, on the Pads destination only, behind a "Loop" switch there, so that a
  beat is built against the recording. Timeline gains no loop region and no loop control, and
  the rest of loops and speed (the loop library, loop regions, playback speed) keeps its place.
  These
  amendments invalidate no spec or plan: `specs/011-large-screens-desktop/spec.md` is written to
  this order; `specs/010-timeline-recording/spec.md` is written to this order but names the mixer
  "feature 011" and is read as "feature 012"; `specs/009-timeline-arranger/spec.md` names the
  mixer "feature 010" and recording "feature 011" and is read with the two swapped;
  `specs/013-track-effects/spec.md` is written to this order, and where specs 009, 010 and 012
  name "effects and automation" as one feature they are read as features 013 and 015 (014 until
  2026-12-07); `specs/013-track-effects/spec.md` and its plan name automation "feature 014" and
  "the next feature" and are read as feature 015, after the drum sequencer;
  `specs/014-drum-sequencer/spec.md` is written to this order and names the requirements of
  specs 002, 009, 010 and 011 that it amends, among them the navigation's five destinations
  (002 FR-002) and their five shortcut numbers (011 FR-017), which become six; the order
  quoted in earlier specs is historical.
- Every feature instruments itself (amended 2026-10-08): every feature after the performance
  pipeline (feature 007) that adds a user-facing interaction or an engine path MUST add, in the
  same feature, its performance instrumentation: catalogue sections for its main interactions,
  journey anchors, a benchmark journey (new or an extension of an existing one) on both
  platforms, and any audio-thread health counters it needs. Its specification MUST declare which
  journeys and sections it adds; its plan and tasks MUST include them; after it merges it MUST
  be measured with a labelled performance session on each available device, and the session's
  report is part of the pull request evidence. A feature that changes only documentation,
  tooling or tests is exempt.
- Definition of done for any task: failing test written first; tests green on the JVM and, for
  shared code, on the iOS simulator; engine changes green in the C++ test target; UI changes
  screenshot-verified at compact and expanded widths on Android and on the iOS simulator; no
  new lint or compiler warnings; one type per file; no forbidden dependency; for a feature that
  adds an interaction or an engine path, its performance instrumentation is present and a
  labelled session has been run.
- Pull requests MUST state which principle each non-obvious decision serves and MUST include
  the screenshots used for UI verification.
- A plan or pull request that adds a public composable or a class that owns a coroutine MUST
  name the skill contract it follows (Principle VIII). A UI feature MUST include the compose
  compiler report produced with `-PcomposeReports=true` and MUST explain any new composable that
  is not skippable, or whose value parameters are unstable when an immutable type was available.
- Continuous integration MUST run: JVM unit tests and Compose UI tests on every push; iOS
  simulator tests and C++ tests on every pull request; a device smoke test (launch, open the
  demo project, press play, playhead moves) on release branches.

## Governance

- This constitution supersedes CLAUDE.md, research briefs and any other practice document. When
  they conflict, this file wins and the other document is corrected.
- Amendments are made with `/speckit-constitution`, recorded in the Sync Impact Report, and
  versioned semantically: MAJOR for removing or redefining a principle, MINOR for adding a
  principle or materially expanding guidance, PATCH for clarifications. An amendment that
  changes an existing rule MUST name the specs and plans it invalidates.
- Every plan's Constitution Check and every pull request review MUST verify compliance with
  Principles I–VIII. Violations are blocking, not advisory; complexity MUST be justified in the
  plan's Complexity Tracking table or removed.
- `CLAUDE.md` is the runtime guidance file for agents working in this repository; it MUST point
  at this constitution and MUST NOT restate rules in a way that drifts from it.

**Version**: 1.6.1 | **Ratified**: 2026-09-19 | **Last Amended**: 2026-12-08
