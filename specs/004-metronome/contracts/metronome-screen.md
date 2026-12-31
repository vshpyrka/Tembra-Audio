# Contract: Metronome screen (`:shared:ui`)

**Package**: `audio.tembra.ui.metronome` (+ `.components`) | **Entry**: `DestinationContent(Destination.Metronome)` → `MetronomeScreen()` | **Depends on**: contracts/metronome-audio-kotlin.md, metronome-domain.md, metronome-preferences.md, click-sounds.md, background-playback.md, design-system-additions.md, data-model.md §7–§10 | **Skills**: `compose-state-and-effects` (seams, effects), `compose-performance` (draw-phase reads), `kotlin-concurrency-and-flow` (owners, primitives), `compose-component-design` (components), `compose-ui-testing-patterns` (tests)

```kotlin
// MetronomeViewModel.kt — @Inject @ContributesIntoMap(AppScope::class) @ViewModelKey; entry-scoped (rememberViewModelStoreNavEntryDecorator)
class MetronomeViewModel(
    private val audio: MetronomeAudio, private val host: BackgroundPlaybackHost, private val preferences: MetronomePreferences,
    private val store: CustomClickSoundStore, private val picker: SoundFilePicker,
    private val prepareDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    val uiState: StateFlow<MetronomeUiState>                      // MutableStateFlow; synchronous .value; initial = defaults with loaded = false
    val messages: Flow<MetronomeMessage>                          // Channel(BUFFERED).receiveAsFlow(): exactly-once, one consumer (the snackbar effect)
    val telemetry: BeatTelemetry                                  // draw-phase handle: litBeat(frameNanos) reads audio.readTick at most once per frame
    fun setTempo(tempo: Tempo); fun stepTempo(delta: Int); fun selectSignature(s: TimeSignature); fun selectSubdivision(s: Subdivision)
    fun cycleBeat(index: Int); fun selectStyle(style: MetronomeStyle); fun selectSound(sound: ClickSound)
    fun importCustomSound(); fun replaceCustomSound(); fun tap(atNanos: Long); fun togglePlayback()
    fun screenVisible(visible: Boolean)                           // true: start the named jobs (below); false: stop the click, cancel the jobs
    fun useDebugSettings(request: MetronomeDebugRequest?)         // debug builds only (research R14)
    override fun onCleared()                                      // stopMetronome(), host.release()
}
```

**Owners and launch sites** (`structured-concurrency`, `flow-state-events`): `init` launches
nothing. `screenVisible(true)` launches, on `viewModelScope`, `observePreferences()` (first
emission sets `loaded = true`, applies the settings, sends the grid and the sound, and loads the
custom sound from its path if one is named, reporting `CustomSoundMissing` once on failure),
`observeAudioEvents()` (`audio.events` → `PlaybackPolicy`), `observeStopRequests()`
(`host.stopRequests`), and `pollAudioState()` (10 Hz: `currentBeat` from `readTick` for
semantics; `DeviceLost` when `audioState` drops to `Idle` while `Running`). Each intent that
touches the engine or preferences is one `viewModelScope.launch` with a named function; the lower
layers (`preferences.update`, `store.commit`, `picker.pickWav`) are `suspend`. Broad catches
re-throw `CancellationException`.

`togglePlayback()`: `Stopped` → `Starting` → `host.keepAlive()` → `audio.startMetronome()` →
`Running` (or `Stopped` + `FocusDenied` / `DeviceUnavailable`); `Running` → `audio.stopMetronome()` →
`host.release()` → `Stopped`. Settings intents while `Running` send `audio.setGrid` /
`audio.selectSound` after updating the state; while `Stopped`, `selectSound` also calls
`audio.previewClick()` (not for the already selected sound). `tap(atNanos)` folds into
`TapTempoSequence`, applies `tempo` when present, sets the caption and restarts the two-second
caption timer (a `viewModelScope` job replaced per tap). `selectSignature` resizes the pattern
(re-applies the selected style, else `resizedTo`), `cycleBeat` clears the style when the pattern
matches none, `selectStyle` rewrites the pattern.

