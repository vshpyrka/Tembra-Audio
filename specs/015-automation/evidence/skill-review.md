# Feature 015 — skill review (contracts/skills-and-audit.md part B)

One section per phase, written when the phase's review task ran. A row is one finding: the file, the skill that owns
it, the rule, what was found, what was done. `CORE` is `app/shared/core/src/commonMain/kotlin/audio/tembra/core`, `UI`
is `app/shared/ui/src/commonMain/kotlin/audio/tembra/ui`, `ENG` is
`app/shared/engine/src/commonMain/kotlin/audio/tembra/engine`.

## Phase 2, the model, the engine seam and the session (T045, 2026-12-23)

**What was reviewed.** The phase's diff `889cd74b..05386ed8`, scoped to `app/`: 81 production files in `:shared:core`
(`automation`, `curve`, `project`, `effects`), `:shared:engine` (the seam and both actuals), `:shared:data` (the
migrations, the validator, the codec) and `:shared:ui` (`session`, `automation/AutomationCopy.kt` and
`AutomationMark.kt`, and the `when`s the phase extended in `effects`, `timeline`, `pads`).

**How.** A read-only agent of this session did the reading: it routed the files through `using-chrisbanes-skills`,
loaded `kotlin-api-design` (with its references on functions, value classes and multiplatform boundaries),
`kotlin-control-flow` and `kotlin-concurrency-and-flow` (with its references on structured concurrency and on flow
state and events), read the 21 files of `CORE/automation`, the nine edit files, the seam's six files and
`AutomationEngineSync.kt`, `AutomationTelemetry.kt`, `LiveValue.kt`, `LiveSettings.kt` and `AutomationMapper.kt` in
full and the others as their phase diffs, and compiled nothing. I read the cited lines of every finding while fixing
it, and ran the lanes named at the end of this section.

### Findings

| # | File | Skill | Rule | What was found | What was done |
|---|------|-------|------|----------------|---------------|
| 1 | `CORE/automation/AutomationCurve.kt` (`holds`, `clamped`), `ENG/FakeAudioEngine.kt` (`accepts`) | `kotlin-api-design` | A domain type states its own contract, and the fake holds to what the engine refuses | **A defect.** A place at +∞ passed `holds` and survived `clamped` (a document can spell one, `1e999`), while the engine refuses a place that is not finite and with it the whole table; the fake refused only a place that is no number, so no host test could see it | `holds` fails on an infinite place, `clamped` drops such a point, the fake uses `isFinite`. New cases, each seen failing against the old lines (runs 0056, 0057): `AutomationCurveTest.aPlaceIsFinite`, two lines in `whatADocumentHoldsIsReadForgivingly`, `AutomationReadingTest.aPointAtNoFinitePlaceIsDropped`, and "a place that is not finite" in `TestAutomation.refused`, which the fake's test and both native tests walk |
| 2 | `CORE/project/AutomationEdits.kt` (`unresolved`) | `kotlin-control-flow` | No hard cast where the type can be asked | `(target.rack as RackTarget.Track).id` on the branch where the rack is not found, true only because the master always has a rack | A `when` over `target.rack` with a guard: a track the project does not hold is `UnknownTrack`, anything else goes on to the effect |
| 3 | `CORE/automation/ProjectAutomation.kt` (`withTrack`) | `kotlin-control-flow` | A parameter carries the type the function needs | `withTrack(owner: RackTarget)` began with `as?` to get the track's id back out | `withTrack(id: TrackId)`; its five callers pass the id they hold |
| 4 | `CORE/effects/EffectSerializer.kt` (`deserialize`) | `kotlin-control-flow` | No `else` over a closed type | `else ->` over `JsonElement?` for the effect's automation | The three cases are named (`is JsonArray, is JsonObject, is JsonPrimitive`) |
| 5 | `CORE/automation/{Track,Master,Effect}AutomationSerializer.kt`, `ProjectAutomation.kt` (`hasAutomation`, `withPlain`), `CORE/project/ProjectDocument.kt` | `kotlin-api-design` | The smallest public surface | Three serializers, two lookups and two version constants were public with no reader outside `:shared:core` (the constants none outside their file) | The serializers, `hasAutomation` and `withPlain` are `internal`; `VERSION_WITH_DRUMS` and `VERSION_WITH_AUTOMATION`, both added in this phase, are `private` |
| 6 | `CORE/curve/Bend.kt`, `AutomationCurve.kt`, `AutomationSplice.kt`, `AutomationEdits.kt` | `kotlin-api-design` | One owner for one rule | "A bend as a point stores it: nothing for the straight line" was written four times under three names | One `internal fun Bend.stored()` on `Bend`; the three copies call it |
| 7 | `UI/session/AutomationTelemetry.kt`, `AutomationMapper.kt`, `UI/automation/AutomationCopy.kt`, `AutomationUiMapper.kt`, `ProjectAutomation.kt` | `kotlin-api-design` | One owner for one rule | "The curve a setting follows now" (on, and for a knob only while its effect uses the setting) had two owners, one with `if (target is EffectKnob)`; the look-up of an effect in a rack was written six times | `Project.followed(target)` in `ProjectAutomation.kt` (a `when` over the four targets) and `Project.effect(rack, id)` in `ProjectDerived.kt`; the telemetry, the mapper, the copy and the lane's mapper use them. `RackController` and `EffectsEngineSync` keep their own private look-ups: feature 013's files, not this phase's |
| 8 | `CORE/automation/EffectSettingScale.kt` (`of`) | `kotlin-api-design` | A total function says so | `scales[setting] ?: EffectSettingScale(setting)`: a fallback that can never run, since the map holds every setting of every type | `scales.getValue(setting)` |
| 9 | `UI/session/AutomationMapper.kt` (`curve`) | `kotlin-api-design` | Named arguments where several of one type follow each other | The effect's `EngineCurve` was built from eight positional arguments, two `Int`s and two `Float`s among them | The arguments are named |
| 10 | `CORE/project/ProjectEditor.kt` (`handedOver`) | `kotlin-control-flow` | A guard in place of an `if` inside a branch | `is Applied -> if (moved.isEmpty()) result else …` | `is EditResult.Applied if moved.isEmpty() -> result` and a second `Applied` branch |
| 11 | `AutomationEdits.kt` (`addPoint`) | `kotlin-control-flow` | Branches with one result are one branch | Two branches gave the same plain point | One condition (`before == null \|\| after == null \|\| bend == null`) |
| 12 | `AutomationEdits.kt` (`removed`) | `kotlin-control-flow` | No second look-up of what the caller resolved | `removed` asked the project for the scale again and carried a null branch for it | `removePoints` and `clear` pass the `Setting` they resolved |
| 13 | `UI/automation/AutomationCopy.kt` (`undone`, `redone`) | `kotlin-api-design` | No public function without a caller | Both had only a test for a reader: the screens word an undone step through `EffectsCopy.undone(change, project)`, which names `AutomationChanged` itself | Removed; `AutomationCopyTest` asserts the same sentences through `EffectsCopy` |
| 14 | `UI/session/AutomationEngineSync.kt` | `kotlin-api-design` | A callback is named for what it does | The constructor's `plain` read like the project's look-up `plain(target)` beside it | `sendPlain`, at its declaration, its call and `ProjectSession`'s argument |
| 15 | `UI/session/ProjectSession.kt` (the class's KDoc) | `kotlin-concurrency-and-flow` | Every launch site is named, and so is the absence of one | The KDoc named the racks' and the drums' threading and said nothing of automation | A paragraph: no launch site, scope, flow or channel; the sync is called on the caller's thread; the table follows the racks' bind |
| 16 | `CORE/automation/AutomationWrite.kt` (`holds`) | `kotlin-api-design` | One owner for one number | `if (atPlace > 2)` beside the curve's private `MAX_AT_ONE_PLACE` | The constant is `internal` and the write uses it |
| 17 | `CORE/curve/Bend.kt` (`moulded`) | `kotlin-api-design` | A public function is total over its parameter's type or says where it is not | `moulded(Float.NaN)` threw from `Bend`'s `require`, on a path a drag can feed | A height that is no number leaves the bend as it is; `BendTest.mouldedToNoNumberIsTheBendItself` |

### Seen beside the three skills

| File | What was seen | What was done |
|------|---------------|---------------|
| `UI/session/AutomationEngineSync.kt` (`knobs`) | Every step of a knob's drag (`AdjustEffect`, at the pointer's rate) walked every curve of the project to find that the table had not changed | The table is looked at only when the effect uses a setting it did not, or stops using one (`usesAnother`, a loop over the type's settings that allocates nothing). `AutomationEngineSyncTest.aChangeThatMakesAnEffectStopUsingASettingOrUseItAgainSendsTheTable` still passes |
| contracts/document-and-session.md §5, the row "Undo, redo, opening the transport" | The row said `setAutomationTable(all, withNextArrangement = true)` for an undone step; the session pairs the table with the arrangement only when the step changed the tracks' order and otherwise sends it last, after every value the step restored (rule 2 of the same section) | The row is now two rows that say what the session does and why; `AutomationEngineSyncTest` already pinned it (`undoAndRedoOfACurvesEditSendTheTableAfterTheValuesTheStepRestored`, `undoOfAMovedTrackPairsTheTableWithItsArrangement`) |
| `ProjectSession` (`restore`) | Undo and redo send every changed curve's points on the main thread | Stands: the contract's choice (§5), bounded by 4 000 points a curve and packed once per list. Looked at with figures in the performance session (T136 onward) |
| `ProjectSession` (`audiblePlace`) | The audible place uses the document's tempo during a tempo drag | Stands: the existing convention, as Pads reads it |

### Read with no finding

- `kotlin-api-design`. `AutomationPoint` (three fields, a data class; `Beats` stays unboxed), `AutomationTarget`
  (sealed, four cases, no pan for the master, `owner` derived and not stored), `AutomationWire` (`internal`; its
  `when` names every `JsonElement` case), the three holders (an empty one can be built, but every production path
  stores through `orNull()` or `None`), the three scales' objects (`held` is `internal`, a value that is no number is
  handled in every function), `PointPlacement` (rounds as `Snap` does), `SettingKey`, `SettingScale`, `TravelLaw` (its
  order is pinned by `AutomationBufferTest`), `BendPair`, `BendSerializer`, `MutableCurve.bendTo`, the seven edit
  types (each carries a place and never a value the editor can compute), and the phase's added fields (appended,
  with defaults). The seam: no new `expect`/`actual`, no platform type in a common signature, no suspending call,
  setters return `Unit` as `setArrangement` does, both actuals only translate, the Android buffer's offsets match
  the sizes its KDoc states. `AutomationSplice` was walked with a sudden change at `from`, a point exactly at `to`,
  a one-point write and a setting without a curve: no fraction divides by zero and no place gets a third point.
- **Standing.** The look-ups in `ProjectAutomation.kt` are extensions on `Project`, not members, where the skill's
  function-ownership table prefers a member for behaviour that reads only its receiver: they follow
  `ProjectDerived.kt`, which keeps `Project` a plain document type, and the file's comment says so.
- `kotlin-control-flow`. `ProjectEditor.apply` (seven new branches, exhaustive without `else`), `AutomationEdits`
  (every edit resolves first and returns early; indices and counts are checked before use), `ProjectChange`
  (`curveChange` is a subjectless `when` over unrelated conditions, the right shape), the six `when`s of
  `AutomationCopy` and `AutomationMark`, the three of `AutomationMapper`, `AutomationEngineSync.apply` (exhaustive
  over `ProjectEdit`), `ProjectSession`'s `applyToEngine`, `pushPlain`, `coalesces`, `audiblePosition` and
  `audiblePlace`, and the `when`s the phase extended in `EffectsCopy`, `RackController`, `TimelineViewModel`,
  `TimelineCopy`, `PadsViewModel`, `DrumsEngineSync` and `EffectsEngineSync`. `TrackAutomationSerializer` keeps an
  `else -> null`, rightly: a setting's key is open input. A scan of every added line found no `!!`.
- `kotlin-concurrency-and-flow`. `AutomationEngineSync` is a plain class with no scope, coroutine, flow or `init`;
  each of its nine call sites in `ProjectSession` runs on the session's main dispatcher, the one in the racks' bind
  after `withContext(engineDispatcher)` has returned; while that bind runs the sync is given no handle.
  `bindTransport` runs under `NonCancellable` and the transport's mutex, and the bind resets its flag in a
  `finally` with no `catch`, so no cancellation is swallowed. `AutomationTelemetry`, `LiveValue` and `LiveSettings`
  hold no coroutine or flow; a reader's fields are confined to the drawing thread and a read allocates nothing
  between edits. No `GlobalScope`, `runBlocking`, raw thread, new scope, `SharedFlow`, `Channel` or `stateIn` in any
  added line.

### Not checked in this review

- The C++ beyond the validation of a curve (`automation_host.cpp`): the engine's own review is the main-thread and
  callback audit of T151.
- `AutomationTelemetry.valueOf` hands out a new reader on each call, so a caller must remember it: Phase 3's
  callers are checked in Phase 3's review (T062).
- Contract rows with nothing to read yet: `AutomationRecorder`, `AutomationAckWatcher`, the controller's step timer.
- Code around the changes that this phase did not touch.

### Lanes run on the fixes (through `gradle-run`, `--warning-mode all`)

- Run 0056, the new cases against the old lines: `AutomationCurveTest.aPlaceIsFinite`,
  `whatADocumentHoldsIsReadForgivingly` and `AutomationReadingTest.aPointAtNoFinitePlaceIsDropped` failed, as they
  should. Run 0057, the fake's old rule: `theEnginesArgumentRulesRefuseACurveAndLeaveTheOneBeforeIt` failed.
- Run 0058, with the fixes: `:shared:core` 1 026 tests, `:shared:engine` 118, `:shared:data` 241, `:shared:ui`
  1 266, no failure, no warning.
- Run 0059, after the knob step's change: `:shared:ui:testAndroidHostTest` again, with
  `:shared:ui:compileAndroidDeviceTest` and `:androidApp:compileDebugAndroidTestKotlin`: exit 0, no warning.
- The native half of finding 1 ("a place that is not finite" through JNI and cinterop) runs with the engine's
  device test and `checkIos` (T044).

## Phase 3, the lane on the Timeline (T062, 2026-12-23)

