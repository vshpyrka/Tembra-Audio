# Compose compiler report (feature 014; T163)

- Command: `./gradlew :shared:ui:compileAndroidMain -PcomposeReports=true --rerun --warning-mode all`, through the
  `gradle-run` wrapper, on 2026-12-15 over the branch's working tree (HEAD `4432a3d4` with the feature's uncommitted
  changes). As features 012 and 013 recorded, the `:shared:ui:assembleRelease` of the task list does not exist on the
  KMP library; the report is written by the compile (`--rerun` because the report's destination is not a compile
  input). The property is read in `app/build-logic/src/main/kotlin/tembra.kmp.compose.gradle.kts`. Result:
  `BUILD SUCCESSFUL`, no warning (`screenshots/NOTES.md`, Gradle row 204).
- Source: `app/shared/ui/build/compose_compiler/tembra_shared:ui-composables.txt` (349 composables, the whole module:
  every `@Composable` declared in `ui/pads` is in it) and `…-classes.txt` (425 classes). `composables.txt` and
  `classes.txt` beside this file hold the entries of every composable and class declared in a file of `:shared:ui`
  that the feature added (136 files) or changed (105) against `main`: 73 composables and 147 classes, copied whole. A
  changed file brings its untouched declarations with it (the `AppBindings` factories, every `SessionMessage` case),
  so the two files are a superset of the feature.
- One code change came out of this reading, after the report was written (rows 205 and 206): `StepGrid.of` returns
  one instance per signature (below). It changes no composable's signature, so the report was not produced again.

## Result

Every composable the feature added is restartable and skippable, except three that return a value and are therefore
neither, by design. No composable of the feature is restartable but not skippable.

| Not restartable, not skippable | Why |
|---|---|
| `pads.rememberPatternControls`, `pads.rememberStepHaptics` | `remember*` helpers that return the remembered object |
| `pads.padsKeyHandling` | a `@Composable` function that returns a `Modifier` (as `shortcuts.nestedTimelineKeyHandling`) |

## The feature's new composables

All skippable. Strong skipping compares a parameter the compiler did not infer stable by instance, so what matters is
whether the caller hands in the same instance while nothing changed. Those parameters, and what the callers pass:

| Composable | Parameters not inferred stable | What the callers pass |
|---|---|---|
| `pads.StepField`, `pads.GridHeaderRow`, `pads.PatternOverview` | `grid: StepGrid` | the state's grid. `StepGrid` is a `:shared:core` data class of two `Int`s, immutable, but that module has no Compose compiler, so it is inferred unstable. **Fixed:** `StepGrid.of` built a new grid on every call and every state built one, so `GridHeaderRow` (whose only other inputs are a width and a modifier) recomposed on each change of the Pads state, a toggled step among them, and the two others lost their skip whenever their other inputs were the same. It now returns one shared instance per signature (`StepGridTest.aSignatureAlwaysGivesTheSameGrid`), so an unchanged signature is the same instance |
| `pads.PadsScreenContent`, `PadsSequencer`, `FocusForm`, `GridForm`, `StepField`, `PatternOverview`, `SoundPadGrid`, `SoundPad`, `SoundRow`, `BarChips`, `BarChip`, `FollowBar` | `telemetry: TransportTelemetry` | the session's one telemetry reader, the same instance for the process; read in draw and layout lambdas only (and by `FollowBar`'s effect), never as state |
| `pads.BarChip` | `snapshot: TransportSnapshot` (unstable) | one scratch snapshot remembered by `BarChips` and shared by its chips, written by `telemetry.read` in the draw phase; the same instance for the chips' life |
| `pads.FocusForm`, `pads.GridForm` | `form: PadsForm.Focus` / `PadsForm.Grid` (stable classes, listed without a mark) | the target of the `AnimatedContent` that swaps the forms: a new but equal form from `PadsLayout.from` leaves the transition's stored target in place, so the form keeps its instance until the window changes it |
| `pads.FocusForm`, `pads.GridForm`, `pads.StepField`, `pads.FollowBar` | `presses: StepFieldPresses` (unstable), `keys: PadsShortcuts?` | one `StepFieldPresses` remembered by `PadsScreenContent` for the screen's life; the field's key target remembered once |
| `pads.LevelMenu` | `target: StepMenuTarget?` (a stable class, listed without a mark) | the field's `menuTarget` state: the same instance until a long press or a right-click sets another |
| `pads.PadsScreenContent` | `state: PadsUiState`, `transportCallbacks: TransportCallbacks` | the ViewModel's current state, which is a new instance exactly when what it shows changed; the screen's remembered transport callbacks |
| `pads.PadsScreen` | `viewModel: PadsViewModel?` (a default) | the wiring composable |
| `timeline.components.PatternClipHandle` | `viewport: TimelineViewport` (unstable) | the timeline's viewport, as `TrackLane` and `OverviewStrip` take it (feature 009): a new instance exactly when the zoom or the scroll changed, which is when the handle must move |