```kotlin
// MetronomeScreen.kt — wiring seam
@Composable fun MetronomeScreen(modifier: Modifier = Modifier, viewModel: MetronomeViewModel = metroViewModel())
//   val debug = LocalMetronomeDebug.current
//   DisposableEffect(viewModel) { viewModel.useDebugSettings(debug); viewModel.screenVisible(true); onDispose { viewModel.screenVisible(false) } }
//   val state by viewModel.uiState.collectAsStateWithLifecycle()
//   val snackbar = remember { SnackbarHostState() }; LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(MetronomeCopy.of(it)) } }
//   layout = MetronomeLayout.from(currentWindowAdaptiveInfo().windowSizeClass)
//   MetronomeScreenContent(state, remember(viewModel) { MetronomeCallbacks(...) }, viewModel.telemetry, layout, snackbar, modifier)
//   No LifecycleStartEffect stops the click: it survives ON_STOP by design (spec FR-027).

// MetronomeScreenContent.kt — stateless; what UI tests drive
@Composable fun MetronomeScreenContent(state: MetronomeUiState, callbacks: MetronomeCallbacks, telemetry: BeatTelemetry, layout: MetronomeLayout, snackbarHostState: SnackbarHostState, modifier: Modifier = Modifier)
data class MetronomeCallbacks(onTempo, onStep, onSignature, onSubdivision, onCycleBeat, onStyle, onSound, onImportCustom, onReplaceCustom, onTap: (Long) -> Unit, onTogglePlayback) { companion object { val None } }
fun interface BeatTelemetry { fun litBeat(frameNanos: Long): Int }   // -1 = none; ViewModel implementation memoises per frameNanos
```

## Composition

