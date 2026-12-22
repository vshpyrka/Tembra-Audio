# Feature Specification: Automation

**Feature Branch**: `015-automation`

**Created**: 2026-12-22

**Status**: Draft

**Input**: User description: "I would like you to create a separate worktree from the current
branch, the current branch works on drum sequencer, and I don't want to touch it. I want you to
write a specification for the automation feature that is described in the constitution file.
Follow the best practices, compare how other apps work and what they do for automation. Make sure
that you do that mobile friendly so it should be easy to use and not overwhelming."

## What the design and the sources show *(evidence for every decision below)*

Reviewed on 2026-12-22:

- **The constitution** (v1.6.1). Automation is the step after the drum sequencer: the feature
  "which records and plays changes of the settings the effects introduce and draws its lanes with
  the same curve toolkit" (Development Workflow, the amendment of 2026-11-11), and automation
  points are stored in beats (Principle V).
- **The project's research.** The DAW internals brief (`docs/research/daw-internals.md` §3, §4.2,
  §7 and §8.3): a lane is a row of points (a position, a value) with a shape for each stretch
  between two points, kept in musical time, played at its exact place and passed through a short
  smoothing so that nothing clicks. The research report (`docs/DAW-App-Research-Report.md` §6,
  step 5) and the competitor analysis (`docs/reports/competitor-native-audio-analysis.md`), which
  found "full parameter automation" in two of the three apps it took apart.
- **The designs.** The owner's four original mockups in `design/mockups/`;
  `04-tablet-landscape-automation-effects` is the only picture of automation the project has. The
  Tembra Audio Stitch project (`16693028110420337061`) was listed live on 2026-12-22: none of its
  38 screens shows automation. Its two Timeline screens (v5) were brought in line with the app by
  the earlier features and no longer carry the "automation sub-lane" that `design/stitch/README.md`
  still describes for the first export. `design/stitch/DESIGN.md` ("Effects: racks, cards, plots,
  handles, knobs and the reduction meter") gives the look of a curve, a handle and its readout.
- **What the earlier features left to this one.** Specs 009 (FR-064), 012 (FR-033), 013 (FR-072)
  and 014 (FR-075) each exclude automation and name this feature; 013 built the curve toolkit
  "usable by a later feature (automation lanes) without change to what it offers" (its FR-039).
- **Research of 2026-12-22** into how other apps automate, on phones first: four touch DAWs, eleven
  further mobile and browser apps, eight desktop DAWs, and the published guidance on touch
  targets and on dragging small things with a finger. The facts in the second table come from the
  makers' own guides unless marked as a user's report; the sources and what could not be verified
  are listed under the table.

### The original mockup

| Element | Where it appears | Verdict |
|---|---|---|
| A track ("Track 1") opened into a tall area under its clips, with a curve across it and the playhead line running through | Mockup 04 | **Kept** as the track's automation lane (FR-004), on the timeline's own time scale, with the playhead through it. By the owner's decision of 2026-12-22 (Clarifications) it is drawn **over the track's own row of clips**, which grows taller and shows the clips dimmed behind the curve, and not in a second row beneath them: a second row leaves one track in view on a phone, and the waveform behind the curve is what a fade is lined up with. The area beneath a track is where its settings and its rack open since features 009 and 013 |
| A curve of straight stretches through round lavender points, with the area under it faintly tinted | Mockup 04; `DESIGN.md`, the plot and the handle | **Kept** (FR-014). A stretch can also be bent (FR-027) |
| A dark floating card beside a point: "Speed 257hz · Time 12 · Ease 0.01,1.1 · Blend 0.7" | Mockup 04 | **Kept** as the readout beside a point that is pressed or selected (FR-023): the setting's value in its own unit and the point's bar and beat. "Ease" is kept as the bend of a stretch. "Speed" and "Blend" are not settings of the app |
| Vertical lines on the beats, horizontal lines with the numbers 20 to 60 at the right edge | Mockup 04 | The grid is **kept** as the timeline's own grid. The numbers are **not followed**: a lane is labelled in the setting's own unit ("0dB", "C", "3.2 kHz"), because an abstract scale is one of the things users of other apps complain about (second table) |
| Chips "Delay 017", "Reverb 101", "Bass 033", "Distortion 003", "Noise 022" at the lane's left | Mockup 04 | **Kept** as the lane's picker of what it shows: Volume, Pan and the settings of the track's effects (FR-012). Feature 013 turned the chips themselves into the rack's cards |
| Track header glyphs (a speaker, a lock, sliders) | Mockup 04 | **Not followed**: the headers are as features 009, 010 and 014 built them |
| Automation on a phone | No mockup, no Stitch screen | **Designed here** (FR-004, FR-005, FR-053; User Story 3) |
| Recording the moves of a control, a mark on a control that is automated, the master's automation | No mockup, no Stitch screen | **Designed here** (FR-031 to FR-038, FR-039, FR-006) |
| Any motion | No screen | **Designed here** (FR-040, FR-057) |

### What other apps do

| Convention | Who does it | Decision here |
|---|---|---|
| **What can be automated.** GarageBand automates a track's volume and nothing else; its users call that "woefully lacking" and fake pan with two copies of a track. BandLab's phone app offers volume, pan and the settings of the effects a track carries. Logic Pro for iPad, Cubasis, FL Studio Mobile, n-Track and Audio Evolution offer nearly every control | As named | **Volume, pan and every knob of every effect, on tracks and on the master** (FR-002). Switches and choices are left out (FR-003) |
| **Where the curve is shown.** Over the track's clips, which stay visible and cannot be edited meanwhile: GarageBand, Logic Pro for iPad, n-Track, Audio Evolution, and the first curve of Ableton Live, Logic Pro and Studio Pro on the desktop. In a row under the track: BandLab. In a separate editor: Cubasis, whose users call the way there too deep, and FL Studio Mobile | As named | **Over the track's clips** (FR-004, FR-017) |
| **One setting on show per track, picked from a list** that begins with Volume and Pan, lists the automated settings first and marks them | BandLab, Audio Evolution, n-Track, Koala, KORG Gadget; Logic Pro's picker has a "used" part. Audio Evolution's own manual calls its unsorted list "bewilderingly long" | **Followed** (FR-011, FR-012) |
| **One switch turns the whole timeline into automation editing** | GarageBand, Logic Pro for iPad, BandLab, Audio Evolution, and the "A" key of three desktop DAWs | **Changed**: a lane is opened for one track, and on a phone one lane is open at a time (FR-005). A user of Logic Pro for iPad automated a neighbouring track's mute with a stray swipe and asked to "lock automation edits to the track selected" |
| **Before the first point the lane shows a flat line at the control's present value**; the first point makes the whole song follow the curve; the value holds flat before the first point and after the last | Ableton Live, Logic Pro on both platforms, Cubase, Bitwig | **Followed** (FR-014). FL Studio Mobile's users report a value that sticks after an automation clip ends |
| **Adding a point: a tap on the line**, then a drag. Where every tap adds a point, points are made by accident: Audio Evolution's manual tells users to leave the mode before zooming, FL Studio Mobile's users asked for a "creation lock", Cubasis users got three or four stacked points from one touch. GarageBand guards additions with a button that is held or slid to lock, and a tutorial tells users to slide it back afterwards "to avoid accidental changes" | BandLab, GarageBand, Logic Pro for iPad, Ableton Live | **A tap on the line adds a point on the line**, so adding never changes the sound; a drag over a lane scrolls the timeline and never edits; a point moves only once it is selected or after a long press, as a clip does (FR-019 to FR-022). No lock button is needed |
| **A long press on empty lane and a drag selects a stretch of points** to move or delete together | GarageBand, Logic Pro for iPad, BandLab | **Followed** (FR-028) |
| **The value is shown while a point is dragged, and can be set exactly.** Logic Pro for iPad shows a tag above the point and has value and position fields; Audio Evolution's value opens a number pad. Cubasis has no exact entry ("tiny squares", exact values out of reach) and FL Studio Mobile shows a scale from 0 to 1 | As named | **A readout clear of the finger, in the setting's own unit, and a bar with steppers for the value and the position** (FR-023, FR-024). No typed value (FR-065) |
| **Shapes between points.** Straight lines only in FL Studio Mobile, whose users have asked for curves since 2020, and in Audio Evolution; a bend per stretch in Logic Pro, Ableton Live, Bitwig, Cubase and Studio Pro; six and eleven shapes in REAPER and FL Studio; steps for switches everywhere | As named | **Straight, with one bend per stretch** (FR-027). No steps, because no switch is automated; a sudden change is two points at one place (FR-026) |
| **Recording the moves of a control while the song plays.** Praised where it exists ("Turn the knob and get the automation. Lovely!", Audio Evolution; "work great", FL Studio Mobile) and asked for where it does not (n-Track's faders, BandLab's phone app, GarageBand). Ableton Note offers nothing else | As named | **Followed** (FR-031 to FR-038) |
| **Recording modes.** Desktop DAWs have Read, Touch, Latch and Write, and warn against Write ("You'll rarely (if ever) use the destructive Write mode", Logic Pro). No app made for beginners shows modes. Touch is the common core: write while the control is held, then return to the curve that was there | Logic Pro, Pro Tools, Cubase, REAPER, Bitwig, Studio Pro; Ableton Live and FL Studio have one switch | **No modes**: a setting is armed, and its moves are written while its control is held (FR-032, FR-033) |
| **A record switch left on overwrites the last take** on the next pass | n-Track (its staff advise disarming first); Cubase documents mutes recorded by accident | **Arming is per setting and ends with the pass that wrote** (FR-031, FR-036) |
| **Recorded moves are thinned.** By default in Pro Tools and Cubase; by hand in Cubasis and Ableton Live; FL Studio records 384 points a bar, "not a practical number of points to edit" | As named | **Thinned automatically** (FR-036) |
| **The hand against the curve.** The control goes dead or springs back: GarageBand ("the Track Volume slider cannot be adjusted", called "quite annoying", so a tutorial says to add automation last), Logic Pro ("the control jumps back"), Cubasis (a user describes "wrestling with the fader"). The hand takes over until one tap gives the curve back: Ableton Live, Bitwig, n-Track's knobs. The fader stays a trim on top of the curve: REAPER, and n-Track's faders, which a user praises | As named | **The hand wins and says so**: moving an automated control switches that setting's automation off, the curve is kept, and one tap switches it on again (FR-041, FR-042). A trim on top of the curve is not offered (Assumptions) |
| **Switching automation off without deleting it**, per setting, with the curve drawn grey | Logic Pro, Cubase, Cubasis, n-Track, Studio Pro; GarageBand per track | **Followed**, as the same switch the hand flips (FR-042) |
| **A mark on a control that is automated**, and controls that move while the song plays | Ableton Live (a red dot, grey when overridden), Bitwig, n-Track, Ableton Note, Caustic; Cubasis users miss one in the mixer; a user of Logic Pro for iPad "can't find" what was recorded, and a Zenbeats user could not remove automation until the master track was made visible | **Followed** (FR-039, FR-040), with "Show" in the message that follows a recording (FR-036) |
| **Automation and clips.** Moves with the clip by default in Ableton Live, Bitwig and Studio Pro; stays in place by default in Logic Pro for iPad, with a setting; a switch in n-Track and in Cubasis, where a copy made with the clip's handle does not carry the curve and a user reports curves left behind by deleted clips | As named | **Stays in place** in this feature, by one rule without exceptions (FR-017; Assumptions) |
| **Automation that belongs to a clip or a pattern** and repeats with it | Ableton Note and Move, KORG Gadget, Koala, Auxy, Medly; Zenbeats has both kinds and a "print" step that confused its users | **Not followed**: one kind, on the track's timeline (FR-001) |
| **Small targets.** Apple asks for 44 pt, Android for 48 dp, and both let the touch area be larger than what is drawn; WCAG 2.2 (2.5.7) asks that whatever a drag does can also be done without dragging. The finger hides what it points at, and a copy of the hidden place shown clear of the finger cures it (Vogel and Baudisch, "Shift"). n-Track's lowest value lies on the edge of the neighbouring track and is hard to hit | As named | A touch area of 44 dp around a smaller drawn point, the readout clear of the finger, steppers beside every drag, and the lane's lowest and highest values kept away from its edges (FR-013, FR-023, FR-024, FR-053) |
| **A fade that looks straight and sounds wrong**: the lane's scale must be stated. REAPER offers two scales and warns that switching changes the sound | REAPER; Pro Tools shows points in decibels | **A lane's scale is its control's own travel** (FR-013, FR-045) |
| **Points stay on their bars when the tempo changes** | Pro Tools' tick-based tracks, REAPER's beat timebase; the constitution's Principle V | **Followed** (FR-049) |

Sources (read 2026-12-22). Touch DAWs: Apple, GarageBand for iPhone User Guide, "Automate volume
changes" (`support.apple.com/guide/garageband-iphone/automate-volume-changes-chsf716994ec/ios`),
"Use the track controls" and "Use VoiceOver with automation", and the release notes
(`support.apple.com/en-us/106346`); Apple, Logic Pro for iPad User Guide 4.0, the automation
chapters (`support.apple.com/guide/logicpro-ipad/`: intro, show, write in real time, add points,
bend curves, select, move, "undo, turn off or delete", settings); Steinberg, Cubasis 3.9 help,
"Automation" under Editors and under Inspector (`steinberg.help/r/cubasis/3.9/`), and its forum
(`forums.steinberg.net/t/` 731862, 851057, 960383, 1021685, 1032041, 1033720); Image-Line, FL
Studio Mobile manual, Editors and Playlist, and its forum (`forum.image-line.com/viewtopic.php?p=`
1179978, 1504886, 1650911, 2053070, 2059768, 2078166). Further apps: BandLab, "Using Automation"
(`help.bandlab.com/hc/en-us/articles/360021039314`) and
`blog.bandlab.com/introduction-to-mobile-automation-bandlab`; n-Track Studio manual
(`ntrack.com/help/manual.html`) and its forum (`discussion.ntrack.com/t/` 16419, 19023, 20772);
Audio Evolution Mobile manual, "Using the Automation Mode" and "Touch Automation"
(`audio-evolution.com/manual/android/html/`); Roland Zenbeats' feature page and users' reports on
`forum.loopypro.com`; KORG Gadget Studio Guide; the Ableton Note and Move manuals
(`ableton.com/en/note/manual`, `ableton.com/en/move/manual`); the Koala Sampler manual
(`manual.koalasampler.com/mobile/5-sequence`); Soundtrap's support pages
(`support.soundtrap.com/hc/en-us/articles/205662071`), which state that automation is not offered
on phones; the Caustic 3 manual; the Loopy Pro manual. Desktop: Ableton Live 12 manual,
"Automation" (`ableton.com/en/live-manual/12/automation`) and its audio fact sheet; Apple, Logic
Pro for Mac User Guide, the automation chapters; Avid, Pro Tools Reference Guide 2026.4, chapter
55; Steinberg, Cubase Pro 16 help, the automation topics; "Up and Running: A REAPER User Guide"
v7.86, chapter 18; the Bitwig Studio user guide (`bitwig.com/userguide/latest/automation`); the
Fender Studio Pro 8.2 manual (the DAW known as Studio One), the automation topics; the FL Studio
manual, "Recording automation" and "Automation clips". Sound: Steinberg, VST 3 developer portal,
"Parameters and Automation"; Audiofanzine, "The traps of automation: glitches and clicks". Touch:
Apple Human Interface Guidelines (Accessibility, Sliders); Android accessibility help on touch
targets; WCAG 2.2 (2.5.7 dragging movements, 2.5.8 target size); Vogel and Baudisch, "Shift"
(CHI 2007); Benko, Wilson and Baudisch, "Precise Selection Techniques for Multi-Touch Screens"
(CHI 2006, the abstract only).

What could not be verified and is not relied on: whether GarageBand's volume curve follows a
region that is moved; what Cubasis and FL Studio Mobile do when an automated control is moved by
hand; how BandLab's phone app treats a manual move, and whether it records moves at all (its help
describes recording for the browser only); everything about Zenbeats beyond its feature page,
which rests on users' reports from 2019 to 2023; the default of Logic Pro for Mac's "move track
automation with regions"; and what beginners, as distinct from the forum users quoted here, find
clearest. Logic Pro for iPad has no phone version, so what it shows is a tablet's behaviour. No
source was found in which users praise an app for leaving a capability out.

