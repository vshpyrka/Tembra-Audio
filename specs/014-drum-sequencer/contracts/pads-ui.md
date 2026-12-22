# Contract: Pads and the Timeline changes

The Pads destination, its two forms, its gestures, keys and semantics, and what Timeline gains.
Spec FR-001 to FR-013, FR-017 to FR-024, FR-029 to FR-043, FR-065 to FR-072; research R15 to
R23. State and layout numbers: [data-model.md](../data-model.md) §4 to §7. The owning skills'
rules: [skills-and-audit.md](skills-and-audit.md). Packages are under `audio.tembra.ui`.

## 1. Navigation

| Rule | Where |
|---|---|
| `Destination` order: Timeline, Tuner, Metronome, **Pads**, Projects, Profile; Pads is icon-only with the `GridView` glyph, the name and tooltip "Pads" (FR-001) | `navigation/Destination.kt`, `DestinationContent.kt` (exhaustive `when`), the bar and the rail unchanged |
| `hostsTransport` is true for Timeline and Pads | `Destination.kt` |
| Timeline ↔ Pads never stops playback and never asks; Pads → Tuner, Metronome, Projects, Profile while playing shows the stop-and-leave dialog; entering Pads while a count-in or a take runs asks as every destination does (FR-004) | `ShellViewModel.leaveGuarded` |
| Entering Pads calls `session.padsVisible(true)` (disarm; the kits load if they have not), leaving calls `padsVisible(false)` (the repeat ends); the transport stays attached between the two hosts. Only navigation calls it: the app going behind another or the screen locking does not | `ShellViewModel.go` |
| Back on Pads goes to Timeline, whose entry never left the back stack: scroll and zoom are as they were | `ShellViewModel.back` |
| `ShellViewModel.openPads()` is Timeline's way in; what to show is the request in `PadsViewStore` | `TimelineViewModel` |
| Nested entries (track settings, master effects) stay Timeline's; `ShellUiState.nested` is unchanged | — |

## 2. The screen's seams

- `PadsScreen` (wiring, `internal`): obtains `PadsViewModel`, collects `uiState`, builds
  `PadsCallbacks` once, hosts the metronome sheet (`MetronomeSheetHost`), the tempo dialog
  (`TempoDialog`) and the snackbar, which also shows the overload notice when Pads is in front
  (`PadsMessage.Overloaded`; shown, it calls `session.overloadNoticeShown()`); nothing below it
  sees a ViewModel.
- `PadsViewModel`: one `StateFlow<PadsUiState>` combined from the session's state and
  `PadsViewStore`; intents as functions; the mode and the keyboard cursor are its own state.
  After its own "Add drum track", "Add pattern" and "Duplicate" it leaves the new track or clip
  as a `Selection` in `PadsViewStore.timelineSelection`, which Timeline takes once (FR-008,
  FR-023, FR-024).
