---
name: 'Tembra Audio'
description: 'Migrated visual design tokens and aesthetic guidelines deterministically extracted from legacy Hatter project.'
title: 'Tembra Audio'
version: 1.0.0
generated: true
colors:
  primary: '#a78bfa'
  on-primary: '#000000'
  primary-hover: '#c0a0ff'
  secondary: '#ffafd3'
  accent: '#ffafd3'
  neutral: '#131316'
  surface: '#1e293b'
  on-surface: '#f8fafc'
  on-surface-variant: '#94a3b8'
  surface-dim: '#0f172a'
  surface-container: '#334155'
  background: '#0f172a'
  text-primary: '#f8fafc'
  text-secondary: '#94a3b8'
  text-muted: '#64748b'
  border: '#334155'
  outline: '#334155'
  border-subtle: '#1e293b'
  error: '#ef4444'
  success: '#10b981'
typography:
  display-lg:
    fontFamily: 'Space Grotesk'
    fontSize: 48px
    fontWeight: 700
    lineHeight: 1.2
  display-lg-mobile:
    fontFamily: 'Space Grotesk'
    fontSize: 36px
    fontWeight: 700
    lineHeight: 1.25
  headline-lg:
    fontFamily: 'Space Grotesk'
    fontSize: 32px
    fontWeight: 700
    lineHeight: 1.25
  headline-md:
    fontFamily: 'Space Grotesk'
    fontSize: 28px
    fontWeight: 600
    lineHeight: 1.25
  headline-sm:
    fontFamily: 'Space Grotesk'
    fontSize: 24px
    fontWeight: 600
    lineHeight: 1.3
  title-lg:
    fontFamily: 'Space Grotesk'
    fontSize: 20px
    fontWeight: 600
    lineHeight: 1.3
  body-md:
    fontFamily: 'Inter'
    fontSize: 16px
    fontWeight: 400
    lineHeight: 1.5
  body-sm:
    fontFamily: 'Inter'
    fontSize: 14px
    fontWeight: 400
    lineHeight: 1.5
  label-sm:
    fontFamily: 'Inter'
    fontSize: 12px
    fontWeight: 500
    lineHeight: 1.5
rounded:
  sm: 2px
  DEFAULT: 4px
  md: 6px
  lg: 8px
  xl: 12px
  full: 9999px
spacing:
  unit: 8px
  xs: 4px
  sm: 8px
  md: 16px
  lg: 24px
  xl: 32px
motion:
  fast:
    duration: 150ms
    timingFunction: ease-out
  standard:
    duration: 250ms
    timingFunction: ease-in-out
---

<!--
Source of truth: Google Stitch project "MIGRATED COPY of Tembra Audio DAW Design"
https://stitch.google.com/projects/16693028110420337061
Design system asset: assets/canvas_node_node_assets_fb1657e091d24ba8a3e2aa5dee703ce3 (version 1), which
Stitch's migration of 2026-12-04 derived from assets/fb1657e091d24ba8a3e2aa5dee703ce3 of the original
project 12040171611712589599.
Pulled verbatim via the Stitch MCP server (list_design_systems) on 2026-12-07, replacing the original
project's design system. The component sections from "Recording" on were written in this repository
(2026-10-06 to 2026-12-03) and are carried over. Edit in Stitch, then re-pull; do not hand-edit here.
theme.json still holds the original project's tokens, which the app's theme follows.
-->

# Design System Specification

## Overview
Migrated visual design tokens and aesthetic guidelines deterministically extracted from legacy Hatter project.

## Colors
- **Primary**: #a78bfa
- **On-Primary**: #000000
- **Secondary**: #ffafd3
- **Neutral Surface**: #131316
- **Accent**: #ffafd3

