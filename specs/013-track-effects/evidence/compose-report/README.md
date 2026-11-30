# Compose compiler report (feature 013; T169)

- Command: `./gradlew :shared:ui:compileAndroidMain -PcomposeReports=true --rerun --warning-mode all`, through the
  `gradle-run` wrapper, on 2026-11-23 at commit `c7216962`. The `:shared:ui:assembleRelease` of the task list does not
  exist on the KMP library; the report is written by the compile, as feature 012 recorded (`--rerun` because the
  report's destination is not a compile input). The property is read in
  `app/build-logic/src/main/kotlin/tembra.kmp.compose.gradle.kts`. Result: `BUILD SUCCESSFUL`, no warning.
- Source: `app/shared/ui/build/compose_compiler/tembra_shared:ui-composables.txt` (316 entries) and `…-classes.txt`
  (360 classes). `composables.txt` and `classes.txt` beside this file hold the entries of every composable and class
  declared in a file of `:shared:ui` that the diff `9b5b3a1b..c7216962` added or changed: 81 composables and 113
  classes, copied whole. A changed file brings its untouched declarations with it (the `AppBindings` factories, every
  `TimelineMessage` case), so the two files are a superset of the feature.
- The two code fixes made by this review afterwards (`EqSettings.settingsOf`, a comment in `Destination.kt`) change no
  composable's signature; the report was not produced again.

## Result

Every composable the feature added is restartable and skippable, except four that return a value and are therefore
neither, by design. `RackUi`, `EffectUi`, `RackLayout` and `RackCallbacks` are stable. No composable of the feature
is unskippable, and none of the four named classes is unstable.

| Not restartable, not skippable | Why |
|---|---|
| `effects.rememberEffectLevelMirror`, `effects.rememberEffectMenuState`, `effects.rememberPlotStyle` | `remember*` helpers that return the remembered object |
| `shortcuts.nestedTimelineKeyHandling` | a `@Composable` function that returns a `Modifier` |

## The feature's new composables

All skippable. The second column lists the parameters the compiler did not infer stable; strong skipping compares
those by instance, so what matters is whether the caller hands in the same instance while nothing changed.

| Composable | Parameters not inferred stable | What the callers pass |
|---|---|---|
| `curve.CurveHandle`, `curve.HandleReadout`, `effects.PlotReadout` | `transform: PlotTransform`, `limit: HandleLimit?` | the plot's one remembered `PlotTransform` (mutable by design: the draw phase writes the plot's box into it); a `HandleLimit` from `:shared:core`, which the compose compiler does not see |
| `designsystem.Knob`, `effects.KnobField`, `effects.ToggleChip`, `effects.AddEffectButton`, `effects.EffectPicker`, `effects.PickerRow`, `effects.EffectCardHeader`, `effects.EffectCardMenu`, `effects.EffectMiniature`, `effects.RackHeader`, `effects.ScrollAtRestEffect`, `effects.WatchOpenCompressors`, `mixer.FxButton` | none | |
| `effects.EffectRackSection`, `effects.RackCards`, `effects.RackCard`, `effects.EffectCard`, `effects.EffectCardBody`, `effects.EffectControls`, `effects.EffectKnobs`, `effects.NoteKnob`, `effects.EffectPlot`, `effects.MasterEffectsScreenContent` | `callbacks: RackCallbacks`, `telemetry: EffectTelemetry` (and the transport's two on the master's screen) | `RackCallbacks` is a stable class, listed here only because its stability is decided at run time; the controller builds it once (`RackController.kt:91`). `EffectTelemetry` is a `fun interface`, one instance per session (`ProjectSession.kt:193`) |
| `effects.RackCards`, `effects.RackCard`, `effects.CardColumns` | `picked: BooleanArray`, `moved: BooleanArray`, `visible: MutableTransitionState<Boolean>` | remembered one-element arrays used as plain latches between composition and layout (`EffectRackSection.kt:88`, `:189`). The instance is stable, so skipping holds; that they are written in a composable body is finding 6-4 of the skill review |
| `effects.SettingKnobs` | `settings: List<EffectSetting>` | the cached list of the effect's settings; for the equaliser it was a new list on every call until this review's fix (finding 3-6 of the skill review) |
| `effects.EqBandRows`, `effects.BandRow` | `bands: ImmutableList<EqBand>`, `value: EqBand` | the settings' own persistent list and its elements: a band that did not change is the same instance |
| `effects.PlotHandleItem`, `effects.PlotHoverReadout`, `effects.PlotLevelMarker` | `state: PlotState`, `handle: PlotHandle`, `settings: EffectSettings`, `style: PlotStyle` | the plot's remembered state holder and style; the handles are cached instances of the plot builders |
| `effects.ReductionMeter` | `telemetry: EffectTelemetry` | as above |
| `effects.MasterEffectsScreen` | `viewModel: MasterEffectsViewModel?` (a default) | the wiring composable |
| `devtools.CurveGallery`, `GalleryPanel`, `GallerySlider`, `GlidePanel`, `EffectShapesPanel`, `EffectShape`, the five `*Shape`, `FreeCurvePanel`, `FreeCurveHandle`, `NearestReadout`, `PiecesReadout` | `state: FreeCurveState`, `setting: EffectSetting`, `gridLabels: List<String>?` | the debug gallery; one remembered `FreeCurveState` |

