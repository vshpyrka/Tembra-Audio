# Skill review: feature 014, drum sequencer

The review at the end of each phase by `contracts/skills-and-audit.md` §B: the files the phase
added or changed, read against their owning skill; one row per finding with what was done. A
phase without findings names what was checked.

## Phase 2: foundation (T045, 2026-12-14)

Skills loaded: `kotlin-api-design` (with its routing table), `kotlin-control-flow`,
`kotlin-concurrency-and-flow` (with `references/structured-concurrency.md`).

### Files read

| Package | Files | Skill |
|---|---|---|
| `shared/core` `core/drums` | `DrumKit`, `DrumSound`, `HitLevel`, `KitRef`, `Swing`, `SoundSetting`, `SoundSettings`, `StepAddress`, `StepGrid`, `Pattern`, `PatternSerializer`, `PatternClip`, `PatternClipSpan`, `PatternPlacement`, `PatternFill`, `PatternClock`, `PatternStep`, `PatternMiniature`, `PatternOnShow`, `PadsRequest`, `DrumSetting`, `Drums` | `kotlin-api-design` |
| `shared/core` `core/project` | `DrumEdit`, the thirteen edits, `ProjectEdit`, `ProjectEditor`, `ProjectChange`, `ProjectDerived`, `EditRejection`, `ProjectLimits`, `Track` | `kotlin-control-flow`, `kotlin-api-design` |
| `shared/engine` | `DrumsAudio`, `DrumTable`, `DrumTrackRender`, `PatternClipRender`, `DrumsSnapshot`, `AudioEngine`, `FakeAudioEngine`, `DrumTableBuffer` (Android), both `NativeAudioEngine` actuals | `kotlin-api-design` (the seam and the platform boundary) |
| `shared/data` | `ProjectDocumentCodec`, `ProjectDocumentMigrations`, `ProjectValidator`, `ProjectViewState`, `DrumKitSource`, `FakeDrumKitSource` | `kotlin-api-design`, `kotlin-control-flow` |
| `shared/ui` `session`, `projects`, `di`, `timeline`, `effects` | `DrumTableMapper`, `DrumsEngineSync`, `KitLoad`, `ProjectSession`, `SessionState`, `SessionMessage`, `PlaybackGuard`, `EffectsEngineSync`, `ComposeDrumKitSource`, `AppBindings`, `TimelineMessage`, `TimelineViewModel` (the message mapping), `EffectsCopy` | `kotlin-concurrency-and-flow`, `kotlin-control-flow` |

### Findings

| # | File | Skill, rule | Found | Done |
|---|---|---|---|---|
| 1 | `ui/session/ProjectSession.kt` (`edit`) | `kotlin-control-flow`: a primary case plus a branch-local predicate is a guard condition, the guarded branch first | The rule "an applied edit whose result is the project it was given is no step" stood as an `if (…) return null` at the top of the `is EditResult.Applied` block: a second exit hidden inside a branch of a value-returning `when` | Rewritten as `is EditResult.Applied if result.project === current.present -> null` before the unguarded `is EditResult.Applied` branch, as `MetronomeViewModel` already does for `AudioResult.Error`. `ProjectSessionDrumsTest.anEditThatChangesNothingIsNoStepNoSaveAndNothingForTheEngine` holds it |
| 2 | `ui/session/ProjectSession.kt` (`loadKitsOnce`) | `kotlin-concurrency-and-flow`: failure behaviour is observable; durable state is not behind a side effect that can fail | The launched block logged the duration before it set `kitsReady`: a `log` that threw would have left the pads silent for the app's life although the sounds were loaded | The state is set first, then the line is logged, then the failed sounds are reported |
| 3 | `ui/session/DrumsEngineSync.kt` (first draft, before it was written) | `kotlin-concurrency-and-flow`, structured concurrency step 3: no stored or injected `CoroutineScope` on a non-UI class | tasks.md T039 words the kit loading as "in the session's scope", which the first design read as a scope handed to the sync | The sync has no scope: `suspend fun loadKits(): KitLoad`. `ProjectSession`, the lifecycle owner whose class comment lists its named launch sites, launches it once (`CoroutineName("loadKits")`), chooses the dispatcher (`withContext(engineDispatcher)`) and owns the job that `play()` joins. data-model.md §4.1 says so now |
| 4 | `ui/session/DrumsEngineSync.kt` (`load`) | `kotlin-concurrency-and-flow`, step 6: a broad catch around suspension re-throws `CancellationException` | One unreadable or refused sound must not end the load, which needs a broad catch around `kits.bytes` and `loadDrumSound` | `catch (cancelled: CancellationException) { throw cancelled }` stands before `catch (unreadable: Exception)`; the load yields between two sounds, which is also where a cancellation takes effect (the decode itself is one bounded native call and is not interruptible, as the comment says) |
| 5 | `core/project` (the thirteen edits) | `kotlin-api-design`: the smallest public abstraction that states the domain rule | The rule "no edit of the sequencer while a take runs" (FR-013) would have been a list of thirteen `is` checks in the session, to be kept in step by hand with every later edit | `sealed interface DrumEdit : ProjectEdit`; the session asks `edit is DrumEdit`. data-model.md §1.9 records it. The exhaustive `when`s over `ProjectEdit` still name every edit |
| 6 | `engine/DrumsAudio.kt` (KDoc) | `kotlin-api-design`: the seam states what callers can rely on | The first comments promised what the C header does not: a second load "replaces" the sound, 32 waiting taps | Corrected to the header's facts: a second load of a held sound changes nothing and answers true, 64 taps wait at most, a tap is heard whatever its sound's mute and solo |

### Checked, no finding

- **Closed domains name every case** (`kotlin-control-flow`, step 4). `ProjectEditor.apply`,
  `ProjectSession.applyToEngine`, `ProjectSession.coalesces`, `EffectsEngineSync.apply`,
  `DrumsEngineSync.apply` over `ProjectEdit`; `TimelineMessage.text` and `action`,
  `TimelineViewModel.toMessage` and `messageAction` over the message types; `HitLevel.next`;
  `ProjectEditor.moveClip` over `Located`. None has an `else`. The four `else` branches in the
  phase's files classify open values: a track id against two known ids (`moveAudioClip`,
  `movePatternClip`) and the subjectless chains of `ProjectChange` that end in "no field
  changed". No `!!` and no unchecked `as` was added (`PatternSerializer` uses `as?` with a
  thrown `SerializationException` for a non-JSON encoder).
- **Single-field domain types** (`kotlin-api-design`, value classes). `Swing`, `KitRef`,
  `SoundSettings` and `PatternStep` are `@JvmInline value class`es; `Swing` and `KitRef` hold
  what the document holds (a percent that may be out of range, a wire name that may be unknown)
  and offer the clamped or resolved reading as a member (`fraction`, `playing`), so the codec
  never loses a value it did not understand and the validator can report it. `SoundSetting.gainDb`
  is a `Float` for the same reason, with `gain: GainDb` as the clamped reading.
- **Function ownership** (`kotlin-api-design`, functions). What a pattern can answer alone is a
  member (`with`, `without`, `withBars`, `packedSteps`, `holds`); what needs the grid or the
  neighbours is a named object's function taking them (`PatternClipSpan.endFor`,
  `PatternPlacement`, `PatternFill.every`, `PatternClock.stepAt`); the project's derived views
  are extensions in `ProjectDerived.kt` beside feature 009's.
- **Platform boundary** (`kotlin-api-design`, multiplatform boundaries). `DrumsAudio` is an
  interface in `commonMain` over core types and primitive arrays; the struct layout lives only
  in the two actuals (`DrumTableBuffer` and the cinterop fill) and is held to the C header by
  `DrumTableBufferTest` and the header's `static_assert`s. `DrumKitSource` is an interface in
  `:shared:data`; the Compose resource reader is its one implementation in `:shared:ui`.
- **State and events** (`kotlin-concurrency-and-flow`, step 4). `kitsReady` is durable state on
  `SessionState`, written with `update`; `DrumSoundsFailed` is a one-shot event on the
  session's buffered `Channel`, which has one consumer (the screen in front), as every other
  `SessionMessage` has.
- **No detached work.** `DrumsEngineSync` and `DrumTableMapper` launch nothing and hold no
  dispatcher; every member of the sync but `loadKits` is a bounded call on the session's thread.

### Lanes after the fixes

Run through `gradle-run` with `--warning-mode all`; the questions and their answers are in
`screenshots/NOTES.md`.

## Phase 3: the Pads screen, User Story 1 (T060, 2026-12-14)