- `PadsScreenContent(state, callbacks, transportCallbacks, telemetry, windowWidth, shortWindow,
  modifier, snackbarHostState)`: plain; an exhaustive `when` over the four cases of
  `PadsUiState`; the transport bar at the bottom in every case. The bar's intents come in their
  own holder (`TransportCallbacks`, Timeline's), beside `PadsCallbacks`; the host state lets the
  wiring show its messages above the bar.
- The tempo dialog is Timeline's `TempoDialog` over the same project. What it does to the
  project (a drag the project follows and that ends as one undo step, a run of taps averaged
  into the tempo, neither while a take runs) is one class, `TempoEditor`, which
  `TimelineViewModel` and `PadsViewModel` both use; `PadsViewModel` offers `tempoDragging`,
  `tempoCommit`, `tapTempo` and the tap button's caption as its own `StateFlow`, collected only
  while the dialog is open. `PadsScreen` keeps whether the dialog is open.
- The transport bar is `TransportBar` fed through `NestedTransport`, which gains a `record`
  parameter so that Pads passes `RecordButtonState.Hidden` (FR-003).

## 3. Without a pattern (FR-006)

| State | Sentence | Action |
|---|---|---|
| `NoProject` | "Open a project to make a beat." | "Open Projects" |
| `NoDrumTrack` | "This project has no drum track yet." | "Add drum track" |
| `NoPattern` | "<Track> has no pattern yet." | "Add pattern" |

Built with the design system's `EmptyState`; no steps are shown; the transport bar is in place.
`<Track>` is the track whose header or menu opened the sequencer when that track has no pattern
clip, and the uppermost drum track when no drum track has one; "Add pattern" adds to that track
(FR-005, FR-010). The state ends when that track holds a pattern clip, also one that Undo or
Redo put there, which is then shown; when the track itself is gone the rule of FR-005 is
applied again.

## 4. Toolbar and controls (FR-029, FR-030, FR-035)

| Control | Component | A window under 600 dp | A window of 840 dp or more |
|---|---|---|---|
| Pattern picker | `PatternPicker` (a pill that opens a `TembraMenu`: clips grouped by drum track in time order, "Pattern 2 · bars 9–16", then "Add pattern", "Duplicate") | Toolbar | Toolbar |
| Undo, Redo | Timeline's toolbar buttons | Toolbar | Toolbar |
| Tempo pill | `TempoPill` → `TempoDialog` | Toolbar | Toolbar |
| Kit picker | `KitPicker` (a pill and a menu of four; an unknown kit's name shown disabled above them) | Controls row | Controls row |
| Mode | A two-segment switch "Steps", "Level" | Controls row | Controls row |
| Loop | `TembraToggle` with the `Repeat` glyph and the name "Loop" | Controls row | Controls row |
| Swing | A stepper with the readout "Swing N %" (drag, wheel, arrows; a double tap returns to 0) | Overflow | Controls row |
| Pattern length | A menu "1 bar", "2 bars", "4 bars" | Overflow | Controls row |
| Beats | A menu of the signature's beats | Overflow | Controls row |
| Placement | "On Timeline: bars 9–16" with "−" ("Shorter by one bar") and "+" ("Longer by one bar"), which move the clip's end to its previous and next bar line (`PatternClipSpan.previousEnd`, `nextEnd`). The two numbers are the project bars the clip starts in and ends in, so a clip that a signature change left between bar lines names every bar it touches | Overflow | Controls row |
| Follow | `TembraToggle` "Follow" | Overflow | Controls row |
| Clear pattern | A button; acts at once; the snackbar "Pattern cleared" with "Undo" (FR-060) | Overflow | Controls row |
| Bar chips | `BarChips`: "1", "2" (, "3", "4"); only for a pattern longer than one bar | Above the transport bar | The same |

The widths are the window's, as FR-035 states them: `PadsScreen` reads the shell's
`WindowWidth` and passes it to `PadsScreenContent` (`windowWidth`). `Compact` gives the first
arrangement. `Expanded` shows every control, and the controls row takes a second line where
one line does not hold them: a window of 840 dp leaves 744 dp beside the navigation rail. In
`Medium` the controls row takes as many as fit in the order above and the overflow holds the
rest. Overflow entries that hold a value (Swing, Placement) open a small sheet with the same
control. A refused "Add pattern" or "Duplicate" (no room for one bar, 256 pattern clips) shows
the refusal's sentence in the snackbar (`PadsMessage`, FR-014, FR-023).

## 5. The two forms

`PadsLayout.from(width, height, grid, shortWindow)` inside one `BoxWithConstraints` around the
area between the controls and the bar chips decides the form (data-model §5): the grid needs
that area to be wide enough for the signature and the window to be at least 480 dp tall, which
`PadsScreen` reads from the window's size class and passes down as `PadsScreenContent`'s
`shortWindow`, beside `windowWidth` (§4). Both forms are built from the
same parts and the same state, so a change of form keeps the pattern on show, the selected
sound, the bar on show, the mode and a running playback (FR-036):

| Part | Focus form | Grid form |
|---|---|---|
| `SoundPad` (glyph, name, selected, muted) | Eight pads, 4 × 2 or by §5's rule | One per row, 96 dp wide |
| `SoundControls` (M, S, level, menu) | One set, for the selected sound, in a row above the steps | One set per row; the level in the row when it fits, else in the menu |
| `PatternOverview` | Shown; a picture, not a control | Not shown (the grid is the overview) |
| `StepField` | `columns` 4 or 8, one sound's steps | `columns` = the bar's steps, eight rows, a header row numbering the beats, rows scrolling under it when they do not fit |

The change of form and the change of the bar on show run through `AnimatedContent` keyed by the
target its lambda receives; with reduce motion both are instant (FR-068).

## 6. The step field

### 6.1 Drawing

One `drawBehind` draws every step of the field from `BarSteps`: the step's ground, the beat's
shading and number, the hit by its level (a third, two thirds, the whole step with a top mark;
FR-040), the keyboard cursor's ring, and, read in that lambda from `TransportTelemetry` through
`rememberFrameTick(active = playing || a pulse is running)`:

- the **sounding step**: `PatternClock.stepAt(audibleBeats, clip, grid, swing)` gives the bar
  and the step, or none outside the clip; it is outlined when its bar is the bar on show;
- a **hit's pulse**: a function of the time since that step began (120 ms, towards
  `roseLight`);
- in `SoundPad`, a **pad's pulse**: the same for the last step on which that sound had an
  audible hit, and for a tap, the time since the tap (kept in a plain holder the draw lambda
  reads, not in snapshot state that composition reads).

`PatternOverview` and the sounding bar's chip draw the same way. Nothing here recomposes or goes
through a `StateFlow` while the project plays; the draw lambda's work is wrapped in
`PerfTrace.section(PADS_STEP_FRAME)`.

### 6.2 Pointer input

One `pointerInput` on the field; a step is found from the position by the layout's geometry.

| Gesture | Steps mode | Level mode |
|---|---|---|
| Tap or click on an empty step | `SetHit` Normal | Nothing |
| Tap or click on a hit | `SetHit` null | The next level: Normal → Accent → Soft → Normal |
| Press and move along the row (touch slop passed horizontally; a mouse: at once) | Paint: adds Normal to empty steps if the first step was empty, removes hits if it held one; `PaintHit` for each step reached; the group closes when the last pointer that painted lifts | Nothing |
| Press and move across the rows first (grid form) | Not consumed: the rows scroll | The same |
| Long press on a hit, or a secondary click | The level menu at the step: Soft, Normal, Accent, Remove (FR-039); the hit's own level is the checked one. The press that opened it is neither a tap nor a paint; a long press on an empty step opens nothing and stays a tap | The same |
| A second finger | Its own state: taps and paints run side by side. While a paint is under way, a tap is sent as `PaintHit`, so everything changed until the last painting pointer lifts is one undo step (FR-038) | — |

The group of a paint is open from its first `PaintHit` until the last painting pointer lifts.
A pointer the system takes away (a cancel) counts as lifted: what it changed stays and belongs
to the group. An edit that is not a `PaintHit` and arrives while the group is open (an M or S
under the other hand, a key) closes it, so that edit is a step of its own and a paint that goes
on after it begins a new one.

The level menu is held by the step field itself (`LevelMenu`, a `TembraMenu` whose anchor is the
field), not by `PadsScreenContent`: where it opens is a place of the field's own geometry, and
while the two forms cross each has its own field. It closes when another bar comes on show,
when its hit is gone and while `editable` is false. In the Level mode nothing is painted: a
pointer that leaves the touch slop, a mouse's too, is left to whatever scrolls, and a mouse that
trembles inside the slop still clicks.

The drawn state changes in the frame of the touch: the tap's result is applied to a local
overlay the draw lambda reads at once, and the state that follows from the session replaces it
(FR-037). An overlay entry the session's state does not confirm within 600 ms was refused and
is shown no longer. A paint never changes another row or the bar on show, and Follow does not
turn the bar while a pointer is down on the field (FR-034, FR-038). While `editable` is false
the field takes no edit.

A tap acts when the pointer lifts on the step it pressed: only then is it known not to be a
paint, a long press or a scroll of the rows; a lift on another step is nothing. The gap between
two steps belongs half to each, so no position inside the field is dead. A mouse paints from
its first move with the button down, a finger once it has left the touch slop. In the focus
form every line is the same sound, so a touch paints in whatever direction it first moves; in
the grid form a touch that moves across the rows first is left to the scroll. The rules are a
plain class (`StepFieldGestures`) that takes presses, moves and lifts by pointer id, held by a
host test; the field's `pointerInput` only translates events for it.

### 6.3 Sound and haptics

- While stopped, an added hit or a changed level calls `triggerSound` with the hit's level; a
  paint calls it once, for the first step it adds; a removal never (FR-041). Each of two
  paints under way together calls it once, and a tap made during a paint calls it as a tap
  does, although it is recorded as a `PaintHit`. The session sends nothing until the kits are
  loaded (FR-049).
- `StepHaptics.tick()` (`HapticFeedbackType.SegmentFrequentTick` through `LocalHapticFeedback`)
  once for each step a **touch** changes; never for a mouse, a stylus hover, a key or playback
  (FR-042).

## 7. Sounds

| Control | Behaviour |
|---|---|
| `SoundPad` | Press: selects the sound and calls `triggerSound(Normal)` at the press, not the release; several pads pressed together all sound (FR-046). Semantics: a button "Kick, selected, muted; plays the sound" |
| M, S | `MuteSoloButton`s as on a track's header (36 dp squares lit in the track's tint; switches named "Mute" and "Solo"); "M" and "O" on the keyboard act on the selected sound |
| Level | The design system's `Fader` in its compact form (`FaderForm.Compact`, which this feature adds: a flat bar lit from its start to the value, a mark at 0 dB and the readout over it, moved by a horizontal drag along its width) with a track gain's scale and readout; a double tap returns it to 0 dB; one undo step per completed drag (FR-048). In a grid row it stands between S and the menu where the column has 96 dp more than its 228 dp (`PadsForm.Grid.levelInRow`); in the focus form beside the selected sound's name where the name keeps 88 dp (a row of 316 dp or more, `PadsForm.Focus.levelInRow`) |
| Menu | "Fill" → "Every step", "Every 2nd step", "Every 4th step"; "Clear"; and "Level…" where the row has no room for the level, which opens a small sheet named "<Sound> level" with the same fader (FR-059, FR-033). A menu with nothing to list is unavailable |