```
Stacked (width under 600 dp, or under 840 dp at 480 dp or taller) — revised 2026-10-01 (design iteration D1: the three separate cards pushed the dial off a phone screen):
Column(testTag "screen.metronome", padding pageMargin)
├── Column(weight 1, gap md; verticalScroll only when the dial ring would drop under 160 dp)
│   ├── SectionCard (the bar-shape card: no drawn heading, as in the Stitch v2 screen; the card's semantics carry the name "Bar shape") (gap sm)                                                                 "metronome.bar"
│   │   ├── Row(gap sm): TimeSignatureMenu — a pill in the TembraPill style showing the current signature ("4/4") with an expand_more glyph; DropdownMenu (surfaceContainerHighest) listing the six signatures with a trailing Check on the selected one   "metronome.signature", items "metronome.signature.<id>"
│   │   │              + SubdivisionTiles — four 44 dp square tiles, icon only (the note glyph per subdivision and beat unit: TembraIcon.NoteQuarter/NoteEighthPair/NoteSixteenthQuad/NoteEighthTriplet on a quarter beat, NoteEighth/NoteSixteenthPair/NoteThirtySecondQuad/NoteSixteenthTriplet on an eighth beat), selected = primary container like a selected chip; tooltip and contentDescription = the value label ("1/4" …); role = Tab + selected   "metronome.subdivision", items "metronome.subdivision.<id>"
│   │   ├── AccentCells(oneRow) — every beat in one row whenever each cell keeps 44 dp: the row spans the card's inner width with a 2–4 dp gap and the cell width is the share of that width; the level label is hidden when a cell is narrower than its widest label (6/8 and 7/8 on a phone) and the bar alone shows the level; only when 44 dp cannot be kept the cells wrap as before   "metronome.cells", cells "metronome.cell.<n>"
│   │   └── StyleRow(state.settings.style, onStyle)                                                      "metronome.style", pills "metronome.style.<id>"
│   ├── ClickSoundPicker(layout = Dropdown, sound, customSound, onSound, onImport, onReplace)             "metronome.sound", menu items "metronome.sound.<id>", "metronome.sound.replace"
│   └── TembraGradientCard(glow = meterCompact, discs = TopStartBottomEnd, weight 1, testTag "metronome.dialCard"): TempoDial sized from the remaining height (ring 160–300 dp)   "metronome.dial", steppers "metronome.dial.down" / "metronome.dial.up"
│       └── TempoSlider(tempo, onTempo)                                                                   "metronome.slider"
└── Row(pinned, gap md): TapTempoButton(caption, onTap) "metronome.tap"; PlayPauseButton(running, onTogglePlayback) "metronome.play"

Phone (2026-12-05, the owner's request; `MetronomeLayout.Phone`, every compact-width window; spec Session 2026-12-05):
the Stacked composition with the root padded only vertically (sm): the dial card spans the window's width with
`RectangleShape` (no corners, `TembraGradientCard(shape = …)`), while the bar-shape card, the sound pill and the
pinned row are padded by `pageMargin` themselves; `screen.metronome` therefore spans the width. Stacked itself is the
medium band of a tall window and keeps the margin and the 16 dp corners. Phone gives way to Pocket under
`PocketBelow`, as Stacked does, and to the Duo's Pocket (`from(…, iphoneDuo)`). Tests: `MetronomePhoneLayoutTest`,
`MetronomeLayoutTest`.

On a 411 × 891 dp phone (Pixel 6 Pro) and a 402 × 874 dp phone (iPhone 17) at the default font scale the dial card, its slider and the pinned row are all inside the viewport without scrolling; TimeSignatureChips and SubdivisionChips (with labels and the same note glyphs as icons) remain the Wide controls; Landscape uses the compact card too (revised 2026-10-01).

Pocket (experiment, 2026-10-03, iPhone Duo closed outer display only; not yet a requirement of spec.md): the
Stacked form does not fit the Duo's 466 × 678 pt outer display (the column scrolls and cuts the dial card at the
viewport), so on that device (`isIphoneDuo`, model iPhone19,4) at compact width MetronomeScreen picks Pocket instead
of Stacked; every other device and every test keep the bands above. Research and next steps: docs/research/iphone-duo.md.
Column(testTag "screen.metronome", padding pageMargin × sm, gap sm)
├── Card (surfaceContainerLow, medium corners, padding sm): AccentCells(form = BarOnly, gap 4 dp)      "metronome.cells"
├── Box(weight 1)
│   ├── TembraGradientCard(meterCompact, discs = None, fills the box): TempoDial (ring up to 300 dp) + TempoSlider; the tiers without the ring use the same glow with discs = TopStartBottomEnd      "metronome.dialCard"
│   └── settings button (TopEnd, inset xs): 44 dp round surfaceContainerHigh, TembraIcon.Settings, "Metronome settings"   "metronome.pocket.settings"
└── Row(pinned, gap md): TapTempoButton + PlayPauseButton (above the bottom edge; since 2026-10-04 the shell's
    LayoutMode.EndRail puts the navigation in the end-edge column on the Duo, so no bottom bar sits under the row)
Rotated to landscape the closed Duo is 678 dp wide, so it takes the Landscape form below, beside the start rail.
ModalBottomSheet (surfaceContainerLowest) while open, closed by the scrim or a drag: MetronomeSettingsPanel(layout = Pocket),
scrolling: the bar-shape card without the cells (TimeSignatureMenu + SubdivisionTiles, StyleRow), then ClickSoundPicker(Dropdown)   "metronome.settings"

Pocket for short screens (2026-10-16, owner's request after the tablet window-size survey; not yet in spec.md): on any
device, MetronomeScreen measures its own content height (BoxWithConstraints, after the shell's bar or rail, the status
bar and a desktop caption) and takes Pocket in place of Stacked under `MetronomeLayout.PocketBelow` (621 dp): a
772 × 511 dp desktop window had 407 dp under the shell's former top bar and showed 14 dp of the Stacked dial; it has
463 dp without the bar. The line was 450 dp until the bar was removed (2026-10-16) and moved by the bar's 56 dp to
506 dp. Since 2026-12-05 (the owner's request: a 795 × 568 dp desktop window, 520 dp under its 48 dp caption, showed
Stacked scrolling with half the dial under the fold) it is where Stacked fits whole: 617.3 dp at the default font
(up to 620.3 dp, at 260 dpi, where its parts round up to whole pixels: the line went from 618 to 621 dp on 2026-12-31)
while the accent cells keep one row, which they do in every time signature for Stacked (504–743 dp wide) and for Phone
from about 380 dp, so no screen under it scrolls the Stacked column; a 360 × 720 dp phone with three-button navigation
(584 dp) takes Pocket too, the survey's 700 × 708 dp window (660 dp) keeps Stacked. Known gap: 7/8 on a 360 dp phone
wraps its cells into two rows and needs 717 dp, so such a phone between 621 and 717 dp still scrolls in 7/8 (a line
that followed the signature would switch the form when 7/8 is chosen). Pocket then steps down with its height (`pocketTier`,
weighed from the parts' tokens): cells + ring (ring ≥ 160 dp) → cells + TempoRow ("−", the readout with the marking
beside it, "+", the settings button; the dial's slider node, tagged "metronome.tempoRow", steppers ".down"/".up") +
slider → TempoRow + slider → TempoRow alone; when the cells leave the screen the sheet's card holds them. Tap and play
keep their pinned row in every tier. Tests: MetronomeLayoutTest (the rule), MetronomeScreenTest `pocketIn…` (708 × 407,
560 × 312, 420 × 212 dp hosts, the content areas of 772 × 511, 560 × 480 and 420 × 380 dp windows under the former
top bar, kept as the tiers' short cases) and `the{Stacked,Phone}FormFitsWithoutScrollingFromThePocketLine` (each
form at `PocketBelow` tall, every signature, no scroll, the dial at 160 dp or more).

Wide (840 dp or wider and 480 dp or taller):
Row(testTag "screen.metronome", padding pageMargin, gap md)
├── Column(width max(1/3, wideSettingsMinWidth), verticalScroll): MetronomeSettingsPanel with ClickSoundPicker(layout = Tiles) in a "CLICK TIMBRE" card
│   (2026-12-05: choosing a tile moves one selection plate from the old tile to the new one over the motion token while both tiles' colours fade in step; see design-system-additions.md)
└── Column(weight 1, gap md)
    ├── TembraGradientCard(meterCompact, discs = TopEndBottomStart, weight 1): TempoDial (max 420 dp, centred) + TempoSlider
    └── Card: Row(max 448 dp, centred): TapTempoButton (weight 1) + PlayPauseButton

Landscape (600 dp or wider, shorter than 480 dp):
Row(testTag "screen.metronome", padding pageMargin × sm, gap md)
├── settings column (2⁄5 of the content width — a 2:3 split against the dial pane, the user's choice on 2026-10-01 — never under 240 dp × font scale; verticalScroll only when the card does not fit): the LANDSCAPE bar-shape card, which differs from the Stacked card because the real column is only about 300 dp on the Pixel 6 Pro and 260 dp on the iPhone 17 once the rail and the safe areas are taken (sixth check, 2026-10-01): Row(gap sm): TimeSignatureMenu + StyleMenu ("Standard ▾", see design-system-additions); Row: SubdivisionTiles filling the width; AccentCells(labels hidden — the bar's height and colour carry the level, the stateDescription announces it — gap 4 dp, one row when every cell keeps 44 dp, otherwise two rows of 44 dp cells); then ClickSoundPicker(Dropdown). Heights at the default font: about 180 dp at 4/4 and 232 dp at 7/8, inside the 287 dp (Pixel) / 292 dp (iPhone 17) content height, so nothing scrolls. TimeSignatureChips and SubdivisionChips remain the Wide controls only
└── dial pane (the remaining 3⁄5): Column(gap sm) filling the pane's width — the dial card spans the whole pane (the ring centred, sized from the height) and the transport row under it spans the pane too (revised 2026-10-01, the user's second to fourth landscape checks)
    ├── TembraGradientCard(meterCompact, discs = None, testTag "metronome.dialCard"): TempoDial with the ring sized from the pane height (height − transport row − slider − gaps − paddings, clamped 160–300 dp), TempoSlider
    └── Row(gap sm): TapTempoButton (weight 1) + PlayPauseButton — the row's height scales between 48 and 64 dp with the pane height (targets never under 44 dp); the pane scrolls only when even a 48 dp row leaves the ring under 160 dp
    (the former "larger dial" rule that put tap and play beside the dial card is withdrawn)
```

