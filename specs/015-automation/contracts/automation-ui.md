# Contract: the lane, the controls' marks and menu, and Timeline's changes

What the user sees and touches, component by component: seams, sizes, gestures, keys, semantics,
words and identifiers. Spec FR-004 to FR-044, FR-053 to FR-059, FR-062, FR-063, SC-001, SC-002,
SC-006, SC-010, SC-012 to SC-014; research R19 to R30; state types in
[data-model.md](../data-model.md) §4 to §6. Packages: `audio.tembra.ui.automation` (new), with
changes in `ui.timeline`, `ui.mixer`, `ui.effects`, `ui.tracksettings`, `ui.designsystem`,
`ui.curve` and `ui.shortcuts`. Nothing existing is restyled (the owner's rule of 2026-11-10): every
change to an existing component is an addition named here.

## 1. Seams

| Component | Kind | Given | Notes |
|---|---|---|---|
| `AutomationViewStore` | `@SingleIn(AppScope)` | — | Per-project view state (data-model §4.1); never saved |
| `AutomationController` | Plain class, as `RackController` | The session, the store, the recording state | The commands of §11; owned by whichever ViewModel is in front. No coroutine of its own except the 500 ms that closes a run of steps |
| `TimelineViewModel` | Existing | + the controller | Maps the store and the project into `TrackUi.lane`, `TimelineUiState.masterLane`, the counts and the marks; acts on the store's request (§9) |
| `TimelineScreenContent` | Existing | + `automation: AutomationCallbacks`, `values: AutomationTelemetry` | State in, callbacks out, the telemetry beside them, as `TransportTelemetry` is given today |
| `AutomationLane` | Composable | `lane: LaneUi`, `viewport`, `grid`, `live: LiveValue?`, `writing: WritingSource?`, `callbacks`, `modifier` | One draw node, one pointer handler, the semantics of §7 |
| `LaneHeader`, `PointBar`, `SettingList` | Composables | `LaneUi` / `LaneListUi`, callbacks, `modifier` | Stateless, with one exception: `SettingList` keeps which effect's settings its second list holds and whether that list is open, the view state of an open menu that nothing outside reads (amended 2026-12-24, Phase 6 review R10). Arranged by `LaneStrip` (under 840 dp) and `LaneColumn` (the header column) |
| `ControlMenu` | Composable wrapper | `automation: ControlAutomationUi`, `callbacks`, `content` | Adds the menu, the grip watch and the armed ring to one control; draws the mark with `Modifier.automationMark` |

The three seams of `compose-state-and-effects` hold: the screen wires, the content is stateless,
the components take state and lambdas. No component takes a ViewModel, the session or the store.

## 2. A row with an open lane

| Window | Parts from the top (heights) | Lane |
|---|---|---|
| At least 840 dp wide and 480 dp tall | Header column 200 dp: the track's header (96), `LaneHeader`'s setting button (44), its controls (44), `PointBar` in two rows (88) | 272 dp beside the column |
| Narrower, at least 480 dp tall | The track's header strip (56), `LaneStrip` (48) | 168 dp |
| Shorter than 480 dp | `LaneStrip` (48), which leads with the track's colour and name | 112 dp |

The clips of the row are drawn under the lane at 35 % and take no touch (`TrackLane(dimmed =
true)`). The row's growth, the dimming and the move of the rows below run together over the
standard duration and are complete on the next frame under reduce motion (FR-057). `RowGeometry`
(core) is the one place that adds heights up; the vertical clip drag and the drop target ask it.

One lane at a time where the window is narrower than 600 dp or shorter than 480 dp; elsewhere any
number (FR-005). The Master row is the list's last item while the master's lane is open and is not
a track for a drag, a drop or the selection (FR-006). Its lane's ground, bar lines and snap lines
are a track's lane's, by the one drawing (`drawLaneGround`), and its growth the one layout
(`grownHeight`, from no height). In the short arrangement its strip leads with "Master" where a
track's name stands and the disc's place before it stays empty: the master has no colour of a
track (Phase 9 review R10, R11).

`LaneStrip`, from the leading edge: the setting button (the setting's name and its live value;
opens `SettingList`), the automation switch, "Record moves", the menu ("Select all", "Clear
automation"), Close. The value has the room of its scale's widest reading, whatever it reads now,
so that the button keeps its width and the controls after it their places while the value changes
(a fader moved while stopped, a value that plays); a reading wider than that is given its room
when it comes. While points are selected `PointBar` takes the place of everything after the
setting button. Every control has a touch area of 44 dp and a hover state, and every control that
shows a glyph or a switch in place of its name carries a `TembraTooltip` with the name of §5
(FR-011; constitution, Principle IV); where the strip is narrower than its content the setting
button's name is shortened with its beginning and its end kept, never a control.

## 3. Drawing the lane

Everything is built and measured by the curve toolkit (FR-015, SC-014): the visible part of the
curve is written into a reused `MutableCurve` in pixels and drawn with `CurvePath`; no path or hit
test is made beside it. One static check, a test over the sources of `ui.automation`, refuses
`Path(`, `drawLine` for the curve and distance arithmetic outside the toolkit's calls.

| Layer, from the back | Drawn |
|---|---|
| Reference | The default's line (dotted, `outlineVariant`); the labels of the top, the bottom and the default in the setting's unit at the leading edge |
| No curve | A dashed line at the setting's value across the lane, with the help line "Tap the line to add a point" beside it until the first point is added (FR-059) |
| Tint | The curve closed to the lane's foot; for the two centred settings, pan and an equaliser band's gain (`SettingScale.centred`), closed to the default's line (FR-014); the track's colour at the plot's tint alpha; no tint while automation is off or the setting is unused |
| Curve | 2 dp, the track's colour, flat before the first point and after the last (FR-014); grey (`onSurfaceVariant`) when automation is off or the setting is unused |
| Points | 8 dp discs in one draw call; the selected, the hovered and the keyboard's point by `drawCurveHandle` (the toolkit) at its selected size |
| Bend handle | Beside a selected point and beside the point the keys are on (FR-027): on each stretch that is at least 44 dp long between points of different values, a smaller ring at the stretch's middle |
| Marked stretch | A band over the selected points' span |
| Readout | For a pressed, dragged, selected or hovered point (FR-023), and under the pointer wherever it hovers over the lane (FR-056): the value in its unit and the place ("9.1", "9.1.3" between beats), placed clear of the finger by `ReadoutPlace`, with a guide line up to the ruler (FR-023) |
| Writing | The stretch being written in the record colour, growing at display rate; the part of the old curve it replaces in grey (FR-035) |

The curve's value at the playhead in the header (FR-016) and the growing stretch are read in the
draw phase (`LiveValue`, `WritingSource`); nothing in the lane recomposes at display rate. A
point's position is never eased while it is dragged; a selected point's growth and the readout's
fade follow 013's motion rules.

## 4. Gestures

The handler follows `viewportGestures`' protocol: it claims a gesture by consuming before the touch
slop, and what it leaves scrolls or zooms the timeline (FR-021).

| Start | Touch | Mouse, trackpad, stylus button |
|---|---|---|
| A selected point | The drag moves it at once | The same |
| An unselected point | Tap: selects. Drag: left to the timeline. Held still (the long-press time): selects it and the drag then moves it | Press and drag: moves it at once. Click with Shift held: extends the selection to it. Double click: removes it. Secondary click: a menu with "Delete" |
| A bend handle | The drag moves it up and down. Double tap: straight | The same; double click: straight |
| The line, within 22 dp, away from a point | Tap: adds a point there on the line and selects it | Click: adds. Press and drag: adds and moves it. Secondary click: the lane's menu, led by "Add point here" |
| Elsewhere in the lane | Tap: clears the selection. Drag: left to the timeline. Held still, then a drag sideways: marks the points it passes | Press and drag: marks. Secondary click: the lane's menu, led by "Add point here", which adds on the line at the pointer's place. Hover: the value and the place under the pointer; over a point, that point's readout and the point drawn larger |
| A selected point, double tap | Removes it | |
| Two fingers, the wheel, a trackpad's scroll or pinch | Left to the timeline | Left to the timeline |

- A point is found before the line, both within 22 dp of the touch. A tap takes the nearest point,
  selected or not (FR-020). A drag that starts within reach of a selected point moves the
  selection, also where an unselected point is nearer (FR-021, FR-022).
- A bend handle is found before the line too. Of a point and a bend handle within reach the nearer
  is the one touched (the point where the two are equally near): the handle of a stretch of 44 dp
  stands within reach of both its points and answers around its own ring (FR-027).
- A point or a handle is named by its place on the curve as it was at the touch. When a point has
  come or gone since (an undo, Delete under another finger), the touch reports nothing more by
  that place.
- A drag uses `dragByPointer`; near the lane's leading or trailing edge it scrolls the timeline as
  a clip's drag does; Escape cancels it and puts the points back.
- Each move is one `MoveAutomationPoints` made from the curve as it was at the touch, placed by
  `PointPlacement`; the release closes the step. A selection moves as one and keeps its shape
  (FR-028); it stops as a whole when its first or last point meets a neighbour.
- The pointer column is FR-056's: nothing in it needs a held press, and hover never changes
  anything.
- A value released within 2 % of the travel of the default rests on it for volume, pan and an
  equaliser band's gain, with 014's light tick where the device has one.
- While a take or a count-in runs, the handler adds, moves and removes nothing; taps still select
  nothing; the timeline's own gestures stay.

## 5. The point bar and the header

| Control | Does | Name for a screen reader |
|---|---|---|
| "−", "+" | The selected points' value one step down or up (the scale's `step`) | "Lower", "Raise" |
| "Earlier", "Later" | One grid step earlier or later (with Snap off: a sixteenth note, FR-024) | The same words |
| Delete | Removes the selected points | "Delete point", "Delete 4 points" |
| The readout between them | One point: its value and place. Several: "4 points" | Read as text |

Holding a button repeats it after 400 ms, then every 80 ms; the whole run is one undo step. The bar
is unavailable while a take or a count-in runs; in the strip, where it stands in the place of the
automation switch, "Record moves" and Close, those three stand there for as long, whatever is
selected, because the switch and Close keep working during a take (FR-038), and the bar is back
when the take is over. Its five buttons show glyphs: each has a hover state and a `TembraTooltip`
with its name. "Earlier" stands to the left of "Later" in every writing direction, as the timeline
runs, and their glyphs are not mirrored.

With Snap on, "Earlier" and "Later" take the first selected point to the next grid line in that
direction: one grid step from a line, and from a place between two lines, where a recorded point
lies, the line before or after it, so that no line is passed (a reading of FR-024's "one grid
step"). Only the selected points move: a drag whose point was removed under it moves nothing
more.

| `LaneHeader` control | Does |
|---|---|
| Setting button | Shows "Volume" and "−6.0 dB" (the live value, drawn); opens `SettingList` |
| Automation switch | `SetAutomationOn`; unavailable without a curve |
| "Record moves" | Arms or disarms the shown setting; lit in the record colour when armed; unavailable during a take or a count-in |
| Menu | "Select all" (unavailable without points), "Clear automation" (unavailable without a curve; acts at once; the snackbar "Automation cleared" with "Undo"); opened by a secondary click on the lane it is led by "Add point here" |
| Close | Closes the lane |
| Hover and tooltips | Every control has a hover state; the switch ("Automation"), "Record moves", the menu ("More") and Close ("Hide automation"; on the Master row "Hide master automation") carry a `TembraTooltip` with that name, which is also their name for a screen reader (FR-011) |

A lane of a setting its effect is not using shows one line: "Not in use: this band is a cut" or
"Not in use: the delay follows the tempo" (FR-050). The line stands in the lane itself, at the top
of its plot at the start, beside the scale's top label: the header is one row under 840 dp and has
no place under its name (amended 2026-12-24, Phase 6 review R10; the owner sees it with the phase's
captures).

## 6. The list of settings (`SettingList`, FR-012)

A `TembraMenu` anchored to the setting button:

1. "Volume", "Pan" (the master: "Master volume"), each with its mark.
2. "Automated": every other setting of the row that has a curve, named with its effect ("Reverb ·
   Mix", "Parametric EQ · Band 3 · Frequency", a second equaliser's "Parametric EQ 2 · Band 1 ·
   Gain"), when there are any.
3. The row's effects in rack order ("Parametric EQ", a second one "Parametric EQ 2"); choosing one
   opens its settings as the menu's second list, as the effect card's presets open; one effect is
   open at a time. An equaliser lists "Band 1 · Frequency" to "Band 4 · Width".

A track without effects shows the line "No effects on this track" in the effects' place, the
Master row "No effects on the master" (added 2026-12-24, Phase 6 review R10). Choosing a
setting shows it in the lane and closes the menu. An effect of an unknown type and a kept curve are
not listed.

## 7. Semantics (FR-058)

| Node | Role and name | Actions |
|---|---|---|
| The lane | A group: "Track 1, Volume automation, 4 points, on" ("off", "not in use", "no points") | "Add point at playhead" |
| A point (one node each, see below) | Adjustable: "Track 1, Volume automation, point 2 of 4, bar 9 beat 1, minus 6 decibels" (FR-058, SC-013: track, setting, number, place, value; the value in the scale's `words`); its range and value are the scale's travel | Click: selects it, as a tap does. Adjust (one step); "Move earlier", "Move later", "Add point after", "Select up to here" (the selection extended to this point, so that a run is marked without a drag), "Delete" |
| A bend handle | Adjustable, named with its two points (FR-058): "Bend between point 2 and point 3, 30 %" | Adjust; "Make straight" |
| The header's setting button | "Volume, −6.0 dB, choose a setting" | Click |
| The switch, "Record moves", the menu, Close | Their words with their state ("Automation, on", "Record moves, armed") | Click |

A point has a node of its own when it is on screen and stands at least 12 dp after the previous
point that has one; the point the keyboard is on and every selected point always have one. Points
closer than that share their neighbour's node until the user zooms in; every point is reached with
the keys (§8). The live value is in a node's description only when the screen reader asks: no node
announces a change by itself (FR-040), because the composed value comes from the session's 10 Hz
position and the nodes carry no live region.

A mark is part of its control's name: "Volume, −6.0 dB, automated", "automation off", "armed"
(FR-058). Notices are announced by the snackbar host as today.

## 8. Keys and focus (FR-055)

On Timeline: "U" opens or closes the selected track's lane; "N" adds a point at the playhead in the
lane that has the focus, else the selected track's. The shortcut sheet lists them, with the keys
below, in a group "Automation" under Timeline.

Tab order within a row: the track's header, the lane's header controls, the lane. The lane is one
focus target; the point the keys are on is `AutomationViewStore.cursor`, drawn with the focus ring.

| Key in the lane | Action |
|---|---|
| Left, Right | The cursor to the point before or after; from a point to the bend handle after it and on, when the stretch shows one |
| Up, Down; Page Up, Page Down | The point's value one step or one page; on a bend handle, the bend |
| Shift + Left, Right | The point one grid step earlier or later (a sixteenth note with Snap off) |
| Enter, Space | Selects the cursor's point; on a bend handle, makes it straight |
| Shift + Enter, Space | Extends the selection from the selected points to the cursor's point, so that a run is marked without a drag (FR-058) |
| Delete, Backspace | Removes the selected points, else the cursor's point |
| The platform's select-all | Selects every point |
| Escape | Cancels a drag; else clears the selection; else closes the lane |

The handler consumes only the keys it acts on. The menu key on a focused control opens its menu
(§10); its key constant is taken from the Compose UI artifacts when the binding is written, and a
keyboard without one reaches the same commands through the lane's header.

## 9. Opening and closing a lane

| Way in | Result |
|---|---|
| Track menu "Automation" (after "Effects") | The track's lane opens on the setting it showed last, else Volume. The entry reads "Automation · N" with N curves and "Hide automation" while the lane is open; the "…" button carries a dot while N is above zero (FR-007) |
| A control's menu "Show automation" | A request in the store; the screen it came from steps back (a nested screen calls the shell's `back`, the inline form closes, the mixer sheet drops to half height or, where it has one height only (a phone held sideways, 012 FR-020), closes, the mixer window stays); Timeline opens the lane on that setting, scrolls its row and the playhead's place into view, and clears the request. Playback is not touched (FR-010) |
| Toolbar overflow "Master automation", at every width | The Master row with its lane on the master volume or the setting it showed last, scrolled into view; the entry reads "Master automation · N" with N curves and "Hide master automation" while the row is open; offered in a project without tracks too (FR-006, FR-009). With the mixer sheet open the sheet steps back as for "Show automation" when the row opens: the menu is reached past the sheet, and the row is not to open behind it (Phase 9 review R1) |
| A notice's "Show" | As "Show automation", with the written stretch brought into view |
| "U" | The selected track's lane |

Ways out: Close, the track menu's "Hide automation", "U", Escape with nothing selected, the row
removed, another lane opened in a small window. A lane survives rotation, a fold and a resize
(FR-054): the store is app-scoped.

**In view, with the mixer sheet open** (the story of the master, scenario 5; Phase 9 review R1).
The track list runs under the mixer sheet, and what the sheet lies over is not in view. While the
sheet is open the list's foot has room of the sheet's height (`contentPadding`), so that its last
rows, the Master row among them, scroll up clear of the sheet; a row asked into view counts as in
view only where all of it lies above the sheet. A row asked for with its lane grows to its height
over the frames after the request, and at the list's foot "as far up as the list goes" rises with
it: the list follows the row, frame by frame, until it has the height it is to have (or is to have
it no longer: its lane closed, its track gone), for one second at the most; a finger on the list
ends the follow. Where the half-height sheet leaves less than a row with a lane needs (an expanded
window keeps 192 dp of lanes, 012 FR-021, against the row's 272 dp; a phone whose lanes box is
under 528 dp), the row stands at the list's top and its foot lies behind the sheet: FR-010 fixes
what the sheet does, and the story's "the mixer does not cover it" is met in part there. For the
owner to decide (closing the sheet there is the other answer).

## 10. Marks and the menu on controls (FR-008, FR-039 to FR-041)

Every fader, slider and knob of an automatable setting is wrapped in `ControlMenu`: `Fader` and
`PanKnob` on the mixer's strips and in the mixer window, `MasterStrip`'s fader,
`MasterVolumeSlider`, `GainSlider` and `PanSlider` in the track settings and the inline form, the
expanded header's readouts, and every `KnobField` of an effect's card (the plot's handles follow
their settings but have no menu).

| Part | Rule |
|---|---|
| Mark | Beside the control's name or value, inside space the label already has: a filled dot (automation on), a ring (off), nothing (no curve). An armed setting has a ring in the record colour around the control. Drawn in `drawWithContent`; no layout changes; not a target |
| Menu | "Show automation", "Record moves" (ticked when armed), "Turn automation off" or "Turn automation on", "Clear automation"; the last two only with a curve |
| Opening it | A touch held still for the long-press time (not while the setting is armed and the project plays); a secondary click; the menu key on the focused control |
| A finger that moves after the menu opened | The menu closes and the control follows the finger: the held touch consumes nothing, so the control's own drag starts at its slop as always |
| Secondary click inside a strip or a card | The strip's and the card's own handler keeps taking the press in the initial pass and asks `ControlMenuRegions` first: on a control, the control's menu opens; elsewhere, the strip's or the card's |
| Grip | `ControlMenu` reports the first pointer down and the last pointer up on its control to the recorder (initial pass, nothing consumed), only while the setting is armed |

`Fader`, `Knob` (and so `PanKnob`), `GainSlider`, `PanSlider`, `MasterVolumeSlider` and
`GainReadout` gain one optional parameter, `live: LiveValue? = null`:

- With a source and the project playing, the handle and the readout are drawn from
  `live.read(frameNanos)` in the draw phase; `Knob` uses its `followsAtOnce` path; a drawn
  readout's text is made again only when its last shown digit changes.
- A drag starts from the value on show and reports values as today; the first reported value is
  what hands the setting over (or is written, when armed). While a hand holds a slider that has a
  source, its handle stands at the value the hand reported last: a pass takes the moves and the
  composed value stays, so nothing else would move the handle (Phase 6 review R1).
- A control whose setting has a curve that is on is given its source although its effect may not be
  using the setting when the screen's state is made (a delay's time while "Sync" is on): the source
  gives the stored value until the effect uses the setting, and the curve from then on, without the
  screen's state being made again (Phase 6 review R5).
- Without a source, and while stopped, the control is exactly what it is today: its value comes
  through composition (the curve's value at the session's position when it follows one). An effect's
  card carries these values beside its stored settings (`EffectUi.shown`): the knobs, an
  equaliser's band rows and a closed card's small picture show them, and an edit is built from the
  stored settings, so a turn of one knob or a band's switch never carries another's curve value
  into the document.
- What is composed keeps up with a playing project ten times a second, on every screen: the value
  a screen reader is given when it asks (FR-040), the one a key steps from, a band row's words and
  a closed card's picture. Timeline's rows have the session's 10 Hz position, the mixer window's
  strips their own beat, the track settings' sliders the transport's mirror, and a rack its own
  beat (`RackController.ui`), which runs only while the project plays and a setting of the rack has
  a curve or a pass writes (found on the walk of quickstart §8).
- The value under an effect's knob is drawn as the readouts are: `KnobField` takes the setting's
  source and scale (`LiveReadout`) beside the knob's own `live`.
- When automation goes on, a control glides to the curve's value over the standard duration (at
  once under reduce motion); when it goes off it stays where it is.

`EffectPlot` gains `live: LiveSettings?` and rebuilds its frame in the draw phase from the stored
settings with the followed values laid over them, with `snapTo`. A handle's drag, its key steps and
pages, its return home, a wheel notch and a pinch start from the value on show of the one or two
settings they move, laid over the stored settings, as a knob's turn does: the frame drawn last
while a source is followed, the composed picture otherwise. While a handle is held, what the plot
asked for stands until the rack answers with new stored settings, so a drag a pass is writing goes
on from where it is (Phase 6 review R3, R4).

## 11. Commands (`AutomationCallbacks`, implemented by `AutomationController`)

`openLane(owner)`, `closeLane(owner)`, `show(target)`, `showMaster()`, `chooseSetting(owner,
target)`, `addPoint(target, beats)`, `addPointAtPlayhead(target)`, `select(target, first, count)`,
`clearSelection()`, `movePoints(target, first, points)`, `settle()`, `step(direction)`,
`nudge(direction)`, `setBend(target, index, bend)`, `deleteSelection()`, `deletePoint(target,
index)`, `selectAll(target)`, `setOn(target, on)`, `clear(target)`, `arm(target, armed)`,
`cursorTo(target, index)`, `noticeAction(notice)`. The controller's `noticeShown(notice)` is not among the
callbacks: a screen's ViewModel calls it for the notice it is about to show, and shows it only when
the answer is true.

Each refuses what §9 of `document-and-session.md` locks and what the editor would refuse (it asks
`PointPlacement` first), and tells the screen through the message it already has: "A curve holds at
most 4,000 points" (FR-020).

## 12. Words (`AutomationCopy`)

| Where | Text |
|---|---|
| Track menu | "Automation", "Automation · 3", "Hide automation" |
| Overflow | "Master automation", "Master automation · 2", "Hide master automation" |
| Control menu | "Show automation", "Record moves", "Turn automation off", "Turn automation on", "Clear automation" |
| Lane menu | "Select all", "Clear automation"; from a secondary click also "Add point here" |
| A point's menu (secondary click) | "Delete" |
| Lane header, names and tooltips | "Automation" (the switch), "Record moves", "More" (the menu), "Hide automation" (Close; on the Master row "Hide master automation") |
| Empty lane | "Tap the line to add a point" |
| List | "Automated", "No effects on this track", "No effects on the master" |
| A setting not in use | "Not in use: this band is a cut", "Not in use: the delay follows the tempo" |
| Notices | "Automation off: Volume, Track 1" + "Turn on"; "Automation off: Volume and Pan, Track 1"; "Automation off: 3 settings"; "Recorded: Tone, Track 1" + "Show"; "Recorded: Tone and Mix, Track 1"; "Recorded: 3 settings"; "Automation cleared" + "Undo"; "A curve holds at most 4,000 points" |
| Undo, redo elsewhere | "Undone: Volume automation, Track 1", "Redone: …" |
| Settings | "Volume", "Pan", "Master volume", "Band 3 · Frequency", "Reverb · Mix", "Parametric EQ 2 · Band 1 · Gain" |
| Shortcut sheet, group "Automation" | "Show or hide automation" (U), "Add point at playhead" (N), and the lane's keys |

## 13. Identifiers (`PerfAnchors`, aliased by `AutomationTestTags`)

| Constant or builder | Value |
|---|---|
| `TIMELINE_TRACK_MENU_AUTOMATION`, `TIMELINE_OVERFLOW_MASTER_AUTOMATION` | `timeline.track.menu.automation`, `timeline.toolbar.overflow.masterAutomation` |
| `automationLane(row)`; the master's `AUTOMATION_LANE_MASTER` | `automation.lane.0`, `automation.lane.master` |
| `automationSetting(row)`, `automationSwitch(row)`, `automationRecord(row)`, `automationMenu(row)`, `automationClose(row)` | `automation.lane.0.setting`, `.switch`, `.record`, `.menu`, `.close` |
| `automationLaneMenuEntry(entry)` | `automation.lane.menu.selectAll`, `.clear`, `.addPoint` |
| `automationListEntry(key)`, `automationListEffect(n)` | `automation.list.volume`, `automation.list.effect.0.mix`, `automation.list.effect.0` |
| `automationPoint(row, n)`, `automationBend(row, n)` | `automation.lane.0.point.2`, `automation.lane.0.bend.1` |
| `AUTOMATION_BAR_LOWER`, `_RAISE`, `_EARLIER`, `_LATER`, `_DELETE` | `automation.bar.lower`, `.raise`, `.earlier`, `.later`, `.delete` |
| `automationControlMenuEntry(entry)` | `automation.control.menu.show`, `.record`, `.switch`, `.clear` |
| `AUTOMATION_NOTICE_SHOW`, `_TURN_ON`, `_UNDO` | `automation.notice.show`, `.turnOn`, `.undo` |

A control's mark is its state description, so a journey reads it from the control's own node
(SC-010). 11 constants and 12 builders; `PerfAnchorsCatalogueTest`'s count and the two mirrors
(`perf-benchmarks/…/journeys/Anchors.kt`, `iosApp/TembraPerfTests/Anchors.swift`) rise by them.

## 14. Glyphs

Automation (the track menu's entry and the lane's leading mark), the record ring of "Record moves",
"−", "+", the two arrows of "Earlier" and "Later", Delete, Close, the menu's dots. Those the app
has are reused; a missing one is fetched with `tools/fetch-material-symbols.sh` and added as a
`TembraIcon` value.

## 15. Screenshots (FR-063, SC-012)

Added to `ScreenshotMatrix.kt` and `ScreenshotMatrix.swift`, stored under
`specs/015-automation/screenshots/{android,ios}/<device>/` with a `NOTES.md`:

| Capture | State |
|---|---|
| `laneFade` | A lane on Volume with a fade, 360 dp wide |
| `laneEmpty` | A lane without points, with the help line |
| `lanePoint` | A selected point with its readout and the point bar |
| `laneBend` | A bent stretch with its handle |
| `laneMarked` | A stretch of points selected |
| `laneList` | The list with one effect opened |
| `laneOff` | A lane whose automation is off |
| `laneWriting` | A pass being written with the mixer at half height |
| `laneMaster` | The Master row |
| `marksStrip`, `marksCard`, `marksHeader` | A mixer strip, an effect's card and an expanded header with the three marks |
| `laneSideways`, `laneTablet`, `laneFold`, `laneDesktop` | A phone held sideways; a tablet with three lanes open; a foldable; a desktop window |
| `laneLargeFont` | A lane at the largest font size |

## 16. UI tests (`uiTest`, started with `audio.tembra.ui.testing.runComposeUiTest`)

| Test | Holds |
|---|---|
| `AutomationLaneGestureTest` | Every row of §4 for touch and for a mouse; SC-002: a thousand scripted scrolls and pinches that start on the lane, on the line and on unselected points change no point |
| `AutomationLaneDrawTest` | The drawn line passes through `valueAt` at sampled places (half a pixel); grey when off; the layers of §3 by pixel probes at two zooms |
| `AutomationLaneSemanticsTest` | §7: the names, the actions, the 12 dp rule, no announcement during playback |
| `AutomationLaneKeysTest` | §8 key by key; the Tab order; Escape's three meanings; declared per lane with `supportsKeyboardInputMode`, as the mixer's key tests are |
| `PointBarTest`, `LaneHeaderTest`, `SettingListTest` | §5 and §6; the hold-to-repeat run is one step; the 44 dp areas; each control's hover state through an injected `MutableInteractionSource`, and its tooltip |
| `TooltipCoverageTest` (existing, `androidDeviceTest`) | Its walk gains a Timeline with an open lane and with a point selected: no control of the header or of the point bar is without a name on show or a tooltip |
| `ControlMenuTest` | §10 on a fader, a knob and a slider: the held touch, the move that closes the menu, the secondary click inside a strip and a card, the marks without a layout change, the grip |
| `LiveControlTest` | A fader, a knob and a readout draw the live value while playing and the composed one while stopped, the value written under a knob with them; a drag starts from the value on show |
| `ShowAutomationNoticesTest` | contracts/document-and-session.md §7 on a screen above the Timeline and in the mixer's window: a notice is shown once, by the screen whose claim found it waiting, with its action or with its words alone, and takes the place of what the snackbar shows |
| `TimelineAutomationTest` | §9: every way in and out; one lane at a time under 600 dp; the Master row; the request from a nested screen; a resize keeps the lane; the locks during a take |
| `AutomationAgreementTest` (`commonTest`, over the ViewModels' mapping) | SC-010: after each of 200 random edits the marks on the strips, the cards and the headers, the two menu entries' counts, the dot, the list and the lanes equal what the project holds |
| `AutomationAllocationTest` (`androidHostTest`) | A lane frame, a drag frame, a live control frame and a frame of a stretch that is being written under a resting hand allocate nothing (the pattern of `CurveAllocationTest`). A hand's move is an edit and is not such a frame |