### Color Palette
| Role | Token | Hex | Swatch | Luminance | Usage |
| :--- | :--- | :--- | :---: | :---: | :--- |
| Primary Brand | `colors.primary` | #a78bfa | ■ | 0.34 | Main action buttons, active navigation links, branding accents |
| On-Primary | `colors.on-primary` | #000000 | ■ | 0.00 | High-contrast text on primary background |
| Primary Hover | `colors.primary-hover` | #c0a0ff | ■ | 0.44 | Hover states for primary interactive elements |
| Secondary | `colors.secondary` | #ffafd3 | ■ | 0.57 | Auxiliary badges, chips, secondary highlights |
| Neutral Surface | `colors.neutral` | #131316 | ■ | 0.01 | Card surfaces, modal backdrops, containers |
| Accent | `colors.accent` | #ffafd3 | ■ | 0.57 | Highlights, focus rings, callouts |
| Surface | `colors.surface` | #1e293b | ■ | 0.02 | Card containers, modal backgrounds |
| Surface Dim | `colors.surface-dim` | #0f172a | ■ | 0.01 | Table headers, secondary card backgrounds |
| Surface Container | `colors.surface-container` | #334155 | ■ | 0.05 | Recessed containers, form input backgrounds |
| Page Background | `colors.background` | #0f172a | ■ | 0.01 | Main viewport canvas background |
| Primary Text | `colors.text-primary` | #f8fafc | ■ | 0.95 | Headings, primary readable content |
| Secondary Text | `colors.text-secondary` | #94a3b8 | ■ | 0.36 | Subtitles, helper text |
| Muted Text | `colors.text-muted` | #64748b | ■ | 0.17 | Placeholder text, disabled labels |
| Border | `colors.border` | #334155 | ■ | 0.05 | Dividers, card borders |
| Border Subtle | `colors.border-subtle` | #1e293b | ■ | 0.02 | Subtle container borders |
| Error | `colors.error` | #ef4444 | ■ | 0.23 | Destructive actions, validation errors |
| Success | `colors.success` | #10b981 | ■ | 0.36 | Positive status confirmation |

## Typography
- **Display Font**: Space Grotesk
- **Body Font**: Inter
- **Base Size**: 16px
- **Scale**: 1.25 (Major Third)

### Typography Scale
| Level | Font Family | Size | Weight | Line Height | Tailwind Class | Usage |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| Display | Space Grotesk | 48px | 700 (Bold) | 1.2 | `text-5xl font-bold` | Hero section headlines |
| Headline | Space Grotesk | 28px | 600 (Semibold) | 1.25 | `text-2xl font-semibold` | Page section titles, modal headers |
| Title | Space Grotesk | 20px | 600 (Semibold) | 1.3 | `text-xl font-semibold` | Card titles, group headers |
| Body | Inter | 16px | 400 (Regular) | 1.5 | `text-base font-normal` | Main paragraph text, list items |
| Caption | Inter | 12px | 500 (Medium) | 1.5 | `text-xs font-medium` | Timestamps, footnotes, tooltips |

## Layout & Spacing
- **Base Grid**: 8px
- **Canvas Shelf Spacing**: 80px
- **Screen Margins**: 24px

### Spacing & Geometry
- **Base Grid**: 8px baseline (`xs: 4px`, `sm: 8px`, `md: 16px`, `lg: 24px`, `xl: 32px`).
- **Border Radius**: 2px (`rounded-sm`), 4px (`rounded`), 6px (`rounded-md`), 8px (`rounded-lg`), 12px (`rounded-xl`), 9999px (`rounded-full`).

## Elevation & Depth
- **Flat Surface (`shadow-none`)**: Base page canvas and inline cards.
- **Raised Surface (`shadow-sm` / `shadow-md`)**: Interactive cards, dropdown menus, and sticky headers.
- **Overlay Surface (`shadow-xl`)**: Modals, drawers, and floating popovers.

## Shapes
- **Border Radius**: rounded-full (9999px)
- **Card Radius**: rounded-xl (12px)

## Motion & Micro-interaction
- **Fast (`150ms ease-out`)**: Button hover states, focus rings, and toggle switches.
- **Standard (`250ms ease-in-out`)**: Drawer transitions, modal entrances, and tab switches.

## Voice & Content Strategy
- **Clarity First**: Use concise, action-oriented labels for interactive controls and navigation.
- **Consistent Hierarchy**: Pair clear section headings with scannable supporting copy.

## Do's and Don'ts
- **Do**: Use semantic color and spacing tokens from `DESIGN.md` and `tailwind.config.js`.
- **Don't**: Introduce ad-hoc hardcoded hex values or off-grid spacing when a design system token exists.