**Semantics** (spec FR-030): chips and pills `role = Tab` + `selected`; cells `role = Button`,
`contentDescription = "Beat 3"`, `stateDescription = level.label` (+ ", playing" when lit at the
10 Hz sample); the dial is one node with Material's slider semantics (Compose has no `Role.Slider`; B13 ruling): `progressBarRangeInfo(40..240)`,
`stateDescription = "120 beats per minute, Moderato"`, `setProgress` action; steppers `role =
Button` with `contentDescription` "Decrease tempo" / "Increase tempo" (also their tooltips),
`disabled` at the ends; slider Material semantics; tap button `contentDescription = "Tap tempo"`,
`stateDescription = caption`, announces the new tempo through `liveRegion = Polite`; play button
`contentDescription` "Start metronome" / "Stop metronome"; picker pill `contentDescription =
"Click sound, Classic Wood"`, entries with `selected`; the Custom entry "Custom, empty" /
"Custom, <name>", the Replace action a button. Every control `testTag` as above.

**Input** (spec FR-029): hover through `hoverable` + `indication`, focus ring `focusRingWidth`,
`Modifier.minimumInteractiveComponentSize()` on chips, pills, cells and picker entries; the
dial handles `onKeyEvent` (`DirectionUp/Right` +1, `DirectionDown/Left` −1, `PageUp` +10,
`PageDown` −10) and `Modifier.scrollable(Orientation.Vertical)` for the wheel; the slider gets the
same keys through Material's defaults plus a `PageUp/Down` handler; the tap button is a
`Button` with `onClick` (space/enter tap).