## Changed composables

`App`, `designsystem.PanKnob`, `devtools.DeveloperViewScreen`, `mixer.MasterStrip`, `MixerStrip`, `StripBody`,
`StripLabel`, `MixerWindow`, `MixerWindowScreen`, `navigation.DestinationContent`, `EndRailFrame`, `NavigationShell`,
`NavigationShellContent`, `TembraNavDisplay`, `perf.AudioHealthTicker`, `AudioHealthWriteButton`,
`timeline.TimelineScreen`, `components.TrackHeader`, `TrackHeaderCompact`, `TrackList`, `TrackMenu`, `TrackRow`,
`tracksettings.TrackSettingsForm`, `TrackSettingsInlineContent`, `TrackSettingsInlineRow`, `TrackSettingsScreen`,
`TrackSettingsScreenContent`: all restartable and skippable, as before the feature. Their parameters not inferred
stable are the ones feature 012's report lists (`TimelineCallbacks`, `MeterFeed`, the telemetry readers, `AppGraph`)
plus `effectTelemetry: EffectTelemetry` and `callbacks: TrackSettingsCallbacks`, which now holds a `RackCallbacks`
and is therefore stable only at run time.

## Classes

| Class | Stability | Note |
|---|---|---|
| `RackUi`, `EffectUi`, `RackLayout` | stable | `@Immutable` data classes; `EffectUi.settings` and `RackUi.target` are `:shared:core` types the compiler cannot see into, which is what the annotation is for |
| `RackCallbacks` | stable | a data class of function types |
| `RackViewState`, `MasterEffectsUiState`, `TrackSettingsUiState`, `MasterUi`, `StripUi`, `TrackUi`, `TimelineUiState`, `EffectMenuState` | stable | |
| `TrackSettingsCallbacks`, `PlotStyle`, `PlotCanvas`, `ShellUiState`, `RackMessage.Undone`, `RackMessage.Redone`, `TimelineMessage.Rack` | runtime | each holds a type from another module (`RackCallbacks`, `Stroke`, `Path`, `NavKey`, `ProjectChange`) whose stability is settled when it is loaded |
| `PlotState`, `PlotTransform`, `CurveGlide`, `PlotDigits`, `EffectLevelMirror`, `FreeCurveState` | unstable | state holders with plain mutable fields read in the draw phase; each is one remembered instance, passed by identity |
| `RackController`, `RackViewStore`, `NestedTransport`, the ViewModels, `ProjectSession`, `EffectsEngineSync`, `EffectWatchSlots` | unstable | not parameters of any composable but the wiring ones |
