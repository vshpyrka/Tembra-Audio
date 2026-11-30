# Android screenshots (feature 013, T146)

Taken 2026-11-30 on the two emulators with the branch's debug build (`:androidApp:assembleDebug` at `f010211d`), on the
Pixel 6 Pro at three widths with the release build of `64073e7f` and on the Pixel Tablet with its release build,
through the instrumentation class `audio.tembra.perf.ScreenshotMatrix` of the benchmarks module
(`app/perf-benchmarks/src/main/kotlin/audio/tembra/perf/ScreenshotMatrix.kt`): UiAutomator over the perf anchors, one
PNG per state with `UiDevice.takeScreenshot`. The class skips itself unless it is given the files' prefix, so the
baseline-profile generation and the perf rounds, which run this module's tests, never run it. Nothing sounded: the
captures never press Play. The status bar is in demo mode (noon, full battery; the desktop image's bar does not follow
it), entered by the class and left again.

The Pixel Tablet's pictures show its demo as the tablet holds it (three pictures, nothing added or removed: see its
section).

## How a set is taken

```
./gradlew -Ptembra.perf=true :perf-benchmarks:assemblePerf        # from app/
adb -s <serial> install -r perf-benchmarks/build/outputs/apk/perf/perf-benchmarks-perf.apk
adb -s <serial> shell am instrument -w -e class audio.tembra.perf.ScreenshotMatrix \
    -e tembra.screenshots <prefix> audio.tembra.perf/androidx.test.runner.AndroidJUnitRunner
adb -s <serial> shell run-as audio.tembra.perf ls files/screenshots
adb -s <serial> exec-out run-as audio.tembra.perf cat files/screenshots/<prefix>-<state>.png > <prefix>-<state>.png
```

- `-e tembra.screenshots.states effects-eq,mixer-fx` takes the named states only.
- `-e tembra.screenshots.window <left>,<top>,<right>,<bottom>` (pixels) gives the app's free-form window those bounds
  on a desktop for the run and puts the window back as it was met.
- The files lie in the test package's own storage; on the desktop image, whose session is user 10, they are read with
  `run-as audio.tembra.perf --user 10 …`.
- A run takes three to six minutes. It removes every effect it adds, and puts the font scale, the rotation and the
  demo mode back; a state that fails does not end the run, and the test fails at its end with every failure's
  message.
- The captures start from empty racks on the demo's first track and on the master. Where one of them holds effects
  already, the run stops before it changes anything and says so: they are someone's work on that device, or what a
  run that died left. `-e tembra.screenshots.clear 1` lets the run remove them.
- `-e tembra.screenshots.states effects-as-found` takes a device as it is instead and changes no rack: the first
  track's rack as it stands (`effects-as-found`), the inline row from its top where the settings show so
  (`effects-as-found-inline`) and `mixer-fx`.
- `-e tembra.screenshots.states effects-playing` is the check of an installed build, not a picture of the set: see
  "The release build played on each device".
- A card that is taller than what its host shows gets a second picture, `<state>-end`; none was needed in this set.

## Pixel 9 Pro Fold emulator (`Pixel_9_Pro_Fold`, `emulator-5584`, API 36)

`emulator -avd Pixel_9_Pro_Fold -port 5584 -gpu host -no-window -no-snapshot`; `adb emu fold` / `adb emu unfold`
between the two runs, prefixes `closed` and `open`.

| Posture | Files (`pixel-9-pro-fold/`) | Notes |
|---|---|---|
| closed (outer display 1080 × 2424 px, 443 × 995 dp) | `closed-effects-picker`, `closed-effects-distortion`, `closed-effects-eq`, `closed-effects-compressor`, `closed-effects-reverb`, `closed-effects-delay`, `closed-effects-rack`, `closed-effects-landscape`, `closed-mixer-fx`, `closed-effects-master`, `closed-effects-largest-font`, `closed-curve-gallery` | the compact layout: the track's settings are a screen, one card open at a time; `effects-landscape` is the window turned sideways (995 × 443 dp): the first card with its plot beside its knobs, exactly as tall as the space between the title row and the transport bar |
| open (inner display 2076 × 2152 px, 852 × 883 dp) | `open-effects-picker`, `open-effects-distortion`, `open-effects-eq`, `open-effects-compressor`, `open-effects-reverb`, `open-effects-delay`, `open-effects-rack`, `open-mixer-fx`, `open-effects-master`, `open-effects-largest-font`, `open-curve-gallery` | the rail takes 96 dp, so the Timeline's content is 756 dp wide: the settings are still a screen (no `effects-inline`), every card stays open, one column, and the equaliser's band rows stand in two columns |

