# Contract: Tuner screen (`:shared:ui`)

> Extended by feature 006 ([contract](../../006-tuner-noise-gate/contracts/tuner-screen.md)): the noise gate control, its place in each layout, its state and intents, and two more debug launch arguments.

**Package**: `audio.tembra.ui.tuner` | **Entry**: `DestinationContent(Destination.Tuner)` → `TunerScreen()` | **Depends on**: contracts/tuner-audio-kotlin.md, tuner-domain.md, tuner-preferences.md, microphone-permission.md, reference-sounds.md, design-system-additions.md, data-model.md §3–§8

```kotlin
// TunerViewModel.kt — @Inject @ContributesIntoMap(AppScope::class) @ViewModelKey; entry-scoped (rememberViewModelStoreNavEntryDecorator)
class TunerViewModel(
    private val audio: TunerAudio, private val permission: MicrophonePermission,
    private val preferences: TunerPreferences, private val sounds: ReferenceSoundRepository,
) : ViewModel() {
    val uiState: StateFlow<TunerUiState>
    val telemetry: PitchTelemetry                       // stable handle for draw-phase reads: fun read(into: PitchSnapshot) = audio.readPitch(into)
    fun selectInstrument(instrument: Instrument); fun selectGuitarStrings(count: GuitarStringCount); fun selectPreset(id: String)
    fun selectMode(mode: TunerMode); fun setLoopTone(on: Boolean)
    fun audition(stringIndex: Int); fun stopAudition()
    fun requestMicrophone()                              // NotDetermined / DeniedCanAsk → request(); DeniedOpenSettings → openSystemSettings()
    fun screenVisible(visible: Boolean); fun foreground(started: Boolean)   // ON_START / ON_STOP (research R7)
    fun onResumed()                                      // permission.refresh() only
    fun useTestSignal(signal: TestSignal?)               // debug builds only (research R16): listen through the synthetic device, no permission needed
    override fun onCleared()                             // stopListening(), stopTone(), unload samples
}
// ListeningPolicy.kt — pure (data-model.md §3)
object ListeningPolicy { fun desired(inputs: PolicyInputs): DesiredAudio }

// TunerScreen.kt — stateful
@Composable fun TunerScreen(viewModel: TunerViewModel = metroViewModel(), modifier: Modifier = Modifier)
//   DisposableEffect(Unit) { viewModel.screenVisible(true); onDispose { viewModel.screenVisible(false) } }
//   LifecycleStartEffect(Unit) { viewModel.foreground(true); onStopOrDispose { viewModel.foreground(false) } }   // start/stop, not resume/pause (analysis M1)
//   LifecycleResumeEffect(Unit) { viewModel.onResumed(); onPauseOrDispose { } }
//   val testSignal = LocalTunerTestSignal.current; LaunchedEffect(testSignal) { viewModel.useTestSignal(testSignal) }
//   layout = TunerLayout.from(currentWindowAdaptiveInfo().windowSizeClass)   // Phone / Stacked / Wide / Landscape (data-model.md §8; Phone since 2026-12-05)

// TunerScreenContent.kt — stateless; what UI tests drive
@Composable fun TunerScreenContent(state: TunerUiState, callbacks: TunerCallbacks, telemetry: PitchTelemetry, layout: TunerLayout, modifier: Modifier = Modifier)
data class TunerCallbacks(onInstrument, onGuitarStrings, onPreset, onMode, onLoopTone, onAudition, onStopAudition, onRequestMicrophone)
```

## Composition