## Where this feature sits in the build order

The constitution's build order (v1.6.1) is: project scaffold, navigation shell, tuner, metronome,
audio spine with transport and timeline (009), recording (010), large screens and desktop (011),
mixer (012), effects (013), drum sequencer (014), **automation (015)**, loops and speed,
collaboration. This feature is that step. It pulls nothing forward and needs no amendment:
Principle V already names automation points among the positions stored in beats, and the
amendment of 2026-11-11 already describes the feature.

Earlier specifications left work to this feature and are amended by it:

- **009** FR-007 and FR-023 (the master volume and a track's gain) gain the mark and the menu of
  FR-039 and FR-008; FR-026 (the track menu) gains "Automation" (FR-007); FR-031 to FR-034
  (selecting, splitting, moving and deleting clips) do not apply to the clips of a track while
  its lane is open (FR-017); FR-035 (undo) gains the edits of FR-030 and the recorded pass of
  FR-036; FR-049 (the project document) gains the curves (FR-060); FR-055 (the toolbar's
  overflow menu) gains "Master automation" (FR-009); FR-057 (keys) gains the keys of FR-055;
  FR-064's exclusion of automation ends here.
- **010** FR-018: what a count-in and a take make unavailable gains every edit of a curve,
  "Record moves" and "Clear automation"; what keeps working gains the automation switch and
  the lanes' opening and closing (FR-038). Automation plays during a take as at any time.
- **011** FR-022 (the shortcut sheet) gains an "Automation" group (FR-055).
- **012** FR-002 and FR-011 (the strips): every fader and pan knob, the master's fader included,
  gains the mark and the menu of FR-039 and FR-008, with no change to a strip's layout; FR-033's
  exclusion of "automation of any mixer value" ends here.
- **013** FR-018 (the knob) gains the same mark and menu; a plot's handle moves with a curve,
  and a drag of it is a change by hand (FR-040, FR-041), as are FR-012 and FR-061 (presets,
  "Reset to default"); FR-072's exclusion of automation ends here. The curve toolkit (its FR-039
  to FR-041) draws every lane (FR-015).
- **014** FR-075's "automation of any setting here" is delivered for what a drum track shares
  with every track, its volume, its pan and its rack (FR-002); its kit, its swing and its sounds'
  levels stay without automation (FR-003). The Pads destination is not changed.
- **002** is not amended: automation is part of Timeline and adds no destination.

## Clarifications

### Session 2026-12-22

- Q: When a setting already has an automation curve and its fader or knob is moved by hand, without
  recording, what should happen? → A: The hand takes over. The control obeys and stays, that one
  setting's automation switches off with its curve kept and drawn grey, and a message offers "Turn
  on". A trim on top of the curve and a curve that always wins were the alternatives and are not
  offered (FR-041 to FR-043).
- Q: When a clip is moved, split or deleted on a track that has automation curves, should the
  curves move with the clip or stay where they are in the song? → A: They stay in place. A curve
  belongs to the song's timeline, with no switch and no exception; curves that follow clips were
  the alternative and stay out of this feature (FR-017, FR-065).
- Q: Where on the timeline should a track's automation curve be drawn: over the track's clips, or
  in a row of its own under them as mockup 04 shows? → A: Over the clips, at every window size. The
  track's row grows taller, its clips dim behind the curve and cannot be edited until the lane is
  closed; a second row under the clips, and one layout for phones with another for wider windows,
  were the alternatives (FR-004, FR-017).
- Q: How should recording the moves of a fader or knob during playback be switched on? → A: One
  setting is armed with "Record moves", and the arming ends with the pass that wrote it, so
  listening back and touching the control cannot overwrite what was just recorded. Arming that
  stays on until it is switched off, and one switch that records every control that is moved, were
  the alternatives (FR-031, FR-036).
- Q: Should on/off switches (a track's mute, an effect's switch) be automatable in this first
  version, or only continuous controls? → A: Only continuous controls: volume, pan and the effects'
  knobs. A volume curve with a sudden change does what a mute curve would, and switches can be
  added later without changing what is built; mute alone, and mute with the effects' switches, were
  the alternatives (FR-002, FR-003, FR-065).

### Session 2026-12-22, after the analysis

The cross-artifact analysis of the same day found places where the plan had read this specification
rather than repeated it, places where two requirements could not both hold, and things the plan had
added. They are settled here by the analysis's recommended readings, at the owner's instruction,
and the requirements named are amended in place.

- Q: SC-004 bounds a recorded pass twice, within 1 % of the travel and to sixteen points a bar;
  which holds when a bar's moves cannot be kept within 1 % in sixteen points, and can 20 ms hold on
  a device that plays in longer blocks? → A: The sixteen points hold, and such a bar may leave the
  1 %. The timing is within 20 ms, or within one of the device's blocks where a block is longer
  than that (SC-004).
- Q: FR-048 forbids a glide from another place's value after a jump, and FR-047 keeps feature 013's
  glide for a setting whose quick change has a sound of its own; which holds after a jump? → A:
  FR-047's exception. A delay's time and a reverb's pre-delay glide as under a hand when the
  playhead jumps during playback, and are exact from the first sound when playback starts (FR-048).
- Q: Must every point be an element of its own for a screen reader, also where hundreds lie within
  a finger's width? → A: A point is an element of its own where it stands at least 12 dp after the
  previous one that is; closer points share that element until the user zooms in, and every point
  is still reached with the keys (FR-058).
- Q: FR-008 names the keyboard's menu key, which some keyboards do not have; what then? → A: The
  key opens the menu where the keyboard has one; the lane's header gives the same commands to a
  keyboard without it (FR-008).
- Q: How does the point bar stand under the lane's controls in the header column, which is narrower
  than its five buttons? → A: In two rows (FR-024).
- Q: Does a window 840 dp wide but shorter than 480 dp put the lane's controls in the header
  column? → A: No. The header column needs 480 dp of height as well; a shorter window has the strip
  of the shorter windows (FR-053).
- Q: Does Tab stop on every point of a lane? → A: No. The lane is one stop after its header; inside
  it the arrows walk the points in the order of time (FR-055).
- Q: How is a run of several points selected without a drag, as FR-058 and SC-013 ask? → A: With
  the keys, Shift with Enter or Space extends the selection to the point in focus; with a pointer,
  a click on a point with Shift held; with a screen reader, a point's action "Select up to here"
  (FR-055, FR-056, FR-058).
- Q: Is the area between a volume curve and the 0 dB line tinted, as FR-014's words allowed, or the
  area under the curve? → A: Under the curve, down to the lane's foot, for every setting but the
  two that swing to both sides of a centre: pan and an equaliser band's gain are tinted between the
  curve and the centre's line (FR-014).