## Component Guidelines
- **Buttons**: Primary buttons use `bg-primary hover:bg-primary-hover text-white rounded font-medium px-4 py-2`. Secondary buttons use `bg-surface-container hover:bg-surface-dim text-text-primary border border-border rounded px-4 py-2`.
- **Cards**: Surface containers use `bg-surface border border-border rounded-lg p-6`.
- **Inputs**: Form fields use `bg-surface border border-border focus:border-primary text-text-primary rounded px-3 py-2`.

### Recording: arm, Record and the input meter
- **Arm toggle:** a 44px target in every track header after M and S: a hollow circle in `outline` at rest, a filled `record` disc when the track is armed. Only one track is armed at a time.
- **Record control:** a 44px target drawing the record circle in `record`. Idle is the hollow circle; count-in is the filled disc with a ring that pulses out once per beat (still under reduce motion); recording is the filled disc with a soft glow. It sits in the transport bar from 432px wide, between Forward and the readout; below that it moves into the armed track's compact header, in the place of the instrument chip. While a take runs, the readout counts the take, and during the count-in it reads `Count-in N`.
- **Input meter:** a 4px bar along the armed header's bottom edge, from −60 dB to 0 dB: `meter_body` up to −6 dB, `meter_warning` above, a 2px peak-hold mark, and a small `meter_clip` square at the right end that lights while the input has clipped and clears on a tap. Nothing is drawn while no track is armed.
- **Growing take:** the take is drawn as an ordinary clip in the track's tint, named `Take N`, growing from its start to the playhead, with its waveform filling in as it records.
- **Monitoring:** a headphones toggle in the toolbar on tablets ("Monitor input" in the overflow menu on phones). It is refused on the built-in speaker, with the snackbar "Connect headphones to monitor the input".
- **Messages:** a denied microphone shows the snackbar "Microphone access is needed to record" with "Open settings"; leaving during a take asks "Stop recording?" with "Stop recording and leave" and "Keep recording"; the count-in length (Off, 1 bar, 2 bars) lives in the metronome settings sheet.

### Timeline toolbar, metronome and inline settings (the owner's review of 2026-12-03)
- **Metronome:** the transport bar's metronome button is the only metronome control on Timeline at every width; its disc fills in `secondary-container` while the click is on, and a tap opens the metronome settings sheet, whose title row ends with the click's on/off switch. The toolbar has no metronome button and its overflow menu no "Metronome settings".
- **Snap:** chosen from the toolbar's overflow menu (`Snap: 1/16`, opening the snap sheet) at every width; the toolbar row carries no snap pill.
- **Mixer button:** the toolbar's Mixer button is the mixer's only toolbar entry; the overflow repeats it only when the compact bar has no room for it.
- **Inline track settings (840px and wider):** the form opens beneath the track and fills the lanes' area, pinned to the visible lanes; the column of track headers stays uncovered beside it.