## 8. Keyboard and focus (FR-066, FR-069)

Tab order: toolbar, controls, sounds, the step field (one stop), bar chips, transport bar. The
step field is one focusable whose `onKeyEvent` handles, and consumes, exactly these keys:

| Key | Action |
|---|---|
| Left, Right | The cursor one step; stops at the bar's ends |
| Up, Down | The neighbouring sound (the selected sound changes in both forms) |
| Home, End | The bar's first and last step |
| Enter | What a tap does in the mode. Steps: adds Normal to an empty step or removes the hit. Level: the next level of a hit, nothing on an empty step (FR-039) |
| 1, 2, 3 | Soft, Normal, Accent, adding the hit to an empty step |
| Delete, Backspace | Removes the hit |
| Page Up, Page Down | The previous and the next bar |

At the screen's root (`Modifier.padsKeyHandling`, a `KeyInputModifierNode`): "L" switches Loop,
"M" and "O" mute and solo the selected sound; Space, Home (skip to start), undo and redo come
through `NestedTimelineShortcuts`, so outside the step field Home is the Timeline's again, and the
field's other keys go on (amended 2026-12-15, T163: Home was left out of this list). No key except
Escape acts while a text field has focus.

`ShortcutScope` gains `Pads`; `ShortcutAction` gains `OpenPads` (the primary modifier with 4;
`OpenProjects` moves to 5 and `OpenProfile` to 6) and the Pads keys above; Timeline's group
gains Enter ("Edit pattern"), "]" ("Longer by one bar"), "[" ("Shorter by one bar") and the
primary modifier with D ("Duplicate"). `ShortcutCatalogue`, `ShortcutDispatcher`,
`ShortcutCopy.scopeTitle`, `ShortcutTargets`, the iPad menu (`IosShortcutBridge`) and Android's
`SystemShortcutList` follow; the catalogue's tests assert that no chord is used twice in a
scope.