- Q: Does closing a lane, which a small window does by itself when another lane opens, disarm the
  setting the lane showed? → A: No. Arming ends only as FR-031 lists.
- Q: Does a pass end when the app goes to the background? → A: No. Playback continues there and the
  pass with it; a control that was held is released by the system as by a lifting finger (FR-036,
  Edge Cases).
- Q: Does "Turn on" still work when other edits were made after the hand's change? → A: Yes. It is
  the automation switch of the settings the message names, as one undo step, for as long as the
  message is shown (FR-041).
- Q: A pass cannot be "thinned further" when the points outside the written stretch already fill
  the curve; what then? → A: That setting is left unwritten and the message of FR-020 says why
  (Edge Cases).
- Q: SC-007's load project gives every curve 64 points, and the drag of a hundred selected points
  of SC-006 needs a longer one; which is it? → A: One of the 33 curves, the eighth track's volume,
  has 400 points (SC-007).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Fade a track by drawing its volume (Priority: P1)

A musician wants the guitar to come in quietly and swell into the chorus. They open the track's
menu on the timeline and choose "Automation". The track's row grows taller, its clips dim, and a
dashed line lies across it at the height of the track's volume. They tap the line at bar 5 and at
bar 9: two points appear, and nothing has changed in the sound yet. They drag the first point
down, and the line now climbs from bar 5 to bar 9. They press play: the guitar swells, and the
track's fader in the mixer rises by itself. The fade is part of the project from then on.

**Why this priority**: it is the smallest complete piece of automation, and the one every
musician asks for first: a level that changes over the song.

**Independent Test**: open the demo project, choose "Automation" in the first track's menu, tap
the line twice, drag the first point to the bottom, play across the two points with the mixer
open, undo three times, redo, close the lane, reopen the project from the library and play again.

**Acceptance Scenarios**:

1. **Given** the demo project on a phone, **When** the user chooses "Automation" in the first
   track's menu, **Then** that track's row grows to the lane's height, its clips are shown dimmed
   behind a dashed line at the track's present volume, the lane's header reads "Volume", and
   playback, if it was running, continues.
2. **Given** an open lane without points, **When** the user taps the line at bar 5, **Then** a
   point appears on the line at bar 5 (on the grid line, when Snap is on), selected, the line
   becomes solid, and the track sounds exactly as before.
3. **Given** two points at bars 5 and 9, **When** the user drags the first down to silence,
   **Then** the point follows the finger, a readout clear of the finger shows "−∞" and "5.1", the
   line climbs from bar 5 to bar 9, and with the project playing the level is heard changing
   while the point moves.
4. **Given** that curve, **When** the project plays from bar 1, **Then** the track is silent
   until bar 5, rises evenly to its full level at bar 9 and stays there, with no click and no
   audible steps.
5. **Given** that curve and the mixer open, **When** the project plays, **Then** the track's
   fader and its readout move with the curve, and the fader carries the mark of an automated
   control.
6. **Given** a point moved in one drag, **When** the user taps Undo, **Then** the point returns
   to where it was in one step, in the lane and in the sound.
7. **Given** a project with a curve, **When** it is closed and reopened later, on the same or on
   the other platform, **Then** the curve is as it was left and plays the same.
8. **Given** an open lane, **When** the user taps its Close button, **Then** the row returns to
   its usual height with its clips as before, and the curve keeps playing.

---

### User Story 2 - Perform it: record the moves of a fader or a knob (Priority: P1)

Some changes are easier played than drawn. The musician opens the track's effects, holds a
finger on the Tone knob of the distortion until a small menu opens, and chooses "Record moves":
the knob shows a ring in the record colour. They press play and sweep the knob through the
build-up, then let go. They pause. A message says "Recorded: Tone, Track 1" with "Show". They
tap it: the timeline shows the lane with their sweep as a handful of points, which they can now
correct one by one.

**Why this priority**: the constitution describes this feature as one that records changes, and
moving the control while listening is the way a phone user naturally makes them. Drawing alone
is BandLab's phone app; recording alone is Ableton Note; the two together are the feature.

**Independent Test**: add a distortion to the first track of the demo project, arm Tone from the
knob's menu, play, turn the knob up over two bars and release, pause, tap "Show", count the
points, play the passage, undo once and see the whole pass gone; arm Volume from a lane's header,
open the mixer, play and ride the fader with the lane in view.

**Acceptance Scenarios**:

1. **Given** a knob of an effect, **When** the user holds a finger on it without moving,
   **Then** a menu opens with "Show automation" and "Record moves"; **When** the user chooses
   "Record moves", **Then** the knob is marked as armed in the record colour and nothing else
   changes.
2. **Given** an armed knob and the project playing, **When** the user turns it, **Then** the
   sound follows the knob as it always does, and its moves are written from the moment of the
   touch.
3. **Given** a move being written, **When** the user lets go, **Then** writing stops at that
   place; where the setting had a curve beyond that place the value returns to it within a
   sixteenth note, and where it had none the value stays where it was let go.
4. **Given** a pass in which an armed control was moved, **When** playback stops, **Then** the
   moves are kept as a curve with few points that plays as the performance sounded (SC-004), the
   control is no longer armed, the setting's automation is on, and a message names what was
   recorded and offers "Show".
5. **Given** that message, **When** the user taps "Show", **Then** Timeline is shown with the
   track's lane open on that setting and the recorded stretch in view.
6. **Given** a recorded pass, **When** the user taps Undo once, **Then** everything the pass
   wrote is gone and the setting is as it was before the pass.
7. **Given** a setting with a curve, **When** it is armed and the user moves its control from
   bar 9 to bar 11 of a later pass, **Then** only that stretch is replaced; the curve before the
   touch and after the return is unchanged.
8. **Given** a lane open on Volume with its header's "Record moves" on, the mixer at half height
   and the project playing, **When** the user moves the track's fader, **Then** the curve is
   drawn in the lane as it is written, at the playhead.
9. **Given** an armed control, **When** the project plays and the control is not touched,
   **Then** nothing is written and the control stays armed.
10. **Given** an armed control and the project stopped, **When** the user moves the control,
    **Then** nothing is recorded.

---

### User Story 3 - Easy and safe with a finger on a phone (Priority: P1)

On a phone the timeline is small and the finger is large. The lane is built for that: one lane
is open at a time and it is tall; a drag across it scrolls the timeline as everywhere else and
never changes a point; a tap on the line adds a point where the line already is, so a stray tap
changes nothing that can be heard; a point is selected by a tap and then moved; the value is
shown above the finger in decibels, percent or hertz; and two small buttons step the value when
the finger is too coarse. The lowest and the highest value can be reached without touching the
neighbouring track.

**Why this priority**: the owner asks for a feature that is easy on a phone and not
overwhelming, and the complaints about the other apps are about exactly this: points made by
accident, points too small to hit, values that cannot be set, controls that stop answering.

**Independent Test**: on a 360 dp wide phone, open a lane on a track with a curve of twenty
points; scroll, fling, stop a fling and pinch over the lane and see nothing change; tap away
from the line; tap a point and drag it to the top and to the bottom; step it by 0.5 dB; open a
second track's lane and see the first close; turn the phone sideways.

**Acceptance Scenarios**:

1. **Given** an open lane with points, **When** the user drags a finger across it in any
   direction, flings it, stops a fling with a touch or pinches, **Then** the timeline scrolls or
   zooms as it does everywhere and no point is added, moved, selected or removed.
2. **Given** an open lane, **When** the user taps the lane away from the line and from every
   point, **Then** nothing is added; a selection, if there was one, is cleared.
3. **Given** a point that is not selected, **When** the user drags starting on it, **Then** the
   timeline scrolls and the point stays; **When** the user taps it, **Then** it is selected,
   drawn larger with its readout; **When** the user then drags it, **Then** it moves.
4. **Given** a point being dragged, **Then** its value and its bar and beat are shown above the
   finger, never under it, and a thin line runs from the point up to the ruler.
5. **Given** a selected point on a volume curve, **When** the user taps the bar's "+", **Then**
   the point rises by 0.5 dB, the readout shows the new value and the sound follows; holding the
   button repeats the step.
6. **Given** a point dragged to the top or the bottom of the range, **Then** it reaches the
   setting's highest or lowest value while the finger is still inside the lane.
7. **Given** a window narrower than 600 dp with one lane open, **When** the user opens another
   track's lane, **Then** the first closes and the second opens.
8. **Given** a phone held sideways, **When** a lane is open, **Then** the ruler, the lane with
   its header and the transport bar are in view together and every control of the header can be
   reached.
9. **Given** a track with automation whose lane is closed, **Then** the "…" button of its header
   carries a small dot, and its menu reads "Automation · 2" when two of its settings have
   curves.

---

### User Story 4 - Any knob of any effect, and the pan (Priority: P2)

Volume is the first thing a musician automates, not the last. The lane's header names what the
lane shows, and a tap on it opens a short list: Volume and Pan, then the settings that already
have a curve, then the track's effects, each opening to its knobs. Choosing "Mix" under the
reverb shows that curve in the same lane. During playback every automated control moves by
itself wherever it is on show: the fader in the mixer, the knob on the effect's card, the point
on the effect's plot.

