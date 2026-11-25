# Contract: the effects UI — section, cards, plots, handles, knobs, the master's screen, keys, semantics, tests

The rack as the user meets it: a section of the track settings (the settings screen under
840 dp, the inline row from 840 dp) and the master's screen opened from the mixer. Spec
FR-001 to FR-008, FR-011 to FR-020, FR-022, FR-025 to FR-027, FR-029, FR-030, FR-032, FR-035,
FR-043 to FR-049, FR-057 to FR-067, FR-070; SC-001, SC-004, SC-010 to SC-012. Research R1,
R2, R4, R20 to R25. State and intents: [effects-session.md](effects-session.md); curves:
[curve-toolkit.md](curve-toolkit.md); what each plot draws: [effect-dsp.md](effect-dsp.md).

## Components (one file each, package `ui.effects` unless stated)

| Component | Signature (parameters after `modifier` are optional) | Contract |
|---|---|---|
| `EffectRackSection` | `(rack: RackUi, callbacks: RackCallbacks, telemetry: EffectTelemetry, spectrum: SpectrumTelemetry, layout: RackLayout, modifier)` | the plain content composable both hosts and every test drive; a `Column`: `RackHeader`, the cards (one or two columns by `layout`), `AddEffectButton`; never scrolls by itself (the settings screen, the master's screen and the track list scroll it); replaces `EffectsPlaceholder` in `TrackSettingsForm`. `spectrum` (added 2026-11-24, T179) is handed down beside `telemetry`, from `ProjectSession.spectrumTelemetry` through the two view models to the plot; a host without a session passes `SpectrumTelemetry.None` |
| `RackHeader` | `(title, on, onOn, canUndo, canRedo, onUndo, onRedo, showHistory, modifier)` | the title "Effects", the rack's `TembraToggle`, and Undo and Redo as `TransportButton`s when `showHistory` (the two screens; not inline, where the toolbar's are in view) |
| `EffectCard` | `(effect: EffectUi, index, callbacks, telemetry, spectrum, layout, modifier)` | `TembraCard`; `EffectCardHeader` always, the body inside `AnimatedVisibility(expandVertically / shrinkVertically)` so a collapsed card composes no plot and no knob; dimmed through `graphicsLayer { alpha }` when it does not sound |
| `EffectCardHeader` | `(effect, onToggleCard, onOn, onMenu, onPreset, modifier)` | glyph, name, the preset caption, `EffectMiniature` when collapsed, the `TembraToggle`, the menu `TransportButton`; the row outside the two controls toggles the card. The name is fitted before it is wrapped (amended 2026-11-24, T183, after "Compre/ssor" at 200 %): on one line it shrinks in `stepBasedFitFirst` steps from `labelLarge` down to `labelMedium`'s size; a name that needs two lines even so is written at that size and wraps at spaces only; where a single word cannot fit beside the picture even so, the picture (tag `effects.card.picture.<i>`, a plain tag) is left out at that width and font size and the name is fitted to the row. Nothing changes at the default font size at 360 dp |
| `EffectMiniature` | `(effect, modifier)` | the effect's curve at 72 × 24 dp through the same plot builder and `CurvePath`, no handles, no grid |
| `EffectCardMenu` | `(expanded, effect, onDismiss, onSelect, onPreset, anchor)` | `TembraMenu`: Presets ▸ (the type's presets, the current one checked), Move up, Move down, Reset to default, Remove; an unknown effect offers the moves and Remove only. "Presets" opens a second `TembraMenu` on the same anchor in its place (rows `effects.card.presets.<i>.<n>`, the check from `EffectUi.preset`); amended 2026-11-16 in Phase 10 |
| `EffectPicker` | `(expanded, onDismiss, onPick, anchor)` | `TembraMenu` of the five types, each row its glyph, name and one-line description |
| `AddEffectButton` | `(enabled, onAdd, modifier)` | a full-width 44 dp button; disabled with the reason as its text at eight |
| `EffectPlot` | `(effect, callbacks, telemetry, spectrum, modifier)` | the plot box: grid and labels (measured once), the curves through one reused `Path` each, bars, markers, the area under the equaliser's curve; owns one `CurveGlide`; a `LaunchedEffect(effect.settings)` glides on a jump and snaps while a control of the card is held or reduce motion is on; the handles are `CurveHandle` children laid over it; the hover readout. Since 2026-11-24 (T179) the box's own drawing is the ground (background, grid, labels) and the picture (curves, area, bars, markers, notes) is the drawing of a child over it, so that an equaliser's spectrum can lie between the two; both are in the card's layer as before and no pixel of any plot changed |
| `PlotStyle` | resolved once per theme and density (`remember`) | strokes, colours, pixel sizes; the caching idiom of `ClipStyle` and `OverviewStyle` |
| `EffectKnobs` | `(effect, callbacks, modifier)` | a `FlowRow` of `KnobField`s in the DSP contract's order, plus the type's chips (`TembraChipRow`): the distortion's character, the selected band's type and slope, the delay's Sync and Ping-pong. The knobs and the plot of one card share the card's `CardHold` (amended 2026-11-23 after the review's findings 3-1 and 4-1): it counts the controls a pointer holds, knobs and plot handles alike, so a knob shows in the same frame what a held handle of the plot sets (`Knob.followsAtOnce`, FR-043), and it carries what a knob's single key or wheel step asked for (`Knob.onSingleStep`), which the plot shows at once while a page or a return home on the same knob glides (FR-044) |
| `KnobField` | `(name, readout, travel, onTravel, onSettled, onStepped, description, home, modifier, enabled, testTag)` | a `Knob` over its name (`labelSmall`) and value (`tabularParam`); at least 64 dp wide |
| `EqBandRows` | `(bands, selected, onSelect, onBandOn, modifier)` | one row per band: number, type, values, the band's switch; two columns from 480 dp of card width |
| `ReductionMeter` | `(slot, telemetry, tick, modifier, testTag)` | the compressor's bar from 0 to −24 dB with six marks and the number; read in `drawBehind` on its own `graphicsLayer`; its `stateDescription` from a 10 Hz mirror |
| `EffectLevelMirror` | class, one per open compressor card | the 10 Hz readings for semantics only (the pattern of `MixerLevelMirror`) |
| `MasterEffectsScreen` / `MasterEffectsScreenContent` | wiring `(onBack, modifier, viewModel = metroViewModel())`; content `(state, callbacks, transportCallbacks, telemetry, effectTelemetry, spectrumTelemetry, onBack, modifier)` | the track settings screen's frame: a back button and the title "Master", the section in `verticalScrollWithScrollbar`, the `TransportBar`, a `SnackbarHost`; tag `screen.masterEffects` |
| `Knob`, `KnobDefaults`, `KnobOrigin` (`ui.designsystem`) | `Knob(travel: Float, onTravel: (Float) -> Unit, onSettled: () -> Unit, description: String, readout: String, modifier, origin: KnobOrigin = Start, step: Float, page: Float, home: Float, onStepped: () -> Unit = onSettled, enabled, interactionSource, testTag, section: PerfSection = TIMELINE_KNOB_DRAG)` | `PanKnob`'s drawing, gestures, wheel, keys, hover, focus ring, tooltip and semantics over a 0…1 travel, shaped like `Fader`'s signature; a drag and a double tap end with `onSettled`, a key or wheel step with `onStepped` (by default the same, which keeps `PanKnob` settling every step; the cards pass the rack's `onStepSettled`, so a run of steps is one undo step, FR-014); a knob disposed while held calls `onSettled`; the lit arc from the start, or from the centre for `KnobOrigin.Centre`; a jump of the value (double tap, preset) turns the pointer through an `Animatable`, not under reduce motion; `PanKnob` becomes a caller of `Knob` and its tests stay as they are |
| `FxButton` (`ui.mixer`) | `(count, lit, onClick, description, modifier, testTag)` | 36 dp like the strips' Solo and Mute, the letters "FX" and the count; takes the place of the master strip's empty spacer row, so the fader keeps its throw |
| `CurveGallery` (`ui.devtools`) | `(modifier)` | curve contract §C |

Hosts changed: `TrackSettingsForm` (the section in the placeholder's place, before "Delete
track"), `TrackSettingsScreenContent` (a `SnackbarHost`; the form scrolled to the section when
the key asks for it), `TrackSettingsInlineRow` (forwards its messages to the Timeline's host;
brings the section into view), `MasterStrip` (the button), `TrackMenu` (the entry, three call
sites), `TembraNavDisplay` (the `MasterEffectsKey` entry), `DeveloperViewScreen` (the gallery).

## Layout rules (`RackLayout.from(width, height)`; FR-017, FR-063)

| Section width | Window height | Columns | Cards open | Open card |
|---|---|---|---|---|
| under 600 dp | any | 1 | one at a time | plot above the knobs |
| any | under 480 dp | 1 | one at a time | plot beside the knobs, both within the height between the screen's header and the transport bar |
| 600 to 839 dp | 480 dp or more | 1 | any number | plot above the knobs |
| 840 dp or more | 480 dp or more | 2 | any number | plot above the knobs |

The width is the section's own (the Timeline's content width for the inline row, as
`TimelineLayout` measures it). A plot is as wide as its card and at least 120 dp tall (160 dp
where the height allows); a collapsed card is 56 dp; knobs wrap. The cards never stand over
the section's header: every host of the app scrolls, and in one that does not and is shorter
than its rack they run out at the host's foot (amended 2026-11-25: the cards' layout reported
more height than it was allowed and was centred over the header). A newly added card opens
and is brought into view. A change of layout keeps the open cards, the latest opened one
where only one may stay. A drag in progress continues while its control stays in place (the
same form, its card still open); when the control leaves composition (the rack moves between
the two forms, or its card collapses) the drag ends as a release: a held knob or handle calls
`onSettled` as it is disposed, so the value reached is kept as one undo step (FR-006). No
gesture is carried from one form to the other.

## Gestures (FR-018, FR-020, FR-027)

- A knob takes a vertical drag after the touch slop, a handle a drag in any direction after
  the slop; both consume from then on, so the screen or the track list never scrolls under
  them. A one-finger drag that starts anywhere else, the empty part of a plot included, is
  not consumed and scrolls the host.
- Two knobs, or a knob and a handle, may be held at once; on one card what they change while
  both are held is one undo step (the session's coalescing).
- A two-finger pinch on the equaliser's plot sets the selected band's width; the wheel over a
  knob or a handle is one step, over an equaliser node the width.
- A double tap on a knob or a handle returns its settings to their defaults (an equaliser
  node: the gain to 0 dB).
- A secondary click anywhere on a card opens the card's menu with a corner of its list at
  the pointer (feature 011's rule, FR-064): to the pointer's right and below it where the
  window has the room; to its left where the list would pass the window's right edge, and
  above it where it would pass the foot, that corner at the pointer either way; never
  outside the window. On a phone the card's switch and its right-hand knobs are nearer the
  edge than the list is wide, so the list opens to their left (amended 2026-11-25: the design
  system's `TembraMenu` dropped the list from its button's box, which left it a button's
  width or height off the pointer whenever it had to turn; seen on the Redmi Note 5). One
  exception, Material's own for every dropdown: a list keeps 48 dp from the top and the foot
  of the room the system's bars leave in the window, so a pointer nearer the window's edge
  than that has the list resting against that limit, as near it as it may be (amended
  2026-11-26; on the Android desktop window the band at the foot is 96 dp, on the fold 136 dp).

## Keyboard (FR-065)

- Traversal: the settings' fields, the rack's switch, Undo and Redo where shown, then per
  card the switch, the menu, the handles in the DSP contract's order, the chips and the
  knobs, then "Add effect". Each card is a `focusGroup`. Two stops stand where they are on
  the card (amended 2026-11-23 in Phase 11): the header row before the switch, because Enter
  or Space on it is the keyboard's only way to open and collapse the card (SC-011), and an
  equaliser's band rows with their switches between the handles and the chips.
- A focused knob: Up or Right one step, Down or Left one step back, Page Up and Page Down one
  page, Home the default. A focused handle: Left and Right along its horizontal setting, Up
  and Down along its vertical one, pages and Home the same. Steps and pages are FR-019's.
  Each control consumes exactly these keys; the arrows of a direction a handle lacks end at
  its plot, so they never reach the Timeline's map from the inline row, while every other
  key (undo, redo, Space) stays the host's (FR-015; amended 2026-11-23 in Phase 11).
- `e` on Timeline opens the selected track's effects. Undo, redo, play and skip-to-start work
  on the two screens (session contract, Keys).
- Keyboard tests are declared per lane with `supportsKeyboardInputMode`, as the mixer's are.

## Semantics and anchors (FR-066)

- Knob and handle: `contentDescription` = "<target>, <effect>, <setting>" ("Track 1,
  Parametric EQ, band 3" for a node), `stateDescription` = the readout in words,
  `progressBarRangeInfo` and `setProgress` over the travel; a node exposes its frequency as
  the progress and its gain through custom accessibility actions "Raise gain" and "Lower gain".
- Plot: `contentDescription` = the settings in words ("Compressor: threshold −18 dB, ratio 4
  to 1, knee 6 dB"). Switches: `Role.Switch` with the effect's or "All effects" as the name.
  `ReductionMeter`: `stateDescription` from the mirror. A card's header is a heading.
- Test tags are the anchors of the perf contract: `effects.section`, `effects.rack.on`,
  `effects.undo`, `effects.redo`, `effects.add`, `effects.picker.<type>`, `effects.card.<i>`,
  `effects.card.header.<i>`, `effects.card.on.<i>`, `effects.card.menu.<i>` and
  `effects.card.menu.<i>.<entry>`, `effects.plot.<i>`, `effects.handle.<i>.<handle>`,
  `effects.knob.<i>.<setting>`, `effects.chip.<i>.<choice>`, `effects.band.<i>.<b>`,
  `effects.band.on.<i>.<b>`, `effects.reduction.<i>`, `screen.masterEffects`,
  `masterEffects.close`, `mixer.master.fx`, `timeline.track.menu.effects`.
- Focus identities are the tags (`focusIdentity`), unique within Timeline.

## Copy (`EffectsCopy`)

"Effects", "All effects", "Add effect", "A rack holds eight effects", "No effects yet. Add
one to shape this track.", "No effects yet. Add one to shape the whole mix.", "Master",
"Presets", "Default", "Custom", "Move up", "Move down", "Reset to default", "Remove",
"<Effect> removed", "Undo", "Undone: <step>", "Redone: <step>", "Unavailable effect", "This
device can't keep up with all the effects. Turn some off to stop the crackling.", the five
names and their lines (FR-011), the setting names (Drive, Tone, Mix, Output, Frequency, Gain,
Width, Threshold, Ratio, Attack, Release, Knee, Make-up, Decay, Pre-delay, Damping, Time,
Feedback), the choices (Tube, Tape, Clip; Low cut, Low shelf, Bell, Notch, High shelf, High
cut; 12 dB/oct, 24 dB/oct; Sync, Ping-pong; the ten note values), the track menu's
"Effects" and "Effects · N", the button's "Master effects", the shortcut's "Open effects".

## Design conformance

Tokens only, none added: plot background `daw.canvasLevel0`, grid `daw.gridOverlayFaint` and
`daw.gridOverlay`, curve and nodes `daw.lavenderPrimary` with an `onSurface` centre, the
second curve and the reference line `colors.outline`, the area `lavenderPrimary` at the grid
tint's alpha, the equaliser's live spectrum `lavenderPrimary` at `PlotDefaults.SpectrumAlpha`
(0.16; a fill, no stroke), a held handle the `clipGlow`, readouts `tabularParam` on
`surfaceLevel4` with a `seam` border; meter colours as the mixer's. New glyphs through
`tools/fetch-material-symbols.sh` and `TembraIcon`: `bolt`, `equalizer`, `compress`, `waves`,
`repeat`, `power_settings_new` (listed in `IconAssetsTest`). `DESIGN.md` gains an "Effects"
component entry and the Stitch project the states of quickstart §13.

Where a readout stands (amended 2026-11-23 in Phase 11; SC-010): above its handle, or under
it, or to its right, or to its left, the first of these that lies inside the plot and over
no other handle's 44 dp box, held inside the plot's width; where every place covers a handle,
the one that covers least. A readout takes no pointer: a handle under one is still touched.

## The playing sound on the plots (added 2026-11-24; FR-073 to FR-076)

A card that shows the playing sound (`EffectUi.showsPlayingSound`: open, sounding, and a
compressor's, an equaliser's or a distortion's) holds a reading slot; the hosts' wiring
`WatchPlayingSound` takes and gives back the slots. `EffectPlot` hands each picture the slot
(`EffectUi.NO_WATCH` while the effect does not sound), its telemetry (the `EffectTelemetry`,
or the `SpectrumTelemetry` for the equaliser) and a frame tick (`rememberFrameTick`) that
runs only while there is a slot. A picture is a child of the plot's box on a `graphicsLayer`
of its own, under the handles: the compressor's and the distortion's over the plot's
picture, the equaliser's spectrum under it, between the plot's ground and its curve. It
reads its telemetry in its `drawBehind` through the tick, so nothing recomposes and the
plot is not drawn again for it; a frame allocates nothing; it keeps moving under reduce
motion; without a slot it draws nothing. Colours are the plot's and the meter's tokens,
none added.

| Picture | Component | Contract |
|---|---|---|
| the spectrum behind the equaliser's curve (FR-073; T179) | `EqSpectrum(state, slot, spectrum, tick, style, modifier)` with `core.effects.plot.EqSpectrumShape` | "The equaliser's spectrum" below |
| the level coming into the compressor (FR-030, FR-074) | `CompressorInputLevel(state, slot, telemetry, tick, style, modifier)` | one layer for the marker on the curve (as before) and, `spacing.xs` under the unit square's bottom edge on the input axis' scale (`x = (in + 60)/60`), a bar `PlotDefaults.BarWidth` thick from the left edge to the level in `meter_body`, with a mark in `onSurface`, as thick as the mixer's hold marks, that holds the highest level of the last two seconds and then falls 20 dB a second to the bar's end (`LevelHold(holdNanos = 2 s)`); the bar's end and the marker share the 30 ms smoothing, dropped under reduce motion; nothing of it while no sound passes (`EffectLevelMirror.inputOf`); the plot's description says its settings only |
| the lit part of the distortion's curve (FR-075) | `DistortionReach(state, slot, telemetry, tick, style, modifier)` | the curve on screen between `DistortionPlot.reachStart(peak)` and `reachEnd(peak)`, cut with `MutableCurve.slice` and drawn through `writeTo` in `onSurface` at the curve's stroke; the peak (`EffectLevelMirror.peakOf`) rises at once and falls 20 dB a second (`LevelHold(holdNanos = 0)`), is forgotten when the engine no longer sounds the effect, and lights nothing at −60 dB |

### The equaliser's spectrum (added 2026-11-24, T179; FR-073, FR-076)

**What is shown.** `SpectrumTelemetry.read(slot, into)` gives 96 levels in dB of the sound
that *enters* the equaliser, band `i` from `20·1000^(i/96)` Hz to `20·1000^((i+1)/96)` Hz
(engine contract, revision 10). The plot shows the sound as it *leaves*: for each band

`shown = entering + the curve's change at the band's centre + tilt`, held inside −84…0 dB,

where the curve's change is read from the curve that is on screen in that frame
(`state.glide.frame().curves[0]`, at the 96 centres in one walk, `MutableCurve.heightsAt`),
so a boost or a cut is seen on the sound as it is heard, in the middle of a drag or a glide
too. A level the plot draws beyond its edge is read as it is drawn, no further than 6 dB
past ±18 dB. A band at the engine's floor (−120 dB) is silence and shows nothing, whatever
the curve and the tilt would add; a level that is not a number shows nothing.

**The tilt.** `tilt = 4.5 dB · log2(f / 1 kHz)`: 4.5 dB are added for every octave above
1 kHz and taken off for every octave below. It is the convention of spectrum displays:
music's level falls by about that much with every octave of pitch, and a picture of its true
levels would lean from the bass in one corner to nothing in the other; with the tilt a
balanced mix reads level, and what an equaliser is reached for (a resonance, a missing top)
stands out. The tilt is the display's only: nothing of it is heard or saved.

**The scale.** The spectrum's own, not the plot's ±18 dB lines (FR-073): −84 dB at the unit
square's bottom edge, 0 dB at its top, linear in dB (`EqSpectrumShape.LOW_DB`, `HIGH_DB`). A
sine of full scale at 1 kHz through a flat equaliser stands at the top edge. The pitch axis
is the plot's: a band stands at its centre, `x = (i + ½) / 96`.

**In time.** A band rises to a louder level with the frame that brings it and falls back
18 dB a second (`FALL_DB_PER_SECOND`), by the frame tick's time, in the draw phase; the
session's bands change about thirty times a second, the display's frames follow at the
screen's rate. The fall is the shown level's, after the curve's change: a boost made by a
drag is seen at once, a cut at 18 dB a second. When the sound stops (the session still holds bands, all at the floor) the
shape sinks to the bottom edge at that rate, the whole scale in 84 / 18 = 4.7 s at most, and
then nothing is drawn. While the session holds no bands for the slot (`read` answers false:
the transport is closed, or the first reading of a new watch is on its way) nothing is drawn
and the shape is forgotten, so what comes next starts from nothing.

**The shape.** A filled area from the unit square's bottom edge up to a smooth line through
the 96 bands, from the square's left edge (at the first band's height) to its right (at the
last one's), built with the curve toolkit: `ThroughPoints.monotone` into a scratch
`MutableCurve`, which never swings past a level that was read, then `writeTo` into a `Path`
(SC-009), which two `lineTo` and a `close()` shut along the bottom edge, as the equaliser's
area is shut along its 0 dB line. All 96 points are drawn; the toolkit's scratch curve takes
any number. The fill is `PlotStyle.spectrum`, the curve's `lavenderPrimary` at
`PlotDefaults.SpectrumAlpha` = 0.16; no line is drawn along its top. The curve, its area,
the nodes, their readouts and the hover readout lie over it; the grid's lines and the plot's
ground under it; the labels under the unit square are outside it.

**Where it is drawn, and what a frame costs** (FR-076). `EffectPlot` composes
`EqSpectrum` first among its children and the plot's picture after it, so the shape's layer
lies between the ground and the curve. The layer's `drawBehind` is the only reader of the
frame tick and of the bands: a frame of sound invalidates that layer alone. Drawing the
shape in the plot's own draw lambda before the curve would have put the tick's read into
the card's layer, which holds the card's header, plot and knobs, and drawn all of it again
every frame. A frame costs one copy of 96 levels (no engine call), one walk along the curve,
96 points through the toolkit and one filled path; nothing is allocated
(`EffectPlotAllocationTest`), nothing is composed or laid out, no semantics change (the
plot's description says its settings only). Without a slot nothing is read and the tick
stands still: a card that is collapsed or does not sound costs nothing. A collapsed card's
miniature has no spectrum. It keeps moving under reduce motion (FR-048): it is information.

## Tests (first)

- `uiTest`, `designsystem`: `KnobTest` (drag, double tap with the animated return and the
  jump under reduce motion, wheel, keys, semantics, hover through an injected interaction
  source, `KnobOrigin.Centre`); `PanKnobTest` unchanged and green.
- `uiTest`, `effects`: `EffectCardTest` (open and collapsed forms, the dim when off, the
  menu's entries and their limits, the unknown effect); `EffectRackSectionTest` (empty, eight
  and the disabled button, one-open at 360 dp, two columns at 840 dp, the plot beside the
  knobs at 360 dp of height, the largest font, a layout change keeping the open card);
  one plot test per type (`DistortionPlotTest`, `EqPlotTest`, `CompressorPlotTest`,
  `ReverbPlotTest`, `DelayPlotTest`: each handle's drag changes the right settings and only
  them; a drag outside a handle changes nothing; the keys; the semantics; a pixel probe on the
  curve; with a frozen clock the glide's middle frame and its absence under reduce motion);
  `ReductionMeterTest` with `ScriptedEffectTelemetry` (the picker is covered inside
  `EffectRackSectionTest`); `EffectsLargeFontTest`, `EffectsPointerTest`, `EffectsKeyboardTest`,
  `EffectsSemanticsTest`;
  `MasterEffectsScreenTest` (the frame, the transport bar reachable, the snackbar);
  `TrackSettingsScreenTest` and `TrackSettingsInlineRowTest` changed (the section in place of
  the sentence; brought into view when asked); `MasterStripTest` changed (the button; the
  fader's throw still at least `MinThrow`); `TrackMenu` call-site tests; `CurveGalleryTest`.
- `commonTest`: `RackLayoutTest`, `EffectSettingTest` in `:shared:core` (the readout formats of FR-019),
  `PerfAnchorsCatalogueTest` (the count), `IconAssetsTest`, `DeveloperViewRequestTest` (+).
- The equaliser's spectrum (added 2026-11-24, T179), first: `EqSpectrumShapeTest` in
  `:shared:core` (the scale, the tilt, entering plus the curve's change, the rise at once and
  the fall of 18 dB a second, silence, the sink within 84 / 18 s, the line through every
  band from edge to edge); `PlotCurveHeightTest` (a row of positions reads the curve as each
  position alone does); `EffectPlotAllocationTest` (a frame of the spectrum allocates
  nothing); `EqPlotTest` with `ScriptedSpectrumTelemetry` under a frozen clock, the shape read
  from the picture against the plot without it: a tone at 1 kHz peaks at 1 kHz; a 12 dB boost
  lifts the shape there by 12 / 84 of the height and a cut lowers it; the tilt two octaves
  either side of 1 kHz; a rise in one frame and 18 dB of fall after a second; gone 84 / 18 s
  after the sound stops and back with the next frame of sound; nothing read without a slot
  and nothing drawn without bands; a compressor's card never reads the bands; the curve's and
  the nodes' pixels unchanged with the shape behind them and nothing of it under the unit
  square; the shape lifted by the curve on screen half way through a glide; the same rise and
  fall under reduce motion; a collapsed card reads nothing.
- Compose report (`-PcomposeReports=true`): every new composable skippable; `RackUi`,
  `EffectUi`, `RackLayout`, `RackCallbacks` stable.