## 9. Semantics and test tags (FR-067)

| Element | Semantics |
|---|---|
| A step | A switch named "Kick, step 5 of 16" with the state "on, Accent" (with more than one bar: "Kick, bar 2, step 5 of 16", state "off"): the name is the content description and the state the state description, so a screen reader says the change of state alone when a step is toggled; custom actions "Soft", "Normal", "Accent", "Remove", which work in both modes; activating the switch does what a tap does in the mode, so in Level it advances a hit's level and leaves an empty step as it is |
| A sound's pad | A button: name, selected, muted, soloed, "plays the sound" |
| A sound's level | An adjustable value with the gain's readout |
| Bar chips, mode, Loop, Follow | Selected or on/off state; the kit and the swing announce their value |
| The overview | One image with a description ("Overview of bar 1"); `clearAndSetSemantics`; no children |
| The sounding step, pulses | Nothing is announced |
| A pattern clip on Timeline | "Pattern 2, pattern, Drums, bar 9, 8 bars" (the bar it starts in; its own bars, a last partial one counted as one); actions "Edit pattern", "Duplicate", "Longer by one bar", "Shorter by one bar", "Delete" |

Every control carries a test tag from `PadsTestTags` (or `TimelineTestTags`), which alias the
anchors of [perf-instrumentation.md](perf-instrumentation.md).

