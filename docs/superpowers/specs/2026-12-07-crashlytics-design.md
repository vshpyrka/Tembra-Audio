# Crash reporting with Firebase Crashlytics: design

Date: 2026-12-07. Owner's decisions in this session; branch `feat/crashlytics`.

## Intent

The owner wants crash reports from testers' and users' devices on Android and iOS, including the C++ engine, and accepts
that the app starts using the internet (a server for projects is planned later). Play Console already shows Android
crashes with readable stacks, but only from users who share diagnostics with Google, with no logs, and nothing for iOS.

## Goals

- Fatal crashes from Kotlin/JVM, Kotlin/Native, Swift and the C++ engine reach Crashlytics with readable stacks (R8
  mapping file and native symbols on Android, the dSYM on iOS, which holds the static `TembraShared` framework too).
- The Firebase config files never enter git. Forks, pull-request CI and contributors build without them, with
  Crashlytics off.
- Release builds from the Play workflow on `main` carry the config (environment `firebase`, secret
  `GOOGLE_SERVICES_JSON`, deployment branch `main` only) and upload the mapping file and symbols.
- The privacy policy, Play's Data safety form and the publishing guide say what is collected before a build with
  Crashlytics reaches testers.

## Non-goals

Google Analytics, Performance Monitoring, a consent switch in the app, a crash-reporting API in shared code, custom keys
or logs, iOS distribution (TestFlight).

## Anti-goals

Firebase in a `:shared:*` module or the engine (constitution v1.4.0, Principle VI); credentials in the Gradle job;
a red build when the config is absent; an unmeasured startup regression.

## Constraints

- Constitution v1.4.0 Principle VI exception: the closed-source Google libraries arrive only through Crashlytics, are
  declared in `:androidApp` alone and are listed in `THIRD_PARTY_LICENSES.md`.
- Official plugins only: `com.google.gms.google-services` 4.6.0 and `com.google.firebase.crashlytics` 3.0.8, on
  build-logic's classpath beside AGP 9.5.3 (they must share AGP's classloader, like the baseline-profile plugin).
  Firebase Android BoM 35.2.0; Firebase Apple SDK 13.2.0 through Swift Package Manager (iOS 15 minimum, the app
  targets 16).
- Zero warnings and no Gradle deprecations (`-Ptembra.warningsAsErrors=true --warning-mode fail`).
- Firebase adds work at startup: regenerate the baseline profile and run a labelled perf session after the merge.

## Approaches

1. **Config out of git, GitHub environment secret on `main` (chosen).** Local copies for the owner; the Play
   workflow's build job writes `google-services.json` from the `firebase` environment's secret, which only `main` can
   use. Fork and pull-request builds lack it and build without Crashlytics.
2. Commit the files. Allowed by Firebase, but every fork would report into the owner's project and GitHub's secret
   scanner flags the key.
3. Secret Manager through Workload Identity Federation. Gradle needs the file at build time, so the Gradle job would
   need Cloud credentials, which the Play workflow keeps out of it on purpose.

## Decided

- Firebase is added to the existing Cloud project `tembra-audio`, which also holds the Play upload key and the
  GitHub publishing trust (the owner's choice; a separate project was advised for isolation). So access to Firebase is
  granted only through Firebase's narrow roles (Crashlytics Viewer and the like), never Owner or Editor on the
  project, and the auto-created API keys stay restricted to Firebase APIs. Google Analytics off. An Android app
  restriction is added to the key and checked with a test crash.
- Collection on in release builds; off in debug and perf builds (manifest flag on Android, Info.plist flag on iOS).
  No consent switch for now: it would be a visual change, which the owner approves separately.
- Android needs no Kotlin code: the SDK starts itself through its content provider and finds nothing to start without
  the config. Upload of the mapping file and native symbols is switched on for `release` only, and only when the
  config file is present.
- iOS: `FirebaseApp.configure()` only when `GoogleService-Info.plist` is in the bundle; a build phase copies it from
  `app/iosApp/iosApp/` when present; the dSYM upload phase runs for Release builds with the plist present. A Kotlin
  unhandled-exception hook writes the Kotlin exception into the Crashlytics report before the process ends, with
  Firebase's own API (no third-party library).
- Guide `docs/crash-reporting.md`: Firebase console, API key restriction, GitHub environment and secret, Play Console
  Data safety, App Store privacy later, test crash, troubleshooting. Privacy policy and `docs/google-play-publishing.md`
  updated in the same pull request.

## Left to the builder

Exact Gradle wiring for the conditional uploads, the iOS build phases' input and output files, the test crash
mechanism for verification. The iOS app is registered under the bundle identifier the owner's builds use,
`com.tembraaudio` followed by the local `TEAM_ID`; an App Store identifier, when there is one, becomes a second iOS
app in the same project.
