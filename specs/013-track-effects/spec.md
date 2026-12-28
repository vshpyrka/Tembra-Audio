# Feature Specification: Track and Master Effects

**Feature Branch**: `013-track-effects`

**Created**: 2026-11-11

**Status**: Draft

**Input**: User description: "I would like to implement track effects, like distortion, eq,
compressor, reverb, delay, etc. I would like you to check the visuals in Google Stitch for
inspiration. I would like to apply effects to tracks and to master track, I think most of popular
DAWs do that, correct me if I'm wrong. I also want you to check articles:
https://android-developers.googleblog.com/2024/09/become-better-android-developer-compiler-explorer.html
and https://pomax.github.io/bezierinfo/index.html they show how to create Bézier Curves, I would
like you to build some sort of separate logic that can draw such curves, and I would like to use
those curves in effects configuration. Effects should have nice visual animation while changing
params of the effect."

## What the design and the sources show *(evidence for every decision below)*

Reviewed on 2026-11-11, element by element:

- The two effects screens of the Tembra Audio Stitch project (`12040171611712589599`, listed live
  on 2026-11-11: "Track Effects Suite v3" `11016646336695608203` and "Track Effects Suite (Tablet)
  v3" `13816001634008941804`, the same screens as the export under
  `design/stitch/screens/track-effects/phone` and `/tablet`). The project holds no other effects
  screen: no delay, no master rack, no state of an effect being edited.
- The owner's four original mockups in `design/mockups/`; `04-tablet-landscape-automation-effects`
  is the only one that shows effects.
- `design/stitch/DESIGN.md` ("Automation Lanes & Control Curves", the mixer's knob, the sliders,
  the colour roles) and the mixer screens of feature 012 (`mixer-timeline/phone-drawer` with its
  "FX" dial).
- The DAW internals brief (`docs/research/daw-internals.md` §2.4, §2.5, §2.7, §3.3, §8.3 and
  diagram B), the research report (`docs/DAW-App-Research-Report.md` §6, step 5) and the
  competitor analysis (`docs/reports/competitor-native-audio-analysis.md`).
- The two articles named in the request, both read in full (see "The two articles" below).

