# Tembra Audio

[![Performance report](https://img.shields.io/badge/Performance-report-a78bfa?style=for-the-badge)](https://vshpyrka.github.io/Tembra-Audio/)

A free, open-source mobile DAW for Android and iOS. One shared C++ real-time audio engine does the
audio work; a Kotlin Multiplatform control plane and a Compose Multiplatform UI run on top of it, so
both platforms share the same DSP and the same screens.

<a href="https://play.google.com/store/apps/details?id=com.tembraaudio">
  <img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" width="240" alt="Get it on Google Play">
</a>

The project is at an early stage. Today you can record and arrange on the timeline, mix the tracks,
put effects on them, and use the metronome and the tuner. The app opens on Timeline with the project
you had open last. A drum sequencer is built too, but release builds hide it while it is being tested.

## What works now

### Timeline

Play several tracks of audio clips together, with waveforms, a ruler in bars and time, and a
playhead you can tap or drag to a new position. Import WAV, FLAC and MP3 files onto a track. The app
keeps its own copy of each file in the project. Split, move and delete clips, with undo and redo.
Each track has mute, solo, gain and an instrument label. Zoom by pinching or with the overview strip
above the transport bar, and snap edits to a grid from whole bars down to sixteenth notes. The
metronome can click along at the project's tempo. On first launch the timeline opens a demo project
with four tracks.

<p>
  <img src="docs/screenshots/timeline-android-pixel6pro-playing.png" width="240" alt="Timeline playing the demo project: four tracks with waveforms, the playhead at bar 4 and the transport bar counting">
  <img src="docs/screenshots/timeline-android-pixel6pro-track-menu.png" width="240" alt="A track's menu on the timeline with Track settings, Effects, Add audio, Move up, Move down and Delete track">
</p>
<img src="docs/screenshots/timeline-ios-ipadpro13-landscape.png" width="736" alt="The same demo project on an iPad Pro in landscape: a navigation rail, track headers with gain, mute and solo, the tempo pill, and the overview strip above the transport bar">

### Recording

Arm a track from its header and press Record: after an optional count-in of one or two bars, the
take grows on the timeline with its waveform while the other tracks play. The armed track shows an
input meter with a peak hold and a clip warning. With headphones connected you can hear yourself
through the track's level, mute and solo; on the built-in speaker monitoring stays off. Every take
is lined up with the beat using the latencies the device reports. A take keeps recording with the
screen off and is kept if the app is closed in the middle of it. On a phone held upright, Record
sits in the armed track's header; on wider screens it is in the transport bar. On a keyboard, A
arms the selected track, R records and I turns monitoring on or off.

<p>
  <img src="docs/screenshots/recording-android-pixel6pro.png" width="240" alt="Recording on a phone: the armed track's header with the red Record button and the input meter, and the take growing to the playhead">
</p>
<img src="docs/screenshots/recording-android-pixeltablet-landscape.png" width="736" alt="Recording on a Pixel Tablet in landscape: Record in the transport bar, the new track armed, and Take 1 growing under the demo project's four tracks">

### Mixer

Open the mixer from the timeline while the project plays or records. Every track has a strip with a
fader, a pan knob, mute and solo, and a level meter with a VU reading, and the master has its own.
Every fader and pan move can be undone.

<img src="docs/screenshots/mixer-android-pixel6pro.png" width="240" alt="The mixer open under the timeline while the demo project plays: a strip with a fader, solo, mute and a level meter for each of four tracks, and the master with its FX button">

### Effects

Every track and the master have a rack of up to eight effects: distortion, a four-band parametric
EQ, a compressor, a reverb and a delay that can follow the project's tempo. Each effect draws its
sound as a curve you can shape by touch, and comes with presets. Reorder the effects, switch one or
the whole rack off to compare, and undo any change. A track's effects are in its settings; the
master's open from the FX button in the mixer.

<p>
  <img src="docs/screenshots/effects-android-pixel6pro.png" width="240" alt="A track's parametric EQ on a phone: the curve with its four numbered bands over the live spectrum, the band list, the band types and the frequency, gain and width knobs">
</p>
<img src="docs/screenshots/effects-android-pixeltablet-landscape.png" width="736" alt="The master's effects on a tablet in landscape while the project plays: a parametric EQ with its curve and spectrum beside a compressor with its curve, gain-reduction meter and knobs">

### Metronome

Tempo from 40 to 240 BPM via a dial, a slider or tap tempo. Choose the time signature,
subdivisions, the accent for each beat, a click sound, or a WAV file of your own. Playback continues
in the background. The engine schedules each click to the exact sample, so ticks don't drift.

<img src="docs/screenshots/metronome-android-pixel6pro.png" width="240" alt="Metronome at 120 BPM in 4/4 with an accented first beat">

### Tuner

*Auto Listen* detects pitch from the microphone and shows the note, the frequency and how far it is
from the reference pitch. *By Ear* plays reference tones for each string, either once or on a loop.
Guitar (6 or 7 strings, several tuning presets) and cello are supported.

<p>
  <img src="docs/screenshots/tuner-auto-listen-android-pixel6pro.png" width="240" alt="Tuner in Auto Listen mode reading E2">
  <img src="docs/screenshots/tuner-by-ear-android-pixel6pro.png" width="240" alt="Tuner in By Ear mode with a reference tone card for each guitar string">
</p>

### Projects

A library of your projects with search, filters and sorting. Rename a project, add a description or
a key, duplicate it or delete it. Edits are saved automatically.

<img src="docs/screenshots/projects-android-pixel6pro-library.png" width="240" alt="Projects library with search, filters and the demo project's card showing tempo, key, length and track count">

### Adaptive layout

Separate layouts for phones (portrait and landscape), tablets and foldables. A foldable in tabletop
or book posture splits the screen at the hinge.

<img src="docs/screenshots/metronome-android-foldable-half-folded.png" width="480" alt="The metronome on a foldable half folded like a book: the time signature, beats and click sounds left of the hinge, the tempo dial and tap tempo right of it">

### Desktop windows, mouse and keyboard

On Chromebooks, Android desktop windows and iPad windows the app resizes live without stopping the
audio. Controls show tooltips on hover, right-click opens a clip's or a project's menu, and the
wheel or trackpad scrolls and zooms the timeline. Ctrl (⌘ on iPad) with a number key switches
screens, and Ctrl+/ lists every shortcut. Audio files dropped on the timeline or the project list are imported,
and WAV, FLAC and MP3 files open from the Files app as a new project.

<img src="docs/screenshots/mixer-android-chromebook.png" width="736" alt="Tembra Audio in a maximised desktop window: the demo project playing on the timeline with the mixer open below it">

## How it is built

```
Compose Multiplatform UI + ViewModels (Kotlin, shared)
        │  commands only
        ▼
AudioEngine facade  ── JNI on Android, cinterop on iOS
        │  lock-free FIFOs and atomics
        ▼
C++ real-time engine (tuner, metronome, clip playback, recording, mixer, effects)
        │
Oboe (Android) · RemoteIO (iOS)
```

The architecture follows a few fixed rules:

- No Kotlin code runs on the audio thread. The C++ engine owns the real-time callback. Kotlin only
  sends commands and reads telemetry.
- The two platforms share one engine and don't have separate DSP code, so an effect sounds the same on
  Android and iOS.
- Everything musical is stored in beats, which the engine converts to samples through the tempo map.
- The shipped binary includes only permissively licensed code, so GPL libraries such as JUCE and
  Rubber Band are ruled out. Every dependency is listed in
  [`app/THIRD_PARTY_LICENSES.md`](app/THIRD_PARTY_LICENSES.md).

## Build and run

You need macOS with JDK 21, Xcode 26, the Android SDK (platform 37), NDK 29 and CMake 3.31.6. The full
list and the install commands are in [`app/README.md`](app/README.md).

```bash
cd app
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties

# Android: on a connected device or an emulator
./gradlew :androidApp:installDebug
adb shell am start -n com.tembraaudio/audio.tembra.android.MainActivity

# iOS: open app/iosApp/iosApp.xcodeproj in Xcode and press Run,
# or build from the command line as described in app/README.md
```

Tests:

```bash
./gradlew checkAndroidHost     # JVM unit tests
./gradlew checkIos             # iOS simulator, including Compose UI tests
./gradlew checkAndroidDevice   # connected Android device
./gradlew engineHostTest       # C++ engine tests (Catch2) on the macOS host
```

The build is gated on zero compiler warnings.

## Repository layout

| Folder | Contents |
|--------|----------|
| [`app/`](app) | The application: Gradle root, shared Kotlin modules, the C++ engine, the Android app and the Xcode project. Start at [`app/README.md`](app/README.md) for the module map. |
| [`specs/`](specs) | One folder per feature (spec, plan, tasks, screenshots), produced with [spec-kit](https://github.com/github/spec-kit). |
| [`.specify/`](.specify) | Spec-kit templates and scripts, plus the project [constitution](.specify/memory/constitution.md): the engineering rules every feature follows. |
| [`docs/`](docs) | Research behind the architecture: DAW internals, tuner and metronome algorithms, the license-safe library stack, diagrams. Start at [`docs/README.md`](docs/README.md). |
| [`design/`](design) | Brand assets and the Stitch design system ([`design/stitch/DESIGN.md`](design/stitch/DESIGN.md), `theme.json`). |

## How features get built

Every feature goes through spec-kit: specify, clarify, plan, tasks, implement. The constitution sets
the build order: tuner, metronome, the audio engine with transport and timeline, recording, large
screens and desktop, mixer, effects and automation, loops and speed, then collaboration. To see how a finished feature was decided and
tested, read the folder for that feature in `specs/`.

## License

Tembra Audio is licensed under the [Apache License 2.0](LICENSE). Third-party components keep their own
licenses, which are listed in [`app/THIRD_PARTY_LICENSES.md`](app/THIRD_PARTY_LICENSES.md).