## Desktop window (`Tembra_Desktop_API37`, `emulator-5582`, Android 17 "Desktop (Preview)", user 10, 2880 × 1800 px at 240 dpi)

`emulator -avd Tembra_Desktop_API37 -port 5582 -gpu host -no-window -no-snapshot`, then `am switch-user 10`. The
pictures are cropped to the window's task bounds and 24 px of the desktop around them (`sips -c … --cropOffset …`):
the whole display with its wallpaper is 2 to 3 MB a picture.

| Window | Files (`desktop-api37/`) | Notes |
|---|---|---|
| 1280 × 800 dp (`-e tembra.screenshots.window 480,300,2400,1500`) | `window-effects-picker`, `window-effects-distortion`, `window-effects-eq`, `window-effects-compressor`, `window-effects-reverb`, `window-effects-delay`, `window-effects-rack`, `window-effects-inline`, `window-mixer-fx`, `window-effects-master`, `window-effects-largest-font`, `window-curve-gallery` | the expanded layout: the settings are the inline row under the track, the rack stands in two columns with every card open; `effects-inline` is the row from its top, `effects-rack` the two columns from the section's header |
| 402 × 483 dp (`-e tembra.screenshots.window 0,36,603,760`: the bounds the emulator remembered, near the manifest's minimum) | `small-window-effects-picker`, `small-window-effects-distortion`, `small-window-effects-eq`, `small-window-effects-compressor`, `small-window-effects-reverb`, `small-window-effects-delay`, `small-window-effects-rack`, `small-window-mixer-fx`, `small-window-effects-master`, `small-window-effects-largest-font`, `small-window-curve-gallery` | a short window: one card open, as tall as the space between the title row and the transport bar, its plot beside its controls, which scroll inside the card where they need more |

## Pixel 6 Pro (`127.0.0.1:7101` through the Pi's tunnel, Android 17, 1440 × 3120 px)

The release build of `64073e7f` (`tools/release-android.sh --clean`: a fresh demo, empty racks), run conditions
applied, the runs detached on the phone. `wm density 640`, `384` and `274` make the window 360, 600 and 840 dp wide;
`wm density reset` after the last. A release build has no developer view, so `curve-gallery` is in the emulators'
sets only.

| Width | Files (`pixel-6-pro/`) | Notes |
|---|---|---|
| 360 dp (360 × 780 dp) | `360dp-effects-picker`, `360dp-effects-distortion`, `360dp-effects-eq`, `360dp-effects-eq-end`, `360dp-effects-compressor`, `360dp-effects-reverb`, `360dp-effects-delay`, `360dp-effects-rack`, `360dp-effects-landscape`, `360dp-mixer-fx`, `360dp-effects-master`, `360dp-effects-largest-font`, `360dp-effects-largest-font-end` | the compact layout: the settings are a screen, one card open at a time. The equaliser's card is taller than what the screen shows of it, at the default font size and at the largest, so each has a second picture scrolled to the card's last row. `effects-landscape` is the phone sideways (780 × 360 dp): the first card with its plot beside its knobs |
| 600 dp (600 × 1300 dp) | `600dp-effects-picker`, `600dp-effects-distortion`, `600dp-effects-eq`, `600dp-effects-compressor`, `600dp-effects-reverb`, `600dp-effects-delay`, `600dp-effects-rack`, `600dp-mixer-fx`, `600dp-effects-master`, `600dp-effects-largest-font` | the navigation is a rail; the settings are a screen, one card open: `600dp-effects-rack` is FR-070's rack with one card open and four collapsed |
| 840 dp (840 × 1820 dp) | `840dp-effects-picker`, `840dp-effects-distortion`, `840dp-effects-eq`, `840dp-effects-compressor`, `840dp-effects-reverb`, `840dp-effects-delay`, `840dp-effects-rack`, `840dp-mixer-fx`, `840dp-effects-master`, `840dp-effects-largest-font` | the rail leaves the Timeline 744 dp, so the settings are still a screen (the inline row needs 840 dp of content: no `effects-inline`); every card stays open, in one column, and the equaliser's band rows stand in two columns |

## Pixel Tablet (`127.0.0.1:7103` through the Pi's tunnel, Android 17, 2560 × 1600 px at 320 dpi, 1280 × 800 dp)

The release build installed that day (the code of `432e566e`), the tablet turned to landscape for the run (`wm user-rotation lock 1`,
then `wm user-rotation free`), run conditions applied first. The pictures lie in the test package's storage and came
through the tunnel with `run-as`; the notification icons beside the clock are painted out with the bar's own colour.

The tablet's demo carries a Reverb on its first track, which this session did not put there. The run of the whole
set stopped at it (the rule above), and the tablet's pictures are the three of `effects-as-found`:

| Files (`pixel-tablet/`) | Notes |
|---|---|
| `1280dp-effects-as-found` | the expanded layout: the rack under its track from the section's header, the collapsed Reverb in the first of the two columns, "Add effect" across both, the next tracks under the row |
| `1280dp-effects-as-found-inline` | the inline row from its top: name, instrument, gain, pan, mute and solo, then the rack, which the overview strip's edge cuts where the list scrolls on |
| `1280dp-mixer-fx` | the mixer with four strips and the master strip's "FX" |

Not on the tablet: the five cards open, the picker and the largest font. They need the rack emptied (or a copy of
the demo to work on), which is the owner's to allow.

## The release build played on each device (T166; `release-check/`)

`-e tembra.screenshots.states effects-playing` on the release build of `64073e7f` (`tools/release-android.sh`, compiled
from the baseline profile where the system can), run conditions first and the music stream at zero, so nothing
sounded: the first track's effects are opened, a reverb is added, the demo plays through it for three seconds, the
picture is taken while it plays, the demo is paused and put back at its start and the reverb is removed. A rack that
holds effects already is played through as it is, with nothing added or removed.

| Device | Picture | Outcome |
|---|---|---|
| Pixel 6 Pro, Android 17 | `pixel-6-pro.png` | passed. A clean install: the run added its reverb and removed it. The first Play asked whether the app may send notifications; the run answers "Allow" (the first run of this check did not know the dialog and failed on it, the app played on behind it) |
| Pixel 7 Pro, Android 17 | `pixel-7-pro.png` | passed, played through the one Reverb its demo's first track holds |
| Pixel Tablet, Android 17 | `pixel-tablet.png` | passed, played through the one Reverb its demo holds (the inline row; notification icons painted out) |
| OPPO CPH2239, Android 11 | `oppo-cph2239.png` | passed, played through the one Reverb its demo holds (ColorOS refuses the demo-mode status bar) |
| Redmi Note 5, Android 9 | `redmi-note-5.png` | passed, played through the **eight** Reverbs its demo's first track holds, a full rack |

The Reverbs on the four devices are not this session's: its installs kept each device's projects, and it added no
effect to them. They are left as they are.

## Review against SC-010

Every picture was opened: the emulators' by the agent that took them, the Pixel 6 Pro's 33 by a second one that was
given the criterion and the pictures alone, the tablet's and the pictures listed below again by the session. Clean
unless listed here. Text cut at the edge of what scrolls (a card under the title row or the transport bar) is not
listed where the card has a picture that shows it whole.

| Picture | What is not clean |
|---|---|
| `window-effects-largest-font` | the ruler's position badge "1.1" is clipped: at `font_scale 2.0` its text is taller than its pill (the Timeline's ruler, feature 009, shows in this picture because the settings are inline). The band rows wrap inside "100 Hz": "1 · Low shelf · 100" / "Hz · +0.0dB" |
| `small-window-effects-eq` | the six type chips and the three knobs lie under the four band rows, in the controls' own scroll beside the plot: the picture shows the top two pixels of a row of chips at the card's lower edge and no scrollbar. The band rows wrap inside "100 Hz". The plot is 145 dp wide: its axis keeps "100 Hz", "1 kHz", "20 kHz", and "20 kHz" ends at the plot's edge |
| `small-window-effects-compressor` | the third row of knobs (Knee, Make-up) is cut through its labels by the card's lower edge: the same scroll inside the card |
| `small-window-effects-largest-font` | fixed and taken again: the first picture showed the card a few dp taller than the space it is given (the header grows with the font, and the body's height was reckoned from a header of 56 dp), the plot's axis labels half under the transport bar. The card now gives its body what the header leaves as it measures, and the picture in the set is of that build: the card ends above the transport bar. Still so: the readout "100 Hz · +0.0dB" is wider than the plot and runs 10 dp past its right edge, and a band row takes four lines in the half-width column, so one and a half rows show; the rest, the chips and the knobs are reached by scrolling that column |
| `small-window-effects-delay` | the echo numbers "6 7 8" stand 2 px apart and "5" is left out |
| `small-window-effects-picker`, `window-effects-picker` | the list covers what is around its button: in the small window the screen's title row and the rack's header, in the large one the form's Gain and Pan labels and the section's header. All five rows are whole |
| `closed-effects-compressor`, `closed-effects-master` | six knobs wrap five and one: "Make-up" stands alone, centred, on a second row. Nothing is cut |
| `closed-effects-eq`, `open-effects-eq`, `window-effects-eq` | "20 Hz" and "20 kHz" stand on the plot's outer edges, 2 px inside the card; at 443 dp "10 kHz" and "20 kHz" are 4 px apart. Not cut |
| `open-curve-gallery`, `window-curve-gallery` | the gallery keeps its maximum width and stands at the window's left: the right 14 % (fold) and 40 % (desktop window) are empty |
| `360dp-effects-landscape` | the navigation rail's fifth item is cut by the window's lower edge: a quarter of its glyph shows (the shell's rail in a window 360 dp tall; the same on `main`). The card ends exactly at the transport bar, every control of it on show |
| `360dp-effects-eq`, `360dp-effects-eq-end`, `360dp-effects-largest-font`, `360dp-effects-largest-font-end`, `600dp-effects-eq`, `600dp-effects-largest-font` | the axis labels "10 kHz" and "20 kHz" stand 6 to 7 dp apart (25 px at 360 dp, 16 px at 600 dp), "10 kHz" moved left of its grid line to make room, and "20 kHz" ends 1 px inside the card's outline at every width. Nothing overlaps or is cut |
| `360dp-effects-compressor`, `360dp-effects-master` | six knobs wrap four and two (in one row at 600 and 840 dp). The scale's "−24" stands above its tick (27 px at 360 dp), where the other five stand on theirs; the reduction's value ("0.0") stands under the meter beside it |
| `360dp-effects-reverb`, `600dp-effects-reverb`, `840dp-effects-reverb` | the default decay of 1.8 s ends at about 40 % of the plot's width, the rest of the time axis empty |
| `360dp-mixer-fx` | the fourth strip is partly under the master's column, which stays in place while the strips scroll sideways (feature 012's mixer) |
| every `*-largest-font` | the plots' axis labels and the handles' numbers keep their size at `font_scale 2.0` (the plot style divides the font scale out); the readout, the rows, the chips and the knobs' texts double. The type chips keep their height, the text filling most of it (6 to 12 px to the chip's lower edge) |

