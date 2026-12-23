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
