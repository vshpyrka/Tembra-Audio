# Sliders against Material 3 Expressive

*2027-01-02, `main` at 8bb78d6a. Report only: no app code changes with it.*

## Answer

- **No slider in the app matches the Material 3 Expressive design today.** Six sliders are Material's `Slider` underneath, but all six replace its handle and its track with the app's own 6 dp line and 16 dp disc. The faders are not Material components at all.
- **We could use the Expressive slider for four of them:** track pan (the best fit), master volume, track gain and tempo. The debug gallery's slider would follow.
- **We should not use it for the noise gate, the mixer faders or the Pads sound level.** Each of them shows or does something the Expressive slider does not.
- **Nothing technical stands in the way.** The components ship in the Material version the app already uses. It is a design decision, because `design/stitch/DESIGN.md` § Sliders fixes today's look.

| # | Slider | Where | Matches today? | Could use Expressive? | Recommendation |
|---|---|---|---|---|---|
| 1 | Track pan | Track settings | No | Yes, centered, XS | Adopt first |
| 2 | Master volume | Transport bar, phone pop-up | No, the closest | Yes, standard, XS | Adopt |
| 3 | Track gain | Track settings | No | Yes, standard, XS | Adopt with pan |
| 4 | Tempo | Metronome, Tempo dialog | No | Yes, standard, XS | Adopt, after a look at the small metronome layouts |
| 5 | Noise gate | Tuner, Auto Listen | No | Handle only | Keep the track; take the new handle if the others do |
| 6 | Track faders | Mixer | No | Technically, `VerticalSlider` | Keep |
| 7 | Master fader | Mixer | No | Technically, `VerticalSlider` | Keep |
| 8 | Sound level | Pads (hidden in release builds) | No | Poor fit | Keep |
| 9 | Gallery slider | Developer view, debug builds | No | Yes | Follow the shared component |

## What was compared

**How the sliders were found.** A search of `shared/ui` for every use of Material's `Slider`, `RangeSlider` and `VerticalSlider`, of the app's own `TembraSlider` and `Fader`, and of every control that reports an adjustable range to accessibility. The app has no range slider.

**What was seen on screen.** On the Pixel 6 Pro: the Tempo dialog, the metronome, the tuner, track settings, the master volume pop-up and the mixer. The Pads level was judged from its code and a committed feature 014 screenshot, because the project on the phone has no drum track. The inline master volume of wide windows and the gallery slider were judged from code.

