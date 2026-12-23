# Contract: owning skills, the review and the threads

Constitution Principle VIII: Kotlin and Compose code is written and reviewed under the Chris Banes
skills, routed through `using-chrisbanes-skills` (research R33). Part A names the owner and its
rules for each package of this feature, part B the review that every phase ends with, part C what
runs on which thread and how that is shown.

## A. Skill contracts by package

| Package or files | Owning skill | Rules held in this feature |
|---|---|---|
| `core.automation` (model, scales, splice, placement), `core.curve.Bend` and `ThinPoints`, the new edits in `core.project` | `kotlin-api-design` | An address is a sealed type with one case per kind of setting, so an impossible one (the master's pan) cannot be written; a curve cannot be empty and a holder cannot be an empty object (`null` instead); one top-level type per file; a function lives on the type it reads (`AutomationCurve.valueAt`, `Bend.split`) or, when it takes several, in a named object (`AutomationSplice`, `PointPlacement`); `ThinPoints` is a class and not an object, because its one instance keeps the stack of spans between calls, which is what lets a call allocate nothing once a run of that length has been thinned; edits carry a place (`at`), never a value the editor could compute itself; no new `expect`/`actual`; everything is `internal` unless another module reads it |
| `ProjectEditor`, `ProjectSession.applyToEngine` and `coalesces`, `ProjectChange.between` and its readers (`EffectsCopy.step`, `AutomationCopy.step`, `RackController.onShow`, `TimelineViewModel.onShow`), `EditRejection` copy, the readers of `AutomationTarget`, `AutomationNotice` and `AutomationMark` | `kotlin-control-flow` | Every `when` over a sealed type or an enum stays exhaustive without `else`; a branch reads a subtype's fields through the smart cast; guard clauses return early; a nullable curve is branched on once, at the top of a function |
| `AutomationAudio`, `EngineCurve`, `EnginePoints`, both actuals, `FakeAudioEngine` | `kotlin-api-design` | The seam speaks what the engine speaks (indices, handles, travel) because only the session can translate; out-values are caller-owned mutable snapshots, as `TransportSnapshot` is; `EnginePoints` is built once and never changed; no call suspends or blocks |
| `AutomationRecorder`, `AutomationEngineSync`, `AutomationTelemetry`, `AutomationAckWatcher`, the session's notice, `AutomationController`'s step timer | `kotlin-concurrency-and-flow` | Work is launched in the owner's scope (the session's, `viewModelScope`), never in an `init` of a type without one and never in `GlobalScope`; the recorder's watch is one job that exists only while a stretch is open and is cancelled with it; a notice is state with an acknowledgement, not a `SharedFlow` or the channel; no `runBlocking`; tests run on a test dispatcher with a scripted transport |
| `AutomationViewStore`, `AutomationController`, `TimelineViewModel`, `TimelineScreen` and `TimelineScreenContent`, the mixer's, the track settings' and the master effects' ViewModels | `compose-state-and-effects` | Three seams: wiring, state holder, plain content; nothing below a wiring composable sees a ViewModel, the session or the store; callbacks are one remembered `AutomationCallbacks`; the request to show a lane is state that Timeline acts on in an effect keyed by it and then clears; snackbars are shown from state |
| `AutomationLane`, `LaneHeader`'s value, the live paths of `Fader`, `Knob`, `GainSlider`, `PanSlider`, `MasterVolumeSlider`, `GainReadout`, `EffectPlot`, `TrackLane`, `TrackRow`, `TrackList` | `compose-performance` | Telemetry is read in draw lambdas only (the deferred-reads reference): `LiveValue.read`, `LiveSettings.read`, the growing stretch; no snapshot state is written in the draw or layout phase; parameters are immutable or stable (`LaneUi`, `AutomationCurve` over persistent lists, `SettingScale` implementations are objects or data classes); the lane is one draw node, so a moving value recomposes nothing; a drawn readout's string is rebuilt only when its shown digits change; `AutomationAllocationTest` holds a frame to no allocation |
| `AutomationLane`, `LaneHeader`, `LaneStrip`, `LaneColumn`, `PointBar`, `SettingList`, `ControlMenu`, `Modifier.automationMark` | `compose-component-design` | `modifier` is the first optional parameter and is applied to the root once; state in, events out; no boolean that turns one component into another (`LaneStrip` and `LaneColumn` are two arrangements of the same parts); `ControlMenu` takes its control as a slot and adds nothing to the control's own parameters but `live`; a control without automation is called exactly as before |
| The row's growth and the clips' dimming, a control gliding to its curve, the selected point | `compose-animations` | One transition drives the row's height, the dimming and the neighbours; values that follow a finger or a curve are set with `snapTo`, never animated; reduce motion ends every one of them on the next frame |
| The lane's keys and focus, the Tab order of a row, the menu key on a control, the shortcuts | `compose-focus-navigation` | One focus target for the lane; the point in focus is state, not a requester per point; keys are consumed only when handled and in `onKeyEvent`, not the preview pass, so menus and text fields win; the focus ring is drawn on the cursor's point; focus survives a change of the shown setting and a resize |
| `uiTest` and the previews of `ui.automation`, the changed controls' tests | `compose-ui-testing-patterns` | Tests drive the stateless content with state and scripted telemetry; they start with `audio.tembra.ui.testing.runComposeUiTest`; assertions are on semantics, bounds and recorded callbacks; pixels are read only where the drawing itself is what is held, in these places: the lane's layers in `AutomationLaneDrawTest`; the ring of an armed control in `ControlMenuTest`, the only proof of FR-039's ring; the lit "Record moves" button in `LaneHeaderTest`, the only proof of FR-031's lit button, with the header parts' hover states and the value drawn from a source there; a live control's handle, arc and drawn value and the shapes of the marks in `LiveControlTest` (FR-039, FR-040); the clips dimmed under an open lane in `TimelineAutomationTest` (FR-004); and the screenshot matrix; `mainClock.autoAdvance = false` where a live value is drawn; pointer kinds are injected as such (touch, mouse; mouse gestures through `performMouseInput`), while a control's hover, press and focus states are reached through an injected `MutableInteractionSource`, never by simulating pointer input; the key tests are declared per lane with `supportsKeyboardInputMode`, as the mixer's are, and never skipped with a silent return; every interactive element is found by its tag |
| Every Gradle command | `gradle-run` | No bare `./gradlew` from an agent session; the wrapper's ledger is quoted in the evidence. `tracepulse` is handed artifacts built that way (`--no-build`, `--apk`); `profile generate`, which starts the wrapper itself, is the one run outside it (plan, Complexity Tracking 6) |