**Why this priority**: it is what the constitution promises ("changes of the settings the
effects introduce") and what GarageBand's users miss most. It is P2 because the lane, the points
and the recording of User Stories 1 to 3 must exist first; this story widens what they act on.

**Independent Test**: on a track with a reverb and an equaliser, open the lane, choose Pan and
draw a sweep from left to right; choose the reverb's Mix and draw a rise; choose the equaliser's
band 3 Frequency and draw a sweep; play with the track's effects open and watch the knobs, the
equaliser's node and the reverb's curve move; hold a finger on the Decay knob and choose "Show
automation".

**Acceptance Scenarios**:

1. **Given** an open lane, **When** the user taps the name in its header, **Then** a list opens
   with Volume and Pan, then the track's settings that have a curve, then one entry per effect
   of the track's rack in the rack's order; **When** the user taps an effect, **Then** its
   knobs are listed under it.
2. **Given** that list, **When** the user chooses the reverb's "Mix", **Then** the lane shows
   that setting: its curve, or a dashed line at its present value when it has none, on a scale
   from 0 to 100 %.
3. **Given** a curve on Pan from full left at bar 1 to full right at bar 5, **When** the project
   plays, **Then** the track moves evenly from the left to the right and is equally loud on the
   way (012 FR-009), and the pan knob turns with it.
4. **Given** a curve on the frequency of an equaliser's third band, **When** the project plays
   with that equaliser's card open, **Then** the band's node moves along the plot, the curve of
   the plot follows it, the Frequency knob turns when that band is selected, and the sound
   follows.
5. **Given** the track's settings screen on a phone, **When** the user holds a finger on the
   Decay knob and chooses "Show automation", **Then** Timeline returns with that track's lane
   open on the reverb's Decay, and playback is not interrupted.
6. **Given** a setting with a curve, **Then** it is listed before the effects with a mark, and
   its entry under its effect carries the same mark.
7. **Given** a rack with two equalisers, **Then** the list names them "Parametric EQ" and
   "Parametric EQ 2", and a curve belongs to the one it was made on, also after the two change
   places in the rack.

---

### User Story 5 - The hand still wins (Priority: P2)

The track has a volume curve, and in the middle of a mix the musician pulls its fader down by
hand. The fader obeys and stays where it was put. A message says "Automation off: Volume, Track
1" and offers "Turn on"; the mark on the fader becomes a ring and the curve in the lane turns
grey. Nothing is lost: one tap on "Turn on", or on the switch in the lane's header, gives the
curve back. The same switch lets them hear the track with and without its automation, and
"Clear automation" removes a curve for good.

**Why this priority**: a control that goes dead or springs back is the most repeated complaint
about automation in other apps. It is P2 because it is only met once a curve exists.

**Independent Test**: on a track with a volume curve, move its fader during playback and read
the message; tap "Turn on"; move the fader again and undo; switch the automation off and on in
the lane's header while playing; choose a preset on an effect whose Mix has a curve; choose
"Clear automation" and undo.

**Acceptance Scenarios**:

1. **Given** a setting whose automation is on, **When** the user moves its control by hand
   (without having armed it), **Then** the control follows the hand and keeps that value, the
   setting's automation is off, its mark is a ring, its curve is drawn grey, and a message names
   the setting and offers "Turn on".
2. **Given** that message, **When** the user taps "Turn on", **Then** the automation is on
   again and the control glides to the curve's value at the playhead without a click.
3. **Given** automation switched off by a move of the hand, **When** the user taps Undo,
   **Then** the move is undone and the automation is on, in one step.
4. **Given** a lane on a setting with a curve, **When** the user taps the switch in its header,
   **Then** the automation is off and the control stays at the value it had at that moment;
   **When** the user taps it again, **Then** the curve plays again.
5. **Given** an effect whose Mix has a curve that is on, **When** the user chooses a preset on
   that effect, **Then** the preset's values are set, Mix's automation is off with its curve
   kept, the message names it, and one Undo restores all of it.
6. **Given** a setting with a curve, **When** the user chooses "Clear automation", **Then** the
   curve is removed at once, the setting keeps the value the curve had at the playhead, the
   control loses its mark, and a message offers Undo.
7. **Given** a setting whose automation is off, **When** the project is saved and reopened,
   **Then** it is still off, with its curve and the value the hand gave it.

---

### User Story 6 - Shape the line (Priority: P2)

A fade that rises in a straight line sounds mechanical, a drop needs to be sudden, and a ride
recorded a little too loud needs to come down as a whole. With a point selected, a small handle
appears in the middle of the stretches beside it: dragged up or down it bends the stretch into a
curve. A point dragged against its neighbour forms a sudden change. A long press on the lane and
a drag selects a stretch of points, which then move or are deleted together, and "Select all"
takes the whole curve, so that two taps on "−" lower a whole ride by a decibel.

**Why this priority**: these are the tools that turn a rough curve into the intended one. Curves
between points are what FL Studio Mobile's users have asked for since 2020; moving a whole
stretch is in every desktop DAW. It is P2 because straight lines and single points already make
a usable feature.

**Independent Test**: draw a rise over four bars and bend it both ways; double-tap the bend
handle; drag a point onto its neighbour and hear the sudden change without a click; long-press
empty lane and drag over three points, move them down together, delete them, undo; choose
"Select all" and step the whole curve down.

**Acceptance Scenarios**:

1. **Given** a selected point with a neighbour at a different value, **Then** a bend handle is
   shown in the middle of the stretch between them; **When** the user drags it up or down,
   **Then** the stretch curves, staying between its two points' values and never turning back,
   and the sound follows the curve.
2. **Given** a bent stretch, **When** the user double-taps its handle, **Then** it is straight
   again.
3. **Given** a point dragged sideways towards its neighbour, **Then** it stops at the
   neighbour's place and never passes it; at that place the two form a sudden change, which is
   heard as one, without a click.
4. **Given** an open lane, **When** the user holds a finger on the lane away from any point and
   then drags sideways, **Then** a stretch of the lane is marked, the timeline does not scroll
   except to follow the finger past an edge, and on release every point inside is selected.
5. **Given** several points selected, **When** the user drags one of them, **Then** all move
   together by the same amount, stopping when any of them reaches the range's end or a neighbour
   that is not selected; **When** the user taps Delete in the bar, **Then** all are removed in
   one undo step.
6. **Given** a volume curve recorded 1 dB too loud, **When** the user chooses "Select all" in
   the lane's menu and taps "−" twice, **Then** every point is 1 dB lower and the curve keeps
   its shape.
7. **Given** a selected point, **When** the user double-taps it, **Then** it is removed and the
   line runs straight between its neighbours.

---

### User Story 7 - Fade out the whole song on the master (Priority: P2)

The last chorus should fade to silence, all tracks together. In the toolbar's menu the musician
chooses "Master automation": a row named "Master" appears under the last track with a lane on
the master volume. Two points and a drag make the fade. The master's effects are in the lane's
list as a track's are, so the master's compressor can be driven harder in the chorus the same
way. The master's fader in the mixer moves with the curve and carries the mark.

**Why this priority**: the song's fade-out is the best-known automation there is, and features
012 and 013 gave the master a volume and a rack. It is P2 because the same lane must exist for a
track first.

**Independent Test**: choose "Master automation" in the toolbar's menu, draw a fall to 0 % over
the last four bars, play to the end with the mixer open; hold a finger on the master's fader and
choose "Show automation"; close the lane and see the row leave; reopen the project.

**Acceptance Scenarios**:

1. **Given** Timeline, **When** the user chooses "Master automation" in the toolbar's menu,
   **Then** a row titled "Master" appears after the last track with an open lane on "Master
   volume", scaled from 0 to 100 %, and the track list scrolls so that it is in view.
2. **Given** a curve on the master volume that falls to 0 % over the last four bars, **When**
   the project plays, **Then** all tracks and the master's effects fade together, the metronome
   click does not (009 and 013 keep it apart from the master), and the master strip's fader and
   the transport bar's volume show the falling value.
3. **Given** a master rack with a compressor, **Then** the Master lane's list offers its
   settings under "Compressor", and a curve on its Threshold plays as a track's would.
4. **Given** the Master lane, **When** the user closes it, **Then** the Master row leaves the
   track list and the curve keeps playing; the toolbar's menu reads "Master automation · 1".
5. **Given** the mixer, **When** the user holds a finger on the master's fader and chooses "Show
   automation", **Then** the Master row opens on "Master volume" and the mixer does not cover
   it.
6. **Given** a project with no tracks, **Then** "Master automation" still opens the Master row.

---

### User Story 8 - Pointer, keyboard, screen reader, every window (Priority: P3)

The lane works on a phone held upright or sideways, a tablet, an open foldable and a resizable
desktop window; with a finger, a mouse, a trackpad or the keyboard alone; and with a screen
reader, for which a curve is a row of named points whose values and places can be read and
changed, not a picture.

**Why this priority**: the constitution requires it of every screen (Principle IV); it is
checked after the behaviour exists.

**Independent Test**: capture the screenshot set of FR-063; make a fade with a mouse alone and
with the keyboard alone; read a curve of four points with TalkBack and with VoiceOver, change
one point's value and place and add a point; resize a desktop window across 600 dp and 840 dp
with a lane open and a point being dragged.

**Acceptance Scenarios**:

1. **Given** a pointer, **When** the user presses on the line and drags, **Then** a point is
   added and follows the pointer in one movement; **When** the user presses on a point and
   drags, **Then** it moves at once, without a long press; the wheel scrolls the timeline as
   everywhere, and Escape during the drag puts the point back.
2. **Given** a pointer over the lane, **Then** the value and the place under it are shown, the
   point under it is drawn larger, a secondary click on a point opens its menu and one on the
   lane opens the lane's menu.
3. **Given** the keyboard alone and a track selected, **When** the user presses "U", **Then** the
   track's lane opens; Tab reaches the lane's header and then the lane; "N" adds a point at the
   playhead; the arrow keys move between points and change the focused point's value, Shift with
   Left and Right moves it by a grid step, and Delete removes it.
4. **Given** a screen reader with focus on a point, **Then** it is announced as an adjustable
   control with its track, its setting, its number among the points, its place and its value
   ("Track 1, Volume automation, point 2 of 4, bar 9 beat 1, minus 6 decibels"), the reader's
   adjust gestures change the value step by step, and its actions offer "Move earlier", "Move
   later", "Add point after", "Select up to here" and "Delete".
5. **Given** a window 840 dp wide or more and at least 480 dp tall, **Then** several tracks may
   have their lanes open at once, each lane's controls stand in its track's header in the
   header column, and the lanes scroll and zoom with the clips.
6. **Given** a lane open and a point being dragged, **When** the window is resized across 600
   dp or 840 dp, folded or rotated, **Then** the lane stays open on its setting, and the drag
   continues or ends with the point's value and place kept as one undo step.
7. **Given** the largest font size at 360 dp, **Then** the lane's header shows its controls
   whole, a long setting name is shortened with its beginning and its end kept, and nothing
   overlaps.

---

### User Story 9 - True to the beat and smooth under load (Priority: P3)

A change drawn on a beat is heard on that beat on every device, a curve never clicks or steps
however steep it is, playback that starts in the middle of a fade starts at the fade's level,
and a project with curves on every track plays without crackle while a point is being dragged.

**Why this priority**: these are the faults a musician would hear and the ones the research
names for every DAW; they are measured by the performance journey and on rendered sound after
the behaviour above exists.

**Independent Test**: render a project with a sudden change on a beat and with a steep ramp and
measure the place and the smoothness; start playback inside a fade and after a jump of the
playhead; change the tempo and see the points on their bars; play the load project of SC-007 for
ten minutes with a lane open while a point is dragged.

**Acceptance Scenarios**:

1. **Given** a sudden change of volume placed on bar 9, **When** the project plays, **Then**
   the change is heard at bar 9 within one thousandth of a second, on every device and whatever
   the size of the blocks the device asks for, and without a click.
2. **Given** playback started at a place inside a fade, or the playhead moved there during
   playback, **Then** the first sound heard has the fade's level at that place; nothing glides
   in from the value of another place.
3. **Given** the project's tempo changed from 124 to 160 BPM, **Then** every point is on the
   same bar and beat as before.
4. **Given** the load project of SC-007 playing on a reference device, **Then** no dropout is
   heard, the session reports zero underruns, and a point's drag stays at the display's rate.
5. **Given** a project with curves, saved on one platform and opened on the other, **Then** it
   plays the same.

---

### Edge Cases

- The lane of a track is open and the track is deleted, or its creation is undone: the lane
  closes with it; undoing the deletion brings the track back with its curves, and the lane stays
  closed.
- An effect whose setting a lane shows is removed: the lane shows Volume; the effect's curves
  leave with the effect, and Undo brings both back.
- An effect is moved up or down in its rack: its curves stay with it.
- A project carries a curve for a setting this version does not know (a later version's effect,
  FR-060): the curve is kept, plays nothing and is not listed.
- A curve belongs to a setting its effect is not using (the gain of an equaliser band whose type
  is a cut; a delay's free time while "Sync" is on): the curve is kept, drawn grey, plays
  nothing, and the lane's header says why; it plays again when the setting is in use.
- The equaliser band a curve belongs to is switched off, or its effect or its rack is: the curve
  keeps running, the controls keep moving, and nothing of it is heard until the switch is on.
- The track is muted, or silenced by another track's solo: its curves keep running unheard.
- A lane has a single point: the setting has that point's value over the whole song.
- The last point of a curve is deleted: the setting becomes a plain setting again at the value
  the curve had at the playhead, and the control loses its mark.
- Two points share a place and a third is dragged there: it stops one grid step short (or, with
  Snap off, as close as the zoom lets it be told apart); no more than two points share a place.
- Points lie closer together than a finger at the present zoom: the point nearest the touch is
  taken, and zooming in separates them.
- A point is dragged with Snap on while its neighbour lies between two grid lines: the point may
  rest on the grid lines and on its neighbours' places.
- A point is dragged past the edge of the window: the timeline scrolls to follow it.
- A point lies beyond the end of the last clip: it is kept and shown; it does not make the
  project longer, and playback that runs past the end follows it.
- A point at the very start of the song: the timeline's empty lead-in before 0:00 (009 FR-016)
  leaves room to touch it.
- The limit of points on one curve is reached (FR-020): a tap adds nothing and a message says that
  a curve holds 4,000 points; a recorded pass that would exceed it is thinned further, and where
  the points outside the written stretch already fill the curve that setting is left unwritten and
  the same message says why.
- A control is armed and its effect is removed, its track deleted or the project closed: the arm
  is gone.
- An armed control is held when playback pauses, stops, reaches the end or the playhead jumps:
  writing ends at the place playback left; if the control is still held after a jump, a new
  stretch begins at the new place.
- Two armed controls are moved at once with two fingers: each is written from its own touch to
  its own release, and the pass is still one undo step.
- An armed control is moved by its keys or by the wheel during playback: each run of steps is
  written as it is heard.
- A setting's automation is off and the setting is armed and moved during playback: the pass is
  written and the automation is on when it ends.
- A pass replaces a stretch in the middle of a bent stretch of the old curve: the parts of the
  old curve outside the written stretch keep their shape.
- The hand moves an automated control during a take (faders and knobs stay usable then, 010
  FR-018): the automation is switched off as at any other time, and "Turn on" gives it back;
  the step joins the history, which can be undone once the take has ended.
- A control is armed when a count-in starts: it is disarmed, so nothing is written during a
  take.
- A preset or "Reset to default" changes several settings at once and some of them have
  curves: each of those is switched off in the same undo step, and the message names them, or
  their number when there are more than two.
- A handle on an effect's plot is dragged and the handle sets two settings, one of them
  automated (an equaliser's node: frequency and gain): only the setting the drag actually
  changed is switched off.
- Undo is pressed and the step it undoes changed a curve whose lane is closed: the step is
  undone and a short message names it ("Undone: Volume automation, Track 1").
- The mixer sheet is at its full height when a lane is opened from a fader's menu: the sheet
  drops to its half height; where it has one height only (a phone held sideways) it closes.
- A track's settings are open inline (840 dp and wider) when one of its knobs' "Show
  automation" is chosen: the inline settings close, since they cover the lanes' area.
- A window is resized so that only one lane may be open while several are: the lane opened last
  stays open and the others close.
- A drum track's lane is open: its pattern clips are dimmed behind the curve and cannot be
  opened, moved, lengthened, duplicated or split until the lane is closed.
- Pads is on show and the project plays, with or without the repeat (014 FR-053): every curve
  plays; at each passage from the end of the repeated bars to their start every automated
  setting takes its value at the start without a click.
- A clip is moved, split or deleted on a track that has curves (with the lane closed): the
  curves do not change.
- A clip that does not follow the tempo (009 FR-027a) and a tempo change: the points stay on
  their bars and the clip's audio does not, as its start already does not; the clip's own switch
  is the cure.
- A take is recorded on a track whose lane is open: the lane stays open and cannot be edited
  until the take ends; the growing take is drawn behind the curve as any clip is.
- The app goes to the background or the screen locks while curves play: playback continues with
  them (009 FR-008). A pass that is being written goes on until playback ends; a control that was
  held is released by the system as by a lifting finger.
- The largest font size: the readout, the bar and the lane's labels stay whole; the lane does
  not grow in height because of them.
- A device with a 120 Hz display: a point's drag, the growing curve of a recording and the
  controls' movement run at 120 Hz.

## Requirements *(mandatory)*

### Functional Requirements

**What can be automated**

- **FR-001**: Automation MUST be a **curve** that belongs to one setting of one track, or of the
  master, and lies on that track's timeline: a row of points, each with a place in the song and a
  value, and a shape for each stretch between two points. A setting has at most one curve. There is
  one kind of automation only: a curve MUST NOT belong to a clip or to a drum pattern and MUST NOT
  repeat with one.
- **FR-002**: The settings that can be automated MUST be, on every track, audio and drum alike: its
  volume (009 FR-023), its pan (012 FR-007) and every setting of every effect in its rack that
  feature 013 gives a knob (its FR-018): the distortion's drive, tone, mix and output; each
  equaliser band's frequency, gain and width; the compressor's threshold, ratio, attack, release,
  knee and make-up gain; the reverb's decay, pre-delay, damping and mix; the delay's free time,
  feedback, damping and mix. On the master they MUST be the master volume (009 FR-007) and the same
  settings of the effects in the master's rack.
- **FR-003**: These MUST NOT be automated in this feature (the switches by the owner's decision in
  the clarification session of 2026-12-22), and their controls carry no mark and no menu of this
  feature: switches (mute, solo, the switch of an effect, of a band and of a rack, a delay's "Sync"
  and "Ping-pong"); choices (a distortion's character, a band's type and slope, a delay's note
  value, a preset); a drum track's kit, swing and sounds' levels (feature 014); the tempo, the time
  signature and the metronome; and anything of a clip.

**Opening and closing a lane**

- **FR-004**: A track's automation MUST be shown and edited in an **automation lane**: while it is
  open, the track's lane on the timeline grows to the height of FR-053, its clips are drawn dimmed,
  the curve of one setting is drawn over them on the timeline's own time scale, and the playhead
  runs through it. The lane MUST scroll and zoom with the timeline and MUST show the timeline's
  grid (009 FR-018). No other screen, sheet or editor is opened to edit a curve, and the lane is
  drawn this way at every window size, never as a second row under the clips (confirmed in the
  clarification session of 2026-12-22).
- **FR-005**: In windows narrower than 600 dp or shorter than 480 dp one lane MUST be open at a
  time: opening another closes the one that is open. In larger windows any number MAY be open. When
  a window becomes too small for the lanes that are open, the one opened last stays open and the
  others close.
- **FR-006**: The master's automation MUST be shown in a **Master row**: a row titled "Master"
  after the last track, present only while its lane is open, with the lane of FR-004 and no clips.
  It MUST have no mute, solo, menu or settings of a track, and it counts as a lane for FR-005.
  Opening it MUST scroll the track list so that it is in view. It MUST be offered in a project
  without tracks as well.
- **FR-007**: A track's menu (009 FR-026) MUST gain "Automation" after "Effects". It opens the
  track's lane on the setting it showed last, or on Volume the first time; while the lane is open
  the entry reads "Hide automation" and closes it. With the lane closed it MUST read "Automation ·
  N" when N of the track's settings have a curve, and the "…" button of the track's header MUST
  then carry a small dot, so that automation is found again while its lane is closed.
- **FR-008**: Every fader, slider and knob of a setting of FR-002, wherever it is shown (a mixer
  strip's fader and pan knob, the master strip's fader, the transport bar's master volume, the gain
  and pan controls of the expanded header and of the track's settings, an effect's knobs), MUST
  offer a menu, opened by a touch held still, by a secondary click and by the keyboard's menu key
  where the keyboard has one (the lane's header gives the same commands to a keyboard without it),
  with: "Show automation" (FR-010), "Record moves" (FR-031) and, when the setting has a curve,
  "Turn automation off" or "Turn automation on" (FR-042) and "Clear automation" (FR-044). If the
  finger moves after the menu has opened and before it lifts, the menu MUST close and the control
  MUST follow the finger, so that a finger resting on a fader is never held up; while a control is
  armed and the project plays, a held touch MUST NOT open the menu.
- **FR-009**: The toolbar's overflow menu (009 FR-055) MUST gain "Master automation" at every
  width. It opens the Master row on the master volume, or on the setting it showed last; it reads
  "Hide master automation" while the row is open and "Master automation · N" when N of the master's
  settings have a curve.
- **FR-010**: "Show automation" MUST bring Timeline into view with that track's lane open on that
  setting and the playhead's place in view, without interrupting playback: a track's settings
  screen and the master effects screen return to Timeline; an inline settings form closes (it takes
  the lanes' area, 013 FR-058); the mixer sheet drops to its half height, and closes where it has
  one height only (012 FR-020). A lane MUST be closed by its Close button, by the menu entry of
  FR-007 or FR-009, by the key of FR-055, and by Escape when nothing in it is selected. Closing a
  lane changes nothing in the project: its curves keep playing.

**The lane**

- **FR-011**: A lane MUST show one setting at a time and MUST have a header with, in this order:
  the setting's name with its value at the playhead, as one button that opens the list of FR-012;
  the automation switch (FR-042); "Record moves" (FR-031); a menu with "Select all" and "Clear
  automation"; and Close. Each MUST be at least 44 dp in each direction, and each that is an icon
  MUST carry a tooltip and an accessible name, as every icon button of the app does. While the
  setting has no curve, the switch, "Select all" and "Clear automation" are unavailable.
- **FR-012**: The list MUST offer, top to bottom: "Volume" and "Pan" (on the Master row: "Master
  volume"); then, under the heading "Automated", every other setting of the track that has a curve,
  named with its effect ("Reverb · Mix"); then one entry for each effect of the rack, in the rack's
  order, which opens to that effect's settings of FR-002 (an equaliser's by band: "Band 3 ·
  Frequency"). A setting with a curve MUST carry the mark of FR-039 wherever it is listed. Two
  effects of one type MUST be told apart by a number in the rack's order ("Parametric EQ",
  "Parametric EQ 2"). A track without effects MUST show one line that says so in place of the
  effects. Choosing an entry shows that setting in the lane and closes the list; one effect is open
  at a time, so that the list never shows more than one effect's settings.
- **FR-013**: A lane's height MUST be its control's own travel: a point stands where the control
  would stand at that value. Volume follows the mixer fader's throw (feature 012: 0 dB at about 70
  % of the way up, silence at the foot); pan runs from full left at the foot to full right at the
  top with the centre in the middle; frequencies and times use the proportional scales of 013
  FR-019; percentages are even. The setting's lowest and highest values MUST lie 12 dp inside the
  lane's edges, so that both can be reached without touching the neighbouring row. The lowest
  value, the highest and the default MUST be labelled in the setting's own unit ("−∞", "0dB", "+6";
  "L", "C", "R"; "20 Hz", "20 kHz") at the lane's leading edge, where they stay while the timeline
  scrolls, and a faint reference line MUST mark the default. A lane MUST never show a scale without
  a unit.
- **FR-014**: A setting without a curve MUST be drawn as a dashed line across the lane at the
  setting's present value. A setting with a curve MUST be drawn as a solid line through its points,
  flat from the lane's start to the first point and flat from the last point on, with the area
  between the line and the lane's foot faintly tinted (for the two settings that swing to both
  sides of a centre, pan and an equaliser band's gain, the area between the line and the centre's
  reference line), and with every point as a round handle. A curve whose automation is off (FR-042)
  MUST be drawn grey and without the tint. The look is the design system's plot, curve, reference
  line and handle (`DESIGN.md`, "Effects"); the plan sets a point's drawn size at rest, smaller
  than a selected handle.
- **FR-015**: Everything a lane draws and everything it measures (the curve, the points, the bend
  handles, the reference lines, the curve that grows during a recording, the point nearest a touch,
  the value at a place, the split of a stretch) MUST be made through feature 013's curve toolkit
  (its FR-039 to FR-041). Where the toolkit lacks an ability this feature needs, the ability MUST
  be added to the toolkit under the same rules, never built beside it.
- **FR-016**: The value in the lane's header MUST be the setting's value at the playhead: during
  playback it changes at the display's rate, and with playback stopped it follows the playhead when
  it is moved. For a setting without a curve, or with its automation off, it is the setting's plain
  value.
- **FR-017**: While a track's lane is open, its clips (audio clips, pattern clips and a take that
  is growing) MUST be drawn dimmed behind the curve and MUST NOT be selected, moved, split,
  lengthened, duplicated, opened or deleted (009 FR-031 to FR-034 and feature 014's clip edits do
  not apply to them); the clips of the other tracks stay editable. A curve MUST NOT change when a
  clip on its track is added, moved, split, lengthened, duplicated or deleted: automation stays at
  its place in the song (confirmed in the clarification session of 2026-12-22).
- **FR-018**: Places in a lane MUST follow the timeline's Snap (009 FR-018): with Snap on, a point
  that is added or moved rests on the nearest grid line, or on a neighbour's place when that is
  nearer; with Snap off it rests where it is put. Automation MUST NOT have a snap of its own.

**Points, by touch**

- **FR-019**: A tap on the line (within 22 dp of it, and not within reach of a point) MUST add a
  point at the tapped place in time, with the value the line has there, and select it. Adding a
  point MUST NOT change the sound. With its first point a setting follows its curve over the whole
  song (FR-014) and its automation is on.
- **FR-020**: A tap within reach of a point MUST select that point and add nothing; where two
  points are within reach, the nearer is taken. A tap anywhere else in the lane MUST add nothing
  and clear the selection. A curve MUST hold up to 4,000 points; at that limit a tap adds nothing
  and a message says that a curve holds 4,000 points.
- **FR-021**: A one-finger drag that starts anywhere in a lane, on a point that is not selected
  included, MUST scroll the timeline or the track list exactly as a drag on a track's clips does
  (009 FR-016, FR-031); a pinch MUST zoom; a touch that stops a fling MUST add nothing. Only three
  things in a lane answer a drag: a selected point, a bend handle (FR-027), and a touch that was
  first held still (FR-022, FR-028).
- **FR-022**: A selected point MUST be drawn at the handle's full size with its readout (FR-023),
  the point bar (FR-024) and the bend handles of the stretches beside it (FR-027). A drag that
  starts on a selected point MUST move it. A touch held still on any point MUST select it and, if
  the finger then moves without lifting, move it in the same gesture, with the brief lift a clip
  shows (009 FR-031). Up and down change the value across the setting's whole range; sideways
  changes the place, between the point's two neighbours (FR-026) and following Snap. For volume,
  pan and an equaliser band's gain, a value released within 2 % of the travel from the default MUST
  settle on the default, as pan settles on its centre (012 FR-008). The point MUST stay under the
  finger and MUST never be eased behind it (013 FR-043), and when the finger nears the window's
  edge the timeline MUST scroll to follow.
- **FR-023**: While a point is pressed, dragged or selected, a readout MUST show its value in the
  setting's own unit and format (009 FR-023, 012 FR-008, 013 FR-019) and its place as bar and beat
  ("9.1"), with the sixteenth when the point lies off the beat ("9.1.3"). During a touch the
  readout MUST stand clear of the finger, above it or at the lane's top, never under it, and a thin
  line MUST run from the point up to the ruler. No value MUST ever be shown as a fraction of a
  range.
- **FR-024**: While at least one point is selected, a **point bar** MUST offer, without any drag:
  "−" and "+" around the value (one step of 013 FR-019: 0.5 dB, 1 %, a semitone, a hundredth of the
  travel); "Earlier" and "Later" (one grid step; a sixteenth note with Snap off); and Delete.
  Holding a button repeats it. With several points selected the bar shows their number in place of
  the value, and its buttons act on all of them. Each button MUST be at least 44 dp in each
  direction. In windows narrower than 840 dp the bar takes the place of the lane's header controls
  while points are selected; in the header column it stands under them, in two rows.
- **FR-025**: Delete in the point bar, a double tap on a selected point and the Delete key MUST
  remove the selected points at once, without a confirmation; the line then runs straight between
  the neighbours that remain. Removing a curve's last point removes the curve: the setting keeps
  the value the curve had at the playhead and its controls lose their mark.
- **FR-026**: A point MUST NOT pass a neighbour: it stops at the neighbour's place. Two points at
  one place form a sudden change from the earlier point's value to the later point's, and they keep
  their order. No more than two points MUST share a place: a third stops one grid step short, or
  with Snap off as close as the zoom lets the two be told apart.
- **FR-027**: Every stretch between two points of different values MUST be straight at first and
  MUST have a **bend**. Beside a selected point, a bend handle MUST be shown in the middle of each
  such stretch that is at least 44 dp long at the present zoom; dragging the handle up or down MUST
  bend the stretch towards a slow start and a fast end, or the reverse; a double tap on the handle
  MUST make the stretch straight again. A bent stretch MUST stay between its two points' values and
  MUST never turn back (013 FR-040 b). The bend belongs to the stretch: it is kept when the
  stretch's points are moved and dropped when one of them is removed. A stretch has one bend only:
  no steps, S-shapes or other shapes.
- **FR-028**: A touch held still on the lane away from every point, followed by a drag sideways,
  MUST mark a stretch of the lane and, on release, select every point in it; the timeline MUST NOT
  scroll meanwhile, except to follow the finger past an edge; a held touch that lifts without
  moving does nothing. "Select all" in the lane's menu MUST select every point of the curve.
  Selected points MUST move together when one of them is dragged, by the same amount in value and
  in place, and MUST stop together when any of them reaches the end of the range or a neighbour
  that is not selected, so that the shape between them is kept. A tap on a point selects that point
  alone; a tap elsewhere clears the selection.
- **FR-029**: Every edit of a curve MUST be heard at once where it changes what is playing: while a
  point is dragged during playback the sound follows the curve as it is at that moment, with the
  smoothing of FR-047.
- **FR-030**: Every change of automation MUST be a project edit: it applies at once, is saved
  automatically (009 FR-046) and is one step of the project's undo history (009 FR-035): a point
  added; one completed drag of a point, of a selection or of a bend handle, from touch to release;
  one run of the point bar's or the keys' steps on one selection; a removal; a bend made straight;
  "Clear automation"; a change of the automation switch; a change by hand that switches automation
  off, together with that change (FR-041); and one recorded pass (FR-036). Undo and Redo MUST work
  during playback, and a step that changes a curve that is not on show MUST be named in a short
  message ("Undone: Volume automation, Track 1"; 013 FR-015).

**Recording the moves of a control**

- **FR-031**: "Record moves", in a lane's header and in a control's menu (FR-008), MUST arm that
  one setting: its controls show the armed mark (FR-039) and the header's button is lit in the
  record colour. Choosing it again disarms the setting. Several settings MAY be armed at once.
  Arming MUST NOT change the sound, the project or the undo history, MUST NOT be saved, and ends
  when a pass has written the setting (FR-036), when a count-in starts (FR-038), when the setting's
  effect or track is removed and when the project is closed; closing the setting's lane does not
  end it. There MUST be no recording modes to choose from and no switch that arms every setting at
  once (confirmed in the clarification session of 2026-12-22).
- **FR-032**: While the project plays, every move of an armed setting's control, by touch, by a
  pointer, by the keys or by the wheel, MUST be written into that setting's curve from the moment
  the control is touched until it is released (for the keys and the wheel: from the first step
  until half a second after the last), at the places in the song at which the moves were heard. The
  sound MUST follow the control during the move exactly as it does for a setting without automation
  (012 FR-031, 013 FR-050). An armed control that is not touched writes nothing, and with the
  project stopped an armed control writes nothing: a move then is a change by hand (FR-041).
- **FR-033**: Writing MUST begin at the control's value at the touch and MUST end at the release.
  Where the setting's curve has points after the place of the release, the value MUST return to the
  curve within a sixteenth note, without a jump, and the control then moves with the curve again;
  the return is part of what was written. Where it has none, the value stays where the control was
  released, and the curve ends flat there. Where the setting had no curve before the pass, the song
  before the touch keeps the value the setting had.
- **FR-034**: A pass MUST replace the setting's curve only between a touch and the end of its
  return. Everything outside MUST play as it did, including the remaining parts of a bent stretch
  that the pass cut through (the toolkit's exact split, 013 FR-040 d).
- **FR-035**: While a move is being written, the setting's lane, if it is open, MUST draw the new
  curve growing at the playhead in the record colour, at the display's rate, with the part of the
  old curve it replaces drawn grey.
- **FR-036**: A pass ends when playback pauses, stops or reaches the end. Then, for every setting
  that was written: (a) what was written MUST be thinned, automatically and without any setting to
  choose, to the fewest points that keep the performance within SC-004; (b) everything the pass
  wrote, on every setting, MUST be one undo step; (c) the setting MUST be disarmed and its
  automation MUST be on; (d) a message MUST name what was recorded ("Recorded: Tone, Track 1"; for
  more than two settings their number) and offer "Show", which opens the lane on the first of them
  with the written stretch in view (FR-010). Armed settings that were not touched stay armed and
  add nothing to the history.
- **FR-037**: Two or more armed controls MAY be moved at once, each written from its own touch to
  its own release. A jump of the playhead during playback, the passage of the repeat on Pads
  included (014 FR-053), MUST end the stretch being written at the place playback left; a control
  that is still held begins a new stretch at the new place.
- **FR-038**: While a count-in or a take runs (010 FR-018), adding, moving, bending and removing
  points, the point bar, "Select all", "Clear automation" and "Record moves" MUST be unavailable,
  and the start of a count-in MUST disarm every armed setting. Opening and closing lanes, choosing
  the setting a lane shows, the automation switch and changes by hand (FR-041) MUST keep working,
  as mute and solo do. Automation plays during a take as at any other time, and a take holds the
  input alone, as feature 013 defines.

**Marks, and controls that move**

- **FR-039**: Every control of FR-008 MUST show the state of its setting's automation by a mark
  that differs in shape and not in colour alone: a filled dot beside the control's name or value
  while the setting has a curve that is on; the same dot hollow, a ring, while its curve is off;
  and a ring around the control in the record colour while the setting is armed. A control whose
  setting has no curve and is not armed MUST show no mark and look exactly as it did before this
  feature, and no strip, card or header MUST change its layout for a mark. The mark is not a target
  of its own: the control's menu is the way from a mark to its lane. The same marks MUST stand in
  the list of FR-012.
- **FR-040**: While a setting follows its curve, every control and readout of it that is on show
  MUST show the curve's value at the playhead: the fader and its readout, the pan knob, the
  expanded header's readouts, the settings' sliders, the transport bar's master volume, an effect's
  knob, and the handle and the curve of its plot. During playback they MUST move at the display's
  rate and MUST NOT trail the sound by more than 50 ms; with playback stopped they follow the
  playhead when it is moved. A screen reader MUST NOT announce these movements by itself; it reads
  the present value when the control is focused.

**The hand and the curve**

- **FR-041**: A change by hand of a setting whose automation is on (a drag of any of its controls
  or of a plot's handle, a double tap that returns it to its default, a key or wheel step, a
  preset, "Reset to default", and any other action of features 009, 012 and 013 that sets its
  value), made while that setting is not being written (FR-032), MUST apply as it always does and
  stay; MUST switch that setting's automation off with its curve kept (FR-042); and MUST show a
  message that names the setting ("Automation off: Volume, Track 1"; for more than two settings
  their number) with a "Turn on" action, which switches the named settings' automation on again as
  one undo step for as long as the message is shown, whatever was edited meanwhile. The change and
  the switching off are one undo step. A touch that changes nothing switches nothing off, and where
  one action sets several settings only those it changed are switched off. A control MUST never be
  unavailable, spring back or move against the finger because its setting is automated (confirmed
  in the clarification session of 2026-12-22).
- **FR-042**: Every setting with a curve MUST have an **automation switch**, on at first: in the
  lane's header, in the control's menu and as the "Turn on" of FR-041. While it is off the curve is
  kept, drawn grey, and plays nothing, and the setting is a plain setting at the value it had when
  the switch went off. When it goes on, the setting follows its curve again: its value MUST reach
  the curve's value at the playhead within 50 ms, without a click, and its controls glide there.
  The switch is part of the project (FR-060). A curve that is off MAY be edited in its lane, which
  changes nothing that is heard.
- **FR-043**: While a setting's automation is on, its control MUST show and set the curve's value
  and nothing else: there is no offset or trim on top of a curve. A whole curve is raised or
  lowered by selecting its points and stepping or dragging them (FR-024, FR-028).
- **FR-044**: "Clear automation", in a lane's menu and in a control's menu, MUST remove the
  setting's curve at once, without a confirmation: the setting keeps the value it had at that
  moment, its controls lose their mark, an open lane shows the dashed line again, and a message
  offers Undo.

**The sound**

- **FR-045**: Between two points the value MUST move along the control's own travel: a straight
  stretch is the control moved at an even speed, so that a volume fade drawn as a straight line
  sounds as the fader pushed evenly does and a frequency sweep passes every octave in the same
  time; a bent stretch is the same movement, eased. What a lane draws MUST be what is heard
  (SC-003). Before the first point a setting has the first point's value, and after the last point
  the last one's.
- **FR-046**: A change MUST be heard at its place in the song: a sudden change begins within 1 ms
  of its place, and a ramp passes every value within 1 ms of where the lane draws it, on every
  device, whatever the size of the blocks the device asks for and whatever else is sounding.
- **FR-047**: Automation MUST never be heard as a click, a step or zipper noise. A ramp MUST change
  the sound smoothly however steep it is, and a sudden change MUST be spread over a few
  milliseconds and be complete within 20 ms, as a control moved by hand is (012 FR-031, 013
  FR-050). A setting whose quick change has a sound of its own, such as a delay's time, changes as
  feature 013 defines for a move by hand.
- **FR-048**: When playback starts, when the playhead is moved during playback and at each passage
  of the repeat on Pads, every setting whose automation is on MUST have its curve's value for the
  new place from the first sound heard there, reached with the smoothing of FR-047 and not by a
  glide from another place's value. The settings FR-047 excepts (a delay's time, a reverb's
  pre-delay) glide as feature 013 defines when the playhead jumps during playback, and are exact
  from the first sound when playback starts.
- **FR-049**: A point's place MUST be kept in beats (constitution, Principle V). When the project's
  tempo changes, every point MUST stay on its bar and beat, as a clip's start does, and a change of
  the time signature MUST move a point no more than it moves a clip.
- **FR-050**: A curve MUST keep running while its track is muted or silenced by another track's
  solo, while its effect, its band or its rack is switched off, on every destination and in the
  background (009 FR-008); nothing of it is heard until the sound it acts on is. A curve of a
  setting that its effect is not using at the moment (the gain of a band whose type is a cut; a
  delay's free time while "Sync" is on) MUST be kept, drawn grey with a line in the lane's header
  that says why, and play nothing until the setting is in use again.
- **FR-051**: The same project MUST sound the same on both platforms, and whatever plays the
  project, now or in a later feature, MUST apply every curve that is on and no curve that is off.
- **FR-052**: A project MAY carry a curve on every setting of FR-002 of every track and of the
  master. The reference devices MUST play the load project of SC-007 without a dropout, and a curve
  whose setting does not change over a stretch MUST cost no more there than a plain setting does.
  When a device cannot keep up, the notice of 013 FR-056 applies; the app MUST NOT skip, thin or
  switch off automation by itself.

**Layout, input and motion**

- **FR-053**: An open lane MUST be at least 168 dp tall in windows at least 480 dp tall and at
  least 112 dp in shorter ones. In windows narrower than 840 dp the lane's header MUST be a strip
  between the track's own header strip and the lane; in windows shorter than 480 dp it MUST take
  the place of the track's header strip while the lane is open, showing the track's colour and name
  before the setting's, so that the ruler, the header, the lane and the transport bar are in view
  together. On a phone held upright, at the default font size, the ruler, the open lane with both
  strips and at least one other track MUST be visible above the transport bar. In windows 840 dp or
  wider that are at least 480 dp tall the lane's controls MUST stand in the track's header in the
  header column (009 FR-055), under the track's own; a wider window that is shorter than 480 dp has
  the strip of the shorter windows. A point's touch area MUST be at least 44 dp in each direction
  around a smaller drawn point. Nothing MUST clip, overlap or hide behind a bar at any width, at
  the largest font size included, and a lane MUST NOT grow taller with the font. The user cannot
  change a lane's height in this feature.
- **FR-054**: The lane MUST work in every window that feature 011 supports. An open lane, the
  setting it shows and its selection MUST survive a resize, a rotation and a fold, subject to
  FR-005; a drag in progress MUST continue, or end with the point's value and place kept as one
  undo step.
- **FR-055**: On Timeline the key "U" MUST open or close the lane of the selected track, and "N"
  MUST add a point at the playhead, on the line, in that lane. Tab MUST go from the lane's header
  to the lane, which is one stop; inside it the points are walked in the order of time. With a
  point in focus: Left and Right move the focus to the point before and after; Enter and Space
  select it, and with Shift extend the selection to it; Up and Down change its value by one step
  and Page Up and Page Down by one page (013 FR-019); Shift with Left and Right moves it one grid
  step earlier or later; Delete and Backspace remove it; the platform's select-all selects every
  point; Escape clears the selection and, with nothing selected, closes the lane. A bend handle in
  focus answers Up and Down. The keyboard's menu key, where the keyboard has one, opens the menu of
  a focused control (FR-008). The shortcut sheet (011 FR-022) MUST list these in an "Automation"
  group under Timeline.
- **FR-056**: With a pointer (011 FR-012 to FR-016): a press on a point and a drag MUST move it at
  once, without a long press; a click on the line MUST add a point, and a press on the line and a
  drag MUST add one and move it in the same movement; a press on the lane away from the line and a
  drag MUST mark a stretch (FR-028), and a click on a point with Shift held MUST extend the
  selection to that point; a double click on a point MUST remove it; a secondary click on a point
  MUST open a menu with "Delete", and one on the lane the lane's menu with "Add point here"; the
  wheel and the trackpad scroll and zoom the timeline as everywhere; Escape during a drag MUST put
  the point back. Hovering MUST show the value and the place under the pointer and draw the point
  under it larger.
- **FR-057**: A lane MUST open and close by its row growing and shrinking over the design system's
  standard transition time, the clips dimming and the other rows moving in the same time. A point's
  growth on selection, the readout, the point bar, a curve turning grey and a control gliding to
  its curve (FR-042) follow feature 013's rules of motion (its FR-043 to FR-049): what is dragged
  is never eased, what jumps glides. Under the system's reduce-motion setting each of these MUST be
  complete on the next frame. The app adds no setting for haptics; a point that settles on the
  default or on a grid line MAY give the system's light tick.
- **FR-058**: A lane MUST be a group named with its track, its setting, its number of points and
  its state ("Track 1, Volume automation, 4 points, on"), offering "Add point at playhead". The
  header's controls MUST be buttons and a switch with names and states. Every point MUST be an
  adjustable element named with its number among the points, its place and its value, whose adjust
  gestures change the value by a step and whose actions are "Move earlier", "Move later", "Add
  point after", "Select up to here" and "Delete"; a point that stands closer than 12 dp to the one
  before it at the present zoom MAY share that point's element until the user zooms in, and every
  point MUST still be reached with the keys (FR-055); a bend MUST be an adjustable element named
  with its two points. The marks of FR-039 MUST be part of their controls' names ("automated",
  "automation off", "armed"). The messages of FR-020, FR-030, FR-036, FR-041 and FR-044 MUST be
  announced. Everything a drag does in a lane MUST also be possible without a drag.
- **FR-059**: An open lane without points MUST show one line of help beside its dashed line ("Tap
  the line to add a point"), which leaves when the first point is added. The feature MUST NOT add
  tutorials, coach marks or dialogs.

**The project and the device**

- **FR-060**: The project document (009 FR-049) MUST carry, for every track and for the master, its
  curves: for each, the setting it belongs to (the volume, the pan, or an effect by its stable
  identifier with the setting's name), its automation switch, and its points in order, each with
  its place in beats, its value in the setting's own unit and the bend of the stretch that follows
  it. Values MUST be stored in units and never as a fraction of a control's travel. A document
  written before this feature MUST open without curves; the format's version and its migration
  follow 009 FR-046. A curve for a setting that the reading version does not know MUST be kept as
  it was read and written back unchanged, as an unknown effect is (013 FR-038); it plays nothing
  and is not listed. Nothing of FR-062 is in the document.
- **FR-061**: A curve MUST live with what it belongs to. Deleting a track or removing an effect
  removes its curves in the same undo step, and Undo brings them back; moving an effect within its
  rack keeps them; a preset and "Reset to default" keep the curves and switch off those of the
  settings they change (FR-041). A preset MUST NOT carry or change a curve.
- **FR-062**: Which lanes are open, the setting each shows, the selection and the armed settings
  MUST NOT be part of the project or of the undo history. The setting a lane showed last MUST be
  remembered for each track while the project is open. A project MUST open with every lane closed
  and nothing armed.
- **FR-063**: The feature MUST deliver screenshots, on Android and on the iOS simulator, of: a lane
  on Volume with a fade at 360 dp; a lane without points; a selected point with its readout and the
  point bar; a bent stretch with its handle; a stretch of points selected; the list of FR-012 with
  one effect opened; a lane whose automation is off; a pass being written with the mixer at its
  half height; the Master row; a mixer strip, an effect's card and an expanded header showing the
  three marks; a phone held sideways; a tablet with three lanes open; a foldable; a desktop window;
  and a lane at the largest font size. The plan syncs the designed states to the Tembra Audio
  Stitch project and adds the lane's parts to `DESIGN.md`, as the earlier features did, after the
  owner has seen them.
- **FR-064**: The demo project MUST NOT gain automation, so that the journeys of the earlier
  features keep their histories; the `automation` journey makes its own.
- **FR-065**: This feature MUST NOT include: automation of the switches and choices of FR-003, of
  the tempo or the time signature, of a drum track's kit, swing or sounds, or of anything of a
  clip; curves that belong to a clip or a pattern, or that move with clips; more than one setting
  on show in a lane, or more than one lane for a track; a switch for all the automation of a track
  or of the project; recording modes (latch, write, trim) and an offset on top of a curve; drawing
  a curve freehand; stepped, S-shaped or other shapes of a stretch; copy, cut and paste of points,
  and copying a curve to another setting or track; a typed value or place; a setting for the
  thinning or for the return; a lane height set by the user; a snap of its own; automation shown or
  edited on Pads; hardware controllers and MIDI; a setting moved by a repeating shape or by the
  level of a sound; fades on clips; a new destination or any change to the navigation; and any
  change to the mixer, the racks, the track headers or Timeline beyond the marks, the controls'
  menu, the two menu entries, the dot, the keys and the lane.

### Performance instrumentation declared by this feature

- Journeys added: one new journey, `automation`, on both platforms: open Projects, open the demo
  project from its card, play, choose "Automation" in the first track's menu, tap the line at two
  places, drag the first point to the foot and back over two seconds, step it four times with the
  point bar, drag the bend handle up and down, mark both points with a held touch and a drag and
  move them, open the list and choose Pan, add four points, close the lane; open the mixer, choose
  "Record moves" in the first fader's menu, ride the fader over two bars and release, pause, tap
  "Show", play across the written stretch, move the fader by hand, tap "Turn on"; choose "Effects"
  in the first track's menu, add a Reverb, choose "Record moves" in its Mix knob's menu, play, turn
  the knob and release, pause; choose "Master automation", add two points, close the row; undo
  until the project is as it was, and skip to the start. A second phase, `automation-load`, opens
  the load project of SC-007 and plays it for thirty seconds with a lane open while a point is
  dragged. The `stress`, `timeline`, `recording`, `mixer`, `effects` and `pads` journeys are not
  changed, so their histories stay comparable.
- Sections added to the catalogue (an automation family; the engine family for the last): lane open
  (the menu choice to the first frame with the lane drawn), point add (the tap to the frame that
  shows the point), point drag (the per-frame cost of a drag of one point and of a selection of a
  hundred), lane frame (the per-frame cost of an open lane, and of the controls that move with
  curves, during playback), write frame (the per-frame cost while a move is written and its curve
  grows), pass end (the pause to the frame that shows the thinned curve), edit to sound (a point's
  change to the first block that reflects it, FR-029), and, for the engine's own test target rather
  than the device sessions, automation render (one block of a track with curves on its volume, its
  pan and eight settings of its effects).
- Counters added: late changes (changes of a curve that could not begin at their place, FR-046;
  expected zero) and the highest number of curves playing at once, beside feature 009's underruns
  and starvation, feature 013's broken output and the peak callback load, which are read during
  both phases from the existing counters.
- Anchors: the track menu's "Automation", the overflow menu's "Master automation", every lane, its
  header's name button, switch, "Record moves", menu and menu entries and Close, every entry of the
  list, every point, every bend handle, the point bar's buttons, the actions "Show", "Turn on" and
  "Undo" of the messages, and every entry of a control's menu carry stable identifiers; a control's
  mark is readable as that control's state.
- Baseline profile: Timeline is a primary destination and this feature adds main interactions to
  it, so the Android baseline profile MUST be regenerated and committed in this feature (feature
  008's rule).
- After the merge the feature MUST be measured with a labelled session on every available device
  and simulator; the report is pull-request evidence. The startup family MUST NOT regress by more
  than the gate, the point drag, lane frame and write frame sections MUST stay within one frame on
  the reference devices, and the counters MUST read zero underruns, zero starvation and zero late
  changes there. A target the pipeline cannot measure is named with the reason; simulators are
  measured as non-reference series, without gates.

### Key Entities

- **Automation curve**: belongs to one setting of one track or of the master; an ordered row of
  points and an automation switch. A setting has at most one. Part of the project.
- **Point**: a place in the song, in beats; a value in the setting's own unit; and the bend of the
  stretch that follows it. At most two points share a place.
- **Automatable setting**: a track's volume or pan, the master volume, or one setting of one effect
  that has a knob; it has a range, a travel, a unit, a default and a step, all defined by the
  earlier features.
- **Automation lane** (view state): for a track or for the master, whether it is open, the setting
  it shows and the selected points. Not part of the project.
- **Master row** (view state): the row that carries the master's lane while it is open.
- **Armed setting** (view state): a setting whose moves the next playback writes. Not part of the
  project.
- **Pass**: what one stretch of playback wrote into the curves of the armed settings that were
  moved; one undo step.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: A user who has never seen the feature makes a track fade in over four bars within 60
  seconds on a phone 360 dp wide, without instructions (observed with five users; four of five
  succeed).
- **SC-002**: With a lane open on a curve of twenty points, one minute of scrolling, flinging and
  zooming the timeline by the same five users adds, moves and removes no point; in an automated run
  of 1,000 scroll, fling and pinch gestures that start in a lane, the project does not change.
- **SC-003**: What is drawn is what is heard: on rendered sound the value of an automated setting
  at any place is within 0.5 dB of the value its lane shows there for decibel settings and within 1
  % of the control's travel for the others, on straight and on bent stretches, and the same project
  rendered on the two platforms agrees within 0.1 dB.
- **SC-004**: A recorded pass plays as it was performed: after the thinning the curve is within 1 %
  of the control's travel of the recorded moves at every place and no more than 20 ms early or late
  (one of the device's blocks, where a block is longer than 20 ms), a steady sweep of a control
  over two bars is kept in eight points or fewer, and no pass keeps more than sixteen points for a
  bar; where a bar's moves cannot be kept within 1 % in sixteen points, the sixteen points hold.
- **SC-005**: A sudden change is heard within 1 ms of its place on every device and at every block
  size the devices use, and playback that starts inside a fade has the fade's level within 0.5 dB
  in its first 10 ms; no click, step or zipper noise is heard or found on recordings of a
  one-second ramp across the whole range, and of a sudden change across the whole range, of every
  automatable setting.
- **SC-006**: With the project playing, a drag of a point, a drag of a hundred selected points, the
  curve that grows during a pass and the controls that move with curves stay within the performance
  gate and within one frame of the display (16.7 ms at 60 Hz, 8.3 ms at 120 Hz) on the reference
  devices.
- **SC-007**: The load project (the load project of feature 013 with a curve of 64 points on the
  volume, on the pan and on two effect settings of every track and on the master volume: 33 curves,
  one of which, the eighth track's volume, has 400 points for the drag of SC-006) plays for ten
  minutes on both reference devices with a lane open while a point is dragged, with zero underruns,
  zero starvation, no audible dropout and a peak callback load below 70 %.
- **SC-008**: Every automation edit survives undo, redo, save and reopen: a project with curves,
  saved and reopened on the same or on the other platform, has the same curves exactly, and 200
  randomised edits (points, bends, passes, switches, clears, effects moved and removed) followed by
  as many undos return the project to its first state exactly (an automated test).
- **SC-009**: The hand always wins: in 200 randomised changes by hand of automated settings, the
  control never moves against the change, exactly the changed settings' automation is switched off
  with every curve kept, and one Undo restores the value and the switch (an automated test); no
  control of the app is unavailable at any time because its setting is automated.
- **SC-010**: The marks on the controls, the counts in the two menu entries, the dot, the list and
  the lanes never disagree with the project in 200 randomised edits (an automated test), and a user
  asked to find and remove a curve that someone else recorded does so within 60 seconds (four of
  five).
- **SC-011**: After the tempo is changed from 124 to 160 and to 90 BPM, every point is on the same
  beat exactly, and after 100 moves, splits and deletions of clips on a track with curves, the
  curves are unchanged (an automated test).
- **SC-012**: The screenshot set of FR-063 shows no clipped text, no overlap and no control under a
  bar at 360 dp, sideways, on the tablet, the foldable and the desktop window, at the default and
  the largest font size, and every target in it is at least 44 dp in each direction.
- **SC-013**: Every action of the feature can be completed with a pointer alone, with the keyboard
  alone and with TalkBack and VoiceOver, without any drag where the user chooses so, and every
  point is announced with its track, its setting, its number, its place and its value.
- **SC-014**: A review of the feature finds no curve, point, handle or line of a lane that is drawn
  or measured by other means than the curve toolkit, and the toolkit's own tests still pass with
  the figures of 013 FR-041 on both platforms.
- **SC-015**: After the merge, the labelled performance session shows the startup family within the
  gate, the point drag, lane frame and write frame sections within one frame on the reference
  devices, and zero underruns, zero starvation and zero late changes.

## Assumptions

- **Simple first.** The owner asks for automation that is easy on a phone and not overwhelming, so
  every choice between two conventions took the one with fewer things to learn: one kind of
  automation, one lane for a track, one setting on show, one way to add a point, one shape of bend,
  one way to record, no modes. FR-065 lists what was left out; each item can be added later without
  changing what is built here.
- **The hand wins.** Three conventions exist for a hand on an automated control: the control is
  dead or springs back (the most repeated complaint found), the hand takes over until the curve is
  given back (Ableton Live, Bitwig, n-Track's knobs), and the control becomes an offset on top of
  the curve (REAPER, n-Track's faders). The second is chosen, and confirmed by the owner in the
  clarification session of 2026-12-22, because nothing ever moves against the finger and the state
  is shown on the control itself. The third, which one user praises, needs a second value for every
  setting and an explanation of two layers; it stays out (FR-043).
- **Automation stays in place when clips move.** Where a desktop DAW documents its default,
  automation follows the clip; Logic Pro for iPad keeps it in place. Here Timeline has neither
  multi-selection nor copies of audio clips, clips rarely move once a song is arranged, and a rule
  without exceptions was preferred to a switch whose gaps users of two apps report. The owner
  confirmed it in the clarification session of 2026-12-22; "automation follows clips" can be added
  as a switch later.
- **Switches are not automated.** Mute and an effect's switch are common automation on the desktop.
  A volume curve with a sudden change (FR-026) does what a mute curve does, and leaving switches
  out removes stepped curves and a second kind of lane from the first version, as the owner decided
  in the clarification session of 2026-12-22.
- **Recording needs arming, and arming ends with the pass.** A recording that starts whenever any
  control is touched during playback would turn every adjustment into automation; a switch left on
  is how users of another app lost a take. The cost is two taps before each new pass, which the
  owner accepted in the clarification session of 2026-12-22.
- **A held touch opens a control's menu.** It is the touch equivalent of the secondary click the
  app already uses for menus (011 FR-012), and one other app uses it for exactly this. FR-008 keeps
  a resting finger from being held up; the lane's header offers the same commands without it.
- **Pan is drawn with right at the top**, so that up is the knob turned clockwise and the key that
  raises the value; the apps compared disagree on this.
- **No typed values.** No fader or knob of the app takes a typed value yet; the point bar's steps
  reach every value a knob's keys reach.
- **The thinning has no setting**; SC-004 bounds what it may change. Four thousand points to a
  curve (FR-020) is a bound for testing, far above what a thinned song holds.
- **The latency of effects.** Feature 013 keeps a rack within a millisecond of a track without
  effects (its SC-006), so a curve is in time with its track's sound without further alignment.
- **The lane's look** comes from the design system's plot, curve and handle and from the owner's
  mockup; nothing existing is restyled. The plan designs the lane's states, and the Stitch project
  and `DESIGN.md` follow after the owner has seen them built.
- **Feature 014 as specified.** This specification was written while the drum sequencer is being
  implemented and relies on its specification (drum tracks, pattern clips, Pads with the transport
  bar and the repeat), not on its code.
- **Reference devices, the performance gate, the frame and audio counters** are those of features
  007 to 009 (the Pixel 6 Pro and the iPhone 14 of the performance pipeline).
- **Later features** this one prepares for: loops and speed (a loop region replays its curves; a
  speed change keeps points on their beats), collaboration (the curves travel in the project
  document), and, as additions to automation itself, switches, curves that follow clips, copy and
  paste, freehand drawing and typed values.
- **Dark theme only, English only, left-to-right**, as in the earlier features.
- **Branch.** `015-automation` was created from `014-drum-sequencer` at `4432a3d4` by the spec-kit
  git extension on 2026-12-22, in a worktree of its own (`.claude/worktrees/automation`), while
  feature 014 is implemented in the main checkout; nothing of feature 014 is touched here.