**Reduce motion** (spec FR-032): the tap flash, the accent glow pulse and the play glow are static
when `TembraTheme.motion.reduceMotion`; the lit cell still lights.

**Copy** (`MetronomeCopy.kt`): section labels "Time signature", "Common & Complex", "Rhythm
subdivision", "Style", "Click timbre" (drawn uppercase, sentence case to accessibility as feature
003's pill), "BPM", tap title "Tap tempo", captions "Sync finger rhythm" / "Tap again" / "%d
taps", play "Start metronome" / "Stop metronome", picker "Custom", "Replace", and the messages of
contracts/click-sounds.md.

## Tests

- `commonTest`: `MetronomeViewModelTest` (research R15's list; `StandardTestDispatcher`,
  `Dispatchers.setMain`, `FakeAudioEngine`, `FakeBackgroundPlaybackHost`,
  `FakeMetronomePreferences`, `FakeCustomClickSoundStore`, `FakeSoundFilePicker`),
  `PlaybackPolicyTest`, `MetronomeUiStateTest` (derived labels, marking, grid, step limits),
  `MetronomeLayoutTest`, `TempoDialGeometryTest`, `MetronomeDebugRequestTest`.
- Existing feature 002/003 tests that render `Destination.Metronome` as a placeholder
  (`NavigationShellTest`, `AndroidBackTest` after feature 003 switched them to Metronome) move to
  `Destination.Projects` / `nav.item.projects` / `screen.projects`, the remaining placeholder
  destination, because `MetronomeScreen` now needs a `LocalMetroViewModelFactory`.
- `uiTest` (`compose-ui-testing-patterns`: plain content composable with controlled state; hover,
  press and focus through injected `MutableInteractionSource`s; `mainClock.autoAdvance = false`
  before pixel assertions; semantics before pixels; keyboard tests declared per lane with
  `supportsKeyboardInputMode`): `MetronomeScreenTest` (three layouts; every callback fires;
  7/8 cells wrap; x/8 labels; Custom empty and filled; snackbar; large font
  `assertDisplayedWithin`), `TempoDialTest` (drag on the ring → tempo; wheel; keys; steppers
  disabled at 40 and 240; hold repeats after 400 ms with the frozen clock), `AccentCellsTest`
  (`ScriptedBeatTelemetry` lights cell 2; nothing lit when stopped; glow static under reduce
  motion), `ClickSoundPickerTest` (dropdown and tiles; selection; Replace; since 2026-12-05 the tiles' plate: on the selected tile, gliding down and up across columns, above the tiles it passes, at once under reduce motion, the focus ring above it, the settled look unchanged, none in the dropdown), `MetronomePhoneLayoutTest` (2026-12-05: the phone's edge-to-edge dial card, the margins of the other parts, the stacked card's margin), `TembraPillTest`,
  `TembraChipRowTest`.