## 10. Timeline

| Change | Rule |
|---|---|
| "+ Track" | Opens `AddTrackMenu`: "Audio track" (what the button did; `timeline.addTrack.audio`), "Drum track" (`AddDrumTrack` at the playhead, the new track selected, then Pads opens on the new pattern); the empty project's invitation offers the same two (FR-007, FR-008). The journeys and matrices that tapped "+ Track" for an audio track tap the menu's first entry after it (perf-instrumentation.md, Journeys that tap "+ Track") |
| Selection | `TimelineViewModel` selects the new track after its own `addDrumTrack` and the new clip after `addPattern` and `duplicateClip`; after the same edits made on Pads it takes `PadsViewStore.timelineSelection` once (FR-008, FR-023, FR-024) |
| A drum track's header | `PadsButton` ("Open drum sequencer") in `ArmButton`'s place and size in `TrackHeader` (36 dp in a 44 dp target) and `TrackHeaderCompact` (44 dp); no arm toggle; "A" does nothing on it (FR-010, FR-013) |
| A drum track's menu | Track settings, Effects, Drum sequencer, Add pattern, Move up, Move down, Delete track; no "Add audio…" (FR-011). The mixer's strip uses the same menu |
| Track settings | One more row for a drum track: "Kit: Studio", which opens the sequencer |
| A pattern clip | Drawn by `DrawScope.drawPatternClip` in the lane's `Canvas`: the block and name as a clip's, a `GridView` glyph before the name, the miniature (a mark per hit in eight rows; Accent taller and opaque, Soft at 40 %; a divider at every repetition; columns merged below 3 px a step), inside `PerfTrace.section(TIMELINE_PATTERN_CLIP_DRAW)` (FR-017) |
| Tap, drag, selection, the overview strip | As for a clip; a move snaps to bar lines whatever Snap says and lands only on a drum track, otherwise the clip returns (FR-021, FR-012) |
| Opening | A second tap on the selected pattern clip within the double-tap time, a double click, Enter, "Edit pattern" (FR-018) |
| Context menu (secondary click; long press by touch is the lift, so touch uses the toolbar's overflow) | Edit pattern, Duplicate, Split, Delete; the toolbar's overflow offers Edit pattern and Duplicate while a pattern clip is selected, in "Follow tempo"'s place (FR-019) |
| The handle | `PatternClipHandle` at the selected clip's end: a 44 dp touch area, `PointerShapes.resizeHorizontal`; the drag is view state, snapped by `PatternClipSpan.endFor`, applied as one `SetPatternClipLength` on release; the timeline scrolls only to follow the drag past an edge; "]" and "[" move the end to the clip's next and previous bar line (`PatternClipSpan.nextEnd`, `previousEnd`), one bar for every clip whose length is whole bars (FR-020) |
| Scissors | Available for a selected pattern clip when the playhead is inside it and one of the clip's bar lines lies inside; `SplitClip` with the playhead (FR-022) |
| "Add audio…", drops | With a drum track selected, "Add audio…" adds as a new track; files dropped on a drum lane are treated as dropped on empty space (FR-012) |
| While a count-in or a take runs | The ways into the sequencer, "Drum track", "Add pattern" and every pattern clip edit are disabled (FR-013) |

## 11. Tests and screenshots

`uiTest` (simulator and device), with `PadsScreenContent` and scripted telemetry:

| Test | Holds |
|---|---|
| `PadsSizeMatrixTest` | `PadsScreenContent` at 320 × 480, 360 × 740, 411 × 891, 740 × 360, 915 × 412, 600 × 960, 840 × 600, 890 × 1 000, 936 × 1 300, 1 012 × 700, 1 280 × 800 and 1 366 × 1 024 dp, with `shortWindow` for the sizes under 480 dp tall, in six signatures: the form by data-model §5 (the focus form at 740 × 360 and 915 × 412 in every signature, 2/4 included; the focus form at 936 dp, a 13-inch tablet upright beside the rail, in 4/4); every step, every sound pad and every other node with a click action (found by the action, not from a list of tags) at least 44 × 44 dp; nothing clipped or overlapping; no sideways scroll; at 360 × 740 everything of FR-035 visible without scrolling; the same at the largest font scale without clipping (SC-003) |
| `StepFieldGestureTest` | Tap, paint (add and remove), no change in other rows, two fingers, the vertical scroll in the grid form, the level mode, the long-press and secondary-click menus, one history entry per gesture; two paints under way together, and a tap made during a paint, close as one entry when the last painting pointer lifts; a cancelled pointer closes as a lifted one; an edit that is not a `PaintHit` between two steps of a paint leaves three entries |
| `PadsKeyboardTest` | The Tab order, every key of §8, focus kept across a change of form and of bar |
| `PadsSemanticsTest` | The announcements of §9; the overview has no children |
| `PadsMarksTest` | With `mainClock.autoAdvance = false`: the sounding step at scripted positions with swing 0 and 100, across a wrap, in both forms; no recomposition of the field between frames (a counter in the test) |
| `PadsReduceMotionTest` | The mark stays, no pulse, instant bar and form changes |
| `PadsEmptyStatesTest`, `PadsControlsTest` | §3 (with the track named when a track without a pattern was asked for) and §4 for the three `WindowWidth`s: `Compact` at 360 and 599 dp (exactly FR-035's set in the row, the rest in the overflow), `Medium` at 504 and 743 dp of content beside the rail (as many as fit, in order), `Expanded` at 744 and 1 184 dp (every control visible, on two lines at 744 dp) |
| `PadsHapticsTest` | One tick per step a touch changes; none for a mouse or a key (a recording `HapticFeedback`) |
| `TimelinePatternClipTest` | The miniature's marks, the handle's drag and its limits, "]" and "[", a clip that starts between bar lines (the handle and the keys go to its own bar lines), the double tap, the menus, a drag to an audio lane returning, the header's button, the "+ Track" menu, a clip the state selects drawn selected with its handle, the semantics |
| `ShellPadsTest` | Six items, the order, no dialog between Timeline and Pads, the dialog elsewhere, Back, the modifier with 1 to 6 |

ViewModel tests (`commonTest`, Turbine, `FakeAudioEngine`): `PadsViewModelTest` (every intent,
the state for each case, a track asked for without a pattern, Follow, the messages with "Undid a
change on Timeline" and the overload notice among them, the selection left for Timeline) and
the additions to `TimelineViewModelTest` (the selection after its own three edits, and taken
from the store once).

Screenshots (FR-072), by the `ScreenshotMatrix` of both platforms with new states: `padsEmpty`,
`padsFocus`, `padsFocusLandscape`, `padsFocusLevel`, `padsGrid`, `padsFocusTablet`,
`padsTwoBars`, `padsKitPicker`, `padsBeats`, `padsThreeFour`, `padsSevenEight`,
`timelineDrumCompact`, `timelineDrumExpanded`, `padsLargestFont`. `padsFocusTablet` is taken on
a tablet held upright: the Pixel Tablet (800 dp) and the iPad Pro 11-inch simulator (834 dp).
Every tablet held upright shows the focus form for a 4/4 bar, the 13-inch iPad (1 032 dp, 936
beside the rail) included (FR-031, FR-072).