### Mixer: strips, fader, knob, meters and VU
- **The sheet:** the mixer rises over the timeline's lanes from a 32px grabber row (the pill and the label `Mixer`; `surface-level-2` with the 16px top corners, a 1px `surface-level-2-border` seam). Two heights on phones and tablets: half (the larger of 256px and 45% of the lanes box; on expanded windows the height that leaves two lanes visible) and full; phone landscape has the full height only. The Mixer button sits in the toolbar after Redo (in the overflow menu, `Mixer`, when the compact bar is too narrow at a large font); `X` toggles it. Where the platform has free-form windows an `open_in_new` icon button at the grabber's end opens the console in a window of its own. That window opens with a header row on `surface-level-2`: an `arrow_back` icon button named `Back to Timeline` and the title `Mixer`; the button, Back and Escape close the window and bring Timeline forward (2026-12-03: a full-screen window otherwise had no way back).
- **Strip:** 72px wide, top to bottom the track number (`tabular-param`), in the full form a VU dial and the pan knob, the Solo and Mute toggles (36px, `S` and `M`; Solo lit in `primary`, Mute dimly in `primary` at 35% with the letter in `on-surface`), the fader with the level meter beside it, the ellipsised track name (`label-md`); a 4px band in the track's tint along the base, dimmed with the strip when the track is not heard. The selected track's number and name read as selected; the strips scroll horizontally with a scrollbar under a mouse; the master strip is pinned at the right in `surface-level-3`.
- **Fader:** a 4px rail in `surface-container-highest` with the lit part below the handle in `primary`, a 44×28px handle (`surface-container-high`, `surface-container-highest` on hover, an `on-surface` centre line) and `micro-label` scale marks (+6, 0, −6, −12, −24, −40, −∞ in `on-surface-variant`); at least 120px of throw. A console taper: 0 dB at 70% of the travel, the top +6 dB, the bottom −∞. Keyboard focus draws the 2px `primary` ring; the hover layer tints the whole rail area. The master's fader is the same part in percent (0–100, home 80).
- **Pan knob:** a 40px dial (`surface-container-high`) with a 270° arc from lower left over the top to lower right in `outline-variant`, the turned part from the centre to the pointer in `primary`, an `on-surface` pointer; readout `C`, `L 35`, `R 20` in the track header under the gain. A vertical drag of 2px per percent, a release within 5% snaps to the centre, a double tap returns to it.
- **Level meter:** two 6px bars (left and right) under a clip square, `meter_body` to −6 dB and `meter_warning` above, a 2px peak-hold mark; the square lights `meter_clip` when the strip clipped and clears on a tap. The master's meter is the same part on the summed output.
- **VU dial:** a 48×28px half-dial in the full form, −20 to +3 VU with 0 VU at −18 dBFS, the needle's region above 0 VU in `meter_warning`; it reads the level's RMS, the bars read peaks.
- **Tooltips and hover:** every control names itself on hover and keyboard focus (`Drums, gain`, `Drums, pan`, `Master volume`); the hover layer is `on-surface` at 8% over the control's whole hit area.