**The Expressive design**, from [specs](https://m3.material.io/components/sliders/specs), [guidelines](https://m3.material.io/components/sliders/guidelines) and [accessibility](https://m3.material.io/components/sliders/accessibility):

| | Expressive XS, the smallest | Tembra's sliders |
|---|---|---|
| Track | 16 dp high, 8 dp corners | 6 dp high, fully round |
| Larger sizes | S 24, M 40, L 56, XL 96 dp | none |
| Handle | upright bar, 4 × 44 dp, narrower while pressed | 16 dp disc with a halo while hovered, pressed, dragged or focused |
| Gap between handle and track | 6 dp each side | none |
| Part up to the value | filled | filled on master volume only |
| End of the track | a stop dot, unless the track has 3:1 contrast or the ends are labelled | labels on tempo and noise gate, nothing on the others |
| Variants | standard, centered, range; horizontal, vertical | standard, horizontal |
| Value bubble | optional when the value shows elsewhere | none; all but the noise gate show the value nearby |

## Slider by slider

Paths are under `app/shared/ui/src/commonMain/kotlin/audio/tembra/ui/`.

### 1. Track pan: adopt first
`tracksettings/PanSlider.kt`. Goes from −100 to 100 with the centre as its default. The plain line does not show which side the sound leans to; only the "L 35" readout does.

Expressive has a variant for exactly this case: the centered slider fills from the middle towards the handle. This is the one place where the new design adds information as well as style. It needs a stop dot at both ends.

### 2. Master volume: adopt
`transport/MasterVolumeSlider.kt`, shown in the bar of wide windows and in `transport/MasterVolumePopup.kt` on phones. It already fills up to the value, so the meaning stays and only the shape changes.

The pop-up gives it 200 dp, which is comfortable. In the bar it can shrink to 72 dp; there the handle with its two gaps takes 16 dp, so check the narrowest bar before deciding. It needs a stop dot.

### 3. Track gain: adopt with pan
`tracksettings/GainSlider.kt`. Goes from −60 to +6 dB. It stands directly above pan, so the two should change together. It would gain a filled part, which suits a level. It needs a stop dot. The fill is standard, not centered: 0 dB lies at 91 % of the track, not in the middle.

### 4. Tempo: adopt, after checking the small layouts
`metronome/components/TempoSlider.kt`, on the metronome and in Timeline's Tempo dialog. The 40 and 240 labels already mark its ends, so it needs no stop dot.

Two things to weigh. The metronome also has the tempo ring, which already draws a filled arc, so a filled slider shows the same value twice. And the Tempo dialog leaves the track only about 100 dp on a phone, between the − and + buttons and the labels.

### 5. Noise gate: keep the track
`tuner/NoiseGateSlider.kt`. The filled part is not the slider's value. It is the live microphone level, and the handle is the threshold that level has to cross. On an Expressive slider the fill ends at the handle, so the level could no longer pass it, and the control would lose its purpose.

If the other sliders change, this one can take the 4 × 44 dp handle and a 16 dp track and keep its own drawing of the level, so the family still looks alike.

### 6 and 7. Mixer faders: keep
`designsystem/Fader.kt`, used by `mixer/MixerStrip.kt` and `mixer/MasterStrip.kt`. `VerticalSlider` could draw them, but the fader does several things it does not:

- a drag moves the level from where it was, so touching the rail never makes the sound jump; Material's slider moves the handle to the finger
- a double tap returns to 0 dB (80 % on the master)
- a track's scale is not linear: 0 dB lies at 70 % of the throw; the master runs in plain percent; both have scale marks beside the rail
- the wide handle with its centre line looks like a mixing desk and leaves room for the meters in a 72 dp strip

The double tap, scale and marks could be rebuilt around `VerticalSlider`. The relative drag would mean replacing its gesture handling, and then little of Material's component is left.

### 8. Pads sound level: keep
`pads/SoundControls.kt`, the flat form of the same fader. It is a 36 dp bar with the decibel value written across it. It looks close to the M size (40 dp track), but Expressive has no text over the track, and its 52 dp handle would be taller than the 44 dp row. It also keeps the fader's relative drag and double tap.

### 9. Gallery slider: follow
`devtools/GallerySlider.kt`, debug builds only. It uses the shared component, so it should change with it.

### Not sliders
These behave like sliders for a screen reader but have another shape, and Expressive has no counterpart: the tempo ring and its short form, the pan and effect knobs, the handles on effect curves, the swing field and the draggable gain readout. The timeline's overview strip, the scrollbars and the mixer sheet's handle are not value controls.

## If we adopt it

**The components are available.** Android ships `androidx.compose.material3` 1.5.0 and iOS the matching Compose Multiplatform 1.13.0. Both contain `SliderDefaults.CenteredTrack` and `VerticalSlider`. In the Android library neither carries the experimental marker. Material's size presets exist only for Android Views, so in Compose the track height and corners are set by hand.

**Points to settle first:**

1. **The design document.** `DESIGN.md` § Sliders prescribes the 6 px track, the 16 px disc and the unfilled track on everything but master volume. It has to change first, with your approval.
2. **Track colour.** Material's specs use `secondaryContainer` for the unfilled part. In this theme that is magenta (`#85145A`), so the app should keep passing its grey `surfaceContainerHighest` (`#353438`).
3. **Stop dots.** That grey has about 1.5:1 contrast on the app's background, under the 3:1 at which Material lets you leave the dot out. Pan, gain and master volume need it.
4. **No tick marks.** Pan, tempo, master volume and noise gate move in whole steps (up to 199 of them), and Material draws a mark for each by default. They have to be switched off.

**Size of the change.** The XS handle is 44 dp high, the same as today's touch area, so rows should keep their height. The behaviour the app adds in `designsystem/TembraSlider.kt` (Up and Down keys, mouse wheel, hover hint) stays as it is. The handle is shared by all six sliders, but each draws its own track, so the sensible step is one shared Expressive track, standard and centered, next to the shared handle.

**Suggested order:** pan and gain together, then master volume, then tempo and the noise gate's handle. Look at the first pair on a device before going on, because a half-changed app would show two slider styles.