```
Column(testTag "screen.tuner" (the shell's `screen.<id>` convention; feature 002's tests keep working), padding pageMargin, gap md)
├── TunerSelectors(layout)                                       one row in Stacked and Wide (2026-12-05; Stacked had two rows: instrument + pill; mode); Phone and Landscape: see below
│   ├── TembraSegmentedControl(items Guitar|Cello, text only, style Large) "tuner.instrument", items "tuner.instrument.<id>"
│   └── TembraSegmentedControl(Auto Listen|By Ear, icons, style Small)  "tuner.mode"   Wide: at the row's end; Stacked: FlowRow(SpaceBetween), wrapping only at large fonts
└── AnimatedContent(state.mode)   (2026-12-05) the incoming card fades in, linearly over the motion token, above the outgoing one; the outgoing card keeps the last state applied while its mode was current and stays opaque until it is covered; each switch draws the new card above; at once under reduce motion
    AutoListen → TembraGradientCard(gradient meterCompact, testTag "tuner.autoListen")
        ├── PillStrip: AudioStatePill(state.pill) at the top right   "tuner.pill" (2026-12-05: was in the selector bar; the strip keeps its height while the pill is null, so the meter does not move when it appears; no strip with a microphone notice; contentDescription = pill.label in sentence case, drawn in capitals; MicActive primary + Mic, ToneOut secondary + VolumeUp, TestSignal tertiary + GraphicEq)
        ├── if state.showDeniedState: MicrophoneDeniedState(onRequestMicrophone)           "tuner.denied", button "tuner.denied.action"
        └── else: TunerMeter(telemetry, reading = state.reading, width capped by the caller)  "tuner.meter" (one Canvas, research R8)
    ByEar → TembraGradientCard(gradient byEarCompact / byEarWide, testTag "tuner.byEar")   no pill (2026-12-05); the sounding card says "Playing"
        ├── Row: TembraSegmentedControl(6-String|7-String, style Small)    "tuner.strings", only when instrument.hasStringCount (clarified 2026-09-28: By Ear only)
        │        TuningPresetPicker(state.preset, state.presets, onPreset)  "tuner.preset.picker", menu items "tuner.preset.item.<id>"
        │        LoopToneToggle(state.loopTone, onLoopTone)                 "tuner.loop"
        └── StringCardGrid(columns = Stacked 2, Wide 3, Landscape ⌈n / 2⌉)
            └── StringCard(string, playing = audition?.stringIndex == index, onAudition, onStop)   "tuner.card.<numeral>", button "tuner.card.<numeral>.audition"

A wide window split at a book hinge (feature 005, design iteration D3) is unchanged: its controls card keeps the pill
and its Auto Listen card has no pill strip (`pillStrip = false`).

Phone (2026-12-05, the owner's experiment; `TunerLayout.Phone`, every compact-width window; spec Clarifications,
Session 2026-12-05):
Column(testTag "screen.tuner", padding pageMargin, gap md)
├── FlowRow(SpaceBetween, wrapping only at large fonts)
│   ├── InstrumentControl(Guitar|Cello)                           "tuner.instrument", segments "tuner.instrument.<id>": the icon control of every other form, announced by name, the name as a tooltip on hover and focus (2027-01-01; text tabs before)
│   └── ModeSwitchButton(to = the other mode)                     "tuner.mode.<id of that mode>": a rounded button with that mode's glyph and name, at least 44 dp tall; its label and glyph crossfade while its width glides, its right edge and the instrument icons staying put
└── the same AnimatedContent(state.mode) as above
    AutoListen → as above: the pill strip, the meter, the noise gate at the foot (feature 006)
    ByEar → TembraGradientCard "tuner.byEar", one scrolling column, no pill
        ├── FlowRow: StringCountControl(numbersOnly) "tuner.strings" (guitar only: "6" | "7", announced "6-String" | "7-String")
        │            TuningPresetPicker(weight 1, never under presetPickerMinWidthCompact 120 dp, so the three share one row on a 360 dp phone)   "tuner.preset.picker"
        │            LoopToneButton   "tuner.loop": the repeat glyph in a 44 dp square, `primaryContainer` while on, `surfaceContainerHigh` when off; Role.Switch named "Loop Tone", its name as a tooltip on hover and focus
        │   (guitar and cello: the count fades in where it stands or out where it stood, taking no room on its way out, and the picker is drawn gliding to its new place and width while the row's layout stays put: StringCountMotion)
        └── StringCardGrid(2 columns)
Under `TunerLayout.PocketBelow` of content height Phone gives way to Pocket, as Stacked does.

Pocket (2026-10-16, owner's request after the tablet window-size survey; not yet in spec.md): TunerScreen measures its
own content height (BoxWithConstraints, after the shell's bar or rail, the status bar and a desktop caption) and takes
Pocket in place of Stacked under `TunerLayout.PocketBelow` (506 dp: 450 dp until the shell's 56 dp top bar was removed
on 2026-10-16, moved with it so the same windows take Pocket). It is Stacked with one change: instrument and mode share one
FlowRow (wrapping only at large fonts) and the AudioStatePill, which only reports, is left out, which gives the card
the ~60 dp of the second row; from about 407 dp of content (a 772 × 511 dp desktop window under the former top bar; 463 dp
now) the compact meter (243 dp at
`meterMinWidth`) is whole with the noise gate under it. Shorter screens still scroll the meter: a smaller meter form
would be needed. Tests: TunerLayoutTest (the rule), TunerScreenLayoutTest `pocket…`.

Landscape (600 dp or wider, shorter than 480 dp; spec FR-023, research R9 landscape table):
Row(testTag "screen.tuner", padding pageMargin × sm, gap md)
├── TunerSettingsColumn                                          TembraGradientCard "tuner.settings", 36 % of the width within 224–280 dp, scrolls vertically
│   ├── header: "TUNER CONTROLS" (labelSmall) + AudioStatePill   "tuner.pill", then a 1 dp seam
│   ├── TembraSegmentedControl(equal widths)                     "tuner.instrument"
│   ├── TembraSegmentedControl(equal widths)                     "tuner.mode"
│   └── when ByEar: TembraSegmentedControl "tuner.strings" (guitar only), TuningPresetPicker "tuner.preset.picker", LoopToneToggle "tuner.loop" (no overlines: research R9)
└── the content card (weight 1)
    AutoListen → "tuner.autoListen": TunerMeter(size = Compact) sized from the card height ((height − rows) × 1.8, 200–480 dp), centred; scrolls only under 200 dp
    ByEar → "tuner.byEar": StringCardGrid in two rows that fill the card (rows at least 128 dp), no picker or toggle here
```