## Changed composables

`App`, `designsystem.Fader`, `TembraMenu`, `TembraMenuRow`, `mixer.MixerStrip`, `StripBody`, `navigation.TembraNavDisplay`,
`TrackSettingsEntry`, `timeline.TimelineScreen`, `TimelineScreenContent`, `components.AddTrackMenu`, `ClipMenu`,
`CompactTail`, `EmptyTimeline`, `MuteSoloButton`, `OverviewStrip`, `TimelineToolbar`, `TrackHeader`,
`TrackHeaderCompact`, `TrackLane`, `TrackList`, `TrackRow`, `tracksettings.TrackSettingsForm`,
`TrackSettingsInlineContent`, `TrackSettingsInlineRow`, `TrackSettingsScreen`: all restartable and skippable. Checked
against each declaring file on `main`, the feature added no parameter the compiler does not infer stable to any of
them; their parameters not inferred stable are the ones features 012 and 013 list (`TimelineCallbacks`, `MeterFeed`,
the telemetry readers, `TimelineViewport`, `AppGraph`, `TrackSettingsCallbacks`). `TembraMenu` gained
`rowTagPrefix: String?`, which is stable.

## Classes

| Class | Stability | Note |
|---|---|---|
| `PadsUiState` and its four cases, `PatternControlsUi`, `PatternGroupUi`, `PatternEntryUi`, `PlacementUi`, `SoundUi`, `KitUi`, `BeatUi`, `BarSteps`, `BarOnShow`, `PatternTiming`, `PadsForm.Focus`, `PadsForm.Grid`, `PadsLayout`, `PadsControlSlot`, `StepMenuTarget`, `StepColors`, `StepCursor`, `StepFieldGeometry`, `StepFieldKeys`, `StepHaptics`, `PadsPulse`, `PadsRootKeys`, `PadsMessage` and its cases | stable | immutable data; the cases of `PadsUiState` and `SoundUi` are `@Immutable` because they hold `:shared:core` types (the pattern, the grid, the sound) the compiler cannot see into |
| `PadsCallbacks` | stable | a data class of function types |
| `StepMetrics` | runtime | holds two `Stroke`s, from another module (as `PlotStyle` in feature 013) |
| `StepFieldState`, `StepFieldGestures`, `StepFieldPresses`, `StepStroke` | unstable | state holders with plain mutable fields used by the pointer input and the draw phase; each is one remembered instance, passed by identity |
| `PadsViewModel`, `PadsViewStore`, `DrumsEngineSync`, `DrumTableMapper`, `RepeatEngineSync`, `DrumsAckWatcher`, `PadsLoadProjectSeeder` | unstable | not parameters of any composable but the wiring ones |
| `KitLoad`, `ComposeDrumKitSource`, `PadsLoadProject`, `PadsLoadProjectRequest` | stable | |