Not judged: the desktop image's own status bar at `font_scale 2.0` in the crop of `small-window-effects-largest-font`.

The tablet's three pictures are clean.

## What the emulators' projects show

- The desktop emulator's demo carries a Bass at +6.0 dB from an earlier capture (`window-mixer-fx`, the track headers).
- The fold emulator's pictures show a fresh four-track demo. Its earlier demo, with three empty tracks earlier lanes
  had added, is still in its library as a project named "Demo project": see the note below.

## Not in this set

- **The Pixel Tablet's whole set** (the five cards open, the picker, the master's screen, the largest font): its
  demo's first track holds a Reverb that is not this session's, and the set starts from an empty rack. With the
  owner's word, `-e tembra.screenshots.clear 1` takes it (prefix `1280dp`, the tablet in landscape:
  `wm user-rotation lock 1`, then `wm user-rotation free`).
- `effects-inline` on a physical device with an empty rack: the desktop window's `window-effects-inline` is the
  set's picture of the two columns under a track; the tablet's `1280dp-effects-as-found-inline` shows the row with
  the one card the tablet holds.
- `effects-inline` on the Pixel 6 Pro: at 840 dp the Timeline's content is 744 dp wide.
- `effects-inline` on the fold: its content is under 840 dp wide in both postures.
- `effects-landscape` outside the closed fold: the class turns a phone's window only (a shorter side under 600 dp)
  unless the state is named.
- The other cards in a short window turned sideways: `effects-landscape` is the Distortion, as in the iOS set.

## A note on the emulators' libraries

Both emulators were first stopped with `adb emu kill` within seconds of the app's last write, and the guest had not
flushed `files/projects/library.json`. On the fold emulator the app rebuilt its library at the next start: the earlier
demo (seven tracks) is now a project of origin `user` named "Demo project", beside a fresh demo. On the desktop
emulator the file was empty (0 bytes), and the app did the same when it was started for the picture taken again.
No project document was lost on either. Since then an emulator is stopped after `am force-stop com.tembraaudio` and
`sync`.