**TunerMeter** draws everything from the snapshot each frame while listening (`PitchFrameLoop`),
and from `state.reading` (or the resting state) when not: status pill ("In tune" lit or unlit; as wide as
its padding, dot, gap and measured text since 2026-12-05, before a fixed 108 dp),
note + octave (or "Listening"), the gauge (data-model.md §8), needle with smoothed angle, "82.4 Hz"
readout and reference chip (hidden when resting), Flat/Sharp row with the highlighted side.
Semantics on the meter node: `contentDescription = "Tuner meter"`, `stateDescription` from
`state.reading` ("E2, 4 cents sharp" / "F#3, in tune" / "Listening"), `liveRegion = Polite`.

**Selectors and buttons**: hover state, focus ring (`focusRingWidth`), keyboard activation,
44 dp targets via `minimumInteractiveComponentSize()`; segmented items `role = Tab, selected`;
toggle `role = Switch, toggleable`; cards' buttons `role = Button` with `contentDescription`
"Audition E2" / "Stop E2"; card `stateDescription` "Playing" when sounding. Since 2026-12-05 a tap
anywhere on a card does what its button does (the button stays the accessible control), and the preset
picker's name crossfades on a change of preset, in every form. Reduce motion: the
pill dot does not pulse and the Playing level animation is static (spec FR-027); the needle still moves;
the transitions of 2026-12-05 happen at once.

**Copy** (`TunerCopy.kt`, created with the state types in Phase 3 and asserted by tests): "Mic active", "Tone out", "Test signal", "In tune", "Listening", "Reference" (the chip: "REFERENCE 82.4 HZ"), "Flat", "Sharp", "Tuning Preset", "Loop Tone", "Active", "Off", "Audition", "Playing", "Tuner meter", denied title
"Microphone needed", denied text "Tembra Audio listens to your instrument to show its tuning.
Allow the microphone to use Auto Listen.", denied button "Allow microphone".

## Tests

- `commonTest`: `ListeningPolicyTest` (every row of data-model.md §3), `TunerViewModelTest`
  (`FakeAudioEngine`, `FakeMicrophonePermission`, `FakeTunerPreferences`, fake `ResourceReader`,
  `runTest` with a test dispatcher): first load applies preferences; entering Auto Listen with
  `NotDetermined` requests once; `Granted` + visible + foreground → `startListening` exactly once;
  leaving the screen, backgrounding or switching to By Ear → `stopListening` and pill null;
  denied states never start listening and By Ear still auditions; `audition` → `startTone(hz, 0)`
  with loop on, `startTone(hz, 2000)` with loop off; second `audition` stops then starts; instrument
  change stops the tone and selects the default preset; preferences updated on every selector;
  `Interrupted` stops, `InterruptionEnded` resumes; watchdog `Idle` while wanted → restarted on the
  next poll; one-shot end clears `audition`; `readPitch` sampled into `reading` at 10 Hz and `null`
  when `hasPitch == false`; `onCleared` stops everything. `MeterGeometryTest`, `TunerUiStateTest`, `TunerTestSignalRequestTest` (catalogue id, `E2:-20`, `F#3:+5`, invalid → null); `TunerViewModelTest` also covers `useTestSignal` (records `startTestSignal`, never `request()`, pill `TestSignal`).
- Existing feature-002 tests: `NavigationShellTest` (the five cases that render `ShellUiState(Destination.Tuner)` and assert `screen.tuner`) and `AndroidBackTest` (clicks `nav.item.tuner`) switch to `Destination.Metronome` / `nav.item.metronome` / `screen.metronome`, because `TunerScreen` now obtains a ViewModel through `metroViewModel()` and those tests provide no `LocalMetroViewModelFactory` (analysis H1).
- `uiTest`: `TunerScreenTest` (compact and expanded: selector rows, string-count selector hidden for
  Cello, denied state and its button invoking the callback, cards for every preset with the right
  numerals, notes and Hz, Playing card state, preset dropdown selects, toggle toggles, hover, focus
  order, 44 dp on every control, large-font render with `assertDisplayedWithin` on every label);
  `TunerMeterTest` (scripted `PitchTelemetry`: in-tune pill lit at 2 cents, Flat highlighted at −20,
  Sharp at +20, needle clamped at +80, resting state, semantics text).
- `uiTest` (2026-12-05): `TunerPhoneLayoutTest` (the instrument icons and their names, the mode button and its glide, the pill's
  corner and the meter staying put when it appears, one controls row at 360 and 390 dp, the string
  count's fade and the picker's glide both ways, the loop button, no pill in By Ear, the mode cards'
  overlap, frozen outgoing card, linear fade and reduce motion), `TunerLargeScreenLayoutTest` (the
  same pill, By Ear and mode-card checks in the stacked and wide forms, the wide bar, the stacked
  one row at 600 dp and its wrap at the largest font), `ModeSwitchButtonTest`, `LoopToneButtonTest`
  (the tooltip) and `designsystem/TembraTabsTest` (role, selection, 44 dp, hover, focus ring, keys).