**What was reviewed.** The phase's working tree against `b19d2ccd`, scoped to `app/`: the new package
`UI/automation` (the view state and its store, the controller, the mapper, the lane, its drawing, its gestures, its
header's three parts, the strip, the mark's modifier, the callbacks and the small types), the diffs of `UI/timeline`
(`TimelineViewModel`, `TimelineScreen`, `TimelineScreenContent`, `TrackRow`, `TrackLane`, `TrackList`, `TrackMenu`,
the two headers, `GainReadout`), `UI/mixer` (`MixerWindowViewModel`, `MixerWindow`, `MixerWindowContent`,
`MixerSheet`, `MixerStripRow`, `MixerStrip`, `StripUi`), `UI/designsystem/Fader.kt`, `UI/curve/CurveHandle*.kt`,
`CORE/timeline` (`LaneLayout`, `RowKind`, `RowGeometry`), the `uiTest`, host and device test classes of T046 to T051,
and, ahead of Phase 4, the thinning files (`CORE/curve/ThinPoints.kt`, `UI/devtools/ThinningState.kt`,
`ThinningPanel.kt` and the curve gallery's diffs), which were in the tree already.

**How.** A read-only agent of this session did the reading: it routed the files through `using-chrisbanes-skills`,
loaded `compose-state-and-effects`, `compose-performance`, `compose-animations`, `compose-component-design`,
`compose-focus-navigation`, `compose-ui-testing-patterns`, `kotlin-api-design`, `kotlin-control-flow` and
`kotlin-concurrency-and-flow`, answered ten checks I had named (the callers of `AutomationTelemetry.valueOf`, the
row's transition, the controller, the store, stability, the lane's gestures, the components' shapes, control flow,
the tests, accessibility) and compiled nothing. It found two defects, eight breaks of a rule, four small things and
three notes on the thinning. I read the cited lines of every finding while fixing it, wrote the test of each finding
that has behaviour before its fix, and ran the lanes named at the end of this section.

### Findings

| # | File | Skill | Rule | What was found | What was done |
|---|------|-------|------|----------------|---------------|
| 1 | `UI/mixer/MixerWindowViewModel.kt` | `compose-state-and-effects` | The screen's state holder produces the state its controls show (contracts/skills-and-audit.md: "the value a control holds in composition comes from the session's position at 10 Hz"; FR-039) | **A defect.** The window's state was mapped from the session's state and the store alone; `PlaybackState.Playing` carries no position and the session emits nothing while it plays, so in the mixer window a pan that follows a curve stood still during playback, the fader's spoken value was stale and a key's step started from the stale value (the fader's handle was right, drawn from its source) | A third flow, `whilePlaying`, ticks every 100 ms (`POLL_MILLIS`) while the session plays and maps the state again; `channelFlow` with `collectLatest`, both stable, where the review's sketch used `flatMapLatest`, which is experimental in coroutines 1.11.0 (Context7 consulted). `MixerWindowViewModelTest.aStripsValueFollowsItsCurveWhileTheProjectPlays` first (red in run 0071: `Pan(0)` where `Pan(50)` was due): a pan from 0 to 100 over eight beats reads 50 at beat 4 and 75 at beat 6, and after a pause the transport is read no more |
| 2 | `UI/automation/LaneGestures.kt` | `compose-ui-testing-patterns`, contracts/automation-ui.md §5 ("Two fingers: left to the timeline"), SC-002 | A gesture's rule holds for every order of its pointers | **A defect, low.** Both waits watched the first finger only: a second finger that came down and lifted before the first, neither passing the slop, left a tap, which added a point, selected one or cleared the selection | The handler counts the most fingers down at once since the gesture began, in a second watch on the initial pass inside the same `pointerInput` (launched undispatched, so it sees the first event too); more than one finger is no tap, and a held point is not consumed for two. No distance arithmetic was added, so `AutomationToolkitOnlyTest` stands. Three cases first: `twoFingersDownAndUpWithoutMovingAreNoTap` (four places, either finger lifting first; red in run 0071: "finger 1 lifted first, added a point"), `aSecondFingerOnAHeldPointMovesNothingAndIsNoTap` and `aDragThatIsCancelledSettlesOnceWithItsMovesSoFar` (these two passed against the old lines and pin what was true by reading) |
| 3 | `UI/automation/LaneHeader.kt` (`DrawnValue`) | `compose-performance`, deferred reads | No snapshot state is written in the draw or the layout phase (contracts/skills-and-audit.md part A) | The widest value written so far was a snapshot state written in `drawWithContent` and read in `layout`: bounded (it only grew) and commented, but against the contract as written, and no test gave the source a value wider than the composed one | The source is read where the text's place is measured as well as where it is drawn: the frame's tick is read in both blocks, the source is asked once a frame between them (`writtenAt` keeps the frame it asked at), and the widest value is a plain field written in layout. No snapshot state is written in either phase; the cost is that the value's own node is measured again at each frame while the project plays, with the same size but for the frames at which the room grows. `LaneHeaderTest.aPlayingValueWiderThanTheComposedOneIsGivenItsRoomOnce` (a silent track's "−∞" with a source at −45.3 dB: the value's place grows to the width that text needs, the name gives way by as much, and a value that crosses back and forth moves nothing again). The value's semantics stand outside the layout that makes the room, so the node's bounds are its whole place (the case read the composed text's 63 px of 164 until they did, run 0074). The case holds what the old lines did too, by reading: it was not run against them, since what changed is how the room is given, not that it is |
| 4 | `UI/automation/LaneHeader.kt` (`DrawnValue.layoutOf`), `CORE/automation/SettingScale.kt` | `compose-performance` | A drawn readout's string is rebuilt only when its shown digits change (contracts/skills-and-audit.md part A; contracts/automation-ui.md §10) | The header compared the float and then wrote the words: on any ramp one `String` a frame for each open lane. The gain's readout quantises first (`GainReadoutText`); the scale had nothing to quantise with | A new member, `SettingScale.shownAs(value): Int`, "the same for two values exactly when `format` writes them alike", on the three scales and, through `SettingUnit.shownAs`, on every effect's setting (hertz and kilohertz, tenths of a millisecond and whole ones counted apart); the header compares it before it writes. data-model.md §1.5 names the member. `SettingScaleTest.twoValuesAreShownAsTheSameNumberExactlyWhenTheyReadAlike` sweeps each scale of the three settings and of every knob of the five effects in 20 000 steps, with the ends, the default, values outside the range, both zeros and no number, and holds the two to each other in both directions; `LaneHeaderTest.aGlidingValueIsWrittenOnlyWhenAFigureOfItsReadoutChanges` (twelve frames inside one tenth of a decibel write nothing, the frame that crosses writes once). These cases were written before the member and the header's change and could not be seen red apart from not compiling: the member did not exist |
| 5 | `UI/timeline/components/TrackRow.kt` | `compose-animations`, content lifecycle | What leaves stays composed until its transition has ended (FR-057: a lane opens and closes by its row growing and shrinking) | On closing, the lane and its strip left at the first frame, the clips' area dropped at once and the row then shrank over bare ground; the tests looked only after the transition | The row keeps the lane it had while it closes (`transition.currentState \|\| transition.isRunning`, read at the transition's ends only): the lane stays on show, locked, its strip's switch and Close are drawn and send nothing, and the clips are the track's own again from the moment the lane is asked to close. `TimelineAutomationTest.whileTheRowClosesItsLaneStaysOnShowAndTakesNothing` (four frames in: the row is between its heights, the lane and its setting are there, a click on Close is no command; after the transition they are gone). **For the owner's eye** (T061, T159): this is what is seen for the transition's length in a part that is new |
| 6 | `UI/automation/AutomationViewStore.kt` | `kotlin-concurrency-and-flow`, flow state | A state's transform goes through `update` | `update` and `state(project)` read the value, worked on it and wrote it back by hand, safe only by the "main thread only" comment on an app-scoped object; the racks' and the pads' stores use the atomic form | `_states.update(transform)` and `_states.updateAndGet { it.reconciled(project) }`; `reconciled` gives the state itself back when nothing is dropped, so nothing is emitted then (`AutomationViewStoreTest`, twelve cases, unchanged and green) |
| 7 | `UITEST/automation/AutomationLaneGestureTest.kt` | `compose-ui-testing-patterns` | A gesture's cancel path and its second pointer are part of its behaviour | No case cancelled a gesture or used a second pointer; `onSettle` running exactly once was pinned for the release alone | The three cases of finding 2. The cancelled drag is run where the platform's test input can cancel pointers (`testInputCancelsPointers`, as the pads' tests do; not on iOS) |
| 8 | `UI/session/LiveValue.kt`, `LiveSettings.kt`, `AutomationTelemetry.kt` | `compose-performance`, stability | `LiveValue` and `LiveSettings` must be reported stable where they are passed (contracts/skills-and-audit.md part A) | None carried `@Stable`; at run time nothing was wrong (strong skipping compares by identity and both readers are remembered), but the compose report would list them | `@Stable` on the three, each with the line that says why it is true (passed by identity, read in the draw or layout phase only). **Standing, for the report of part B step 6:** `:shared:core` is built without the Compose compiler and the project has no stability configuration, so `TimelineViewport`, `TimeSignature` and `SettingScale` will read as unstable where a composable takes them directly (`AutomationLane`, `LaneSettingButton`), and so will the private `LaneHelp(frame: LaneFrame)`; each gets its line when the report is made |
| 9 | `UI/timeline/components/TrackRow.kt` (`grownHeight`) | `compose-performance` | A modifier built in composition is remembered when its inputs are stable | A new layout lambda at every composition of the row, which composes at each frame of a scroll or a zoom and ten times a second while the project plays (cost not measured) | `remember(closedHeight, openHeight, growth) { Modifier.grownHeight(…) }`, one for the row's life |
| 10 | `UI/timeline/components/TrackRow.kt`, `UI/automation/AutomationLane.kt`, `LaneDraw.kt`, `LaneStrip.kt` | `compose-performance` | Derived values and lambdas handed down are remembered | The lane composed and redrew ten times a second for `LaneUi.value`, which only the strip reads; at each composition it wrote the scale's three labels and its own name again, made a new place, anchor and text for the selected point's readout, and the strip's switch and Close took lambdas that held the lane (cost not measured) | The lane is given the lane without its playing value (`remember(lane) { lane.copy(value = lane.plain) }`), so it is skipped from one tick to the next; the labels are remembered on the scale (a setting has one scale for the app's life: `EffectSettingScale.of` is cached, so the old comment's reason did not hold), the name on its five parts, the readout's place, anchor and text on what they are made of; the strip's lambdas hold the setting and the row |
| 11 | `UI/automation/LaneStrip.kt` (`onClick = {}`) | `compose-component-design`, accessibility | A control does what it says | The setting button is a button that says "choose a setting" and does nothing until the settings list exists | **Left, with its end named:** the button is the lane's readout in this story and its list is US4's (T089), which gives it its action; the file says so. Nothing ships between the two: the feature merges whole |
| 12 | `UITEST/automation/TimelineAutomationTest.kt` | `compose-ui-testing-patterns` | No assertion that cannot fail | `assertTrue(screen.value.isPlaying)` on the test's own state, which no callback of that test changes | Removed; the reads of the transport before it are the check |
| 13 | `app/androidApp/src/androidTest/…/MemoryLeakTest.kt` (`openAndCloseALane`) | `compose-ui-testing-patterns` | A wait names what it waits for | After Close, a fixed sleep and a `find` of the track's menu button, which is there whether the lane is open or not | A wait for the lane's anchor to be gone (which, since finding 5, is when the row has shrunk) |
| 14 | `UITEST/automation/TimelineAutomationTest.kt` (`setScreen`) | `compose-state-and-effects` | State made in composition is remembered | `SnackbarHostState()` built anew at every composition of the test's content | `remember { SnackbarHostState() }` |
| T-a | `CORE/curve/ThinPoints.kt` (`within`) | `kotlin-api-design` | A function's result holds to the type it feeds | Every point of a run at one place was kept, so three or more samples at one place came out as three or more points, where a curve holds two at a place | Of three or more at one place the first and the last are kept (the value the place is reached with and the one it is left with), and no line is measured between two points of one place. `ThinPointsTest.threeOrMoreAtOnePlaceKeepTheirFirstAndTheirLast` first (red in run 0071: 6 kept where 4 were due); the random walks' case, which had held every such point to be kept, follows the new rule (it failed in run 0072 for that reason alone) |
| T-b | `CORE/curve/ThinPoints.kt` (`atMost`) | `kotlin-control-flow` | A loop has an end for every input its `require`s let in | With an endless height (a value of −∞ in the run) and more sudden changes than `most`, the doubling never ended | The loop also ends at the largest tolerance there is. `ThinPointsTest.aRunWithAnEndlessHeightStillEnds`; its red was not shown, since without the guard the case does not fail but hangs |
| T-c | contracts/curve-toolkit-additions.md §2 | `kotlin-api-design` | The contract lists what the type offers | The table named one member; the class has three | `within(first..last)` and `atMost` are in the table, with the rule for three or more at one place and the two new tests |

### Checked and found in order

- `compose-state-and-effects`. `AutomationViewState` is an immutable value with pure transitions, and `reconciled`
  returns itself when nothing is dropped. `AutomationViewStore.state(project)` writes as a side effect (the project's
  id, a reset, the reconciled state) and is never called from composition: its callers are the two ViewModels and
  the controller, and inside their `combine`s it converges after at most one more pass, since `reconciled` only
  removes. `AutomationController` is a plain class with no scope, timer or `init` launch; every command reads the
  project at call time, and `addPoint` checks the lock, the 4 000 points and a place that already holds two before
  it sends, so no edit comes back refused; `closeLane` settles first. The "curve full" notice goes through the
  ViewModel's existing buffered channel with one consumer. `AutomationUiMapper` is a pure mapping, and a setting that
  no longer resolves falls back to the row's volume. The three seams hold: `TimelineScreen` passes the ViewModel's
  one `AutomationCallbacks` and its telemetry, `TimelineScreenContent` takes state, callbacks and telemetry, and no
  component takes a ViewModel, the session or the store. `TrackList`'s `listState` is hoisted with a remembered
  default, `layoutInfo` is read in callbacks and effects only, and the geometry is remembered on the rows' kinds and
  the lane's layout. The lane reads what its long-lived pointer handler needs through `rememberUpdatedState`.
- `compose-performance`. The two callers of `AutomationTelemetry.valueOf` remember their reader with the right keys
  (`TrackRow` on the telemetry, the lane's setting and whether it plays; `MixerStrip` on the telemetry, the volume's
  setting, its switch and playback). `LiveValue.read` is called in draw lambdas only (`Fader`, `GainReadout`) and,
  since finding 3, in the header's layout and draw blocks. `Fader`'s frame tick exists only with a source, and the
  value on show is a plain holder written in draw. `GainReadoutText` quantises before it formats. The lane is one
  draw node; `LaneFrame.write` is skipped when the curve and the view are unchanged (`AutomationAllocationTest`
  holds that to no allocation); `PerfTrace.section` is inline; the selection's growth is a state read in draw. The
  row's growth stays a `State` read in `layout` and, through `clipAlpha`, in `TrackLane`'s draw, so no frame of the
  transition composes; the dim layer is one `saveLayer` in the form the file already had. `Modifier.automationMark`
  is `drawWithContent` alone. The `@Immutable` promises on `LaneUi`, `ControlAutomationUi`, `PointSelection`,
  `PointCursor`, `PointReadout`, `ShowRequest`, `AutomationCallbacks`, `AutomationViewState`, `StripUi` and `TrackUi`
  are true (vals over immutable core types and persistent lists).
- `compose-animations`. One `updateTransition` for the row's height (layout) and the clips' alpha (draw) with the
  theme's duration and easing; a row composed with its lane open starts settled; under reduce motion the duration
  is 0 and it completes on the next frame. The selected point's growth is an `animateFloatAsState` that snaps under
  reduce motion.
- `compose-component-design`, with accessibility. `AutomationLane`, `LaneStrip`, `LaneSettingButton`, `LaneSwitch`
  and `LaneClose`: required parameters first, `modifier` the first optional one and on the root once, primitives in
  and events out, an optional `interactionSource` for hover. The setting button has the role of a button, one
  description and hidden children; the switch has the toggle's own role and state with "Automation", says it is
  disabled and swallows a change when unavailable, and has a tooltip; Close takes its tooltip and its description
  from one string; `LaneHeaderTest` holds the 44 dp targets. `Modifier.automationMark` returns itself for no mark
  and adds no semantics: the control says its mark through `AutomationCopy.marked`. The `live` parameters of `Fader`
  and `GainReadout` are last, optional and null by default. `onAutomation: (() -> Unit)? = null` hides the menu's
  entry where it is not given. `AutomationCopy`'s `notice` and `action` are exhaustive over `AutomationNotice`.
- `compose-focus-navigation`. Only the setting button handles focus here (`focusIdentity`, a ring from the
  interaction source); the phase has no key handling.
- `compose-ui-testing-patterns`. The gesture tests place their touches from the composed density and viewport, with
  a tolerance of one pixel and first moves longer than either platform's slop. The drawing tests replace the tokens
  with pure colours so that a pixel names its layer, and find a line as the centroid of its stroke. The header's
  tests assert semantics first and drive hover through an injected `MutableInteractionSource` on a frozen clock.
  `CountingScale` and `CountingSize` probe implementation details that the contract makes the observable.
  `AutomationToolkitOnlyTest` tests its own patterns against refused and allowed lines. The host tests use
  `StandardTestDispatcher` and no real time.
- `kotlin-api-design`. `LaneLayout`, `RowKind` and `RowGeometry` (`rowNear` handles no rows and NaN; the constants
  are held to the theme's tokens by `AutomationTokensTest`); the small immutable types of `UI/automation`, one per
  file; `AutomationCallbacks` as one `@Immutable` holder with `None`; `AutomationTestTags` as aliases of
  `PerfAnchors`.
- `kotlin-control-flow`. No `!!` and no hard `as` in any new or changed main file; every `else ->` is a branch of
  a `when` without a subject; every `when` over a sealed type or an enum is exhaustive without `else`; the two `as?`
  of the diff are safe casts.
- `kotlin-concurrency-and-flow`. The store and the controller as above; the store's flow joins the Timeline's
  `chrome`, so a store write maps the state again; the mixer window's `stateIn(viewModelScope, Eagerly, initial)`.
- The thinning. `ThinPoints`' two `require`s refuse a bad range and a tolerance that is no number; the stack grows
  to the longest run and nothing is allocated after it. `ThinningState`'s `@Stable` is true (its arrays are guarded
  by a revision the draw reads). `ThinningPanel` puts its modifier on the root once, keys its `pointerInput`,
  consumes a horizontal slop and leaves a vertical one to the page.

### Lanes run on the fixes (through `gradle-run`, `--warning-mode all`)

- Run 0071, the new cases against the old lines: `ThinPointsTest` (three samples at one place),
  `MixerWindowViewModelTest` (the window's tick) and `AutomationLaneGestureTest` (the two-finger tap) failed, as they
  should.
- Runs 0072 and 0073, with the fixes: `ThinPointsTest` 16, `SettingScaleTest` 15, `MixerWindowViewModelTest` 5,
  `AutomationViewStoreTest` 12, no failure, no warning (0072 showed that the random walks' case had to follow the
  first-and-last rule too).
- Runs 0074 and 0075, the lane's screen tests on the Pixel 6 Pro (`AutomationLaneGestureTest`, `LaneHeaderTest`,
  `TimelineAutomationTest`, `LiveControlTest`, `AutomationLaneDrawTest`, `CurveGalleryTest`): 91 tests; the one
  failure, a new case of `LaneHeaderTest` that measured the value's words instead of its place, was the test's, and
  `LaneHeaderTest`'s 20 are green.
- Run 0076, `checkAndroidHost` in full: `:shared:core` 1 030, `:shared:data` 241, `:shared:engine` 118, `:shared:ui`
  1 272, `:androidApp` 26, no failure, no warning.
- Run 0077, `checkIos` on the iPhone 18 Pro simulator: `:shared:core` 1 030, `:shared:data` 249, `:shared:engine`
  176, `:shared:ui` 2 723, no failure.
- Run 0078, `checkAndroidDevice` on the Pixel 6 Pro: `:shared:core` 1 030, `:shared:data` 249, `:shared:engine` 176,
  green; `:shared:ui` 2 717 with 7 skipped and the two failures of feature 014's own tests that the last commit
  before this phase has too (`screenshots/NOTES.md`, rows 69 and 70).
- Run 0084, `:androidApp:connectedDebugAndroidTest` on the Pixel 6 Pro, which `checkAndroidDevice` leaves out:
  58 tests green, `MemoryLeakTest`'s six with the wait of finding 13 among them.

### Not checked in this review

- The compose compiler's report (part B step 6, the final review): finding 8 says what it is expected to show.
- Costs: findings 9 and 10 name work done at each composition; no trace was taken. The lane's frames are measured
  with the feature's journeys (T136 to T139).
- Looks. Finding 5 changes what is seen while a row closes and is put before the owner with the lane's first
  captures (T061).
- Keys, focus order and the lane's semantics tree (the points' nodes, "Add point at playhead"): US8's (T116, T117,
  T122), not built yet.