Skills applied: `compose-state-and-effects` (the three seams, the effects), `compose-performance`
(deferred reads in `StepField`, `PatternOverview`, `SoundPad`), `compose-component-design` (the
components' signatures), `kotlin-concurrency-and-flow` (the view model, the store, the tempo
editor), `kotlin-control-flow` (the closed mappings), `compose-ui-testing-patterns` (the
`uiTest` classes of T048 to T050 and the leak test's case).

### Files read

| Package | Files | Skill |
|---|---|---|
| `shared/ui` `ui/pads` | `PadsScreen`, `PadsScreenContent`, `PadsViewModel`, `PadsViewStore` | `compose-state-and-effects`, `kotlin-concurrency-and-flow` |
| `shared/ui` `ui/pads` | `StepField`, `StepFieldState`, `StepFieldGestures`, `StepFieldGeometry`, `StepStroke`, `StepMetrics`, `StepColors`, `StepHaptics`, `PatternTiming`, `PadsPulse`, `PatternOverview`, `SoundPad` | `compose-performance` |
| `shared/ui` `ui/pads`, `ui/theme` | `SoundPadGrid`, `PadsEmptyState`, `PatternToolbar`, `FocusForm`, `PadsForm`, `PadsLayout`, `DrumGlyphs` | `compose-component-design`, `kotlin-control-flow` |
| `shared/ui` `ui/timeline`, `ui/effects`, `ui/navigation` | `TempoEditor`, `TimelineViewModel` (the tempo intents), `NestedTransport`, `DestinationContent` | `kotlin-concurrency-and-flow`, `kotlin-control-flow` |
| `shared/ui` `uiTest`, `commonTest` | `StepFieldGestureTest`, `PadsMarksTest`, `PadsHapticsTest`, `PadsEmptyStatesTest`, `PadsScreenContentTest`, `PadsFixtures`, `PadsProbes`, `CountingRows`, `StepFieldGesturesTest`, `StepFieldGeometryTest`, `StepColorsContrastTest`, `DrumGlyphsTest`, `PadsViewModelTest`, `PadsViewStoreTest` | `compose-ui-testing-patterns` |
| `androidApp` `androidTest` | `MemoryLeakTest` ("Pads opened and left", Pads among the destinations a recreated window shows) | `compose-ui-testing-patterns` |

### Findings

| # | File | Skill, rule | Found | Done |
|---|---|---|---|---|
| 1 | `ui/pads/PatternOverview.kt` | `compose-performance`: measure one transition at the boundary where its work begins | The overview wrapped its own read of the transport in `PerfTrace.section(PADS_STEP_FRAME)`, so every playing frame carried the section twice, once for the field and once for the overview, and the section's count and sum would have said two frames for one | The overview reads and draws without a section; `pads.step.frame` is the step field's, once a frame, as the contract's row says |
| 2 | `ui/pads/StepField.kt` | `compose-performance`: a draw lambda that captures a value made anew at every composition is replaced at every composition | `StepColors.of(…)` built a new holder at each composition of the field | `remember(daw, scheme) { StepColors.of(daw, scheme) }`; the holder changes with the theme alone |
| 3 | `ui/pads/FocusForm.kt`, `ui/pads/PadsEmptyState.kt` | `compose-component-design`: the caller places a component; its root applies the caller's modifier and adds no size of its own | Both put `fillMaxSize()` on their root after the caller's modifier, so a caller could not give them a size | The size comes from `PadsScreenContent` (`Modifier.fillMaxSize()` passed in); the roots keep only their padding and tag |
| 4 | `ui/pads/PadsScreen.kt` (the tempo dialog) | `compose-state-and-effects`: state has one owner whose lifetime it follows | `tempoDialogOpen` stayed true when the pattern on show went away under the open dialog (the project closed, the track deleted by an undo), so the dialog would have come back by itself with the next pattern | A `LaunchedEffect` keyed on "there is a sequencer" closes it when there is none |
| 5 | `ui/pads/PadsScreen.kt` (the snackbar) | `compose-state-and-effects`: an effect's lifetime matches the work | Every message was shown for the short duration, "Pattern cleared" with its Undo among them: an offer needs the time to be taken | A message with an action is shown `Long`, one without `Short`; a newer message still restarts the effect and takes the older one down |
| 6 | `uiTest/pads/StepFieldGestureTest.kt` | `compose-ui-testing-patterns`: drive the smallest seam that proves the behaviour | The two cases of a pointer the system takes away could not be driven on the iOS lane, whose test input sends nothing for `cancel()`; as device tests alone they would have held the rule on Android only | The rules moved into the plain `StepFieldGestures` are held by the host test `StepFieldGesturesTest` on every platform (15 cases: tap, slop, cancel, two paints, a tap during a paint, scroll, mouse, not editable, dispose); the `uiTest` cases keep the translation of real pointer events and declare where a cancel can be sent (`testInputCancelsPointers`) |
| 7 | `uiTest/pads/StepFieldGestureTest.kt` (the numbers' probe) | `compose-ui-testing-patterns`: deterministic and bounded | The first draft read the capture's pixel map again for every probed pixel (some 2 700 reads of a whole image) | One pixel map for the test |

### Checked, no finding

- **The three seams** (`compose-state-and-effects`, step 4). `PadsScreen` is the only place that
  sees the view model: it tells it while the screen is on show in a `DisposableEffect` with its
  `onDispose`, collects with the lifecycle, remembers the two holders of callbacks once (the
  lambda the caller passes is read through `rememberUpdatedState`), and owns what is the
  composition's: the two open flags (`rememberSaveable`) and the `SnackbarHostState`.
  `PadsScreenContent` takes immutable state and callbacks, is rendered as it is by five test
  classes, and has an exhaustive `when` over the four cases without `else`.
- **Frame-rate reads** (`compose-performance`, deferred reads). The transport's position is read
  in three draw lambdas (the field, the overview, a pad) through `TransportTelemetry` and
  `rememberFrameTick`; none reads it in composition, and `PadsMarksTest` holds that the field
  does not compose again while only the position changes (its rows count how often they are
  walked). The pad's press pulse is an `Animatable` whose value only the draw lambda reads. The
  tap overlay is a snapshot state with `neverEqualPolicy` that only the draw lambda reads; it is
  written by the pointer handler and by the side effect that follows a composition, both before
  the draw that reads it, so nothing is written back into an earlier phase. The layout's
  geometry is a plain field written in the measure lambda and read in draw and by the pointer
  handler.
- **Stability.** `PadsCallbacks` is a class of `val` lambdas, `PatternTiming`, `StepColors`,
  `BarSteps` are immutable with content equality, the lists are `ImmutableList`s: a step's
  semantics node composes again only when its own code or its bar changes.
- **Ten frame ticks while the project plays** (the field, the overview, eight pads). Each is a
  `withFrameNanos` loop that writes one `Long` state read by one draw lambda; the timeline
  already runs one for each of its overlays. Sharing one tick would pass a `State` object down
  through three components for no measured gain; the labelled session's `pads.step.frame`
  decides whether this needs another look.
- **Components** (`compose-component-design`). Every component takes `modifier` as its first
  optional parameter and applies it to its root. The empty state takes its sentence and its one
  action as values: the spec fixes one sentence and one action for each case, so a slot would
  offer a freedom the screen must not have. `StepField`'s two switches (`numbered`,
  `paintAnyDirection`) are the two forms' policies, not shapes of content. The toolbar's pill is
  not yet a control: it names the pattern and becomes the picker with its story.
- **Coroutines** (`kotlin-concurrency-and-flow`). `TempoEditor` runs its tap window in the scope
  its owner gives it, the view model's `viewModelScope`, as `NestedTransport` and
  `MetronomeSheetController` do; it is constructed and owned by a view model and has no life
  beyond it. The tap button's caption is state (`StateFlow`), not an event. The step field's
  600 ms grace runs in the `pointerInput`'s own scope and is cancelled with it. The pad's pulse
  runs in the composition's scope (`rememberCoroutineScope`).
- **Closed mappings** (`kotlin-control-flow`). `DrumSound.icon`, `PadsForm` in
  `PadsScreenContent`, `PadsUiState` in `PadsScreenContent`, `PadsMessage` in
  `PadsViewModel.messageAction`, `TapCaption` in `TempoEditor`: every case named, no `else`.
- **Tests** (`compose-ui-testing-patterns`). The five `uiTest` classes render plain composables
  from fixtures and record callbacks; none builds a view model or a session. Names, states,
  roles, selection and enablement are asserted through semantics; pixels are read only for what
  is drawn and has no semantics (a hit, the sounding step's outline, a pulse, the overview's
  mark, a beat's number). No `Thread.sleep`; the one wait is a bounded `waitUntil` for the
  overlay's grace. The leak test's case follows the file's own shape (a helper that opens and
  leaves, then `assertNoLeaks`), with the one-second stay on the screen the mixer's case has.

### Lanes after the fixes

On the tree with the five fixes above: the `ui` host tests pass and the device and iOS test
sources compile without warnings; the whole device lane ran on the Pixel 9 Pro Fold emulator
(core 852, data 218, engine 152, ui 2 179, app 57) with one failure that is not of this
feature, an older metronome focus test that never ran on Android (`screenshots/NOTES.md`,
"Phase 3: the device lane on the Fold emulator"). The Pads UI tests have not yet run on the
iPhone simulator on this tree; they do with Phase 4's lane.

## Phase 4: the beat is a track on the timeline, User Story 2 (T072, 2026-12-14)

Skills applied: `compose-performance` (`PatternClipPainter` and the lane that calls it),
`compose-component-design` (`PadsButton`, `PatternClipHandle`, `AddTrackMenu`, the clip's
node), `compose-state-and-effects` (the handle's gesture, the two doors to Pads),
`kotlin-concurrency-and-flow` (the request for the Pads destination), `kotlin-control-flow` (the
branches of `TimelineViewModel` that depend on a clip's kind), `compose-ui-testing-patterns`
(the `uiTest` classes of T062 and T063).

### Files read

| Package | Files | Skill |
|---|---|---|
| `shared/ui` `ui/timeline/components` | `PatternClipPainter`, `TrackLane`, `ClipStyle`, `ClipPainter` (the shared constants), `OverviewStrip` (the blocks) | `compose-performance` |
| `shared/ui` `ui/timeline/components` | `PadsButton`, `PatternClipHandle`, `PatternClipNode`, `ClipLift`, `AddTrackMenu`, `ClipMenu` (`PatternClipMenu`), `TrackMenu`, `TrackHeader`, `TrackHeaderCompact`, `TrackRow`, `TrackList`, `TimelineToolbar`, `EmptyTimeline` | `compose-component-design`, `compose-state-and-effects` |
| `shared/ui` `ui/timeline`, `ui/tracksettings`, `ui/mixer`, `ui/navigation` | `TimelineViewModel`, `TimelineScreen`, `TimelineKeyHandling`, `TimelineUiState`, `TrackSettingsViewModel`, `TrackSettingsScreen`, `TrackSettingsInlineRow`, `TrackSettingsForm`, `MixerStrip`, `DestinationContent`, `TrackSettingsEntry` | `kotlin-control-flow`, `kotlin-concurrency-and-flow`, `compose-state-and-effects` |
| `shared/ui` `uiTest`, `commonTest` | `TimelinePatternClipTest`, `PatternClipFixtures`, the additions to `TrackHeaderTest`, `TimelineScreenTest`, `TrackSettingsScreenTest`, `MixerStripTest`, `OverviewStripTest`; `TimelineViewModelDrumsTest`, `TrackSettingsViewModelDrumsTest` | `compose-ui-testing-patterns` |

### Findings

| # | File | Skill, rule | Found | Done |
|---|---|---|---|---|
| 1 | `ui/timeline/components/PatternClipPainter.kt` | `kotlin-control-flow`: one classified value is a `when` on that value | A hit's height and its opacity were chosen by two `if … else if … else` chains over the same level code | One `when (code)` gives both; its `else` is the lowest level a step holds, Soft, and is said to be |
| 2 | `ui/timeline/components/TrackLane.kt` | `compose-performance`: a draw lambda allocates nothing it can avoid | The loop over a track's pattern clips went through the list's iterator at every draw of the lane | The loop is by index |
| 3 | `ui/timeline/components/PatternClipHandle.kt` | `compose-state-and-effects`: an effect is keyed by what it captures | The handle's gesture was keyed by the clip alone and captured two sizes made from the density | The two sizes are keys too; what changes with every composition (the viewport, the end, the callbacks) is read through `rememberUpdatedState`, as before |
| 4 | `ui/timeline/components/PatternClipNode.kt` | `compose-state-and-effects`: state means one thing | The holder that tells a second tap from a first counted every press, also one that became a scroll or a lift, so a tap within the double-tap time of such a press would have opened the pattern | It counts from the press of the last click; a press that became no click starts nothing |
| 5 | `uiTest/timeline/OverviewStripTest.kt` | `compose-ui-testing-patterns`: fixed state, one thing asserted | The new case put its block under the window the strip draws over the visible span and read the window's colour (found by the simulator run, row 60) | The block lies clear of the window and of the line |
| 6 | `uiTest/timeline/TimelinePatternClipTest.kt` | `compose-ui-testing-patterns`: deterministic on every target | The mouse's drag of the handle went to 240 px of a 320 px viewport: inside the 24 dp edge zone on a screen of density 3.5, where the lane would have scrolled | The drag ends at 200 px, clear of the zone at every density the lanes run on |

### Checked, no finding

- **The pattern clip's draw** (`compose-performance`, deferred reads). The lane's `Canvas` reads
  the viewport, the selection, the hovered clip and the handle's drag in the draw phase;
  nothing of them is read in composition to be passed down. `drawPatternClip` draws only what
  the lane shows: it starts at the first repetition that reaches the lane's left edge and stops
  at the right one, so its cost follows the lane's width, never the clip's length. Colours,
  offsets and sizes are value classes; the eight sounds are a file-level list read by index; the
  glyph's tint is built once in `ClipStyle`, which is remembered and changes with the theme, the
  density and the kind of the track alone. The section `TIMELINE_PATTERN_CLIP_DRAW` wraps the
  one function, once for a clip.
- **A drag's view state** (`compose-performance`, back-writing). The handle reports the end the
  pointer asks for; the snapped end is `TimelineViewState.handleDrag`, written by the view model
  and read by the lane in draw and by the handle in its placement lambda. Nothing measured is
  written back into composition.
- **The components' signatures** (`compose-component-design`). `PadsButton`, `PatternClipHandle`
  and `AddTrackMenu` take the caller's modifier and apply it at their root; `PadsButton` takes
  its size, since the two headers give it 44 dp and 36 dp, and an interaction source for tests;
  `AddTrackMenu` takes its anchor as a slot, because the toolbar's button and the empty project's
  text button both open it. `PatternClipNode` is the lane's own part, not a component for other
  callers: it is placed by its edges in lane pixels, as the audio clips' nodes are, and takes the
  lift gesture as a trailing `gesture` modifier because that gesture has to follow the click in
  the chain, where a caller's `modifier` would come first.
- **One lift for both kinds of clip** (`compose-component-design`). The long press and the
  press past the slop were moved from `TrackLane` into `Modifier.clipLift` unchanged, with the
  same keys, so an audio clip and a pattern clip are lifted by the same code and the audio
  clips' tests hold it.
- **The doors to Pads** (`kotlin-concurrency-and-flow`, flow state and events). One consumer
  takes each request, the screen's wiring, and a request made while nobody collects must wait:
  a buffered `Channel` exposed with `receiveAsFlow()`, as the Timeline's door to the nested
  screens is. What Pads is to show is state and waits in the `PadsViewStore`, written before the
  request is sent. The settings screen's kit row is a direct call: the row that was tapped is on
  the screen that takes it.
- **The branches by kind** (`kotlin-control-flow`). `Selection.validated` and
  `TimelineUiState.selectedPatternClip` are exhaustive `when`s over the sealed selection without
  `else`; a clip's kind is asked with `findClip` and `findPatternClip`, each a nullable result
  handled on its branch; `onShow` keeps its exhaustive `when` over `ProjectChange`. The key
  handler's `when (event.key)` has an `else`, the key domain being open. Guards come first and
  return (`takeRunning()`, an unknown clip, an audio track).
- **The tests' seams** (`compose-ui-testing-patterns`). `TimelinePatternClipTest` renders
  `TrackLane` with fixed state and callbacks that record; taps, the mouse and the keys are sent
  as a user sends them; what semantics cannot prove (the miniature, the glyph, the handle's
  place) is read from one capture for a test or from bounds. The view model's rules are host
  tests with the session's fakes.

### Lanes after the fixes

Host lane 2 198 tests green (row 62 of the notes' table); `checkIos` on the iPhone 18 Pro
simulator 3 475 green (row 63); on the `Pixel_9_Pro_Fold` AVD the device lane had 2 failures of
2 246 UI tests, both faults of tests written in this phase (a capture read under the caption's
glyph, a height compared to the pixel), fixed and green on the emulator (rows 64 and 65), and
the app module's 57 tests green (row 66). The double tap's counting (`PressTimes`), the last
review fix, ran on the emulator only; the simulator runs it again with Phase 5's lane. A walk
by hand on the emulator found one layout fault outside this phase's files (the Pads toolbar's
actions stood short of its end), fixed with a test.

## Phase 5: easy on a phone, complete on a tablet, User Story 3 (T082, 2026-12-14)

Skills applied: `compose-component-design` (the two forms as two layouts of the same parts,
the controls row and its slots, the sound pad), `compose-animations` (the change of form),
`compose-performance` (the grid's one draw node, the sequencer's two measured areas, the
form-change section), `compose-state-and-effects` (the overflow's menu and sheet),
`kotlin-control-flow` (`PadsLayout`, the controls' rule), `compose-ui-testing-patterns` (the
`uiTest` classes of T074 and T075).

### Files read

| Package | Files | Skill |
|---|---|---|
| `shared/ui` `ui/pads` | `PadsLayout`, `PadsForm`, `PadsPlace`, `FocusForm`, `GridForm`, `GridHeaderRow`, `SoundRow`, `SoundPad`, `SoundPadGrid`, `StepField` (the grid half), `StepFieldGeometry`, `StepMetrics` | `compose-component-design`, `compose-performance`, `kotlin-control-flow` |
| `shared/ui` `ui/pads` | `PadsScreenContent` (`PadsSequencer`), `PatternToolbar`, `PatternControls`, `PadsControlSlot`, `PadsOverflowMenu`, `TraceFormChange` | `compose-animations`, `compose-state-and-effects`, `compose-performance` |
| `shared/ui` `uiTest`, `commonTest` | `PadsLayoutTest`, `PadsSizeMatrixTest`, `PadsGridFormTest`, `PadsFormChangeTest`, `PadsControlsTest`, `PadsHost`, the addition to `PadsScreenContentTest` | `compose-ui-testing-patterns` |

### Findings

| # | File | Skill, rule | Found | Done |
|---|---|---|---|---|
| 1 | `ui/pads/SoundPad.kt`, `SoundPadGrid.kt`, `SoundRow.kt`, `FocusForm.kt` | `compose-component-design`: no Boolean shape flag for what the component can decide | The pad took an `inline` flag from its callers (the glyph before the name in a low grid row), and the focus form chose it by a height of its own, 56 dp, that knew nothing of the font size | The flag is gone from all four. The pad's label is one small layout that sets the glyph over the name where the height it is given holds the two with 6 dp to spare, else side by side: a low row, a short window and large fonts are one case |
| 2 | `ui/pads/StepField.kt` | `compose-component-design`: a parameter says what it means | The grid's spacing (2 dp in a beat, 8 dp between beats, 4 dp between rows) was inferred from `columns >= stepsPerBar`, which is also true for a 2/4 bar in the focus form's lines of eight | An explicit `beatsApart` parameter, given by the grid form alone; `StepMetrics` takes the measures from `PadsLayout`, which counts the grid's width with them |
| 3 | `ui/pads/PadsOverflowMenu.kt` | `compose-state-and-effects`: state means one thing for as long as it lives | The id of the control whose sheet is open outlived the control's place in the overflow: after the window widened (the control back in the row, the sheet gone) and narrowed again the sheet would have opened by itself | The id is cleared in a `SideEffect` when its control is no longer the overflow's; `PadsControlsTest.aSheetWhoseControlWentBackToTheRowDoesNotOpenAgainByItself` |
| 4 | `ui/pads/TraceFormChange.kt` | `compose-performance`: measure the transition that was asked for | The first cut traced a node inside the measured area by a key from composition, so the section missed the new form's composition, which runs in that area's measure | A layout and draw node on the area itself: it reads the constraints `PadsLayout.from` reads, and wraps the measure in which the form's kind changes (composition, measure and placement of the new form) and the draw that follows |
| 5 | `uiTest/pads/PadsFormChangeTest.kt` | `compose-animations`: transition identity is proved during the overlap | The cases looked before and after a change only | `whileTheFormsCrossEachIsStillLaidOutAsItself`: three frames into the change both forms exist, the leaving grid still with its eight rows and its header, the coming focus form with the selected sound's steps and the overview |
| 6 | `uiTest/pads/PadsControlsTest.kt`, `PadsSizeMatrixTest.kt`, `PadsGridFormTest.kt`, `PadsFormChangeTest.kt` | `compose-ui-testing-patterns`: assert what the tree holds | A menu row is one node for assistive technology, so its check is in the unmerged tree; and the tests' own `density` field was hidden by the test scope's (rows 70 and 71) | The check is read with `useUnmergedTree`; the field is `hostDensity` |
| 7 | `ui/pads/SoundPad.kt`, `PadLabelArrangement.kt` | `compose-component-design`: the component decides what it can; `kotlin-control-flow`: a closed result with its cases named | Found on the desktop walk, after the review: in the grid's 48 dp rows the pad's label had two arrangements chosen by one Boolean, and the second cut "Closed Hat" short beside its glyph | The choice is a closed type of three cases (`Stacked`, `Inline`, `NameAlone`) from a pure function of the label's room and its two needs, with a host test written first; the layout's `when` names each case |

### Checked, no finding

- **The two forms are two layouts of the same parts** (`compose-component-design`). Both take the
  screen's state, the form's numbers, the callbacks and a `soundControls` slot for the controls
  later stories bring; neither keeps state but how far it has scrolled. `FocusForm` is one
  `Layout` that places four parts by `layoutId` from the form's numbers, so a change of
  arrangement (the pads above or beside, the overview there or not, four or eight to a line)
  moves the parts and builds none of them again: the step field keeps its gesture and its state
  through it. `GridForm` lays the pads' column beside one `StepField` by the field's own
  arithmetic, and `GridHeaderRow` places the numbers by `StepFieldGeometry`, so pads, numbers
  and steps agree to the pixel at any width and density (the fitted hosts of the tests run at
  odd densities). Every root takes the caller's modifier first.
- **The controls row** (`compose-component-design`). A control is written once, as a slot's
  `content`, and shown in the row or in the overflow's sheet; the rule that splits the list is a
  plain function of the window's class, the row's width and the font scale (`controlsInRow`),
  so nothing is composed and then left unplaced. Slots are keyed by their id: a control that
  changes its place in the row keeps its state.
- **The change of form** (`compose-animations`). Two different trees fill one region:
  `AnimatedContent`. The content is rendered from the lambda's target; `contentKey` is the
  form's kind, so a resize within a form lays it out again and fades nothing, and a change of
  kind fades the new form in over the old one. The one value read from outside the lambda is
  the screen's state, on purpose: it is not the transition's target, and both forms show the
  same pattern and the same playback while they cross. Under reduce motion the transition is
  `None` on both sides. No size is animated (`using null`): both forms fill the area.
- **The grid's draw node** (`compose-performance`, deferred reads). Eight rows are one
  `drawBehind` and one `pointerInput`, as the focus form's one row is; the playing mark and the
  pulses are read from the telemetry in that lambda, and the 128 step nodes carry semantics
  alone. A touch that moves up or down first is not consumed (`paintAnyDirection = false`), so
  the rows' scroll takes it; the scroll container is the design system's, with its scrollbar.
- **Two measured areas** (`compose-performance`). `PadsSequencer` has a `BoxWithConstraints`
  for the controls' rule (the medium window's count needs the row's width in composition, where
  the overflow's entries are decided) and the one the contract names around the form's area
  (the row's height, one line or two, is not known before it is measured). A new state
  recomposes the content of both inside their measure; their children are measured again only
  when their own constraints or content changed.
- **`PadsLayout`** (`kotlin-control-flow`). The form is a sealed result with two cases and every
  `when` over it and over `PadsPlace` and `WindowWidth` names its cases; the rule is pure
  arithmetic in dp with the measures named once.
- **The system bars' insets** (T080). The navigation shell pads every destination by the safe
  drawing area on the sides it touches (`NavigationShellContent`), so `PadsScreenContent` adds
  none and nothing of it lies under a bar; the sheet of an overflow entry pads itself by the
  navigation bar as the snap sheet does.

### Lanes after the fixes

Host lane 2 213 tests green before the label's arrangement (row 82 of the notes' table) and the
Pads host tests green with it (row 86); `checkIos` on the iPhone 18 Pro simulator 3 520 green
(row 83) and its Pads tests green again with the arrangement (row 89); on
`Tembra_Desktop_API37` the device lane had six failures that were not the product's (three
engine timing cases under the whole lane's load, green alone in row 79; three cases of
`PadsMarksTest` on their own probe at a density of 1.5, corrected), then the Pads tests green
(rows 80 and 88) and the app module's 57 green (row 81). Not run again on the emulator after
the probe's correction and the label's arrangement: the UI module's other 2 142 cases, none of
which touches `ui/pads`. The Pixel 6 Pro and the Pixel Tablet wait for the owner (T081).

## Phase 6: build the beat against the song, User Story 4 (T096, 2026-12-15)

Skills applied: `kotlin-api-design` (`RepeatRule`, `TimelineAudio.setRepeat`, `RepeatSpan`, the
JNI and cinterop actuals), `kotlin-concurrency-and-flow` (the session's rule: who owns it, who
may set it and when), `compose-performance` (the marks and the playhead across a wrap, the
controls row's slots), `compose-component-design` (the Loop control), and the thread rows of
contracts/skills-and-audit.md §C read against the engine's repeat.

### Files read

| Package | Files | Skill or rule |
|---|---|---|
| `shared/engine` | `RepeatRule`, `TimelineAudio` (`setRepeat`), `FakeAudioEngine`, `NativeAudioEngine.android`, `NativeAudioEngine.ios`; `engine/android` `tembra_jni.cpp` (`nativeSetRepeat`) | `kotlin-api-design` |
| `shared/core` `core/drums` | `RepeatSpan` | `kotlin-api-design` |
| `shared/ui` `ui/session`, `ui/navigation` | `RepeatEngineSync`, `ProjectSession` (`setRepeat`, `padsVisible`, `play`, `record`, `settle`, `pushEngine`, `detachTransport`, `closeCurrent`), `PlaybackGuard`, `ShellViewModel` (`leaveGuarded`, `openFiles`) | `kotlin-concurrency-and-flow`, `kotlin-control-flow` |
| `shared/ui` `ui/pads` | `PadsViewModel` (`screenVisible`, `loop`, `settle`, `holdRepeat`, `show`), `PatternControls` (`rememberPatternControls`, `LoopControl`), `PadsScreenContent` | `compose-performance`, `compose-component-design`, `compose-state-and-effects` |
| `shared/ui` `uiTest`, `commonTest` | the wrap cases of `PadsMarksTest` and `PlayheadOverlayTest`, the Loop cases of `PadsControlsTest`, `PadsViewModelTest` and `ProjectSessionRepeatTest` | `compose-ui-testing-patterns` |
| `engine/src/transport`, `engine/src/timeline`, `engine/src/core` | `repeat_rule.h`, `repeat_span.h`, `repeat_heads.h`, `repeat_heads.cpp`, `transport_repeat.cpp`, the builder's calls in `disk_streamer.cpp`, `EngineCore::transportPlay`, the real-time source list of `tests/CMakeLists.txt` | contracts/skills-and-audit.md §C |

### Findings

| # | File | Skill, rule | Found | Done |
|---|---|---|---|---|
| 1 | `ui/session/ProjectSession.kt`, `ui/pads/PadsViewModel.kt` | `kotlin-concurrency-and-flow`: state has one owner, and a caller does not have to guess who decides | Whether Pads is on show was decided twice: by the shell's navigation (`padsVisible`) and by the screen's lifetime in the view model (`screenVisible`), and only the second gated the rule. The screen stays composed while the next destination fades in, so after the shell had said that Pads left (the rule cleared) a state of the session mapped during the fade, or the Loop switch turned in it, named the clip again: Timeline with a rule until the screen ended, long enough for one wrap when a span ended just then (document-and-session §4.3: "Timeline has no rule") | The session keeps the shell's word (`padsOnShow`) and holds no clip without it, whoever asks. `PadsViewModelTest.betweenTheShellsLeaveAndTheScreensEndNothingIsRepeated` and the addition to `ProjectSessionRepeatTest.leavingPadsClearsTheRuleAndTheAppsLifecycleLeavesItAlone` were written first and seen red (row 100 of the notes' table); the tests' own hosts now say `padsVisible` as the shell does |
| 2 | `ui/navigation/ShellViewModel.kt` | the same rule, at the one caller | `openFiles` (audio opened with the app) goes to Timeline without `leaveGuarded`, so from Pads it never said that Pads left; the rule then ended only with the screen's own dispose or with the project that closed | It says `padsVisible(false)` when Pads was the destination: every way out of Pads now says so. `OpenedFilesFlowTest.audioOpenedWhilePadsIsOnShowLeavesPadsAsEveryOtherWayOutDoes`, seen red with the line taken out (row 101) |
| 3 | `engine/RepeatRule.kt`, `ui/session/RepeatEngineSync.kt` | `kotlin-api-design`: a rule about a type's values is written where the type is | What the engine accepts was written twice: as the constructor's `require`s and, so that a document can never make the session throw, as a check of its own in `RepeatEngineSync` with its own copy of the one-beat minimum | `RepeatRule.orNull` is the one place that says it without an exception; the session calls it and has no constant of its own. `FakeAudioEngineDrumsTest.aRuleAskedForIsTheRuleOrNoneWhereTheEngineWouldRefuseIt` holds it to the constructor's cases |
| 4 | `contracts/engine-c-abi-v12.md`, `contracts/skills-and-audit.md` §C, `data-model.md`, `plan.md`, `research.md` (R1, R11) | the audit's own row ("retired two blocks after the callback lets go") | The documents described the heads' lifetime by the two-block rule and their hand-over by a triple buffer. The engine does neither: the callback may read from one object for a whole pass, so it gives the pointer back through a fifo in the block in which it names it nowhere (`releaseRepeatHeads`), and only the builder frees it, under the streamer's work mutex; the orders travel the other way through the triple buffer. The same row said that kit samples are retired so, while they are never freed during the engine's life | The five places are amended to what the code does. The code stands: it is the stricter of the two (nothing is freed on a count of blocks while a source may still read from it) and `repeat_heads_test` holds it (`repeatHeadsAlive` after stops, replacements and a builder held back) |

### Checked, no finding

- **`RepeatRule`** (`kotlin-api-design`, value classes). Four `Double`s in beats, named as the
  C struct's fields are: it mirrors `tembra_repeat_rule` as `ClipRender` mirrors
  `tembra_clip_state` and the snapshots mirror theirs, while commands that take one position
  take core's `Beats` (`seek`). The task names the four fields (T092). A value outside what
  the engine accepts cannot be built, so no caller meets `TEMBRA_ERR_ARGUMENT`.
- **`setRepeat(rule: RepeatRule?, atSpanEnd: Boolean = false)`** (`kotlin-api-design`,
  function ownership). One function with a nullable rule mirrors the C call, whose `NULL`
  clears. The flag is not a shape flag: it says when the rule takes over, the contract names it
  (document-and-session §4.3, data-model §3), and the fake records it, so a test reads which of
  the two was meant. `nativeSetRepeat`'s last `Boolean` (clear) is private and is the shape
  T092 gives it; the iOS actual fills one struct allocated for the engine's life, so nothing
  is allocated a call.
- **`RepeatSpan`** (`kotlin-api-design`). Pure, in `core.drums`, with the period and the
  offset as functions of the clip and the grid, which the session's rule is derived from, and
  `at` for the span at a beat. `at` has no caller in production yet: the marks need no span
  (below) and the session leaves the span to the engine. It is the type the contract names for
  the UI (drum-sounds-and-timing §6, "The span"), held to the engine's cases by
  `RepeatSpanTest`; it stands for the stories that show a span (US6's bars).
- **`RepeatEngineSync`** (`kotlin-concurrency-and-flow`). It owns no scope and launches
  nothing; every member is a bounded call on the session's thread. The engine's rule is a
  function of three things it holds (bound or not, the clip, the rule last sent), and it sends
  only on a difference, so settling twice, a save, a tempo change or a locked screen send
  nothing (`ProjectSessionRepeatTest`, `PadsViewModelTest.nothingButLoopOff…`). It never waits
  for the engine and never reads the clock: `atSpanEnd` is said from what the session already
  knows (another clip, and playing), and the two cases it cannot know are the engine's (ABI
  rule 16).
- **`ProjectSession.play`** (`kotlin-control-flow`). Two unrelated conditions in an `if`
  chain, the repeat's first: outside the clip the seek goes to the clip's start, and only
  without a clip on repeat does the end-of-project rule apply.
- **The view model's part** (`kotlin-concurrency-and-flow`). `holdRepeat` is called from the
  three places where what repeats can change (the pattern on show settled, Loop turned, the
  screen shown or left) and says the same thing again freely, because the session sends on a
  difference. `uiState` stays shared for five seconds after its last collector, so `settle`
  can still run after the screen ended; `onShow` and, since finding 1, the session's own gate
  make that harmless.
- **The marks across a wrap** (`compose-performance`, deferred reads). `StepField`,
  `PatternOverview` and `SoundPad` draw the sounding step and the pulses from the audible
  position in their draw lambdas, as stateless functions of it, so a wrap is a position like
  any other: `PadsMarksTest.assertTheFieldFollowsAWrap` reads the same count of row walks
  before and after (the field did not compose again for a wrap), in the focus form and in the
  grid form, and the overview's mark and the pad's pulse follow. `PlayheadOverlay` reads the
  snapshot's beats in the layout phase; its wrap case sees the line go back to the span's
  start. No code of the marks changed for the repeat.
- **The controls' slots** (`compose-performance`, stability). `rememberPatternControls` keys
  the list on `loop` and on the callbacks holder, which the screen remembers once for the view
  model, so the slots are made again only when Loop turns; `PatternControls` keys each slot by
  its id.
- **`LoopControl`** (`compose-component-design`). The caller's modifier is on the root row;
  the glyph is decoration (no description, no click), the design system's switch is the one
  control and carries the name "Loop" for assistive technology and in its hint
  (`PadsControlsTest`: a switch named "Loop", 44 dp or more, at 320, 360, 504 and 1 184 dp).
  Its look (the glyph before the switch, no visible word, 64 dp declared) is a reading of the
  contract's one line, since the design export shows no Loop control: the owner's to change.
- **The callback** (§C, first row). `transport_repeat.cpp` and the callback's side of
  `repeat_heads.h` are in `TEMBRA_RT_SOURCES`, so they compile against the poisoned tracing
  facade; `repeat_heads.cpp`, which allocates and decodes, is not and is never called from the
  callback. The callback's part takes no lock and allocates nothing (`drum_alloc_test`'s
  `[alloc]` cases cover a wrap). Its loops are bounded: the built objects taken in a prologue
  by `RepeatExchange::kMaxAlive` (8), the needs of an order by the arrangement's clips (at most
  1 024, `TEMBRA_MAX_CLIPS`; corrected 2026-12-15 by the thread audit, which found this said
  256, the scheduler's pattern clips) times at most 128 needs and computed only when the span,
  the tempo or the arrangement changed, the match at a wrap by the same two counts, the wraps in a block by the block's frames over the shortest
  span (480 frames).
- **The streamer thread** (§C, second row). The builder is called from the streamer's pass
  and from `buildRepeatHeads` alone, both under the streamer's work mutex and never under the
  engine's command mutex on that thread; it decodes at most four sources a pass, after the
  fifos' refills. An object is complete before it is handed over and has no mutator the
  callback can reach (the entries and samples are private to the builder). The armed heads
  stay with the callback until the pending rule's are there (rule 16), and an object the
  callback still reads from after its rule changed is given back only when the sources' views
  end (`reading_`).
- **Host threads** (§C, third row). `tembra_transport_play` builds the heads for the span at
  the playhead beside the synchronous prime, under the command mutex as the prime is, and only
  while the callback cannot be reading the sources. First figures in `evidence/head-build.md`:
  10, 19 and 12 ms from the Kotlin call to the armed state on the desktop emulator, against
  the prime's 50 ms; the phones' figures are owed (T095's device half, T159).

### Lanes after the fixes

The questions and their bounded answers are rows 100 to 111 of `screenshots/NOTES.md`.

- The session's gate and the shell's line were each seen red first (rows 100 and 101), then
  the UI module's host tests passed (row 102, 1 063 cases).
- `RepeatRule.orNull`: the test compile failed before it existed (row 106); with it and the
  session's use of it the JVM host lane passed (row 107: 2 258 tests) and `checkIos` on the
  iPhone 18 Pro simulator (row 108: 3 577 tests), both without a warning. The engine's C++
  suite was up to date, no engine source having changed in the review (row 109; its last run
  is row 90, 608 cases).
- On the Android 17 desktop emulator every module's device tests ran after the fixes: the UI
  module's 2 334 cases with three failures of a test's own pixel probe (row 103), which now
  reads two rows as the marks' probe does and passes (row 104; row 105 shows the old probe
  failing alone, so the probe was the cause); core, engine, data and the app (row 110: 1 293
  tests, 0 failures).
- One finding came from that lane and not from reading: `PadsFormChangeTest` held a copy of
  the probe that `PadsMarksTest` had outgrown in Phase 5. The two now call one function
  (`outlinedIn` in `PadsProbes.kt`), so the next change of the screen's geometry cannot find
  one of them behind (`compose-ui-testing-patterns`: assert what is drawn where it is drawn,
  not where a node's whole-pixel bounds say it is).

## Phase 7: a kit, a feel and levels of their own, User Story 5 (T105, 2026-12-15)

Skills applied: `compose-component-design` (`KitPicker`, `ModeSwitch`, `SwingStepper`,
`SoundControls`, `SoundMenu`, `LevelMenu`, `PadsControlSheet`, and the three design-system
components this phase changed: `Fader`, `MuteSoloButton`, `TembraMenu`),
`compose-state-and-effects` (who owns a menu's and a sheet's state and what closes it),
`compose-ui-testing-patterns` (the new cases), `compose-performance` (what the eight rows'
controls read and when), `kotlin-control-flow` (the gestures' two modes).

### Files read

| Package | Files | Skill or rule |
|---|---|---|
| `shared/ui` `ui/pads` | `KitPicker`, `ModeSwitch`, `SwingStepper`, `SoundControls`, `SoundMenu`, `LevelMenu`, `StepMenuTarget`, `PadsControlSheet`, `PatternControlsUi`, `PatternControls` (the four slots), `PadsOverflowMenu`, `PadsScreenContent` (`SoundControlsOf`), `PadsScreen` (the wiring) | `compose-component-design`, `compose-state-and-effects` |
| `shared/ui` `ui/pads` | `StepField` (the menu's state, the held press, the secondary click), `StepFieldGestures` (`mode`, `held`, `secondary`, `release`), `StepStroke`, `PadsForm` and `PadsLayout` (`Focus.levelInRow`), `PadsViewModel` (the seven intents, the mode's reset) | `compose-state-and-effects`, `kotlin-control-flow`, `compose-performance` |
| `shared/ui` `ui/designsystem`, `ui/timeline/components` | `Fader` (the compact form, `enabled`, the optional section), `FaderForm`, `FaderDefaults`, `TembraMenu` (`rowTagPrefix`), `MuteSoloButton` (`enabled`, `target`) | `compose-component-design` |
| `shared/ui` `uiTest`, `commonTest` | `PadsSoundsTest` (new), the new cases of `PadsControlsTest`, `StepFieldGestureTest`, `PadsMarksTest`, `StepFieldGesturesTest`, `PadsLayoutTest` and `PadsViewModelTest`; `PadsSizeMatrixTest` (unchanged, and it found finding 2) | `compose-ui-testing-patterns` |

### Findings

| # | File | Skill, rule | Found | Done |
|---|---|---|---|---|
| 1 | `ui/pads/KitPicker.kt`, `ui/pads/SoundMenu.kt`, `ui/pads/StepField.kt` | `compose-state-and-effects`, local state: state that an input makes void is reset by that input, not hidden behind it | Each menu was shown as `open && enabled` (the level menu as `open && editable && its hit is there`) while `open` was remembered for the component's life. A menu or a sound's level sheet that a take closed therefore stood open again by itself when the take ended | The state is keyed on what closes it: `remember(enabled)` in the kit picker and the sound's menu (its sheet on the sound and `enabled`), `remember(bar, editable)` in the step field for the menu and the function that opens it. Three cases, seen failing first (Gradle row 124): `PadsControlsTest.aKitMenuThatClosed…`, `PadsSoundsTest.aSoundsMenuAndItsSheetThatClosed…`, `StepFieldGestureTest.aLevelMenuThatLostItsLeaveToEdit…`. A menu whose hit an undo took returns with a redo of that hit while nothing else changed: that is the state the redo restores, and it is left so |
| 2 | `ui/pads/SoundControls.kt`, `ui/timeline/components/MuteSoloButton.kt`, `ui/designsystem/Fader.kt` | spec FR-065 (every control at least 44 dp) through `compose-component-design`: the component owns its drawing, the caller its place | M and S were nodes of 36 dp, the size a track header draws them at, and the row's level was 36 dp high: under the least target. `PadsSizeMatrixTest`, which this phase did not change, failed on the simulator with "pads.sound.mute.kick is 36 x 36 px, under 44 dp" (Gradle row 120) | `MuteSoloButton` takes `target`, the side of what takes the pointer, with the square of `size` drawn in its middle (default `size`: a track header's and the mixer's are as they were); the compact fader draws its bar `FaderDefaults.CompactBarHeight` (36 dp) high in the middle of whatever height its node has. A row's controls are now four targets of 44 dp side by side whose drawings stand 8 dp apart, in the same 132 dp and 96 dp the layout rule counts. The emulator's lane then showed the same rule from its other side (Gradle row 130): at a density of 1.2 the row's whole pixels came to one more than its place and the last control, the menu's button, lost 2 px. The level is now the one that gives way (`weight(1f, fill = false)` on a box of its own, finding 5): its bar may be a pixel or two narrower, the three targets keep their size |
| 3 | `tasks.md` T103, `contracts/pads-ui.md` §6.2, §7 | the plan's own wording | T103 names `PadsScreenContent` as the level menu's host, and the contract named `TembraToggle`s for M and S and a compact `Fader` that did not exist | The menu is held by the step field (`LevelMenu` wraps the field as a `TembraMenu`'s anchor): its place is a place of the field's geometry, and while the two forms cross each has a field of its own, so one host above them would have to know both. The contract says so now, and names `MuteSoloButton`, `FaderForm.Compact`, the two `levelInRow` rules and the sheet "<Sound> level" (amended in place) |
| 4 | `ui/pads/PadsLayout.kt`, the UI tests of T098 | constitution, test first | Two things were written before their tests: `PadsForm.Focus.levelInRow` (the layout rule had no case for it) and the composables of T099 to T102, whose UI cases in `PadsControlsTest`, `PadsSoundsTest` and `PadsMarksTest` followed them. The view model's cases, the plain gesture rules' and the step field's Level cases were written first and seen red (Gradle rows 112, 114) | `PadsLayoutTest.theFocusFormsSoundRowTakesTheLevelWhereTheNameKeeps88dpBesideIt` (316 dp and 315 dp, a phone of 360 dp and of 320 dp, the pads beside at 744 and at 440 dp) and the UI cases are there now and found five defects on their first run, three of them the tests' own; they were not seen red before their code, and that is said here rather than made up for |
| 5 | `ui/designsystem/Fader.kt` (feature 012's) | `compose-component-design`, modifier and layout: the caller's modifier goes on the component's root | The fader passes its `modifier` to the box inside `TembraTooltip`, not to the tooltip's own root, which takes one for this purpose (`TembraTooltip`'s KDoc). Parent data a caller gives (a `weight` in a row, an `align`) therefore never reaches the caller's layout. Found when the row's level was given `weight(1f, fill = false)` and the emulator showed it laid out at its full width (Gradle row 135) | Worked around where it bit: the level stands in a box of its own that carries the weight (`SoundControls`), and the size matrix passes (row 136). The fader is left as feature 012 made it: its two mixer callers pass only `fillMaxHeight()`, which reaches the inner box just as well, and moving the modifier would change the mixer's measuring for no gain there. Recorded for the design system's next change |
| 6 | `ui/pads/GridForm.kt` (Phase 5's) | `compose-performance`, layout: a layout that reports a size outside its constraints is coerced into them and centred | The rows' `Layout` takes the column's whole height by its weight but reported only the rows' own height. In a window taller than eight rows of 64 dp need, Compose centred the rows in what was left, so on the emulator's maximised window they stood 166 dp under the beat numbers that name their steps (the walk of §9). `aHeaderRowNumbersTheBeatsOverTheirFirstSteps` only asked that the header lie above the first row, which that gap also satisfies | The layout reports at least its minimum height and places the rows from its top; the spare height is below the rows. `PadsGridFormTest.inAWindowTallerThanEightRowsNeedTheRowsStandRightUnderTheHeader` (1 280 × 1 400 dp) failed first with 182 px (Gradle row 140) and passes on both platforms (rows 141, 142) |

### Checked, no finding

- **`KitPicker(kit, onKit, modifier, enabled)`** (`compose-component-design`). The root is the
  `TembraMenu`, whose box takes `modifier`, so a caller places the pill and the list follows it.
  The pill's text is the state's (`KitUi.name`), a semantic primitive: the four kits are the
  product's, not a caller's content, so no slot. Open or closed is the picker's own state, the
  lowest owner that needs it; the choice goes up as `DrumKit`, and choosing the kit the track
  has is the view model's to ignore (`PadsViewModelTest`).
- **`ModeSwitch`** (`compose-component-design`). The design system's segmented control with two
  fixed segments; the ids map to `PadsMode` through one exhaustive `when` without `else`
  (`kotlin-control-flow`), so a third mode would not compile until it has a segment.
- **`SwingStepper(percent, onSwing, onSwingEnd, modifier, enabled, interactionSource)`**
  (`compose-component-design`, `compose-state-and-effects`). `modifier` is on the root, which is
  the 44 dp target; the drawn field is inside it. The value is hoisted: the stepper holds no
  copy, reads the latest through `rememberUpdatedState` inside its three `pointerInput(Unit)`
  blocks, and so never restarts a drag when the value it caused comes back. Its three ways in
  (drag, wheel, keys) all go through `offer` and `step`, and each gesture ends with exactly one
  `onSwingEnd`, which the cases count. The readout is drawn text with the tabular figures the
  transport uses; its width is a constant the controls row's rule reads (`SwingStepperWidth`),
  so the row never measures to decide what fits.
- **`SoundControls(sound, tint, levelInRow, …)`** (`compose-component-design`, Boolean shape
  flags). `levelInRow` is a flag and stays one: it is not a caller's taste but the layout
  rule's verdict (`PadsForm.Grid.levelInRow`, `PadsForm.Focus.levelInRow`), the two
  arrangements are the two the spec names (FR-033), and both hold the same control, which the
  component makes once and hands either to the row or, as `SoundMenu`'s `level` slot, to the
  menu's sheet. A slot for the level in the caller would move that one decision into two forms.
- **`SoundMenu(sound, modifier, enabled, level)`** (`compose-component-design`, optional
  content). What varies is a slot: with a `level` the menu lists "Level…" and its sheet shows
  that content; without, nothing. Fill and Clear join in US7; until then a menu with nothing to
  list is unavailable rather than a button that opens an empty list.
- **`LevelMenu(expanded, target, current, onLevel, onDismiss, modifier, anchor)`**
  (`compose-component-design`, `compose-state-and-effects`). Stateless: the field owns whether
  it is open and on which hit, the menu draws it. The anchor is a slot (the field), `modifier`
  goes to the root. `onLevel(null)` is Remove: one callback with the level or none, as
  `PadsCallbacks.onStepLevel` and `SetHit` have it, not a second callback for one row.
- **`PadsControlSheet`** (`compose-component-design`). The overflow's private sheet became one
  component with a title and a content slot when the sound's level needed the same sheet; the
  two callers differ only in their tags and titles.
- **`Fader`'s compact form** (`compose-component-design`). An enum (`FaderForm.Full`,
  `Compact`), not a Boolean: the contract names the form, a third is conceivable, and the two
  differ in drawing and in the drag's axis, not in content. `section` became optional because
  the mixer's drag section must not be claimed by a drum sound's level (its own section is
  Phase 12's); `enabled` joins the semantics (`disabled()`), the gestures and the drawing at
  once. The mixer's two callers pass none of the three and `FaderTest` passes unchanged.
- **`TembraMenu.rowTagPrefix`** (`compose-component-design`). The rows were tagged after the
  list; the journeys' anchors name them after the control (`pads.kit.studio`,
  `pads.sound.menu.kick.level`), so the prefix is a parameter that defaults to the list's tag
  and every other menu is as it was.
- **The step field's menu state** (`compose-state-and-effects`, `compose-performance`). Two
  values: the hit asked for last, kept after closing so the list fades out where it lay, and
  open or not. The function that opens it is keyed like the state, so the pointer's handling
  begins again when another bar comes on show. I suspected that this would cost a finger that
  is down its lift, wrote `aBarThatComesOnShowUnderAPressedFingerLeavesTheTapToItsLift`, and
  it passed with that keying (Gradle rows 125, 126): a stroke's state is `StepFieldGestures`'
  by pointer, not the coroutine's, so nothing is lost, and the press's pending long press is
  rightly dropped with the bar it was on. The case stays. The long press is one coroutine a
  pressed pointer, cancelled at the lift; nothing of the menu is read in the draw phase.
- **`StepFieldGestures` in two modes** (`kotlin-control-flow`). `release` computes what the
  step shows next in one `when (mode)` over the closed enum (Steps: a hit or none; Level: the
  next level, and nothing for an empty step); `move` leaves a Level stroke that passes the slop
  to whatever scrolls. `held` and `secondary` return the menu's target or null and change no
  hit, so the plain rules stay testable on the host (`StepFieldGesturesTest`).
- **The eight rows' controls** (`compose-performance`). `SoundControlsOf` reads a `SoundUi`,
  the track's tint, the layout's verdict and `editable`: nothing that changes while the beat
  plays, so a row's controls are skipped then. The compact fader measures its readout once a
  readout and draws from the draw phase as the full form does.
- **The view model's intents** (`kotlin-concurrency-and-flow`). `setSwing`, `setSoundGain`
  and their `…End` launch nothing: each is one session call on the caller's thread, the
  coalescing is the session's (one group a gesture, closed by `closeEditGroup`). The mode is
  view state outside the history, reset where the screen leaves and where another project
  opens (FR-039), and both resets have cases.

### The owner's to change

The compact fader's look (a flat bar lit from its start, a mark at 0 dB, the readout over it),
the swing stepper's (the readout as a field that is dragged) and M and S as a track header
draws them are my reading of contracts/pads-ui.md §4 and §7: the design export shows a "Kit"
pill, a "SWING 16%" readout and a decibel figure under a sound's name, and no fader. No
existing look was changed; these are new controls, and their look waits for the owner's word.

### Lanes after the fixes

The questions and their bounded answers are rows 112 to 145 of `screenshots/NOTES.md`; rows
133 on ran in a second `gradle-run` workflow after a restart of the Mac took the first.

- The view model's cases, the plain gesture rules' and the four cases of finding 1 were seen
  red first (rows 112, 114, 124); the tall window's case of finding 6 too (row 140). The
  composables of T099 to T102 and `Focus.levelInRow` were not (finding 4).
- On the iPhone 18 Pro simulator the Pads UI tests with the fader's pass (row 141), and the
  whole `checkIos` lane (row 145).
- On `Tembra_Desktop_API37` the whole UI module ran once (row 130: 2 382 tests, the one
  failure of finding 2's second half), then the Pads package after each fix (rows 137, 142:
  220 tests) and the app module (row 138: 57 tests), all passing.
- The JVM host lane passes without a warning (row 144).
- Quickstart §9 was walked on the emulator (NOTES.md, Phase 7). The Pixel 6 Pro's lane and
  walk and everything that is heard wait for the owner (T104's device half).


## Phase 8: longer patterns and variations, User Story 6 (T114, 2026-12-15)

Skills applied: `compose-animations` (the bar's page change), `compose-state-and-effects`
(`FollowBar`, the one state the playhead writes, and the menus' open state),
`compose-performance` (`BarChips` and the outline they draw from the telemetry),
`compose-component-design` (`PatternPicker`, `PatternLengthMenu`, `PlacementControl`,
`FollowControl`), `compose-ui-testing-patterns` (the new cases), `kotlin-control-flow` (the
scissors for either kind of clip).

### Files read

| Package | Files | Skill or rule |
|---|---|---|
| `shared/ui` `ui/pads` | `BarChips`, `BarPage`, `BarOnShow`, `FollowBar`, `StepFieldPresses`, `StepField` (the pointers it counts), `FocusForm`, `GridForm` (the page and the first-draw trace), `PadsScreenContent` (the chips' place, Follow) | `compose-animations`, `compose-state-and-effects`, `compose-performance` |
| `shared/ui` `ui/pads` | `PatternPicker`, `PatternToolbar`, `PatternLengthMenu`, `PlacementControl`, `PatternControls` (the three slots, `FollowControl`), `PatternControlsUi`, `PadsCopy`, `PadsScreen` (the wiring), `PadsViewModel` (the six intents) | `compose-component-design`, `compose-state-and-effects` |
| `shared/ui` `ui/timeline` | `ClipMenu` (`PatternClipMenu`), `PatternClipNode`, `TrackLane`, `TrackRow`, `TimelineToolbar`, `TimelineCallbacks`, `TimelineScreen`, `TimelineScreenContent`, `TimelineViewModel` (`duplicateClip`, `split`, `canSplit`) | `kotlin-control-flow`, `compose-component-design` |
| `shared/ui` `uiTest`, `commonTest` | `PadsBarsTest`, `PatternPickerTest` (new), the new cases of `PadsControlsTest`, `TimelinePatternClipTest`, `TimelineScreenTest`, `PadsViewModelTest` and `TimelineViewModelDrumsTest`; `PadsProbes` (the unmerged tree); `PadsSizeMatrixTest` (unchanged, and it found finding 1) | `compose-ui-testing-patterns` |

### Findings

| # | File | Skill, rule | Found | Done |
|---|---|---|---|---|
| 1 | `ui/pads/BarPage.kt` | `compose-animations` with `compose-performance`, layout: a clip is a layer's and cuts what lies past the node | The page clipped itself with `clipToBounds()` so that a page sliding in or out is cut at the field's sides. The focus form gives the field the height left above its foot, and where the form's measures round (the largest font, a host that lowers the density) the last line of steps reaches one pixel past it; the layer's clip cut that pixel off, which `PadsSizeMatrixTest` reported as "pads.step.kick.12 is cut" (Gradle row 150). Before the page the overhang was drawn and nothing noticed it | The page is cut in the draw phase at its two sides only (`clipSideways`, a `clipRect` in `drawWithContent`), the one direction a page moves, so the steps are drawn and reported whole as before. The size matrix passes again (row 152) |
| 2 | `ui/pads/FocusForm.kt`, `ui/pads/GridForm.kt` | contracts/perf-instrumentation.md (`pads.open` is two slices) | `traceFirstDraw(PerfSection.PADS_OPEN)` stood on the step field, and each bar's page is a field of its own: every bar turned, by a chip or by Follow, would have added a third slice to `pads.open` in a journey | The trace stands on the page's root, which stays while the bars come and go; its first draw is the field's first draw, so `pads.open` keeps its two slices |
| 3 | `ui/pads/FollowBar.kt` | `compose-state-and-effects` with the design system's rule for frame loops (`rememberFrameTick`) | Follow's loop asked for frames by itself whatever the content was; the frame tick holds still inside content drawn ahead (`LocalFrameTicksPaused`) so that it asks the window for no frame of its own | Follow reads the same local and is a key of its effect. Pads is not drawn ahead today, so this changes nothing on show; it keeps the two frame readers alike |
| 4 | `uiTest/pads/PatternPickerTest.kt`, `PadsControlsTest.kt`, `PadsBarsTest.kt`, `PadsProbes.kt` | `compose-ui-testing-patterns`, semantics first | Three of the five failures of row 150 were the tests': a ruler pill shows its text but says only its name to assistive technology, so `assertTextEquals` on the picker and the length pill found no text; a chip is one merged node (`selectable`), so its drawn surface's tag is in the unmerged tree | The pills are checked by their names ("Pattern: Pattern 1", "Pattern length, 4 bars"), which carry the same words; `colorIn` and `outlinedIn` take `useUnmergedTree`, and the chip's case passes it |
| 5 | T107, T108 to T112 | constitution, test first | The view model's cases of T106 were seen red first (row 146) and green after (rows 148, 149). The UI cases of T107 and Timeline's view-model cases were written before their code but first run after it (rows 149, 150); the four cases added last to T106 (the project's limit, an undo that turns the bar, hits a signature hides, the three rejection sentences) cover what earlier phases built and passed on their first run (row 151) | Said here rather than made up for. The UI cases' first run found five defects, one of them the product's (finding 1) |

### Checked, no finding

- **`BarChips(bars, barOnShow, onBar, timing, playing, telemetry, modifier)`**
  (`compose-performance`, deferred reads). Composition reads the bars, the bar on show and
  whether the project plays; the frame tick's value and the telemetry are read in each chip's
  `drawBehind` only, through one `TransportSnapshot` the chips share on the main thread, so a
  moving playhead invalidates the chips' draw and nothing else. `PadsBarsTest` proves the
  outline moves from the scripted telemetry in the frames that draw it; that nothing
  recomposes for it is held by this reading (no state is written per frame anywhere in the
  chips), as for the step field's outline. Each chip is a tab with its selected state, named
  "Bar N", 44 dp high with the 32 dp chip drawn in its middle (FR-065), a focus ring and the
  hand pointer as the design system's chips have.
- **`FollowBar`** (`compose-state-and-effects`, side effects). The only place where the
  playhead writes state: the bar on show decides which steps are composed, which chip is
  selected and what a screen reader names, so it is written once a bar, by an effect keyed on
  what starts and stops it (Follow, playing, the telemetry, the presses' holder), never from a
  frame being drawn. The timing, the bar on show and `onBar` are read through
  `rememberUpdatedState`, so a new pattern or a chip chosen does not restart the loop; the
  loop starts from the bar on show, so a bar chosen while Follow is on stays until the next
  bar sounds, and turning Follow on shows the sounding bar at once (`PadsBarsTest`).
  `StepFieldPresses` is no snapshot state on purpose: it is written by the fields' pointer
  handling and read once a frame by the loop, both on the main thread, and nothing is drawn or
  composed from it; each field gives its pointers back when they lift and in a `finally` when
  its handling ends, so a page or a form that leaves while a finger is down never leaves
  Follow waiting.
- **`BarPage`** (`compose-animations`, content swap). `AnimatedContent` keyed by the bar alone
  (`contentKey = { it.bar }`) over `BarOnShow(bar, steps)`, and each page is drawn from the
  target its lambda receives, so the leaving bar keeps its own steps while it goes and a hit
  added to the bar on show changes its page in place without a transition. The new bar comes
  in from the side it lies on with a fade, 300 ms with the standard easing (the motion tokens);
  under reduce motion `EnterTransition.None togetherWith ExitTransition.None` (FR-068). No size
  transform: both pages fill the field's place. The pads, the sound's row, the controls and the
  chips are outside the page and stay still.
- **`PatternPicker(label, groups, onSelect, onAdd, onDuplicate, modifier, editable)`**
  (`compose-component-design`). `modifier` goes to the `TembraMenu`'s root, so the caller places
  the pill and the list follows it. The label and the groups are the state's; the rows are the
  product's (a pattern, a heading that cannot be chosen, the two actions), so no slot. Open or
  closed is the picker's own; a pattern can be shown while a take runs, so the open state is not
  keyed on `editable`, and only the two actions are unavailable then (`PatternPickerTest`).
- **`PatternLengthMenu`** (`compose-state-and-effects`, local state). The open state is
  `remember(enabled)`, as Phase 7's finding 1 made the kit picker's: a menu a take closed does
  not open again by itself when the take ends. Choosing the length the pattern has asks for
  nothing.
- **`PlacementControl`** and **`FollowControl`** (`compose-component-design`). The buttons are the
  transport's 44 dp buttons with the names "Shorter by one bar" and "Longer by one bar"; each is
  unavailable at its limit (`PlacementUi.canShorten`, `canLengthen`) and both while nothing can
  be edited; the readout stays. Follow is the design system's switch named "Follow", with the
  word beside it as its label, cleared from the semantics so it is not a second control. Under
  600 dp the length and the placement open a sheet from the overflow and Follow is a switch's
  entry that acts at once, in FR-029's order (`PadsControlsTest`).
- **`TimelineViewModel.split`, `canSplit`, `duplicateClip`** (`kotlin-control-flow`). The
  scissors' availability is one subjectless `when` over the two kinds of selected clip with a
  `false` fallback for no clip; an audio clip keeps its rule (the playhead on the grid, 10 ms
  from each edge), a pattern clip needs the playhead inside it and a bar line inside it, and
  the cut goes to the editor at the raw playhead, which finds the bar line nearest it. A
  duplicate selects the copy; a refusal keeps the selection and says why in Timeline's
  sentence (`TimelineViewModelDrumsTest`).

### The owner's to change

The bar chips' look (56 dp wide, 32 dp drawn in a 44 dp target, the selected one in the kit
pill's fill, the sounding one outlined in the playhead's colour), the placement's "−" and "+"
and the word "Follow" beside its switch are my reading of contracts/pads-ui.md §4 and §9. No
existing look was changed; these are new controls, and their look waits for the owner's word.

### Lanes after the fixes

The questions and their bounded answers are rows 146 to 157 of `screenshots/NOTES.md`.

- The view model's cases were seen red first (row 146); the UI cases and Timeline's
  view-model cases were not (finding 5).
- On the iPhone 18 Pro simulator the Pads UI tests with Timeline's pattern clip and screen
  tests pass (row 152: 310 tests), and the whole `checkIos` lane (row 157: 3 665 tests).
- On `Tembra_Desktop_API37` the Pads package (row 153: 250 tests) and Timeline's two classes
  (row 154: 60 tests) pass.
- The JVM host lane passes without a warning (row 156).
- Quickstart §10 was walked on the emulator (NOTES.md, Phase 8). The Pixel 6 Pro's lane and
  walk wait for the owner (T113's device half).

## Phase 9: start from a beat, and the quick tools, User Story 7 (T121, 2026-12-15)

Skills applied: `kotlin-api-design` (`Beat`, `BeatPresets`), `kotlin-control-flow` (the sound
menu's rows, the snackbar's action), `compose-component-design` (`BeatsMenu`, `SoundMenu`,
`ClearPatternButton`, the control slot's new `enabled`), `compose-state-and-effects` (the sound
menu's two pages), `compose-performance` (what the state derives per change),
`compose-ui-testing-patterns` (the new cases).

### Files read

| Package | Files | Skill or rule |
|---|---|---|
| `shared/core` `core/drums` | `Beat` (new), `BeatPresets` (new), `BeatPresetsTest` (new) | `kotlin-api-design`, test first |
| `shared/ui` `ui/pads` | `PadsViewModel` (the four intents, `edit`, `messageAction`, `beats`), `PadsCallbacks` (Fill's KDoc), `PadsCopy` (the beat names removed), `PadsScreen` (the wiring) | `kotlin-control-flow`, `kotlin-concurrency-and-flow` (no new coroutine) |
| `shared/ui` `ui/pads` | `BeatsMenu` (new), `ClearPatternButton` (new), `SoundMenu`, `SoundControls`, `PadsScreenContent` (Fill and Clear passed down), `PatternControls` (two slots, the control's tag, Loop's width), `PatternControlsUi`, `PadsControlSlot`, `PadsOverflowMenu`, `PadsTestTags` | `compose-component-design`, `compose-state-and-effects`, `compose-performance` |
| `shared/ui` `uiTest`, `commonTest` | `PadsToolsTest` (new), the new cases of `PadsControlsTest`, `PadsViewModelTest` and `ShellPadsTest`; `PadsSoundsTest` (the grid row's menu now available) | `compose-ui-testing-patterns` |

### Findings

| # | File | Skill, rule | Found | Done |
|---|---|---|---|---|
| 1 | `ui/pads/PadsViewModel.kt` | `kotlin-control-flow` (a result that hides a case), spec FR-013 | `edit` returned true for every edit the session answered without a reason, and the session answers a drum edit during a take that way without making it. So `clearPattern` announced "Pattern cleared" for a clear that was not made, and `addPattern` and `duplicatePattern` put a clip that was never made on show and selected it for Timeline. Found by the take case (NOTES rows 159, 160) | `edit` answers a drum edit while the session captures as not made, before asking the session; the case covers the beat, Fill, Clear, Clear pattern, Add pattern and Duplicate |
| 2 | `ui/pads/PatternControls.kt` | `compose-component-design`, a slot's declared width is its contract with the row's rule | Loop declared 64 dp (a 20 dp glyph and a 44 dp switch) and is 68 dp: the switch's target is the design system's 48 dp. The row's rule counted it 4 dp short in medium windows. Found by the new case that measures every control against the width it declares (row 163); the earlier check stopped at the first offender, now it lists them all | Loop declares 72 dp (the 48 dp target and room for whole-pixel rounding); the medium windows' splits stay as T075 has them, and every other control fits its width |
| 3 | `core/drums/BeatPresets.kt`, `ui/pads/PadsViewModel.kt` | `compose-performance` (work per state change) | `forSignature` filtered the thirteen beats and the view model mapped them to `BeatUi` on every state the screen derives, a playhead-free but frequent path (every hit, every gain step) | Each signature's list is made once in `BeatPresets` and its entries once in the view model's companion; `PatternControlsUi` then compares the same list, so the slots are not made again for it |
| 4 | `ui/pads/PadsControlSlot.kt`, `PadsOverflowMenu.kt` | `compose-component-design`, an action's entry follows its control | Clear pattern's overflow entry was available while a take runs and did nothing, where the row's button is unavailable | The slot carries `enabled` for an action's entry, which the menu row shows; `PadsToolsTest` holds it |

### Checked, no finding

- **`Beat(name, signature, bars, rows)`** (`kotlin-api-design`). A beat is data in the document's
  own row notation (`.`, `s`, `n`, `a`, one string per bar), so the thirteen read as written and
  `asPattern()`, a member, is the one way to a `Pattern`. The `init` refuses what no pattern of
  the signature could hold (a third bar, a row longer than the bar, a symbol that is no level, a
  beat without a hit), so a bad beat fails when `BeatPresets` is first touched and in
  `BeatPresetsTest`, never on a user's tap. `BeatPresets` is an `object` with `all` and
  `forSignature`: no service, no factory; the private `beat()` reads the bars from the rows so
  a row list and its count cannot disagree.
- **The beats' content.** Each is my own pattern for its style; none is taken from another
  product. `BeatPresetsTest` holds the names, the counts per signature, that they differ, that
  `asPattern` keeps every level, and the refusals; a script checked that no closed and open hat
  share a step (FR-047's choke would cut them).
- **`SoundMenu(sound, onFill, onClear, modifier, enabled, level)`** (`compose-component-design`,
  `compose-state-and-effects`). The two required callbacks come first, the modifier at the root,
  the level as a trailing slot as before. Fill's choices are a second page of the same menu: the
  menu reports a row after closing itself, so "Fill" opens it again on the choices, in one
  event, and closing resets the page, so it always opens on its entries. The page's state is
  keyed like the sheet's (the sound and `enabled`). Its `when` over the row id keeps `else`,
  since the id is an open string; the three counts are a map, so no count but 1, 2 or 4 is
  asked for. The menu is now always available while editable: it always lists Fill and Clear.
- **`BeatsMenu(beats, onBeat, modifier, enabled)`** and **`ClearPatternButton(onClear,
  modifier, enabled)`**. Both reuse the row's `RulerPill`; the menu's rows are `pads.beats.<n>`
  as the journeys' anchors name them, no row is checked (a beat is a starting point), and with
  no beat to list the pill is unavailable. Clear pattern asks nothing: FR-060's undo is the
  snackbar's, whose "Undo" the view model's `messageAction` takes back with one `undo`.
- **`PatternControlsUi`** gains `beats` (an `ImmutableList` of an `@Immutable` data class), so
  the slots are made again only when the signature's beats change.
- **The view model's intents** use `SetPattern`, which never coalesces, so each is one undo
  step; Fill takes only the menu's counts; Clear and Clear pattern make no step for nothing to
  clear (a sound without hits, a pattern without hits), and Clear pattern then says nothing.
  A one-bar beat chosen on bar 2 shows bar 1, as a shorter length does.
- **The tests** (`compose-ui-testing-patterns`). `PadsToolsTest` drives the plain sequencer
  with recorded callbacks and asserts by tags, texts and names; the snackbar and its Undo are
  held end to end in `ShellPadsTest` with the real view model and session, reaching Clear
  pattern wherever the test window's class puts it; the row's widths are measured on both
  platforms.

### The owner's to change

Beats and Clear pattern are drawn as the row's pills, like the kit and the length: the Stitch
screens show neither. The design system's menus stop at 360 dp, so Beats' eighth row ("Ballad")
is reached by a scroll; raising that height would change every menu's look and is the owner's
call. The thirteen beats are for the owner to hear.

### Lanes after the fixes

The questions and their bounded answers are rows 158 to 169 of `screenshots/NOTES.md`.

- The beats' and the view model's cases were seen red first (row 158) and the take case again
  for finding 1 (row 160); green after (row 161). The UI cases were written before their code
  and first run after it (rows 163, 164); that run found finding 2 and one defect of a test's
  own (the shell case looked in the overflow of a window that had none). Finding 4 was found in
  this review.
- On the iPhone 18 Pro simulator the Pads UI tests and the shell's Pads cases pass (row 164:
  277 tests), and the whole `checkIos` lane (row 169: 3 693 tests).
- On `Tembra_Desktop_API37` the Pads package (row 165: 271 tests) and the shell's Pads cases
  (row 166: 6 tests) pass.
- The JVM host lane passes without a warning (row 168).
- Quickstart §11 was walked on the emulator (NOTES.md, Phase 9). The Pixel 6 Pro's lane, walk
  and SC-002's timed entry wait for the owner (T120's device half).

## Phase 10: pointer, keyboard, screen reader, every window, User Story 8 (T131, 2026-12-15)

Skills applied: `compose-focus-navigation` (the step field as one stop, its cursor and ring, the
root's key handling, focus across a change of bar and form), `compose-ui-testing-patterns` (the
four new test classes and the additions), `kotlin-control-flow` (the dispatcher's and the
targets' branches), `compose-performance` (what the field's keyboard part costs a paint),
`compose-animations` (no pulse under reduce motion).

### Files read

| Package | Files | Skill or rule |
|---|---|---|
| `shared/ui` `ui/shortcuts` | `ShortcutScope` (`Pads`), `ShortcutAction` (the Pads keys, the pattern clip's four), `ShortcutCopy`, `ShortcutCatalogue`, `KeyChord` (`[` and `]` by their keys), `ShortcutDispatcher`, `ShortcutTargets`, `PadsShortcuts` (new), `TimelineShortcuts`, `NestedTimelineShortcuts` | `kotlin-control-flow`, `kotlin-api-design` |
| `shared/ui` `ui/timeline` | `TimelineKeyHandling` (Enter, `]`, `[` moved behind the catalogue, Ctrl/⌘+D added), `components/PatternClipNode` (the five actions), `components/TrackLane`, `components/TrackRow`, `TimelineCopy` | `compose-focus-navigation`, spec FR-067 |
| `shared/ui` `ui/pads` | `StepField` (focus, keys, ring, no pulse under reduce motion), `StepFieldKeys` (new), `PadsRootKeys` (new), `PadsKeyHandling` (new), `PadsScreenContent`, `FocusForm`, `GridForm`, `SoundPad` (no pulse under reduce motion), `PadsCallbacks`, `PadsScreen`, `PadsViewModel` (the cursor's intents) | `compose-focus-navigation`, `compose-performance`, `compose-animations` |
| `iosApp` | `ShortcutCommands.swift` (the menu bar's slots), `TembraDesktopTests/KeyboardTests.swift` (⌘4) | contract keyboard-shortcuts.md rule 5 |
| tests | `PadsKeyboardTest`, `PadsSemanticsTest`, `PadsPointerTest`, `PadsReduceMotionTest` (new); the additions to `ShortcutCatalogueTest`, `PadsViewModelTest`, `ShellPadsTest`, `TimelinePatternClipTest`, `RecordingTargets` | `compose-ui-testing-patterns` |

### Findings

| # | File | Skill, rule | Found | Done |
|---|---|---|---|---|
| 1 | `ui/pads/StepField.kt` | `compose-performance` (work per recomposition) | The field's keyboard part (`focusIdentity`, `onFocusChanged`, `focusable`, `onKeyEvent`) was built with new lambdas on every recomposition, and a paint recomposes the field once for each step it changes, so every step of a stroke updated four modifier nodes for nothing | Kept with `remember(keys, platform)`; the focus is a `MutableState` read only in the draw, so the ring follows the focus without a recomposition |
| 2 | `uiTest/pads/PadsPointerTest.kt` | `compose-ui-testing-patterns` (drive the input the user drives, where it can land) | The hover cases moved the mouse away through `onRoot()`, which fails as soon as a tooltip is shown: a tooltip is a second root (red run, row 174) | The mouse leaves through the control (`exit()`), and the case now also holds that the tooltip goes with it |
| 3 | `uiTest/navigation/ShellPadsTest.kt` | `compose-ui-testing-patterns` (the smallest seam that proves the behaviour) | The digit walk reached the Tuner, whose view model the test graph does not build (it needs the microphone) | The walk is 4, 5, 4, 1 (Pads from the Timeline, Projects from Pads and back); the six chords are the catalogue test's, ⌘4 on iPad `KeyboardTests`' |
| 4 | `ui/pads/GridForm.kt` | `compose-component-design` (a layout's size follows the space it is given), found on `Tembra_Desktop_API34` | In a window with room for the eight rows they still scrolled by one pixel where the density is not a whole number: the form counts the rows' height in dp, the column's other parts round to pixels, and the rows' height rounded a pixel past the column (row 180), enough for the scrollbar's range | When the form says the rows fit, the field's height stops at the column's |
| 5 | `uiTest/pads/PadsProbes.kt` (`outlinedIn`) | `compose-ui-testing-patterns` (a probe holds what the user sees at every density it runs at) | The probe read two single pixels at the outline's middle. The Android 14 desktop's test window holds the wide boxes at 0.749 px a dp, where the 2 dp outline and ring are 1.5 px, and in the grid form, whose rows lie at fractional pixels, such a stroke covers no pixel row whole: two cases failed with the outline drawn | It reads every row the stroke can touch and, only for a stroke under two pixels, widens its tolerance by the share a half-covered row leaves (0.46 at this density, every unoutlined colour near a step's top lying at least 0.64 away) |
| 6 | `uiTest/pads/PadsKeyboardTest.kt` | `compose-focus-navigation` (Android's default handling of a key nobody takes) | "The field takes no other key" ended by asserting that the field kept the focus, but its box declined the keys the field passed, and on Android a key nobody takes moves the focus by default: Shift+Left searches to the left, Escape leaves the group | The case's box takes what it records, as the shell's shortcut layer would; the Tab cases keep the platform's handling |
| 7 | `ui/timeline/components/PatternClipNode.kt` | `compose-focus-navigation` (a focused control's own key handling comes first), spec FR-018, found in the §12 walk on `Tembra_Desktop_API34` | Tab reaches a pattern clip, and Enter is then the clip's click. The click told a second tap from a first by the presses before it, so a key's click was always a first: Enter on the focused, selected clip selected it again and never opened it, while the catalogue's Enter only acts when nothing focused takes the key | A key that clicks (Enter, NumPad Enter, D-pad centre) marks its click on the way down; a key's click opens the selected clip while it can be edited and otherwise selects. Red on the iPhone simulator, then green (rows 188, 189); the Android lane runs no key case (no keyboard input mode) |

### Checked, no finding

- **The step field as one stop** (`compose-focus-navigation`). The field's layout node carries
  one `focusable()`; its steps are semantics nodes without focus, so Tab enters and leaves the
  field in one press (held by the Tab walk, which also holds the order toolbar, controls, sounds,
  field, chips, transport bar). The keys are the catalogue's Pads scope, matched in one
  `onKeyEvent` after the focus target and dispatched to `StepFieldKeys`; a key the scope does
  not list, and L, M and O, which the field's target declines, go on. Each edit asks for
  nothing while nothing is editable and still takes its key, as a tap does nothing then.
- **The cursor.** It is the view model's own state (`Local.cursor`), never saved; the intents
  read that state, not the published one, so keys pressed faster than a frame each count, and
  the state holds it inside a bar a new signature shortened. The ring is the design system's
  colour and width, drawn on the selected sound's row at the cursor's step only while the field
  has focus: the focus is read in the draw.
- **Focus across a change of bar and of form.** The field is the focus memory's `pads.steps`
  (`focusIdentity`) under the root's `focusRestoringRoot`, the mechanism the Timeline uses, so
  the field of the bar or form that comes takes the focus back when the one that had it leaves.
  Held by the Page Up/Down and the form-change cases.
- **The root** (`padsKeyHandling`). It requests the focus once from a `LaunchedEffect` keyed by
  its requester, draws nothing for it, and offers what reaches it to the Pads scope (L, M, O on
  the selected sound) and then to the Timeline's through `NestedTimelineShortcuts` (Space,
  Home, undo, redo); while the shell's text input report says a text field has focus it acts on
  nothing. It is a composable modifier factory, as `nestedTimelineKeyHandling` of feature 013
  is, because it registers the targets for the iPad's menu commands while the screen is
  composed; the key handling itself is the `onKeyEvent` node.
- **The Timeline's pattern clip keys.** Enter, `]` and `[` now go through the catalogue like
  every other key, and Ctrl/⌘+D joins them; each declines without a selected pattern clip or
  while a count-in or a take runs, so Enter still reaches a focused control. `[` and `]` are
  matched by the character typed, as 011's rule has every character chord, with their keys as
  the fallback when a modifier leaves no character. ⌘D is the iPad menu's, whose Timeline menu
  appears for it (the three Undo/Redo chords stay in the Edit menu).
- **`kotlin-control-flow`.** The dispatcher's `when` over `ShortcutAction` stays exhaustive
  without `else`; the recording targets' `when` over `HitLevel?` names `null`. `PadsRootKeys`
  returns early for the states without a pattern (one `as?` per key), which is the skill's
  early return of a state the main path does not handle.
- **Semantics** (T128). The step switches, their four actions, the pad, the level, the chips,
  the mode, Loop, Follow, the kit, the swing and the overview were built in Phases 5 to 9:
  `PadsSemanticsTest` passed on its first run and now holds them, and that the playhead changes
  nothing in the tree. The pattern clip's five actions are new and offered only while it can be
  edited; "Longer" and "Shorter" select the clip first, as the handle does.
- **Reduce motion** (`compose-animations`). The field's hits and the pads pulse no more; the
  sounding step keeps its outline, and the pad asks for no frame tick, which only its pulse
  needs. The bar's and the form's changes were instant under reduce motion already; the new
  test holds each case against the motion it would otherwise show.
- **Shift+Left and Escape on Android.** The field takes neither, so a screen's ancestors may; where
  nothing does, Android moves the focus as it does for every component (the Timeline's lanes too).
  That is the platform's handling, not a key of the field, and the contract asks no more.
- **The tests** (`compose-ui-testing-patterns`). Keys are pressed on the focused field or root
  and the focus is asserted by semantics; pixels are read only for the ring and for the hover
  states; the plain content is driven with recorded callbacks, and the cursor's behaviour is
  the view model's test.

### The owner's to change

- T122 names "the tempo dialog's text field": the tempo dialog has a dial, steppers, a slider
  and Tap, and no text field, and Pads holds no other. The case holds the rule through the
  shell's text input report, which every text field of the app reports through.
- Escape does not close the metronome sheet, on Pads or on the Timeline: the sheet registers
  with the overlay stack, but its window takes the key first (feature 011, contract rule 4).
  This predates the drum sequencer and is left for the owner to schedule.
- The iPad's menu bar gains a "Timeline" menu holding "Duplicate ⌘D".

## Phase 11: stays in time and stays smooth, User Story 9 (T144, 2026-12-15)

Skills applied: `kotlin-concurrency-and-flow` (the watcher of the intervals that end at the
engine's word: its scope, its cancellation and its absence outside measurement builds; the load
project's seeder), `kotlin-api-design` (the load project's surface, the watcher's interval seam),
`kotlin-control-flow` (the watcher's choice of section), `compose-ui-testing-patterns` does not
apply: this phase adds no Compose code.

### Files read

| Package | Files | Skill or rule |
|---|---|---|
| `shared/ui` `ui/session` | `DrumsAckWatcher` (new), `DrumsEngineSync` (the watcher's two hooks, its close at `unbind`), `ProjectSession` (the watcher made only when `PerfBuild.PERF_ENABLED`) | `kotlin-concurrency-and-flow`, `kotlin-control-flow` |
| `shared/ui` `ui/projects` | `PadsLoadProject`, `PadsLoadProjectRequest`, `PadsLoadProjectSeeder` (new); `di/AppBindings`, `di/AppGraph`, `App` | `kotlin-concurrency-and-flow`, `kotlin-api-design` |
| platforms | `MainActivity.kt` (`tembra.pads.load`), `MainViewController.kt`, `ContentView.swift` (`--tembra-pads-load=`) | contract document-and-session.md §6 |
| measurement | `PadsJourney.kt`, `PadsJourneyBenchmark.kt`, `PerfMetrics.kt`; `PadsJourney.swift`, `PadsPerfTests.swift`, `PadsHealthPass.swift`, `Metrics.swift` | contract perf-instrumentation.md |
| engine tests | `drum_timing_test.cpp` (the only emitter of `engine.patternRender`) | Principle I, contract skills-and-audit.md §C |
| tests | `DrumsAckWatcherTest`, `PadsLoadProjectTest`, `PadsLoadProjectSeederTest`, `PadsLoadProjectRequestTest` (new) | tests first |

### Findings

| # | File | Skill, rule | Found | Done |
|---|---|---|---|---|
| 1 | `commonTest` `ui/projects/PadsLoadProjectTest.kt` | tests first (a test holds what the code promises, not an accident of one run) | The first case compared the eight kept tracks of two separate builds by id, and each build draws its own ids: red for a fault of the test (row 194) | The tracks are compared by what they hold: names, the clips' assets and places, the racks' types and settings (row 195) |
| 2 | `ui/projects/PadsLoadProject.kt` | `kotlin-api-design` (the smallest public surface that serves the callers) | `withDrums` and `full` were public, and the only caller of either is `build`, which the seeder and the tests use | Both are private; `build`, the id, the name and the constants the tests and the seeder read stay public |

### Checked, no finding

- **The watcher's owner and lifetime** (`kotlin-concurrency-and-flow`). It owns no scope: each
  interval is one launch in the session's scope (the graph's `session` scope, the app's life), at
  one named site, `watchDrumsAck`. A launch ends at the engine's answer, at its two-second bound
  (`withTimeoutOrNull`), or at `close`, which `DrumsEngineSync.unbind` calls when the transport
  goes, so no poll outlives the transport it waits on. The interval's end is in
  `PerfTrace.animation`'s `finally`, so a cancelled poll ends its interval too. The test holds all
  three ends on virtual time.
- **Where it runs.** The launch is undispatched up to its first wait, so the interval opens on the
  caller's thread at the call, as the contract says ("opened at the call"); from then on the 1 ms
  poll runs on the session's I/O dispatcher, never the main thread. The map of open intervals is
  touched on the caller's thread only; `Job.isActive`, read there, is safe from any thread. Each
  poll reads into a snapshot of its own; the caller's reading before a tap has its own too.
- **One interval of a section at a time.** Android pairs an async section's begin and end by name
  and one cookie, so a second tap before the first is served opens nothing rather than a second
  interval of the same name: the measure is of the taps that were measured, not of every tap.
- **Absent outside measurement builds.** The session makes the watcher only when
  `PerfBuild.PERF_ENABLED`, a compile-time constant, and passes null otherwise; the sync's two
  hooks are `acks?.…`. With the constant false the session never calls `readDrums` (the test reads
  the fake's count after a tap, a kit, a step while playing and a pause: zero).
- **The choice of section** (`kotlin-control-flow`). `tableSent` classifies the edit with one
  `when`: `SetKit`, then `SetHit` and `PaintHit` (measured while playing only), and an `else` that
  is the open rest of the table's edits, which the contract does not measure; the sealed
  `ProjectEdit` has about forty members, and naming them all here would say nothing more.
- **The interval seam** (`kotlin-api-design`). `PerfTrace.sinkForTest` is internal to the engine
  module, so the watcher takes its interval as a suspending function parameter defaulting to
  `PerfTrace.animation`; the tests pass a recorder. No production caller passes another.
- **The seeder** mirrors feature 013's: one launch named `seedPadsLoadProject` on the session's
  scope, after the startup; cancellation is rethrown, any other failure clears the job so a debug
  build may ask again; a built project long enough is kept. Nothing runs without a seed call.
- **The pattern render's cost.** No trace call was added to the real-time sources; the poisoned
  list already holds the scheduler, the voices and the renderer, and `engine.patternRender` has
  one emitter, the host test (`evidence/pattern-render.md`: one track 0.31 % of a block, four
  1.00 %).
- **The journeys** keep to the contract's fourteen steps on both platforms. The Android paint is
  one stroke through every step's centre; the iOS one, without a gesture through more than two
  points, one stroke per line of steps. Each journey says in the log when it leaves a step out
  (the handle off screen, the copy off screen) rather than failing a round for it; the required
  sections do not depend on either. A failed iOS pass's drum track is removed after its class
  through the track's menu, so the classes that follow play the demo as it was.

## Final review of the whole diff (T163, 2026-12-15)

Scope: every file under `app/` that differs from `origin/main` or is new (510 files; local `main` is behind
`origin/main`, so the diff against it would bring in Crashlytics and the pipeline's own commits). The phase sections
above read most of them. This section reads the 46 Kotlin main sources that no phase section names, the files changed
after the Phase 11 review (the pads journeys on both platforms, the screenshot matrices, `PadsLoadProject`), and the
Compose compiler report, which `contracts/skills-and-audit.md` §B.6 makes the evidence for `compose-performance`.
Engine C++ is held by the thread audit (`evidence/thread-audit.md`, §C), whose one code finding is fixed here too.

### Files read

| Package | Files | Skill or rule |
|---|---|---|
| `shared/core` `core/project` | the nine new edits (`AddDrumTrack`, `AddPatternClip`, `DuplicatePatternClip`, `SetPatternClipLength`, `SetPatternLength`, `SetSoundGain`, `SetSoundMuted`, `SetSoundSoloed`, `SetSwing`); `core/drums/StepGrid` (the report's finding) | `kotlin-api-design`; `compose-performance` |
| `shared/data` `data/projects` | `OkioProjectRepository`, `FakeProjectRepository`, `PadsViewState`, `SelectedSoundSerializer`, `ValidationFailure` | `kotlin-api-design`, `kotlin-control-flow`; data-model §7 |
| `shared/engine` `engine/perf` | `AudioHealth`, `AudioHealthPublisher`, `PerfCounter`, `PerfFamily` | `kotlin-api-design`, `kotlin-control-flow`; ABI rule 12 |
| `shared/ui` | `pads/StepCursor`, `PatternEntryUi`, `PatternGroupUi`; `timeline/TrackUi`, `PatternClipUi`, `ClipDragUi`, `HandleDrag`, `TimelineTestTags`; `tracksettings/TrackSettingsCallbacks`, `TrackSettingsUiState`, `TrackSettingsTestTags`; `mixer/StripUi`; `effects/RackController`; `navigation/TembraNavDisplay`; `session/ArrangementMapper`; `shortcuts/ShellKeyHandling`; `perf/PerfAnchors`, `EngineHealthJson`; `theme/TembraIcon`; `designsystem/PointerShapes` (common, Android, iOS); `projects/PadsLoadProject` | `kotlin-api-design`, `kotlin-control-flow`, `compose-performance`, `compose-state-and-effects`, `compose-focus-navigation`, `compose-ui-testing-patterns` |
| `perf-benchmarks` | `journeys/Anchors`, `PadsJourney`, `RecordingJourney`, `StressJourney`; `BaselineProfileGenerator`, `ProfileComparisonBenchmark`, `ScreenshotMatrix` | `compose-ui-testing-patterns`, `kotlin-control-flow`; perf-instrumentation.md |
| iOS measurement | `PadsJourney.swift`, `PadsPerfTests.swift`, `PadsHealthPass.swift`, `ScreenshotMatrix.swift` (the Pads states) | perf-instrumentation.md, pads-ui.md §11 |
| the report | `evidence/compose-report/` (73 composables and 147 classes of the feature's files) | `compose-performance` (stability and skippability) |

### Findings

| # | File | Skill, rule | Found | Done |
|---|---|---|---|---|
| 1 | `core/drums/StepGrid.kt` | `compose-performance` (stability: an unstable parameter is compared by instance) | `StepField`, `GridHeaderRow` and `PatternOverview` take `grid: StepGrid`, which the compiler infers unstable (`:shared:core` has no Compose compiler), so strong skipping compares it by instance; `StepGrid.of` built a new grid on every call and every Pads state built one, so `GridHeaderRow` recomposed on every state change (a toggled step) and the two others lost their skip whenever their other inputs were the same | `StepGrid.of` returns one instance per signature (the six `TimeSignature` entries); `StepGridTest.aSignatureAlwaysGivesTheSameGrid`, written first and failing first (rows 205, 206). Everything else in the report is explained in `compose-report/README.md` |
| 2 | `engine/perf/AudioHealth.kt`, `PerfCounter.kt` | `kotlin-api-design` (the seam states what callers can rely on), ABI rule 12 | `drumVoicesMax` was documented as the largest count "on one track"; the engine sums the voices over the drum tracks in one rendered block (`transport_renderer.cpp`), as the C header and the catalogue say | Both comments say "summed over the drum tracks, in one rendered block" |
| 3 | `ui/pads/StepCursor.kt` | `kotlin-api-design` (value classes: a single-field type distinction is a value class, not an `@Immutable` wrapper) | an `@Immutable data class` around one `Int`, with no `copy` or destructuring at any caller | `@JvmInline value class StepCursor(val step: Int)` |
| 4 | `ui/perf/PerfAnchors.kt`, `perf-benchmarks` `journeys/Anchors.kt` | `kotlin-api-design` (the surface says what callers can rely on), `compose-ui-testing-patterns` (an element is found by its tag) | `timelinePatternClip` was documented as counting from 0, but the first clip carries `TIMELINE_PATTERN_CLIP_FIRST` (`TimelineTestTags.patternClip(0)`), so `timeline.patternClip.0` names no node; the journeys use `…_FIRST` and index 1, so nothing failed | Both say the family counts from 1 and the first is `TIMELINE_PATTERN_CLIP_FIRST` |
| 5 | `ui/timeline/TimelineTestTags.kt` | `compose-ui-testing-patterns` (the tags are the tests' contract, pads-ui.md §9) | the feature's block was inserted inside feature 010's group, so 010's tags (meter, Record, the take, the stop dialog) sat under the 014 comment; the comment listed the pattern menu's rows without `duplicate` | The block moved after 010's group; the comment lists `edit`, `duplicate`, `split`, `delete` |
| 6 | `perf-benchmarks` `ScreenshotMatrix.kt` | `compose-ui-testing-patterns` (a run says why a state was not taken) | on a desktop window the matrix listed `timelineDrumCompact` as left out "(see the failures)" when nothing failed: the reason map had no entry for the two Timeline states | They read "a compact window, under 600 dp" and "an expanded window, 840 dp or more" |
| 7 | iOS `ScreenshotMatrix.swift` | pads-ui.md §11 (`padsGrid` on a wide window) | a 13-inch iPad held upright shows the focus form, and the test never turned it, so `padsGrid` was never taken on iOS | A tablet is turned sideways for it, relaunched in landscape as the phone's sideways state is; the iPad Pro 13-inch run took it (NOTES, Phase 12) |
| 8 | engine `timeline/disk_streamer.cpp` (thread audit F3) | Principle I and §C (host threads: the bounds of the ABI table) | `tembra_transport_set_repeat` woke the streamer by taking its work mutex, which a pass holds through its decoding, so the main thread could wait a whole pass while holding the command mutex | `wake` stores an atomic flag and notifies without the mutex; `disk_streamer_test` "wake never waits for a pass in progress", written first and failing first (rows 208, 209); details in `thread-audit.md` |

### Checked, no finding

- **The nine new edits** (`kotlin-api-design`): one `data class … : DrumEdit` per file; fields and
  types as data-model §1.9 has them (`gainDb: Float`, so the editor can refuse
  `SoundGainOutOfRange` where `GainDb`'s `init` would throw); new ids as `IdGenerator` defaults, as
  `AddTrack` and `SplitClip` take theirs; each has its branch in `ProjectEditor.apply`; the KDoc
  says what the editor does (a duplicate keeps offset and name, is shortened to the room and is
  refused under one bar).
- **The repositories' duplicate** (`kotlin-api-design`): pattern clip ids are made anew beside the
  audio clips'; nothing else in `Drums` or `PatternClip` names a clip id; a copied `view.json`
  whose `pads.pattern` names an old id is ignored by data-model §7.
- **`PadsViewState`, `SelectedSoundSerializer`, `ValidationFailure`**: fields, defaults and wire
  names as data-model §7; the serializer is internal with a descriptor name of its own and reads
  an unknown sound as Kick, so the rest of the view state survives; the seven new failures cite
  constants that exist, and no `when` over `ValidationFailure` needs a branch.
- **The health fields** (`kotlin-control-flow`): the three default to 0 for older readers and are
  mapped in both actuals; the publisher emits the contract's three counters; the one `when` over
  `PerfFamily` names `PADS` without `else`; `EngineHealthJson`'s keys are the collectors'.
- **`RackController.onShow`** (`kotlin-control-flow`): the `when` over `ProjectChange` stays
  exhaustive without `else`; the two new cases return false.
- **The UI models** (`compose-performance`): `TrackUi`, `PatternClipUi`, `ClipDragUi`, `HandleDrag`,
  `StripUi`, `PatternEntryUi`, `PatternGroupUi`, `TrackSettingsUiState` are `@Immutable` data of
  immutable fields; `PatternMiniature`, listed unstable from `:shared:core`, is deeply immutable
  (a private `ShortArray`, content equality), so the promise holds.
- **`TrackSettingsCallbacks`, `TembraNavDisplay`** (`compose-state-and-effects`): `onOpenPads`
  defaults to a no-op; the entry's lambda is created inside a composable lambda and memoised.
- **`ShellKeyHandling`** (`compose-focus-navigation`): its "1 to 6" matches the catalogue.
- **`PointerShapes`** (`kotlin-api-design`, multiplatform boundaries): a constant added to an
  existing `expect object`, no new seam; API 24 for the horizontal arrow against minSdk 26.
- **`TembraIcon`**: nine entries, each with its resource and a use.
- **The anchors and tags** (`compose-ui-testing-patterns`): the feature's constants and builders
  are the contract's, one for one, identical in `PerfAnchors` and the Android mirror (diffed);
  `ADD_TRACK_MENU` does not collide with the toolbar's `+ Track`.
- **The journeys and the matrices**: the extra `+ Track` row tap in Recording and Stress is where
  perf-instrumentation.md "Journeys that tap + Track" puts it; the profile generator and the
  comparison take Pads as they take Effects; both matrices find their elements by the tags'
  sources, refuse to touch a drum track they did not add without the clear argument, and restore
  rotation and the font size afterwards.
- **`PadsLoadProject`**: `withDrums` and `full` are private now, as Phase 11's finding 2 said
  (that row had been written before the change was made; made in this review, row 203).

### The merge gates T163 names

- **Zero warnings with CI's flags.** `checkAndroidHost` and `:androidApp:assembleRelease` with
  `-Ptembra.warningsAsErrors=true --warning-mode fail` (NOTES row 210): no warning; the one failure is
  `BaselineProfileCoverageTest`, which stays red until the profiles are generated on the Pixel 6 Pro (T147) because
  the committed profile does not yet hold the five Pads rules. The iOS lane (row 207) and the engine's 611 host tests
  (row 209) pass with no warning.
- **The generated files.** `python3 tools/make-effect-fixtures.py --check` and
  `uv run --with numpy --with soundfile tools/make-drum-kits.py --check` exit 0; `python3 -m unittest discover -s
  tools/tests` runs 80 tests, OK.
- **No new dependency.** `app/gradle/libs.versions.toml`, every `build.gradle.kts` and `settings.gradle.kts` are
  unchanged against `origin/main`; `engine/CMakeLists.txt` adds the feature's own sources and one compile option, the
  Xcode project the feature's measurement files. The bundled sounds are recorded in `app/THIRD_PARTY_LICENSES.md`
  "Bundled sounds" (CC0 1.0 recordings and the project's own synthesis), FR-073.
- **FR-075's exclusions, none built.** A pad's press selects its sound and sounds it (`PadsViewModel.soundPress`) and
  writes no hit, so there is no live entry of taps; the step is a sixteenth only (`StepGrid`; `stepSize` in the
  layout is a size in dp); a pattern is 1, 2 or 4 bars (`Pattern.LENGTHS`, `MAX_BARS = 4`); the repeat lives on Pads,
  and `ui/timeline` has no loop region or control (its one "loop" is the older `Loops` instrument label).
- **The compose report** was made with `:shared:ui:compileAndroidMain -PcomposeReports=true --rerun` rather than the
  task's `:shared:ui:assembleRelease`: the report is written by the compile, and `:shared:ui` is a multiplatform
  library whose Android release variant compiles the same sources (`compose-report/README.md`).

### Public functions and their tests (the constitution's merge gate)

Every public or internal function the feature adds (and every one whose signature it changed), from the working tree
against `origin/main` (775853287e): Kotlin main sources of the four shared modules and `:androidApp`, the five new
`tembra_*` functions of ABI revision 12 and the public members of the engine's new classes, and new Swift functions of
the app (none). Each is matched to a test that calls it, or, marked "through", to one that reaches it through its
caller; every cited class, method and `TEST_CASE` was checked to exist. The map was drawn by a read-only agent and
checked by spot reads (`StepGridTest` for `KitRef` and `HitLevel.next`; the four functions without a caller).

It found 24 functions in 10 rows with no test. This review removed the four without a caller
(`RepeatRule::sameBeats`, `DrumsSnapshot.clear`, `BarSteps.of(stepsPerBar, hits)`, `PadsCopy.patternName`) and added
tests for the rest: `BarStepsTest` and `PatternTimingTest` (equality, hash and text: Compose compares both by `equals`
when it decides to skip), the render records' hash and text in `FakeAudioEngineDrumsTest`, the miniature's text in
`PatternMiniatureTest`, the seven drum failures' messages in `ProjectValidatorDrumsTest.drumFailuresHaveMessages`, and
`PadsKeyboardTest.atTheRootTheFieldsKeysAskForNoneOfItsIntentsAndHomeSkipsToStartAsOnTimeline` for the six keys the
screen's root declines (its first version expected every key to go on; Home goes to the transport's skip to start, as
the code says and contracts/pads-ui.md §8 now does too, NOTES rows 217, 218). The new
`PatternTimingTest` failed first on a real fault: the timing's text printed `clip=ClipId(value=pattern-1)`, the value
class's own text, where it meant the id; it now prints the id (NOTES rows 213, 214). Every row below has a test.


#### :shared:core

| Module / file | Function(s) | Test that exercises it |
|---|---|---|
| `:shared:core` `commonMain drums/Beat.kt` | Beat init (validation), asPattern | `commonTest drums/BeatPresetsTest.kt` › `BeatPresetsTest` |
| `:shared:core` `commonMain drums/BeatPresets.kt` | forSignature | `commonTest drums/BeatPresetsTest.kt` › `BeatPresetsTest` |
| `:shared:core` `commonMain drums/DrumKit.kt` | DrumKit.fromWire | `commonTest drums/StepGridTest.kt` › `StepGridTest` (through KitRef.kit) |
| `:shared:core` `commonMain drums/DrumSound.kt` | DrumSound.fromWire | `commonTest drums/PatternSerializerTest.kt` › `PatternSerializerTest` (through PatternSerializer.deserialize); `:shared:data commonTest projects/ProjectViewStatePadsTest.kt` › `ProjectViewStatePadsTest` (through SelectedSoundSerializer) |
| `:shared:core` `commonMain drums/HitLevel.kt` | next | `commonTest drums/StepGridTest.kt` › `StepGridTest` |
| `:shared:core` `commonMain drums/HitLevel.kt` | HitLevel.fromSymbol | `commonTest drums/BeatPresetsTest.kt` › `BeatPresetsTest` (through Beat.asPattern); `commonTest drums/PatternSerializerTest.kt` › `PatternSerializerTest` (through PatternSerializer.deserialize) |
| `:shared:core` `commonMain drums/HitLevel.kt` | HitLevel.fromCode | `:shared:ui commonTest pads/StepFieldGesturesTest.kt` › `StepFieldGesturesTest` (through StepFieldGestures.release) |
| `:shared:core` `commonMain drums/KitRef.kt` | kit (getter), playing (getter), KitRef.of | `commonTest drums/StepGridTest.kt` › `StepGridTest` |
| `:shared:core` `commonMain drums/Pattern.kt` | get (operator), holds (through with), with, without, cleared, isHidden, packedSteps, barsValid (getter), Pattern.isValidLength, Pattern.empty | `commonTest drums/PatternTest.kt` › `PatternTest` |
| `:shared:core` `commonMain drums/Pattern.kt` | withBars | `commonTest drums/PatternLengthTest.kt` › `PatternLengthTest` |
| `:shared:core` `commonMain drums/PatternClip.kt` | endBeats (getter) | `commonTest drums/RepeatSpanTest.kt` › `RepeatSpanTest` (through RepeatSpan.at); `commonTest project/ProjectDerivedDrumsTest.kt` › `ProjectDerivedDrumsTest` (through Drums.spans) |
| `:shared:core` `commonMain drums/PatternClipSpan.kt` | endFor, nextEnd, previousEnd | `commonTest drums/PatternClipSpanTest.kt` › `PatternClipSpanTest` |
| `:shared:core` `commonMain drums/PatternClock.kt` | stepAt, beatsIntoStep | `commonTest drums/PatternClockTest.kt` › `PatternClockTest` |
| `:shared:core` `commonMain drums/PatternFill.kt` | every, clear | `commonTest drums/PatternFillTest.kt` › `PatternFillTest` |
| `:shared:core` `commonMain drums/PatternMiniature.kt` | PatternMiniature.of, levelCode, equals, hashCode | `commonTest drums/PatternMiniatureTest.kt` › `PatternMiniatureTest` |
| `:shared:core` `commonMain drums/PatternMiniature.kt` | toString | `commonTest drums/PatternMiniatureTest.kt` › `equalPatternsGiveEqualMiniatures` (added by this review) |
| `:shared:core` `commonMain drums/PatternOnShow.kt` | PatternOnShow.resolve | `commonTest drums/PatternOnShowTest.kt` › `PatternOnShowTest` |
| `:shared:core` `commonMain drums/PatternPlacement.kt` | PatternPlacement.forNew, lengthBeats (getter) | `commonTest drums/PatternPlacementTest.kt` › `PatternPlacementTest` |
| `:shared:core` `commonMain drums/PatternSerializer.kt` | serialize, deserialize | `commonTest drums/PatternSerializerTest.kt` › `PatternSerializerTest` |
| `:shared:core` `commonMain drums/PatternStep.kt` | isNone, bar, step (getters); PatternStep.of (through PatternClock.stepAt) | `commonTest drums/PatternClockTest.kt` › `PatternClockTest` |
| `:shared:core` `commonMain drums/RepeatSpan.kt` | RepeatSpan.at, periodBeats, offsetBeats, lengthBeats (getter) | `commonTest drums/RepeatSpanTest.kt` › `RepeatSpanTest` |
| `:shared:core` `commonMain drums/SoundSetting.kt` | gainInRange (getter), SoundSetting.isValidGain | `:shared:data commonTest projects/ProjectValidatorDrumsTest.kt` › `ProjectValidatorDrumsTest` (through ProjectValidator.validate) |
| `:shared:core` `commonMain drums/SoundSetting.kt` | gain (getter) | `:shared:ui commonTest session/DrumTableMapperTest.kt` › `DrumTableMapperTest` (through DrumTableMapper) |
| `:shared:core` `commonMain drums/SoundSettings.kt` | get (operator), audible | `commonTest project/ProjectEditorDrumsTest.kt` › `ProjectEditorDrumsTest` |
| `:shared:core` `commonMain drums/SoundSettings.kt` | with, complete (getter, through ProjectValidator.validate) | `:shared:data commonTest projects/ProjectValidatorDrumsTest.kt` › `ProjectValidatorDrumsTest` |
| `:shared:core` `commonMain drums/SoundSettings.kt` | audibleMask (getter) | `:shared:ui commonTest session/DrumTableMapperTest.kt` › `DrumTableMapperTest` |
| `:shared:core` `commonMain drums/StepGrid.kt` | beatsPerStep, stepsPerBar, barBeats (getters), swingDelay, StepGrid.of | `commonTest drums/StepGridTest.kt` › `StepGridTest` |
| `:shared:core` `commonMain drums/Swing.kt` | inRange (getter), Swing.clamped, fraction (getter, through StepGrid.swingDelay) | `commonTest drums/StepGridTest.kt` › `StepGridTest` |
| `:shared:core` `commonMain project/ProjectDerived.kt` | Track.isDrum, Project.drumTracks, Project.hasDrums, Project.stepGrid (getters), Drums.spans (getter, through Project.spans), Project.spans(track), findPatternClip, Project.patternClipCount (getter), nextDrumTrackName, nextPatternName, spanIsFree (internal), firstFreeStart (internal; was private in ProjectEditor with another signature) | `commonTest project/ProjectDerivedDrumsTest.kt` › `ProjectDerivedDrumsTest` |
| `:shared:core` `commonMain project/ProjectDocument.kt` | ProjectDocument.versionOf | `:shared:data commonTest projects/ProjectDocumentCodecTest.kt` › `ProjectDocumentCodecTest` |

#### :shared:data

| Module / file | Function(s) | Test that exercises it |
|---|---|---|
| `:shared:data` `commonMain projects/FakeDrumKitSource.kt` | bytes (implements the interface DrumKitSource.bytes of `DrumKitSource.kt`) | `:shared:ui commonTest session/DrumsEngineSyncTest.kt` › `DrumsEngineSyncTest` (through DrumsEngineSync) |
| `:shared:data` `commonMain projects/ProjectDocumentCodec.kt` | ProjectDocumentCodec constructor (new `currentVersion` parameter) | `commonTest projects/ProjectDocumentCodecTest.kt` › `ProjectDocumentCodecTest`; `androidHostTest projects/DrumProjectGoldenFileTest.kt` › `DrumProjectGoldenFileTest` |
| `:shared:data` `commonMain projects/ProjectDocumentMigrations.kt` | ProjectDocumentMigrations.FORMAT_STEPS (new companion value holding the 1→2 step) | `commonTest projects/ProjectDocumentCodecTest.kt` › `ProjectDocumentCodecTest` (through ProjectDocumentCodec.decode) |
| `:shared:data` `commonMain projects/SelectedSoundSerializer.kt` | serialize, deserialize (internal object) | `commonTest projects/ProjectViewStatePadsTest.kt` › `ProjectViewStatePadsTest` |
| `:shared:data` `commonMain projects/ValidationFailure.kt` | message (getter) of DrumTrackHasAudioClips, SoundSettingsIncomplete, SwingOutOfRange, SoundGainOutOfRange, PatternBarsInvalid, PatternClipOutOfRange, TooManyPatternClips | `commonTest projects/ProjectValidatorDrumsTest.kt` › `drumFailuresHaveMessages` (added by this review) |

#### :shared:engine

| Module / file | Function(s) | Test that exercises it |
|---|---|---|
| `:shared:engine` `androidMain DrumTableBuffer.kt` | fill | `androidHostTest DrumTableBufferTest.kt` › `DrumTableBufferTest`; `androidDeviceTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (through NativeAudioEngine.setDrums) |
| `:shared:engine` `androidMain NativeAudioEngine.android.kt` | setRepeat, loadDrumSound, setDrums, triggerDrum, readDrums (actuals of DrumsAudio and TimelineAudio.setRepeat) | `androidDeviceTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (device lane only) |
| `:shared:engine` `commonMain DrumTable.kt` | DrumTable init (validation) | `commonTest FakeAudioEngineDrumsTest.kt` › `FakeAudioEngineDrumsTest` |
| `:shared:engine` `commonMain DrumTrackRender.kt` | DrumTrackRender init (validation), equals, hashCode | `commonTest FakeAudioEngineDrumsTest.kt` › `FakeAudioEngineDrumsTest` |
| `:shared:engine` `commonMain DrumTrackRender.kt` | toString | `commonTest FakeAudioEngineDrumsTest.kt` › `tablesAreEqualByWhatTheyHold` (added by this review) |
| `:shared:engine` `commonMain DrumsSnapshot.kt` | copyFrom | `commonTest FakeAudioEngineDrumsTest.kt` › `FakeAudioEngineDrumsTest` (through FakeAudioEngine.readDrums) |
| `:shared:engine` `commonMain DrumsSnapshot.kt` | clear | removed by this review: no caller (the readers overwrite every field) |
| `:shared:engine` `commonMain FakeAudioEngine.kt` | setRepeat, loadDrumSound, setDrums, triggerDrum, readDrums (DrumsAudio and TimelineAudio.setRepeat), with their scripting members lastRepeat, lastDrums, drumsSnapshot, drumSoundLoads, drumSoundGate, loadedDrumSounds, readDrumsCount | `commonTest FakeAudioEngineDrumsTest.kt` › `FakeAudioEngineDrumsTest` |
| `:shared:engine` `commonMain PatternClipRender.kt` | PatternClipRender init (validation), equals, hashCode | `commonTest FakeAudioEngineDrumsTest.kt` › `FakeAudioEngineDrumsTest` |
| `:shared:engine` `commonMain PatternClipRender.kt` | toString | `commonTest FakeAudioEngineDrumsTest.kt` › `tablesAreEqualByWhatTheyHold` (added by this review) |
| `:shared:engine` `commonMain RepeatRule.kt` | RepeatRule init (validation), RepeatRule.orNull | `commonTest FakeAudioEngineDrumsTest.kt` › `FakeAudioEngineDrumsTest` |
| `:shared:engine` `iosMain NativeAudioEngine.ios.kt` | setRepeat, loadDrumSound, setDrums, triggerDrum, readDrums (actuals of DrumsAudio and TimelineAudio.setRepeat) | `iosTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (simulator lane only) |

#### :shared:ui

| Module / file | Function(s) | Test that exercises it |
|---|---|---|
| `:shared:ui` `commonMain App.kt` | App (new `padsLoadProject` parameter and its seeding effect) | `TembraPerfTests/PadsPerfTests.swift` › `PadsPerfTests`; `TembraPerfTests/PadsHealthPass.swift` › `PadsHealthPass` (through MainViewController with `--tembra-pads-load=1`); the default path: `androidTest MemoryLeakTest.kt` › `MemoryLeakTest` (through MainActivity) |
| `:shared:ui` `commonMain designsystem/Fader.kt` | Fader (signature changed: `section` nullable, new `form`, `enabled`; the Compact form and the disabled state) | `uiTest pads/PadsSoundsTest.kt` › `PadsSoundsTest` (Compact and disabled, through SoundControls' SoundLevel); `uiTest designsystem/FaderTest.kt` › `FaderTest` (Full form) |
| `:shared:ui` `commonMain designsystem/TembraMenu.kt` | TembraMenu (new `rowTagPrefix` parameter) | `uiTest pads/PadsToolsTest.kt` › `PadsToolsTest` (rows named by the prefix, through BeatsMenu); `uiTest designsystem/TembraMenuTest.kt` › `TembraMenuTest` (the default prefix) |
| `:shared:ui` `commonMain di/AppBindings.kt` | provideDrumsAudio, provideDrumKitSource | `androidTest MemoryLeakTest.kt` › `MemoryLeakTest` (through the real AndroidAppGraph building ProjectSession; `padsOpenedAndLeftIsCollected`) |
| `:shared:ui` `commonMain di/AppBindings.kt`, `commonMain di/AppGraph.kt` | providePadsLoadProjectSeeder, AppGraph.padsLoadProjectSeeder (accessor) | `TembraPerfTests/PadsPerfTests.swift` › `PadsPerfTests`; `TembraPerfTests/PadsHealthPass.swift` › `PadsHealthPass` (through App's `padsLoadProject` effect) |
| `:shared:ui` `commonMain effects/EffectsCopy.kt` | undone(change, project), redone(change, project), overload(hasDrums) | `commonTest effects/EffectsCopyTest.kt` › `EffectsCopyTest` (overload directly; undone/redone through message) |
| `:shared:ui` `commonMain effects/NestedTransport.kt` | NestedTransport (constructor: new `record` parameter) | `commonTest pads/PadsViewModelTest.kt` › `PadsViewModelTest` (through PadsViewModel, `record = Hidden`) |
| `:shared:ui` `commonMain navigation/ShellViewModel.kt` | openPads | `commonTest navigation/ShellViewModelTest.kt` › `ShellViewModelTest`; `commonTest navigation/ShellViewModelGuardTest.kt` › `ShellViewModelGuardTest` |
| `:shared:ui` `commonMain navigation/TrackSettingsEntry.kt` | TrackSettingsEntry (new `onOpenPads` parameter) | `uiTest navigation/NavigationShellTest.kt` › `NavigationShellTest` (renders the entry through shell.openTrackSettings; the kit row's hop to Pads is asserted one level down, on TrackSettingsScreenContent, in `uiTest tracksettings/TrackSettingsScreenTest.kt` › `TrackSettingsScreenTest`) |
| `:shared:ui` `commonMain pads/BarChips.kt` | BarChips | `uiTest pads/PadsBarsTest.kt` › `PadsBarsTest` (through PadsScreenContent); `uiTest pads/PadsSemanticsTest.kt` › `PadsSemanticsTest` (through PadsScreenContent) |
| `:shared:ui` `commonMain pads/BarPage.kt` | BarPage | `uiTest pads/PadsReduceMotionTest.kt` › `PadsReduceMotionTest` (anotherBarComesAtOnce); `uiTest pads/PadsBarsTest.kt` › `PadsBarsTest` (through FocusForm / GridForm) |
| `:shared:ui` `commonMain pads/BarSteps.kt` | BarSteps.of(pattern, bar, grid), BarSteps.empty, code, level, count, equals | `commonTest pads/PadsViewModelTest.kt` › `PadsViewModelTest` (level, count directly; of through PadsViewModel; equals through the uiState StateFlow); `commonTest pads/StepFieldGesturesTest.kt` › `StepFieldGesturesTest` (of directly; empty through StepFieldGestures; code through StepFieldState) |
| `:shared:ui` `commonMain pads/BarSteps.kt` | hashCode, toString (`BarSteps.of(stepsPerBar, hits)` removed by this review: no caller) | `commonTest pads/BarStepsTest.kt` › `BarStepsTest` (added by this review) |
| `:shared:ui` `commonMain pads/BeatsMenu.kt` | BeatsMenu | `uiTest pads/PadsToolsTest.kt` › `PadsToolsTest` (theBeatsMenuListsTheSignaturesBeatsInOrderAndAsksForTheOneChosen; through PadsSequencer) |
| `:shared:ui` `commonMain pads/ClearPatternButton.kt` | ClearPatternButton | `uiTest pads/PadsToolsTest.kt` › `PadsToolsTest` (through PadsSequencer); `uiTest navigation/ShellPadsTest.kt` › `ShellPadsTest` (through PadsScreen) |
| `:shared:ui` `commonMain pads/FocusForm.kt` | FocusForm | `uiTest pads/PadsScreenContentTest.kt` › `PadsScreenContentTest`; `uiTest pads/PadsSizeMatrixTest.kt` › `PadsSizeMatrixTest`; `uiTest pads/PadsFormChangeTest.kt` › `PadsFormChangeTest` (all through PadsScreenContent) |
| `:shared:ui` `commonMain pads/FollowBar.kt` | FollowBar | `uiTest pads/PadsBarsTest.kt` › `PadsBarsTest` (withFollowOnTheBarOnShowTurnsWithTheSoundOnceABar, followTurnsNoBarWhileAPointerIsDownOnTheStepsAndCatchesUpWhenItLifts, withFollowOffNoBarIsAskedForAndTurnedOnItShowsTheSoundingBar; through PadsScreenContent) |
| `:shared:ui` `commonMain pads/GridForm.kt` | GridForm | `uiTest pads/PadsGridFormTest.kt` › `PadsGridFormTest` (through PadsScreenContent) |
| `:shared:ui` `commonMain pads/GridHeaderRow.kt` | GridHeaderRow | `uiTest pads/PadsGridFormTest.kt` › `PadsGridFormTest` (aHeaderRowNumbersTheBeatsOverTheirFirstSteps; through GridForm) |
| `:shared:ui` `commonMain pads/KitPicker.kt` | KitPicker | `uiTest pads/PadsControlsTest.kt` › `PadsControlsTest` (theKitMenuOffersTheFourWithTheTracksOwnCheckedAndAsksForTheOneChosen; through PadsSequencer); `uiTest pads/PadsSemanticsTest.kt` › `PadsSemanticsTest` |
| `:shared:ui` `commonMain pads/LevelMenu.kt` | LevelMenu | `uiTest pads/StepFieldGestureTest.kt` › `StepFieldGestureTest` (aLongPressOnAHitOpensTheLevelMenuAtTheStepInBothModes; through StepField); `uiTest pads/PadsPointerTest.kt` › `PadsPointerTest` (through PadsScreenContent) |
| `:shared:ui` `commonMain pads/ModeSwitch.kt` | ModeSwitch | `uiTest pads/PadsControlsTest.kt` › `PadsControlsTest` (theModeSwitchHasTheTwoSegmentsStepsAndLevelAndAsksForTheOther; through PadsSequencer); `uiTest pads/PadsSemanticsTest.kt` › `PadsSemanticsTest` |
| `:shared:ui` `commonMain pads/PadLabelArrangement.kt` | PadLabelArrangement.of | `commonTest pads/PadLabelArrangementTest.kt` › `PadLabelArrangementTest` |
| `:shared:ui` `commonMain pads/PadsControlSheet.kt` | PadsControlSheet | `uiTest pads/PadsControlsTest.kt` › `PadsControlsTest` (anOverflowEntryOfAControlThatHoldsAValueOpensASheetWithThatControl; through PadsOverflowMenu); `uiTest pads/PadsSoundsTest.kt` › `PadsSoundsTest` (whereTheGridsColumnHasNoRoomTheLevelIsTheMenusEntryAndItsSheet; through SoundMenu) |
| `:shared:ui` `commonMain pads/PadsCopy.kt` | sound, soundLevel, soundMute, soundSolo, setting, undidPattern, redidPattern, undidSetting, redidSetting | `commonTest effects/EffectsCopyTest.kt` › `EffectsCopyTest` (through EffectsCopy.message); `commonTest pads/PadsViewModelTest.kt` › `PadsViewModelTest` (through PadsViewModel's undo/redo messages and SoundUi.name) |
| `:shared:ui` `commonMain pads/PadsCopy.kt` | kitName(KitRef), pickerEntry, placement, soundsFailed | `commonTest pads/PadsViewModelTest.kt` › `PadsViewModelTest` (through PadsViewModel, PlacementUi.text, PadsMessage.SoundsFailed.text) |
| `:shared:ui` `commonMain pads/PadsCopy.kt` | unknownKit, kitName(DrumKit), kitPill, swing, percent, bars, lengthPill | `uiTest pads/PadsControlsTest.kt` › `PadsControlsTest` (unknownKit directly; the rest through KitPicker, SwingStepper, PatternLengthMenu); `uiTest pads/PadsSemanticsTest.kt` › `PadsSemanticsTest` (kitName, kitPill directly) |
| `:shared:ui` `commonMain pads/PadsCopy.kt` | noPattern, patternLabel, patternOnShow, stepName, stepNameInBar, stepOn, levelName, overviewOfBar, bar | `uiTest pads/PadsSemanticsTest.kt` › `PadsSemanticsTest` (stepName, stepOn, levelName, overviewOfBar through StepField / PatternOverview); `uiTest pads/PadsFormChangeTest.kt` › `PadsFormChangeTest` (stepNameInBar directly); `uiTest pads/PadsScreenContentTest.kt` › `PadsScreenContentTest` and `uiTest pads/PatternPickerTest.kt` › `PatternPickerTest` (patternLabel, patternOnShow through PadsScreenContent / PatternPicker); `uiTest pads/PadsEmptyStatesTest.kt` › `PadsEmptyStatesTest` (noPattern through PadsScreenContent); `uiTest pads/StepFieldGestureTest.kt` › `StepFieldGestureTest` (levelName through LevelMenu); `uiTest pads/PadsBarsTest.kt` › `PadsBarsTest` (bar through BarChips) |
| `:shared:ui` `commonMain pads/PadsCopy.kt` | patternName | removed by this review: no caller (a new clip's name is made in `:shared:core`, `nextPatternName`) |
| `:shared:ui` `commonMain pads/PadsEmptyState.kt` | PadsEmptyState | `uiTest pads/PadsEmptyStatesTest.kt` › `PadsEmptyStatesTest` (through PadsScreenContent) |
| `:shared:ui` `commonMain pads/PadsKeyHandling.kt` | Modifier.padsKeyHandling | `uiTest pads/PadsKeyboardTest.kt` › `PadsKeyboardTest` (through PadsScreenContent) |
| `:shared:ui` `commonMain pads/PadsLayout.kt` | PadsLayout.from, isGrid, gridWidth, gridGaps | `commonTest pads/PadsLayoutTest.kt` › `PadsLayoutTest` (from directly; isGrid, gridWidth, gridGaps through from); `uiTest pads/PadsSizeMatrixTest.kt` › `PadsSizeMatrixTest` (through PadsSequencer) |
| `:shared:ui` `commonMain pads/PadsMessage.kt` | Step.action (getter), SoundsFailed.text (getter) | `commonTest pads/PadsViewModelTest.kt` › `PadsViewModelTest` |
| `:shared:ui` `commonMain pads/PadsOverflowMenu.kt` | PadsOverflowMenu | `uiTest pads/PadsControlsTest.kt` › `PadsControlsTest`; `uiTest pads/PadsToolsTest.kt` › `PadsToolsTest` (both through PatternToolbar in PadsSequencer) |
| `:shared:ui` `commonMain pads/PadsPulse.kt` | PadsPulse.at | `uiTest pads/PadsMarksTest.kt` › `PadsMarksTest` (aSoundPadPulsesOnItsSoundsHitsAndRestsBetweenThem; through StepField / SoundPad); `uiTest pads/PadsReduceMotionTest.kt` › `PadsReduceMotionTest` |
| `:shared:ui` `commonMain pads/PadsRootKeys.kt` | PadsRootKeys.toggleLoop, toggleMute, toggleSolo | `uiTest pads/PadsKeyboardTest.kt` › `PadsKeyboardTest` (lSwitchesLoopAndMAndOMuteAndSoloTheSelectedSound; through padsKeyHandling) |
| `:shared:ui` `commonMain pads/PadsRootKeys.kt` | PadsRootKeys.moveCursor, cursorToEnd, neighbourSound, tap, setLevel, turnBar | `uiTest pads/PadsKeyboardTest.kt` › `atTheRootTheFieldsKeysAskForNoneOfItsIntentsAndHomeSkipsToStartAsOnTimeline` (added by this review) |
| `:shared:ui` `commonMain pads/PadsScreen.kt` | PadsScreen | `uiTest navigation/ShellPadsTest.kt` › `ShellPadsTest` (through DestinationContent in NavigationShellContent, with the real PadsViewModel from TestViewModelFactory) |
| `:shared:ui` `commonMain pads/PadsScreenContent.kt` | PadsScreenContent, PadsSequencer | `uiTest pads/PadsScreenContentTest.kt` › `PadsScreenContentTest` (PadsScreenContent directly, PadsSequencer through it); `uiTest pads/PadsControlsTest.kt` › `PadsControlsTest`, `uiTest pads/PadsToolsTest.kt` › `PadsToolsTest`, `uiTest pads/PatternPickerTest.kt` › `PatternPickerTest`, `uiTest pads/PadsSoundsTest.kt` › `PadsSoundsTest` (PadsSequencer directly) |
| `:shared:ui` `commonMain pads/PadsTestTags.kt` | pickerEntry, pickerTrack, overflowEntry, control, kitEntry, lengthEntry, beat, bar, barSurface, gridBeat, sound, soundMute, soundSolo, soundLevel, soundMenu, soundMenuEntry, soundMenuList, soundControls, step, stepMenuEntry | called directly by the pads uiTests: `uiTest pads/PatternPickerTest.kt` › `PatternPickerTest` (pickerEntry, pickerTrack); `uiTest pads/PadsControlsTest.kt` › `PadsControlsTest` (overflowEntry, control, kitEntry, lengthEntry); `uiTest pads/PadsToolsTest.kt` › `PadsToolsTest` (beat, soundMenu, soundMenuEntry, soundMenuList); `uiTest pads/PadsBarsTest.kt` › `PadsBarsTest` (bar, barSurface); `uiTest pads/PadsGridFormTest.kt` › `PadsGridFormTest` (gridBeat, sound, soundControls, step); `uiTest pads/PadsSoundsTest.kt` › `PadsSoundsTest` (soundMute, soundSolo, soundLevel); `uiTest pads/StepFieldGestureTest.kt` › `StepFieldGestureTest` (stepMenuEntry) |
| `:shared:ui` `commonMain pads/PadsUiState.kt` | Sequencer.selected (getter) | `uiTest pads/PadsScreenContentTest.kt` › `PadsScreenContentTest` (through FocusForm) |
| `:shared:ui` `commonMain pads/PadsViewModel.kt` | screenVisible, tempoDragging, tempoCommit, tapTempo, addDrumTrack, addPattern, selectPattern, duplicatePattern, setPatternLength, showBar, follow, shorter, longer, stepTap, stepLevel, paintStart, paint, paintEnd, soundPress, toggleMute, toggleSolo, setSoundGain, soundGainEnd, chooseKit, setSwing, swingEnd, chooseBeat, fill, clearSound, clearPattern, mode, loop, moveCursor, cursorToEnd, neighbourSound, undo, redo, messageAction, messageShown, messageDismissed, playPause, skipToStart, stepBar, setMasterVolume, toggleMetronome (and the uiState flow) | `commonTest pads/PadsViewModelTest.kt` › `PadsViewModelTest` (every one directly); `uiTest navigation/ShellPadsTest.kt` › `ShellPadsTest` (through PadsScreen) |
| `:shared:ui` `commonMain pads/PadsViewStore.kt` | open, update, shown, ask, takeRequest, leaveForTimeline, takeTimelineSelection | `commonTest pads/PadsViewStoreTest.kt` › `PadsViewStoreTest` |
| `:shared:ui` `commonMain pads/PatternControls.kt` | rememberPatternControls, patternControls, PatternControls, controlsInRow, LoopControl, FollowControl | `uiTest pads/PadsControlsTest.kt` › `PadsControlsTest` (rememberPatternControls and patternControls directly; PatternControls and controlsInRow through PadsSequencer; LoopControl and FollowControl through patternControls: `theLoopSwitchAsksForTheOtherStateAndShowsTheOneItIsGiven`, `followIsASwitchNamedFollowThatIsOffAtFirstAndAsksForTheOtherState`); `uiTest pads/PadsSoundsTest.kt` › `PadsSoundsTest`; `uiTest pads/PadsToolsTest.kt` › `PadsToolsTest` (rememberPatternControls) |
| `:shared:ui` `commonMain pads/PatternControlsUi.kt` | PatternControlsUi.of | `uiTest pads/PadsControlsTest.kt` › `PadsControlsTest` (through rememberPatternControls / patternControls) |
| `:shared:ui` `commonMain pads/PatternLengthMenu.kt` | PatternLengthMenu | `uiTest pads/PadsControlsTest.kt` › `PadsControlsTest.thePatternLengthMenuOffersOneTwoAndFourBarsWithTheCurrentCheckedAndAsksForTheOneChosen` (through patternControls) |
| `:shared:ui` `commonMain pads/PatternOverview.kt` | PatternOverview | `uiTest pads/PadsMarksTest.kt` › `PadsMarksTest` (directly: `theOverviewMarksTheSoundingStepsColumn`); `uiTest pads/PadsSemanticsTest.kt` › `PadsSemanticsTest.theOverviewIsOneImageWithoutChildren` (through FocusForm) |
| `:shared:ui` `commonMain pads/PatternPicker.kt` | PatternPicker | `uiTest pads/PatternPickerTest.kt` › `PatternPickerTest` (through PatternToolbar / PadsSequencer) |
| `:shared:ui` `commonMain pads/PatternTiming.kt` | PatternTiming.of | `commonTest pads/PadsViewModelTest.kt` › `PadsViewModelTest` (through PadsViewModel's sequencer state); `uiTest pads/PadsMarksTest.kt` › `PadsMarksTest` (through the `PadsFixtures.timing` helper) |
| `:shared:ui` `commonMain pads/PatternTiming.kt` | audibleBeats, stepAt, secondsIntoStep, code | `uiTest pads/PadsMarksTest.kt` › `PadsMarksTest` (through SoundPad, StepField and PatternOverview draw lambdas: `aSoundPadPulsesOnItsSoundsHitsAndRestsBetweenThem`, `theSoundingStepIsOutlinedWhereTheTransportIs`) |
| `:shared:ui` `commonMain pads/PatternTiming.kt` | equals | `uiTest pads/PadsMarksTest.kt` › `PadsMarksTest.withFullSwingTheMarkFollowsTheSoundAndTheStepsAreDrawnWhereTheyWere` (through Compose's parameter comparison when the swing state rebuilds the timing; no test asserts the equality contract itself) |
| `:shared:ui` `commonMain pads/PatternTiming.kt` | hashCode, toString | `commonTest pads/PatternTimingTest.kt` › `PatternTimingTest` (added by this review) |
| `:shared:ui` `commonMain pads/PatternToolbar.kt` | PatternToolbar | `uiTest pads/PadsScreenContentTest.kt` › `PadsScreenContentTest.theToolbarNamesThePatternAndCarriesUndoRedoAndTheTempo`; `uiTest pads/PatternPickerTest.kt` › `PatternPickerTest` (through PadsSequencer) |
| `:shared:ui` `commonMain pads/PlacementControl.kt` | PlacementControl | `uiTest pads/PadsControlsTest.kt` › `PadsControlsTest.thePlacementSaysWhereTheClipLiesAndItsTwoButtonsAreNamedAndAskForOneBar` (through patternControls) |
| `:shared:ui` `commonMain pads/PlacementUi.kt` | PlacementUi.text (getter) | `commonTest pads/PadsViewModelTest.kt` › `PadsViewModelTest` (asserts `state.placement.text`) |
| `:shared:ui` `commonMain pads/SoundControls.kt` | SoundControls | `uiTest pads/PadsSoundsTest.kt` › `PadsSoundsTest` (through PadsSequencer: `muteAndSoloAskForTheirSoundAndShowTheStateTheyAreGiven`, `theFocusFormShowsTheSelectedSoundsMuteSoloAndLevelBesideItsName`) |
| `:shared:ui` `commonMain pads/SoundMenu.kt` | SoundMenu | `uiTest pads/PadsToolsTest.kt` › `PadsToolsTest.aSoundsMenuOffersFillWithItsThreeChoicesAndClearAndAsksForTheOneChosen`; `uiTest pads/PadsSoundsTest.kt` › `PadsSoundsTest.whereTheGridsColumnHasNoRoomTheLevelIsTheMenusEntryAndItsSheet` (through SoundControls) |
| `:shared:ui` `commonMain pads/SoundPad.kt` | SoundPad | `uiTest pads/PadsMarksTest.kt` › `PadsMarksTest` (directly: `aSoundPadPulsesOnItsSoundsHitsAndRestsBetweenThem`, `aPressedPadPlaysAtThePressAndPulses`); `uiTest pads/PadsSemanticsTest.kt` › `PadsSemanticsTest.aPadIsAButtonThatSaysItsSoundItsStateAndThatItPlaysTheSound` |
| `:shared:ui` `commonMain pads/SoundPadGrid.kt` | SoundPadGrid | `uiTest pads/PadsScreenContentTest.kt` › `PadsScreenContentTest.theEightSoundPadsLieInTwoLinesOfFourWithTheSelectedOneMarked` (through FocusForm) |
| `:shared:ui` `commonMain pads/SoundRow.kt` | SoundRow | `uiTest pads/PadsGridFormTest.kt` › `PadsGridFormTest.aRowsPadPlaysAndSelectsAtThePress` (through GridForm); `uiTest pads/PadsSoundsTest.kt` › `PadsSoundsTest.everyGridRowHoldsItsSoundsMuteSoloLevelAndMenuAfterItsPadWhereTheColumnHasTheRoom` |
| `:shared:ui` `commonMain pads/SoundUi.kt` | SoundUi.name (getter) | `commonTest pads/PadsViewModelTest.kt` › `PadsViewModelTest` (asserts `state.sounds.map { it.name }`) |
| `:shared:ui` `commonMain pads/StepColors.kt` | StepColors.of | `commonTest pads/StepColorsContrastTest.kt` › `StepColorsContrastTest`; `uiTest pads/PadsReduceMotionTest.kt` › `PadsReduceMotionTest` |
| `:shared:ui` `commonMain pads/StepField.kt` | StepField | `uiTest pads/StepFieldGestureTest.kt` › `StepFieldGestureTest`; `uiTest pads/PadsHapticsTest.kt` › `PadsHapticsTest`; `uiTest pads/PadsMarksTest.kt` › `PadsMarksTest` (all directly) |
| `:shared:ui` `commonMain pads/StepFieldGeometry.kt` | left, top, line, at, stepInRow, place, rowOf, stepOf | `commonTest pads/StepFieldGeometryTest.kt` › `StepFieldGeometryTest` |
| `:shared:ui` `commonMain pads/StepFieldGestures.kt` | press, move, held, secondary, release, dispose | `commonTest pads/StepFieldGesturesTest.kt` › `StepFieldGesturesTest` |
| `:shared:ui` `commonMain pads/StepFieldKeys.kt` | moveCursor, cursorToEnd, neighbourSound, tap, setLevel, turnBar, toggleLoop, toggleMute, toggleSolo (PadsShortcuts) | `uiTest pads/PadsKeyboardTest.kt` › `PadsKeyboardTest` (through PadsSequencer: `theFieldsKeysAskForTheirIntentsOnTheSelectedSoundAndTheCursorsStepAndAreTaken`, `pageDownAndPageUpTurnTheBarAndTheFocusStaysInTheField`, `lSwitchesLoopAndMAndOMuteAndSoloTheSelectedSound`) |
| `:shared:ui` `commonMain pads/StepFieldPresses.kt` | changed | `uiTest pads/PadsBarsTest.kt` › `PadsBarsTest.followTurnsNoBarWhileAPointerIsDownOnTheStepsAndCatchesUpWhenItLifts` (through StepField's pointer handling and FollowBar) |
| `:shared:ui` `commonMain pads/StepFieldState.kt` | code, show, accept, forget, stroke, StepFieldState.code (companion) | `commonTest pads/StepFieldGesturesTest.kt` › `StepFieldGesturesTest` (code, accept, forget directly; show, stroke and the companion code through StepFieldGestures / code) |
| `:shared:ui` `commonMain pads/StepFieldState.kt` | takeArmed | `uiTest pads/StepFieldGestureTest.kt` › `StepFieldGestureTest` (through StepField's draw lambda; no test asserts the armed perf section) |
| `:shared:ui` `commonMain pads/StepHaptics.kt` | StepHaptics.tick, rememberStepHaptics | `uiTest pads/PadsHapticsTest.kt` › `PadsHapticsTest` (through StepField); `commonTest pads/StepFieldGesturesTest.kt` › `StepFieldGesturesTest` (tick through StepFieldGestures, with a recording HapticFeedback) |
| `:shared:ui` `commonMain pads/StepMetrics.kt` | radius | `uiTest pads/PadsMarksTest.kt` › `PadsMarksTest`; `uiTest pads/StepFieldGestureTest.kt` › `StepFieldGestureTest` (through StepField's drawing) |
| `:shared:ui` `commonMain pads/SwingStepper.kt` | SwingStepper | `uiTest pads/PadsControlsTest.kt` › `PadsControlsTest` (through patternControls: `theSwingStepperStandsInAWideWindowsRowAndReadsSwingAndItsPercent`, `aDragAlongTheSwingStepperChangesItAsItGoesAndEndsOnce`, `theWheelTheArrowKeysAndADoubleTapMoveTheSwingEachACompletedChange`) |
| `:shared:ui` `commonMain pads/TraceFormChange.kt` | Modifier.traceFormChange | `uiTest pads/PadsFormChangeTest.kt` › `PadsFormChangeTest` (through PadsSequencer; the PADS_FORM_CHANGE trace section it emits is not asserted) |
| `:shared:ui` `commonMain perf/PerfAnchors.kt` | padsSound, padsSoundMute, padsSoundSolo, padsSoundLevel, padsSoundMenu, padsSoundMenuEntry, padsStep, padsStepMenuEntry, padsBar, padsKitEntry, padsLengthEntry, padsBeat, padsPickerEntry, timelinePadsButton, timelinePatternClip, timelinePatternMenuEntry | `commonTest perf/PerfAnchorsCatalogueTest.kt` › `PerfAnchorsCatalogueTest` |
| `:shared:ui` `commonMain projects/ComposeDrumKitSource.kt` | ComposeDrumKitSource.bytes, ComposeDrumKitSource.path | `uiTest projects/ComposeDrumKitSourceTest.kt` › `ComposeDrumKitSourceTest` |
| `:shared:ui` `commonMain projects/PadsLoadProject.kt` | PadsLoadProject.build | `commonTest projects/PadsLoadProjectTest.kt` › `PadsLoadProjectTest` |
| `:shared:ui` `commonMain projects/PadsLoadProjectRequest.kt` | PadsLoadProjectRequest.parse | `commonTest projects/PadsLoadProjectRequestTest.kt` › `PadsLoadProjectRequestTest` |
| `:shared:ui` `commonMain projects/PadsLoadProjectSeeder.kt` | PadsLoadProjectSeeder (constructor), seed | `commonTest projects/PadsLoadProjectSeederTest.kt` › `PadsLoadProjectSeederTest` |
| `:shared:ui` `commonMain session/DrumTableMapper.kt` | DrumTableMapper.map, reset | `commonTest session/DrumTableMapperTest.kt` › `DrumTableMapperTest` |
| `:shared:ui` `commonMain session/DrumsAckWatcher.kt` | DrumsAckWatcher (constructor), padPressed, tableSent, close | `commonTest session/DrumsAckWatcherTest.kt` › `DrumsAckWatcherTest` |
| `:shared:ui` `commonMain session/DrumsEngineSync.kt` | DrumsEngineSync (constructor), bind, unbind, restore, apply, trigger, loadKits | `commonTest session/DrumsEngineSyncTest.kt` › `DrumsEngineSyncTest`; `commonTest session/ProjectSessionDrumsTest.kt` › `ProjectSessionDrumsTest` (through ProjectSession) |
| `:shared:ui` `commonMain session/KitLoad.kt` | KitLoad.failed (getter) | `commonTest session/DrumsEngineSyncTest.kt` › `DrumsEngineSyncTest` (`aFailedLoadIsReportedOnceAndTheOtherSoundsAreReady`, through ProjectSession.loadKitsOnce) |
| `:shared:ui` `commonMain session/ProjectSession.kt`, `commonMain session/PlaybackGuard.kt` | ProjectSession (constructor: new `drums`, `kits`, `log`), capturing (getter; PlaybackGuard member), padsVisible (PlaybackGuard member), triggerSound, auditionHit | `commonTest session/ProjectSessionDrumsTest.kt` › `ProjectSessionDrumsTest`; `commonTest session/DrumsEngineSyncTest.kt` › `DrumsEngineSyncTest` (padsVisible); `commonTest session/DrumsAckWatcherTest.kt` › `DrumsAckWatcherTest` (triggerSound) |
| `:shared:ui` `commonMain session/ProjectSession.kt` | setRepeat | `commonTest session/ProjectSessionRepeatTest.kt` › `ProjectSessionRepeatTest` |
| `:shared:ui` `commonMain session/RepeatEngineSync.kt` | RepeatEngineSync (constructor), clip, hold, sync, bind, unbind, forget | `commonTest session/ProjectSessionRepeatTest.kt` › `ProjectSessionRepeatTest` (through ProjectSession) |
| `:shared:ui` `commonMain shortcuts/NestedTimelineShortcuts.kt`, `commonMain shortcuts/TimelineShortcuts.kt` | NestedTimelineShortcuts.editPattern, resizePattern, duplicate (TimelineShortcuts' new interface members) | `commonTest shortcuts/NestedTimelineShortcutsTest.kt` › `NestedTimelineShortcutsTest` (`everyOtherActionIsDeclined`, through ShortcutDispatcher) |
| `:shared:ui` `commonMain shortcuts/PadsShortcuts.kt` | moveCursor, cursorToEnd, neighbourSound, tap, setLevel, turnBar, toggleLoop, toggleMute, toggleSolo (interface; implemented by pads/StepFieldKeys and pads/PadsRootKeys) | `commonTest shortcuts/ShortcutCatalogueTest.kt` › `ShortcutCatalogueTest` (dispatch to a recording double); `uiTest pads/PadsKeyboardTest.kt` › `PadsKeyboardTest` (the implementations) |
| `:shared:ui` `commonMain theme/DrumGlyphs.kt` | DrumSound.icon (extension getter) | `commonTest theme/DrumGlyphsTest.kt` › `DrumGlyphsTest` |
| `:shared:ui` `commonMain timeline/PatternClipUi.kt` | `PatternClipUi.endBeats` (getter) | `uiTest timeline/TimelinePatternClipTest.kt` › `TimelinePatternClipTest` (through TrackLane / PatternClipHandle, e.g. `theHandleOfAClipBetweenBarLinesSitsAtItsOwnEnd`) |
| `:shared:ui` `commonMain timeline/TempoEditor.kt` | `TempoEditor.dragging`, `commit`, `tap` | `commonTest timeline/TimelineViewModelTest.kt` › `TimelineViewModelTest` (`tapTempoAveragesTheTapsAndEndsAfterTheWindow`); `commonTest pads/PadsViewModelTest.kt` › `PadsViewModelTest` (through TimelineViewModel / PadsViewModel `tempoDragging`, `tempoCommit`, `tapTempo`) |
| `:shared:ui` `commonMain timeline/TimelineCopy.kt` | `TimelineCopy.patternClip` | `uiTest timeline/TimelinePatternClipTest.kt` › `TimelinePatternClipTest` (`aPatternClipSaysItsNameItsTrackItsBarAndItsLength`, through PatternClipNode) |
| `:shared:ui` `commonMain timeline/TimelineCopy.kt` | `TimelineCopy.kit` | `uiTest tracksettings/TrackSettingsScreenTest.kt` › `TrackSettingsScreenTest` (`aDrumTracksSettingsNameItsKitAndOpenTheSequencer`, through TrackSettingsForm) |
| `:shared:ui` `commonMain timeline/TimelineKeyHandling.kt` | `TimelineKeyTargets.editPattern`, `resizePattern`, `duplicate` | `uiTest timeline/TimelinePatternClipTest.kt` › `TimelinePatternClipTest` (`enterOpensTheSelectedPatternAndTheBracketsMoveItsEnd`, `thePrimaryModifierWithDDuplicatesTheSelectedPatternClip`, through `Modifier.timelineKeyHandling`) |
| `:shared:ui` `commonMain timeline/TimelineMessage.kt` | `TimelineMessage.of` (companion factory) | `commonTest timeline/TimelineViewModelDrumsTest.kt` › `TimelineViewModelDrumsTest` (`aDuplicateWithoutABarOfRoomIsRefusedWithItsReason`); `commonTest timeline/TimelineViewModelTest.kt` › `TimelineViewModelTest` (through `TimelineViewModel.messages`) |
| `:shared:ui` `commonMain timeline/TimelineScreen.kt` | `TimelineScreen` (new `onOpenPads`) | `uiTest navigation/ShellPadsTest.kt` › `ShellPadsTest` (renders it through NavigationShellContent; the `padsRequests` → `onOpenPads` hand-off is driven by no test, only by the perf `PadsJourney`; `padsRequests` itself in `TimelineViewModelDrumsTest`) |
| `:shared:ui` `commonMain timeline/TimelineTestTags.kt` | `TimelineTestTags.pads`, `patternClip` | `uiTest timeline/TimelinePatternClipTest.kt` › `TimelinePatternClipTest`; `uiTest timeline/TrackHeaderTest.kt` › `TrackHeaderTest`; `uiTest timeline/TimelineScreenTest.kt` › `TimelineScreenTest` |
| `:shared:ui` `commonMain timeline/TimelineUiState.kt` | `canOpenPads`, `selectedPatternClip` (getters) | `commonTest timeline/TimelineViewModelDrumsTest.kt` › `TimelineViewModelDrumsTest` (`aPatternClipIsSelectedAsAClipIsAndDeletedWithItsSelection`); `uiTest timeline/TimelineScreenTest.kt` › `TimelineScreenTest` (`theOverflowOffersEditPatternWhileAPatternClipIsSelected`, `whileATakeRunsEditPatternIsUnavailable`); `uiTest timeline/TimelinePatternClipTest.kt` › `TimelinePatternClipTest` (`whileATakeRunsTheThreeKeysDoNothing`) |
| `:shared:ui` `commonMain timeline/TimelineViewModel.kt` | constructor (new `pads: PadsViewStore`), `addAudioTrack` (renamed from `addTrack`), `addDrumTrack`, `openPads`, `openPattern`, `addPattern`, `duplicateClip`, `handleDragStart`, `handleDrag`, `handleDragEnd`, `handleDragCancel`, `clipLonger`, `clipShorter`, `padsRequests` (flow) | `commonTest timeline/TimelineViewModelDrumsTest.kt` › `TimelineViewModelDrumsTest`; `addAudioTrack` also `commonTest timeline/TimelineViewModelTest.kt` › `TimelineViewModelTest` |
| `:shared:ui` `commonMain timeline/components/AddTrackMenu.kt` | `AddTrackMenu` | `uiTest timeline/TimelineScreenTest.kt` › `TimelineScreenTest` (`plusTrackOpensAMenuWithAudioTrackAndDrumTrack`, `theEmptyProjectsInvitationOffersTheSameTwoTracks`, through TimelineToolbar / EmptyTimeline) |
| `:shared:ui` `commonMain timeline/components/ClipLift.kt` | `Modifier.clipLift` | `uiTest timeline/TrackLaneGestureTest.kt` › `TrackLaneGestureTest` (`aLongPressLiftsAndTheDragMovesUntilRelease`, `aClipHeldStillAtTheEdgeScrollsOncePerMoveOfThePointer`; through TrackLane, audio clips) |
| `:shared:ui` `commonMain timeline/components/ClipMenu.kt` | `PatternClipMenu` | `uiTest timeline/TimelinePatternClipTest.kt` › `TimelinePatternClipTest` (`aSecondaryClickOpensEditPatternSplitAndDelete`, `theMenusRowsAreEditPatternDuplicateSplitAndDeleteInThatOrder`; through PatternClipNode) |
| `:shared:ui` `commonMain timeline/components/EmptyTimeline.kt` | `EmptyTimeline` (new `onAddDrumTrack`, `canAddDrumTrack`) | `uiTest timeline/TimelineScreenTest.kt` › `TimelineScreenTest` (`theEmptyProjectsInvitationOffersTheSameTwoTracks`) |
| `:shared:ui` `commonMain timeline/components/MuteSoloButton.kt` | `MuteSoloButton` (new `enabled`, `target`) | `uiTest timeline/MuteSoloButtonTest.kt` › `MuteSoloButtonTest`; `uiTest pads/PadsSoundsTest.kt` › `PadsSoundsTest` (the new `enabled` / `target`, through SoundControls) |
| `:shared:ui` `commonMain timeline/components/PadsButton.kt` | `PadsButton` | `uiTest timeline/TrackHeaderTest.kt` › `TrackHeaderTest` (`aDrumTracksCompactHeaderCarriesThePadsButtonInTheArmTogglesPlaceAndSize`, `aDrumTracksExpandedHeaderCarriesA36dpPadsButtonInTheArmTogglesPlace`) |
| `:shared:ui` `commonMain timeline/components/PatternClipHandle.kt` | `PatternClipHandle` | `uiTest timeline/TimelinePatternClipTest.kt` › `TimelinePatternClipTest` (`theHandlesDragReportsTheEndItWantsAndNeverScrollsTheLane`, `aMouseDragsTheHandleTheSameWay`, `pastTheLanesEdgeTheTimelineFollowsTheDrag`; through TrackLane) |
| `:shared:ui` `commonMain timeline/components/PatternClipNode.kt` | `PatternClipNode` | `uiTest timeline/TimelinePatternClipTest.kt` › `TimelinePatternClipTest` (through TrackLane) |
| `:shared:ui` `commonMain timeline/components/PatternClipPainter.kt` | `DrawScope.drawPatternClip` | `uiTest timeline/TimelinePatternClipTest.kt` › `TimelinePatternClipTest` (`everyHitIsAMarkInItsSoundsRowAndEveryRepetitionShowsThemAgain`, `aPadsGlyphStandsBeforeTheNameInTheCaptionBand`; through TrackLane) |
| `:shared:ui` `commonMain timeline/components/TimelineToolbar.kt` | `TimelineToolbar` (new `onAddDrumTrack`, `onEditPattern`, `onDuplicatePattern`) | `uiTest timeline/TimelineScreenTest.kt` › `TimelineScreenTest` (`plusTrackOpensAMenuWithAudioTrackAndDrumTrack`, `theOverflowOffersDuplicateAfterEditPatternWhileAPatternClipIsSelected`) |
| `:shared:ui` `commonMain timeline/components/TrackHeader.kt` | `TrackHeader` (new `onPads`, `onAddPattern`, `canOpenPads`) | `uiTest timeline/TrackHeaderTest.kt` › `TrackHeaderTest` (`aDrumTracksExpandedHeaderCarriesA36dpPadsButtonInTheArmTogglesPlace`) |
| `:shared:ui` `commonMain timeline/components/TrackHeaderCompact.kt` | `TrackHeaderCompact` (new `onPads`, `onAddPattern`, `canOpenPads`) | `uiTest timeline/TrackHeaderTest.kt` › `TrackHeaderTest` (`aDrumTracksCompactHeaderCarriesThePadsButtonInTheArmTogglesPlaceAndSize`, `whileATakeRunsADrumTracksWaysIntoTheSequencerAreUnavailable`) |
| `:shared:ui` `commonMain timeline/components/TrackLane.kt` | `TrackLane` (new pattern-clip and handle parameters) | `uiTest timeline/TimelinePatternClipTest.kt` › `TimelinePatternClipTest` |
| `:shared:ui` `commonMain timeline/components/TrackMenu.kt` | `TrackMenu` (new `drum`, `onPads`, `onAddPattern`, `canOpenPads`) | `uiTest timeline/TrackHeaderTest.kt` › `TrackHeaderTest` (`aDrumTracksMenuHoldsTheSequencerAndAddPatternAndNoAddAudio`, `anAudioTracksMenuKeepsAddAudioAndHasNoWayIntoTheSequencer`) |
| `:shared:ui` `commonMain timeline/components/TrackRow.kt` | `TrackRow` (new `firstPatternIndex`) | `uiTest timeline/TimelineScreenTest.kt` › `TimelineScreenTest` (`aDrumTracksRowCarriesThePadsButtonItsPatternClipAndItsOwnMenu`) |
| `:shared:ui` `commonMain tracksettings/TrackSettingsInlineRow.kt` | `TrackSettingsInlineRow` (new `onOpenPads`) | `uiTest tracksettings/TrackSettingsInlineRowTest.kt` › `TrackSettingsInlineRowTest` (renders it; no test drives the new `onOpenPads`) |
| `:shared:ui` `commonMain tracksettings/TrackSettingsScreen.kt` | `TrackSettingsScreen` (new `onOpenPads`), `trackSettingsCallbacks` (new `onOpenPads`) | `uiTest tracksettings/TrackSettingsScreenTest.kt` › `TrackSettingsScreenTest`; `uiTest tracksettings/TrackSettingsInlineRowTest.kt` › `TrackSettingsInlineRowTest` (render it; the kit row's callback is driven through TrackSettingsScreenContent with test callbacks, so the `onOpenPads` → `leaveForPads` hand-off itself is driven by no test) |
| `:shared:ui` `commonMain tracksettings/TrackSettingsViewModel.kt` | constructor (new `pads: PadsViewStore`), `leaveForPads` | `commonTest tracksettings/TrackSettingsViewModelDrumsTest.kt` › `TrackSettingsViewModelDrumsTest` (`theKitRowLeavesTheTrackForTheSequencer`, `whileATakeRunsTheKitRowOpensNothing`) |
| `:shared:ui` `iosMain MainViewController.kt` | MainViewController (new `padsLoad` parameter) | `TembraPerfTests/PadsPerfTests.swift` › `PadsPerfTests` (`testPadsLoad`); `TembraPerfTests/PadsHealthPass.swift` › `PadsHealthPass` (`testPadsLoadPhase`) |

#### engine (C ABI)

| Module / file | Function(s) | Test that exercises it |
|---|---|---|
| `engine (C ABI)` `include/tembra_engine.h` | tembra_drum_sound_load | `tests/drum_kits_test.cpp` › TEST_CASE "tembra_drum_sound_load fills a slot in every state, once, and refuses what the kits refuse"; `tests/drum_kits_test.cpp` › TEST_CASE "a transport at 44.1 kHz sounds a kit at pitch from a set of its own, and a sound loaded while it is open joins both sets"; `androidDeviceTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (through JNI); `iosTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (through cinterop) |
| `engine (C ABI)` `include/tembra_engine.h` | tembra_transport_set_drums | `tests/drum_table_test.cpp` › TEST_CASE "tembra_transport_set_drums refuses a bad table with nothing published"; `tests/drum_table_test.cpp` › TEST_CASE "a NULL table removes the drums, and the table is the open transport's alone"; `androidDeviceTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (through JNI); `iosTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (through cinterop) |
| `engine (C ABI)` `include/tembra_engine.h` | tembra_drum_trigger | `tests/drums_abi_test.cpp` › TEST_CASE "the drum functions need an open transport, and their arguments are checked"; `tests/drum_trigger_test.cpp` › TEST_CASE "65 taps without a block between: 64 are served and one is refused"; `androidDeviceTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (through JNI); `iosTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (through cinterop) |
| `engine (C ABI)` `include/tembra_engine.h` | tembra_transport_set_repeat | `tests/repeat_span_test.cpp` › TEST_CASE "tembra_transport_set_repeat refuses a rule that names no span"; `tests/repeat_span_test.cpp` › TEST_CASE "tembra_transport_set_repeat needs the transport, and neither a take nor a count-in"; `tests/repeat_heads_test.cpp` › TEST_CASE "behind the ABI play arms the rule in its first block, also when the position is already primed"; `androidDeviceTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (through JNI); `iosTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (through cinterop) |
| `engine (C ABI)` `include/tembra_engine.h` | tembra_drums_read | `tests/drums_abi_test.cpp` › TEST_CASE "tembra_drums_read acknowledges the table a block rendered with and counts the taps served"; `androidDeviceTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (through JNI); `iosTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (through cinterop) |

#### engine (C++)

| Module / file | Function(s) | Test that exercises it |
|---|---|---|
| `engine (C++)` `src/core/audio_health.h` | AudioHealth::setDrumCounters (new members of existing class) | `tests/audio_health_test.cpp` › TEST_CASE "the revision-12 fields carry the drums' counters and start at zero with every stream" |
| `engine (C++)` `src/core/engine_core.h` | EngineCore::loadDrumSound, setTransportDrums, setTransportRepeat, triggerDrum, readDrums (new members of existing class) | `tests/drum_kits_test.cpp` › TEST_CASE "tembra_drum_sound_load fills a slot in every state, once, and refuses what the kits refuse"; `tests/drum_table_test.cpp` › TEST_CASE "tembra_transport_set_drums refuses a bad table with nothing published"; `tests/repeat_span_test.cpp` › TEST_CASE "tembra_transport_set_repeat needs the transport, and neither a take nor a count-in"; `tests/drums_abi_test.cpp` › TEST_CASE "the drum functions need an open transport, and their arguments are checked"; `tests/drums_abi_test.cpp` › TEST_CASE "tembra_drums_read acknowledges the table a block rendered with and counts the taps served" (through the tembra_* functions) |
| `engine (C++)` `src/core/engine_core.h` | EngineCore::audibleSeconds, drumKitsForTest (new members of existing class) | `tests/repeat_heads_test.cpp` › TEST_CASE "the audible position follows the playhead's path through the wrap"; `tests/drum_kits_test.cpp` › TEST_CASE "tembra_drum_sound_load fills a slot in every state, once, and refuses what the kits refuse" (drumKitsForTest, a test seam) |
| `engine (C++)` `src/drums/drum_kits.h` | DrumSampleSet (ctor, rate, sample); DrumKits (ctor, decode, filled, store, load, setFor, find) | `tests/drum_kits_test.cpp` › TEST_CASE "a 48 kHz mono 16-bit WAV fills its slot, and the slot is filled once"; `tests/drum_kits_test.cpp` › TEST_CASE "a file that is not a WAV, is empty or is longer than six seconds is a decode error, and a slot beyond the kits an argument error"; `tests/drum_kits_test.cpp` › TEST_CASE "a transport at another rate gets a set of its own, built once, and a later sound joins both sets" (decode and store through load) |
| `engine (C++)` `src/drums/drum_scheduler.h` | DrumScheduler::collect, clear, count, events, dropped, hitBeat | `tests/drum_scheduler_test.cpp` › TEST_CASE "a hit's frame is beatsToFrame of the closed form in six signatures, four tempos and four swings at three block sizes"; `tests/drum_scheduler_test.cpp` › TEST_CASE "the swing delays the odd steps by swing / 100 of a third of a step" (hitBeat); `tests/drum_scheduler_test.cpp` › TEST_CASE "a track's list holds 32 hits a segment in the order of their offsets; more are dropped and counted" (dropped, clear) |
| `engine (C++)` `src/drums/drum_table.h` | DrumTable::fill, clear, isDrum, levelOf | `tests/drum_table_test.cpp` › TEST_CASE "the drum structs have the sizes and offsets of revision 12" |
| `engine (C++)` `src/drums/drum_table.h` | validateDrumTable (defined in drums_abi.cpp) | `tests/drum_table_test.cpp` › TEST_CASE "tembra_transport_set_drums refuses a bad table with nothing published" |
| `engine (C++)` `src/drums/drum_triggers.h` | DrumTriggers (ctor, push, pop, pending, reset) | `tests/drum_trigger_test.cpp` › TEST_CASE "65 taps without a block between: 64 are served and one is refused"; `tests/drum_trigger_test.cpp` › TEST_CASE "a tap starts its voice at the first frame of the next block, stopped and playing" (through TransportRenderer::triggerDrum, the block prologue and silence) |
| `engine (C++)` `src/drums/drum_voices.h` | DrumVoices::levelGain, ctor/setRate, releaseFrames, setSettings, start, releaseAll, endAll, active, activeCount, render, holds, held, take, drop | `tests/drum_voices_test.cpp` › TEST_CASE "Accent, Normal and Soft are 0, -4 and -12 dB of the sound's level"; `tests/drum_voices_test.cpp` › TEST_CASE "a re-hit releases the ringing instance in 3 ms and makes no step above the release's own"; `tests/drum_voices_test.cpp` › TEST_CASE "a sound's level and its audibility each ramp over 10 ms, and a sound that is not audible keeps running"; `tests/drum_voices_test.cpp` › TEST_CASE "a track never has more than sixteen voices, two a sound"; `tests/drum_voices_test.cpp` › TEST_CASE "releaseAll lets every voice go in 3 ms, endAll at once, and the release follows the stream's rate"; `tests/drum_voices_test.cpp` › TEST_CASE "the voices know the track they belong to by its token" |
| `engine (C++)` `src/timeline/clip_placement.h` | computeClipFrames | `tests/repeat_wrap_test.cpp` › TEST_CASE "plain clips on the other tracks are the unwrapped render on every pass, outside the fades"; `tests/repeat_heads_test.cpp` › TEST_CASE "tembra_transport_play arms the rule before the clock starts" (through TransportRenderer::recomputeClipFrames and repeatOrderAt) |
| `engine (C++)` `src/timeline/clip_source.h` | ClipSource::prime (discard), takeHead, pop (headEpoch), holds (headEpoch), serial (new members of existing class) | `tests/repeat_heads_test.cpp` › TEST_CASE "a source reads its head and then its stream, and a head taken under another epoch is not read"; `tests/repeat_heads_test.cpp` › TEST_CASE "a stretched entry is the stretcher's run from a prime at its frame, and what follows continues that run" (prime with discard); `tests/repeat_heads_test.cpp` › TEST_CASE "heads hold an entry per source: its serial, its first frame, its speed and a fifo's length of its audio" (serial) |
| `engine (C++)` `src/timeline/clip_source.h` | ClipSource::openHeadDecoder, setHeadDecoderFactory (new members of existing class) | `tests/repeat_heads_test.cpp` › TEST_CASE "a stretched entry is the stretcher's run from a prime at its frame, and what follows continues that run"; `tests/repeat_heads_test.cpp` › TEST_CASE "heads hold an entry per source: its serial, its first frame, its speed and a fifo's length of its audio" (openHeadDecoder through RepeatHeadBuilder::build; the factory set by Harness::addSource) |
| `engine (C++)` `src/timeline/clip_source.h` | ClipSource::follow, park (discard), pendingDiscard (new members of existing class) | `tests/repeat_wrap_test.cpp` › TEST_CASE "a clip that follows the tempo is on every pass after the first the render that starts at the span's start"; `tests/repeat_wrap_test.cpp` › TEST_CASE "plain clips on the other tracks are the unwrapped render on every pass, outside the fades" (through TransportRenderer's wrap and DiskStreamer's prime requests) |
| `engine (C++)` `src/timeline/disk_streamer.h` | DiskStreamer::setRepeatExchange, buildRepeatHeads (new members of existing class) | `tests/repeat_heads_test.cpp` › TEST_CASE "tembra_transport_play arms the rule before the clock starts" (through Harness ctor and Harness::play in renderer_harness.h, which do what EngineCore does) |
| `engine (C++)` `src/timeline/disk_streamer.h` | DiskStreamer::wake (new member of existing class) | `tests/disk_streamer_test.cpp` › TEST_CASE "wake never waits for a pass in progress" |
| `engine (C++)` `src/timeline/disk_streamer.h` | DiskStreamer::setRepeatHold, repeatHeadsAlive (new members of existing class; test seams) | `tests/repeat_heads_test.cpp` › TEST_CASE "a rule set while the transport plays is armed once its heads are built; a span that ends before that does not wrap" |
| `engine (C++)` `src/transport/repeat_heads.h` | RepeatHeads::find, data, entryCount | `tests/repeat_heads_test.cpp` › TEST_CASE "heads hold an entry per source: its serial, its first frame, its speed and a fifo's length of its audio" |
| `engine (C++)` `src/transport/repeat_heads.h` | RepeatHeads::serves; RepeatExchange (ctor, order, take, retire, orders, deliver, retired); RepeatHeadBuilder (ctor, service, build, setHold, alive, collect) | `tests/repeat_heads_test.cpp` › TEST_CASE "the builder builds what the callback orders, once, and nothing while it is held back"; `tests/repeat_heads_test.cpp` › TEST_CASE "heads hold an entry per source: its serial, its first frame, its speed and a fifo's length of its audio" (orders, deliver, retired and collect through RepeatHeadBuilder::service and build) |
| `engine (C++)` `src/transport/repeat_heads.h` | RepeatHeadBuilder::keepOnly | `tests/repeat_heads_test.cpp` › TEST_CASE "heads hold an entry per source: its serial, its first frame, its speed and a fifo's length of its audio" (through DiskStreamer::setSources, called by Harness::addSource) |
| `engine (C++)` `src/transport/repeat_heads.h` | RepeatExchange::clear | `tests/repeat_span_test.cpp` › TEST_CASE "tembra_transport_set_repeat needs the transport, and neither a take nor a count-in" (through TransportRenderer::silence on transport open and close) |
| `engine (C++)` `src/transport/repeat_heads.h` | RepeatNeed::same, RepeatOrder::present, sameWork, collectRepeatNeeds, repeatOrderAt | `tests/repeat_heads_test.cpp` › TEST_CASE "tembra_transport_play arms the rule before the clock starts"; `tests/repeat_heads_test.cpp` › TEST_CASE "behind the ABI play arms the rule in its first block, also when the position is already primed" (through TransportRenderer::fillRepeatOrder, RepeatHeadBuilder::service, Harness::play and EngineCore::transportPlay) |
| `engine (C++)` `src/transport/repeat_rule.h` | RepeatRule::of, none, present, atSpanEnd | `tests/repeat_span_test.cpp` › TEST_CASE "the rule is 32 bytes of four doubles, and the callback's copy 40" |
| `engine (C++)` `src/transport/repeat_rule.h` | RepeatRule::carriesSpanEnd, afterClear | `tests/repeat_heads_test.cpp` › TEST_CASE "a rule that replaces one waiting for a span end waits for it too"; `tests/repeat_heads_test.cpp` › TEST_CASE "Loop off close to a span's end leaves a linear stream" (through TransportRenderer::setRepeat and takeRepeatRule) |
| `engine (C++)` `src/transport/repeat_rule.h` | RepeatRule::sameBeats | removed by this review: no caller |
| `engine (C++)` `src/transport/repeat_rule.h` | validateRepeatRule | `tests/repeat_span_test.cpp` › TEST_CASE "tembra_transport_set_repeat refuses a rule that names no span" |
| `engine (C++)` `src/transport/repeat_span.h` | repeatSpanAt, RepeatSpan::exists, frames, repeat_detail::repetition | `tests/repeat_span_test.cpp` › TEST_CASE "the span is the repetition the playhead is in, cut by the clip"; `tests/repeat_span_test.cpp` › TEST_CASE "a span shorter than a head is a span; one shorter than 480 frames is none" (frames and repetition through repeatSpanAt) |
| `engine (C++)` `src/transport/transport_renderer.h` | TransportRenderer::setDrums, drumState (new members of existing class) | `tests/drum_table_test.cpp` › TEST_CASE "a table sent with its arrangement is never applied before it, at any interleaving of the publishes and the blocks"; `tests/drum_table_test.cpp` › TEST_CASE "a table sent without the flag is applied at the next block, and one sent with it with its arrangement" |
| `engine (C++)` `src/transport/transport_renderer.h` | TransportRenderer::setDrumKits, triggerDrum, lateHits (new members of existing class) | `tests/drum_trigger_test.cpp` › TEST_CASE "a tap starts its voice at the first frame of the next block, stopped and playing"; `tests/drum_trigger_test.cpp` › TEST_CASE "a tap for a track that is not a drum track in the table the callback renders is dropped" (lateHits); setDrumKits through DrumHarness in drum_harness.h |
| `engine (C++)` `src/transport/transport_renderer.h` | TransportRenderer::setRepeat, hostRepeat, repeatExchange, inexactPassages (new members of existing class) | `tests/repeat_heads_test.cpp` › TEST_CASE "tembra_transport_play arms the rule before the clock starts"; `tests/repeat_heads_test.cpp` › TEST_CASE "a wrap at which a source has no entry, long after the change that moved it, is counted once"; `tests/drum_alloc_test.cpp` › TEST_CASE "a hundred wraps of the repeat allocate nothing on the callback" |
| `engine (C++)` `src/transport/transport_renderer.h` | TransportRenderer::drumVoicesMax (new member of existing class) | `tests/drum_alloc_test.cpp` › TEST_CASE "the drums' render path allocates nothing" |

#### engine (JNI)

| Module / file | Function(s) | Test that exercises it |
|---|---|---|
| `engine (JNI)` `android/src/main/cpp/tembra_jni.cpp` | Java_…_nativeLoadDrumSound, nativeSetDrums, nativeSetRepeat, nativeTriggerDrum, nativeReadDrums | `androidDeviceTest NativeAudioEngineDrumsTest.kt` › `NativeAudioEngineDrumsTest` (through NativeAudioEngine.android loadDrumSound, setDrums, setRepeat, triggerDrum, readDrums) |
#### Reached, but a path through them is driven only by a perf journey or not at all

These functions are counted as tested above, because a test reaches each one. The paths named here are not exercised by any test lane.

- `:shared:ui` `timeline/TimelineScreen.kt`, `TimelineScreen(onOpenPads)`: the hand-off from `padsRequests` to `onOpenPads` runs only in the perf `PadsJourney` (perf-benchmarks on Android, `TembraPerfTests` on iOS) and in the screenshot matrices. Each end has its own test: `TimelineViewModelDrumsTest` collects `padsRequests`, and `ShellPadsTest` renders the screen.
- `:shared:ui` `tracksettings/TrackSettingsScreen.kt`, `TrackSettingsInlineRow.kt` and `navigation/TrackSettingsEntry.kt`, `onOpenPads`: no test runs the path from the real ViewModel's kit row through `leaveForPads` to `onOpenPads`. `TrackSettingsViewModelDrumsTest` tests `leaveForPads`. `TrackSettingsScreenTest` tests the kit row's click, but through `TrackSettingsScreenContent` with test callbacks.
- `:shared:ui` `App.kt` `padsLoadProject`, `di/AppBindings.kt` `providePadsLoadProjectSeeder`, `iosMain MainViewController.kt` `padsLoad`: on iOS only the XCUITests `PadsPerfTests.testPadsLoad` and `PadsHealthPass.testPadsLoadPhase` reach them. On Android only `PadsJourneyBenchmark` in perf-benchmarks does, and perf-benchmarks is not one of the test source sets searched. The seeder itself is unit-tested (`PadsLoadProjectSeederTest`).
- `:shared:ui` `di/AppBindings.kt` `provideDrumsAudio`, `provideDrumKitSource`: only through the real Android graph in `MemoryLeakTest`, on a device. The JVM and simulator tests build `ProjectSession` by hand.
- `:shared:engine` `NativeAudioEngine.android.kt` / `.ios.kt` drum methods, the JNI functions, and `DrumTableBuffer.fill` as used by `setDrums`: only the device lane (`checkAndroidDevice`) and the simulator lane (`checkIos`) run `NativeAudioEngineDrumsTest`. `DrumTableBuffer.fill` also has a JVM test (`DrumTableBufferTest`).
- `:shared:ui` `pads/StepFieldState.kt` `takeArmed` and `pads/TraceFormChange.kt` `Modifier.traceFormChange`: they run in `StepFieldGestureTest` and `PadsFormChangeTest`, but no test checks the perf section they emit (`pads.stepFrame`, `pads.formChange`). The perf rounds check those sections.

#### Not in the table

**Existing functions whose signature stayed the same but whose body the feature changed** (each still reached by a test):
- `:shared:core` `ProjectEditor.apply`: 13 drum-edit branches; split, move and delete extended to pattern clips. Test: `ProjectEditorDrumsTest`.
- `:shared:core` `ProjectChange.between`: `PatternChanged`, `DrumSettingChanged`, and pattern-clip placement. Test: `ProjectChangeDrumsTest`.
- `:shared:core` `Project.lengthBeats` and `trackOf`, extended to pattern clips. Test: `ProjectDerivedDrumsTest`.
- `:shared:data` `ProjectValidator.validate`: drum rules and the pattern-clip limit. Test: `ProjectValidatorDrumsTest`.
- `:shared:data` `ProjectDocumentCodec.encode` / `decode`: writes `ProjectDocument.versionOf` and reads against `currentVersion`. `ProjectDocumentMigrations.migrate` falls back to `FORMAT_STEPS`. Tests: `ProjectDocumentCodecTest`, `DrumProjectGoldenFileTest`.
- `:shared:data` `OkioProjectRepository.duplicate`: pattern clips get new ids. Test: `OkioProjectRepositoryTest`.
- `:shared:data` `FakeProjectRepository.duplicate`: same change. `ProjectsViewModelTest` reaches it, but its projects hold no drum track, so the new branch runs only with empty drums.
- `:shared:engine` `AudioHealthPublisher.publish`: three drum counters. Test: `AudioHealthTelemetryTest`.
- `:shared:engine` `NativeAudioEngine` (Android and iOS) health read, and the JNI `nativeReadAudioHealth`: the three revision-12 fields. Test: `NativeAudioEngineDrumsTest` (device and simulator lanes), which reads `lateHits`, `inexactPassages` and `drumVoicesMax`.
- `engine (C++)` `TransportRenderer::setArrangement`: moved out of line, and now numbers each arrangement for the drum table. Test: `tests/drum_table_test.cpp`, TEST_CASE "a table sent with its arrangement is never applied before it, at any interleaving of the publishes and the blocks".
- `:shared:ui`: new branches in existing functions, covered by the files' existing tests and the new drum tests. These are in `effects/RackController.kt`, `session/EffectsEngineSync.kt`, `perf/EngineHealthJson.kt` (`EngineHealthJsonTest`), `navigation/Destination.kt` (`hostsTransport`, `DestinationTest`), `shortcuts/ShortcutCatalogue.kt` / `ShortcutDispatcher.kt` / `ShortcutCopy.kt` (`ShortcutCatalogueTest`), `navigation/DestinationContent.kt`, `navigation/TembraNavDisplay.kt`, `mixer/MixerStrip.kt`, `timeline/TimelineScreenContent.kt`, `timeline/components/OverviewStrip.kt`, `TrackList.kt`, `ClipPainter.kt`, `ClipStyle.kt` and `tracksettings/TrackSettingsForm.kt`.

**Files with no new non-private function:**
- `:androidApp` `MainActivity.kt`: the new `numberExtra` is private and `PADS_LOAD_EXTRA` is a constant. `onCreate` passes `PadsLoadProjectRequest.parse(…)`, which has its own row, to `App`.
- `iosApp` `iosApp/ContentView.swift`: passes a new `padsLoad:` argument to the existing `MainViewController` call.
- `iosApp` `iosApp/ShortcutCommands.swift`: a comment change only.
- `:shared:core`: the data-only edit records with no functions (`AddDrumTrack`, `AddPatternClip`, `ClipSpan`, `DrumEdit`, `DuplicatePatternClip`, `PaintHit`, `SetHit`, `SetKit`, `SetPattern`, `SetPatternClipLength`, `SetPatternLength`, `SetSoundGain`, `SetSoundMuted`, `SetSoundSoloed`, `SetSwing`; all applied through `ProjectEditor.apply`, `ProjectEditorDrumsTest`), plus `Drums`, `DrumSetting`, `PadsRequest`, `StepAddress`, the new `Track` field, `EditRejection` objects, `ProjectChange.PatternChanged`/`DrumSettingChanged`, `ProjectLimits.MAX_PATTERN_CLIPS` and `ProjectDocument.VERSION_WITHOUT_DRUMS`.
- `:shared:data`: `DrumKitSource` (an interface; its row is on `FakeDrumKitSource` and `ComposeDrumKitSource`), `PadsViewState`, and the new `ProjectViewState` field.
- `:shared:engine`: `DrumsAudio` and `TimelineAudio.setRepeat` (interfaces; their rows are on `FakeAudioEngine` and the two `NativeAudioEngine` actuals), the `AudioHealth` fields, and the new `PerfSection` / `PerfCounter` / `PerfFamily` entries (`PerfSectionCatalogueTest`).
- `:shared:ui`, plain data, enums or constants: `designsystem/FaderForm.kt`, `FaderDefaults.kt`, `PointerShapes*.kt` (the plain value `resizeHorizontal`), `mixer/StripUi.kt`, `session/SessionMessage.kt`, `SessionState.kt`, `session/ArrangementMapper.kt` (comment only), the shortcut enums and targets (`KeyChord`, `ShellKeyHandling`, `ShortcutAction`, `ShortcutScope`, `ShortcutTargets`), `theme/TembraIcon.kt`, `timeline/HandleDrag.kt`, `ClipDragUi.kt`, `TimelineCallbacks.kt`, `TimelineViewState.kt`, `TrackUi.kt`, `tracksettings/TrackSettingsCallbacks.kt`, `TrackSettingsUiState.kt`, `TrackSettingsTestTags.kt`, and the pads data classes (`BarOnShow`, `BeatUi`, `KitUi`, `PadsCallbacks`, `PadsControlSlot`, `PadsForm`, `PadsMode`, `PadsPlace`, `PatternEntryUi`, `PatternGroupUi`, `StepCursor`, `StepMenuTarget`, `StepStroke`). `PadsViewModel.onCleared` is protected.
- `engine`: `include/tembra_trace_names.h` adds 13 trace-name macros. `src/engine_info.cpp` changes a comment. `transport_record.h` and `arrangement_snapshot.h` add data fields. The private `TransportRenderer` helpers (`applyDrumTable`, `renderDrumTrack`, `prepareRepeat`, `wrapRepeat`, …) and `ClipSource::popStream` / `dropFrames` are private. The `.cpp` files implement the headers listed in the table.


#### Tests the diff removes or weakens


No test is removed without a replacement. The diff deletes no file and no test-source file is renamed (`git diff --name-status origin/main -- app/` lists only `M` entries). It renames seven test functions to new names, and loosens two assertions inside one existing Python test while a new test asserts the exact values. One C++ check is gone because the struct field it checked was renamed, and a new test case checks the renamed field. Every other removed line in a test source either swaps in a new expected value (ABI 11 to 12, counts that grew with the feature, a destination's digit) or changes a call site (a constructor gained a `PadsViewStore`, `addTrack` became `addAudioTrack`, `EffectsCopy.overload` became `overload(hasDrums)`). None of those lines widens a tolerance or a timeout or drops a check.

**Removed or weakened tests without a named replacement: 0.**

##### Renamed tests (each counts as replaced)

| File | Test before | Change | Replacement |
|---|---|---|---|
| `app/shared/engine/src/commonTest/kotlin/audio/tembra/engine/perf/AudioHealthTelemetryTest.kt` | `thePublisherEmitsSeventeenCountersWithTheScriptedValues` | Renamed. Scripts and expects the three drum counters as well (17 to 20 counters). | `AudioHealthTelemetryTest.thePublisherEmitsTwentyCountersWithTheScriptedValues` |
| same file | `theCaptureMixerAndEffectCountersReadZeroWhileNothingIsArmedOpenOrCounted` | Renamed. `takeLast(8)` becomes `takeLast(11)`, and the expected list gains `audio.lateHits=0`, `audio.inexactPassages=0` and `audio.drumVoices=0`, so it checks more values. | `AudioHealthTelemetryTest.theCaptureMixerEffectAndDrumCountersReadZeroWhileNothingIsArmedOpenOrCounted` |
| `app/shared/ui/src/commonTest/kotlin/audio/tembra/ui/navigation/DestinationTest.kt` | `containsExactlyFiveDestinationsInDisplayOrder` | Renamed. The expected list gains `Destination.Pads` as the fourth item. | `DestinationTest.containsExactlySixDestinationsInDisplayOrder` (plus the new `padsIsTheFourthDestinationAndHostsTheTransportWithTheTimeline`) |
| `app/shared/ui/src/commonTest/kotlin/audio/tembra/ui/shortcuts/ShortcutCatalogueTest.kt` | `theDestinationChordsArePrimaryOneToFiveAndTheSheetIsPrimarySlash` | Renamed. Digits 1 to 6 now, with `OpenPads` on 4. | `ShortcutCatalogueTest.theDestinationChordsArePrimaryOneToSixAndTheSheetIsPrimarySlash` |
| `app/shared/ui/src/uiTest/kotlin/audio/tembra/ui/shortcuts/ShellKeyHandlingTest.kt` | `ctrlOneToFiveOpenTheDestinationsAndCtrlSlashTheSheet` | Renamed. Presses `Key.Six` as well and expects `open(pads)` fourth. | `ShellKeyHandlingTest.ctrlOneToSixOpenTheDestinationsAndCtrlSlashTheSheet` |
| `app/perf/tests/test_audio_series.py` | `test_ios_engine_health_yields_the_seventeen_keys` | Renamed. Expects `SCRIPTED_V12`, which is V9 plus the three drum keys. | `test_ios_engine_health_yields_the_twenty_keys` (plus the new `test_ios_engine_health_predating_abi_12_reads_zeros_for_the_drum_counters`) |
| `app/perf/tests/test_collect_ios.py` | `test_engine_health_json_yields_the_seventeen_audio_series` | Renamed. The expected dict gains `audio.late_hits`, `audio.inexact_passages` and `audio.drum_voices`. | `test_engine_health_json_yields_the_twenty_audio_series` |

##### Assertions loosened or removed inside an existing test

| File | Test | What changed | Replacement |
|---|---|---|---|
| `app/perf/tests/test_catalogue.py` | `test_effects_counters_gates_and_journeys` | Loosened: `assert AUDIO_JOURNEYS == ("stress", "effects", "effects-load")` becomes `AUDIO_JOURNEYS[:3] == (…)`, and `assert JOURNEY_PHASES == {"effects": ("effects-load",)}` becomes `JOURNEY_PHASES["effects"] == ("effects-load",)`. The tuple and the dict gained the pads entries, so an exact match in this test would break. | The new `test_the_drum_counters_gates_and_journeys` (same file) asserts the exact values: `AUDIO_JOURNEYS == ("stress", "effects", "effects-load", "pads", "pads-load")` and `JOURNEY_PHASES == {"effects": ("effects-load",), "pads": ("pads-load",)}`. |
| `app/engine/tests/audio_health_test.cpp` | TEST_CASE "the revision-9 field carries the broken-output count and starts at zero with every stream" | Removed `out._reserved2 = 99;` and `CHECK(out._reserved2 == 0);`. Revision 12 turns the reserved word into `late_hits`, so `_reserved2` no longer exists. | TEST_CASE "the revision-12 fields carry the drums' counters and start at zero with every stream" (same file) sets `late_hits`, `inexact_passages` and `drum_voices_max` to 99, checks each reads 0 after a stream opens, checks the values `setDrumCounters` puts in, and checks the zeros again after a new stream. |
| `app/engine/tests/audio_health_test.cpp` | TEST_CASE "the health struct has the documented layout" | Replaced in place: `static_assert(offsetof(tembra_audio_health, _reserved2) == 60, …)` becomes `offsetof(…, late_hits) == 60`, with two new offset asserts (`inexact_passages` at 64, `drum_voices_max` at 68). `sizeof` goes from 64 to 72 and the ABI from 11 to 12. | The same test case (it now checks more). |
| `app/shared/data/src/commonTest/kotlin/audio/tembra/data/projects/ProjectDocumentCodecTest.kt` | `aDocumentWithoutTheRackKeysReadsEmptyRacks` | Removed `assertEquals(1, ProjectDocument.CURRENT_VERSION)`, because the current version is now 2. In its place the test asserts `assertEquals(1, ProjectDocument.versionOf(demo))` and that the encoded text starts with `"formatVersion": 1`. | Same test, in place. The version rule (1 without drums, 2 with drums) is covered by the new `aProjectWithoutDrumsIsWrittenAtVersionOneWhateverTheDocumentSays`, `aProjectWithADrumTrackIsWrittenAtVersionTwoAndRoundTrips`, `aVersionTwoDocumentIsTooNewForTheVersionBeforeTheDrums` and `aProjectWhoseLastDrumTrackIsDeletedIsWrittenAtVersionOneAgain`. |

##### Removed lines checked and judged not weakened (expected values or call sites updated)

| File | Test | Change |
|---|---|---|
| `app/engine/tests/engine_info_test.cpp` | "abi version matches the header constant" | `TEMBRA_ENGINE_ABI_VERSION == 11u` becomes `12u`. |
| `app/engine/tests/effects_abi_test.cpp` | "the readings struct and the effects' constants are the contract's" | `sizeof(tembra_audio_health)` 64 becomes 72, and the ABI 11 becomes 12 (both REQUIREs). |
| `app/engine/tests/mixer_abi_test.cpp` | "the ABI snapshot carries the documented capacities and the health struct its new field" | `sizeof` 64 becomes 72, and the ABI 11 becomes 12. |
| `app/engine/tests/trace_shim_test.cpp` | "the generated name table matches the catalogue count" | `TEMBRA_TRACE_NAME_COUNT` 64 becomes 77 (10 sections and 3 counters added). |
| `app/engine/tests/renderer_harness.h` | (helper) | `addSource` passes the sample by copy so it can also give each source a head decoder factory. `play()` also builds the repeat heads. It gains `setRepeat`. No check is removed. |
| `app/shared/engine/src/androidDeviceTest/.../NativeAudioEngineTest.kt`, `app/shared/engine/src/iosTest/.../NativeAudioEngineTest.kt` | `reportsNameAndVersion` | `abiVersion()` 11 becomes 12. |
| `app/shared/engine/src/commonTest/.../perf/PerfSectionCatalogueTest.kt` | `theRecordingSectionsAndCountersAreCatalogued` | Sections 47 become 57, counters 17 become 20, lines 64 become 77. The new `theDrumSequencerSectionsAndCountersAreCatalogued` names the 13 additions. |
| `app/shared/data/src/commonTest/.../ProjectDocumentCodecTest.kt` | `aNewerDocumentIsRefusedAsTooNew` | The "too new" probe moves from `formatVersion` 2 to 3, because 2 is now a valid version. |
| same file | `fieldOrderIsTheContractsWireOrder` | `Track`'s field list gains `"drums"`. Four new descriptor asserts are added. |
| `app/shared/ui/src/androidHostTest/.../theme/IconAssetsTest.kt` | (glyph lists used by every test in the class) | `drumSequencerGlyphs` and `drumGlyphs` are appended to the lists. Nothing is dropped. New test `drumGlyphsNameTheirGeneratorAndAreWhiteStrokes`. |
| `app/shared/ui/src/commonTest/.../perf/EngineHealthJsonTest.kt` | `scriptedValuesAreWrittenUnderTheContractKeys`, `aDisarmedCaptureWritesZeroAlignmentAndDelay`, `noOpenStreamWritesZerosAndSaysSo` | The expected JSON gains `late_hits`, `inexact_passages` and `drum_voices`. The prefix is unchanged. |
| `app/shared/ui/src/commonTest/.../perf/PerfAnchorsCatalogueTest.kt` | `everyJourneyControlHasAnAnchor` | `PerfAnchors.all.size` 93 becomes 143. The new `theDrumSequencerControlsAreAnchors` lists the 34 fixed anchors and the 16 families. |
| `app/shared/ui/src/commonTest/.../effects/EffectsCopyTest.kt` | `aMessagesTextIsWhatItsSnackbarReads` | `EffectsCopy.overload` (a value) becomes `EffectsCopy.overload(hasDrums = false)` (a function). The new `theOverloadNoticeNamesTheDrumsOfAProjectThatHasThem` covers `true`. |
| `app/shared/ui/src/commonTest/.../effects/MasterEffectsViewModelTest.kt` | `theOverloadNoticeReachesTheScreenInFrontAndIsShownOnce` | Same `overload(hasDrums = false)` call-site change. |
| `app/shared/ui/src/commonTest/.../tracksettings/TrackSettingsViewModelTest.kt` | `theOverloadNoticeReachesTheScreenInFrontAndIsShownOnce` and the class's setup | Same `overload` change. The `TrackSettingsViewModel(…)` constructor gains `PadsViewStore()`, and the session gains `drums`/`kits`. |
| `app/shared/ui/src/uiTest/.../effects/MasterEffectsScreenTest.kt` | `theWiringShowsTheOverloadNoticeOnceAndReportsIt` | Same `overload(hasDrums = false)` change, in three places. The count assertions stay. |
| `app/shared/ui/src/commonTest/.../effects/RackAgreementTest.kt` | (setup) | `TrackSettingsViewModel` and `TimelineViewModel` constructors gain `PadsViewStore()`. |
| `app/shared/ui/src/commonTest/.../timeline/TimelineViewModelTest.kt` | setup, `zoomAndGridArePersistedOutsideTheDocumentAndRestoredOnReopen`, `hidingTheOverviewStripIsADevicePreferenceRestoredOnStart`, `aStoredHiddenStripIsReadWhenTheTimelineShows`, `openMixerWindowClosesTheSheetAndAsksTheCapabilities` | The constructor gains `PadsViewStore()`. |
| same file | `addTrackAppendsAndSelectsTheNewTrack`, `stripsFollowTheTracks`, `theAvailabilityMapFlipsWhileATakeRunsAndTheSeekingIntentsAreRefused` | `viewModel.addTrack()` becomes `viewModel.addAudioTrack()`. The assertions are unchanged. |
| `app/shared/ui/src/uiTest/.../navigation/TestViewModelFactory.kt` | (factory) | Constructor changes as above. It adds a `PadsViewModel` entry. |
| `app/shared/ui/src/commonTest/.../shortcuts/RecordingTargets.kt` | (helper) | `ShortcutTargets(…)` gains `pads = pads`, and a `PadsShortcuts` recorder is added. |
| `app/shared/ui/src/uiTest/.../timeline/OverviewStripTest.kt` | (fixture) | `tracks` goes from `val` to `var`, so the new `aPatternClipIsABlockAtItsStartAndLengthInItsTracksColour` can replace it. |
| `app/shared/ui/src/uiTest/.../timeline/PlayheadOverlayTest.kt` | (helper) | `playheadX()` is split into `playheadColumns()` and `playheadX()`, with the same result. Used by the new `acrossAWrapOfTheRepeatTheLineGoesBackToTheSpansStart`. |
| `app/shared/ui/src/uiTest/.../timeline/TrackHeaderTest.kt` | (helper) | `setCompact` gains `canOpenPads: Boolean = true`. |
| `app/androidApp/src/androidTest/.../MemoryLeakTest.kt` | (comment) | A comment line is reworded. The new test `padsOpenedAndLeftIsCollected` is added. |
| `app/iosApp/TembraDesktopTests/KeyboardTests.swift` | `testACommandChordRunsOnce` | ⌘4 becomes ⌘5 to reach Projects, because Pads took ⌘4. The assertions are unchanged and the timeout stays 10 s. New `testCommandFourOpensPads`. |
| `app/iosApp/TembraPerfTests/ScreenshotMatrix.swift`, `app/perf-benchmarks/.../ScreenshotMatrix.kt` | (screenshot capture, no assertions) | "+ Track" now opens a menu, so a helper is called (`addAudioTrack()`, and `padsAsked` on Android). The Pads capture set is added. |
| `app/iosApp/TembraPerfTests/Journeys/StressJourney.swift`, `RecordingJourney.swift`, `RecordingSoakTests.swift`; `app/perf-benchmarks/.../journeys/StressJourney.kt`, `RecordingJourney.kt` | (perf journeys) | Only added lines: an extra tap on "Audio track" after "+ Track". The stress journey's new guard returns early, as its existing guards already did. |
| `app/perf/tests/test_orchestrate_android.py` | `test_round_runs_every_step_in_order`, `test_a_pull_cut_short_is_made_again_once_the_device_is_back` | Counts rise with the two pads instrumentations: instrumentations 10 to 12, pulls 10 to 12 and 12 to 14, cooldowns 9 to 11. The expected class and directory lists and the order checks gain the pads phases. |
| `app/perf/tests/test_orchestrate_ios.py` | `_measured` helper, `test_the_measured_run_is_one_invocation_per_journey_in_the_configured_order`, `test_each_invocation_has_its_own_bundle_log_attachments_and_time_limit`, `test_round_runs_install_warm_up_test_and_collects` | Expected lists gain the pads entries. The exclusion set gains `PadsHealthPass`, with a new assertion that no `PadsHealthPass` runs. |
| `app/perf/tests/test_audio_series.py` | `test_android_counter_tracks_yield_the_scripted_values`, `test_ios_engine_health_predating_abi_9_reads_zeros_for_the_effects_counters`, `test_ios_engine_health_predating_abi_6_reads_zeros_for_the_new_fields` | Expected dicts gain the drum keys (`SCRIPTED_V12` / `DRUM_ZEROS`). |
| `app/perf/tests/test_catalogue.py` | `test_report_orders_the_journeys_in_navigation_order` | The expected order gains `pads` and `pads-load`. |
| `app/perf/tests/test_collect_android.py` | `test_a_comparison_fixture_parses_into_per_journey_results_with_the_round_catalogue_keys` | The journey list and the loop gain `pads`, and two section asserts are added. |
| `app/perf/tests/test_config.py`, `app/perf/tests/test_profile_compare.py` | (default journeys) | The expected lists gain `pads`. |

##### How this was searched

1. `git diff --name-status origin/main -- app/` lists 215 entries, all `M`. No file is deleted or renamed. `git ls-files --others --exclude-standard -- app/` lists the new files, all of them additions.
2. Every removed line (`^-`, blank lines skipped) of `git diff origin/main` over the test sources was listed and read in context (`-U4` to `-U12`): `app/shared/*/src/*Test/**` (commonTest, androidHostTest, iosTest, uiTest, androidDeviceTest), `app/androidApp/src/androidTest/**`, `app/engine/tests/**` (including `CMakeLists.txt`, which only adds 12 test files), `app/iosApp/Tembra*Tests/**`, `app/perf-benchmarks/**`, `app/perf/tests/**` and `app/tools/tests/**` (new files only). That came to 89 removed lines outside `app/perf/`, plus the `app/perf/tests` hunks.
3. For each hunk the questions were: does a `@Test fun` / `TEST_CASE` / `SECTION` / `func test…` / `def test_` disappear, does an `assert…` / `CHECK` / `REQUIRE` / `XCTAssert…` / `static_assert` disappear, and does a tolerance, timeout or exact match get wider. Added lines were also grepped for `timeout`, `tolerance`, `within`, `Approx`, `margin`, `@Ignore`, `XCTSkip`, `[.]`, `[!mayfail]` and `pytest.mark.skip`. That turned up only new waits in the new Pads code and in the journeys' "Audio track" tap. No existing wait was lengthened and no test was skipped.
4. Every replacement name above was grepped in the working tree (`rg -F`) and exists.

## Fixes found on the Fold emulator (T153, 2026-12-15)

Three changes after the Fold's inner screen failed 11 Pads tests (`screenshots/NOTES.md`, "Phase 12: the Fold
emulator"). Skills applied: `compose-ui-testing-patterns`, `compose-performance`, `kotlin-api-design`.

- `FocusForm.kt`, the `Beside` branch of the measure policy (product). The pads' column takes
  `maxOf(height - foot, the pads' lines at the form's pad height in whole pixels plus the gaps)`. It reads nothing that
  changes per frame and adds no state; the measure policy stays the one owner of the form's pixels (compose-performance:
  no read moves phase, nothing is written back). The rule it keeps is FR-032's 44 dp, in whole pixels where a gap is half
  a pixel. Test: `PadsSizeMatrixTest.whereAGapIsHalfAPixelThePadsBesideTheStepsStillTake44dp`, red then green on the
  Fold, and run on every target because the host asks for the density.
- `PadsHost.kt` (test source). The fitting is now a plain function, `fittedDensity`, with plain tests (`PadsHostTest`)
  instead of being checked only through the screens it hosts (compose-ui-testing-patterns: the smallest seam that proves
  the rule). `density` is a parameter with a default, so the twelve other callers are unchanged (kotlin-api-design).
- `StepFieldGestureTest.kt` (test source). The menu's place is held to the shared rule with the probe's measured
  limits, the same seam the Effects tests use, instead of a Pads-only tolerance; `PadsProbes.assertMenuAt` lost its
  last caller and was removed (no test is removed or weakened: both cases still assert a corner at the pointer, now
  within 2 dp instead of 24 dp, where the window leaves the list room).

No finding.

## The iPhone 14 round's journeys (T168, 2026-12-15)

Swift and the test plan only; no Kotlin or Compose source changed, so no chrisbanes skill applies. Reviewed against the
pipeline's own rules (`app/perf/README.md`, `orchestrate_ios.py`'s notes) and the contract's journey
(`contracts/perf-instrumentation.md`).

- `Anchors.swift`, `toggleMetronomeClick` (main's journeys, not this feature's): the metronome settings sheet is closed
  by a drag from its header row (left of the switch, at its height) and the helper waits for the switch to go, instead
  of a drag from 2 % down the sheet's tagged node, which since main's 9f1998db spans the window and put the touch at
  the screen's top edge (the Notification Centre). The timeline and stress journeys use it; the steps they measure are
  unchanged.
- `PadsPerfTests.swift` and `TembraPerf.xctestplan`: `testPads` asks for 80 minutes and the plan's maximum is 4,800 s,
  the default for every other test still 3,600 s. The contract's fourteen steps and its sections are unchanged; the
  allowance follows the measured 202 s an iteration (`screenshots/NOTES.md`), under `orchestrate_ios`'s 90-minute
  window for one invocation, whose comment now names the phase.

No finding.

## The iPhone round in parts, and the pads sections XCTest loses (T168, 2026-12-16)

Python (the pipeline), Swift comments, one Swift test and the test plan; no Kotlin or Compose source changed, so no
chrisbanes skill applies. Reviewed against the pipeline's own rules (`app/perf/README.md`, the notes in
`orchestrate_ios.py` and `collect_ios.py`), the contract's journey (`contracts/perf-instrumentation.md`) and the
owner's two decisions of the morning: the pads sections XCTest does not deliver on the phone are reported instead of
failing the round (the recommended option), and a test that does not end inside its hour is split and its parts run
one after another (instead of a longer allowance or a shorter journey).

- `collect_ios.py`: `_REQUIRED_SECTIONS["pads"]` keeps the five sections every phone pass delivered (open, step
  toggle, sounding step, kit change, pattern clip draw); `pads.stepPaint`, `engine.padToSound` and
  `engine.editToSound` join `pads.formChange` in `_EXPECTED_SECTIONS["pads"]`, whose note now records the phone's
  evidence (rounds 20261215T163616Z and 20261215T211407Z, the single passes with and without Compose's frame
  signposts). `pads-load` still requires the painted row; Android still requires all eight. The warning names what a
  round lacks.
- `collect_ios.join_parts`: the parts' entries joined test by test, measurements in part order; a metric that some
  part lacks is left out with a warning (each part keeps its own first iteration's signposts, as XCTest does within a
  test), a test that some part lacks is a failed collection. Pure, as the module's other parsing.
- `orchestrate_ios.py`: `JOURNEY_PARTS` (timeline and pads, two each), `part_iterations`, `Invocation.part_of` /
  `iterations` / `measures`; `round_invocations` takes the round's iteration count; a part's invocation passes
  `TEST_RUNNER_TEMBRA_PERF_ITERATIONS` through the injectable runner's `env` and writes it at the top of its log; the
  bundle filter uses what an invocation measures; parts are joined before `collect_round`. Retries, the passcode
  wait and the trust wait stay per invocation, so per part. Too few iterations to share stay one invocation with no
  environment.
- `PadsPerfTests.swift`, `TembraPerf.xctestplan`, `Metrics.swift`: yesterday's 80-minute allowance and the plan's
  4,800 s maximum are gone (every test has the hour again); the comments say why the test runs in parts.
- Tests first (`app/perf/tests`): the pads requirement and the phone's round recorded with a warning; joining parts,
  a metric one part lacks, a test one part lacks; the parts' invocations, their environment, their bundles joined into
  one journey of twenty, a part's double failure, the per-invocation trust wait on a part. 472 passed; the one
  failure, `test_inject`'s startup patch, fails the same way without these changes.

No finding.

## 2026-12-22: the journeys read a pill's label where the tree splits it (T147)

Skills: `kotlin-api-design` (function ownership), `kotlin-control-flow` (the fallbacks).

- `Anchors.labelOf(tag)` is a `UiDevice` extension beside `anchor` and `tap`, in the object that owns the journeys'
  ways of finding a tagged node: the one place that knows how a tag maps to a node, now also to its label. It is no
  member of a journey, since both the Timeline and the Pads journeys read a pill.
- The label is an ordered fallback over three nullable reads (the node's description, its text, the first description
  under it), as an elvis chain with each empty string turned into null; a node gone stale between the find and the
  reads is no label (null), and the callers keep their own answer to "no label": `TimelineJourney.setTempo` fails the
  journey loudly with what it read, `PadsJourney.barMillis` keeps its documented fallback to the demo's 124 BPM.
- Checked on the device that made the case: the dump of the Pixel 6 Pro (Android 17) shows the split pill; the
  generator's run with the change is the test (NOTES, T147).

No finding.

## 2026-12-22: the Pads journey closes its overflow sheet until it is gone (T168)

Skills: `kotlin-control-flow` (the bounded retry and its failure), `compose-ui-testing-patterns` (waiting on an
observable condition instead of assuming an input landed).

- `PadsJourney.closeOverflowSheet` replaces a Back followed by an unchecked wait: the condition (the sheet gone) is the
  loop's exit, the input is repeated only while the condition is false, and the bound (three presses) ends in an
  `AssertionError` that names the sheet, as the journeys' other waits do (`toggleMetronomeClick` checks its sheet the
  same way). Back is pressed only while the sheet stands, so a press can never navigate away from Pads.
- The cause is proven, not guessed: the Pixel's logcat shows the Back delivered 50 ms before the menu's pop-up window
  was removed, with the sheet still searched for 2 s afterwards (NOTES, T168).

No finding.

## 2026-12-25: the drum sequencer hidden from release builds (owner's request)

Skills: `kotlin-api-design` (where the build's decision lives), `compose-state-and-effects` (the switch as a
composition local, the hidden destination's fallback), `compose-component-design` (what a hidden control leaves),
`compose-focus-navigation` (Enter when it opens nothing), `compose-ui-testing-patterns` (the tests' seam).

- One decision, `drumSequencerShown(debugBuild, measurementBuild)` in common code with a host test, and one switch,
  `DrumSequencerInRelease`. The platforms only supply their facts at the leaves: Android's `BuildConfig.DEBUG` and
  `PerfBuild.PERF_ENABLED` (`AndroidDrumSequencerShown`), iOS's `Platform.isDebugBinary` (Xcode's Debug links a debug
  framework, Release and Perf a release one) and `PerfBuild.PERF_ENABLED` (`IosDrumSequencerShown`). Swift is not
  touched: the menu bar's sections read the same value in Kotlin.
- The screens read `LocalDrumSequencerShown` (static: it never changes while the app runs). Its default is the
  feature as built, so every existing test and preview keeps its meaning, and the roots (`App`, `MixerWindow`) take
  the value as a required parameter, so no root can forget it.
- The shell is the one gate on navigation: the hidden destination is out of the bar's and rail's items, and every
  route (`select`, `onSelectDestination` for the Timeline's and track settings' requests, the shell's shortcut
  targets) goes through the shown list. A `LaunchedEffect` keyed on the list and the selection returns a saved back
  stack that stood on Pads to Timeline.
- The drum header's button leaves its 44 dp (36 dp expanded) place empty, so the header does not change its layout;
  menus, the overflow and the assistive actions drop their rows; the kit row keeps its text without the click.
- Enter on a selected pattern clip declines (`editPattern` returns false), so the key reaches a focused control as it
  does without a pattern clip; on the clip itself Enter and a double tap select.
- Tests drive the plain content composables with the local set to false (Timeline screen, lane, track settings,
  shortcut sheet) and one shell test over the real `ShellViewModel` for the items, Ctrl+4 and a drum track's header.

No finding.
