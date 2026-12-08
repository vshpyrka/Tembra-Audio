# Crash reporting with Firebase Crashlytics

When the Android or iOS app crashes on a tester's or user's device, a report reaches the Firebase project
`tembra-audio` the next time the app starts. The report covers crashes in Kotlin, Swift and the C++ engine, and its
stack traces are readable: Android builds upload R8's mapping file and the engine's native symbols, and iOS builds
upload the app's dSYM, which also holds the Kotlin framework and the engine. This page covers what a report contains,
where the configuration lives, the one-time setup, the store declarations, how to test it and what to do when nothing
arrives.

## When a report is sent, and what it contains

Only release builds report: the Android `release` build type (the Play builds) and the iOS `Release` configuration.
Debug and perf builds carry the same SDK with collection switched off (`firebase_crashlytics_collection_enabled` in
the Android manifest, `FirebaseCrashlyticsCollectionEnabled` in the iOS `Info.plist`), so development and the
performance rounds send nothing.

Per Firebase's [Play data disclosure](https://firebase.google.com/docs/android/play-data-disclosure) and
[privacy page](https://firebase.google.com/support/privacy), a report holds:

- the stack traces of the crash, and for an Android crash in native code, minidump data that Crashlytics keeps only
  while it processes the crash;
- the relevant application state at the moment of the crash;
- point-in-time device metadata, such as the model, CPU architecture, RAM, free disk space and whether the device is
  rooted or jailbroken;
- the Crashlytics installation UUID, which counts how many installations a crash affects, and the Firebase
  installation ID.

The app attaches no custom keys, logs or user identifiers, and Google Analytics is not in the app, so reports carry no
breadcrumbs. The app puts none of the user's audio, recordings or projects into a report. Crashlytics keeps crash
data and its identifiers for 90 days, then starts removing them from live and backup systems.

Crashlytics also brings the Firebase Sessions SDK, which sends a session record whether or not the app crashes. A
session starts at launch and again when the app returns after more than 30 minutes in the background (the SDK's
default, `SessionInitiator.swift` and `SDKDefaultSettings.swift` on iOS), and the record is sent only when Crashlytics
collection is on (`FirebaseSessions.swift`), so only release builds send one. Per the
[Play data disclosure](https://firebase.google.com/docs/android/play-data-disclosure#sessions) it holds app metadata
(package name, OS information, SDK version, network connection type), device metadata (manufacturer and model) and
"usage data such as the time an app was foregrounded to start a new session"; the iOS SDK's event also carries the
session identifier and the Firebase installation ID, and fills in the network type only when Firebase Performance is
in the app, which it is not. Firebase uses it "to provide crash and performance metrics for the application".
Firebase's privacy page gives no retention period for these records.

## Where the configuration lives

| File | Place | Who has it |
|---|---|---|
| `google-services.json` (Android) | `app/androidApp/` | The owner's Mac, and the GitHub environment `firebase` as the secret `GOOGLE_SERVICES_JSON` |
| `GoogleService-Info.plist` (iOS) | `app/iosApp/iosApp/` | The owner's Mac |

Both files are git-ignored. They are not credentials: they ship inside every app, and Firebase states that API keys
restricted to Firebase services
["do not need to be treated as secrets"](https://firebase.google.com/docs/projects/api-keys). They stay out of the
repository so that a fork or a contributor's build cannot report into this project.

A build without the files is an ordinary build with crash reporting off. On Android the build applies neither the
`google-services` plugin nor the uploads; on iOS the app never starts Firebase. Contributors and pull-request CI build
this way, and so does the owner after moving a file out of its folder.

The Play workflow writes `google-services.json` from the `firebase` environment before it builds, on `main` only:
the environment admits the `main` branch alone, a `main` run with the secret missing fails rather than releasing a
build without crash reporting (when the repository publishes to Play; a fork builds without it), and a manual run
from another branch builds without it
([`.github/workflows/play-closed-testing.yml`](../.github/workflows/play-closed-testing.yml)). Nothing builds the iOS
app in CI for distribution yet, so the plist has no GitHub copy.

## One-time setup

Done on 2026-12-07; these are the steps to repeat for a new project or a replaced file.

1. **Firebase project.** In the [Firebase console](https://console.firebase.google.com), add Firebase to the existing
   Google Cloud project `tembra-audio`, with Google Analytics off. That project also holds the Play upload key and the
   GitHub publishing trust ([google-play-publishing.md](google-play-publishing.md)), which is why access is granted
   through Crashlytics roles only (next section). A separate project would isolate the two; the owner chose one.
2. **Android app.** Register package `com.tembraaudio`, download `google-services.json` into `app/androidApp/` and
   skip the console's SDK steps, which the repository already has.
3. **iOS app.** Register the bundle identifier the owner's builds use: `com.tembraaudio` followed by the `TEAM_ID`
   from `app/iosApp/Configuration/Config.xcconfig`. Download `GoogleService-Info.plist` into `app/iosApp/iosApp/`.
   An App Store build with a different identifier becomes a second iOS app in the same project.
4. **GitHub environment.** In the repository's **Settings → Environments**, create `firebase`, set
   **Deployment branches and tags** to selected branches with the rule `main`, and add the environment secret
   (not a repository secret):

   ```sh
   gh secret set GOOGLE_SERVICES_JSON --env firebase < app/androidApp/google-services.json
   ```

   Run the same command after downloading a new file.

## Access to the project

Grant people Crashlytics' own roles, never Owner or Editor on `tembra-audio`, which would also reach the upload key
in Secret Manager. From Firebase's [role list](https://firebase.google.com/docs/projects/iam/roles-predefined-product):

| Role | Grants |
|---|---|
| Firebase Crashlytics Viewer (`roles/firebasecrashlytics.viewer`) | Read-only access to issues, crashes and settings |
| Firebase Crashlytics Admin (`roles/firebasecrashlytics.admin`) | The same, plus closing issues and changing Crashlytics settings |

## API keys

Firebase creates one API key per platform and
["automatically restricts"](https://firebase.google.com/docs/projects/api-keys) it to Firebase APIs. Keep that
allowlist as it is; Crashlytics needs the Firebase Installations API and the Firebase Telemetry API from it, and
Firebase warns that removing required APIs causes errors.

An application restriction narrows a key to the app: in Google Cloud's **APIs & Services → Credentials**, the Android
key can be limited to package `com.tembraaudio` with the SHA-1 fingerprints of Play's app signing certificate and the
debug key, and the iOS key to the bundle identifier. Firebase's documentation does not say how its build-time upload
tools behave under such a restriction, so treat it as an experiment: add it, then run the Android test crash below and
a `main` build whose mapping file upload succeeds. If either fails, remove the restriction; the Firebase API allowlist
is the protection Firebase itself relies on.

## Store declarations

### Google Play Data safety

Crash reporting changes the Data safety answers, so update them in **Play Console → App content → Data safety** before
a build with Crashlytics reaches testers. Firebase's page lists what the SDK collects but leaves the answers to the
developer; these follow from it and from Play's
[definitions](https://support.google.com/googleplay/android-developer/answer/10787469):

| Question | Answer | Why |
|---|---|---|
| Does the app collect or share user data? | Yes | Crash reports leave the device |
| Is collected data encrypted in transit? | Yes | Firebase sends it over HTTPS |
| **App info and performance → Crash logs** | Collected, not shared, required, purpose Analytics | Play's "Crash logs" are "stack traces, or other information directly related to a crash" |
| **App info and performance → Diagnostics** | Collected, not shared, required, purpose Analytics | The device and app metadata in reports and session records is technical diagnostics |
| **App activity → App interactions** | Collected, not shared, required, purpose Analytics | A session record carries the time the app came to the foreground; Play's definitions name no closer type ("App interactions": "how a user interacts with the app"), so this declares it rather than leave it out |
| **Device or other IDs** | Collected, not shared, required, purpose Analytics | Play lists the Firebase installation ID as an example |

"Not shared": Play does not count a transfer to a service provider that processes data on the developer's behalf as
sharing, and Firebase transfers the data to third parties only through the subprocessors that help it run Firebase.
"Required": the app has no switch to turn collection off. "Analytics": Play's definition of that purpose includes data
used "to diagnose and fix bugs or crashes". Play also asks whether users can request deletion of their data; the app
cannot tie a report to a person, and reports expire after 90 days, which is the fact to weigh when answering.

### App Store privacy

The iOS app is not distributed yet. Before a TestFlight or App Store release, fill in Apple's privacy details from
Firebase's [App Store data collection page](https://firebase.google.com/docs/ios/app-store-data-collection), which
lists what Crashlytics collects but, as for Play, leaves the categories and answers to the developer.

## Test a crash

Reports are sent on the next launch, so every test is crash, then relaunch. Use release builds; a debug build never
sends.

**Android** (the steps behind the check of 2026-12-07 on an API 36 emulator):

```sh
cd app
tools/release-android.sh --serial <serial>          # release build, installed and launched
adb shell setprop log.tag.FirebaseCrashlytics DEBUG  # Crashlytics' own log lines
adb shell am crash com.tembraaudio                   # a Java crash in the app's process
adb shell am start -n com.tembraaudio/audio.tembra.android.MainActivity
adb logcat -d -s FirebaseCrashlytics TRuntime.CctTransportBackend
```

The crash shows as `Handling uncaught exception`, and the relaunch's upload as `Status Code: 200`. A crash in the
engine needs a fault in native code; the check used a temporary null write in the engine library, which arrived as a
native report.

**iOS** (simulator). Launch without Xcode's debugger: Crashlytics does not report a run with a debugger attached, and
its log then asks you to detach it, as Firebase's
[test-crash instructions](https://firebase.google.com/docs/crashlytics/get-started?platform=ios#force-test-crash)
also say.

```sh
cd app
tools/release-ios.sh --device <simulator udid> --no-launch
xcrun simctl launch <simulator udid> <bundle id> -FIRDebugEnabled   # prints the process id
kill -SEGV <pid>; kill -SEGV <pid>
xcrun simctl launch <simulator udid> <bundle id> -FIRDebugEnabled
xcrun simctl spawn <simulator udid> log show --info --debug --last 2m --predicate 'process == "Tembra Audio"' | grep I-CLS
```

The bundle identifier carries the team suffix; `PlistBuddy -c "Print :CFBundleIdentifier"` on the built app's
`Info.plist` prints it. The signal is sent twice because Crashlytics records the first one and then hands the signal
back to the app, which a real fault would raise again but a signal sent with `kill` does not. The relaunch logs
`Completed report submission`. On an iPhone, `xcrun devicectl device process launch` and
`xcrun devicectl device process signal --signal SIGSEGV` do the same.

In the console, check that the frames are named: Kotlin functions, Swift, and engine functions such as
`tembra_engine_describe`.

## Limits

- **A Kotlin crash during iOS start-up arrives without its Kotlin message.** On iOS the app hands every unhandled
  Kotlin exception to Crashlytics as a separate record (type, message and Kotlin stack) before the app ends, and
  Crashlytics writes that record only once it has finished starting. A Kotlin exception thrown while the app launches
  still reaches the console as a crash, but as an abort inside the Kotlin runtime without the Kotlin type and message.
  In the check, a throw during launch lost the record and a throw five seconds after launch kept it.
- **`std::get_terminate is ... kotlinHandler`.** Crashlytics logs this warning on iOS because the Kotlin runtime
  installs its terminate handler after Crashlytics does. It is harmless: the Kotlin handler passes every non-Kotlin
  exception on to the handler it replaced, Crashlytics' own.
- **A report waits for the next launch.** A user who never opens the app again after a crash sends nothing.

## When nothing arrives

| Symptom | Cause |
|---|---|
| No reports from a debug or perf build | By design: collection is on in release builds only |
| No reports from an iOS run started in Xcode | The debugger was attached; launch with `simctl` or from the home screen |
| The Play workflow fails at "Firebase config for crash reporting" | The `firebase` environment has no `GOOGLE_SERVICES_JSON`, or it is not valid JSON; set it again with `gh secret set` |
| The Android build fails with "No matching client found for package name" | `google-services.json` belongs to another app; download the file for `com.tembraaudio` |
| The mapping file or dSYM upload fails after an API key change | Undo the application restriction (see [API keys](#api-keys)) |
| An iOS release build logs no "Validating build environment for Crashlytics" | `GoogleService-Info.plist` is missing from `app/iosApp/iosApp/`, so the upload phase skips |
| Frames in the console show addresses instead of names | The build's mapping file, symbols or dSYM did not upload; check the build log of that exact build |