A second skill is loaded for a file only where it owns an independent decision there:
`kotlin-control-flow` for `AutomationRecorder`'s state machine, `compose-performance` for
`ControlMenu`'s mark.

## B. The review at the end of each phase

1. List the files the phase added or changed (`git diff --name-only <phase start>..HEAD`, scoped to
   `app/`).
2. For each file, load its owning skill by the table above and read the file against the skill's
   rules and the rows above.
3. Write the findings to `specs/015-automation/evidence/skill-review.md`: one section per phase,
   one row per finding (file, skill, rule, what was found, what was done). A phase with no finding
   says so and names the files read.
4. Fix every finding in the same phase, or record why it stands (a rule the constitution or a
   contract overrides) with a pointer to that text.
5. Run the lanes the fixes touch through `gradle-run`, with `--warning-mode all`.
6. In the final review of the whole diff, produce the compose compiler report (`./gradlew
   :shared:ui:assembleRelease -PcomposeReports=true` through `gradle-run`; the report is written
   under `shared/ui/build/compose_compiler/` and copied to
   `specs/015-automation/evidence/compose-report/`) and read it as the evidence for
   `compose-performance`: every composable this feature adds or changes that is restartable but not
   skippable, and every unstable parameter of one, is either fixed or explained in
   `skill-review.md` (the constitution's quality gate). `LiveValue` and `LiveSettings` are `fun
   interface`s and must be reported stable where they are passed.

The review is done by reading the code, not by asserting compliance; a row that says "no issue"
without naming what was checked does not count.

## C. Threads

| Part | Deliverable | Pass condition |
|---|---|---|
| The callback | The table's take, `curve_eval`, `travel_laws`, `correction`, `strip_automation`, `effect_feed`, the effects' control steps | In `TEMBRA_RT_SOURCES` (the trace poison holds: no trace scope in any of them); `automation_realtime_test` with the allocation hook shows no allocation with a full table; no mutex is taken; loops are bounded by the entries of one target (at most 98), the block's frames over 32, and the 12 steps of a binary search after a jump |
| Host threads | `tembra_automation_set`, `tembra_automation_replace` (validation, one allocation per curve, one table copy), the retire list | The host mutex is never taken by the callback; a retired curve is freed two rendered blocks after its table was replaced and never earlier (`automation_table_test`) |
| The main thread | Edits, `AutomationMapper`, `setAutomation`, the recorder, thinning, the UI | `automation.pointDrag`, `automation.laneFrame` and `automation.writeFrame` within a frame in the sessions; `setAutomation` copies one curve (at most 96 KB) and one table (102 KB) |
| The recorder's watch | One coroutine on the main dispatcher in the session's scope, alive only while a stretch is open | `AutomationRecorderTest` asserts that no job exists before a grip and after the last release |
| Measurement builds only | `AutomationAckWatcher`'s poll | Absent when `PerfBuild.PERF_ENABLED` is false (a test with the flag off records no call to `readAutomation` from it) |

**The callback.** Nothing Kotlin is on it. It reads the table through a triple buffer and the
curves through pointers to immutable objects the host keeps alive; it writes the state through a
seqlock and the counters through atomics. It never allocates, frees, locks, traces or waits.

**The draw phase.** A live control's handle and readout, the lane header's value and the growing
stretch are computed in draw lambdas from one read of the transport's audible position per frame.
They write no snapshot state. The value a control holds in composition (for its semantics, and
while stopped) comes from the session's position at 10 Hz, as the playhead's label does today: no
state is written at display rate anywhere in this feature.

**The recorder.** It reads the transport when a control reports a value (to place it) and once a
frame while a stretch is open (to see a wrap). Both run on the main thread in response to input or
the frame clock, neither on the callback, and neither writes UI state per frame: the growing
stretch is read by the lane's draw lambda from the recorder's own arrays.
