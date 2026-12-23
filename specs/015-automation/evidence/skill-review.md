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

