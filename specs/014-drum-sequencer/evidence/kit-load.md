# The kits' load (feature 014, T160; spec FR-049)

The session loads the 32 bundled one-shots once, on the engine's blocking dispatcher, at the first of: a project with a
drum track opening, Pads coming on show with a project open, the first drum track being added
(`ProjectSession.loadKitsOnce`). When the last call returns it prints one line,
`Drum kits: <loaded> of <total> sounds loaded in <ms> ms`. FR-049 asks for at most one second, and a pad tapped
before the load ends is silent, never an error.

The line is read from the app's standard output: on a physical iPhone through
`xcrun devicectl device process launch --console`, which starts the app cold (the process is terminated first) and
prints what it writes. The taps were the owner's, on the phone.

## iPhone 14 (iOS 27.2.1), Release build, 2026-12-15

Built and installed by `tools/release-ios.sh --device <the phone>` from the branch's working tree.

| Case | What happened | Line printed | Within FR-049 |
|---|---|---|---|
| Cold start with the demo project (no drum track), then Pads opened | the load starts when Pads comes on show | `Drum kits: 32 of 32 sounds loaded in 24 ms` | yes |
| Cold start into the demo with one drum track (added on Pads in the run before, the app then terminated and launched again) | the load starts as the project opens, before any screen is touched | `Drum kits: 32 of 32 sounds loaded in 3 ms` | yes |
| In that second run, Pads opened and the kick's pad tapped as soon as Pads showed | the kick sounded at once; no message, no error (console clean) | | yes |

The second figure is low because the files were read a minute earlier by the first run and the system still held
them in its file cache: the first run's 24 ms is the one to quote for a cold start. Neither run printed a failed
sound (`DrumSoundsFailed` would have shown a message).

## Pixel 6 Pro (Android 17), measurement build, 2026-12-30

The `perf` build of main (`d30b5fc6`; release-like: R8, not debuggable), because release builds have hidden Pads since 2026-12-25.
Each start followed `am force-stop`, and Android reported it as cold. The line is read from `adb logcat`, tag `System.out`; the taps
were sent with `adb shell input tap`. The files were probably in the system's file cache (the app had been measured on this phone just
before), so these are not first-start-after-reboot figures.

| Case | What happened | Line printed | Within FR-049 |
|---|---|---|---|
| Cold start with the demo project (no drum track), then Pads opened | nothing printed before Pads was opened, the line right after | `Drum kits: 32 of 32 sounds loaded in 12 ms` | yes |
| Cold start into the demo with one drum track (added on Pads in the run before) | the load starts as the project opens, Timeline on screen | `Drum kits: 32 of 32 sounds loaded in 11 ms` | yes |
| The same start again, Pads opened and the kick's pad tapped at once | the kick became the selected sound; no message, no crash, nothing in the error log | `Drum kits: 32 of 32 sounds loaded in 11 ms` | yes |

The third case was tried three times. In the first two the tap on Pads came before the app took touches (Timeline stayed on screen),
so only the third one shows it. Whether the kick was heard was not checked: the phone was muted. With the load over in about 10 ms, a
tap cannot in practice arrive before it ends.
