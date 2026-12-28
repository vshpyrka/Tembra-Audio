# Feature Specification: Drum Sequencer

**Feature Branch**: `014-drum-sequencer`

**Created**: 2026-12-07

**Status**: Draft

**Input**: User description: "I would like you to start specifying the functionality for a drum
sequencer in the app. I would like to be able to open the drum sequencer in the app and also add
it as a track to my timeline. Please do research if needed of the best practices and ways how to
implement the drum sequencer and how most popular apps are using them. I would like you to focus
on the ease of use, so it should be mobile-friendly functionality, so it should be fairly easy to
use in the app on mobile phone and tablet device. You can also take a look to Google Stage to get
some sort of inspiration about how to visualize such things."

## What the design and the sources show *(evidence for every decision below)*

Reviewed on 2026-12-07:

- **Google Stitch.** The request's "Google Stage" is read as Google Stitch, where the project's
  designs live (the metronome's request, spec 004, used the same words for it); a search found no
  Google product called Stage that concerns music. The Tembra Audio Stitch project
  (`16693028110420337061`, the migrated copy) was listed live on 2026-12-07: of its 38 screens two
  belong to this feature, "Tembra Audio - Drum Sequencer v3" (`11426807201421894672`, phone) and
  "Tembra Audio - Drum Sequencer (Tablet) v3" (`15145490128983744968`), the same screens as the
  export under `design/stitch/screens/drum-sequencer/phone` and `/tablet`. The project holds no
  other screen of a sequencer: no kit picker, no pattern on the timeline, no drum track, no
  landscape or foldable form. The original project `12040171611712589599` no longer answers.
- `design/stitch/DESIGN.md` ("Trigger Matrix / Drum Pads", the 44 px minimum touch target, the
  wine pad colours of `theme.json`) and `design/stitch/README.md`, which records that the phone
  screen uses a palette of its own and step colours that are not in the design system.
- The constitution as it stood before this feature's amendment (v1.3.7): Pads is a primary
  destination and a DAW screen that carries the transport bar, as Timeline does. Specs 002, 009,
  010 and 013 each left Pads to its own feature.
- Research of 2026-12-07 into how the most used apps build a drum step sequencer and how they
  cope with a phone screen. The facts in the second table come from the makers' own guides unless
  a source is marked as read in excerpts only; the sources are listed under the table.

### The two concept screens

| Element | Where it appears | Verdict |
|---|---|---|
| Title "Drum Sequencer" with a back arrow | Both screens | **Kept** as what the Pads destination shows. The arrow is not drawn: Pads is a destination, and the system Back action returns to Timeline as from every destination (feature 002) |
| "Record to Timeline" button | Both screens | **Not followed**, by the owner's decision of 2026-12-07 (Clarifications): a beat lives in the open project and is on the timeline from the moment it exists, so there is nothing to record or transfer. In the button's place the screen says where the pattern lies on the timeline and lets its length there be changed (FR-030) |
| Kit picker "808 & 909 Hybrid Lab" | Both screens | **Kept** as the kit picker (FR-045). The name is not used: it carries another maker's product names. The four kits are named by character (FR-044) |
| "Kick Sequencer" with a drop-down, and one sound's steps as a matrix of large pads | Phone | **Kept** as the focus form (FR-032): one sound at a time on large pads. The drop-down becomes eight sound pads that also play their sound, and an overview of all eight sounds is added, because the concept hides how the kick, snare and hats line up |
| The matrix: eight pads to a row, four rows, each about 38 dp at phone width | Phone | **Changed**: four pads to a row, one bar, so that every pad is at least 44 dp (the design system's own minimum) and every row is one beat (FR-032) |
| Pads in three shades (bright, mid and dim wine) | Phone | **Kept** as the three levels of a hit: Accent, Normal, Soft (FR-026, FR-040) |
| "124 BPM" pill | Both screens | **Kept**: the project tempo pill of Timeline (009 FR-036), on the sequencer's toolbar |
| "Swing 16%" | Both screens | **Kept**: one swing amount per drum track, 0 to 100 % (FR-050) |
| A playhead line across the grid | Both screens | **Kept** as the lit column of the step that is sounding (FR-043) |
| A grid of four rows by sixteen steps under a header "4 Drum Tracks", "M / S" and the numbers 1 to 16 in four groups | Tablet | **Kept** as the grid form with eight sounds, M and S per sound and the beats marked (FR-033). "Drum tracks" there are the kit's sounds; in this specification a drum track is the track on Timeline |
| Rows "Kick 48Hz • −0.8dB", "Snare 185Hz • −1.2dB", "Clap Stereo • −2.5dB", "Closed Hat Tight • −4.0dB" with a glyph each | Tablet | The name, the glyph and a level per sound are **kept** (FR-048). The pitch and character captions are **excluded**: a sound has no tuning or variants in this feature |
| A number from 60 to 127 on every lit step, with brightness to match | Tablet | **Not followed**, by the owner's decision (Clarifications): three named levels drawn by how full the step is, without numbers (FR-040). 127 loudness values cannot be set or read on a step the size of a fingertip, BandLab's drum machine uses three, and the app's own metronome already teaches three levels |
| Rows in pink, lavender, amber and cyan | Tablet | **Not followed**: amber and cyan are not in the design system (`README.md` records the drift). Sounds are told apart by name, glyph and place; hits use the design system's pad colours (FR-070) |
| "Sound Pads · 12 Categories" (Bass, Drums, Piano, Rock, …) under the grid | Both screens | **Excluded**: it is the loop library of the later "loops and speed" feature, not part of a drum sequencer |
| Transport bar: volume, rewind, play, forward, "00:04.25 / 00:32.00", "1x", a menu | Both screens | **Kept** as Timeline's transport bar without Record (FR-003). The speed pill stays excluded, as feature 009 decided |
| Navigation bar with Pads lit, and an Effects item | Both screens | Pads is **kept**: it joins the navigation with this feature, as feature 002 planned (FR-001). Effects is not a destination (constitution v1.3.6) |
| A drum track or a pattern on Timeline | No screen | **Designed here** (FR-007 to FR-024) |
| Phone landscape, a short window, a window resized across the forms | No screen | **Designed here** (FR-031 to FR-036) |
| Any motion | No screen; Stitch screens are still images | **Designed here** (FR-043, FR-068) |

### What the most used apps do

| Convention | Who does it | Decision here |
|---|---|---|
| Rows are sounds, columns are steps, a tap switches a step on or off, and the pattern loops while it is edited | GarageBand, Logic Pro for iPad, BandLab, FL Studio Mobile, Soundtrap | **Followed** (FR-037, FR-053) |
| One bar of sixteen sixteenth-note steps in 4/4, drawn in groups of four; Apple's two apps give 3/4 and 6/8 twelve steps | All of them; GarageBand and Logic for the other signatures | **Followed**: a step is a sixteenth note and a bar has as many steps as the project's signature holds (FR-025) |
| A pattern longer than a bar is shown a section at a time with an overview, never shrunk; BandLab offers 1, 2 or 4 bars | GarageBand, Logic, BandLab | **Followed**: 1, 2 or 4 bars, a page per bar (FR-025, FR-034) |
| Making a pattern longer copies the steps it already has | Logic | **Followed** (FR-027) |
| A drag paints or erases several steps | GarageBand ("in any direction"), Splice Beat Maker | **Followed** along one row; which of the two a drag does is decided by its first step (FR-038; no source states that rule, it is designed here) |
| Loudness of a hit: three levels by tapping (BandLab), or a separate mode in which a drag sets 1 to 127 (GarageBand, Logic, FL Studio Mobile, Koala) | As named | **Three levels, in a mode of their own** (FR-039) |
| Swing is one amount for the instrument; BandLab's applies to all its patterns. Two scales exist: 50 % straight to about 75 % (Linn and the MPC, 66 % a triplet) and 0 % straight | BandLab, GarageBand, Logic; Roger Linn's own account | **One amount per drum track on the 0 to 100 % scale** the design shows, 100 % the triplet (FR-050) |
| The pattern stays an editable pattern in a region of the timeline | Logic, BandLab, FL Studio Mobile | **Followed** (FR-014). GarageBand instead has the user press Record while the sequencer plays, which writes a region on the track: the model of the concept's "Record to Timeline" |
| Copies of a pattern: Logic's regions are each their own; BandLab places lettered patterns A to H | As named | **Each pattern clip owns its pattern** (FR-014), by the owner's decision (Clarifications): a change in the chorus never changes the verse by surprise |
| A region longer than its pattern repeats it; BandLab's phone menu loops a region 4, 8 or 16 times; FL's clips loop when their data runs out and are resized by a handle | Logic, BandLab, FL Studio Mobile | **Followed**: the clip repeats its pattern to its end, set by a handle (FR-016, FR-020) |
| Ready-made patterns to start from | GarageBand, BandLab ("pre-made or Empty"), Splice (featured beats) | **Followed** as "Beats" (FR-058) |
| "Fill every step / each 2 / each 4" and "Clear" for a row | FL Studio Mobile | **Followed** (FR-059) |
| Phones: a user of FL Studio Mobile found the step buttons "far too small… impossible to just turn one button on"; Android asks for 48 dp targets, Apple for 44 pt; sixteen steps beside a label leave 19 to 23 dp each on a phone held upright. Small devices answer with fewer, larger keys: sixteen step keys in a 4 × 4 block (Teenage Engineering PO-12), half a pattern at a time (Novation Circuit, read in an excerpt) | As named | **The focus form** on any window where a bar does not fit at a touchable size (FR-031, FR-032) |
| Chrome Music Lab's Rhythm and Song Maker (Google): a small grid, no settings, a tap adds and a tap removes, and something on screen moves with every sound | Google | The same first minute: the first tap makes a sound (FR-041) and a step lights when it plays (FR-043) |
| Finger drumming recorded into the pattern, snapped to the grid | Koala, Logic ("Live Record"), FL Studio Mobile, Ableton Note | **Not in this feature**, by the owner's decision (Clarifications); sounds are played by tapping (FR-046) |
| Chance, note repeat, a length or a step rate per row, playback direction, a dice button | GarageBand, Logic | **Excluded**: every app that has them places them behind the basic grid (FR-075) |
| The user's own samples | FL Studio Mobile, Koala, Ableton Note; BandLab only on a separate sampler track | **Excluded** (FR-075) |
| Each step is a switch that names its sound, place and state; arrow keys move, nothing is spoken for the playhead | W3C grid pattern; Android's guidance on semantics | **Followed** (FR-066, FR-067) |

Sources (read 2026-12-07): Apple, GarageBand for iPhone and iPad User Guides, "Use the Beat
Sequencer" (`support.apple.com/guide/garageband-iphone/chs2fd3ab74e/ios`) and
`support.apple.com/en-us/101954`; Apple, Logic Pro for iPad User Guide, Step Sequencer chapters
(`support.apple.com/guide/logicpro-ipad/`); BandLab, "Using the Drum Machine" and "Looping
Regions" (`help.bandlab.com`, search excerpts only: the pages refuse automated reading) and
`blog.bandlab.com/introduction-to-drum-machine-online-sequencer`; Image-Line, FL Studio Mobile
manual, Editors and Playlist, and its forum (`forum.image-line.com/viewtopic.php?p=798316`, a
complaint of 2013); Soundtrap (`blog.soundtrap.com/online-sequencer-for-song-and-beat-making`;
its support pages in excerpts only); Ableton Note manual (`ableton.com/en/note/manual`); Koala
Sampler documentation (`metawork-studio.github.io/koala-documentation`); Teenage Engineering,
PO-12 guide; Splice Beat Maker (`splice.com/sounds/beatmaker`); Roger Linn on swing
(`attackmagazine.com/features/interview/roger-linn-swing-groove-magic-mpc-timing`); Chrome Music
Lab (`musiclab.chromeexperiments.com/About`, and lesson plans describing Rhythm, whose own page
could not be read); Novation's Circuit Tracks guide (an excerpt); Android accessibility help on
touch targets, Apple Human Interface Guidelines, WCAG 2.2 (2.5.7 dragging, 2.5.8 target size,
1.4.1 colour), the W3C grid pattern, and "An update on Android's audio latency" (Android
Developers Blog, March 2021). Everything said
here of BandLab's drum machine (three levels, 1, 2 or 4 bars, one swing, the loop menu) and
Logic's statement that every pattern region is a sequencer of its own rest on excerpts of pages
that refused to be read in full. What a phone shows at once in BandLab and Soundtrap, and whether
BandLab's lettered patterns stay linked after they are placed, could not be verified and are not
relied on.

## Where this feature sits in the build order

Until this feature the constitution's build order (v1.3.7) was: project scaffold, navigation
shell, tuner, metronome, audio spine with transport and timeline (009), recording (010), large
screens and desktop (011), mixer (012), effects (013), automation, loops and speed,
collaboration. It named no drum sequencer. It did name Pads as a primary destination, which no
feature had built, and the owner asks for the sequencer now. **This feature (014) is therefore a
new step between effects and automation; automation becomes feature 015.** It also brings one
narrow part of "loops and speed" forward: playback that repeats a span of bars, on the Pads
destination only (FR-053 to FR-057). Timeline gains no loop region, and the loop library, loop
regions and playback speed keep their place.

The constitution was amended to this through `/speckit-constitution` on 2026-12-07 (v1.5.0),
before the plan: the amendment adds the drum sequencer to the order as the step after effects,
records that the repeat of a pattern's bars on Pads is pulled forward from loops and speed,
states what Pads is (the drum sequencer of the open project) and renumbers automation.
`CLAUDE.md`'s build-order note follows it. It was amended once more on 2026-12-08 (v1.6.0),
after the analysis of this feature's plan: Principle V now names the one kind of position that
is stored as a count, a place inside a drum pattern as its bar and its step and a pattern
clip's offset as whole bars (FR-062). A third amendment the same day (v1.6.1), after the
second analysis, writes down the one exception to "Kotlin tests do not link the real engine":
the engine module's device and simulator tests, which exist to drive the bridge.

Earlier specifications left work to this feature and are amended by it:

- **002** FR-002 (the navigation's five destinations) gains Pads as the fourth of six (FR-001);
  its assumption that Pads joins the navigation with its own feature is fulfilled.
- **009** FR-004 (the transport bar) is also shown on Pads (FR-003); FR-008a (the stop-and-leave
  dialog) does not appear between Timeline and Pads (FR-004); FR-019 ("+ Track") offers two kinds
  of track (FR-007); FR-026 (the track menu) differs for a drum track (FR-011); FR-027 (a clip)
  gains a second kind, the pattern clip (FR-014), to which FR-031 to FR-034 apply as FR-018 to
  FR-024 say; FR-035 (undo) gains this feature's edits (FR-061); FR-044 ("Add audio…") does not
  reach a drum track (FR-012); FR-049 (the project document) gains the drum tracks' content
  (FR-062); FR-057 (keys) gains the keys of FR-020 and FR-066; FR-064's exclusions of pads and of
  a transport bar on Pads end here, while a loop or cycle region on Timeline stays excluded.
- **010** FR-001 (the arm toggle on every header) holds for audio tracks only (FR-010, FR-013);
  FR-008 (Record) never arms a drum track (FR-013); FR-018 (what a running take locks) gains the
  ways into the sequencer (FR-013); Pads is "another destination" for FR-001 and FR-022 there.
- **011** FR-017 (the modifier with 1 to 5) covers six destinations (FR-069); FR-022 (the
  shortcut sheet) gains a Pads group (FR-069); FR-026 (dropped files) treats a drum track's lane
  as empty space (FR-012).
- **012** and **013** are not amended: a drum track is a track, with a strip in the mixer and a
  rack of effects. Feature 013's exclusion of the Pads destination ends here.
- **004** is untouched: the standalone Metronome keeps its own tempo and settings.

## Clarifications

### Session 2026-12-07

- Q: Where should a beat made in the drum sequencer live? → A: In the open project. Pads joins the
  navigation and always edits the drum tracks of the open project, at the project's tempo. A beat
  is on the timeline the moment it exists, and a project without drums gets a drum track in one
  tap. (Not chosen: a separate sketchpad with its own tempo and an "Add to timeline" copy; a
  sequencer reached from Timeline only.)
- Q: When Play is pressed inside the drum sequencer, what should be heard? → A: The pattern's bars
  repeat with every other track sounding in those bars, so that a beat is built against the
  recording; a "Loop" switch on the sequencer turns the repeat off. (Not chosen: the drums
  repeating alone; playing straight through as Timeline does.)
- Q: Should tapping the drum sounds with fingers be recorded into the pattern in this feature? →
  A: No. Tapping a sound plays it at once; hits are entered on the step grid. Recording live taps
  is left to a later feature.
- Q: When the same pattern is used in several places of a song, should editing it in one place
  change it in the others? → A: No. Every pattern clip owns its pattern and "Duplicate" makes a
  separate copy, so that a change in one part of a song never changes another. (Not chosen:
  duplicates that stay linked until made independent; a second command "Duplicate linked".)
- Q: How finely should the loudness of a single hit be set? → A: In three levels, Soft, Normal
  and Accent: a tap in the Level mode moves a hit to the next one, and the step shows the level
  by how full it is, without a number. (Not chosen: the concept's loudness from 1 to 127 set by
  a drag; two levels, Normal and Accent.)
- Q: What should the sequencer show on a tablet held upright, or in a window about 600 to 880 dp
  wide, where sixteen steps do not fit in one row at 44 dp? → A: The focus form, as on a phone,
  with larger pads and a larger overview; the grid form appears only where a whole bar fits in
  one row. (Not chosen: a grid with the bar in two halves, one above the other; a grid showing
  half a bar per page.) The upper figure was set at about 1 010 dp of the sequencer's own
  width on 2026-12-08 (below).

### Session 2026-12-08

Decisions taken by the owner on the findings of `/speckit-analyze` (the recommended option in
each case):

- Q: The constitution said a pattern's hits are stored in beats and the plan stores each hit as
  a bar and a step: which holds? → A: The counts. A step is a sixteenth note whatever the time
  signature is, so a hit stays on its step when the signature changes (FR-028); the constitution
  was amended to say so (v1.6.0) and FR-062 follows. (Not chosen: beat values, rewritten in
  every pattern at each change of signature.)
- Q: From which width is the grid form shown for a 4/4 bar, about 880 dp or about 1 010 dp? →
  A: About 1 010 dp, so that every row keeps its M, S and menu at 44 dp beside the steps
  (FR-031). The figure is the width of the sequencer's own area, beside the navigation rail:
  a window of about 1 110 dp. Tablets held sideways show the grid, and every tablet held
  upright shows the focus form, as the answer of 2026-12-07 said. (This answer was first
  recorded with a 13-inch tablet held upright on the grid's side; the second analysis found
  the rail's 96 dp missing from that sum, and the owner accepted the correction the same day.)
- Q: In which colour is a hit drawn? → A: In the design system's active pad colour, the one pad
  colour that contrasts 3:1 with an empty step (FR-040, FR-070). The look is still shown to the
  owner on the first build.
- Q: What happens when Loop is switched on, or the pattern on show, its length or its clip's
  length changes, just before a repetition ends? → A: The change may take effect one
  repetition later, and what was playing goes on exactly until it does (FR-057). (Not chosen:
  a passage in which the other tracks drop out for an instant.)
- Q: What does a drum track's pads button show when the track has no pattern? → A: That track's
  empty state with "Add pattern", never another track's pattern (FR-005, FR-010).
- Q: When are the kits loaded, and what is heard before they are? → A: When a project with a
  drum track opens, when Pads comes on show or when the first drum track is added, whichever is
  first; ready within a second; Play of a project with a drum track waits while they load, and
  a pad touched earlier is silent (FR-049).

Decisions taken by the owner on the findings of the second `/speckit-analyze` the same day
(again the recommended option in each case):

- Q: A phone held sideways is wide enough for the grid of a 2/4 bar: which form does it show? →
  A: The focus form. The grid also needs a window at least 480 dp tall, so a phone shows the
  focus form in every signature (FR-031).
- Q: What happens to the repeat when the clip of the pattern on show is made shorter, or moved,
  so that the playhead is no longer inside it? → A: The repetition that is sounding ends, then
  playback continues at the clip's start (FR-055).
- Q: The constitution said that Kotlin tests do not link the real engine, and the tests of the
  bridge do: which holds? → A: Both. The constitution was amended (v1.6.1) to name the engine
  module's device and simulator tests as the one exception.

## User Scenarios & Testing *(mandatory)*

Words used below. A **drum track** is a track of the project that plays drum sounds instead of
audio files. A **kit** is its set of eight sounds. A **pattern** is a short beat of one, two or
four bars, divided into **steps** of a sixteenth note; a sound that plays on a step is a **hit**.
A **pattern clip** is the block on the drum track's lane that holds one pattern and repeats it
for as long as the block is. The **drum sequencer** is the screen of the Pads destination, where
a pattern is edited.

### User Story 1 - Make a beat in a minute (Priority: P1)

A guitarist who has never programmed drums opens Pads. The screen says the project has no drums
yet and offers one button. They tap it and see eight drum sounds and a row of large empty steps.
They tap a step: the kick sounds and the step lights. They tap three more, press play, and the
beat repeats while the guitar they recorded plays along. They add a snare while it plays and hear
it the next time round.

**Why this priority**: it is the feature's reason to exist. Every other story improves on a beat
that can be made, heard and kept.

**Independent Test**: open the demo project on a phone, open Pads, add the drum track, tap four
kick steps and two snare steps, press play, add hats while it plays, pause, close and reopen the
app, and see and hear what remains.

**Acceptance Scenarios**:

1. **Given** a project without a drum track, **When** the user opens Pads, **Then** the screen
   shows one sentence saying the project has no drums yet and the button "Add drum track", with
   the transport bar at the bottom.
2. **Given** that screen, **When** the user taps "Add drum track", **Then** a drum track named
   "Drums" with the first kit and one empty one-bar pattern exists in the project, the sequencer
   shows that pattern with Kick selected, and the whole addition is one undo step.
3. **Given** an empty pattern and playback stopped, **When** the user taps a step, **Then** the
   step lights within one frame, the sound is heard once within 80 ms, and the pattern holds a
   hit there at the Normal level.
4. **Given** a pattern with hits, **When** the user presses play, **Then** the pattern's bars
   repeat without a gap, every hit sounds on its step, the other tracks sound in those bars, and
   the step that is sounding is lit.
5. **Given** the pattern repeating, **When** the user taps an empty step that lies ahead, **Then**
   the hit sounds in the same pass, and a tap on a lit step removes its hit before it sounds
   again.
6. **Given** a beat, **When** the app is closed and opened again, **Then** the drum track, its
   kit and the pattern are as they were left.

---

### User Story 2 - The beat is a track on my timeline (Priority: P1)

The same musician goes to Timeline and finds the beat there: a track named Drums with a block
that shows the pattern in miniature, running under the recording. Pressing play plays the whole
song with the drums. They drag the block's end to stop the drums before the outro, pull the
track's fader down in the mixer and put a reverb on it, as on any track. A tap on the header's
pads button takes them back into the sequencer.

**Why this priority**: the owner asks for the sequencer as a track of the timeline. A beat that
could not be arranged with the recording would be a toy beside the DAW.

**Independent Test**: with the beat of story 1, open Timeline, play from the start, shorten the
pattern clip by its handle, move it two bars later, change the drum track's gain and add an
effect, add a second drum track from "+ Track", and return to the sequencer from the header.

**Acceptance Scenarios**:

1. **Given** a drum track made on Pads, **When** the user opens Timeline, **Then** the track
   stands in the track list with its name, the Drums label, M and S, and on its lane a pattern
   clip that draws the pattern's hits in miniature once per repetition.
2. **Given** a recording of thirty-two bars and no drum track, **When** a drum track is added
   with the playhead in bar 1, **Then** its pattern clip runs from bar 1 to the end of bar 32.
3. **Given** Timeline, **When** the user presses play, **Then** the drums sound in time with the
   other tracks and the click wherever the pattern clip lies, and are silent outside it.
4. **Given** a selected pattern clip, **When** the user drags the handle at its end to the left by
   three bars, **Then** the clip ends three bars earlier, the drums stop there, the pattern itself
   is unchanged, and one Undo restores the length.
5. **Given** a drum track, **When** the user moves its fader, turns its pan, mutes it or adds an
   effect to it, **Then** the drums follow exactly as an audio track's sound does.
6. **Given** Timeline, **When** the user taps "+ Track" and chooses "Drum track", **Then** a
   second drum track is added and the sequencer opens on its empty pattern; the system Back
   action returns to Timeline where it was.
7. **Given** a drum track's header, **When** the user looks for the record-arm toggle, **Then**
   its place holds a pads button that opens the sequencer on that track's pattern at the playhead.

---

### User Story 3 - Easy on a phone, complete on a tablet (Priority: P1)

On a phone held upright the musician never has to aim at a tiny square: the eight sounds are
eight pads, and the chosen sound's sixteen steps are sixteen pads in four rows, a beat to a row.
A small picture above them shows the whole beat. On a tablet held sideways the same pattern is
one grid, every sound a row and every step a square a finger covers comfortably; held upright,
the tablet shows the phone's form with larger pads. Turning the device or resizing the window
moves between the forms without losing anything.

**Why this priority**: the owner asks first of all for ease of use on phones and tablets. A grid
of sixteen columns on a phone is the complaint users make of other apps.

**Independent Test**: on a phone of 360 dp width enter a beat of twelve hits across three sounds
without a wrong step; turn the phone; open the same project on a tablet held sideways and turn
the tablet upright; resize a desktop window from tablet width to phone width while the pattern
plays.

**Acceptance Scenarios**:

1. **Given** a phone held upright, **When** the sequencer is open, **Then** the eight sound pads,
   the overview of all eight sounds and all sixteen steps of the selected sound are visible
   together above the transport bar, and every pad and step is at least 44 dp in each direction.
2. **Given** the focus form, **When** the user taps the Snare pad, **Then** the snare sounds, the
   step pads show the snare's steps, and the overview marks the snare's row.
3. **Given** the focus form, **When** the user slides a finger along a row of step pads starting
   on an empty step, **Then** every step it crosses gains a hit; starting on a lit step, every
   step it crosses loses its hit; either is one undo step.
4. **Given** a window in which a bar's steps fit in one row at 44 dp each beside the sounds,
   **When** the sequencer is open, **Then** it shows the grid form: eight rows, each with its
   sound pad, M and S, and the bar's steps with the beats set apart.
5. **Given** the sequencer playing in the grid form, **When** the window is narrowed until the
   grid no longer fits, **Then** the focus form takes its place with the same pattern, the same
   selected sound, the same bar and mode, and playback does not falter.
6. **Given** a phone held sideways, **When** the sequencer is open, **Then** the selected sound's
   steps stand in rows of eight, the sound pads beside them, and nothing is cut off or hidden.
7. **Given** a tablet held upright, 800 dp wide, and a 4/4 project, **When** the sequencer is
   open, **Then** it shows the focus form and no grid, and its pads and overview are larger than
   on a phone and use the room the window has.

---

### User Story 4 - Build the beat against the song (Priority: P2)

The musician wants the beat for the chorus, which starts at bar 9. On Timeline they move the
playhead there and tap the header's pads button. In the sequencer they press play: the chorus's
first bar repeats, guitar and all, while they try hits until it fits. They slow the project down
by four beats per minute from the tempo pill without leaving. When they switch Loop off the song
simply plays on, and when they go back to Timeline it keeps playing.

**Why this priority**: a beat is written for a song. The owner chose this behaviour over drums
that repeat alone (Clarifications).

**Independent Test**: with a recording and a pattern clip over bars 9 to 16, open the sequencer
at bar 9, play, edit, change the tempo, switch Loop off and on, go to Timeline and back while it
plays, and listen at every repeat.

**Acceptance Scenarios**:

1. **Given** Loop on and the playhead inside the pattern's clip, **When** the user presses play,
   **Then** playback starts at the playhead and, at the end of that repetition of the pattern,
   continues at its start, again and again, with every unmuted track sounding in those bars.
2. **Given** the repeat running, **When** it passes from the end to the start, **Then** there is
   no gap, click or doubled hit, the click (if on) keeps its beat, and a cymbal or a reverb that
   is still ringing rings on.
3. **Given** Loop on and the playhead outside the pattern's clip, **When** the user presses play,
   **Then** the playhead first moves to the clip's start.
4. **Given** the repeat running, **When** the user switches Loop off, **Then** playback runs on
   past the repetition's end as on Timeline, without a break.
5. **Given** the project playing on Timeline, **When** the user opens the sequencer, **Then**
   playback is not interrupted and no question is asked; with Loop on it repeats from the end of
   the repetition the playhead is in.
6. **Given** the repeat running, **When** the user goes to Timeline, **Then** playback continues
   from where it is, straight on, without a gap.
7. **Given** the sequencer, **When** the user changes the tempo from its tempo pill, **Then** the
   project's tempo changes as from Timeline's pill and the beat follows.

---

### User Story 5 - Choose the kit and shape the feel (Priority: P2)

The beat is right but stiff and the sounds are wrong for the song. The musician opens the kit
picker and tries the four kits while the pattern plays; the pattern stays, only the sounds
change. They switch to Level, tap the snare on beat 4 to make it an accent and every second hat
to make it soft, pull Swing to 30 %, and turn the clap down a little.

**Why this priority**: sound and feel turn a correct pattern into a usable beat, but only after
there is a pattern.

**Independent Test**: with a beat playing, choose each kit in turn, set one hit to each level,
move Swing from 0 to 100 % and back, change one sound's level, mute one sound and solo another,
undo every change.

**Acceptance Scenarios**:

1. **Given** a beat playing, **When** the user chooses another kit, **Then** the new sounds are
   heard within 200 ms without a click or a gap in the other tracks, every hit stays on its step
   and its sound's row, and the change is one undo step.
2. **Given** the Level mode, **When** the user taps a hit, **Then** its level moves to the next of
   Normal, Accent and Soft, the step shows the level by how full it is, and the difference is
   heard the next time it sounds.
3. **Given** the Level mode, **When** the user taps an empty step, **Then** nothing changes.
4. **Given** Swing at 0 %, **When** the user sets it to 100 %, **Then** every second step sounds
   late by a third of a step (a triplet feel), the steps before and after it do not move, and
   the grid looks the same.
5. **Given** a sound, **When** the user lowers its level, mutes it or solos it, **Then** only
   that sound changes, in every pattern of the track, and M and S show their state.
6. **Given** an open hat ringing, **When** a closed hat sounds, **Then** the open hat stops.

---

### User Story 6 - Longer patterns and variations (Priority: P2)

One bar repeated for three minutes is dull. The musician sets the pattern to two bars: the second
bar starts as a copy of the first, and they change its last beat into a small fill. For the
chorus they duplicate the pattern clip on Timeline, open the copy and add an open hat; the verse
is untouched. Later they cut the verse's clip at bar 5 to drop the kick for four bars.

**Why this priority**: arranging a song needs more than one bar, but a one-bar beat is already a
complete result.

**Independent Test**: lengthen a pattern to two and to four bars and shorten it again; edit bar
2; duplicate the clip, edit the copy and confirm the original is unchanged; split a clip and edit
one half; walk through the track's patterns in the sequencer's pattern picker.

**Acceptance Scenarios**:

1. **Given** a one-bar pattern, **When** the user chooses "2 bars", **Then** the pattern is two
   bars long, the second bar holds a copy of the first, bar chips "1" and "2" appear, and the
   change is one undo step.
2. **Given** a two-bar pattern playing, **When** the user looks at the bar chips, **Then** the
   chip of the bar that is sounding is marked, and the page changes only when the user taps a
   chip, unless Follow is on.
3. **Given** a selected pattern clip, **When** the user chooses "Duplicate", **Then** a clip with
   a pattern of its own, equal to the original's, follows directly after it, and editing either
   leaves the other as it was.
4. **Given** a pattern clip of eight bars and the playhead just after the start of bar 5,
   **When** the user uses the scissors, **Then** two clips meet at the start of bar 5, together
   they play exactly as before, and each has its own pattern.
5. **Given** a drum track with three pattern clips, **When** the user opens the sequencer's
   pattern picker, **Then** it lists them in order with their names and bars, and choosing one
   shows it; "Add pattern" and "Duplicate" are offered there as well.
6. **Given** a four-bar pattern, **When** the user chooses "1 bar", **Then** bars 2 to 4 are
   removed in one undo step and Undo brings them back.

---

### User Story 7 - Start from a beat, and the quick tools (Priority: P3)

A beginner does not know where a snare goes. They open "Beats", tap "Rock" and hear a complete
pattern, then change it. A producer wants hats on every second step and uses "Fill" on the hat
instead of eight taps. Both clear a sound, or the whole pattern, with one choice, and both get
everything back with Undo.

**Why this priority**: the grid already serves anyone who knows what they want; these save time
and help those who do not.

**Independent Test**: choose three Beats in turn in 4/4 and one in 3/4; use each Fill on a sound;
clear a sound and the pattern; undo each.

**Acceptance Scenarios**:

1. **Given** an empty pattern in a 4/4 project, **When** the user opens "Beats", **Then** at
   least eight beats are listed by style name, and choosing one fills the pattern with it in one
   undo step, keeping the kit and the swing.
2. **Given** a project in 3/4, **When** the user opens "Beats", **Then** only beats written for
   3/4 are listed, at least one.
3. **Given** a sound, **When** the user chooses "Fill" and "Every 2nd step", **Then** the sound
   has a hit at the Normal level on steps 1, 3, 5 and so on of every bar and on no other step, in
   one undo step.
4. **Given** a pattern with hits, **When** the user chooses "Clear pattern", **Then** every hit
   is removed, a message says so and offers Undo, and Undo restores every hit and level.

---

### User Story 8 - Pointer, keyboard, screen reader, every window (Priority: P3)

On a Chromebook without a touchscreen the musician clicks steps, drags to paint, right-clicks a
hit to set its level and moves through the grid with the arrow keys. A blind musician hears
"Kick, step 5 of 16, off", presses Enter and hears "on, Normal". Someone who has asked the system
to reduce motion still sees which step is playing, without the pulses.

**Why this priority**: the constitution makes pointer, keyboard and assistive technology
first-class; they follow once the touch behaviour is settled.

**Independent Test**: enter the beat of story 1 with a mouse only, with a keyboard only and with
the platform's screen reader only; repeat the phone checks at the largest font size and with
reduced motion; run the sequencer in a desktop window at its smallest size.

**Acceptance Scenarios**:

1. **Given** a pointer, **When** the user clicks a step, drags along a row and right-clicks a
   hit, **Then** the step toggles, the drag paints, and a menu at the pointer offers Soft, Normal,
   Accent and Remove.
2. **Given** keyboard focus on a step, **When** the user presses the arrow keys, Home, End and
   Enter, **Then** focus moves one step or one sound at a time and stops at the edges, moves to
   the row's ends, and Enter toggles the step; Space starts and stops playback as on Timeline.
3. **Given** a screen reader, **When** focus lands on a step, **Then** it is announced as a
   switch with its sound, its number in the bar and its state with the level, and nothing is
   announced as the playhead passes.
4. **Given** the system's reduce-motion setting, **When** the pattern plays, **Then** the
   sounding step is still marked, and hit pulses and animated page changes are not shown.
5. **Given** the largest system font size on a phone, **When** the sequencer is open, **Then** no
   text is cut off, nothing overlaps and every control stays reachable.
6. **Given** a keyboard, **When** the user presses the platform's modifier with 4, **Then** Pads
   opens; with 5 and 6, Projects and Profile.

---

### User Story 9 - Stays in time and stays smooth (Priority: P3)

After twenty minutes of looping with three drum tracks, a full session of audio tracks and
effects, the beat has not drifted against the click, no hit has come late and nothing has
crackled, on the reference phones as on a tablet.

**Why this priority**: timing is what makes a drum machine usable at all, but it is a property of
the stories above rather than a journey of its own.

**Independent Test**: record the output of a looping pattern with the click on for ten minutes
and measure every hit against the beat; play the load project of feature 013 with four drum
tracks added, every step filled, and read the audio health counters; run the feature's
performance journey.

**Acceptance Scenarios**:

1. **Given** a pattern looping for ten minutes, **When** the output is measured, **Then** every
   hit begins within 1 ms of its place and the last pass is no later against the click than the
   first.
2. **Given** the same pattern on Android and on iOS at the same tempo and swing, **When** both
   outputs are measured, **Then** the hits fall at the same times.
3. **Given** the load project with four full drum tracks on a reference device, **When** it
   plays for two minutes with the sequencer open, **Then** no dropout is counted and the screen
   keeps the display's rate while steps are painted.

---

### Edge Cases

- **No project is open** (the library is empty): Pads shows one sentence and a button that opens
  Projects; it shows no grid.
- **A drum track without a pattern clip** (its clips were deleted): the sequencer shows one
  sentence with "Add pattern" (FR-006); nothing can be tapped into a pattern that is not there.
- **The pattern on show disappears** (Undo removes its clip or its track while the sequencer is
  open): the sequencer shows the next pattern by the rule of FR-005, or the empty state, and says
  what was undone ("Undid a change on Timeline").
- **The time signature changes** while patterns exist: every bar of a pattern keeps its hits
  counted from that bar's start; hits that no longer fit in the shorter bar are kept, silent and
  not shown, and return when a signature with room for them is chosen. Clips keep their position
  in beats (009 FR-037), so a pattern clip may then start between bar lines, and be a broken
  number of bars long, until it is next moved or resized. For such a clip the bar lines of
  FR-020, FR-022 and FR-030 are its own: whole bars counted from its start. For every clip that
  starts on a bar line they are the project's. Where its bars are named (the picker, the
  placement readout, the screen reader) they are the project's bars it touches: the one it
  starts in to the one it ends in.
- **The tempo changes** during the repeat: the rules of 009 FR-036 hold; the span is counted in
  beats, so it stays the same bars. The other tracks' audio is read anew at the new tempo, as at
  any change of tempo while the project plays; a passage within 200 ms of it may carry that on
  (FR-056).
- **The pattern's length, a beat of another length or the clip's length is chosen** during the
  repeat: the span follows from the new length; when the choice comes less than 200 ms before
  the end of the span that is sounding, that span may repeat once more first (FR-057). When the
  clip is made so short, or moved so far, that the playhead is no longer inside it, the span
  that is sounding ends and playback continues at the clip's start (FR-055).
- **A pattern clip shorter than its pattern**, or ending in the middle of a repetition: the
  pattern is cut off at the clip's end; the repeat of FR-054 covers only the part inside the
  clip.
- **The playhead is moved** by the transport bar's buttons during the repeat: the span becomes
  the repetition the playhead is now in; outside the clip, playback runs straight on until it
  enters the clip. The move interrupts the other tracks as it does on Timeline; a passage within
  200 ms of it may carry that on (FR-056).
- **The pattern on show is changed in the picker** during the repeat: at the end of the span
  that is sounding, playback continues at the start of the new pattern's clip.
- **A take or a count-in is running** on Timeline: the header's pads button, the double tap and
  the menu entries that open the sequencer are unavailable, and the Pads item asks the question
  of 010 FR-022 as every other destination does.
- **A track is armed** and the user opens Pads: the track is disarmed and the microphone closed,
  as on leaving Timeline for any other destination (010 FR-001).
- **Record is pressed with a drum track selected** and no track armed: an audio track is added
  and armed, as when no track is selected (010 FR-008).
- **An audio file is dropped or added onto a drum track**: it becomes a new audio track; a
  pattern clip dragged onto an audio track, or an audio clip onto a drum track, returns to where
  it was.
- **No room after a clip** for "Duplicate" or for a longer clip: the copy is shortened to the
  room there is, to no less than one bar; with less than a bar free it is refused with a message.
- **Two fingers**: each touch toggles its own step; a paint follows the finger that began it.
  Paints under way together, and a step another finger taps while one is under way, are one
  undo step together. Several sound pads pressed together sound together.
- **A paint is interrupted**: a touch the system takes away (a call, a system gesture) ends its
  paint as lifting the finger does, and what it changed stays. Any other change made while a
  paint is under way (a mute by the other hand, a key) is an undo step of its own, and what is
  painted after it begins a new one.
- **The fastest tempo with every step filled** (240 BPM, hits every 62 ms): every hit sounds;
  sounds overlap and none is cut off except by the open hat's rule.
- **A kit the app does not know** (a project from a newer version): the first kit plays in its
  place, the picker shows the unknown kit's name as unavailable, and the project is saved with
  the kit's name unchanged unless the user chooses another kit.
- **The window is very short** (a phone held sideways, a small desktop window): the overview
  gives way first, then the pads shrink to 44 dp, then the area above the transport bar scrolls;
  the transport bar is never covered.
- **The device cannot keep up**: the user is told once per project, as feature 013 tells them
  for effects (its FR-056), in words that fit, on Pads as on Timeline, and also in a project
  where drums are the only load; drums are never dropped silently to save work.
- **A phone call or another app takes the audio**: as feature 009 defines for playback.
- **The demo project** has no drum track and is not changed by this feature.

## Requirements *(mandatory)*

### Functional Requirements

**The Pads destination**

- **FR-001**: The navigation MUST contain six destinations in this order: Timeline, Tuner,
  Metronome, Pads, Projects, Profile (002 FR-002 is amended by this). The Pads item MUST be an
  icon-only item like the others, drawn with the design's grid glyph, with "Pads" as its
  accessible name and tooltip, in the bar and in the rail at every width as feature 002 defines
  them. Timeline stays the start destination.
- **FR-002**: Pads MUST show the drum sequencer of the open project. Everything made there is
  content of that project: no beat, kit choice or setting exists outside a project, and Pads has
  no tempo or time signature of its own.
- **FR-003**: Pads MUST carry Timeline's transport bar (009 FR-004) in the same place at every
  width, showing and driving the same transport: the master volume, skip-to-start, the two bar
  steps, play and pause, the readout, and the metronome button with its sheet. It MUST NOT show
  Record (010 FR-007), and no track can be armed on Pads.
- **FR-004**: Moving between Timeline and Pads, in either direction and by any means, MUST NOT
  stop or interrupt playback and MUST NOT show the stop-and-leave dialog (009 FR-008a is amended
  by this). Leaving Pads for Tuner, Metronome, Projects or Profile while the project plays MUST
  show that dialog exactly as leaving Timeline does. The system Back action on Pads MUST return
  to Timeline at the scroll and zoom it had. Opening Pads MUST disarm an armed track (010
  FR-001), and while a count-in or a take runs the Pads item MUST behave as every other
  destination does (010 FR-022).
- **FR-005**: The sequencer shows one pattern at a time, the **pattern on show**. It MUST be: (a)
  the pattern of the clip from which the sequencer was opened on Timeline (FR-010, FR-018);
  otherwise (b) the pattern last on show in this project, if its clip still exists; otherwise (c)
  the pattern clip under the playhead on the uppermost drum track that has one there; otherwise
  (d) the earliest pattern clip of the uppermost drum track that has any. It MUST change only by
  the user's choice (FR-030), by (a), or when its clip ceases to exist, in which case the rule is
  applied again. Opened from the header of a drum track that has no pattern clip (FR-010), the
  sequencer MUST show that track's empty state (FR-006) and no other track's pattern, until a
  pattern is added there (also by Undo or Redo, which then show it) or the sequencer is opened
  again; when that track itself ceases to exist the rule is applied again. In a project whose
  drum tracks hold no pattern clip at all, the empty state is the uppermost drum track's. For
  (b), a clip that has taken the place of the one last on show counts as it: after a split the
  half that begins where it began, and after that split is undone the clip that is back there.
- **FR-006**: Where there is no pattern to show, Pads MUST say why in one sentence and offer the
  one action that helps, with the transport bar still in place: with no project open, a button
  that opens Projects; in a project without a drum track, "Add drum track" (FR-008); for a drum
  track without a pattern clip, "Add pattern" (FR-024). It MUST NOT show steps that cannot be
  edited.

**Drum tracks**

- **FR-007**: "+ Track" MUST open a menu with "Audio track" and "Drum track" (009 FR-019 is
  amended by this: "Audio track" does what "+ Track" did, and the track that Record adds, 010
  FR-008, is an audio track). The invitation of an empty project MUST offer the same two choices.
- **FR-008**: A new drum track, whether from "+ Track" or from Pads' "Add drum track", MUST be
  added at the end of the track list with: the name "Drums", or "Drums N" when that name is
  taken, N being one more than the highest in use and "Drums" counting as 1; the Drums label; the
  next palette colour; 0 dB gain, pan at the centre, not muted, not soloed; an empty rack; the
  first kit; swing 0 %; every sound at 0 dB, neither muted nor soloed; and one pattern clip
  (FR-015) holding an empty one-bar pattern. The track MUST be selected, the sequencer MUST open
  with that pattern on show, and the whole addition MUST be one undo step.
- **FR-009**: In every other respect a drum track MUST be a track as features 009, 012 and 013
  define one: its name, label, colour, place in the order, deletion (confirmed, undoable),
  selection, M and S, gain, pan, its settings in both forms, its strip and meters in the mixer
  and its rack of effects. Tracks of both kinds count towards feature 009's floor of 32.
- **FR-010**: A drum track's header MUST NOT carry the arm toggle (010 FR-001 holds for audio
  tracks only). In its place, with the same size and shape at every width, it MUST carry a button
  with the design system's pads glyph and the accessible name "Open drum sequencer". It MUST
  open the sequencer on the track's pattern clip under the playhead, otherwise on the track's
  next pattern clip after the playhead, otherwise on its last one before it, and on the track's
  empty state (FR-006) when it has none.
- **FR-011**: A drum track's menu (009 FR-026) MUST hold: Track settings, Effects, Drum
  sequencer, Add pattern, Move up, Move down, Delete track; it MUST NOT hold "Add audio…". Its
  settings MUST add one row that names the track's kit and opens the sequencer.
- **FR-012**: Audio MUST never lie on a drum track and a pattern clip never on an audio track.
  With a drum track selected the toolbar's "Add audio…" MUST behave as "Add audio as new track"
  (009 FR-044); files dropped on a drum track's lane MUST be treated as dropped on empty space
  (011 FR-026); a clip dragged onto a lane of the other kind MUST return to where it was.
- **FR-013**: A drum track MUST never be armed: the "A" key does nothing on it, and Record with a
  drum track selected and no track armed MUST add and arm an audio track as when no track is
  selected (010 FR-008). While a count-in or a take runs, the ways into the sequencer from
  Timeline (FR-010, FR-011, FR-018), "Drum track" in "+ Track", "Add pattern" and every edit of a
  pattern clip MUST be unavailable, as 010 FR-018 makes the edits of audio clips.

**Pattern clips on Timeline**

- **FR-014**: A pattern clip MUST be a clip on a drum track with a start in beats, a length in
  beats, an offset into its pattern in whole bars, a name and one pattern of its own; no two
  clips share a pattern. Pattern clips on one track MUST NOT overlap by editing. A project MUST
  hold up to 256 pattern clips; an edit that would make one more MUST be refused with a message
  that says why. A new one MUST be named
  "Pattern N", N being one more than the highest in the project; a duplicate and the two halves
  of a split keep the name. "Follow tempo" (009 FR-027a) MUST NOT be offered on it: a pattern
  follows the tempo by its nature and is never time-stretched.
- **FR-015**: A new pattern clip (FR-008, FR-024) MUST start at the bar line at or before the
  playhead, or, when that bar is taken on the track, at the first free bar line after it. It
  MUST end at the end of the project's last clip, rounded up to a bar line, when that lies at
  least four bars after its start, and otherwise four bars after its start; in either case no
  later than the next clip on the track and no earlier than one bar after its start.
- **FR-016**: A pattern clip MUST play its pattern from the clip's offset, repeat it without a
  gap for as long as the clip lasts, and stop at the clip's end, cutting the last repetition
  short where it must. The pattern's bars are counted from the clip's start in the project's
  time signature. Changing a clip's start, length or track MUST NOT change its pattern.
- **FR-017**: A pattern clip MUST be drawn as feature 009 draws a clip (the rounded block in its
  track's colour, the name) with a miniature of its pattern in place of a waveform: a mark for
  every hit, the sounds from top to bottom in the kit's order, a stronger mark for Accent and a
  fainter one for Soft, and a thin divider where every repetition begins. The miniature MUST
  show the pattern as it is whenever Timeline is on show, and at every zoom level a pattern clip
  MUST be told apart from an audio clip at a glance.
- **FR-018**: A tap MUST select a pattern clip as it does any clip (009 FR-031). A double tap or
  double click on it, Enter while it is selected, and "Edit pattern" MUST open the sequencer
  with its pattern on show.
- **FR-019**: A pattern clip's context menu MUST hold Edit pattern, Duplicate, Split and Delete,
  and for the selected pattern clip the toolbar's overflow menu MUST offer Edit pattern and
  Duplicate, as it offers "Follow tempo" for an audio clip.
- **FR-020**: A selected pattern clip MUST show a handle at its end with a touch area of at
  least 44 dp. Dragging the handle MUST set the clip's end to a bar line (of the project, or
  the clip's own where it starts between bar lines: Edge Cases), whatever the Snap setting, no
  earlier than one bar after its start and no later than the next clip on the track;
  the timeline MUST NOT scroll under the drag except to follow it past an edge; the change MUST
  be applied on release, heard at once and be one undo step. With a pattern clip selected, "]"
  and "[" MUST move its end to the next and to the previous such bar line within the same
  limits.
- **FR-021**: A pattern clip MUST move as feature 009 moves a clip (its FR-031 and FR-033),
  except that its start snaps to bar lines whatever the Snap setting and that it can land only
  on a drum track. On another drum track it MUST play with that track's kit, swing and sound
  levels.
- **FR-022**: The scissors (009 FR-032) MUST cut a selected pattern clip at the bar line (as
  FR-020 counts it) nearest the playhead that lies inside the clip, into two clips that together
  play exactly as the
  original, each with a pattern of its own. They MUST be unavailable when the playhead lies
  outside the clip or no bar line lies inside it.
- **FR-023**: "Duplicate" (and the platform's duplicate shortcut) MUST place directly after the
  clip a copy with a pattern of its own equal to the original's and the same length and offset,
  select it, show it when the sequencer is on show (as "Add pattern" does, FR-024), and be one
  undo step. When the room before the next clip is shorter, the copy MUST
  be shortened to it, to no less than one bar; with less than one bar free it MUST be refused
  with a message that says why.
- **FR-024**: "Delete" MUST remove a pattern clip with its pattern (009 FR-034), undoably. "Add
  pattern" (the drum track's menu, the sequencer's pattern picker, the empty state of FR-006)
  MUST add to that track a clip by FR-015 holding an empty one-bar pattern, select it, show it
  when the sequencer is on show, and be one undo step.

**The pattern**

- **FR-025**: A pattern MUST be one, two or four bars long (a new one: one bar) and divided into
  steps of one sixteenth note. A bar MUST have as many steps as the project's time signature
  holds: 16 in 4/4, 12 in 3/4, 12 in 6/8, 8 in 2/4, 20 in 5/4 and 14 in 7/8.
- **FR-026**: For each of the kit's eight sounds, each step MUST either be empty or hold one
  hit. A hit MUST have one of three levels: Soft, Normal (the level of a new hit) and Accent.
  Accent MUST sound at the sound's full level, Normal 4 dB below it and Soft 12 dB below it,
  each within 0.5 dB.
- **FR-027**: "Pattern length" MUST offer "1 bar", "2 bars" and "4 bars". Lengthening MUST fill
  every new bar with a copy of the bar that sounded in its place by repetition, so that the beat
  sounds the same until it is edited; shortening MUST remove the later bars. Either MUST be one
  undo step and MUST NOT change the clip's length on the timeline.
- **FR-028**: When the project's time signature changes, every bar of every pattern MUST keep
  its hits counted from that bar's first step. Hits that no longer fit in a shorter bar MUST be
  kept, silent and not shown, and MUST return when a signature with room for them is chosen;
  they are removed only by an edit that clears them (FR-059, FR-060) or by a shorter pattern
  length.

**The sequencer screen**

- **FR-029**: The sequencer MUST consist of: a toolbar with the pattern picker (FR-030), Undo,
  Redo, the project's tempo pill, which opens Timeline's tempo control and changes the project's
  tempo (009 FR-036), and an overflow menu; the pattern's controls: the kit picker (FR-045), the
  mode switch (FR-039), the "Loop" switch (FR-053), Swing (FR-050), Pattern length (FR-027),
  "Beats" (FR-058), the placement readout (FR-030), "Follow" (FR-034) and "Clear pattern"
  (FR-060); the sounds and the steps in one of two forms (FR-031); the bar chips (FR-034); and
  the transport bar (FR-003).
- **FR-030**: The pattern picker MUST show the name of the pattern on show, with its track's
  name when the project has more than one drum track. It MUST open a list of the project's
  pattern clips, grouped by drum track and in time order, each with its name and bars ("Pattern
  2 · bars 9–16"), followed by "Add pattern" and "Duplicate" for the track of the pattern on
  show (FR-024, FR-023). The placement readout MUST state where the clip lies ("On Timeline:
  bars 9–16") and carry "−" and "+" buttons, named "Shorter by one bar" and "Longer by one bar",
  that do what the handle of FR-020 does, one bar at a time.
- **FR-031**: The sounds and steps MUST be shown in the **grid form** wherever all the steps of
  one bar fit in one row at 44 dp or more each, beside a column that holds each sound's pad, at
  least 96 dp wide, and its M, S and menu (FR-033) at 44 dp or more each (FR-065), and in the
  **focus form** everywhere else. For a 4/4 bar the grid form therefore needs the sequencer's
  own area to be about 1 010 dp wide, which is a window of about 1 110 dp with the navigation
  rail beside it. It MUST also need a window at least 480 dp tall. For a 4/4 bar, tablets held
  sideways and desktop windows of that size therefore show the grid, and every tablet held
  upright (an 800 dp tablet, an 11-inch and a 13-inch one) and every narrower window show the
  focus form (Clarifications); a signature with a shorter bar needs less width. A phone is a
  narrow window held upright and a short one held sideways, so it shows the focus form in
  every signature. There is no third form: the grid is never shown with a bar split over two
  rows or over two pages. Which form is shown follows the window and the time signature alone;
  the user does not choose it.
- **FR-032**: The focus form MUST show: (a) the eight sounds as eight pads in the kit's order,
  each with its glyph and name, the selected one marked, a muted one shown as muted; (b) an
  overview, a small picture of all eight sounds' steps in the bar on show, with the selected
  sound's row and the sounding step marked, which is not a control; (c) the selected sound's
  name with its M, S, level and menu (FR-048, FR-059); (d) the selected sound's steps of the bar
  on show as pads, in rows of four where the area for them is taller than it is wide and in rows
  of eight where it is wider than it is tall, a last row being shorter where the bar does not
  divide, with the first step of every beat marked and numbered. Every sound pad and step pad
  MUST measure at least 44 dp in each direction. In a window with more room than a phone's, the
  pads and the overview MUST grow to use it: the form stays the same and no room is left empty
  beside or below it.
- **FR-033**: The grid form MUST show the eight sounds as eight rows in the kit's order. Each
  row MUST hold the sound's pad (glyph and name), its M and S, its level where the column has
  room and otherwise in the sound's menu, the menu, and the steps of the bar on show, each at
  least 44 dp in each direction, with the beats set apart by a wider gap and by shading. A
  header row MUST number the beats. Where eight rows of 44 dp do not fit, the rows MUST scroll
  vertically under the header row.
- **FR-034**: Both forms MUST show one bar at a time. For a pattern longer than one bar, chips
  numbered "1", "2" (and "3", "4") MUST choose the bar on show; during playback the chip of the
  sounding bar MUST be marked. "Follow" MUST be off at first; while it is on, the bar on show
  MUST turn to the sounding bar, but never while a finger or a pointer button is down on the
  steps.
- **FR-035**: In windows narrower than 600 dp the pattern picker, Undo, Redo, the tempo pill,
  the kit picker, the mode switch, the Loop switch and the bar chips MUST be visible without
  opening a menu, and Beats, Swing, Pattern length, the placement readout with its buttons,
  Follow and Clear pattern MUST be in the overflow menu. In windows 840 dp or wider every
  control MUST be visible. On a phone held upright at 360 × 740 dp and the default font scale,
  the eight sound pads, the overview, all the steps of one 4/4 bar of the selected sound, the
  bar chips and the transport bar MUST be visible together without scrolling.
- **FR-036**: In a window too short for a form, the overview MUST give way first, then the pads
  MUST shrink to 44 dp, then the area above the transport bar MUST scroll; the transport bar
  MUST never be covered. A resize or a rotation, including one that changes the form, MUST keep
  the pattern on show, the selected sound, the bar on show and the mode, and MUST NOT interrupt
  playback or lose an edit. Nothing MUST clip, overlap or sit under system bars at any supported
  window size (011 FR-004), including at the largest system font size.

**Editing a pattern**

- **FR-037**: In the Steps mode a tap or click on an empty step MUST add a hit at the Normal
  level, and on a step with a hit MUST remove it. The step MUST show its new state within one
  frame, and each tap MUST be one undo step.
- **FR-038**: A drag that begins on a step and moves along its row MUST paint that row: if the
  first step was empty, every empty step the drag reaches gains a Normal hit; if it held a hit,
  every hit the drag reaches is removed. Other rows MUST NOT change, the bar on show MUST NOT
  change, and the whole drag MUST be one undo step (paints under way at the same time are one
  step together). In the grid form a drag that begins on a step and moves up or down first MUST
  scroll the rows where they scroll and change nothing.
- **FR-039**: The mode switch MUST have two positions, "Steps" (the position whenever the
  sequencer opens) and "Level". In Level a tap on a hit MUST move its level to the next of
  Normal, Accent, Soft, one undo step each; a tap on an empty step and a drag MUST change
  nothing. In either mode a long press on a hit, or a right-click on it, MUST open a menu at the
  step with Soft, Normal, Accent and Remove.
- **FR-040**: A hit's level MUST be shown by how much of its step is filled (Soft the least,
  Accent the whole step, with a mark of its own), never by colour alone; an empty step MUST be
  plainly empty, and a hit MUST contrast with an empty step by at least 3:1.
- **FR-041**: While playback is stopped, adding a hit or changing its level MUST play that sound
  once at that level (a paint plays it once, for its first step); removing a hit plays nothing.
  While the project plays nothing extra is played, and an edit MUST reach the sound within 50
  ms: a hit added on a step that lies more than 50 ms ahead MUST sound in the same pass, and a
  hit removed more than 50 ms before its time MUST NOT sound.
- **FR-042**: A touch that adds, removes or changes a hit MUST give the platform's lightest
  haptic tick, one for each step it changes, where the device has one and the user's system
  setting allows it. Nothing else in this feature gives haptic feedback: not the playhead, not
  a sounding hit, not a pointer or a key.
- **FR-043**: While the project plays, the step that is sounding MUST be marked in the steps
  and, in the focus form, in the overview, in time with the sound to within one frame; a step
  with a hit MUST pulse as it sounds, and a sound's pad MUST pulse whenever its sound plays. The
  marks MUST follow the sound itself (they show the swing), MUST NOT cost the sound anything and
  MUST NOT lower the display's rate.

**Kits and sounds**

- **FR-044**: The app MUST carry four kits: **Studio** (acoustic drums), **Vintage** (the
  character of an early analogue drum machine), **Electro** (punchy electronic drums) and
  **Lo-Fi** (soft and dusty). Every kit MUST have the same eight sounds in this order: Kick,
  Snare, Clap, Closed Hat, Open Hat, Low Tom, High Tom, Crash. A pattern belongs to no kit: it
  plays with whatever kit its track has.
- **FR-045**: The kit picker MUST show the track's kit and offer the four. A choice MUST apply
  to the whole track at once, also during playback (the new sounds heard within 200 ms, without
  a click and without a gap in the other tracks), and MUST be one undo step.
- **FR-046**: A tap or click on a sound's pad, in either form, MUST select that sound and play
  it once at the Normal level through its track (the track's gain, pan and effects), whether the
  project plays or not, and also when the sound itself is muted. It MUST be heard within 80 ms
  of the touch on the reference devices. Several pads touched together MUST sound together.
- **FR-047**: A sound that is still ringing MUST NOT be cut off by another sound, with one
  exception: a Closed Hat MUST stop a ringing Open Hat of the same track. A sound hit again
  while it rings MUST start again without a click.
- **FR-048**: Every sound of a drum track MUST have a level from silence to +6 dB (default 0
  dB, shown and set as a track's gain is, a double tap returning it to 0 dB), a mute ("M") and a
  solo ("S"): a muted sound is silent in the patterns; while any sound of the track is soloed
  only its soloed sounds play. They MUST apply within 20 ms without a click, belong to the track
  (to all its patterns, and across a change of kit), and each change MUST be one undo step, a
  completed drag being one.
- **FR-049**: The same pattern MUST be about equally loud in every kit (within 3 dB). Every
  sound MUST be the project's own work or dedicated to the public domain (CC0), MUST NOT be
  taken from another maker's product, and MUST be recorded with its origin and licence in the
  licence inventory (as 009 FR-045 requires of the demo audio). The four kits together MUST add
  no more than 3 MB to the app's download. The kits MUST cost a project without a drum track
  nothing (SC-012): they are loaded when a project with a drum track is opened, when Pads comes
  on show with a project open, or when the first drum track is added, whichever comes first, and
  MUST then be ready within 1 second on the reference devices. Play of a project with a drum
  track MUST wait while they are being loaded and then start the drums within the time 009
  FR-005 gives any sound; Play of a project without a drum track MUST NOT wait for them. A pad
  or a step touched before they are ready is silent.

**Swing**

- **FR-050**: Every drum track MUST have a swing from 0 % (straight, the default) to 100 % in
  steps of 1 %, shown as "Swing N %". It MUST delay every second step of a bar (the 2nd, 4th,
  6th and so on) by N % of one third of a step, so that at 100 % such a step sounds two thirds
  of the way from the step before it to the step after it (a triplet feel); the other steps
  MUST NOT move. It MUST apply to all the track's patterns, MUST be heard at once during
  playback without a click, MUST NOT change how the grid is drawn, and a completed change MUST
  be one undo step.

**Playback and the repeat**

- **FR-051**: Drum tracks MUST play as part of the project wherever it plays: on Timeline, on
  Pads, and with the screen locked or the app behind another (009 FR-008). Every hit MUST begin
  within 1 ms of its place (its step at the project's tempo, moved by the swing), without any
  drift building up however long the project plays or repeats, and at the same times on both
  platforms. A tempo change MUST be followed as 009 FR-036 defines for the click.
- **FR-052**: A drum track's sound MUST pass through its rack, gain, pan, mute and solo, its
  meters and the master exactly as an audio track's does. Pause MUST silence it within 10 ms
  (009 FR-005) and a ringing sound MUST NOT return when playback resumes or after the playhead
  is moved. A hit that lies exactly where playback starts MUST sound.
- **FR-053**: The sequencer's "Loop" switch MUST be on at first and remembered for each project
  on the device. It MUST have effect only while Pads is on show, and Timeline MUST NOT gain a
  loop region or a loop control.
- **FR-054**: While Loop is on and Pads is on show, playback that reaches the end of a
  repetition of the pattern on show inside its clip MUST continue at that repetition's start,
  for as long as it runs. The span is always the repetition the playhead is in (the part of it
  inside the clip, where the clip cuts it); every track that is not muted or silenced by a solo
  MUST sound in the span, and the click, if on, MUST keep to the bars. Outside the clip playback
  MUST run straight on.
- **FR-055**: When Play is pressed with Loop on and the playhead outside the clip of the pattern
  on show, the playhead MUST first move to that clip's start. When the pattern on show changes
  during the repeat, playback MUST continue at the start of the new pattern's clip when the span
  that is sounding ends (FR-057 says when that is one repetition later). The same MUST hold
  when a change to the clip of the pattern on show (a shorter clip, a move) leaves the playhead
  outside it: the span that is sounding ends, and playback continues at the clip's start.
- **FR-056**: A passage from a span's end to its start MUST be free of any gap, click or doubled
  hit: the first step of each pass MUST begin exactly one span after the first step of the pass
  before it (within 1 ms); drum sounds and effect tails that are ringing MUST ring on across it;
  the audio of other tracks MUST be faded out and in within 10 ms. The readout and the playhead
  MUST show the true position throughout. No edit to a pattern, to its length or to its clip,
  and no change of the pattern on show, may cost such a passage (FR-057). Three actions
  interrupt other tracks' audio by themselves, repeat or not: moving the playhead, changing the
  tempo while the project plays, and a change to those tracks' own clips (which Pads reaches
  through undo and redo alone). A passage that comes within 200 ms after one of them MAY carry
  that interruption on, for the tracks it touched; its drums and its timing MUST still be
  exact.
- **FR-057**: Opening Pads while the project plays MUST NOT move the playhead: the repeat begins
  when the playhead next reaches the end of a repetition inside the clip. Leaving Pads for
  Timeline, or switching Loop off, MUST let playback run straight on from where it is, and
  switching Loop on MUST begin the repeat at the end of the repetition the playhead is in, each
  without a gap. A passage has to be prepared: a change that asks for another one (Loop switched
  on, Pads opened, another pattern on show, another pattern length, a beat of another length,
  another length of the clip) and comes less than 200 ms before the end of the span that is
  sounding MAY take effect one repetition later. Until it does, playback MUST go on as it was:
  a repeat that was running repeats once more, exactly, and playback that was running straight
  on runs on (past the clip's end, if that comes first, as FR-054 says). The time the
  preparation takes MUST be measured on the reference devices and stay under 200 ms there. With
  the screen locked or the app behind another, a repeat that was running MUST go on.

**Beats and the quick tools**

- **FR-058**: "Beats" MUST list built-in patterns by style name for the project's time
  signature: at least eight for 4/4 (among them Rock, Pop, Hip-Hop, House, Funk, Reggaeton, Drum
  and Bass and Ballad) and at least one for each of the other five signatures. A beat is one or
  two bars. Choosing one MUST replace the hits and the length of the pattern on show, leave the
  kit, the swing, the sounds' settings and the clip as they are, be heard at once if the project
  plays, and be one undo step. The beats MUST be the project's own work.
- **FR-059**: Every sound's menu MUST offer "Fill" with "Every step", "Every 2nd step" and
  "Every 4th step", which replaces that sound's hits throughout the pattern with Normal hits on
  those steps counted from each bar's first step, and "Clear", which removes that sound's hits
  throughout the pattern. Each MUST be one undo step.
- **FR-060**: "Clear pattern" MUST remove every hit of the pattern on show without a question,
  show the message "Pattern cleared" with "Undo", and be one undo step.

**Undo, saving and the project document**

- **FR-061**: Every change this feature makes to a project MUST be a project edit in feature
  009's one history (its FR-035): adding a drum track or a pattern; a pattern clip's move,
  length, split, duplication and deletion; a tap, a paint, a level, a fill, a clear, a beat, a
  pattern length; a kit, a completed swing change, a sound's level, mute and solo. Undo and Redo
  MUST be on the sequencer's toolbar and under the platform's shortcuts, MUST work during
  playback, and a step that changes something not on show MUST be named in a short message, as
  feature 013 does (its FR-015). The bar on show, the selected sound, the mode, Loop and Follow
  are not undo steps.
- **FR-062**: This feature's edits MUST be saved as every project edit is (009 FR-046). The
  project document (009 FR-049) MUST carry, for every drum track, that it is one, its kit, its
  swing and every sound's level, mute and solo, and for every pattern clip its start, length,
  offset and name and its pattern: the length in bars and every hit with its sound, its bar,
  its place in the bar and its level, hidden hits (FR-028) included. A pattern clip's start and
  length are in beats (the start as every clip's); a hit's bar, its step in the bar (a
  sixteenth note) and the clip's offset in bars are whole numbers, the counts the
  constitution's Principle V names for a drum pattern (v1.6.0), so that FR-028 holds without a
  pattern being rewritten. The same document MUST open as the same project and sound the same
  on either platform. A document written before this feature MUST open, play and be saved
  exactly as before.
- **FR-063**: A project that names a kit this version does not know MUST open: the first kit
  plays in its place, the picker shows the unknown kit's name as unavailable, and the document
  keeps that name until the user chooses another kit. The plan MUST establish what a version of
  the app from before this feature does with a document that holds drum tracks, and MUST choose
  the document's format version so that such a version cannot silently drop them when it saves.
- **FR-064**: The pattern on show, the selected sound, the bar on show, Loop and Follow are
  conveniences of the device: they MUST be kept beside the project while it is on the device and
  MUST NOT be part of the document.

**Pointer, keyboard and assistive technology**

- **FR-065**: Every control of this feature MUST measure at least 44 dp, show a hover state
  under a pointer and a visible focus indicator, and show a tooltip when it has no visible name
  (011 FR-011). With a pointer a click MUST toggle a step, a press-and-drag MUST paint without a
  long press, a right-click MUST open the menus of FR-019 and FR-039 at the pointer (011
  FR-012), the wheel MUST scroll the rows, and the handle of FR-020 MUST show a resize pointer
  where the platform has one (011 FR-015). Everything a drag does MUST also be possible with
  single taps, clicks or keys (FR-030, FR-037, FR-066).
- **FR-066**: Keyboard on Pads: Space MUST start and stop playback and the platform's undo and
  redo shortcuts MUST work, as on Timeline; Tab MUST move through the toolbar, the controls, the
  sounds, the steps (one stop), the bar chips and the transport bar in that order. With focus in
  the steps: Left and Right MUST move one step and stop at the bar's ends, Up and Down MUST move
  to the neighbouring sound and select it, in both forms, Home and End MUST move to the
  bar's first and last step, Enter MUST do what a tap does in the mode (in Steps it adds a
  Normal hit or removes the hit; in Level it moves a hit to its next level and leaves an empty
  step empty, FR-039), "1", "2" and "3" MUST set Soft, Normal
  and Accent (adding the hit to an empty step), Delete and Backspace MUST remove the hit, and
  Page Up and Page Down MUST show the previous and the next bar. "L" MUST switch Loop, and "M"
  and "O" MUST mute and solo the selected sound. On Timeline, Enter MUST open the selected
  pattern clip (FR-018), with FR-020's and FR-023's keys. No key except Escape MUST act while
  focus is in a text field (011 FR-023).
- **FR-067**: For screen readers every step MUST be a switch that announces its sound, its
  number among the bar's steps, its bar when the pattern has more than one, and its state: off,
  or on with its level ("Kick, step 5 of 16, on, Accent"), with actions to set each level and
  to remove the hit, in both modes; activating the switch does what a tap does in the mode. A
  sound's pad MUST announce its name, whether it is selected, muted or soloed, and that
  activating it plays it; the level MUST be an adjustable control announcing its value; the bar
  chips, the mode, Loop, the kit and the swing MUST announce their value or state. On Timeline a
  pattern clip MUST announce its name, that it is a pattern, its track, its starting bar and its
  length in bars. The overview is a picture and MUST NOT be offered as controls. Nothing MUST be
  announced as the playhead moves or a hit sounds. Every control MUST carry a stable test
  identifier.
- **FR-068**: Under the platform's reduce-motion setting the sounding step MUST still be marked
  (it is information, as feature 009 holds of the playhead), while the pulses of FR-043 and
  animated changes of the bar on show and of the form MUST NOT be shown.
- **FR-069**: The platform's modifier with 1 to 6 MUST open the destination at that place in the
  navigation (011 FR-017 is amended by this; Projects moves to 5 and Profile to 6). The shortcut
  sheet and the system's shortcut overview (011 FR-022) MUST gain a "Pads" group with the keys
  of FR-066, and Timeline's group the keys of FR-018, FR-020 and FR-023.

**Design system, tests and evidence**

- **FR-070**: All colours, type styles, spacing, radii and icons MUST come from the shared
  design system. The sound pads MUST use its pad colours (the pad at rest, the selected pad and,
  for the pulse, the active pad). A hit MUST be drawn in the active pad colour, the one pad
  colour that gives FR-040's 3:1 against an empty step. Empty steps MUST use its canvas and its
  first surface level, the sounding step its playhead colour, and a pattern clip its track's
  colour as every clip does. The concept screens' own palette and their
  per-row pink, lavender, amber and cyan MUST NOT be used. A token this feature needs and the
  design system lacks MUST be added to `DESIGN.md` and `theme.json` first.
- **FR-071**: Automated tests MUST cover, without a device: the steps of a bar in each of the
  six signatures; taps, paints, levels, fills, clears and beats with their undo and redo;
  lengthening and shortening a pattern; what a signature change keeps, hides and brings back;
  the placement rule; a clip's repetition, offset and cut end; move, length, split and duplicate
  with their limits; which pattern is on show after each event of FR-005; the times of hits at
  several tempos and swings, including across a repeat; the span of the repeat for each case of
  FR-054 and FR-055; the document written and read back, an earlier document, and an unknown
  kit; and which form is shown at given window sizes and signatures. The sound's own tests MUST
  cover the levels of FR-026, the hat rule, the timing of FR-051 and the passage of FR-056.
- **FR-072**: The feature MUST deliver screenshots, on Android and on the iOS simulator, of: the
  empty state; the focus form on a phone held upright, in Steps and in Level, and held sideways;
  the grid form on a tablet held sideways and the focus form on a tablet held upright
  (FR-031); a two-bar
  pattern with its chips; the kit picker; Beats; a 3/4 and a 7/8 pattern; Timeline with a drum
  track and a selected pattern clip showing its handle, at compact and at expanded width; and
  the focus form at the largest font size.
- **FR-073**: Any dependency added for this feature MUST carry a permissive licence and be
  recorded in the licence inventory, as the constitution requires.
- **FR-074**: A project's card in Projects (009 FR-051, FR-054) MUST count drum tracks among the
  tracks and pattern clips in the project's length. The card's overview picture is not changed
  by this feature.

**What this feature does not include**

- **FR-075** (amended 2026-12-28, feature 015): This feature MUST NOT include: recording taps
  into a pattern or any other live
  entry (finger drumming is heard, not written); step sizes other than a sixteenth (eighths,
  thirty-seconds, triplets); note repeat, flams, chance, per-step pitch, pan or timing; a length
  or a rate of its own for one sound; playback directions; a dice or a humanise control;
  patterns longer than four bars; patterns shared between clips, a pattern library across
  projects or user-saved beats; the user's own samples, kits beyond the four, swapping or tuning
  a kit's sounds; pitched or melodic patterns; MIDI or hardware controllers; effects, pan or a
  mixer strip for a single sound; automation of any setting here (the next feature); turning a
  pattern into audio or audio into a pattern, and export; a loop region, a loop control or
  playback speed on Timeline; recording while the repeat runs; a beat-maker outside a project;
  the sequencer inline under its track on Timeline; the concept's "Sound Pads" categories and
  the loop library; renaming a pattern; a handle, "Duplicate" or any new edit for audio clips; a
  change to the demo project; or a change to Tuner, Metronome, Projects or Profile beyond the
  navigation item. Since feature 015 (its FR-002) the exclusion of "automation of any setting
  here" has ended for what a drum track shares with every track: its volume, its pan and the
  settings of its rack's effects can each carry an automation curve. Its kit, its swing and its
  sounds' levels stay without automation (its FR-003), automation is not shown or edited on Pads
  (its FR-065), and the Pads destination is not changed.

### Performance instrumentation declared by this feature

- Journeys added: one new journey, `pads`, on both platforms: open Projects, open the demo
  project from its card, open Pads, tap "Add drum track", tap eight steps of the kick, select
  the hat and paint a row, press play and let eight passes of the repeat go by, add and remove
  hits while it plays, choose each of the four kits, switch to Level and change three hits, set
  Swing to 50 % and back, choose "2 bars" and switch between the two bars, choose a beat, switch
  Loop off and on, go to Timeline while it plays, drag the pattern clip's handle two bars
  shorter and back, duplicate the clip, open the copy with a double tap, pause, undo until the
  project is as it was, and return to the start. The journey runs once in the focus form (the
  phone) and, where a device offers it, once in the grid form. A second phase, `pads-load`, adds
  four drum tracks with every step filled to the load project of feature 013 and plays it for
  thirty seconds with the sequencer open while a row is painted. The `timeline`, `mixer` and
  `effects` journeys are not changed. The `recording` and `stress` journeys, the recording soak
  and the screenshot matrix tap "+ Track" and from this feature on also tap "Audio track" in
  its menu (FR-007); they keep their steps and their sections, so every history stays
  comparable.
- Sections added to the catalogue (a pads family; the timeline family for the pattern clip's
  draw; the engine family for the last three):
  sequencer open (the tap on Pads, or on a clip, to the first frame with the steps drawn), step
  toggle (the touch to the frame that shows the step's new state), step paint (the per-frame
  cost of a paint), sounding-step frame (the per-frame cost of the marks and pulses of FR-043
  during playback), form change (a resize across the forms to the first complete frame), kit
  change (the choice to the first block that sounds with the new kit), pattern clip draw (the
  miniature of one clip on Timeline), pad to sound (the touch on a sound's pad to the first
  block that carries it, FR-046), edit to sound (a step's change to the first block that
  reflects it, FR-041), and, for the engine's own test target rather than the device sessions,
  pattern render (one block of a drum track with every step filled).
- Counters added: late hits (hits that could not begin at their place, FR-051, because more
  fell into one stretch than the engine holds or because their sound was not loaded; expected
  zero), passages of the repeat that were not exact through no action of the user's (FR-056
  names the three actions that are not counted; expected zero) and the highest number of drum
  sounds ringing at once, beside feature 009's underruns and starvation and the peak callback
  load, which are read during both phases from the existing counters.
- Anchors: the Pads navigation item, "Add drum track", "Add pattern", every sound's pad, M, S,
  level and menu with its entries, every step, the overview, the bar chips, the mode switch,
  Loop, Follow, the kit picker and its entries, Swing, Pattern length and its entries, Beats and
  its entries, Clear pattern, the pattern picker and its entries, the placement readout and its
  two buttons, Undo and Redo, and on Timeline the "+ Track" menu's entries, the header's pads
  button, every pattern clip, its handle and its menu entries carry stable identifiers.
- Baseline profile: Pads is a new primary destination and Timeline gains main interactions, so
  the Android baseline profile MUST be regenerated and committed in this feature (feature 008's
  rule).
- After the merge the feature MUST be measured with a labelled session on every available
  device and simulator; the report is pull-request evidence. The startup family MUST NOT regress
  by more than the gate, the step toggle, step paint and sounding-step frame sections MUST stay
  within one frame on the reference devices, and the counters MUST read zero underruns, zero
  starvation, zero late hits and zero inexact passages there. A target the pipeline cannot
  measure is named with the reason; simulators are measured as non-reference series, without
  gates.

### Key Entities

- **Drum Track**: a track of the project that plays a kit instead of audio: everything a track
  has (name, label, colour, gain, pan, mute, solo, rack), plus its kit, its swing and its eight
  sound settings; holds pattern clips.
- **Kit**: a named set of eight sounds in fixed roles (Kick, Snare, Clap, Closed Hat, Open Hat,
  Low Tom, High Tom, Crash); built in, never edited.
- **Sound Setting**: one sound's level, mute and solo on one drum track.
- **Pattern Clip**: a block on a drum track's lane: start, length, offset into its pattern, name;
  owns exactly one pattern and repeats it.
- **Pattern**: one, two or four bars of steps for the eight sounds; belongs to one pattern clip
  and to no kit.
- **Hit**: a sound played on a step of a bar of a pattern, at one of three levels (Soft, Normal,
  Accent).
- **Beat**: a built-in pattern for one time signature with a style name; copied into a pattern
  when chosen, never linked to it.
- **Repeat Span**: the repetition of the pattern on show that the playhead is in, as far as it
  lies inside the clip; derived during playback on Pads, never saved.
- **Sequencer View State**: for each project on the device: the pattern on show, the selected
  sound, the bar on show, Loop and Follow; never part of the document. The mode is not kept.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: A person who has never seen the screen makes a beat of at least four hits and
  hears it repeat within 60 seconds of first opening Pads, without being told anything; in the
  owner's check with at least three such people, each one does.
- **SC-002**: On a phone 360 dp wide, the beat "kick on beats 1 and 3, snare on 2 and 4, closed
  hat on every second step" is entered in no more than 12 touches and 20 seconds from the empty
  pattern, and in ten such entries by one tester at least nine contain no hit on a wrong step.
- **SC-003**: At every supported window size, in both forms and in all six time signatures,
  every step and every sound pad measures at least 44 dp in each direction, and nothing is cut
  off, overlapped or scrollable sideways.
- **SC-004**: In ten minutes of a repeating pattern with the click on, on each reference device,
  every hit begins within 1 ms of its place, the last pass is no later against the click than
  the first, and the same pattern on Android and on iOS gives the same hit times within 1 ms.
- **SC-005**: In 500 passages of the repeat with other tracks and effects sounding, none has a
  gap, a click or a doubled hit, and the counter of inexact passages reads zero.
- **SC-006**: A touch on a sound's pad is heard within 80 ms, and a tapped step shows its new
  state within one frame, in at least 95 of 100 touches on each reference device.
- **SC-007**: Painting steps and playing with the marks of FR-043 keep the display's rate on
  the reference devices: the step toggle, step paint and sounding-step frame sections stay
  within one frame. Changing the bar on show has no section of its own and is judged on the
  release build.
- **SC-008**: The load project of feature 013 with four added drum tracks, every step filled,
  plays for two minutes on each reference device with the sequencer open and steps being
  painted, with zero underruns and zero late hits.
- **SC-009**: A project with drum tracks, closed and opened again, is the same in every respect
  the document carries; opened on the other platform it is the same project and sounds the same;
  a project from before this feature opens, plays and saves exactly as before.
- **SC-010**: Every action of the feature can be completed with a pointer alone, with a keyboard
  alone and with the platform's screen reader alone, and the journey of user story 8 passes on a
  device without a touchscreen.
- **SC-011**: The four kits add no more than 3 MB to the app's download, and every one of their
  32 sounds has its origin and licence in the licence inventory.
- **SC-012**: After the merge, the labelled performance session shows the startup family within
  the gate and the journeys of the earlier features without a regression beyond the gate.

## Assumptions

- **"Google Stage" is Google Stitch.** The owner's dictated requests have used these words for
  the project's Stitch designs before (spec 004); if a different product was meant, it can be
  added in a clarification session.
- **Build order and the constitution.** The owner's request is taken as the decision to build
  the drum sequencer before automation. The amendment described under "Where this feature sits
  in the build order" was made through `/speckit-constitution` on 2026-12-07 (v1.5.0), the
  one on how a pattern's places are stored on 2026-12-08 (v1.6.0), and the one that names the
  bridge's tests as the exception to the fake engine the same day (v1.6.1).
- **The destination keeps the name "Pads".** It is the name the constitution and the concept
  give it, the eight sound pads are playable there, and it leaves room for the live entry and
  the sound pads of later features. With it the navigation has six items, as it had until
  2026-10-17.
- **A pattern clip owns its pattern**, by the owner's decision (Clarifications). Copies are
  independent, as in Logic, so that a change in one part of a song never changes another by
  surprise; repeating one pattern is done by a longer clip, and a beat used in several places is
  changed in each or duplicated again.
- **Three levels, not 127**, by the owner's decision (Clarifications): chosen for a phone and
  for agreement with the metronome's three levels; the concept's numbers are not followed. A
  finer loudness can come with live entry.
- **Sixteenth-note steps and at most four bars.** They cover the beats of the styles listed in
  FR-058; rolls and triplets need the step sizes and note repeat that FR-075 leaves out.
- **A new pattern clip runs to the end of the song** (at least four bars): most beats are meant
  to run under the whole recording, and a clip is shortened in one drag.
- **Adding a drum track opens the sequencer**, because a drum track is added in order to make a
  beat; Back returns to Timeline.
- **Swing on the 0 to 100 % scale**, as the concept shows it, with 100 % the triplet. In the
  scale of the MPC and of Roger Linn this is 50 % to 67 %; the harder shuffle beyond a triplet
  is not offered.
- **80 ms from pad to sound** is the figure for hearing a sound, not for playing it in time: the
  tighter figure that finger drumming needs belongs to the feature that records taps.
- **The repeat exists on Pads only, and recording belongs to Timeline.** A musician records
  over the drums on Timeline, where the song plays straight through.
- **Four kits of eight fixed sounds.** Whether the sounds are recorded, taken from public-domain
  collections (the research names Versilian's VCSL, the samples bundled with Sonic Pi and
  Karoryfer's CC0 kits as candidates to examine) or generated is for the plan; FR-049 sets the
  licence, the size and the balance. The kit names avoid other makers' product names.
- **The grid form needs about 1 010 dp** of its own width for a 4/4 bar (the steps at 44 dp
  beside the pad, M, S and the menu of every row), a window of about 1 110 dp with the
  navigation rail, and a window at least 480 dp tall. Tablets held sideways and desktop windows
  of that size show it; every tablet held upright and narrower windows show the focus form for
  a 4/4 bar, and phones show it in both orientations and every signature, by the owner's
  decisions (Clarifications). A fuller
  view for a tablet held upright can be judged once the owner has seen the focus form there.
- **Haptics** follow the system's own setting; the app adds no setting for them.
- **Audio clips keep feature 009's edits.** The handle and "Duplicate" are for pattern clips;
  offering them for audio clips is a separate decision.
- **Reference devices** are the ones the earlier features measure on (the Pixel 6 Pro and the
  iPhone 14 of the performance pipeline).
- **Stitch.** The two concept screens are brought in line with what is built after the owner
  has seen it, as for the earlier features, and not before the owner agrees.
- **Later features** this one prepares for: live entry with the pads, the user's own sounds,
  note repeat and chance, automation of a drum track's settings (feature 015), loop regions on
  Timeline, and export.