- A second finger that takes over a held point's drag (`UI/designsystem/DragByPointer.kt`): the lane places a point
  at the finger's own place, so a hand-over would carry the point to the other finger. Not traced here; it is
  Phase 5's subject (the thousand pinches of T076 and the review of T085).
- The gesture's list of moved points, one for each move (`LaneGestures.kt`): `AutomationAllocationTest` measures the
  lane's frame, not this; with the journeys.
- A tap repeated on a full curve queues one message for each tap, as the Timeline's messages always have.
- Read as context only: `ProjectSession` in parts, `ViewportGestures`, `TembraToggle`, `PlotReadout` (finding 10's
  "the readout is skipped" rests on its parameters).


## Phase 4, recording a control's moves (T075, 2026-12-23)

**What was reviewed.** The phase's working tree against `8436057b`, scoped to `app/`: the recorder and what it
touches in the session (`UI/session/AutomationRecorder.kt`, `WorkingCurve.kt`, `AutomationNotice.kt`,
`AutomationTelemetry.kt`, `ArmedSettings.kt`, the diffs of `ProjectSession.kt` and `AutomationEngineSync.kt`), the
control's menu and its regions (`UI/automation/ControlMenu.kt`, `ControlMenuRegions.kt`, `ControlAutomation.kt`,
`AutomationMarkModifier.kt`), the lane's "Record moves" and the stretch being written (`LaneHeader.kt`,
`AutomationLane.kt`, `LaneDraw.kt`, `WritingSource.kt`), "Show" and the notices (`ShowRequest.kt`,
`ShowAutomationNotices.kt`, `AutomationMessage.kt`, `UI/designsystem/SnackbarOffer.kt`, the diffs of
`AutomationController.kt`, `TimelineViewModel.kt`, `TrackSettingsScreen.kt`, `MixerWindow.kt`), the knobs, faders and
strips that follow a source (`UI/effects`, `UI/mixer`, `UI/designsystem/Knob.kt`), and the phase's test classes in
`commonTest`, `uiTest` and `androidHostTest`.

**How.** A read-only agent of this session did the reading with `kotlin-concurrency-and-flow`, `kotlin-control-flow`,
`kotlin-api-design`, `compose-component-design`, `compose-performance`, `compose-state-and-effects` and
`compose-ui-testing-patterns`; it compiled and ran nothing and did not read `app/engine`. It reported two defects in
the recorder, three ways a notice could be lost or shown late, and twenty-two smaller findings, and named nine things
to verify before trusting. I read the cited lines of each finding, and the engine's `tembra_transport_seek_beats` for
the first thing to verify, which made the second defect wider than reported. The findings with behaviour have a test
that was seen to fail against the old lines (runs 0106 to 0108 below). The mechanical ones (group 3's strokes and
modifiers, the tests' tidying, the contract's wording) were applied by a second agent that edited only the files
named to it and ran nothing; they are checked by the lanes below.

### Findings