### Effects: racks, cards, plots, handles, knobs and the reduction meter
Added 2026-11-23 with feature 013, from what the app draws (`app/shared/ui/.../ui/effects`, `ui/curve`, `ui/designsystem/Knob.kt`); no token was added for it. Effects have no destination: a track's rack is the "Effects" section of its settings, and the master's rack is a screen opened from the mixer.
- **The rack:** a header with the title `Effects` and the rack's switch (on the settings screen and the master effects screen also Undo and Redo), then the effects' cards in order, then `Add effect`, which opens a list of the five effects, each with its glyph, its name and one line about it. An empty rack says `No effects yet. Add one to shape this track.` The cards stand in one column, in two where the rack itself is wide enough. Adding, removing and moving a card are animated moves over the standard transition time, at once under reduce motion.
- **Card:** the design system's card. Its header is a 56px row: the effect's 24px glyph, its name in `label-lg` over the preset's name in `label-sm` (`on-surface-variant`), the effect's switch and a menu button (Presets, Move up, Move down, Reset to default, Remove). A collapsed card is that row alone, with a 72×24px picture of the effect's curve before the switch; a tap on the row opens or collapses it, and on a phone one card is open at a time. An open card shows the plot, 160px tall, above its chips and knobs; in a window shorter than 480px the plot stands beside them, never under 120px tall. A card whose effect does not sound is drawn at 40% opacity with every control still live. An effect of a type this version does not know reads `Unavailable effect` and offers only the moves and Remove.
- **Plot:** a `canvas-level-0` panel with the default radius. Grid lines in `grid-overlay-faint` with `tabular-param` labels in `on-surface-variant`, the baseline in `grid-overlay`, the curve 2px in `lavender-primary` with round caps, reference lines and a second curve 1px (`outline`; the diagonal and the markers in 4px dashes). Each effect draws what it does: the distortion its input-to-output curve against the dashed diagonal; the equaliser its response over pitch with a faintly tinted area between the curve and the line it stands on and one numbered node per band; the compressor level in against level out, with a 4px dot riding the curve at the level of the sound coming in; the reverb its decay, with a marker at the pre-delay; the delay its echoes as 3px bars with the curve through their tops, mirrored for ping-pong. A dragged handle or knob moves the curve in the same frame; a jump (a chip, a preset, a reset, undo) glides from the shape on screen to the new one over the standard transition time, and an opening card draws its curve in from the plain shape.
- **Handle:** the draggable point on a plot: a `lavender-primary` node of 9px radius with an `on-surface` centre (a ring alone while its band or effect is off, the band's number in the middle on the equaliser). Pressed, dragged or focused it grows to 12px inside a `clip-glow` halo and shows its value beside it in `tabular-param` on `surface-level-4` with a seam border, on the side of the plot that has room; keyboard focus adds the `primary` ring. Under a hovering pointer the plot shows the values at the pointer.
- **Knob:** the mixer's 40px dial generalised to every continuous setting (the pan knob is now one of them): `surface-container-high`, `surface-container-highest` on hover, a 270° arc in `outline-variant` lit in `primary` from the setting's origin to the `on-surface` pointer. Under it the setting's name in `label-sm` (`on-surface-variant`) and its value in `on-surface`. A vertical drag of 200px covers the travel from the origin to its far end, a double tap returns to the default, the wheel and the arrow keys move one step; an unavailable knob is drawn faded and still names itself.
- **Chips:** an effect's choices (the distortion's character, a band's type and slope) are the design system's chip row; Sync and Ping-pong on the delay are single chips that switch on and off.
- **Reduction meter:** a 44px column at the right of the compressor's plot: one bar as wide as a bar of the mixer's level meter, 0 dB at the top and −24 dB at the foot, marks at 0, −3, −6, −12, −18 and −24 dB, `meter_body` down to −12 dB and `meter_warning` beyond, the current reduction as a number under it. It keeps moving under reduce motion: it is a reading, not decoration.
- **FX button:** on the mixer's master strip, in the row where a track strip has Solo and Mute: 36px tall, the letters `FX` in `label-lg` and the number of effects in the master's rack when it is not empty; lit in `primary` while at least one of them sounds, `surface-container-highest` on hover. It opens the master effects screen, titled `Master`.
- **Messages:** removing an effect shows `<Effect> removed` with `Undo`; an undo or redo of something not on show names the step (`Undone: Drive, Track 1`); a ninth effect is refused with `A rack holds eight effects`; a device that cannot keep up is told once per project: `This device can't keep up with all the effects. Turn some off to stop the crackling.`

### Sliders
- **Shared anatomy (master volume, track gain, track pan, tempo):** the smallest (XS) slider of Material 3 Expressive, since 2027-01-02 (the owner's decision after trying it on a phone). A 16px track with 8px corners, filled in `primary` (`#CEBDFF`) up to the handle, the rest in `surface-container-highest` (`#353438`); the handle is an upright `primary` bar, 4×44px, that narrows while it is pressed, with a 6px gap to the track on each side, where the track's corners are 2px. A 4px `primary` dot marks the end of the track unless the end carries a label. A press anywhere on the track moves the handle to the finger; the arrow keys move it one step.
- **States:** hover, press, drag and keyboard focus draw a state layer in the gap around the handle, `primary` at 16%; focus adds a 2px `primary` ring. No value bubble, no tick marks.
- **Track pan:** filled from the middle of the track to the handle, so the side the sound leans to reads at a glance; nothing is filled at the centre, and both ends carry the dot.
- **Tempo:** small end labels `40` / `240` in `tabular-param` with the `outline` tone (`#948E9D`) in place of the dot.
- **Master volume:** in the phone's pop-up the unfilled part is `outline-variant` (`#494552`), because `surface-container-highest` fades into the pop-up's `surface-level-4`. In the wide bar it keeps the shared grey.
- **Noise gate (tuner, Auto Listen):** keeps the earlier anatomy, because its fill is the live input level and must be able to pass the handle: a 6px track with full radius in `surface-container-highest`, a 16px `primary` disc as the handle, with a state layer of twice the disc's diameter and the same focus ring, and the end labels `Off` / `High` styled as the tempo slider's. The handle's touch box is 44×44px, so the track starts and ends 22px inside the row (Material adds 10px of its own). The row sits under a `label-sm` caption `NOISE GATE` in `on-surface-variant`, uppercase. The handle is the gate level and the track is the live input level: from the start of the track to the input's level, in `primary` while the sound is read and in `outline` while the gate holds it back, empty while not listening. The scale is never printed; the start of the track means off. It goes at the foot of the Auto Listen card under the gauge (upright phone, tablet), and after the mode selector in the settings column (phone sideways) and in the Tuner controls card (foldable tabletop and book).