| Element | Where it appears | Verdict |
|---|---|---|
| "Effects" as an item of the bottom bar (Timeline, Tuner, Effects, Pads, Projects) and of the rail (with Remote), drawn with the sliders glyph | Both effects screens and every concept screen | **Not followed**: the owner decided on 2026-11-11 (Clarifications) that there is no Effects destination. A track's effects live in the track's settings, where feature 009 left their place, and the master's on a screen opened from the mixer's master strip (FR-001 to FR-005). The navigation stays as feature 002 built it; the constitution, which lists Effects among the primary destinations, is amended before the plan |
| Top bar "Tembra Audio / Effects" with menu, cloud, folder, sliders and avatar | Both effects screens | **Excluded**: feature 002 removed the top bar (FR-007 there); cloud and avatar are collaboration |
| Header card "FX Rack Chain · CH 01 · Track 1: Lead Guitar" | Both effects screens | **Kept** as what the track's settings already show: the track's name as the screen's title, or its header above the inline form (009 FR-042). The "Effects" section adds its own header with the rack's switch (FR-003). The master's screen is titled "Master" (FR-004) |
| "A / B" switch ("State A", "State B", a compare glyph) | Both effects screens | **Excluded**: two complete settings per rack is a feature of its own; switching the rack off and on (below) and undo give the comparison a musician needs first |
| Power button in the header, titled "Master FX Toggle" (phone) and "Master Rack Bypass" (tablet) | Both effects screens | **Kept** as the rack's own on/off switch: all of the rack's effects at once, without touching each effect's switch (FR-013). "Master" in the title means the rack's main switch, not the master track |
| Preset menu "Crunch Studio Tube" with "Dreamy Space Reverb", "Punchy VCA", "Clean Master"; the line "Drive Solo • High Gain Precision Stack"; a bookmark glyph | Both effects screens | Whole-rack presets are **excluded** (they replace a rack; a later feature). **Kept** in a smaller form: every effect has built-in presets, and the caption under an effect's name shows the chosen one, as "Vocal & Guitar Cut" sits under "Parametric EQ" (FR-061, FR-062) |
| Effect card: a glyph tile, the effect's name, a caption, a power button, then a dark plot with a curve, then the controls | Both effects screens, four cards | **Kept** as the card (FR-016) |
| Distortion card: caption "Harmonic Saturator"; "Tube / Tape / Clip"; a transfer curve through a centre point with the straight diagonal dashed behind it; "Transfer Harmonics", "THD 18.4%", "Class-A Triode", "2nd & 3rd Order"; Drive 64 %, Tone 4.2 kHz, Mix 75 %, Output −2.5 dB | Both effects screens | **Kept**: the three characters, the curve with its dashed reference, the four controls (FR-021 to FR-023). The THD figure and the engineering captions are **excluded**: laboratory terms that do not help a musician set the effect; the curve shows how hard the sound is bent |
| Parametric EQ card: "Lo-Cut / Hi-Cut / Bell / Notch"; a response curve with four nodes and (tablet) a tinted area under it; a readout "Node 3: 3.2 kHz • +4.2 dB"; a scale "+12 dB … −18 dB", "20 Hz … 20 kHz"; rows "Low Cut 80 Hz (18dB/oct)", "Mid Dip 450 Hz (−3.1dB)", "Presence 3.2 kHz (+4.2dB)", "High Shelf 10 kHz (+1.5dB)" | Both effects screens | **Kept**: four bands, a node per band on the curve, the readout at the selected node, the type chips, the band rows (FR-024 to FR-027). The rows imply shelves, so the types are the four chips plus Low shelf and High shelf. Drift: the scale is lopsided (made ±18 dB), the frequency labels sit at the nodes instead of fixed marks, "18 dB/oct" is neither of the two usual slopes (12 and 24 dB per octave, as the analysed apps build their cuts), and "Mid Dip" and "Presence" are a preset's nicknames, not band names |
| Compressor card: caption "VCA Peak Dynamics"; a "Soft Knee" chip; a transfer curve with the dashed diagonal and a point at the threshold; "Knee Ratio 4:1", "Thresh −22 dB", "−60 dB … 0 dB"; "Gain Reduction (GR)" as a segmented bar with "−18 … 0 dB" and "−4.5 dB"; Threshold −22 dB, Ratio 4:1, Attack 12 ms, Release 180 ms | Both effects screens | **Kept**: the curve with its threshold point, the live gain-reduction meter, the four controls (FR-028 to FR-030). The knee becomes a control instead of a fixed chip, and a make-up control is added: the design has neither, and a compressor without make-up only makes a track quieter |
| Reverb card: "Studio Reverb", caption "Plate Reverb Acoustic"; a curve "Impulse Response Decay" that falls from a dashed marker "35ms PRE"; "RT60: 2.4s"; (tablet) "Width: 120% Stereo"; Decay 2.4 s, Pre-Delay 35 ms, Damping 45 %, Dry / Wet 38 % | Both effects screens | **Kept** as "Reverb": the decay curve with the pre-delay marker and the four controls (FR-031 to FR-033). "RT60" is the decay time under a laboratory name and is shown as Decay; "Dry / Wet" is named Mix as on the distortion card; Width is **excluded** (it is on one screen only, with no control) |
| No delay card | Neither screen | **Designed here** on the same card: the owner asks for delay, and the original mockup lists it first (FR-034 to FR-036) |
| Dashed "Insert FX Plugin" button at the end of the rack | Both effects screens | **Kept** as "Add effect" (FR-011). The effects are the app's own; there are no plugins |
| Cards in one long column, all open (phone); a grid of two columns (tablet) | The two screens | The two-column grid is **kept** from 840 dp (the inline form and the master's screen, FR-063). On a phone the column is kept but one card is open at a time: the design's four open cards are about 1,300 px tall on its own canvas, more than two screens of a phone, under controls that are themselves dragged up and down (FR-017, FR-020) |
| Knobs on the distortion card, slider bars on the compressor card, value rows on the reverb card (phone); value tiles on every card (tablet) | The two screens | Drift between cards and widths. **One** control is kept for every continuous setting on every card and width: the knob, the part feature 012 built for pan (FR-018) |
| Rose and magenta on the distortion card, the gain-reduction bar and some power buttons; lavender on the others | The two screens | **Not followed**: the design system reserves rose for recorded clips, alerts and loop regions and gives lavender to "automation curve lines, frequency nodes". Every curve, node and switch uses the design system's roles (FR-067) |
| Transport bar under the rack (volume, rewind, play, fast-forward, "1x", a stack glyph) | Both effects screens | **Kept**: a rack is edited on the track settings screen, which already carries Timeline's transport bar (009 FR-004), on the master effects screen, which carries the same bar (FR-005), or inline on Timeline itself. The speed pill and the stack glyph stay excluded, as feature 009 decided |
| Chips "Delay 017", "Reverb 101", "Bass 033", "Distortion 003", "Noise 022" inside an expanded track, beside an automation curve with draggable points and a readout "Speed 257hz, Time 12, Ease 0.01,1.1, Blend 0.7" | Original mockup 04 | **Followed** by the owner's decision of 2026-11-11: the mockup shows a track's effects inside the track's own expansion, and that is where the rack lives from 840 dp (FR-002). Each chip becomes a card, one row when collapsed (FR-017). The automation curve is **excluded** (the next feature) and is the curve toolkit's next user. "Bass" and "Noise" are not effects the owner asks for now |
| "FX" dial on the master strip of the mixer drawer | `mixer-timeline/phone-drawer` | **Kept** as the "FX" button of the master strip, where the design shows it: it opens the master's rack (FR-059). Feature 012 set it aside for this feature. The track strips get no button: a track's effects are opened from the track |
| "Continuous Bezier curves", draggable round nodes in lavender with a white centre, a floating readout on a dark card with a 1 px border, a soft glow on active nodes | `DESIGN.md`, "Automation Lanes & Control Curves" and "Elevation & Depth" | **Kept** as the look of every effect's curve, handle and readout (FR-046, FR-067) |
| Any motion | No screen; Stitch screens are still images | **Designed here** (FR-043 to FR-049) |

Export artefacts to be aware of: the phone screenshot shows the screen's own header floating over
the compressor card (a sticky element caught in the capture); both screens carry the navigation
sets of the concept (Pads, Remote), not the app's; the tablet's value tiles print a second
figure under some values ("64%" over "+7.2 dB") whose meaning is not stated. `DESIGN.md` and
`theme.json` win over both.

### The two articles

- **"A Primer on Bézier Curves" (Pomax)** was read from the first section to the last. It is the
  source for what the curve toolkit of this feature can do (FR-040): curves built by repeated
  interpolation between control points; splitting a curve exactly in two; direction along a
  curve; bounding boxes from the curve's turning points; the height of a curve at a horizontal
  position; the nearest point of a curve to a touch; dragging a point that lies on the curve;
  smooth curves through given points and their conversion to Bézier segments; joining segments
  smoothly or with a corner; and turning a curve into short straight pieces for drawing. The
  primer also states which of these are exact and which are approximations, and the accuracy
  figure for a quarter circle drawn with one cubic segment (0.027 % of the radius), which this
  specification uses as a test (FR-041).
- **"Tools, not Rules: become a better Android developer with Compiler Explorer" (Android
  Developers Blog, 18 September 2024)** was read in full twice. It contains nothing about Bézier
  curves, paths, drawing or animation: it shows how to inspect what the app's code is compiled
  into, what the release build's shrinking does, and what baseline profiles do. This
  specification therefore takes no curve behaviour from it. Its method (look at what hot code
  compiles to instead of guessing) is a practice for the plan when it makes the toolkit's
  per-frame work lean; the specification only sets the outcome (FR-049, SC-004). If the owner
  meant a different article, it can be added in a clarification session.

### The owner's question: effects on tracks and on the master

The owner is right. In the project's own research the signal runs "sources → inserts → mixer
buses → master → output", with an insert chain on every track and "Master Inserts" between the
sum and the master fader (DAW internals brief, summary and diagram B), and the three competitor
apps the project analysed each carry processing for the whole mix (BandLab a mastering limiter
chain, n-Track a mastering stage, Remixlive a master mixer with a limiter). Most DAWs offer one
more place this feature does not: a shared "send" effect that several tracks feed (one reverb
for the whole band; DAW internals brief §2.4). It is excluded here (FR-072) and noted in the
Assumptions.

## Where this feature sits in the build order

The constitution's build order (v1.3.5) is: project scaffold, navigation shell, tuner, metronome,
audio spine with transport and timeline (009), recording (010), large screens and desktop (011),
mixer (012), **effects and automation**, loops and speed, collaboration. The owner describes
effects, not automation, and confirmed the cut on 2026-11-11 (Clarifications): the step is
delivered in two features, in order: **this feature (013), effects**, then **automation** (014),
which records and plays changes of the settings this feature introduces and draws its lanes with
the curve toolkit built here. Nothing is pulled forward, so the order stands.

The same session decided that effects have no destination of their own (FR-001). The
constitution lists Effects among the primary destinations and places the transport bar on "the
Timeline, Effects and Pads destinations". One amendment through `/speckit-constitution` MUST
therefore be made before `/speckit-plan`: it names the two features of the step, and it takes
Effects out of the primary destinations (a track's effects are part of its settings, a screen
opened from Timeline, which the transport-bar sentence already covers). `CLAUDE.md`'s navigation
note and the architecture brief's navigation keys follow that amendment.

Earlier specifications left work to this feature and are amended by it:

- **009** FR-026 (the track menu) gains "Effects" (FR-057); FR-035 (undo) gains the edits of
  FR-014; FR-041 (the "Effects" placeholder in the track settings) is replaced by the rack, in
  both forms of FR-042 (FR-002); FR-049 (the project document) gains the racks (FR-068).
- **010** FR-016 (monitoring through the track's gain) now also passes the track's effects
  (FR-054); its exclusion of effects ends here. Its rules for the track settings screen (FR-001,
  FR-022) extend to the master effects screen (FR-005).
- **012** FR-011 (the master strip) gains the "FX" button (FR-059); FR-033's exclusion of
  inserts and EQ ends here; sends, buses, a limiter and automation stay excluded.
- **002** and **011** are not amended: the navigation and its shortcuts stay as they are.
  Feature 002's assumption that Effects would join the navigation is superseded (FR-001).

## Clarifications

### Session 2026-11-11

- Q: Should this feature deliver effects only, leaving automation (recording and playing back
  changes of a setting over time) to the next feature? → A: Effects only in 013. Automation
  becomes the next feature (014) and reuses this feature's settings and curve toolkit; the
  constitution gets a small amendment naming the split ("Where this feature sits in the build
  order", FR-072).
- Q: Where should the effects of a track and of the master open: on their own Effects
  destination in the navigation, in a sheet over the timeline as the mixer does, or inside the
  track settings? → A: Inside the track settings, where feature 009 left the placeholder: the
  rack sits with the track's other settings (a screen on phones, inline under the track on
  tablets), and the master's rack opens from the mixer's master strip. No navigation item and no
  selector; the constitution is amended (FR-001 to FR-008, FR-057 to FR-060; User Stories 1, 3,
  5 and 6).
- Q: On a phone, how should the effects of a rack be shown inside the track settings: one card
  open at a time, every card open as the Stitch screen shows, or a list of rows where tapping an
  effect opens it alone on its own screen? → A: One card open at a time: closed cards are one
  row each (name, switch, a small picture of the curve), tapping one opens it in place and
  closes the other; on tablets several may be open (FR-017).
- Q: Should each effect come with built-in presets (named starting points such as "Vocal
  Presence" or "Large Hall") in this feature? → A: Yes, built-in presets per effect: four or
  five named starting points each, chosen from the card's menu; no saving of the user's own and
  no whole-rack presets (FR-061, FR-062, FR-072).
- Q: When pause is pressed while a reverb is still ringing or echoes are still repeating,
  should they stop at once with everything else, or ring out until they have died away? → A:
  Stop at once: pause silences everything within 10 ms, rings and echoes included; play from the
  same place continues them as if there had been no pause, and play after moving the playhead
  starts clean (FR-053).

### Session 2026-11-12

Decisions taken with the owner after the cross-artifact analysis of the specification, the plan
and the task list; the owner accepted each recommendation.

- Q: A distortion delays its track by up to 0.25 ms while it is on, and the other tracks are not
  delayed to match. Should the requirement that effects add no delay state that bound, or should
  every track be delayed to match? → A: State the bound. An equaliser, a compressor, a reverb
  and a delay add no delay; a distortion at most 0.25 ms; a track with one of each effect stays
  within 1 ms of a track without (FR-052, SC-006). Matching delays across tracks is later work.
- Q: When a window is resized across 840 dp while a handle is being dragged, must the drag
  survive the move of the rack between the settings screen and the inline form? → A: No. The
  value is never lost: a drag continues while its control stays in place, and ends as if the
  finger had been lifted, with the value kept as one undo step, when the rack changes form or
  its card collapses (FR-006, FR-063; User Stories 5 and 9).
- Q: Two knobs of one card held at once: one undo step or two? → A: One step for what both
  change while both are held (Edge Cases).
- Q: Do the two columns of cards follow the window's width or the width of the rack's own area?
  → A: The rack's own area, 840 dp or more: the inline form is narrower than its window by the
  navigation (FR-063; User Story 9).
- Q: Is the compressor's ratio handle always on the plot? → A: Only while Threshold is at most
  −3 dB; nearer 0 dB the curve's right end does not move with the ratio and the knob is the
  control (FR-029).
- Corrected without a question: FR-007 now says when a kept scroll position returns, since the
  doors of FR-058 open the settings at stated places; the performance journey lists the card
  move that its "card move" section measures; "setting apply" is measured in the device
  sessions, and only "rack process" belongs to the engine's own test target.

### Session 2026-11-24

After the second implementation's first build, with its findings listed for the owner
(`screenshots/NOTES.md`).

- Q: Which of the listed findings are to be fixed rather than accepted? → A: Whatever can be
  fixed. A steady tone through the compressor MUST settle on the drawn curve whatever its
  waveform (SC-003 is read for a sine; the detector follows the sound's peaks before the attack
  smooths them). A compressor that starts in the middle of a sound starts at the reduction that
  sound asks for, so that its make-up gain is never heard alone (FR-051). The reverb's ring at
  1 kHz keeps the time Decay names at every Damping (SC-003): Damping shortens the high pitches
  only. The distortion's handle sets Drive over its whole range. A collapsed card's name is not
  broken inside a word at the largest font size. A window that grows past 840 dp while a track's
  settings screen is open moves them inline, as FR-006 says for both directions. The colour of
  the switches stays the design system's.
- Q: Can the plots show the sound that is playing, as other equalisers do, and is the same
  wanted for the compressor and the other effects? → A: The equaliser shows a live spectrum
  behind its curve (FR-073; the exclusion in FR-072 is lifted). The compressor shows the
  incoming level along its input axis (FR-074); a spectrum has no meaning there. The distortion
  lights the part of its curve the wave reaches (FR-075). The reverb and the delay show
  nothing live: their pictures are of time. FR-076 bounds the cost.

### Session 2026-12-03 (the owner's review on the Android desktop emulator)

- Q: The inline settings, with the rack, cover the column of track headers. → A: The owner:
  "show this effects menu where the actual timeline with tracks is, and I don't want to cover
  the left panel". The inline form takes the lanes' area only (009 FR-042); the rack's two
  columns follow that narrower area, as the session of 2026-11-12 decided for the rack's own
  area (FR-063).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Put an effect on a track and hear it (Priority: P1)

A musician has a guitar recorded on a track and wants it to sound less plain. They open the
track's menu and choose "Effects". The track's settings open at their "Effects" section, which is
empty, and the project keeps playing. They tap "Add effect", choose Distortion, and a card
appears with the effect switched on: the guitar is distorted at once. They turn the Drive knob
while listening, switch the effect off and on to compare, and go back to the timeline. The effect
is part of the project from then on.

**Why this priority**: it is the feature's reason to exist. Everything else (curves, chains, the
master) improves on a track that can carry an effect.

**Independent Test**: open the demo project, press play, choose "Effects" in the first track's
menu, add a distortion, turn Drive up and down, switch the effect off and on, undo twice, go
back to Timeline, reopen the project from the library and hear and see what remains.

**Acceptance Scenarios**:

1. **Given** the demo project on a phone, **When** the user chooses "Effects" in the first
   track's menu, **Then** the track's settings screen opens with its "Effects" section in view
   under the track's name, the transport bar at the bottom, and playback, if it was running,
   continues without a question.
2. **Given** an empty rack and the project playing, **When** the user taps "Add effect" and
   chooses Distortion, **Then** a Distortion card appears, open, switched on, at its default
   settings, the track is audibly distorted within 50 ms, and no click or gap is heard.
3. **Given** the card open and the project playing, **When** the user turns Drive from 35 % to
   80 %, **Then** the sound follows within 20 ms of every movement with no click, step or zipper
   noise, the readout shows the value as it changes, and the card's curve bends with the finger.
4. **Given** the effect on, **When** the user taps its switch, **Then** the track sounds as it
   did without the effect within 50 ms and without a click, the card dims, and every setting is
   kept; a second tap brings the effect back.
5. **Given** a Drive change made in one drag, **When** the user taps Undo, **Then** Drive
   returns to its earlier value in one step, in the sound and on the card.
6. **Given** a rack with an effect, **When** the project is closed and reopened later, **Then**
   the rack, the effect's settings and its on or off state are as they were left, and the track
   sounds the same.

---

### User Story 2 - See the sound as a curve and shape it by touch (Priority: P1)

Every effect draws what it does to the sound as a curve: the equaliser its rise and fall across
the pitches, the compressor its bend at the threshold, the distortion its S-shape, the reverb its
dying ring, the delay its fading echoes. The musician shapes the sound by dragging the curve's
handles as well as by the knobs, and whatever changes a setting (a knob, a handle, a character
chip, a preset, Undo) moves the curve: under the finger at once, and with a smooth glide when
the change is a jump.

**Why this priority**: it is what the owner asked for by name: curves used to configure the
effects, and motion while a setting changes. It also teaches: a musician who does not know what a
"ratio" is sees the line flatten.

**Independent Test**: with the five effects in one rack and the project playing, drag one handle
on each card and watch the knob and the readout follow; turn one knob on each card and watch the
curve follow; switch the distortion's character and watch the curve glide; undo and watch it
glide back; turn on the platform's reduce-motion setting and see every jump shown at once.

**Acceptance Scenarios**:

1. **Given** a new equaliser (a flat line), **When** the user drags the third band's node up and
   to the right, **Then** the curve rises around the node under the finger, the readout beside it
   shows the frequency and the gain as they change (for example "3.2 kHz · +4.2dB"), the band's
   row and knobs show the same values, and the sound brightens as the node moves.
2. **Given** a band's node selected, **When** the user pinches on the plot (or turns the wheel
   over the node), **Then** the bump around the node narrows or widens and the sound follows.
3. **Given** a compressor and the project playing, **When** the user drags the threshold handle
   to the left and the ratio handle downward, **Then** the bend moves and the line beyond it
   flattens under the finger, the gain-reduction meter starts to move with the music, and a
   marker rides the curve at the level of the sound coming in.
4. **Given** a distortion in the Tube character, **When** the user taps "Clip", **Then** the
   sound changes at once without a click, and the curve glides from the rounded shape to the
   flat-topped one over the design system's standard transition time, never jumping.
5. **Given** a reverb, **When** the user drags the end of the ring to the right, **Then** the
   ring's curve lengthens under the finger, the Decay knob and readout follow, and the reverb rings
   longer; dragging the dashed marker moves the pre-delay the same way.
6. **Given** a delay in time with the project (a quarter note), **When** the user drags the
   first echo sideways, **Then** it moves from note value to note value on the beat lines, the
   later echoes re-space themselves, and the sound follows without a click.
7. **Given** any knob or handle away from its default, **When** the user double-taps it,
   **Then** the setting returns to its default and the curve glides there.
8. **Given** a change of a setting made a moment ago, **When** the user taps Undo, **Then** the
   curve glides back to the earlier shape and the sound returns with it.
9. **Given** the platform's reduce-motion setting on, **When** a character, a preset or Undo
   changes a curve, **Then** the new shape is shown at once with no glide, while a drag still
   moves the curve with the finger and the gain-reduction meter still moves.

---

### User Story 3 - Polish the whole mix on the master (Priority: P2)

The mix is balanced but the song is uneven and dull as a whole. The musician opens the mixer and
taps "FX" on the master strip: a screen titled "Master" opens with the master's rack. They add a
compressor and an equaliser, and every track is shaped together: the same cards, the same curves,
on the sum of all tracks. The metronome click stays clean, the master volume still sets the final
level, and the mixer's master meter shows the result.

**Why this priority**: the owner asks for effects on the master by name and the project's
research places them there. It is P2 because it is the same rack on a second place: the track
rack must exist first.

**Independent Test**: with three tracks playing, open the mixer, tap "FX" on the master strip,
add a compressor, lower its threshold until the gain-reduction meter moves, hear all tracks
tighten together, switch the metronome on and hear the click unchanged, lower the master volume
and hear everything follow, go back and see the master meter fall.

**Acceptance Scenarios**:

1. **Given** the mixer open, **When** the user taps "FX" on the master strip, **Then** a screen
   titled "Master" opens over Timeline with the master's rack (the same section header, cards
   and "Add effect" as a track's rack) and the transport bar at the bottom.
2. **Given** a compressor on the master, **When** two tracks play, **Then** both are shaped by
   it together: the compressor's meter moves with the sum, not with either track alone.
3. **Given** a delay on the master and the metronome on, **When** the project plays, **Then**
   the click is heard once per beat, without echoes: the click and the count-in never pass
   through an effect.
4. **Given** effects on the master, **When** the user moves the master volume, **Then** the
   whole mix, effects included, follows it; at 0 % nothing is heard.
5. **Given** an equaliser on the master that boosts the bass by 12 dB, **When** the mixer is
   opened, **Then** the master strip's meter shows the louder result and its clip indicator
   lights if the sum now exceeds full scale, as feature 012 defined.

---

### User Story 4 - Build a chain and decide its order (Priority: P2)

One effect is rarely enough: a vocal wants an equaliser, then a compressor, then a touch of
reverb. The musician adds several effects to a rack; the sound passes through them from the top
card to the bottom one. They move a card up or down and hear the difference (a distortion before
a reverb is a distorted guitar in a room; after it, a distorted room), remove what they do not
need, add the same effect twice if they want, and switch the whole rack off for a moment to
compare with the plain track.

**Why this priority**: chains are how effects are used in practice, but one effect per rack is
already a usable product.

**Independent Test**: add a distortion and a reverb, listen, move the reverb above the
distortion, listen, undo; add effects until the limit; remove one and undo; switch the rack off
and on.

**Acceptance Scenarios**:

1. **Given** a rack with a distortion and a reverb in that order, **When** the user chooses
   "Move up" in the reverb's menu, **Then** the cards change places with a short animated move,
   the sound becomes the reverb distorted, no click is heard, and Undo restores the order.
2. **Given** a rack with one equaliser, **When** the user adds another, **Then** a second
   equaliser card appears after the first with its own settings.
3. **Given** a rack with eight effects, **Then** "Add effect" is unavailable and says that a
   rack holds eight effects.
4. **Given** an effect with changed settings, **When** the user chooses "Remove" in its menu,
   **Then** the card leaves the rack, the sound loses the effect within 50 ms without a click,
   a short message offers Undo, and Undo brings the effect back at its place with its settings
   and its on or off state.
5. **Given** a rack with three effects, two of them on, **When** the user taps the rack's
   switch, **Then** the track sounds as it would with no effects, the cards dim, each effect's
   own switch still shows its own state, and a second tap restores exactly the two that were on.
6. **Given** a first card and a last card, **Then** "Move up" is unavailable on the first and
   "Move down" on the last.

---

### User Story 5 - Reach a track's effects from the track (Priority: P2)

Effects live with their track. "Effects" in the track's menu on the timeline (or the "E" key)
opens the track's settings at the rack: on a phone as a screen over the timeline, on a tablet
inline under the track, with the other tracks still in view. The master's rack opens from the
"FX" button of the mixer's master strip. Wherever a rack is open the transport bar is in reach,
the music keeps playing, an armed track stays armed, and going back returns the timeline as it
was.

**Why this priority**: the owner chose to keep effects with their track rather than in a place of
their own (Clarifications); these doors and the two forms are how that place works on every
window. It is P2 because the first door, on a phone, is already part of User Story 1.

**Independent Test**: while the demo project plays on a phone, choose "Effects" in the second
track's menu and go Back; open the mixer, tap the master's "FX" and go Back; on a tablet choose
"Effects" and see the rack open under the track; resize the window across 840 dp with a card
open; choose the Tuner from the navigation while the rack is open and answer the question.

**Acceptance Scenarios**:

1. **Given** Timeline in a window narrower than 840 dp with the project playing, **When** the
   user chooses "Effects" in the second track's menu, **Then** that track's settings screen
   opens with the "Effects" section at the top of the view, the track is the selected track, and
   playback continues without a question.
2. **Given** a window 840 dp or wider, **When** the user chooses "Effects" in a track's menu,
   **Then** the track's settings expand inline under its header with the rack in view, the
   tracks below move down and stay reachable by scrolling, and only one track is expanded at a
   time, as feature 009 defines.
3. **Given** a track with two effects, **Then** its menu entry reads "Effects · 2"; with none it
   reads "Effects".
4. **Given** the settings opened through "Track settings" or the header's chevron, **Then** they
   open at their top as before, with the rack in the "Effects" section below the track's other
   settings.
5. **Given** the mixer open, **When** the user taps "FX" on the master strip and later goes
   Back, **Then** the master effects screen opens, and Back returns to Timeline with the mixer
   open as it was.
6. **Given** a rack open on the settings screen or on the master effects screen with the project
   playing, **When** the user presses play, pause, skip to start or the metronome toggle, or
   moves the master volume, **Then** each works as on Timeline; **When** the user chooses the
   Tuner in the navigation, **Then** the question of feature 009 ("Stop and leave" or "Keep
   playing") is asked, as it is from the track settings today.
7. **Given** a card open and a handle being dragged, **When** the window is resized across
   840 dp (a foldable opening, a desktop window), **Then** the rack moves between the screen and
   the inline form with the card still open, and the drag ends as if the finger had been lifted,
   the value it had reached kept as one undo step (FR-006).

---

### User Story 6 - Hear the effects while I play (Priority: P2)

A guitarist arms a track, puts on headphones, switches on input monitoring and opens the track's
effects. What they play is heard through the track's distortion and delay as they turn the knobs:
they set their tone with the instrument in their hands. When they record, the take holds the
plain guitar; the effects are applied when it plays back, so the tone can still be changed after
the take.

**Why this priority**: for a guitarist or a singer this is the difference between guessing a
sound and playing with it. It is P2 because recorded tracks are served without it.

**Independent Test**: with wired headphones, arm a track that has a distortion, turn monitoring
on, open the track's effects, play and turn Drive; record a take while turning it, play the take
back, switch the distortion off and hear the plain take.

**Acceptance Scenarios**:

1. **Given** an armed track with monitoring on and headphones connected, **When** the user opens
   that track's effects, **Then** the track stays armed and monitoring keeps sounding, as feature
   010 rules for the track settings, and the input is heard through the track's effects, then
   its fader, and the master's effects.
2. **Given** that state, **When** the user turns a knob of an effect on the armed track,
   **Then** the monitored sound follows within 20 ms as the track's clips would.
3. **Given** a take recorded through a monitored distortion, **When** the distortion is switched
   off and the take is played, **Then** the take is heard plain: the recording holds the input
   only.
4. **Given** monitoring through any effects of this feature, **Then** the delay from the input
   to the headphones stays within feature 010's limit (below 30 ms on the reference devices).
5. **Given** a take running, **When** the user opens the armed track's effects and turns a knob,
   **Then** the take continues without a question (010 FR-022), the monitored sound follows the
   knob, and the take still holds the input alone.

---

### User Story 7 - The curve toolkit stands on its own (Priority: P2)

The curves are drawn by one self-contained toolkit that knows about points, handles and curves
and nothing about sound. The owner can open a developer-only gallery and try it without any
effect: drag the points and handles of a free curve, watch a curve glide between two shapes, see
the five effect shapes driven by plain sliders. The same toolkit will draw the automation lanes
of the next feature.

**Why this priority**: the owner asked for "separate logic that can draw such curves". Built
apart and proved apart, it is trustworthy inside five effects and reusable after them. It is P2
because the musician never meets it by name.

**Independent Test**: start the app with the developer gallery's launch option; drag a point, a
handle and the curve itself; move the glide slider from one shape to the other; run the
toolkit's own tests, which need no device, no sound and no effect.

**Acceptance Scenarios**:

1. **Given** the gallery's free curve, **When** the user drags a point, **Then** the curve
   follows under the finger and stays smooth through the neighbouring points; **When** the user
   drags a handle, **Then** only the bend near it changes.
2. **Given** a touch near the curve, **Then** the gallery marks the nearest point on the curve
   and shows its distance; a touch farther than a finger's width away marks nothing.
3. **Given** two shapes with different numbers of segments (a sharp corner and a rounded one),
   **When** the glide slider moves from one end to the other, **Then** the curve passes from the
   first shape to the second without a jump or a kink, and equals each shape at its end.
4. **Given** a release build, **Then** the gallery cannot be reached.
5. **Given** the same points on Android and on iOS, **Then** the same curve is drawn.

---

### User Story 8 - Start from a preset (Priority: P3)

A musician who does not know where to begin opens an effect's menu and picks a named starting
point: "Vocal Presence" on an equaliser, "Punchy" on a compressor, "Large Hall" on a reverb. All
of the effect's settings change in one step, the curve glides to its new shape, and the caption
under the effect's name shows the preset. They adjust from there.

**Why this priority**: presets make the effects usable without knowledge and show the curves at
their best, but every setting can be reached without them.

**Independent Test**: add a reverb, choose "Large Hall", watch the ring lengthen and hear it;
turn one knob and see the caption read "Custom"; undo twice.

**Acceptance Scenarios**:

1. **Given** a reverb at its default, **When** the user chooses "Large Hall" from the card's
   presets, **Then** every setting takes the preset's value in one undo step, the curve glides to
   the new shape, the sound follows without a click, and the caption reads "Large Hall".
2. **Given** a preset chosen, **When** the user changes any setting, **Then** the caption reads
   "Custom"; **When** the user undoes that change, **Then** it reads the preset's name again.
3. **Given** any effect, **Then** its presets list "Default" first, and choosing it equals
   "Reset to default" in the card's menu.

---

### User Story 9 - Fits every window, pointer, keyboard and screen reader (Priority: P3)

The rack and its cards work on a phone held upright or sideways, a tablet, an open foldable and
a resizable desktop window; with a finger, a mouse, a trackpad or the keyboard alone; and with a
screen reader, for which a curve is a set of named, adjustable values rather than a picture.

**Why this priority**: the constitution requires it of every screen (Principle IV); it is checked
after the behaviour exists.

**Independent Test**: capture the screenshot set of FR-070; operate one card of each effect with
the keyboard alone and with a mouse alone; read a rack of two effects with TalkBack and with
VoiceOver and change one handle with each.

**Acceptance Scenarios**:

1. **Given** a window 360 dp wide, **Then** the settings screen's "Effects" header, one open card
   with its whole curve and all its knobs, and the transport bar are usable with no clipped
   text, no overlap and nothing under a bar, at the default and at the largest font size.
2. **Given** a phone held sideways (shorter than 480 dp), **Then** the open card shows its curve
   beside its knobs and both fit above the transport bar.
3. **Given** a rack whose own area is 840 dp wide or more (the master effects screen in such a
   window; the inline form where Timeline's content beside the navigation is that wide),
   **Then** the cards stand in two columns, several open at once, as the tablet design shows.
4. **Given** a pointer, **Then** every knob, handle, switch, chip and menu button shows a hover
   state and a tooltip, the wheel over a knob or a handle changes it by one step, a secondary
   click on a card opens its menu at the pointer, and the plot shows the values under the
   pointer.
5. **Given** the keyboard alone, **Then** focus reaches the settings' own fields, the rack's
   switch, every card's switch, menu, handles and knobs, and "Add effect", in that order; the
   arrow keys move the focused handle or knob by one step and Home returns it to its default.
6. **Given** a screen reader, **When** focus is on the equaliser's third node, **Then** it is
   announced as an adjustable control with the track, the effect, the band and its value
   ("Track 1, Parametric EQ, band 3, 3.2 kilohertz, plus 4.2 decibels"), and the reader's adjust
   gestures change it step by step.
7. **Given** a window resized across 600 dp or 840 dp, a fold or a rotation while a card is open
   or a handle is being dragged, **Then** the rack keeps its open card, moving between the
   settings screen and the inline form where the width asks for it, and the drag continues or
   ends with its value kept, as FR-006 says.

---

### User Story 10 - Stays smooth and safe under load (Priority: P3)

A project with effects on every track still plays without crackle on the reference devices, the
curves still move at the display's rate while it plays, no setting can make the sound run away,
and when a slower device cannot keep up the app says so plainly instead of leaving the musician
to guess.

**Why this priority**: effects are the first feature whose cost grows with what the user adds;
the limits are checked by the performance journey after the behaviour above.

**Independent Test**: build the load project of SC-005 (eight tracks, 26 effects), play it for
ten minutes with a rack open while dragging handles; on the slowest available device add effects
until the sound breaks up and read the notice; run the automated random-settings test.

**Acceptance Scenarios**:

1. **Given** the load project playing on a reference device, **Then** no dropout is heard, the
   session reports zero underruns, and a handle drag on any card stays at the display's rate.
2. **Given** a device that cannot finish the sound in time, **When** the sound has broken up
   three times within ten seconds while any effect is on, **Then** a notice says that the device
   cannot keep up with all the effects and suggests switching some off; nothing is switched off
   by the app.
3. **Given** every setting of every effect at its most extreme, **Then** the output never
   exceeds full scale at the device, never grows without end, and returns to silence after the
   input stops.

---

### Edge Cases

- The project has no tracks: the master's rack is still opened from the mixer's master strip and
  is usable.
- The track whose settings are open is deleted, or its creation is undone: the settings close as
  feature 009 defines, the rack with them; undoing the deletion brings the track back with its
  rack.
- The inline form with several open cards is taller than the window: the track list scrolls; the
  toolbar, the ruler and the transport bar stay in place.
- The mixer sheet is open in a window of 840 dp or more when a track's effects are opened: the
  sheet closes, since the inline form and the sheet use the same area (FR-058).
- A rack holds eight effects: "Add effect" is unavailable and says why; presets, moves and
  removals still work.
- An effect is removed, switched off or moved while its reverb or echoes still ring: the change
  is a fade of at most 50 ms, never a cut that clicks.
- An effect is switched off and on again: it starts clean, without the ring it held before.
- A muted track, or one silenced by another track's solo: the rings and echoes of its effects are
  silenced with it by feature 009's fade.
- A track with no clips: its rack works and shapes the monitored input when the track is armed.
- Two equaliser nodes at the same place: the selected band's node is on top and takes the touch;
  with none selected, the nearest centre does.
- An equaliser node is dragged to an edge: it stops at 20 Hz, 20 kHz or ±18 dB while the finger
  moves on.
- A band's type changes from one with a gain to one without (Bell to Low cut): the gain is
  remembered and returns when the type has a gain again.
- Every band of an equaliser is off: the curve is the flat line and the sound is unchanged.
- A compressor's threshold at 0 dB or its ratio at 1:1: the curve lies on the diagonal and the
  meter rests at 0.
- A compressor's make-up lifts the curve above the plot: the curve stops at the plot's top edge;
  the track may clip the master, which the mixer's indicator shows (feature 012).
- Distortion with Drive or Mix at 0 %: the curve lies on the diagonal and the sound is unchanged.
- Reverb or delay with Mix at 0 %: the ring or the echoes are drawn at zero height and their
  handles stay reachable at the plot's floor.
- The project's tempo changes while a delay is in time with it: the echoes move to the new tempo
  without a click; the plot's beat lines stay where they are and the readout keeps its note value.
- A delay's time is dragged while its echoes sound: no click; the pitch of ringing echoes may
  slide for a moment.
- The project is paused under a ten-second reverb: silence within 10 ms, as feature 009 defines;
  play continues the ring from where it was; play after moving the playhead starts clean.
- Monitoring is on and the output becomes the built-in speaker: monitoring stops as feature 010
  defines; the effects change nothing about that rule.
- A call or another app takes the audio: playback stops as feature 009 defines; the racks are
  unchanged.
- A rack is open and the app goes to the background or the screen locks: playback continues
  with its effects (009 FR-008).
- The window is resized so that only one card may be open while several are: the card opened
  last stays open and the others collapse.
- Two knobs of one card are turned at once with two fingers: each follows its own finger, and
  what the two change while both are held is one undo step.
- An effect's switch is tapped ten times in a second: no click, and the final state is the one
  shown.
- Undo is pressed on Timeline and the step it undoes is a setting of an effect whose track's
  settings are closed (or on the settings screen and the step is a clip move): the step is undone
  and a short message names it (FR-015).
- A project saved by a later version carries an effect this version does not know: its card
  reads "Unavailable effect", the sound passes through it unchanged, it can be moved and removed
  but not edited, and the project keeps it when saved (FR-038).
- The largest font size: knob names and values stay whole; cards grow in height, never clip.
- A device with a 120 Hz display: drags and glides run at 120 Hz.

## Requirements *(mandatory)*

### Functional Requirements

**Where the effects live**

- **FR-001**: There MUST be no Effects destination: the navigation stays as feature 002 has it.
  A track's rack lives in that track's settings (FR-002) and the master's rack on the master
  effects screen (FR-004), the owner's decision of 2026-11-11 (Clarifications).
- **FR-002**: The "Effects" section of the track settings MUST hold the track's rack in place of
  feature 009's placeholder sentence (009 FR-041), after the track's own controls, in both forms
  of the settings (009 FR-042): on the settings screen in windows narrower than 840 dp, and
  inline beneath the track's header from 840 dp. The section MUST show its header (FR-003), the
  rack's cards in order (FR-016) and "Add effect" (FR-011).
- **FR-003**: The section's header MUST show the title "Effects", the rack's switch (FR-013)
  and, on the settings screen and the master effects screen, where Timeline's toolbar is not on
  show, Undo and Redo (FR-015).
- **FR-004**: The master's rack MUST live on the master effects screen: a screen over Timeline
  at every window width, titled "Master", that holds the same section (its header, the cards and
  "Add effect") and nothing else, and is opened by the "FX" button of the mixer's master strip
  (FR-059).
- **FR-005**: The master effects screen MUST follow every rule the earlier features give the
  track settings screen: Timeline's transport bar at its bottom with the same controls and
  behaviour (009 FR-004); playback neither interrupted nor questioned between it and Timeline,
  and questioned on leaving it for another destination (009 FR-008a); an armed track staying
  armed with its monitoring, and a running take continuing (010 FR-001, FR-022); pending edits
  saved on leaving (009 FR-046).
- **FR-006**: A window resized across 840 dp while a track's settings are open MUST move the rack
  between the two forms with them (009 FR-042) without losing an open card or a selected band. A
  drag in progress MUST never lose its value: where a change of size, a fold or a rotation leaves
  the dragged control in place (the same form, its card still open) the drag continues; where
  the control is replaced (the rack moves between the two forms, or its card collapses) the drag
  ends as if the finger had been lifted, and the value it had reached is kept, in the sound and
  on the card, as one undo step.
- **FR-007**: Which cards are open, the selected band of an equaliser and how far a rack is
  scrolled MUST be kept for each rack while the project is open and MUST NOT be part of the
  project. A track's settings opened through one of their doors open where FR-058 says;
  otherwise a rack is shown where it was last scrolled to (the master effects screen opened
  again; a track's settings screen returning from the inline form).
- **FR-008**: An empty rack MUST show one sentence inviting the user to add an effect, with "Add
  effect".

**Racks**

- **FR-009**: Every track and the master MUST each have one rack: an ordered list of at most
  eight effects, each of one of the five types of this feature. A type MAY appear in a rack more
  than once. A new track and a new project's master start with an empty rack.
- **FR-010**: A track's sound (its clips, and its monitored input, FR-054) MUST pass through the
  effects of its rack that are on, from the first card to the last, before the track's fader,
  pan, mute and solo. The sum of all tracks MUST pass through the master's rack the same way
  before the master volume. The metronome click and the count-in MUST NOT pass through any
  effect. The mixer's meters (feature 012) keep their places: a track's meter shows the track
  after its effects and fader, the master's meter the sum after the master's effects and volume.
- **FR-011**: "Add effect" MUST stand after the last card. It MUST open a list of the five
  effects, each with its glyph, its name and one line saying what it does in plain words
  (Distortion: "Adds grit and warmth"; Parametric EQ: "Boosts or cuts chosen pitches";
  Compressor: "Evens out loud and quiet"; Reverb: "Puts the sound in a room"; Delay: "Repeats
  the sound as echoes"). Choosing one MUST add that effect at the end of the rack, switched on,
  at its default settings, with its card open and in view. At eight effects "Add effect" MUST be
  unavailable and MUST say that a rack holds eight effects.
- **FR-012** (amended 2026-12-28, feature 015): Every card MUST have a menu with: Presets
  (FR-061), Move up, Move down, Reset to
  default (every setting of that effect at once) and Remove. Move up MUST be unavailable on the
  first card and Move down on the last. Remove MUST take effect at once, without a confirmation,
  and MUST show a short message with an Undo action. Since feature 015 (its FR-041, FR-061)
  "Reset to default" and a preset are changes by hand for the settings they change: where such
  settings have automation curves that are on, their automation is switched off in the same undo
  step with the curves kept, and a message names them, or their number when there are more than
  two, and offers "Turn on". Until then no setting could be automated.
- **FR-013**: Every card MUST have a switch that turns its effect on and off; an effect that is
  off passes the sound unchanged and keeps its settings. The rack's switch (FR-003) MUST turn
  the whole rack off and on without changing any effect's own switch: while the rack is off the
  sound passes unchanged, and switching it on restores exactly the effects that were on. A card
  whose effect does not sound (its own switch off, or the rack's) MUST be drawn dimmed, its
  curve included, and MUST stay fully editable.
- **FR-014**: Every change to a rack MUST be a project edit: it applies to the sound and the
  screen at once, is saved automatically (009 FR-046) and is one step of the project's undo
  history (009 FR-035): adding, removing or moving an effect; an effect's or the rack's switch;
  a character, type or mode choice; a preset; a reset; and each completed gesture on a knob or a
  handle (from touch to release, or one run of key or wheel steps on one control) as one step.
- **FR-015**: Undo and Redo MUST be available wherever a rack is edited: from Timeline's toolbar
  beside the inline form, from the section's header on the settings screen and the master effects
  screen (FR-003), and by the platform's shortcuts. They act on the project's one history, during
  playback as well. When Undo or Redo changes something that is not on show (a clip move undone
  on the settings screen, an effect's setting undone on Timeline while its track's settings are
  closed), a short message MUST name the step ("Undone: Drive, Track 1").

**Cards and controls**

- **FR-016**: An effect's card MUST show: a header with the effect's glyph, its name, a caption
  with its preset ("Default", a preset's name or "Custom", FR-062), its switch and its menu; the
  effect's curve in a plot (FR-022, FR-025, FR-029, FR-032, FR-035); its choices as chips where
  it has them (the distortion's character, the selected band's type, the delay's modes); and one
  knob for each continuous setting (FR-018).
- **FR-017**: A card MUST have two forms: open (everything of FR-016) and collapsed (one row: the
  glyph, the name, the caption, a small picture of the effect's current curve without handles,
  the switch and the menu). A tap on the header outside the switch and the menu MUST toggle the
  form. In a window narrower than 600 dp or shorter than 480 dp at most one card is open:
  opening one collapses the other (confirmed in the clarification session of 2026-11-11). In
  larger windows any number may be open. The forms are kept as FR-007 says.
- **FR-018** (amended 2026-12-28, feature 015): Every continuous setting MUST have a knob of the
  design system's knob part
  (feature 012's pan knob) with the setting's name and its value under it. A vertical drag turns
  it, the whole range in 200 dp of travel; a double tap returns it to its default; two knobs MAY
  be turned at once with two fingers. The knob's touch area MUST be at least 44 dp.
  Since feature 015 (its FR-008, FR-039) every knob also offers a menu, opened by a touch held
  still, by a secondary click and by the keyboard's menu key where the keyboard has one, with
  "Show automation", "Record moves" and, when the setting has an automation curve, "Turn
  automation off" or "Turn automation on" and "Clear automation"; and it shows the state of its
  setting's automation by a mark that differs in shape and not in colour alone: a filled dot
  beside the knob's name or value while the curve is on, a ring while the curve is off, and a
  ring in the record colour around the control while its moves are armed for recording. A knob
  whose setting has no curve and is not armed shows no mark and looks as it did, and no card
  changes its layout for a mark. While a setting follows its curve, its knob and the handle and
  the curve of its effect's plot show the curve's value at the playhead and move with it during
  playback (its FR-040); a turn of the knob or a drag of the plot's handle, while the setting's
  moves are not being recorded, is then a change by hand, which applies and stays and switches
  that setting's automation off with its curve kept (its FR-041). Until then no setting could be
  automated.
- **FR-019**: Frequencies and times MUST be set and drawn on proportional scales (equal travel
  for every doubling), so that low values are as settable as high ones. One step of a control
  (an arrow key, one wheel notch) MUST be 0.5 dB for decibel values, 1 % for percentages, one
  semitone for frequencies and one hundredth of the travel for times and ratios; one page (Page
  Up, Page Down) MUST be 6 dB, 10 %, one octave and one tenth of the travel. Values MUST read as
  "450 Hz" and "3.2 kHz", "12 ms" and "2.4 s", decibels as feature 009's gain readout
  ("+4.2dB", "−3.1dB"), ratios as "4:1" and "2.5:1", percentages as the master volume reads, all
  in tabular figures.
- **FR-020**: A one-finger drag that starts on a knob, a handle or a switch MUST act on that
  control and MUST NOT scroll the rack; one that starts anywhere else, the empty part of a plot
  included, MUST scroll the rack and MUST NOT change any setting.

**Distortion**

- **FR-021**: Distortion MUST have: a character, one of Tube (default), Tape and Clip, as chips;
  Drive, 0 to 100 %, default 35 %; Tone, 500 Hz to 20 kHz, default 8 kHz (at 20 kHz nothing is
  removed); Mix, 0 to 100 %, default 100 %; Output, −24 to +12 dB, default 0 dB.
- **FR-022**: Its plot MUST draw the sound going out against the sound coming in across the
  whole swing of the wave, with the straight diagonal ("unchanged") dashed behind the curve and
  a mark at the centre. The curve MUST show the character, Drive and Mix: rounded and lopsided
  for Tube, rounded and even for Tape, straight with flat tops and sharp corners for Clip; on
  the diagonal at Drive 0 % or Mix 0 %. One handle on the curve's upper shoulder MUST set Drive
  when dragged up and down.
- **FR-023**: At Drive 0 %, Tone 20 kHz and Output 0 dB the sound MUST be unchanged within
  0.1 dB. Turning Drive across its whole range at Output 0 dB MUST NOT change the level of a
  steady tone at −12 dB by more than 3 dB: Drive changes the character, Output the level.

**Parametric EQ**

- **FR-024**: The equaliser MUST have four bands, numbered 1 to 4, each with: its own switch; a
  type, one of Low cut, Low shelf, Bell, Notch, High shelf and High cut; a frequency, 20 Hz to
  20 kHz; a gain, −18 to +18 dB (Low shelf, Bell and High shelf only); a width, 0.3 to 12 where
  a higher figure is narrower, default 1 (Bell and Notch only); a slope, 12 or 24 dB per octave,
  default 12 (Low cut and High cut only). A new equaliser is flat: band 1 a Low shelf at 100 Hz,
  band 2 a Bell at 400 Hz, band 3 a Bell at 2.5 kHz, band 4 a High shelf at 8 kHz, every gain at
  0 dB, every band on.
- **FR-025**: Its plot MUST draw the level change against pitch from 20 Hz to 20 kHz (labels at
  20 Hz, 100 Hz, 1 kHz, 10 kHz and 20 kHz) and from −18 to +18 dB (lines at 0, ±6 and ±12 dB),
  as one curve: the combined effect of every band that is on, with the area between the curve
  and the 0 dB line tinted. Each band MUST have a numbered node on the plot at its frequency and
  gain (on the 0 dB line for a type without a gain); the node of a band that is off MUST be
  hollow.
- **FR-026**: One band MAY be selected, by a tap on its node or on its row. The selected band's
  node MUST show a readout beside it with its frequency and its gain or slope
  ("3.2 kHz · +4.2dB"); the type chips and the Frequency, Gain and Width knobs of the card MUST
  act on the selected band, and a knob the band's type does not use MUST be unavailable. Under
  the plot one row per band MUST show its number, its type and its values
  ("3 · Bell · 3.2 kHz · +4.2dB"), with the band's switch.
- **FR-027**: Dragging a node MUST set its band's frequency (sideways) and gain (up and down)
  together, within the plot. A two-finger pinch on the plot, or the wheel over a node, MUST set
  the selected band's width (Bell, Notch) or toggle its slope (cuts). A double tap on a node
  MUST return its gain to 0 dB.

**Compressor**

- **FR-028**: The compressor MUST have: Threshold, −60 to 0 dB, default −18 dB; Ratio, 1:1 to
  20:1, default 4:1; Attack, 0.1 to 200 ms, default 10 ms; Release, 10 ms to 2 s, default
  150 ms; Knee, 0 (a sharp corner) to 24 dB, default 6 dB; Make-up, 0 to +24 dB, default 0 dB.
  It MUST reduce the left and the right side by the same amount, so that the sound does not
  shift sideways.
- **FR-029**: Its plot MUST draw the level going out against the level coming in, both from −60
  to 0 dB, with the diagonal dashed behind the curve: along the diagonal up to the threshold,
  flatter above it by the ratio, the corner rounded across the knee, the whole curve lifted by
  the make-up. A handle on the curve at the threshold MUST set Threshold when dragged sideways;
  a handle at the curve's right end MUST set Ratio when dragged up and down. The ratio handle is
  offered while Threshold is at most −3 dB: nearer 0 dB the curve's right end no longer moves
  with the ratio, and the Ratio knob, which always works, is the control.
- **FR-030**: The card MUST show a gain-reduction meter: a bar from 0 to −24 dB with marks at 0,
  −3, −6, −12, −18 and −24 and the current reduction as a number, and, on the curve, a marker at
  the level of the sound coming in. Both MUST move with the sound at the display's rate and lag
  it by no more than 50 ms; when no sound passes, or the effect does not sound, the meter MUST
  rest at 0 and the marker MUST disappear. Both MUST be read along the same per-frame path as
  the mixer's meters (012 FR-015).

**Reverb**

- **FR-031**: The reverb MUST have: Decay (how long the ring lasts), 0.2 to 10 s, default 1.8 s;
  Pre-delay (the gap before the ring), 0 to 200 ms, default 20 ms; Damping (how much sooner the
  high pitches die), 0 to 100 %, default 40 %; Mix, 0 to 100 %, default 25 %. Its ring MUST be
  spread between left and right also on a track whose sound is in the middle.
- **FR-032**: Its plot MUST draw level against time: the plain sound as a bar at the left edge;
  the pre-delay as a gap closed by a dashed marker labelled with its time; the ring as a curve
  that starts at the marker at a height set by Mix and falls to silence where Decay ends; and a
  second, fainter curve for the high pitches that ends sooner as Damping grows and lies on the
  first at 0 %. The time scale MUST keep the end of every ring from 0.2 to 10 s inside the plot
  and a pre-delay of 20 ms visibly apart from the left edge. Handles: the ring's end (sideways,
  Decay), the marker (sideways, Pre-delay) and the ring's start (up and down, Mix).
- **FR-033**: A reverb that is switched on, or added, MUST start without any ring from before; a
  ring MUST always die away at the pace Decay sets.

**Delay**

- **FR-034**: The delay MUST have: a time that is either in time with the project (a chip "Sync",
  on by default) or free. In time, the time is a note value, one of 1/2, 1/4, 1/8 and 1/16 and
  the dotted and triplet forms of 1/4, 1/8 and 1/16, default 1/4, and follows the project's
  tempo over its whole range (40 to 240 BPM); free, it is 1 to 2000 ms, default 350 ms.
  Switching Sync on MUST take the note value nearest to the current time, switching it off MUST
  keep the current time (at most 2000 ms).
  Further: Feedback (how much of each echo feeds the next), 0 to 95 %, default 35 %; Damping
  (how much duller each echo is), 0 to 100 %, default 30 %; a chip "Ping-pong" (the echoes
  alternate left and right), off by default; Mix, 0 to 100 %, default 30 %.
- **FR-035**: Its plot MUST draw level against time: the plain sound as a bar at the left edge
  and each echo as a bar at its time, each lower than the one before by the feedback, with one
  smooth curve through the tops of the bars, for the first six echoes or until they fall below
  the plot's floor. In time with the
  project the plot MUST carry lines on the project's beats and label them in beats; free, in
  seconds. With Ping-pong the bars MUST alternate above and below a middle line marked L and R.
  Handles: the first echo's top (sideways, the time, moving from note value to note value when
  in time; up and down, Mix) and the second echo's top (up and down, Feedback).
- **FR-036**: A change of the project's tempo while a delay is in time with it, and a change of a
  delay's time while its echoes sound, MUST move the echoes without a click. The echoes MUST
  always die away: no setting lets them grow.

**Truth and tolerance of unknown effects**

- **FR-037**: A curve MUST be the sound, not a decoration: what each plot draws MUST agree with
  what the effect does to a test signal within the tolerances of SC-003, at every setting.
- **FR-038**: A project that carries an effect of a type this version does not know MUST open:
  the effect's card MUST read "Unavailable effect", the sound MUST pass through it unchanged, it
  MAY be moved and removed, and the project MUST keep it unchanged when saved.

**The curve toolkit**

- **FR-039** (amended 2026-12-28, feature 015): Curves MUST be made, measured, changed and drawn
  by one self-contained toolkit that
  knows points, handles and curves and nothing about sound, effects or projects. Every curve,
  handle, reference line and small curve picture of this feature MUST be drawn through it, and it
  MUST be usable by a later feature (automation lanes) without change to what it offers.
  Since feature 015 (its FR-015) automation lanes are that later feature: everything a lane
  draws and everything it measures (the curve, the points, the bend handles, the reference
  lines, the curve that grows during a recording, the point nearest a touch, the value at a
  place, the split of a stretch) is made through the toolkit, and an ability the lanes need and
  the toolkit lacks is added to the toolkit under the same rules, never built beside it.
- **FR-040** (amended 2026-12-28, feature 015): The toolkit MUST be able to: (a) build a curve
  from straight, quadratic and cubic
  Bézier segments joined end to end, each join smooth or a corner as asked; (b) build a smooth
  curve that passes exactly through a given row of points, in a form that never bulges past its
  points when asked (a falling row stays falling); (c) give the point at any fraction of a
  segment and, for a curve that runs from left to right, its height at any horizontal position;
  (d) split a curve at any point into two parts that together are the same shape, and give the
  part between any two positions; (e) give a curve's bounding box and its direction at any
  point; (f) find the point of a curve nearest to a given position, and its distance, for
  touches; (g) turn a curve into straight pieces that never leave the true curve by more than a
  tolerance the caller states, for drawing at any size; (h) give the curve between two curves
  for any progress from 0 to 1, also when the two differ in the number or kind of their
  segments; (i) move a point or a handle under limits the caller states (inside a rectangle,
  left-to-right order kept, one axis only, snapping to given values) and move a point lying on
  the curve so that the curve passes under the finger. Since feature 015 (its FR-015) these
  abilities serve the automation lanes as well: a bent stretch of a lane stays between its two
  points' values and never turns back, as (b) provides (its FR-027), and a recorded pass that
  cuts through a bent stretch leaves the remaining parts their shape through the exact split of
  (d) (its FR-034).
- **FR-041** (amended 2026-12-28, feature 015): The toolkit MUST be exact where the mathematics
  is exact and bounded where it is
  not: a quarter circle built from one cubic segment stays within 0.03 % of its radius; a curve
  split anywhere and joined again, a curve through given points, and a height read at a position
  agree with the original within one ten-thousandth of the curve's size; straight pieces never
  exceed the stated tolerance; the curve between two curves equals the first at 0 and the second
  at 1 exactly and changes without a jump in between. The same points MUST give the same curve
  on both platforms within the same ten-thousandth. Since feature 015 (its FR-015, SC-014) what
  that feature adds to the toolkit for its automation lanes keeps these figures, and the
  toolkit's own tests still pass with them on both platforms.
- **FR-042**: A developer-only gallery, reached as the design-token preview is (002 FR-022) and
  absent from release builds, MUST show the toolkit without any effect or sound: a free curve
  whose points and handles are dragged, with its bounding box, its nearest point to the touch and
  its straight pieces at a chosen tolerance; the five effect shapes driven by plain sliders; and
  a glide between two shapes driven by a progress slider.

**Motion**

- **FR-043**: While a handle or a knob is dragged, the curve, the handle, the knob and the
  readout MUST show the value of the frame's own touch position: the picture never trails the
  finger by more than one frame and is never eased behind it.
- **FR-044**: When a setting jumps (a character, type or mode chip, a preset, a reset, a double
  tap, Undo or Redo, a key's page step), the curve MUST glide from the old shape to the new one
  over the design system's standard transition time (the token of 002 FR-008), every frame a
  smooth curve between the two. A new jump during a glide MUST continue from the shape then on
  screen, never restart from an old one. Single key and wheel steps follow at once.
- **FR-045**: A card that opens or is added MUST draw its curve in from the plain shape (the
  flat line, the diagonal, no ring, no echoes) to the set one over the same time; opening,
  collapsing, adding, removing and moving cards MUST be animated moves of the cards, not jumps.
- **FR-046**: A handle that is pressed, dragged or focused MUST be marked (larger, with the
  design system's glow) and MUST show its value in a readout beside it for as long; under a
  hovering pointer the plot MUST show the values at the pointer (pitch and level change; level
  in and out; time and level).
- **FR-047**: The sound MUST never wait for the picture: a change is heard within the times of
  FR-050 and FR-051 whether or not a glide is running.
- **FR-048**: Under the platform's reduce-motion setting, the glides of FR-044, the draw-in and
  the card moves of FR-045 and the glow MUST be replaced by the new state shown at once; drags,
  the gain-reduction meter and the level marker are information and MUST keep moving (as 009
  FR-060 rules for the playhead).
- **FR-049**: Every drag and every glide MUST run at the display's rate on the reference devices
  (SC-004), with the project playing, and MUST NOT disturb playback.

**What the user hears**

- **FR-050**: A change of any continuous setting MUST reach the sound within 20 ms and MUST be
  smoothed so that no click, step or zipper noise is heard at any speed of movement.
- **FR-051**: Adding, removing and moving an effect, an effect's and a rack's switch, a
  character, type or mode choice, a preset and a reset MUST take effect within 50 ms, as a
  change without a click, a gap or a burst, and MUST NOT interrupt playback or a monitored
  input.
- **FR-052**: Effects MUST NOT delay the sound by an amount a listener can hear as lateness. An
  equaliser, a compressor, a reverb and a delay MUST add none (a delay's echoes are its
  purpose). A distortion that is on MAY delay its track by at most 0.25 ms, which the other
  tracks are not delayed to match; several distortions in one rack add theirs together (at most
  2 ms with eight). A track that carries one of each effect therefore stays within 1 ms of a
  track without (SC-006), and feature 010's monitoring delay holds with effects on the armed
  track and on the master.
- **FR-053**: Pause MUST silence the output within 10 ms as feature 009 defines (FR-005 there),
  rings and echoes included (confirmed in the clarification session of 2026-11-11). Play from
  the same position MUST continue them as if there had been no pause; play after the playhead
  was moved while paused MUST start without anything from the earlier position. A jump of the
  playhead during playback lets rings and echoes die away over the new position. Past the end of
  the last clip they ring out as playback continues.
- **FR-054**: The monitored input of an armed track (010 FR-016) MUST pass through that track's
  rack, then its fader, pan, mute and solo, then the master's rack and volume, as its clips do,
  whether the transport is stopped, playing or recording. A take MUST hold the input alone,
  without any effect.
- **FR-055**: Whatever the settings, the output MUST NOT exceed full scale at the device, MUST
  NOT grow without end and MUST NOT carry a value that is not a number; with silence coming in,
  every effect's output MUST be exact silence once its ring or its echoes have ended.
- **FR-056**: The reference devices MUST play the load project of SC-005 without a dropout. A
  rack that is off, or whose effects are all off, MUST NOT raise the peak callback load by more
  than one percentage point over the same project without that rack. When the sound has broken
  up because the device could not finish it in time at least three times within ten seconds
  while any effect is on, a notice MUST say once per opened project that the device cannot keep
  up with all the effects and that switching some off stops the crackling. The app MUST NOT
  switch off, remove or simplify an effect by itself.

**Reaching the effects**

- **FR-057**: A track's menu (009 FR-026) MUST gain "Effects" after "Track settings"; it opens
  that track's settings in the form the window asks for (FR-002) and reads "Effects · N" when
  the rack holds N effects. On Timeline the key "E" MUST do the same for the selected track.
- **FR-058**: Opened through "Effects" or "E", the settings MUST show the "Effects" section's
  header at the top of what is visible (the settings screen scrolled to it; the inline form
  scrolled into the track list's view); opened through "Track settings" or the header's chevron
  they open at their top as feature 009 defines. When the inline form opens while the mixer
  sheet is open, the sheet MUST close: both use the lanes' area.
- **FR-059**: The mixer's master strip MUST carry an "FX" button, in every form of the strip,
  that opens the master effects screen (FR-004). It MUST show the number of effects in the
  master's rack when the rack is not empty and be lit when at least one of them sounds. From the
  mixer's own window (012 FR-021a) it MUST bring the main window to the front on that screen.
  The track strips are unchanged.
- **FR-060**: The system Back action MUST return from the master effects screen to Timeline, and
  from the track settings screen as feature 009 defines, with Timeline's scroll, zoom and open
  mixer as they were.

**Presets**

- **FR-061** (amended 2026-12-28, feature 015): Every effect MUST offer these built-in presets,
  "Default" first. Distortion: Warm
  Tube, Tape Glue, Crunch, Hard Clip. Parametric EQ: Vocal Presence, Guitar Cut, Bass Boost,
  Low Cut, Air. Compressor: Gentle Glue, Vocal Leveller, Punchy, Limit Peaks. Reverb: Small
  Room, Plate, Large Hall, Dreamy Space. Delay: Slapback, Quarter Echo, Dotted Eighth,
  Ping-Pong. Every preset MUST differ from Default visibly on the curve and audibly; the plan
  records each preset's values. Presets are built in and fixed: the user's own presets and
  whole-rack presets are not part of this feature (confirmed in the clarification session of
  2026-11-11). Since feature 015 (its FR-041, FR-061) choosing a preset is a change by hand for
  the settings it changes: where such settings have automation curves that are on, their
  automation is switched off in the same undo step with the curves kept, and a message names
  them, or their number when there are more than two, and offers "Turn on". A preset never
  carries or changes a curve.
- **FR-062**: Choosing a preset MUST set every setting of that effect in one undo step, keep the
  effect's switch as it is, and move the curve as FR-044 says. The card's caption MUST read the
  name of the preset whose values the effect holds, "Default" for a new or reset effect, and
  "Custom" otherwise.

**Layout, input and accessibility**

- **FR-063**: Where the rack's own area is narrower than 840 dp the cards MUST stand in one
  column, and from 840 dp in two columns as the tablet design shows; the settings screen and the
  master effects screen have the window's width, the inline form the width of the lanes' area
  (Timeline's content beside the navigation less the column of track headers, since 2026-12-03;
  009 FR-042). An open card's plot MUST be as wide as the card and
  at least 120 dp tall; in a window shorter than 480 dp the open card MUST place its plot beside
  its knobs so that both fit between the screen's header and the transport bar. At 360 dp of
  width the section's header, one open card of any effect and the transport bar MUST be whole.
  Nothing MUST overlap, clip or sit under a system bar at any supported size, the largest font
  size included. A change of window size, a fold or a rotation MUST keep the open cards (within
  FR-017) and MUST treat a drag in progress as FR-006 says.
- **FR-064**: Every knob, handle, switch, chip, menu button and "Add effect" MUST
  measure at least 44 dp, show a hover state under a pointer and a visible focus indicator, and
  icon-only controls a tooltip. The wheel over a knob or a handle MUST change it by one step
  (011 FR-014); a secondary click on a card MUST open its menu at the pointer (011 FR-012).
- **FR-065**: Keyboard: focus MUST traverse the settings' own fields as feature 009 defines, then
  the rack's switch, Undo and Redo where shown, then each card's switch, menu, handles, chips
  and knobs, then "Add effect"; the arrow keys MUST move a focused knob by one step and a
  focused handle by one step along each of its directions, Page Up and Page Down by one page,
  and Home MUST return it to its default; Escape closes an open list or menu (011 FR-020). The
  shortcut sheet (011 FR-022) MUST list "E" and the knob and handle keys under Timeline.
- **FR-066**: Every knob and handle MUST be an adjustable control for screen readers, announced
  with the track or "Master", the effect, the setting (and the band) and its value, each step
  announced; every plot MUST carry a description of the effect's settings in words; switches
  MUST announce the effect or the rack and its state; the gain-reduction meter MUST give its
  value on request; a card's header MUST be a heading; every control MUST carry a stable
  identifier for tests and the journey drivers.
- **FR-067**: All colours, type styles, spacing, radii and icons MUST come from the shared design
  system: curves and nodes in the roles `DESIGN.md` gives to control curves, reference lines and
  plot grids in its grid tints, live numbers in tabular figures; the new glyphs (the five
  effects, the card menu) MUST be added through its existing mechanism.

**The project document**

- **FR-068**: The project document (009 FR-049) MUST carry, for every track and for the master,
  the rack: its switch, and its effects in order, each with a stable identifier, its type, its
  switch and every setting; a delay in time with the project stores its time as a note value. A
  document written before this feature MUST open with empty racks; the format's version and its
  migration follow 009 FR-046; nothing of FR-007 (the open cards, the selected band, the scroll)
  is in the document. The same document MUST sound the same on both platforms.

**Quality and scope**

- **FR-069**: Automated tests MUST cover, without a device: every rack edit and its undo and
  redo, the limit of eight, and the document's round trip, an unknown effect included; the
  toolkit's figures of FR-041 and each ability of FR-040; each effect's curve against the
  effect's own sound rendered without a device (SC-003); the smoothing, the click-free changes,
  the timing, the pause and jump rules, the silence and the bounds of FR-050 to FR-055 on
  rendered sound, including ten thousand random setting changes; and, on screens, the cards, the
  handles, the keyboard, the reduce-motion behaviour and the two forms of the settings. The
  loudspeaker-and-microphone measures of SC-002 and SC-006 are made on devices.
- **FR-070**: The feature MUST deliver screenshots, on Android and on the iOS simulator, of:
  each of the five cards open on the track settings screen at 360 dp; a rack with one card open
  and four collapsed; the list of FR-011; the master effects screen; a phone held sideways; the
  inline form on a tablet with its two columns; a foldable; a desktop window; the mixer with the
  master strip's "FX" button; the developer gallery; and one card at the largest font size. The
  plan syncs the designed states, the delay card among them, to the Tembra Audio Stitch project
  and adds the effects components to `DESIGN.md`, as the earlier features did.
- **FR-071**: The effects' sound processing MUST be the project's own work or carry a permissive
  licence recorded in the licence inventory (constitution, Principle VI).
- **FR-072** (amended 2026-12-28, feature 015): This feature MUST NOT include: an Effects
  destination or any change to the
  navigation; automation of any setting (the next feature); sends, returns, groups or buses;
  side-chain inputs; plugins of other makers; whole-rack presets, user-saved presets, A/B
  states, copying effects between racks, or reordering by drag; further effect types (a limiter,
  a noise gate, chorus, flanger, pitch, amplifier models, noise); effects on single clips;
  rendering effects into audio files (export); effects on
  the Tuner, the standalone Metronome or the click; recording with effects in the take; the Pads
  destination; any change to the mixer beyond the master strip's "FX" button, to the track
  headers, or to Timeline beyond the menu entry, the key and the settings' "Effects" section.
  (A live spectrum behind the equaliser stood in this list until 2026-11-24, when the owner
  asked for it: FR-073.) Since feature 015 (its FR-002) the exclusion of "automation of any
  setting" has ended for every setting that FR-018 gives a knob: each can carry an automation
  curve. An effect's switches and choices are not automated (its FR-003), and the racks, the
  mixer, the track headers and Timeline change by no more than its FR-065 allows.

**The playing sound on the plots** (added 2026-11-24 at the owner's request, Clarifications)

- **FR-073**: While sound passes an open equaliser (the project plays, or the armed track's
  input is monitored), its plot MUST show, behind the curve and on the plot's own pitch axis
  from 20 Hz to 20 kHz, the spectrum of that sound as a faint filled shape: the sound as it
  leaves the equaliser, so that a boost or a cut is seen on it as it is heard. The shape MUST
  rise with the sound at once and fall back smoothly, MUST have a level scale of its own (it is
  not read against the plot's ±18 dB lines), and MUST sink away when the sound stops. It MUST
  be drawn through the curve toolkit (FR-039). An equaliser on the master shows the whole mix.
- **FR-074**: The compressor's plot MUST show the level of the sound coming in along its input
  axis: a bar from the left edge to the current level, with a mark that holds the highest
  recent level for about two seconds, beside the marker on the curve and the gain-reduction
  meter of FR-030, so that the threshold can be set against the music. A spectrum is not shown
  on a compressor: it acts on level, not on pitch.
- **FR-075**: The distortion's plot MUST light the part of its curve that the wave reaches:
  from the centre mark outward on both sides to the sound's recent peak, so that it is seen at
  a glance whether the sound reaches the bend. The reverb's and the delay's plots show no live
  sound: they are pictures of time, not of what comes in.
- **FR-076**: The pictures of FR-073 to FR-075 are information, as the meter of FR-030 is: they
  MUST be read along the same per-frame path (012 FR-015), MUST keep moving under the
  platform's reduce-motion setting (FR-048), MUST NOT be saved, and MUST NOT disturb playback:
  the audio callback only hands the sound over, and the spectrum is worked out off the
  callback, at most thirty times a second. A card that does not sound, or is collapsed, costs
  nothing.

### Performance instrumentation declared by this feature

- Journeys added: one new journey, `effects`, on both platforms: open Projects, open the demo
  project from its card, play, choose "Effects" in the first track's menu, add a Distortion,
  turn Drive up and back over two seconds, tap Clip and Tube, add a Parametric EQ, drag its
  third node in a loop for two seconds, add a Compressor, drag its threshold handle down and
  back, add a Reverb, drag the ring's end out and back, add a Delay, drag its first echo across
  three note values, move the Delay up and down again, switch each effect off and on, switch the
  rack off and on, go back, open
  the mixer, tap "FX" on the master strip, add a Compressor, go back, close the mixer, undo
  until the project is as it was, pause and skip to the start. A second phase, `effects-load`,
  opens the load project of SC-005 and plays it for thirty seconds with a rack open while one
  handle is dragged. The `stress`, `timeline` and `mixer` journeys are not changed, so their
  histories stay comparable.
- Sections added to the catalogue: rack open (the menu choice to the first frame with the rack
  drawn, on the settings screen and in the inline form), master rack open (the "FX" press to
  the same frame), effect add (the choice to the card's first complete frame), curve drag (the
  per-frame cost of a handle drag), knob drag (the per-frame cost of a knob drag with the curve
  following), curve glide (the per-frame cost of a glide), card move, setting apply (the cost of
  handing one changed setting to the sound, measured in the device sessions on the side that
  asks for it), and, for the engine's own test target rather than the device sessions, rack
  process (one block through a rack of the five effects).
- Counters added: broken output (blocks in which a value that is not a number had to be
  replaced, FR-055; expected zero) and overload notices shown, beside feature 009's underruns
  and starvation, feature 012's master clips and the peak callback load, which is read during
  both phases from the existing counters.
- Anchors: the track menu's "Effects", the master strip's "FX" button, the section's header, the
  rack's switch, Undo and Redo, "Add effect" and each entry of its list, and on every card its
  switch, menu and menu entries, plot, every handle, every knob, every chip and every band row
  carry stable identifiers.
- Baseline profile: Timeline is a primary destination and this feature adds main interactions to
  it, so the Android baseline profile MUST be regenerated and committed in this feature (feature
  008's rule).
- After the merge the feature MUST be measured with a labelled session on every available
  device and simulator; the report is pull-request evidence. The startup family MUST NOT regress
  by more than the gate, the curve drag, knob drag and curve glide sections MUST stay within one
  frame on the reference devices, and the counters MUST read zero underruns and zero broken
  output there.

### Key Entities

- **Rack**: the ordered effects of one track or of the master, at most eight, with its own
  switch; part of the project.
- **Effect**: one entry of a rack: its type, its switch, its settings and a stable identifier.
- **Effect Type**: Distortion, Parametric EQ, Compressor, Reverb or Delay: a name, a glyph, a
  set of settings with ranges and defaults, a curve, its handles and its presets.
- **Setting**: one value of an effect: continuous (with a range, a default, a scale and a step)
  or a choice (a character, a type, a mode, a note value).
- **Band**: one of an equaliser's four: switch, type, frequency, gain, width, slope.
- **Preset**: a named set of values for every setting of one effect type; built in, never
  edited.
- **Curve**: a row of straight, quadratic and cubic segments with points and handles, as the
  toolkit holds it; it has no knowledge of what it stands for.
- **Effect Curve**: the curve an effect type derives from its settings, with the handles that
  map back to settings; derived, never saved.
- **Gain Reduction and Input Level**: the compressor's live readings; telemetry, never saved.
- **Effects View State**: for each rack, the open cards, the selected band, how far it is
  scrolled, a drag or a glide in progress; held while the project is open, never part of the
  project.
- **Track** and **Master** (features 009 and 012): each gains a rack; nothing else changes.
- **Edit History** (feature 009): each edit of FR-014 is one snapshot.
- **Project Document** (feature 009): carries every rack; documents without racks read as empty
  racks; unknown effect types are kept.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: A user who has never seen the app adds an effect to a track and changes one of its
  settings within 60 seconds on a phone, without instructions, and can say from the curve alone
  whether the effect is doing much or little (observed with five users; four of five succeed).
- **SC-002**: A change of any continuous setting is heard within 20 ms, and a switch, an added,
  removed or moved effect, a choice or a preset within 50 ms; no click, step, zipper noise or gap
  is heard or found on recordings of a one-second sweep of every setting across its range and of
  every such change during playback.
- **SC-003**: The curves are true. Equaliser: the drawn curve is within 0.5 dB of the measured
  response from 20 Hz to 20 kHz. Compressor: the drawn curve is within 0.5 dB of the measured
  steady level for inputs from −60 to 0 dB. Distortion: the drawn curve is within 2 % of full
  scale of the measured output for a slow ramp, with Tone at 20 kHz. Reverb: the measured time
  for the ring to fall by 60 dB is within 15 % of Decay, and the ring starts within 2 ms of
  Pre-delay. Delay: the echoes are within 1 ms of their time (of the note value at the project's
  tempo when in time), and each is lower than the one before by the feedback within 0.5 dB at
  Damping 0 %.
- **SC-004**: With the project playing, a drag of any handle or knob and every glide stay within
  the performance gate and within one frame of the display (16.7 ms at 60 Hz, 8.3 ms at 120 Hz)
  on the reference devices; a jump's glide ends within one frame of the standard transition
  time; under reduce motion a jump is complete on the next frame.
- **SC-005**: The load project (eight tracks each playing a clip, with an equaliser, a
  compressor and one of reverb, delay or distortion on every track and an equaliser and a
  compressor on the master: 26 effects) plays for ten minutes on both reference devices with
  a rack open, with zero underruns, zero starvation, no audible dropout and a peak callback
  load below 70 %.
- **SC-006**: A click on a track that carries one of each of the five effects, set to pass the
  sound unchanged, arrives within 1 ms of the same click on a track without effects (FR-052
  bounds a rack of several distortions), and the delay from the input to the
  headphones with effects on the armed track and on the master stays below 30 ms on the
  reference devices.
- **SC-007**: Every rack edit survives undo, redo, save and reopen: a project with effects,
  saved and reopened, on the same or the other platform, plays identically (the same recording
  within 0.1 dB), and 200 randomised edits followed by as many undos return the project to its
  first state exactly (an automated test).
- **SC-008**: In ten thousand random setting changes on rendered sound, the output never
  exceeds full scale at the device and never carries a value that is not a number; one second
  after the longest ring has ended on silent input the output is exact silence.
- **SC-009**: The curve toolkit passes its own tests with the figures of FR-041 on both
  platforms, and a review of the feature finds no curve, handle or reference line drawn by any
  other means.
- **SC-010**: The screenshot set of FR-070 shows no clipped text, no overlap and no control
  under a bar at 360 dp, sideways, on the tablet, the foldable and the desktop window, at the
  default and the largest font size.
- **SC-011**: Every control of a rack is reachable and operable with the keyboard alone and
  with a pointer alone, and every knob, handle and switch is announced with its target, effect,
  setting and value by TalkBack and VoiceOver.
- **SC-012**: A rack shown on the settings screen and in the inline form, the count in its
  track's menu entry, and for the master the "FX" button's count and light, never disagree with
  the project in 200 randomised edits (an automated test).

## Assumptions

- **Effects on tracks and on the master are what DAWs do**, as the owner supposed (the answer
  and its evidence are in "The owner's question" above). A shared send effect is the usual third
  place and is left to a later feature: an effect per track covers the owner's request, and
  sends bring buses and a second kind of strip into the mixer.
- **Effects without automation** (confirmed in the clarification session of 2026-11-11). The
  constitution names the step "effects and automation"; the owner describes effects. Automation
  follows as the next feature and reuses the settings and the curve toolkit of this one ("Where
  this feature sits in the build order").
- **"Etc." means the five named effects now.** The rack, the list of FR-011 and the project
  document accept further types later without change (FR-038); a master limiter is the likeliest
  next one, since the research places one after the master fader (DAW internals brief, diagram
  B) and feature 012 left it out.
- **The first article has no curve material** ("The two articles"); the primer is the only source
  for the toolkit's abilities.
- **Bézier curves draw every curve, and the curves are true.** Where the mathematics is itself a
  Bézier shape (the compressor's rounded knee is a quadratic segment) the curve is exact; where
  it is not (an equaliser's response, an exponential ring) the toolkit's smooth curve through
  measured points draws it within the tolerances of SC-003. How each effect derives its points
  is the plan's.
- **Effects live with their track** (the owner's decision of 2026-11-11): in the track's
  settings, where feature 009 left their place and where the owner's original mockup shows them,
  and for the master on a screen opened from the mixer. There is no Effects destination and the
  navigation is unchanged; the constitution is corrected by the amendment named in "Where this
  feature sits in the build order". Pads is untouched.
- **No mark for effects on the track header or the track strips.** Their layouts are full
  (features 010 and 012); the track menu's entry shows the count (FR-057), and a design
  iteration can add a mark later.
- **One card open at a time on phones** departs from the phone screen, which shows four open
  cards; the owner confirmed it on 2026-11-11 (Clarifications, FR-017).
- **A knob for every setting** departs from the phone screen's three kinds of control; the
  reason is in the design table. The owner asked for the design as inspiration; a design
  iteration after the first build can revisit it.
- **Four equaliser bands**, as the design shows, each of any type. Two equalisers may be put in
  one rack when four bands are not enough.
- **Eight effects per rack** is a round limit above any chain a phone screen can hold in view;
  the research sets none.
- **Recording needs no new rule.** The track settings already keep the arm, the monitoring and a
  running take (feature 010), so a tone can be set, and a take made, with the rack in view; the
  master effects screen follows the same rules (FR-005).
- **Pause silences rings and echoes** with everything else (FR-053; confirmed in the
  clarification session of 2026-11-11). Many desktop DAWs let them ring on after stop; on a
  phone a pause that keeps sounding reads as a fault, and feature 009 already promises silence
  within 10 ms.
- **The take is plain** (FR-054): effects are applied on playback, so nothing recorded is lost
  to a setting chosen in the moment.
- **The master volume stays a percentage after the master's effects** (features 009 and 012).
- **The demo project ships without effects**, so the journeys of earlier features keep their
  histories; the `effects` journey adds its own.
- **Built-in presets only** (FR-061; confirmed in the clarification session of 2026-11-11):
  their names are fixed here, their values by the plan with the owner's ear.
- **Reference devices, the performance gate, the frame and audio counters** are those of
  features 007 to 009.
- **Dark theme only, English only, left-to-right**, as in the earlier features.
- **Branch.** `013-track-effects` was created from `main` at `dd057318` by the spec-kit git
  extension on 2026-11-11; no other feature is in progress beside it.