| # | File | Skill | Rule | What was found | What was done |
|---|------|-------|------|----------------|---------------|
| 1.1 | `UI/session/AutomationRecorder.kt` | `kotlin-control-flow` | A guard clause is for a case with nothing left to do; FR-032 ("from the moment the control is touched until it is released") | **A defect.** `grip` returned and kept nothing while the project did not play. A finger that went down on an armed control before Play, or stayed down over a pause, began its stretch with its first move as a run of steps: the stretch ended half a second after each rest of the hand, with FR-033's return, under a finger that still held the control | The recorder keeps the hands that are down (`hands`, filled in `grip` before its guards, emptied in `release` and when the project closes, kept over a pass's end); a stretch that a move begins under one is that hand's. Cases `aHandThatWentDownBeforePlaybackHoldsTheStretchItsFirstMoveBegins` and `aHandThatStaysDownOverAPauseStillHoldsWhatItMovesInTheNextPass`; contracts/document-and-session.md §6 has the row |
| 1.2 | `UI/session/AutomationRecorder.kt`, `UI/session/ProjectSession.kt` | `kotlin-control-flow` | A state flag is honoured by every branch that reads what it guards; FR-037 | **A defect, and wider than reported.** While a seek was on its way only a move and the lane's source knew of it: a release, a pause, the end of a run of steps, a second seek and a grip read the place playback was leaving, so a hold was written over a part of the project that was never played with the hand on. The report took the window to end when `audio.seek()` returns; the engine only posts the seek there and its callback takes it at the next block, so the transport reads the old place for up to a block longer, and the watch could take the catching-up for a wrap of the repeat | One place for everything that is written (`here`): from the session's word that it seeks until the transport's block shows that the engine has taken the seek (a block before the one playback was leaving, or at the place asked for; 200 ms at most) it is the place the seek goes to. `jump` says so whether or not a stretch is open; the watch looks for no wrap meanwhile; a stretch that a jump set down and that ends before playback ran through any of it writes nothing. Cases `aReleaseWhileASeekBackIsOnItsWayEndsTheStretchWhereTheSeekGoes`, `aMoveBeforeTheEngineHasTakenASeekBackIsWrittenWhereTheSeekGoes`, `aGripWhileASeekIsOnItsWayBeginsWhereTheSeekGoes`; §6 rule 5 |
| 1.3 | `UI/session/AutomationRecorder.kt` | `kotlin-concurrency-and-flow` | A state slot conflates: two posts in one call deliver one; FR-020, FR-058 | A stretch still open at a pass's end on a setting whose curve was full posted `CurveFull`, and `Recorded` for the other settings took its place in the same call: the message that a setting was left unwritten was never shown | The stretch's end says how it ended (1.7) and its caller posts; at a pass's end the full curve's notice is posted after `Recorded`, so of the two the one that waits is what was not written. Case `aPassThatWroteOneSettingAndFoundAnothersCurveFullSaysTheFullOne`; §6 rule 6 |
| 1.4 | `UI/session/AutomationRecorder.kt` | `kotlin-control-flow` | Each branch of a result is handled or named | The editor's refusal of the pass was dropped: nothing was written, nothing was said and the settings stayed armed. It can only come from points that an undo or a redo brought back under the open pass | `AutomationPointLimit` is said as a full curve, for the first setting of the pass. The editor's other reasons cannot come from a pass the recorder made itself (the places are the transport's, the values are held to the scale); they leave the pass unwritten and unsaid as before. §6 rule 6 has the full curve |
| 1.5, 2.2 | `UI/session/AutomationNotice.kt`, `UI/session/ProjectSession.kt` | `kotlin-concurrency-and-flow`, `kotlin-api-design` | `StateFlow` conflates and `distinctUntilChanged` compares with the last value emitted; a type's notices can be told apart | `CurveFull(target)` had nothing that told two of one setting apart, so a second one posted while the first was on show was dropped by a screen and stayed in the session's state, to come up later elsewhere | `CurveFull(target, serial)`: the session counts these notices. The recorder's case for a full curve posts two and asserts that they differ |
| 1.6 | `UI/session/AutomationRecorder.kt` | `compose-performance` (work per event) | No work that grows with a pass's length at each pointer event | Every move made the working curve of every written setting again from the document, one fit and one list for each finished stretch | The working curves are kept for a document and a number of finished stretches (`working`), and `shown`, `workingCurves` and a stretch's own fit read them. `AutomationAllocationTest`'s new writing frame holds a resting hand's frame to no allocation |
| 1.7 | `UI/session/AutomationRecorder.kt` | `kotlin-control-flow` | Two outcomes are two names | `written()` gave null for a setting that is gone and for a full curve, and `end()` posted `CurveFull` for both | `end()` returns `Ended.Written`, `Full` or `Nothing` |
| 2.1 | `UI/automation/AutomationCallbacks.kt`, `AutomationController.kt`, `UI/session/ProjectSession.kt` | `kotlin-api-design` | A parameter does not turn a function into another one; no API without a caller | `noticeShown()` without its notice took down whatever waited, the form that can take down a newer notice unshown, and only a test called `onNoticeShown` | `onNoticeShown` is gone from the callbacks; `noticeShown(notice)` and `automationNoticeShown(notice)` take the notice, always. contracts/automation-ui.md §11 and contracts/document-and-session.md §7 say so |
| 2.3 | `UI/session/WorkingCurve.kt` | `kotlin-api-design` | A type that is never constructed is not a data class | `WorkingCurve` was a data class used as a namespace for `of` | An `object`; data-model.md's row follows |
| 2.4 | `UI/automation/ShowRequest.kt`, `UI/timeline/TimelineViewModel.kt` | `kotlin-api-design` | Two nullables that only mean something together are one | `from` and `to` were read as "one is null means none" | `ShowRequest(target, stretch: Stretch?)` with `Stretch(from, to)` |
| 2.5 | `UI/session/AutomationRecorder.kt` | `kotlin-api-design` | Arguments of one type side by side are named (Phase 2's finding 9) | The thinner's calls passed two `FloatArray`s and up to three `Int`s by position | Named |
| 2.6 | contracts/skills-and-audit.md | `kotlin-api-design` | The contract names what the code is | `ThinPoints` was listed as a named object; it is a class that keeps its stack of spans between calls | The row says so |
| 2.7 | `UI/designsystem/SnackbarOffer.kt` | `kotlin-api-design` | A declaration carries its own KDoc | `showOffer`'s KDoc stood above another declaration's | Moved, unchanged |
| 3.1 | `UI/session/AutomationTelemetry.kt` | `compose-performance` | contracts/automation-ui.md §16: a live control frame allocates nothing | While a hand moves an armed control each move makes the project on show again, and at the next frame every reader looks once at the new one: a boxed value for a reader of one setting, an array and a target for each knob for a reader of an effect | **Standing, with its reason.** A move is an edit: it makes a new project whether or not a pass is open, and the readers' one look is small beside that. What the contract promises is a frame of playback, and that is now measured in both forms, with and without an open pass: `aFrameOfAControlThatFollowsACurveAllocatesNothing` and `aFrameOfAStretchThatIsBeingWrittenAllocatesNothing` (5.3), no byte on the JVM. The source's reads are measured in the second, which answers the report's question about boxing there |
| 3.2 | `UI/automation/AutomationMarkModifier.kt`, `UI/automation/LaneHeader.kt` (`LaneRecord`) | `compose-performance` | Nothing is built in a draw block that runs at every frame | The armed ring's and the mark's `Stroke` and `LaneRecord`'s ring were built inside the draw lambda | `drawWithCache`, the strokes and the pixel sizes built in the cache block, the draw order and the colours unchanged. `UI/designsystem/FocusRing.kt`, feature 002's, builds a stroke at each call too and is drawn only while a part holds the keyboard's focus: left as it is |
| 3.3 | `UI/automation/ControlMenu.kt`, `ControlMenuRegions.kt` | `compose-performance` | The narrowest callback that gives what is read | `onGloballyPositioned` on every wrapped control, and on every strip and card, ran at every scroll frame to store a height and coordinates that are only read when a menu opens | `onSizeChanged` and `onPlaced`: the same live coordinates, read at the time of the call |
| 3.4 | `UI/automation/AutomationLane.kt`, `UI/automation/LaneDraw.kt` | `kotlin-control-flow` | A question does not write | `passEnds` noted the pass while it answered, so the lane had to ask twice | `passEnds(shown, playing)` asks and `passDrawn(shown, playing)` notes |
| 3.5 | `UI/automation/LaneDraw.kt` | `compose-performance` | A comment says what the code costs | `writeStretch`'s KDoc said a frame's work follows the lane's width; every sample in view is visited and only the path's size follows the width | The KDoc says so |
| 3.6 | `UI/designsystem/SnackbarOffer.kt` | `compose-component-design` | A component that emits layout takes a `modifier` | `TaggedSnackbar` had none | `modifier: Modifier = Modifier`, passed once to Material's `Snackbar` |
| 4.1 | `UI/automation/ShowAutomationNotices.kt`, `UI/tracksettings/TrackSettingsScreen.kt` | `compose-state-and-effects` | State is cleared when it has been shown, not before | A nested screen took the notice from the session and then waited behind a rack's message on the same snackbar (a removal's "Undo" stands up to ten seconds); a user who stepped back meanwhile was shown "Recorded … Show" nowhere | A notice takes the place of what the snackbar shows, as a rack's newer message does (`collectLatest`, and what is on show is dismissed once the notice is claimed). Case `aNoticeTakesThePlaceOfAMessageTheSnackbarShows` (5.1) |
| 5.1 | `uiTest/…/automation/ShowAutomationNoticesTest.kt` (new) | `compose-ui-testing-patterns` | What a screen shows is tested at the screen | `showAutomationNotices` had no test | Five cases over a `SnackbarHostState` and a scripted flow: a notice that still waits is shown and its action reported, one another screen has shown is not, one without an action shows its words alone, a notice takes the place of a standing message, a newer notice takes the place of the one on show |
| 5.2 | `commonTest/…/session/AutomationRecorderTest.kt` | `compose-ui-testing-patterns` | A defect's test fails before its fix | No case took a hand that was down before Play, or a release during a seek, through to the written curve | The seven cases named at 1.1 to 1.5; run 0106 and 0107 show each failing against the old lines |
| 5.3 | `androidHostTest/…/automation/AutomationAllocationTest.kt` | `compose-performance` | The contract's "allocates nothing" is measured | No live control frame and no writing frame | The two cases of 3.1 |
| 5.4 | `uiTest/…/automation/ControlMenuTest.kt` | `compose-ui-testing-patterns` | Selected or toggled is asserted through semantics | The tick of "Record moves" was asserted through the glyph's tag | `assertIsSelected()` and `assertIsNotSelected()` on the row |
| 5.5 | contracts/skills-and-audit.md | `compose-ui-testing-patterns` | The contract names where pixels are read | "Pixels only in `AutomationLaneDrawTest`" was no longer true | The row lists the classes that read pixels and what for |
| 5.6 | `uiTest/…/automation/AutomationLaneDrawTest.kt` | `compose-ui-testing-patterns` | What the draw phase reads is changed on the UI thread | `ScriptedStretch.samples` was changed from the test's thread while frames drew | The changes run in `runOnUiThread` |
| 5.7 | `uiTest/…/automation/ControlMenuTest.kt` | `compose-ui-testing-patterns` | Each kind of pointer has its case | No case for a mouse on an armed control | `withAMouseAPrimaryPressOnAnArmedControlIsAGripAndASecondaryPressIsNone` |
| 5.8 | `uiTest/…/navigation/ShowAutomationTest.kt` | `compose-ui-testing-patterns` | A tag is named once | The literal `"screen.timeline"` | `PerfAnchors.TIMELINE_ROOT`. `openTheMixerSheet` still does what the window in front needs (the sheet's button, or nothing where the mixer is open already): the class runs on phones and tablets alike |

### The nine things to verify

| # | Question | Answer |
|---|----------|--------|
| 1 | Does the transport read the new place when `audio.seek()` returns? | No. `tembra_transport_seek_beats` posts the seek and the callback takes it at its next block; the snapshot says nothing of a seek that waits. Finding 1.2 was fixed for that |
| 2 | Is a `Stroke` built at each frame under a ticking control? | Not measured; 3.2 builds none in a draw block any more |
| 3 | Do `Project.plain` and the source's `beatsAt` and `travelAt` box? | The source's reads allocate nothing on the JVM (5.3's writing frame). The reader's look boxes one value when the project changes, which 3.1 leaves standing. Kotlin/Native was not measured: there is no meter of a thread's allocations in the iOS lane |
| 4 | Does a second `showSnackbar` on one host wait for the first? | Yes: `aNoticeTakesThePlaceOfAMessageTheSnackbarShows` stands a message without an end on the host and passes only because the notice dismisses it |
| 5 | SC-004 in a calm bar beside a busy one | **A defect, found by the probe.** A bar thinned again by itself keeps its own first and last samples, and the lines that reach them from the bars either side were not measured again: a model of the thinning over 60 000 shapes found 229 whose calm bar left the hand by more than 1 % of the travel, 1.39 % at the most. `thin()` now thins those two lines again at the tolerance and counts the bars before again where that kept a sample more; the model's worst is 0.9 % then and no bar keeps more than sixteen. Case `aCalmBarBesideABusyOneIsStillWrittenWithinOnePercent`, with the model's worst shape, failed before (run 0108) and passes (run 0109) |
| 6 | A finger that lands on an armed slider and then scrolls the form | For the walk by hand (T061), with the sliders' own grips, which are T090's |
| 7 | "Show automation" from the mixer window while the main window is not on the Timeline | As the contract has it: the request waits in the store and the Timeline answers it when it is next in front; the mixer window stays. Put before the owner with T061's captures |
| 8 | `ControlMenuTest`'s two cases that look at half the long-press time | They hold while nothing under the touch animates that long, which is so for the knob and the fader they use; noted here in case a control gains a press animation |
| 9 | The cost of 1.6 | Gone with the cache; the pass is measured in the labelled round (T136 to T139) |

### Checked and found in order

The reading agent's own list, which I did not repeat: one launch site for the watch, in the session's scope, stopped
with the last stretch, on `forget` and on a changed document; no `GlobalScope`, `runBlocking` or launch in an `init`;
`take`'s `when` exhaustive without `else`; every way out of `Playing` through `stopEngine`, which ends the pass
before the engine pauses; `countInStarted` ends the pass and then disarms; `AutomationNotice` sealed with one case
for each message, `AutomationTestTags.noticeAction` and `AutomationController.noticeAction` exhaustive;
`ControlMenu`'s `modifier` first among the optional parameters and applied once, the control a trailing slot, grip
and release paired with a `finally` on disposal; `Knob` and `PanKnob` reading `live` in draw only; `TrackRow` and
`EffectKnobs` remembering their sources with the right keys; the lane reading `writing` through its own tick in the
draw phase with no snapshot state written there; `LaunchedEffect(viewModel, state.showRequest)` keyed by the request
and `showAutomation` refusing one that is no longer the store's; the mixer window's snackbar host its only
producer's; the three seams holding, no component given a ViewModel, the session or the store; every test class
starting from `audio.tembra.ui.testing.runComposeUiTest`, nodes found by tag, touch and mouse injected as such,
`autoAdvance` off wherever a tick draws.

### Found by the walk by hand, after the review

Three things the reading did not find, because none is wrong on a reading of its own file (W.3 came with the
first run of the phase's screen tests on a simulator):

| # | Where | Skill | Rule | What was wrong | What was done |
|---|-------|-------|------|----------------|---------------|
| W.1 | `CORE/curve/ThinPoints.kt` (`within`), with `UI/session/AutomationRecorder.kt` (`Stretch.add`) | `kotlin-api-design` | A rule holds for every caller it was written for | Two points at one place were kept whatever the tolerance, as a sudden change. The recorder writes such a pair for every move that comes more than 40 ms after the one before (the value that stood, then the one it changed to), so a slow hand on a fader, whose value moves in tenths of a decibel, left stairs of pairs that nothing could thin: 25 points for a five-second ride on the Pixel 6 Pro, 257 for a four-bar fade in the recorder's new case, past SC-004's sixteen a bar, which `atMost` could not hold either | A pair is a sudden change only where its two values lie further apart than the tolerance in force; a smaller one is two points like any others, of which at most one is kept. A point between the first and the last of one place is never kept and never measured. `atMost` therefore holds its count for every run of numbers. The contract (curve-toolkit-additions.md §2) says so with its reason. On the phone the same ride is 5 points |
| W.2 | `UI/automation/DrawnValue.kt`, `LaneHeader.kt`, `UI/effects/KnobField.kt` | `compose-performance`, `compose-component-design` | A value drawn in the draw phase has the room its layout gave it | The strip's switch, "Record moves" and Close moved as the value's words changed width (a fader moved while stopped), and a playing value under a knob was drawn from the composed words' width: off its middle, and cut where it was the longer | The value's least width is that of its scale's widest reading (`rememberValueRoom`); the draw stands outside the layout that gives a longer value its room, and a centred value is measured in the composed text's own alignment |
| W.3 | `UI_UITEST/automation/ControlMenuTest.kt`, with the new `TouchUnderAMenu.kt` and its two actuals | `compose-ui-testing-patterns` | A test holds what its lane's input can show, and says where it cannot | `aFingerThatMovesAfterTheMenuOpenedClosesItAndTheControlFollows` failed on the iPhone 18 Pro simulator and nowhere else. A probe counted the control's moves after its menu had opened: none. Under the iOS lane's test scene an open menu is a layer of the one scene, which gives what lies under it no further move of a touch that was already down; on a device the menu is a window of its own and the touch stays the first window's. The app was not at fault, and the case could not tell | The trait `testInputReachesAControlUnderItsMenu`, declared per platform as `testInputCancelsPointers` is: the case runs on the device lane and returns at once on the iOS lane. There the app whole holds the rule: `ScreenshotMatrix.swift`'s `testAutomationWalk` holds a Distortion's Tone knob for 0.9 s, moves on and reads that no menu entry is left and the knob has turned (8 kHz to 20 kHz on the iPhone 18 Pro simulator, 2026-12-23) |

One reading changed with W.1, for the owner to know: a run of steps from the keys of half a decibel each is less of
the travel than thinning may take away below 0 dB, so it is written as a line to where the keys left the setting
(the case `aStepFromTheKeysBeginsAStretchAndEndsItHalfASecondAfterTheLast` asks for 1 % of the travel there and for
the exact value where the run ended). Above 0 dB a half-decibel step is 2.5 % of the travel and stays a stair.

### Lanes run on the fixes (through `gradle-run`, `--warning-mode all`)

- Runs 0104 and 0105, the review's fixes: the session's, the automation's, the rack's and the Timeline's host tests,
  487, no failure, no warning (0104 did not compile: one test line still built a `ShowRequest` from two places).
- Runs 0106 to 0108, proving runs against the old lines: the three seek cases, the full curve's two notices, the two
  cases of a hand that was down before Play (after they were sharpened) and the calm bar beside a busy one each
  failed, as they should.
- Run 0109, with all of it: 488, no failure, no warning.
- Runs 0110 to 0113, the touched screen tests on the Pixel 6 Pro: `LaneHeaderTest` 30, `LiveControlTest` 23,
  `ControlMenuTest` 16, `TimelineAutomationTest` 20, `EffectCardTest` 17, `ShowAutomationNoticesTest` 5,
  `AutomationLaneDrawTest` 15 and `ShowAutomationTest` 5 green in the end; on the way the strip's two new cases
  failed before the value had its room, and `LiveControlTest`'s case for the value under a knob found W.2's second
  half.
- Run 0115, `checkAndroidHost` in full at `251f60eb`: `:shared:ui` 1 341 and `:androidApp` 26, no failure, no
  warning; the other modules up to date from their last green runs.
- Run 0116, W.1's cases against the old rule: `ThinPointsTest` 5 of 18 and the recorder's slow fade failed, as they
  should. Runs 0117 and 0118, with the rule: 613 tests of `:shared:core`'s curve package and of `:shared:ui`'s
  session, automation, curve and devtools packages, no failure, no warning, after three tests that still held the
  old rule were corrected to the new one.
- Run 0119, the debug app with the rule on the Pixel 6 Pro: the fader's ride of the walk by hand is 5 points where it
  was 25.
- Run 0120, `checkAndroidDevice` in full on the Pixel 6 Pro: `:shared:core` 1 032, `:shared:engine` 176,
  `:shared:data` 249 and `:shared:ui` 2 839, with feature 014's two cases that fail at the base the only failures
  and `TooltipCoverageTest`'s 7 skipped on a phone; no warning. Run 0121, `:androidApp:connectedDebugAndroidTest`:
  59 tests, no failure, the desktop window's 15 skipped.
- Run 0122, `checkIos` on the iPhone 18 Pro simulator, the first run of this phase's screen tests on a simulator:
  `:shared:core` 1 032, `:shared:engine` 176, `:shared:data` 249 green; `:shared:ui` 2 845 with one failure,
  `ControlMenuTest.aFingerThatMovesAfterTheMenuOpenedClosesItAndTheControlFollows`. Run 0123 put a probe in its
  message: the control gets none of the finger's moves once its menu is open (`moves=0`). See W.3 below.

## Phase 5, editing by touch on a phone (T085, 2026-12-24)

**What was reviewed.** The phase's commit `f3e9f6b4` against `dee6ee30`, scoped to `app/`: the point bar
(`UI/automation/PointBar.kt`), the lane's strip and the setting button beside a readout (`LaneStrip.kt`, the diff of
`LaneHeader.kt`), the held touch, the drag and the rest on the default (`LaneGestures.kt`, the diffs of
`AutomationLane.kt` and `LaneDraw.kt`), the three commands of the bar and the wait that closes a run of steps
(`AutomationController.kt`), the selection and its count rule (`PointSelection.kt`, `AutomationViewState.kt`,
`AutomationViewStore.kt`), one lane at a time and the short arrangement (`UI/timeline/TimelineLayout.kt`,
`TrackList.kt`, `TrackRow.kt`, `TrackMenu.kt`, `TrackHeader.kt`, `TrackHeaderCompact.kt`, the diffs of
`TimelineViewModel.kt`, `TimelineScreen.kt` and `TimelineScreenContent.kt`), and the phase's test classes in
`commonTest` and `uiTest`.

**How.** A read-only agent of this session did the reading with `compose-component-design`, `compose-performance`,
`kotlin-concurrency-and-flow`, `kotlin-control-flow`, `compose-state-and-effects` and `compose-ui-testing-patterns`;
it compiled and ran nothing. It reported two defects, one defect that no caller reaches yet, two risks, one reading of
the spec to decide and seven smaller findings, and named what only a run can show. I read the cited lines of each
finding before I changed anything. Each finding with behaviour has a test; the phase itself was written by four helper
agents of this session in a side worktree from one brief, and what they left open is in "Left as it is" below.

### Findings

| # | File | Skill | Rule | What was found | What was done |
|---|------|-------|------|----------------|---------------|
| 1 | `UI/automation/LaneStrip.kt`, `AutomationController.kt`, `LaneGestures.kt` | `compose-component-design`, `kotlin-control-flow` | A component's invariant structure follows the state that owns it; FR-038 ("the automation switch and closing a lane keep working during a take") | **A defect.** A selection that stood when a count-in or a take began kept the point bar in the place of the switch, "Record moves" and Close for the whole take, every button of it unavailable: the two controls the spec keeps working were not on the screen. A tap on a point during a take could also still select | The strip takes a selection only while the lane is not locked, so during a take it is the lane's header whatever is selected, and the bar is back when the take is over. `select` refuses while a take runs, and the lane's tap reads the lane again at the lift, so a take that began under the finger selects and adds nothing. `LaneHeaderTest.whileATakeRunsTheStripIsTheHeaderWhateverIsSelected` and `whenTheTakeIsOverTheBarStandsAgainForWhatIsStillSelected`; the controller's `nothingIsSelectedWhileATakeRuns` |
| 2 | `UI/automation/AutomationController.kt`, `LaneGestures.kt` | `kotlin-control-flow` | An index is good for the list it was read from | **A defect.** The lane names a drag's points by their places on the curve as it was at the touch. Delete in the point bar under another finger removed the dragged point, and the finger's next move moved the point that had its place now | `movePoints` moves only the run the store has selected: the count rule already drops a selection when a point comes or goes, so the rest of such a drag moves nothing. A held touch also reads the lane again when its time is up and selects nothing when the curve has another number of points than at the touch. `aDragWhosePointWasRemovedUnderItMovesNothingMore`, `aMoveOfARunThatIsNotTheSelectionIsNotSent` |
| 3 | `UI/automation/AutomationController.kt` (`step`) | `kotlin-control-flow` | "All or nothing" is decided on what the step does, not on whether a value changed; FR-028 | **A defect no caller reaches yet** (several points are selected from Phase 7 on). Of several points one less than a step from the end of the range was cut short while the others took the whole step: the shape between them changed, and the step back did not restore it | Among several, a point whose step back does not bring it home has not taken a whole step, and the selection stays. One point alone still reaches the end. `severalSelectedPointsStayWhereOneOfThemIsLessThanAStepFromTheEndOfTheRange` |
| 4 | `UI/automation/PointBar.kt` (`HeldPress`) | `compose-component-design` | A component takes only the presses that are its own | The bar's buttons began a held press, and its repeats, on a down that an ancestor had already consumed | `awaitFirstDown(requireUnconsumed = true)`. `PointBarTest.aPressThatCameConsumedNeitherRepeatsNorClicks` |
| 5 | `UI/automation/AutomationController.kt` (`nudge`) | — | FR-024: "one grid step earlier or later" | **A reading to decide.** With Snap on a point between two grid lines, where every recorded point lies, was wanted one step away and then placed on the nearest line: "Later" from beat 4.3 on a quarter grid went to beat 5, but from 4.6 to beat 6, past a line | The run's first point goes to the next line in the direction: one step from a line, less from a place between two, and no line is passed. With Snap off nothing changes. `withSnapOnANudgeFromBetweenTwoLinesGoesToTheNextLineAndPassesNone`. Told to the owner as a reading of FR-024 |
| 6 | `UI/automation/PointBar.kt` | `compose-component-design` | A layout that means a direction in time says so in both writing directions | Under a right-to-left locale the bar's row is mirrored, so "Earlier" stood on the right, over a timeline that runs from the left in every locale, and the two arrows were mirrored with it | The glyphs are drawn left to right always, and the layout puts "Earlier" to the left of "Later" in both directions; the rest of the bar follows the locale. `whereTextRunsFromTheRightEarlierStillStandsToTheLeftOfLater` |
| 7 | `UI/automation/AutomationController.kt` (`nudge`) | `kotlin-concurrency-and-flow` | A timer is started by the work it belongs to | A nudge that a neighbour stopped where it stood made no edit and still started the wait whose end closes the open undo step: half a second later it closed a step that was not the run's, a drag in the air elsewhere | The wait starts only when the nudge changed the history. `aNudgeThatMovesNothingDoesNotCutADragElsewhereInTwo` |
| 8 | `UI/automation/LaneGestures.kt` (`dragSelection`) | `kotlin-control-flow` | An effect is tied to what it reports | The rest on the default sent one more move and a tick also when the value already was the default, and in a lane that a take had locked under the finger | Neither is a rest: no move, no tick |
| 9 | `uiTest/.../AutomationLaneGestureTest.kt` | `compose-ui-testing-patterns` | A case's own ground is true of every input it draws | The thousand gestures' starts "on the line" were drawn from the whole lane, so many lay within a point's reach and were starts on a point | Twenty points 7 dp apart in the lane's first half, and the line's starts drawn from 28 dp beyond the last one: in reach of the line and of no point |
| 10 | `uiTest/.../TimelineAutomationTest.kt` | `compose-ui-testing-patterns`, `compose-animations` | A transition is proved over its length, the last frame included | The short row's change of strips was looked at for four frames of a transition that runs longer | Every frame until the row has its height, in both directions: one strip stands at the row's top in each, never both and never neither, and the lane's stays for as long as the row closes over it |
| 11 | `uiTest/.../TimelineAutomationTest.kt`, `AutomationLaneDrawTest.kt` | `compose-ui-testing-patterns` | An assertion says what it means | The track's name in the short strip was held to its place and not to having a size; the readout of a point at the top of a narrow lane was held to `top < the point's row`, which reads as "above the point" and is true of a readout that lies over it | The name is more than 8 dp wide in a strip that has room for it; the readout's assertion is "at the lane's top", and the other line is named as the case's own ground |
| 12 | `UI/automation/PointBar.kt` (`HeldPress`), `UI/metronome/TempoStepper.kt` (`HoldRepeat`) | `compose-component-design` | One behaviour, one implementation | Hold-to-repeat exists twice, with the same times | **Standing.** One of the two is feature 004's and shipped; making them one changes its stepper. A candidate for the polish phase, to do with the owner's word |
| 13 | `UI/automation/LaneStrip.kt` (`rememberReadoutRoom`) | `compose-performance` | Measure before changing | The readout's rooms are measured in composition, while a selection stands | **Standing, unmeasured.** It is composed only while points are selected and remembered for the scale; the measurement session (T152 on) is where its cost would show |

### Found by the Pixel's run, after the review

- **R.1 The readout was found twice.** `PointBarTest.theReadoutIsReadAsTextAndOnce` failed on the Pixel 6 Pro (run
  0134): the readout's node clears its children's semantics and says the text itself, which leaves one node in the
  merged tree, the one a screen reader reads, and two in the unmerged one. The two texts inside it now carry no
  semantics of their own, so there is one node in either tree.

### Checked and found in order

- **The controller's wait** (`kotlin-concurrency-and-flow`). One job at a time in the owner's scope
  (`viewModelScope`), as `RackController`'s key steps have it; a new step replaces the wait, `settle` and `close` end
  it, and its end closes the step only if the history has not moved since. `close()` settles a run that still waits
  when its owner goes (`aRunThatStillWaitsWhenItsOwnerGoesIsClosedThere`).
- **`PointBar` and the strip as layouts** (`compose-component-design`). `PointBar` is stateless, with its `modifier`
  on the root and five buttons in a fixed order; what varies is the readout's room, which its caller's constraints
  give. `LaneStrip` is one layout of three places in both arrangements; `leadsWithTrack` is a Boolean of an internal
  component with two callers and one meaning, and `LaneSettingButton(beside: ReadoutRoom?)` is a measured contract
  between two parts of one file set, so neither was made a slot.
- **The readout in the lane** (`compose-performance`). The lane's readout is placed in layout from a remembered
  place that the drag writes, and read nowhere in composition; a drag recomposes neither the lane nor the row.
- **The selection's count rule.** A selection is made on the curve as it is (`PointSelection.of`) and goes when the
  curve's number of points changes or a pass writes the setting. What is left: a pass or an undo that ends with the
  same number of points while no reader passes the written settings. The keys' point (`PointCursor`) has no count yet
  and gets it in Phase 10, where it is first set.

### Left as it is

- **`step` is not placed by `PointPlacement`**, as tasks.md has it for the bar's commands: a step changes values
  only, and placement is about places. `nudge` is placed by it.
- **At twice the font size** the strip's last arrangement shortens the setting's name again; every control keeps its
  touch target.
- **In a window less than 432 dp wide and less than 480 dp tall** an armed track's Record button and meter are not
  reachable while its lane is open: the lane's strip stands in the track's place. Closing the lane brings them back.
- **The header column has no point bar** until T119.

### What only a run could show

- **On iOS** the thousand gestures took 11 s of the simulator's time and passed (run 0140), the cases that advance
  the clock between queued events passed, and the strip's cases that look for a text that is not placed
  (`onNodeWithText(..., useUnmergedTree = true)` with `layoutInfo.isPlaced`) passed.
- **A right-to-left locale on a device, by eye,** was not looked at: T143's pass.
- **The strip's frame cost during a drag on a release build** was not measured: the measurement session.

### Found by the walk by hand, after the review

- **W.1 A phone held sideways at the 360 dp display size shows 128 dp of tracks, and a row with its lane is 160 dp.**
  FR-053's "the ruler, the header, the lane and the transport bar are in view together" holds from a window about
  392 dp tall; `TimelineAutomationTest`'s 740 × 360 dp window passes because a test window has no system bars. The
  room would have to come from an existing part (the overview strip, the toolbar), so nothing was changed: it is
  with the owner, with the figures, in `screenshots/NOTES.md`.

### Lanes run on the fixes (through `gradle-run`, `--warning-mode all`)

- Run 0133, the phase as the helpers wrote it (`f3e9f6b4`): `:shared:ui`'s host tests, 1 383, no failure, no warning.
  Run 0134, its automation package on the Pixel 6 Pro: 295 with one failure, R.1.
- Runs 0135 and 0136, the fixes: the first did not compile (one new test line), the second failed nine of the
  controller's cases, all the tests' own: six moved points in a lane that was not open, which finding 2's rule
  refuses, and three still held the old behaviour of findings 1, 2 and 5. The test bed's move was made the lane's own
  (an open lane, a selection, a move).
- Run 0137: `:shared:ui`'s host tests, 1 389, no failure, no warning. Run 0138: the automation package on the Pixel
  6 Pro, 304, no failure.
- Run 0139, `checkAndroidHost` in full: `:shared:core` 1 032, `:shared:engine` 118, `:shared:data` 241, `:shared:ui`
  1 389, `:androidApp` 26, no failure, no warning.
- Run 0140, `checkIos` on the iPhone 18 Pro simulator: `:shared:core` 1 032, `:shared:engine` 176, `:shared:data`
  249, `:shared:ui` 2 959, no failure.
- Run 0142, `checkAndroidDevice` on the Pixel 6 Pro: `:shared:ui` 2 954 with feature 014's two cases that fail at
  the base the only failures and `TooltipCoverageTest`'s 8 skipped on a phone; the other modules green. Run 0143,
  `:androidApp:connectedDebugAndroidTest`: 59 tests, no failure, the desktop window's 15 skipped.

The fixes' new cases were not each seen to fail against the old lines, as Phase 4's were: findings 1, 2 and 5 were
seen to fail through the old tests that held the old behaviour (run 0136), the others were written with their fix.

## Phase 6, any knob of any effect, and the pan (T093, 2026-12-24)

**What was reviewed.** The phase's work before its commit `3ba47f95`, against `f407e2f7`, scoped to `app/`: the list
of a row's settings (`UI/automation/LaneListUi.kt`, `LaneEntryUi.kt`, `LaneEffectUi.kt`, `SettingList.kt`,
`AutomationUiMapper.list` and `lane`, `AutomationCopy`'s two additions, `AutomationController.chooseSetting`, the
store's fall-back to Volume, the anchors in `LaneStrip.kt` and `LaneColumn.kt`, `MenuItemSpec`'s two new fields in
`UI/designsystem/TembraMenu.kt`); the live controls wherever they are on show (`UI/session/LiveValue.kt`,
`UI/designsystem/TembraSlider.kt`, `Knob.kt`, `Fader.kt`, `UI/tracksettings/GainSlider.kt`, `PanSlider.kt`,
`TrackSettingsForm.kt`, `UI/automation/ControlAutomation.kt`, `UI/effects/EffectPlot.kt`, `PlotState.kt`,
`EffectCard.kt`, `EffectRackSection.kt`, `EffectKnobs.kt`); the grey curve and the line of a setting its effect is not
using (`LaneHeader.kt`, `AutomationLane.kt`); and the phase's test classes in `commonTest` and `uiTest`.

**How.** A read-only agent of this session did the reading with `compose-performance`, `compose-component-design`,
`kotlin-control-flow`, `compose-state-and-effects` and `compose-ui-testing-patterns`; it compiled and ran nothing, and
read Material's public `Slider.kt` beside the code to check the handle's travel. It reported five defects, one of them
narrow, one item to remove before the commit, three smaller findings of which two are unmeasured costs, four readings
of the contract or the spec, and three points on the tests, and named what only a run can show. I read the cited lines
of each finding before I changed anything. Each finding with behaviour has a test. The phase itself was written by four
helper agents of this session in a side worktree from one brief; what they decided beyond the brief is in
`screenshots/NOTES.md`.

### Findings

| # | File | Skill | Rule | What was found | What was done |
|---|------|-------|------|----------------|---------------|
| 1 | `UI/designsystem/TembraSlider.kt` | `compose-performance`, `compose-state-and-effects` | What is drawn outside composition still follows the hand that holds it | **A defect.** A slider with a source moves its handle by a translation of its layer, and that translation was held at nothing while a drag lasted, so that the handle stood where composition put it. While a pass is written the recorder takes the hand's moves and the composed value stays the stored one: the gain or pan slider of an armed setting in the track settings stood still under the finger, while the words beside the pan slider followed the hand | While a drag holds the handle its layer stands at the value the drag reported last; the gesture's end forgets it. `LiveControlTest.aHandWhoseMovesAreWrittenInAPassMovesTheHandleThoughTheComposedValueStays` |
| 2 | `UI/tracksettings/TrackSettingsViewModel.kt` | `compose-state-and-effects` | contracts/automation-ui.md §10: without a source a control's value "comes through composition (the curve's value at the session's position when it follows one)" | **A defect.** The track settings composed the stored gain and pan. Stopped at a place where a curve says something else, the two sliders showed the stored values while the fader and the lane showed the curve's | The state maps both through `AutomationUiMapper.shown` at the place on show, the stopped playhead or the audible place, with the pass's working curves; a setting without a curve that is on stays the stored one. `TrackSettingsViewModelTest.theSlidersComposeTheCurvesValueAtThePlayheadAndTheStoredOneOnceTheCurveIsOff` |
| 3 | `UI/effects/PlotState.kt` | `kotlin-control-flow` | §10: "a drag starts from the value on show" | **A defect.** A plot's handle was taken from the stored settings while the card showed the curve's value: a drag of the distortion's handle, which counts the finger's travel from the press, set out from the stored Drive and jumped; the keys, the pages, Home, the wheel and the pinch on any plot stepped from the stored value while a knob steps from the value on show | An edit starts from what the plot last asked for and has not seen answered, else from the stored settings with the one or two settings the handle moves as they stand on show: the frame drawn last while a source is followed, the composed picture otherwise. No other setting's curve value is carried into the document. `DistortionPlotTest.aDragOfAHandleThatFollowsACurveSetsOutFromTheValueOnShow` |
| 4 | `UI/effects/PlotState.kt` (`show`) | `compose-state-and-effects` | State is cleared by the event that answers it | **A defect, narrow.** What the plot had asked for was forgotten whenever the picture changed. While a pass writes the moves the stored settings stay and only the picture changes, so each further key or wheel step started from the stored value again and the steps did not add up | The rack's answer is new stored settings (or another tempo or signature). A picture that changes over the same ones ends the wait only while no handle is held, and the next step then starts from the value on show, which is the step the pass took (finding 3). `DistortionPlotTest.theStepsAPassWritesAddUpThoughTheDocumentStays` |
| 5 | `UI/session/AutomationTelemetry.kt`; read by `EffectCard.kt`, `EffectKnobs.kt` | `compose-state-and-effects` | A remembered value's keys name everything it depends on | **A defect.** A control asks for its source once, when its screen's state is made, and the telemetry answered none for a knob its effect was not using. A delay's Time whose curve is on had no source while "Sync" was on, and kept none when "Sync" went off during playback, because nothing the control remembers its source by had changed: the knob and the plot stood still until playback started again | `valueOf` and `settingsOf` answer a reader for every setting whose curve is on; the reader gives the stored value until the effect uses the setting and the curve from then on, looking again whenever the project is another object. `AutomationTelemetryTest.aKnobItsEffectIsNotUsingReadsItsStoredValueUntilTheEffectUsesIt`, `anEffectWhoseOnlyCurveIsNotInUseHasLiveSettingsThatFollowItOnceItIs` |
| 6 | `UI/designsystem/TembraSlider.kt`, `uiTest/.../LiveControlTest.kt` | — | Nothing temporary is committed | Two diagnostics of the handle's travel, a print and a case, stood in the work the agent read | Both had gone before `3ba47f95`; a search of the tree finds neither |
| 7 | `UI/automation/SettingList.kt` | `kotlin-control-flow` | A sealed type is branched on without a catch-all | The rows of an effect's settings skipped every target that was not a knob with `as? … ?: continue`: a new kind of target listed under an effect would vanish with no word from the compiler | An exhaustive `when`: the knob gives its key, the three other kinds are named and skipped |
| 8 | `UI/automation/AutomationUiMapper.kt` (`lane`) | `compose-performance` | Measure before changing | The list is made again at every mapping of an open lane, the 10 Hz poll and each viewport update among them: about 300 short-lived objects for a rack of eight equalisers, a few dozen for an ordinary rack | **Standing, unmeasured.** The list depends on the project, the owner and the pass alone, so holding the last one by their identity is the repair if the measurement session (T152 on) shows it |
| 9 | `UI/effects/EffectPlot.kt` | `compose-performance` | Measure before changing | The plot's ground and picture read the frame with no layer of their own, so each playing frame records the card's layer again; and while a source is followed each 10 Hz composition still fills the composed picture, which is not drawn | **Standing, unmeasured.** The spectrum and the meters have their own layers for this reason; whether the plot needs one is the measurement session's to say |
| 10a | `UI/automation/AutomationCopy.kt` | — | contracts/automation-ui.md §6, §12 | The Master row's list says "No effects on the master", words the contract did not hold | The contract holds them now (§6, §12). The words are the owner's to change |
| 10b | `UI/automation/SettingList.kt` | `compose-state-and-effects` | State at its lowest owner | The contract called `SettingList` stateless; it keeps which effect's settings its second list holds and whether that list is open | The contract says so (§1): the view state of an open menu that nothing outside reads |
| 10c | `UI/automation/AutomationLane.kt`, `LaneHeader.kt` | — | contracts/automation-ui.md §5 | The line "Not in use: …" stands in the lane, at the top of its plot beside the scale's top label, where the contract had it "under the header's name" | The contract says where it stands and why (the header is one row under 840 dp). The place is a new part's and goes to the owner with the phase's captures |
| 10d | `CORE/effects/EqSettings.kt` (outside the phase) | — | FR-050 | A notch has no gain and a shelf or a cut no width; the card makes those knobs unavailable, but only "the gain of a band whose type is a cut" counts as not in use, so their lanes draw as in use | **Left, for the owner.** data-model.md §1.5 names exactly the two cases of FR-050. Counting the others in needs words for their lines and changes which curves the engine is sent |
| 11a | `uiTest/.../SettingListTest.kt` | `compose-ui-testing-patterns` | A case can fail for what it names | `everyRowIsATouchTargetHigh` holds a height that is the menu's own | Kept: contract §16 asks this class for the 44 dp areas, and the rows now carry a caller's modifier |
| 11b | `uiTest/.../TimelineAutomationTest.kt` | `compose-ui-testing-patterns` | An assertion holds the code under test | A case asserted that the request had been taken down, which its own helper had just done | The line is gone; the ViewModel's test holds it (`TimelineViewModelAutomationTest`) |
| 11c | `uiTest/.../SettingListTest.kt`, `LiveControlTest.kt` | `compose-ui-testing-patterns` | Every path has a case | No case for an effect that leaves the rack while its settings are listed, for the slider read from right to left, or for findings 1, 3 and 5 | `SettingListTest.anEffectThatLeavesTheRackTakesItsOpenSettingsWithIt`, `LiveControlTest.readFromRightToLeftTheGainSlidersHandleFollowsItsSourceFromTheOtherEnd`, and the cases of findings 1 to 5. A dismissal of the second list from outside has no case: the shared test set has no way to press outside a menu's window on both platforms |

The agent saw two of the phase's known decisions differently: that the plot's composed picture is the value on show
has findings 3 and 4 as its consequences, and the pan slider's written value followed the hand while its handle stood
still (finding 1).

### Checked and found in order

- **No frame-rate read in composition** (`compose-performance`). The slider's tick is read only inside its
  `graphicsLayer` block; the pan slider's written value reads in `drawWithContent` and is measured again only when
  the shown text changes; the plot reads its frame in draw and placement lambdas only. Each asks its source once for
  a frame's time, inside the section `automation.laneFrame`; without a source there is no tick and no layer.
- **Stability.** `LiveValue` and `LiveSettings` are `@Stable` fun interfaces, `AutomationTelemetry` is `@Stable`,
  `ControlAutomation` is `@Immutable`, and sources are remembered and passed by identity. The list's three types are
  `@Immutable` data classes over `ImmutableList`, and the list's rows are remembered on what they show.
- **The handle's travel.** Material lays the thumb out over the slider's width less the thumb's, which is what the
  translation uses; the stepped pan slider takes the same path. The plot's places among an effect's values follow the
  formula of `AutomationMapper.parameterOf`.
- **`SettingList` as a component** (`compose-component-design`). Required parameters, then `modifier` on the menu's
  root, then the optional `master`, a wording flag, then the trailing `anchor` slot. `MenuItemSpec`'s `modifier` is
  applied after the row's tag and `description` goes on the label, so a row is still found by its text; the mark is
  drawn with no change of layout. `LaneUnusedLine` is `(reason, modifier)`, one line with an ellipsis, no pointer
  input. Wrapping the setting button in the menu's box changes no size in the strip or the column.
- **Branches** (`kotlin-control-flow`). `AutomationUiMapper.list`, `markOf` and `used`, `AutomationCopy.unusedReason`
  over all five effect types, `title` and `listed`, `SettingList`'s `fixedId` and `settingRow`, and
  `ProjectAutomation.followed` are exhaustive without `else`. `chooseSetting` guards a foreign or unresolved target,
  returns early for the setting already shown and settles before the store changes. The mapper falls back to Volume,
  and a reordered rack keeps its curves by `EffectId`.
- **State and effects** (`compose-state-and-effects`). Whether the list is open is local to the strip and the column,
  the lowest owner, and is not saved. In `SettingList` the open effect is derived from the list in composition, so a
  removed effect closes its settings without the `SideEffect`, which only resets the flag. `EffectPlot`'s
  `LaunchedEffect` is keyed on everything that makes a glide wait. In the track settings the sources are keyed on the
  controls and each control's state, complete for a volume and a pan. After playback stops no source is kept.
- **The tests** (`compose-ui-testing-patterns`). `SettingListTest` is plain state and callbacks, semantics for
  labels, selection, descriptions and order, a pixel probe only for dot, ring or nothing, no sleeps. The additions to
  `LiveControlTest` step frames with the clock held, count compositions through a counting modifier and reads of the
  source, and probe pixels only where the handle's place is the contract. `LaneHeaderTest`'s compare bounds before
  and after for "moves no part"; `AutomationLaneDrawTest`'s each have an assertion of the case's own ground;
  `TimelineAutomationTest`'s use the real store and mapper and a bounded frame loop; `LaneListMappingTest` holds that
  `used` and `unusedReason` agree.
- **Plain defects asked for.** A chosen setting, a removed effect and a reordered rack show no wrong curve. Every
  string of the list and the line comes from `AutomationCopy`. The marks are aligned to the row's start, the slider's
  translation is mirrored, and the lane's line is absolute like the rest of the timeline. Each list row, the heading
  and the line without effects are their own nodes for a screen reader.

### Not checked in this review

`TembraTooltip`'s root (whether the layer's size is the thumb's); the call sites of `passChanged`; the additions to
`AutomationControllerTest`, `AutomationViewStoreTest`, `AutomationCopyTest` and `TimelineViewModelAutomationTest`
beyond the cases of `chooseSetting`, which were not read line by line; anything that needs a compile.

### What only a run could show

- **Finding 1 on a device**, by hand: arm Volume, play, and drag the settings' gain slider. The walk of quickstart §8
  does it (`screenshots/NOTES.md`).
- **The handle's exact travel** under the layer's translation: held by `LiveControlTest` on the Pixel 6 Pro, where it
  first showed that a slider's node is 20 dp wider than its layout and that a capture of bounds past the window is
  scaled (the probe now measures against the rail).
- **Frame cost while a plot follows** (finding 9), the allocations of `PlotGlide.fill` when a value moves, the time
  inside `automation.laneFrame` with several controls on show, and the mapper's list during scroll and zoom with a
  full rack (finding 8): the measurement session's (T152 on).
- **TalkBack and VoiceOver**: whether a marked row is read once, how the disabled heading and the line without
  effects are announced, and whether "Not in use: …" is read again after the lane's own "not in use" (T117, T157).
- **Large fonts and narrow lanes**: "Parametric EQ 2 · Band 1 · Frequency" in the menu's width, and the unused line
  against the top label (T150's states).
- **Right to left on a device**, and the hand-over between the two lists: any flicker as the first closes and the
  second opens, where keyboard focus lands and what Escape closes (Phase 8's keys).

### Lanes run on the fixes (through `gradle-run`, `--warning-mode all`)

The rows are those of `screenshots/NOTES.md`.

- **The new cases for findings 1 to 5 were not each seen to fail against the old lines.** They were written with
  the fixes and first run with them (run 0165). What stands for them is the review's reading of the old lines and
  the cases' own grounds; the three cases added after the review (below) were each seen to fail first.
- Runs 0164 and 0165, the fixes on the host: a compile error of mine first (the slider's "finished" callback ended in
  a safe call), then `:shared:ui` 1 422 cases, no failure, no warning.
- Run 0166, on the Pixel 6 Pro: `LiveControlTest` 34, `DistortionPlotTest` 29 and `SettingListTest` 20, no failure.
- Runs 0168 to 0171, `checkIos` on the iPhone 18 Pro simulator: one case of 3 044 failed,
  `SettingListTest.aRowWithoutACurveReadsItsPlainLabelAndShowsNoMark`, by the test's own fault (its probe's last
  column was the label's first where a dp is one pixel); the probe corrected, the lane is green.
- **After the review, the walks of quickstart §8 found two more things** that a reading of the code had passed over
  (finding 9 speaks of the card's "10 Hz composition" while a source is followed: the review took one for given, and
  for a rack there was none):
  - an effect card's composed values stood still while the project played, so a knob told a screen reader a stale
    value (FR-040). `RackController.ui` has a beat of its own now; `kotlin-concurrency-and-flow`: the beat is a
    `channelFlow` inside the controller's cold flow, collected by the screen's state holder and cancelled with it,
    `collectLatest` ends the wait when the project stops or the rack stops following, and no scope is kept. Seen to
    fail first in run 0173 ("0.2 is not 0.5"), green in 0174.
  - an equaliser's band rows and a closed card's small picture showed the stored settings. Both read
    `EffectUi.shown` now. Seen to fail first on the Pixel 6 Pro in run 0177, green in 0178 with `EffectCardTest`,
    `EqPlotTest`, `EffectsSemanticsTest` and `EffectsLargeFontTest` (102 cases).
  `compose-performance`: with the beat, the cards of a rack that follows compose ten times a second while the
  project plays, where before they composed on a change only. No frame-rate value moved into composition (the knobs,
  the sliders and the plot still read theirs in the draw phase); what it costs is not measured here and belongs to
  the measurement session (T152 on), with finding 9's.
- Run 0175, `engineHostTest --rerun checkAndroidHost`: the engine's 680 C++ cases ran and passed;
  `:shared:core` 1 032, `:shared:engine` 118, `:shared:data` 241, `:shared:ui` 1 423, no failure, no warning.
- Run 0176, `checkAndroidDevice` on the Pixel 6 Pro: 4 497 cases; feature 014's two cases that fail at the base and
  nothing else. Run 0180, the app module's device tests there: 59 cases, no failure.
- Run 0179, `checkAndroidHost` and `checkIos` on the iPhone 18 Pro simulator with all of the above: host
  `:shared:ui` 1 423, simulator `:shared:ui` 3 047, no failure.
- The other targets of the phase are in the notes' "Targets of Phase 6 at its close".

## Phase 7, taking a setting back by hand (T101, 2026-12-24)

**What was reviewed.** The phase's work before its commit, against `93c8f2ca`, scoped to `app/` (53 changed files and
the new `UI/curve/ValueGlide.kt`): the editor's hand-over and the notices (`CORE/project/ProjectEditor.kt`,
`UI/session/ProjectSession.kt`, `SessionState.kt`, `AutomationNotice.kt`, `AutomationRecorder.take`); the three
ViewModels' value edits and what they are held against (`TimelineViewModel`, `MixerWindowViewModel`,
`TrackSettingsViewModel`); the rack's naming of what a hand moved (`UI/effects/RackController.kt`, `RackCallbacks.kt`,
`PlotState.kt`, `EffectKnobs.kt`); "Turn on", "Clear automation" and its "Undo" (`UI/automation/AutomationController.kt`,
`AutomationMessage.kt`, `AutomationCopy.kt`, `ShowAutomationNotices.kt`, `ControlMenu.kt`, `LaneHeader.kt`,
`LaneStrip.kt`, `LaneColumn.kt`, `UI/designsystem/SnackbarOffer.kt`); the glide of a control whose automation goes on
(`UI/curve/ValueGlide.kt`, `UI/designsystem/Fader.kt`, `Knob.kt`, `PanKnob.kt`, `TembraSlider.kt`,
`UI/tracksettings/GainSlider.kt`, `PanSlider.kt`); the plain-number conversions in `CORE/effects/SettingLaw.kt`,
`EffectSetting.kt`, `CORE/automation/PanScale.kt` and `MasterVolumeScale.kt` with the three JVM flags of
`shared/ui/build.gradle.kts`; and the phase's test classes in `commonTest`, `androidHostTest` and `uiTest`.

**How.** A read-only agent of this session did the reading with `kotlin-concurrency-and-flow`, `kotlin-control-flow`,
`compose-animations` and `compose-state-and-effects`, against spec FR-030 to FR-044, FR-057 and FR-061,
`contracts/document-and-session.md` (whole), `contracts/automation-ui.md` §2, §5, §10 and §11 and research R29. It
edited, built and ran nothing. It owned one slip: a `grep -r` for the JDK's version also read files under
`app/build-logic/build/`. It reported one reading of the contract to decide, two defects, one smaller defect and one
risk that no clause speaks of, and named what only a run can show. I read the cited lines of each finding before I
changed anything. The phase itself was written by four helper agents of this session in a side worktree from one
brief; what they decided beyond the brief is in `screenshots/NOTES.md`.

### Findings

| # | File | Skill | Rule | What was found | What was done |
|---|------|-------|------|----------------|---------------|
| 1 | `UI/effects/RackController.kt` (`adjust`, `touched`), `PlotState.kt` | `kotlin-control-flow` | contracts/document-and-session.md §5 rule 7: a handle names "those of its band's frequency and gain whose value on show the drag changed, so that a drag to the side leaves the gain's curve on" | **A reading of the contract, decided for the rule.** While the project played the controller named every value of a handle's settings that was not the stored one. A node is taken with its gain as the gain's curve shows it, so a drag to the side named the gain too: its automation went off, "Automation off" was said of a setting the hand had not moved, and an armed gain was written samples of the curve's own value. The rule makes no exception for playback | The plot names what its gesture moved, as its return home already did: `PlotState.drag`, `step`, `page`, the wheel and the pinch compare what they ask for with the settings the gesture was taken at (`movedBetween`) and report through a new callback, `RackCallbacks.onHandle(id, settings, moved)`; `RackController.handle` makes the edit with that set. Knobs keep `adjust` and `touched`, whose description now speaks of knobs alone. The pinch is taken from the width on show, as the wheel was. Tests: `RackControllerTest.whileTheProjectPlaysAHandleDraggedToTheSideLeavesTheGainWithItsCurve` (the gain follows, the notice names the frequency alone), the stopped case through `handle`, and `EqPlotTest.aStepToTheSideOnANodeItsGainsCurveHoldsNamesTheFrequencyAlone` on the plot itself. **Not seen to fail first:** the callback is new, and the old path is gone with it |
| 2 | `UI/effects/RackController.kt` (`returned`, and `adjust`'s guard for a handle) | `kotlin-control-flow` | spec FR-032 and contract §6, "A move": every report of an armed setting's control is a sample while the project plays; the three ViewModels hold it for volume and pan | **A defect.** A knob reports a return to the value its setting holds through `returned`, which left at once when no curve was on. On a first pass (armed, no curve yet) the hand's return to a stored default, by Home or a double tap, or a ride back to an end stop, never reached the recorder: the engine kept the value before it and the pointer went back there | `returned` and `handle` let the report through when a pass writes the knob (`written`: the project plays, no take runs, the knob is armed); every other case keeps the guard, without which the edit would be an empty step of the history. Test: `RackControllerTest.anArmedKnobsReturnToTheValueItsSettingHoldsIsASampleOfThePass`, seen to fail against the old guard in run 0209 ("the return to the value the setting holds was not written"), green in 0210. `RackTestSession` now shares its armed store with the controller under test |
| 3 | `UI/effects/RackController.kt` (`adjust`, `touched`) | `kotlin-control-flow` | rule 7: a setting the hand moved from where it was seen is handed over "even when the stored value already is" the new one | **A defect.** At rest a handle moved onto the value its setting already holds, from where the setting's curve showed it, changed no stored value: `touched` skipped it and `adjust` returned. The curve stayed on and the handle went back to it | Finding 1's naming, and `handle`'s guard: no edit only where no stored value changes and no named setting has a curve that is on or is being written, as `home` and `replace` read. Tests: `RackControllerTest.aHandleMovedOntoTheValueItsSettingHoldsHandsTheSettingOver`, seen to fail against the old guard in run 0209, green in 0210; `EqPlotTest.aStepOfANodesGainOntoTheStoredGainNamesTheGain` on the plot |
| 4 | `UI/designsystem/TembraSlider.kt` (the handle's layer) | `compose-performance` | contracts/automation-ui.md §16, `AutomationAllocationTest`: "a live control frame … allocate[s] nothing" | **A defect, smaller.** The layer of a slider that follows a source read the two ends of `valueRange` and called the generic `coerceIn(range)` twice at every frame: four boxed numbers a frame, the pattern the phase took out of the core's scales. No allocation test measured the slider's own frame | The ends are read once, in composition, and the layer's arithmetic is a plain function, `handleWay`, measured by `AutomationAllocationTest.aFrameOfASlidersHandleAllocatesNothing`. The same pattern where it is not per frame today: `FaderScale.Percent.throwOf` clamps with plain numbers (the master's fader gets a source in T112), and the recorder's `Stretch` reads its scale's ends once. `Fader.offer` and the strip's keys clamp through a range once per report of a hand and are left. **Not seen to fail first**; run 0201 measured the same pattern in the core at 1 264 960 bytes for 10 000 reads under the three flags |
| 5 | `UI/timeline/TimelineScreen.kt`, `UI/session/ProjectSession.kt` (`automationNoticeShown`), `uiTest/.../TimelineAutomationTest.kt` | `kotlin-concurrency-and-flow` | No clause: contract §7 is silent on the Timeline's queue, and feature 010's "the queue behind it must move" is the older rule there | **A risk.** The Timeline shows its messages one after another, so a notice may wait up to ten seconds behind a message with an action. "Automation off: Volume, Track 1" could then be said of a setting whose automation was on again (an undo of the hand's move, the lane's switch), with a "Turn on" that does nothing. The test's host shows each message at once in the place of the one on show, which the screen does not | The session takes a hand-over down unshown when none of its settings has a curve that is off any more: `automationNoticeShown` answers false for it, on every screen. The Timeline's queue is left as feature 010 made it. Contract §7 holds the sentence. Test: `AutomationNoticeTest.aHandOverWhoseSettingsAllFollowTheirCurvesAgainIsTakenDownUnshown`, seen to fail first in run 0211, green in 0212. The UI case's description now says that its host replaces where the screen queues, and what the case holds either way |

### Found by the Pixel's run, after the review

- **A slider's handle showed the curve's value for one frame before its glide** (three cases of `LiveControlTest`
  failed on the Pixel 6 Pro in run 0203: "it has gone 1.0001363 of the way after frame 1"). The review had read the
  slider's first frame as in order ("the frame tick and the glide advance in the same frame, so the cached read is
  fresh"). `compose-state-and-effects`, on the order of a frame: a `graphicsLayer` block is run as soon as snapshot
  state it read is written, and again while a composition is applied, both before that composition's `SideEffect`s,
  and it is observed only for what its latest run read. The slider's layer was so asked before the glide had been
  told to set out, and kept the answer for the frame. Three changes, each needed (runs 0204 to 0208):
  - a source that a composition writes to says so (`ComposedLiveValue.written`, snapshot state), and the slider's
    `HandleFollow` asks again in the same frame when the count has moved;
  - a glide takes the place it sets out from in composition (`ValueGlide.stands`), before the layer can have been
    told the new value;
  - `ValueGlide.over(target, frameNanos)` keeps the place of the frame before, for a source that is asked more than
    once in a frame.
  Two cases were added for a slider and a fader that draw from their source already when their automation goes on;
  the slider's was seen to fail in runs 0205 and 0206 and passes in 0208 (50 cases of `LiveControlTest`, no failure).
- **`AutomationTelemetryAllocationTest.readingALiveValueAllocatesNothing` failed on the host** at the phase's first
  run (0192), by a defect of an earlier phase that the JVM's compiler had been hiding: a knob's travel was read
  through a range whose ends come boxed. `compose-performance`: measure the code's own allocations, not what the
  host's compiler leaves of them. The four core files convert with plain numbers, and every `Test` task of
  `:shared:ui` runs with `-XX:-DoEscapeAnalysis -XX:-EliminateAllocations -XX:-EliminateAutoBox`, under which the
  case fails without the fix (run 0201) and passes with it (0202). The notes have the measurements.

### Checked and found in order

- **The notice as state** (`kotlin-concurrency-and-flow`). Posted after the edit has settled, with the step the edit
  left; a newer one replaces an unshown one; `automationNoticeShown` compares and clears on the main thread; a
  project that opens starts from a fresh state, so nothing crosses projects. `AutomationController.notices` is cold,
  so a screen that comes in front is handed a waiting notice, and of two collectors the first claim wins. The
  Timeline's merge buffers each notice and `messageShown` drops one that a newer has replaced.
- **Offers.** `passing` and `leaving` are suspend lambdas run as children of the screen's snackbar coroutine; the
  controller launches nothing, and they are cancelled with the effect. The history's step moves only when an edit
  settles and only forward within a project; arming and recording do not move it; a redo cannot bring an offer back.
- **"Turn on"** is one step in every case: the first edit pushes, the later ones join, and a curve that is gone or
  on again is skipped. **A written move** never reaches the editor, so it posts no notice.
- **Exhaustive `when` without `else`** (`kotlin-control-flow`) over the sealed types the phase extends:
  `automationNoticeOf` and `coalesces`, `AutomationRecorder.take`, `AutomationCopy.notice` and `action`,
  `AutomationTestTags.noticeAction`, the controller's `noticeAction` and `message`, `TimelineMessage.text` and
  `action`, `TimelineViewModel.messageAction`, `AutomationUiMapper.markOf`. The editor's `handedOver` and the
  session's `applied` put the guarded branch before the general one. The early returns of `returned`, `undoClear`
  and `clear` stand in the order their cases need; `locked()` covers the count-in.
- **`ValueGlide`** (`compose-animations`): an `Animatable` in an effect keyed by the glide's number. No glide on
  first composition, none on a seek or a scroll into view (strips are keyed by track, cards by effect, an
  equaliser's knobs by band), none under reduce motion; one glide for each control; off and on again starts a new
  number; a cancelled glide comes to rest for its own number alone. `over` and `gliding` are read in draw and layer
  blocks alone; `shows` is read in composition only by the sliders, to add and take away their source.
- **Fader and knob.** The fader draws through the glide at all times, so a glide starts from the place given last,
  and a drag starts from the place on show. A knob glides only under a source; stopped, its own turn (feature 013)
  is the glide. A control's source and its "follows a curve" come from one `ControlAutomationUi`, so they change in
  one composition.
- **Effects and state** (`compose-state-and-effects`). The glide's account is taken in a `SideEffect`, so an
  abandoned composition changes nothing; the gliding source's `SideEffect` runs after the glide's. The long-lived
  lambdas of the fader and the knob read the glide through `rememberUpdatedState`. A menu's open state is local to
  the element that owns it, its items are remembered by what they show, and the switch's entry reads the state at
  the press. "Clear automation" is disabled without a curve and while a take locks arming, and refused again in the
  controller; the switch is not locked. The mixer's window and the track settings collect their notices in a
  `LaunchedEffect` keyed by the ViewModel and the host; the inline settings row collects none, the Timeline shows
  its own.
- **Rule 6, a touch that changes nothing.** `setGain` and `setPan` of the three ViewModels are held against the
  value on show (`heldAgainst`). The editor hands over on every such edit and gives a new project back also for an
  unchanged value, so these guards are what holds the rule; their tests fail without them.
- **Presets, returns, "Turn on", "Undo".** A preset names by the value on show and leaves a Mix it does not move
  with its curve; a knob's double tap at a stored default is `returned`, at rest and playing; "Turn on" of a curve
  that is gone or on again and "Undo" after another edit or in another project do nothing.
- **Strings.** The phase adds no string literal outside test tags and menu keys; `AutomationCopy` gains the two
  branches of `Cleared`.
- **The new tests,** read case by case (`AutomationNoticeTest`, `AutomationControllerTest`, `RackControllerTest`,
  the three ViewModels' tests, `LaneHeaderTest`, `ControlMenuTest`, `ShowAutomationNoticesTest`, `EffectCardTest`,
  `EqPlotTest`, the glide cases of `LiveControlTest`): none found that cannot fail for what it names, apart from
  finding 5 and the two points under "Left as it is".

### Left as it is

- **The two stopped knob glide cases** of `LiveControlTest` pass on the knob's own turn (feature 013), so they pin
  behaviour older than the phase. They stay: they hold that the phase did not break it.
- **No case puts a hand under a playing knob's glide or a pan slider's.** The fader's and the gain slider's cases
  hold the rule (a hand ends the glide); the knob and the pan slider go through the same `take`.
- **Automation that goes off in the middle of a glide** puts the handle at the composed value at once: a jump of
  at most the rest of 300 ms. The contract's "stays where it is" is read for the value the hand left.
- **A handle's drag still stores the value on show of its other setting** (a node dragged to the side stores the
  gain its curve showed, under the curve that stays on). Keeping the stored one would make the rack's answer differ
  from what the plot asked for, and the plot would glide a key's step that is to be shown at once. For the owner's
  word (`screenshots/NOTES.md`).
- **The Timeline's queue of messages** (finding 5): a late "Recorded" or "Automation cleared" is still true when
  its turn comes, and the second is taken down at once when its "Undo" has passed.

### Not checked in this review

The existing cases of `LaneHeaderTest` and `TimelineAutomationTest` that the phase only gave the menu's tag were read
as changed lines, not in full; `screenshots/NOTES.md` and the documents outside `app/`; the platform actuals, which
the phase does not touch.

### What only a run could show

- **Whether the older allocation tests stay at nothing under the three JVM flags:** they do (runs 0199, 0202, 0210,
  0212). CI's Temurin 21 knows the flags; a JVM without the C2 compiler would need
  `-XX:+IgnoreUnrecognizedVMOptions` beside them.
- **The glide tests' thresholds on devices and at 120 Hz,** and a slider's first glide frame on iOS: the lanes below.
- **Finding 4's cost on a device** (an allocation trace of the track settings while a volume curve plays), and the
  time inside `automation.laneFrame` with several gliding controls: the measurement session's (T152 on).
- **Findings 1 and 2 by hand:** quickstart §9 with an equaliser's node dragged to the side during playback, and Home
  on an armed knob during a first pass; **finding 5** with two hand-overs in a row on the Timeline. The walk is in
  the notes.

### Lanes run on the fixes (through `gradle-run`, `--warning-mode all`)

The rows are those of `screenshots/NOTES.md`.

- Run 0209: `RackControllerTest` against the old guards of `handle` and `returned`: 78 cases, the two new ones of
  findings 2 and 3 fail, each for its reason. Run 0211: `AutomationNoticeTest` against the old
  `automationNoticeShown`: 21 cases, finding 5's fails for its reason.
- Run 0210, `:shared:core` and `:shared:ui` on the host with findings 1 to 4 fixed: `:shared:ui` 1 482 cases, no
  failure, no warning. Run 0212, `checkAndroidHost` with all five: `:shared:ui` 1 483 cases, no failure, no warning.
- Run 0213, `checkAndroidDevice` on the Pixel 6 Pro with all five: `:shared:ui` 3 148 cases, the two that fail are
  feature 014's at the base and nothing else; `EqPlotTest`'s two new cases of finding 1 are among the green. Row 214,
  the app module's own device tests there: 59 cases, no failure. Row 216, `checkIos` on the iPhone 18 Pro
  simulator: `:shared:ui` 3 153 cases, no failure.
- **Finding 1 was then seen by hand** on the Pixel 6 Pro (quickstart §9's walk, `screenshots/NOTES.md`): with a
  curve on band 2's gain and the project playing, the node dragged to the side went from 400 Hz to 844 Hz, the gain
  stayed on its curve at +9.7 dB and no notice came.
- **The same walk found the showing half of finding 5**: after an undo had given the fader its curve back, the
  notice that was already on show still said "Automation off" for the rest of its ten seconds. The message is now
  taken down when every setting it names follows its curve again or has lost it (`AutomationController.handedBack`,
  the contract's §7). Row 217: the two new cases of `AutomationControllerTest` fail without it; row 218: the UI
  module's host tests with it, 1 485 cases, no failure, no warning.

## Phase 8, shaping the line (T108, 2026-12-27)

**What was reviewed.** The phase's work before it came onto the branch, as `git diff 9246860e 21dd13f3 -- app/` on its
side branch (20 files): the bend handle, the band and the marking in the lane's one draw node
(`UI/automation/LaneDraw.kt`, `AutomationLane.kt`); the handle's drag and double tap, a point's double tap, the held
touch that marks a stretch and the group's drag in the lane's one handler (`UI/automation/LaneGestures.kt`); `setBend`,
`deletePoint`, `selectAll` and the group's moves (`UI/automation/AutomationController.kt`, `AutomationCallbacks.kt`);
"Select all" in the lane's menu (`LaneHeader.kt`, `LaneStrip.kt`, `LaneColumn.kt`); the developer view's page "Bend"
(`UI/devtools/BendPanel.kt`, `BendState.kt`, `CurveGallery.kt` and its copy, defaults and tags); and the phase's test
classes (`AutomationLaneGestureTest`, `AutomationLaneDrawTest`, `LaneHeaderTest`, `PointBarTest`, `CurveGalleryTest` in
`uiTest`, `AutomationControllerTest` in `commonTest`).

**How.** A read-only agent of this session did the reading with `compose-performance` (`deferred-reads.md`,
`stability.md`), `compose-component-design` (`modifier-layout.md`, `slot-apis.md`), `kotlin-api-design`
(`functions.md`) and `compose-ui-testing-patterns` (`interaction-state.md`), against spec FR-025 to FR-030,
`contracts/automation-ui.md` §4 and `contracts/curve-toolkit-additions.md`. It edited, built and ran nothing. It
reported two risks, two defects, three smaller points, one reading of the spec to decide and one difference between a
KDoc and the code, and named what only a run can show. I read the cited lines of each finding before I changed
anything. The phase itself was written by helper agents of this session in a side worktree from one brief; what they
decided beyond the brief is in `screenshots/NOTES.md`.

### Findings

| # | File | Skill | Rule | What was found | What was done |
|---|------|-------|------|----------------|---------------|
| 1 | `UI/automation/LaneGestures.kt` (`LaneTouch.find`) | `compose-component-design` | spec FR-027: a handle is shown from a stretch of 44 dp on, and dragging it MUST bend. Contract §4 orders a point before the line only; "a point before a handle" was the writers' rule | **A risk, and a reading decided.** A handle was searched only where no point was within the touch's 22 dp. On a stretch of 48 dp the handle stands 24 dp from both its points, so it answered within about 2 dp of its centre along the line: a touch inside its ring moved the selected point beside it, or selected the other | Handles are always searched, and of a point and a handle within reach the nearer is the one touched (the point where they are equally near). A point keeps the half of the gap on its side. The case that pinned "point first" is two cases now: the nearer of the two is found by a double tap, and on a 50 dp stretch a drag beside the ring bends while one nearer the point moves the point |
| 2 | `UI/automation/LaneGestures.kt` (`dragBend`, and the tap's release) | `kotlin-api-design` | the KDoc of `movePoints`: an undo, or Delete in the point bar under another finger, leaves a place naming another point; contract §4, "made from the curve as it was at the touch" | **A defect, needing a second input.** A bend's drag went on calling `setBend` with the stretch's place of the touch after a point had gone: the stretch after it was bent, as a step of its own. The tap's release named its point the same way | The drag is given the lane and bends nothing more once the lane's selection or its number of points is another than at the touch; the step still closes once. A tap whose point or handle was found on a curve that has another number of points by the lift reports nothing and is no first tap of a double tap. One case each. The controller's own refusal (a stretch with no selected point at either end) is left for Phase 10, whose keys bend without a touch |
| 3 | `UI/automation/LaneGestures.kt` (`dragBend`) | (the design, T102) | spec FR-027 is met as written | **A risk for the owner's hand.** A stretch whose two values lie less than about 16 dp apart in the lane leaves the handle less than the touch slop to travel: the first move that is a drag already gives one of the two extremes | Not changed: the handle stands under the finger, as a point does. A relative mapping (the finger's travel over a fixed throw) is the repair if the owner finds it coarse at T159; it is among the readings in `screenshots/NOTES.md` |
| 4 | `uiTest/.../AutomationLaneGestureTest.kt` | `compose-ui-testing-patterns` | procedure step 4: assert an observable result of the behaviour named | **A defect in the tests.** With `touch.point == tapPoint && touch.bend == tapBend` taken out of the handler every case stayed green: the host added no point, so the second tap of "two taps on the line" never found one, and no case tapped a point and then the handle beside it | The host can answer `onAddPoint` as the controller does (the point on the curve, selected). Three quick taps on the line: one point added, the second tap a tap on it, the third removes it. A tap on the selected point and at once one on the handle bend nothing, and the reverse removes nothing |
| 5 | `UI/automation/LaneGestures.kt` (the double tap on a handle), `AutomationController.setBend` | `kotlin-api-design` | smallest accurate owner | **Smaller, with a defect in it.** "A bend made straight is a step of its own" was closed twice: by the controller, which closes nothing for a stretch that is straight already, and again by the lane without that condition. A double tap on a straight stretch's handle cut a fader's drag elsewhere into two undo steps, against the controller's own KDoc | The lane's `onSettle` after the double tap is gone; the gesture case expects one `bend` and no step closed by the lane. The split into `onSetBend(bend)` and `onStraighten` is left for Phase 10, which needs the second for Enter |
| 6 | `UI/automation/LaneDraw.kt` (`writeBends`), `AutomationController.setBend`, `LaneGestures.dragBend` | `kotlin-api-design` | one owner of "a level stretch has no bend"; the picture goes by travel | **Smaller.** The draw and the controller compared stored values, the drag compared travels. Volume points at −70 and −65 dB, which the fader's throw puts on one row, showed a ring that took the gesture and bent nothing | All three go by the setting's travel: no ring, no drag, no stored bend. A frame case and a controller case with −70 and −65 dB |
| 7 | `UI/automation/LaneGestures.kt` (what a double tap removes) | (a reading) | spec FR-025, "a selected point"; FR-028 | **A reading to decide.** Two quick taps on an unselected point remove it (the first selects, the second finds it selected); with several selected a double tap removes the one under the finger alone (the first tap has narrowed the selection) | Not changed: both follow from "every tap is answered at once" and both are undone by one undo. For the owner's word (`screenshots/NOTES.md`) |
| 8 | `uiTest/.../AutomationLaneDrawTest.kt`, `AutomationLaneGestureTest.kt`, `LaneHeaderTest.kt` | `compose-ui-testing-patterns` | "one wiring smoke test" | **Smaller.** The marking's band was tested on a box the test composed itself; nothing held that the handler writes the marking the lane draws. A bend's drag and a marking that are taken away, and "Select all" in the header column while a pass holds the curve, had no case | One case on the lane itself: a held touch drawn along it lays the band from where it was held to the finger, and after the lift over the points it selected. A cancelled bend drag settles once; a cancelled marking selects nothing (Android only: a test's touch cannot be taken away on iOS). The column's twin of the strip's case |
| 9 | `UI/automation/LaneGestures.kt` (KDoc) | — | the KDoc and the behaviour differ | **Smaller.** "A gesture that has had a second finger down adds, selects, clears and moves nothing" holds before a drag begins; a drag or a marking that is under way stays the lane's, and a second finger may take it over when the first lifts, as with a point's drag since Phase 5 | The KDoc says so. The behaviour is as it was |

### Checked and found in order

- **The draw node** (`compose-performance`). `writeBends` and `holdBend` are an int loop over value classes with
  the scratch curves reused and arrays that grow by doubling: nothing is allocated per draw once grown. `writeBand`,
  `drawLaneBand` and `drawLaneBends` use inline draw calls; the handle's style is built once inside `remember`.
  `LaneMarking` is read in `writeBand` only, so in the draw phase: the lane's composition reads none of it.
  `AutomationLane` has no new parameter; the strip and the column add one lambda and one Boolean of the shape of
  `onClear` and `canClear`, and the menu's items are remembered on the two Booleans.
- **One handler** (`compose-component-design`). One `pointerInput` with its keys unchanged, one classification
  (`LaneTouch.find`), and the same order in `find`, in the gesture's branches, in the tap's `when` and in the KDocs.
  `LaneMenu`'s `onSelectAll` and `canSelectAll` are an action and its availability, not a shape flag; both entries are
  always listed, "Select all" above "Clear automation". `BendPanel(state, modifier)` keeps its state in a `@Stable`
  holder and hands the modifier once to its root.
- **`Bend` in the gestures** (`kotlin-api-design`). A point never stores `Bend.Straight`. `Bend.moulded` takes the
  fraction from the first value's travel to the second's, also for a falling stretch, clamped beyond the two; every
  move moulds the bend of the touch, not the last move's. No interpolation by hand in `ui.automation`: the handle's
  place comes from `bendTo` and `slice`, distances from `Curve.nearest`. `selectAll` goes through `select`, which
  refuses a take and a written setting; `deletePoint` refuses the same, removes a curve's only point with the curve
  and clears this lane's selection only.
- **The gesture cases** (`compose-ui-testing-patterns`). The handler through callbacks on a host, the drawing through
  pixel maps of the real lane, the commands in the controller's unit test. Every double-tap case holds the clock and
  gives its gaps by hand. The ring's and the band's thresholds were reasoned at densities 1.0 and 2.625. No case was
  weakened: `assertNothingChanged` and the soak's assertion are stricter than before.
- **By hand, through the handler:** a tap is answered once; a held touch that lifts does nothing; no marking while
  the lane is locked or written, at the touch, at the long-press time and at the release; `marking.end()` is always
  reached and `onSettle` runs once per drag; the marking's ends are inclusive; after a removal or a straightening no
  tap is kept; the band is clamped to the lane and the rings are clipped and found anew at every draw.

### Left as it is

- **Finding 3** (the handle on a low stretch) and **finding 7** (what a double tap removes): for the owner.
- **The command's two meanings of no bend** (finding 5): `setBend(…, null)` still means "straight, as a step of its
  own". Phase 10 splits it when Enter needs it.
- **`AutomationLaneGestureTest`'s two assertions on where the host's own `placed()` put a dragged point** prove the
  host and the core's `PointPlacement`, not the lane; what the lane owes is held by the assertions after them. They
  stay as the case's own ground.
- **A second finger during a marking** takes it over when the first lifts and the release still selects (finding 9).

### Not checked in this review

`PointBar.kt`, which has no change in this phase; the skill references the review did not route to
(`composition-contracts.md`, `value-classes.md`, `multiplatform-boundaries.md`); the touch slop on iOS.

### What only a run could show

- **Whether it compiles:** it did at the first try, with three deprecated calls in a test file as the only warnings
  (row 223 of `screenshots/NOTES.md`).
- **The ring's and the band's pixel thresholds on real densities,** the readout against a sampled ring pixel, and the
  band's row against the top label: the draw cases pass at 3.0 (the iPhone 18 Pro simulator) and at 3.5 (the Pixel
  6 Pro); the density of 1.0 is the desktop emulators', which run with Phase 9's lanes.
- **The SC-002 soak with the lane now waiting for the long-press time under every touch away from a point:** the
  thousand seeded gestures of `AutomationLaneGestureTest` pass on the simulator and on the Pixel.
- **A frame between two taps of one injection with the clock held:** the double-tap cases pass on both dispatchers,
  the three that compose between taps among them.
- **iOS under the marking** (`withTimeoutOrNull`, `dragByPointer`): the marking cases pass there, and the walk on the
  simulator marks three points with a real held touch. The two cases of a gesture that is taken away return at once
  on iOS and run for real on Android.
- **Feel** (findings 1 and 3, and the handle's first jump to the finger's row): the owner's, at T159. By hand on the
  Pixel a ring on a 93 dp stretch was dragged up and down and double-tapped from its centre without the points
  beside it answering.
- **The undo steps of a bend's drag with another edit in the air,** and **what `writeBends` allocates per draw**
  (`AutomationAllocationTest` has no case for it): not run. The second is the measurement session's (T152 on).

### Lanes run on the fixes (through `gradle-run`, `--warning-mode all`)

The rows are those of `screenshots/NOTES.md`.

- Row 227: the first compile of the repairs stopped inside the Kotlin compiler's incremental state, not in the
  sources; row 228, the task compiled anew: `:shared:ui` on the host, 1 503 cases, no failure, no warning.
- Row 229, the three changed classes on the iPhone 18 Pro simulator: 153 cases, no failure. Row 230, the host again
  with the controller's level rule by travel and the stale tap's guard: 1 503 cases, no failure, no warning.
- Row 231, the three classes on the Pixel 6 Pro: 154 cases, no failure, the cancelled bend drag and the cancelled
  marking among them.
- Row 232, `checkIos` on the iPhone 18 Pro simulator: `:shared:ui` 3 213 cases, no failure.
- The Pixel's whole device lane with these repairs runs with Phase 9's (the rows of T113), as do the other targets.
- **By hand on the Pixel 6 Pro** (quickstart §10's walk, `screenshots/NOTES.md`): the ring dragged both ways and
  double-tapped, a point tapped onto the bent line, a point stopped at its neighbour's place and the project played
  across it, three points marked by a held touch with the band under the finger, lowered, deleted and undone, and
  "Select all" stepped down to the foot.

## Phase 9, the master's fade (T114, 2026-12-28)

**What was reviewed.** The phase's work before it came onto the branch, as `git diff 21dd13f3 1402dab5 -- app/` on its
side branch (34 files): the Master row as the track list's last item (`UI/timeline/components/MasterRow.kt`,
`TrackList.kt`, `TimelineScreenContent.kt`), the toolbar's entry and the controller's `showMaster`
(`TimelineToolbar.kt`, `UI/automation/AutomationController.kt`), the master volume as a control with its mark, menu,
live value and glide (`UI/mixer/MasterStrip.kt`, `UI/transport/MasterVolumeSlider.kt`, `MasterVolumePopup.kt`,
`TransportBar.kt`, `UI/effects/NestedTransport.kt`, the mixer window's and the track settings' view models), the
master's effects screen as a holder of automation (`UI/effects/MasterEffectsScreen*.kt`, `MasterEffectsViewModel.kt`),
rule 6 on the master volume in its three callers, and the phase's test classes (`TimelineAutomationTest`,
`LiveControlTest`, `ControlMenuTest`, `SettingListTest` in `uiTest`; `AutomationAgreementTest`,
`AutomationControllerTest`, `TimelineViewModelTest`, `MixerWindowViewModelTest`, `NestedTransportTest`,
`MasterEffectsViewModelTest`, `TransportUiStateTest` in `commonTest`).

**How.** A read-only agent of this session did the reading with `compose-state-and-effects` (the Master row as state
of the screen, the list's two effects), `kotlin-control-flow` (the readers of `RackTarget` and `RowKind`, the three
guards of rule 6), `compose-component-design` (the row's header, the new parameters) and
`compose-ui-testing-patterns` (the additions), against the story's seven scenarios, FR-005 to FR-010, FR-039 to
FR-042 and `contracts/automation-ui.md` §2 and §9 to §13. It edited, built and ran nothing. It reported one defect,
one reading of the spec, six gaps in the tests and six smaller points, and named what only a run can show. The
defect is the one the simulator's walk of quickstart §11 had shown an hour before the report came
(`screenshots/NOTES.md`, rows 236 and 237); the review named its second case and its reach. I read the cited lines
of each finding before I changed anything. The repairs were written by me (R1, R4, R6, R7, R9 to R11, R13) and by a
helper agent of this session from a brief (R2, R3, R5, R8), in this worktree, with no Gradle run while either
wrote.

### Findings

| # | File | Skill | Rule | What was found | What was done |
|---|------|-------|------|----------------|---------------|
| R1 | `UI/timeline/components/TrackList.kt` (the reveal, the follow), `UI/timeline/TimelineViewModel.kt` (`showAutomation`), `UI/automation/AutomationController.kt` (`showMaster`) | `compose-state-and-effects` | the story's fifth scenario, "the mixer does not cover it"; FR-006 "in view"; FR-010 | **A defect.** The list runs under the mixer's sheet and judged "in view" by its own viewport: the Master row, which is always the last item, opened behind the half-height sheet after "Show automation" on the master's fader, and so did the last tracks' rows (that part since Phase 7). Second case: "Master automation" from the toolbar's menu with the sheet at full height opened the row wholly unseen | The list's foot has room of the open sheet's height and "in view" is above the sheet. A row asked for with its lane grows after the request, so at the list's foot the first scroll stopped 128 dp short: the reveal now follows the row frame by frame until it has its height, for a second at most, and a finger on the list ends it. "Master automation" on the Timeline moves the sheet as "Show automation" does when the row opens. Cases: two in `TimelineAutomationTest` (they failed first, row 236), one in `TimelineViewModelTest`. **Left for the owner:** where the half-height sheet leaves less than the row's 272 dp (an expanded window keeps 192 dp; a phone whose lanes box is under 528 dp) the row stands at the list's top with its foot behind the sheet; FR-010 fixes what the sheet does, and closing it there is the other answer |
| R2 | `UI/mixer/MasterStrip.kt`, `UI/transport/MasterVolumeSlider.kt`, `MasterVolumePopup.kt` | `compose-component-design` | FR-040: every control and readout, "the transport bar's master volume", at the display's rate | **A reading of the spec, decided for the spec's words.** The master volume's three percentages were composed text: beside a handle drawn each frame they stepped ten times a second, up to 100 ms late | The three texts are drawn from the volume's source while one is followed, by `DrawnValue`, which gained a writer for the words ("80%", as composed, not the scale's "80 %") and an alignment (the bar's and the pop-up's stand at the end of a fixed room). Without a source each text is the composed one, as it was. Seven cases in `LiveControlTest` |
| R3 | `commonTest/.../TimelineViewModelTest.kt`, `MixerWindowViewModelTest.kt`, `NestedTransportTest.kt`, `MasterEffectsViewModelTest.kt` | `compose-ui-testing-patterns` | a case can fail for the reason it names | **A gap.** Rule 6's cases reported the value on show and then one percent off; none reported the stored volume while the curve's other value was on show, which must hand over, so a guard that also returned on the stored value passed all four. `NestedTransport`'s two branches while the project plays were in no case | Four cases report the stored 80 with 60 on show: the curve goes off, 80 is stored, one notice. Two more for `NestedTransport`: the volume on show while the project plays is the curve's where the listener is, and while the volume is armed and the project plays every report is the pass's |
| R4 | `commonTest/.../AutomationAgreementTest.kt` | `compose-ui-testing-patterns` | the same | **A gap.** The walk never said which kinds of setting it drew a curve on, never moved the playhead (every value on show was the one at the start), and kept the last track | The walk notes the kind of every setting that has a curve and all five are asserted (a track's volume and pan, the master volume, a knob of a track's rack and of the master's). A "Seek" step moves the stopped playhead, and the strips' gain and pan and the master's percent are held against the curve's own `valueAt` there, with a count of values that were a curve's and not the stored one. After the walk every track is deleted and thirty more steps are made in a project without tracks, the Master row open |
| R5 | `uiTest/.../LiveControlTest.kt` | `compose-ui-testing-patterns` | the same | **A gap.** "Nothing else of the form changes" compared two forms that were both the new one; the form without automation was never compared with it, and the pop-up's two branches had no case | Two cases: the bar's inline form without automation against the form given the volume's automation (bounds and pixels, exact, with no commands and with commands offered), and the pop-up's slider, percentage and card (bounds) |
| R6 | `uiTest/.../TimelineAutomationTest.kt` | `compose-ui-testing-patterns` | the same | **A gap.** The Master row's growth case passed for a row grown from a closed row's height | Three frames in, the row is lower than a track's closed row |
| R7 | `uiTest/.../TimelineAutomationTest.kt` | `compose-ui-testing-patterns` | the product's own path | **A gap.** The ViewModel hands over the master's lane and the row to bring into view in one state for a closed row; no case did | One case with nine tracks: one report, the row whole in view at its height. The last track's row asked for at the list's foot is held whole in view too |
| R8 | `uiTest/.../LiveControlTest.kt` | `compose-ui-testing-patterns` | the same | **Smaller.** "Without composing again" counts the slider's own body, not the `track` slot the lit rail is drawn in | Said in the case's KDoc; the count is unchanged |
| R9 | `UI/timeline/components/TrackList.kt` (`dropZoneAt`) | `kotlin-control-flow` | a branch names what it decides | **Smaller.** The Master row was told from a track by a cast of its key that failed | The Master row's key is asked first, by name |
| R10 | `UI/timeline/components/MasterRow.kt` against `TrackLane.kt`, `TrackRow.kt`; `UI/mixer/MasterUi.kt` against `UI/effects/NestedTransport.kt` | `compose-component-design` | one owner | **Smaller.** Copies that could drift with no failing test: the lane's ground and grid, the row's growth, the holder of the last lane, and the master volume's whole percent on show | `drawLaneGround` draws both lanes' ground, bar lines and snap lines; `grownHeight` and `LastLane` are the track row's, used by both; `AutomationUiMapper.masterPercent` makes the one figure. **Left:** the slider's "stands" rule beside `TembraSlider`'s, which are two controls' own |
| R11 | `UI/automation/LaneStrip.kt` | `compose-component-design` | FR-006: nothing of a track | **Smaller.** In the short arrangement the Master row's strip led with a disc in the first track's colour | The disc's place stays, empty, for an owner that is no track; "Master" starts where a track's name does. One case in `LaneHeaderTest` |
| R12 | `UI/timeline/components/TrackList.kt`, `TimelineScreenContent.kt` | (a reading) | feature 011, FR-026 | **A reading.** With the Master row open in a project without tracks a dropped file lands at the snapped beat under the pointer; with the invitation on show it lands at the start | Left: the row has a lane and a place in time, the invitation has neither. For the owner |
| R13 | `UI/effects/NestedTransport.kt`, `UI/mixer/MixerWindowViewModel.kt` | `kotlin-control-flow` | the three guards alike | **Smaller, not reachable today.** Two of the three guards compared the unclamped report | All three compare the clamped one |
| R14 | `UI/effects/NestedTransport.kt` as the Pads bar builds it | (known) | spec, "Pads is not changed"; FR-040 | **Known, with a consequence.** The Pads bar offers no automation of the master volume: while the master's curve plays it shows the stored volume, a move of it hands the volume over, and the notice is shown when the Timeline is next in front | Left as decided in the phase; for the owner |

### Checked and found in order

- **`compose-state-and-effects`.** One owner of the row on show (the store feeds the screen's state, `rememberMasterRow`
  adds only the closing frames and is held once). A row open at first composition is not followed. The follow is
  keyed by the row's opening and ends when grown, on close and on leaving composition; the reveal is keyed by the
  request. A project without tracks: the invitation leaves at once and returns when the row has shrunk. The master's
  effects screen has the shape of the track settings'. Every remembered `ControlAutomation` has its keys.
- **`kotlin-control-flow`.** The readers of `RackTarget` and `RowKind` are exhaustive without `else`. The one-lane rule
  is the store's and holds for the Master row. `reconciled` drops what a removed master effect leaves. Rule 6's
  guards give null without a project and while armed and playing; one notice, for a curve that was on before and off
  after; the percent is rounded, then clamped.
- **`compose-component-design`.** `MasterRow` takes its modifier first and applies it once at each branch's root; its
  heights are `RowGeometry`'s. New parameters are last and defaulted; the Pads bar takes the old branches. The pop-up
  closes only for "Show automation". The lit rail starts from the right in a right-to-left layout. No user-facing
  string outside `AutomationCopy` and no tag beyond `timeline.row.master`.
- **`compose-ui-testing-patterns`.** The cases of the clip drag over the Master row, the drop, the closing row, the
  many tracks, the reveal, the overflow in four windows, Close's name, the title tap and the three arrangements can
  each fail for the reason they name.

### Not checked in this review

The perf journeys and their mirrors, `PerfAnchorsCatalogueTest` and the iOS project (Phase 11's); Compose's and
Material's internals (scroll priorities, lazy items of no height, pop-up windows, the slider's tap) were stated from
knowledge of the library, not from 1.13's sources.

### What only a run could show

- **Whether it compiles:** the phase did at the first try without a warning (row 234 of `screenshots/NOTES.md`), and
  so did the repairs (row 238).
- **The row behind the sheet (R1), on a device.** The simulator's walk of quickstart §11 showed it before the review
  named it. On the repaired build the same walk reads the Master row's lane ending where the sheet's handle begins
  (iPhone 18 Pro simulator), and by hand on the Pixel 6 Pro the row stands whole between the list's top and the
  sheet, after "Show automation" on the master's fader and after "Master automation" from the menu with the sheet
  open.
- **The follow of a growing row.** The first repair scrolled once and the row then grew 128 dp behind the sheet (row
  237); the second followed it and stopped two pixels short, because I had let it end within 2 px of the height for a
  rounding the row does not have (row 239); it now ends at the row's own rounded height (row 240). A track whose
  inline settings are open under it is one list item with them and has that height at once: its row then grows into
  the room the settings had, which is in view, and no case holds that yet.
- **The percentages drawn from the source (R2), in pixels:** the pop-up's and the strip's cases compare pixels with
  the clock held and pass at 3.0 (the simulator) and at 3.5 (the Pixel 6 Pro, with the device lane). On the Pixel
  the strip's percentage read 69 %, 48 % and 14 % in captures taken while the project played across the fall.
- **Compose's internals the review stated from knowledge:** a `scrollToItem` under a finger ends the follow and not
  the effect. No case held that, so one was added after the lanes
  (`aFingerOnTheListKeepsItFromTheRowToShowAndTheRequestIsAnswered`): with a finger holding the list the row asked
  for is not scrolled to, the request is answered once, and the row asked for again after the lift comes into view.
  It passes (row 244) and fails without the follow's handler, the request unanswered (row 245). A lazy item of no
  height (the Master row as it starts to grow) is composed and followed: the Master row's cases pass.
- **Feel:** the row's rise with the list following it, and the sheet stepping back for "Master automation", are the
  owner's to see at T159.
- **Not run:** a window where the half-height sheet leaves less than the row's height (the owner's decision in R1);
  a right-to-left layout for the percentages; the undo history after a report of an unchanged volume from a caller
  without the guard (there is none).

### Lanes run on the fixes (through `gradle-run`, `--warning-mode all`)

The rows are those of `screenshots/NOTES.md`.

- Row 236: the two new cases of R1 failed before the repair, for the reason the walk showed. Row 237: with the
  list's foot making room, the Master row's case passed and the last track's did not; the host task stopped in the
  Kotlin compiler's incremental state.
- Row 238, every repair, the host compiled anew: `:shared:ui` 1 546 cases, no failure, no warning.
- Row 239, `checkIos` on the iPhone 18 Pro simulator: `:shared:ui` 3 301 cases, one failure (the two pixels above).
  Row 240, `TimelineAutomationTest` there after it: 60 cases, no failure.
- Row 242, the final code: `checkAndroidHost` (ui 1 546), `checkIos` on the iPhone 18 Pro simulator (ui 3 301) and
  the engine's C++ tests made to run (680 of 680): no failure, no warning.
- Row 243, the Pixel 6 Pro's device lane: the ui module's test compile stopped in the Kotlin compiler's incremental
  state again and its tests did not run; the other three modules' passed. Rows 244 and 245: the finger's case on the
  simulator, passing, and failing without the handler.
- **Through the app whole:** quickstart §11 on the iPhone 18 Pro simulator (`testAutomationWalkMaster`, one test, no
  failure, 124 s) and by hand on the Pixel 6 Pro (`screenshots/NOTES.md`, Phase 9).
