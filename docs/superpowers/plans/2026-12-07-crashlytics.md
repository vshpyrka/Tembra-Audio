# Crash Reporting with Firebase Crashlytics Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fatal crashes from Kotlin, Swift and the C++ engine on Android and iOS reach Firebase Crashlytics with readable stacks, while builds without the owner's Firebase config keep working with crash reporting off.

**Architecture:** Firebase lives only in the two app shells. Android: the official `google-services` and Crashlytics Gradle plugins in `:androidApp`, no Kotlin code (the SDK starts itself), collection switched per build type through a manifest placeholder, uploads of the R8 mapping file and native symbols only for `release` with the config present. iOS: the Firebase Apple SDK through Swift Package Manager in the Xcode app, two build phases (copy the git-ignored plist when present, upload the dSYM for Release), a build-setting-driven Info.plist flag, and a Kotlin unhandled-exception hook in `:shared:ui` that hands the Kotlin exception to a Swift closure.

**Tech Stack:** Firebase Android BoM 35.2.0 (`firebase-crashlytics-ndk`), `com.google.gms:google-services` 4.6.0, `com.google.firebase:firebase-crashlytics-gradle` 3.0.8, Firebase Apple SDK 13.2.0 (`FirebaseCrashlytics`), AGP 9.5.3, Kotlin 2.5.0, Xcode 27.1, GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-07-crashlytics-design.md`

## Global Constraints

- Constitution v1.4.0: Firebase dependencies declared in `:androidApp` only; no `:shared:*` module or engine code depends on Firebase; every shipped dependency (including the closed-source `play-services-*` and `firebase-measurement-connector`) listed with its licence in `app/THIRD_PARTY_LICENSES.md`.
- Official plugins only; both on build-logic's classpath beside AGP (`app/build-logic/build.gradle.kts`), applied by id in `app/androidApp/build.gradle.kts`.
- Config files never in git: `app/androidApp/google-services.json`, `app/iosApp/iosApp/GoogleService-Info.plist` (already ignored by `.gitignore`).
- Collection on in the `release` build type and the Release configuration only; off in debug, perf, the baseline-profile builds, and the Debug and Perf configurations.
- Zero warnings: Android lanes and builds with `-Ptembra.warningsAsErrors=true --warning-mode fail`; the Xcode build adds no new warning.
- 16 KB page alignment holds for every `.so` in the release bundle (Play requirement, `docs/google-play-publishing.md`).
- GitHub: environment `firebase`, secret `GOOGLE_SERVICES_JSON`, deployment branch `main` only (set up by the owner on 2026-12-07).
- Commits: conventional messages ending with the session's `Co-Authored-By` and `Claude-Session` lines; stage explicit paths (never `git add .`: the untracked `app/perf/cache.sqlite` is the owner's).
- Temporary test-crash code used for end-to-end checks is never committed.

## Review Focus

1. A build without the config files (fork, pull-request CI, a contributor) succeeds on both platforms, runs no Crashlytics upload task and starts no Firebase. Pinned in Task 1 step 5 and Task 4 step 6.
2. Debug and perf builds on the owner's machine (config present) send nothing and upload no mapping file. Pinned in Task 1 steps 4 and 6.
3. A manual run of the Play workflow from a branch other than `main` still builds; a `main` run with an empty secret fails instead of shipping without crash reporting. Pinned in Task 6 step 2.
4. An unhandled Kotlin exception on iOS (main thread or a coroutine) still ends the app after the report, and a reporter that throws does not hide the original exception. Pinned in Task 3 step 1 and Task 5 step 3.
5. The C++ engine's frames are readable on both platforms (native symbols on Android, the static `TembraShared` inside the app dSYM on iOS). Pinned in Task 2 step 4 and Task 5 step 2.

---

### Task 1: Android build wiring

**Files:**
- Modify: `app/gradle/libs.versions.toml` (versions and libraries)
- Modify: `app/build-logic/build.gradle.kts` (two plugin artifacts)
- Modify: `app/androidApp/build.gradle.kts` (plugins, `googleServices`, build types, symbol-upload finalizer, dependency)
- Modify: `app/androidApp/src/main/AndroidManifest.xml` (collection meta-data)
- Modify: `app/THIRD_PARTY_LICENSES.md` (Android rows)

**Interfaces:**
- Produces: manifest placeholder `crashlyticsCollectionEnabled`; Gradle tasks `uploadCrashlyticsMappingFileRelease` and `uploadCrashlyticsSymbolFileRelease` present and wired only when `app/androidApp/google-services.json` exists.

- [ ] **Step 1: Catalog.** Versions `firebase-bom = "35.2.0"`, `google-services = "4.6.0"`, `firebase-crashlytics-gradle = "3.0.8"`; libraries `firebase-bom` (`com.google.firebase:firebase-bom`), `firebase-crashlytics-ndk` (`com.google.firebase:firebase-crashlytics-ndk`, no version), `google-services-gradle-plugin` (`com.google.gms:google-services`), `firebase-crashlytics-gradle-plugin` (`com.google.firebase:firebase-crashlytics-gradle`), each with a one-line reason comment in the catalog's style.
- [ ] **Step 2: build-logic.** `implementation(libs.google.services.gradle.plugin)` and `implementation(libs.firebase.crashlytics.gradle.plugin)`, commented: they must share AGP's classloader (the Crashlytics plugin fails with a missing `ApplicationAndroidComponentsExtension` otherwise, firebase-android-sdk#7652).
- [ ] **Step 3: `:androidApp`.** Apply `com.google.gms.google-services` and `com.google.firebase.crashlytics`. `val firebaseConfigured = layout.projectDirectory.file("google-services.json").asFile.isFile`. `googleServices { missingGoogleServicesStrategy = IGNORE }`. In `buildTypes.configureEach`: `manifestPlaceholders["crashlyticsCollectionEnabled"] = (name == "release").toString()` and `configure<CrashlyticsExtension> { mappingFileUploadEnabled = name == "release" && firebaseConfigured; nativeSymbolUploadEnabled = (same) }`. When `firebaseConfigured`, `assembleRelease` and `bundleRelease` are `finalizedBy("uploadCrashlyticsSymbolFileRelease")`. Dependencies: `implementation(platform(libs.firebase.bom))`, `implementation(libs.firebase.crashlytics.ndk)`. Manifest: `<meta-data android:name="firebase_crashlytics_collection_enabled" android:value="${crashlyticsCollectionEnabled}" />` inside `<application>`, commented.
- [ ] **Step 4: Verify with the config present.**
  Run: `./gradlew :androidApp:bundleRelease :androidApp:assembleDebug -Ptembra.warningsAsErrors=true --warning-mode fail` then `./gradlew :androidApp:bundleRelease :androidApp:assemblePerf --dry-run`.
  Expected: BUILD SUCCESSFUL; the dry run lists `uploadCrashlyticsMappingFileRelease` and `uploadCrashlyticsSymbolFileRelease` and no upload task for perf; the merged manifests (`androidApp/build/intermediates/merged_manifest/<variant>/.../AndroidManifest.xml`) carry `firebase_crashlytics_collection_enabled` `true` for release and `false` for debug and perf, and `android.permission.INTERNET`; the symbol upload log names `libtembra` (if it finds only Crashlytics' own libraries, set `unstrippedNativeLibsDir` to the app's merged native libs and rerun).
- [ ] **Step 5: Verify without the config.** Move `google-services.json` to the scratchpad, run the same bundle and debug build and `--dry-run`, then move it back.
  Expected: BUILD SUCCESSFUL; no Crashlytics upload task; the APK has no `google_app_id` resource (`aapt2 dump resources` or `apkanalyzer resources`).
- [ ] **Step 6: Bundle checks.** Every `.so` in the release bundle is 16 KB aligned (`llvm-readelf -l` per library, `LOAD` alignment `0x4000`); the bundle carries `arm64-v8a` and `x86_64` only. Resolve the shipped Firebase graph (`./gradlew :androidApp:dependencies --configuration releaseRuntimeClasspath`) and add one row per new shipped artifact family to `THIRD_PARTY_LICENSES.md` with its licence read from its POM (Apache-2.0 for Firebase and the transport libraries; Android Software Development Kit License for `play-services-tasks`, `play-services-basement`, `firebase-measurement-connector`, marked as the constitution's Principle VI exception); update "Last reviewed".
- [ ] **Step 7: Commit** `feat(android): Firebase Crashlytics with mapping and native symbol upload for release builds`.

### Task 2: Android end-to-end check (owner sees the reports)

**Files:** none committed.

- [ ] **Step 1:** `app/tools/apply-device-run-conditions.sh <serial>` on the Pixel 6 Pro (or the attached phone), then `app/tools/release-android.sh` for that device (release type, debug-signed) with the config present.
- [ ] **Step 2: JVM crash.** `adb shell am crash com.tembraaudio`, relaunch the app. Expected in `adb logcat -s FirebaseCrashlytics`: the crash written and the report sent on the relaunch.
- [ ] **Step 3: Native crash.** A temporary, uncommitted patch makes a launch extra (`--es tembra.crashTest native`) call a JNI function that dereferences null in the engine library; build, install, launch with the extra, relaunch without it; then `git restore` the patch and confirm `git status` is clean.
- [ ] **Step 4: Owner check.** The owner opens Crashlytics in the Firebase console: the JVM crash shows deobfuscated frames, the native crash shows `libtembra` frames with function names. Record the outcome for the pull request.

### Task 3: Kotlin unhandled-exception hook for iOS

**Files:**
- Create: `app/shared/ui/src/iosMain/kotlin/audio/tembra/ui/KotlinCrashReporting.kt`
- Test: `app/shared/ui/src/iosTest/kotlin/audio/tembra/ui/KotlinCrashReportingTest.kt`

**Interfaces:**
- Produces: `public fun installKotlinCrashReporter(report: (name: String, reason: String, addresses: List<Long>) -> Unit)` (Swift: `KotlinCrashReportingKt.installKotlinCrashReporter(report:)`); `internal fun reportUnhandledException(throwable: Throwable, report: (String, String, List<Long>) -> Unit)`.

- [ ] **Step 1: Write the failing tests.**
  - `reportsTheTypeTheMessageAndTheStackAddresses`: a caught `IllegalStateException("engine gone")` → `name == "kotlin.IllegalStateException"`, `reason == "engine gone"`, `addresses.isNotEmpty()`.
  - `reportsAnEmptyReasonWithoutAMessage`: `RuntimeException()` → `reason == ""`.
  - `aFailingReporterDoesNotThrow`: a reporter that throws → `reportUnhandledException` returns normally.
  - `installSetsTheHook`: after `installKotlinCrashReporter { _, _, _ -> }`, `getUnhandledExceptionHook() != null`; the test restores the previous hook in `finally`.
- [ ] **Step 2: Run** `./gradlew :shared:ui:iosSimulatorArm64Test -Ptembra.warningsAsErrors=true --warning-mode fail`. Expected: compile failure, the functions do not exist.
- [ ] **Step 3: Implement.** `reportUnhandledException` passes `throwable::class.qualifiedName ?: "Kotlin exception"`, `throwable.message.orEmpty()` and `throwable.getStackTraceAddresses()` to `report` inside `runCatching`. `installKotlinCrashReporter` calls `setUnhandledExceptionHook { reportUnhandledException(it, report); terminateWithUnhandledException(it) }` (the hook owns termination: Kotlin 2.5's `processUnhandledException` returns when a hook returns). `@OptIn(ExperimentalNativeApi::class)` at the declarations. KDoc says why Firebase is not referenced here (constitution v1.4.0).
- [ ] **Step 4: Run** the same command. Expected: PASS, no warnings.
- [ ] **Step 5: Commit** `feat(ios): hand unhandled Kotlin exceptions to the crash reporter`.

### Task 4: iOS app wiring

**Files:**
- Modify: `app/iosApp/iosApp.xcodeproj/project.pbxproj` (package reference, product dependency, two script phases, `TEMBRA_CRASHLYTICS_COLLECTION` per configuration)
- Create: `app/iosApp/iosApp.xcodeproj/project.xcworkspace/xcshareddata/swiftpm/Package.resolved` (generated)
- Modify: `app/iosApp/iosApp/Info.plist`, `app/iosApp/iosApp/iOSApp.swift`
- Modify: `app/THIRD_PARTY_LICENSES.md` (iOS rows)

**Interfaces:**
- Consumes: `KotlinCrashReportingKt.installKotlinCrashReporter(report:)` from Task 3.

- [ ] **Step 1: Package.** `XCRemoteSwiftPackageReference` `https://github.com/firebase/firebase-ios-sdk`, `upToNextMajorVersion` from `13.2.0`; product `FirebaseCrashlytics` linked to the `iosApp` target only (Frameworks phase and `packageProductDependencies`); `xcodebuild -resolvePackageDependencies` writes `Package.resolved`.
- [ ] **Step 2: Build phases** on `iosApp`, in this order after Resources, both `alwaysOutOfDate = 1`:
  - "Copy Firebase Config": copies `$SRCROOT/iosApp/GoogleService-Info.plist` to `$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH/` when present, otherwise removes a stale copy there.
  - "Upload Crashlytics Symbols" (last phase): when `$CONFIGURATION` is `Release` and the bundled plist exists, runs `"${BUILD_DIR%/Build/*}/SourcePackages/checkouts/firebase-ios-sdk/Crashlytics/run"`; input paths are the five Firebase lists (`${DWARF_DSYM_FOLDER_PATH}/${DWARF_DSYM_FILE_NAME}`, its `Contents/Resources/DWARF/${PRODUCT_NAME}`, its `Contents/Info.plist`, `$(TARGET_BUILD_DIR)/$(UNLOCALIZED_RESOURCES_FOLDER_PATH)/GoogleService-Info.plist`, `$(TARGET_BUILD_DIR)/$(EXECUTABLE_PATH)`).
- [ ] **Step 3: Collection flag.** Build setting `TEMBRA_CRASHLYTICS_COLLECTION` on the `iosApp` target: `YES` for Release, `NO` for Debug and Perf; Info.plist `FirebaseCrashlyticsCollectionEnabled` = `$(TEMBRA_CRASHLYTICS_COLLECTION)` (Crashlytics accepts a string, `FIRCLSDataCollectionArbiter.m`).
- [ ] **Step 4: Swift.** `iOSApp.init()`: return unless `Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist")` exists; `FirebaseApp.configure()`; `installKotlinCrashReporter` with a closure that records `ExceptionModel(name:reason:)` whose `stackTrace` maps each address to `StackFrame(address: UInt(truncatingIfNeeded:))`, through `Crashlytics.crashlytics().record(exceptionModel:)`.
- [ ] **Step 5: Verify with the plist present.** Debug simulator build (the CLAUDE.md command) and a Release build (`tools/release-ios.sh` for the booted simulator). Expected: both succeed with no new warning; the Release build log shows the Crashlytics upload starting for the dSYM; the Debug app's bundled Info.plist has `FirebaseCrashlyticsCollectionEnabled` `NO`, the Release one `YES`.
- [ ] **Step 6: Verify without the plist.** Move it to the scratchpad, Debug build, launch on the simulator, move it back. Expected: build succeeds, app launches, no plist in the bundle, no Firebase log lines.
- [ ] **Step 7: Licences.** Rows for the Firebase Apple SDK packages resolved in `Package.resolved` (Firebase, GoogleUtilities, GoogleDataTransport, nanopb, Promises, and any other entry), each licence read from its repository.
- [ ] **Step 8: Commit** `feat(ios): Firebase Crashlytics with dSYM upload for Release builds`.

### Task 5: iOS end-to-end check

**Files:** none committed.

- [ ] **Step 1:** Release build on the booted iPhone 18 Pro simulator with the plist (Task 4 step 5), launched with `xcrun simctl launch` (no debugger).
- [ ] **Step 2: Native crash.** `kill -SEGV` the app's process on the Mac (simulator apps are host processes), relaunch. Owner check: the crash appears with symbolicated frames.
- [ ] **Step 3: Kotlin crash.** A temporary, uncommitted patch throws `IllegalStateException("crash test")` from a launch argument (`-tembra.crashTest`) in `MainViewController.kt`; build, launch with it, relaunch without. Expected: the app ends on the throw; owner check: a non-fatal "kotlin.IllegalStateException: crash test" with Kotlin frames and the matching fatal crash. `git restore`, `git status` clean.
- [ ] **Step 4:** Repeat step 2 on the iPhone 14 if it is attached and unlocked (`devicectl`); name it as skipped otherwise.

### Task 6: Play workflow writes the config on `main`

**Files:**
- Modify: `.github/workflows/play-closed-testing.yml` (build job)

- [ ] **Step 1:** Build job: `environment: ${{ github.ref == 'refs/heads/main' && 'firebase' || '' }}` (confirm in GitHub's documentation that an empty name means no environment; otherwise split the step instead) and a step before Gradle, `if: github.ref == 'refs/heads/main'`, that fails with `::error::` when `secrets.GOOGLE_SERVICES_JSON` is empty and otherwise writes it to `app/androidApp/google-services.json` without echoing it. Header comment: the config is not a credential (it ships in every bundle), so the "build code and credentials never meet" model holds; it is a secret to keep forks and other branches from reporting into the project.
- [ ] **Step 2: Verify.** `actionlint .github/workflows/play-closed-testing.yml` if installed (else `python3 -c "import yaml"` parse); reason through the three cases in the Review Focus line 3 and record them in the header comment.
- [ ] **Step 3: Commit** `ci(play): write the Firebase config from the firebase environment on main`.

### Task 7: Guide, privacy policy and docs

**Files:**
- Create: `docs/crash-reporting.md`
- Modify: `docs/privacy-policy.md`, `docs/google-play-publishing.md`, `docs/README.md`, `app/README.md`, `CLAUDE.md` (one command-list line)

- [ ] **Step 1: Guide** `docs/crash-reporting.md`, sourced (Firebase docs fetched through ctx7, links in the text): what is collected and when (release only); the owner's one-time setup as done on 2026-12-07 (Firebase in `tembra-audio`, Analytics off, both apps, file locations, the `firebase` environment and secret) with the reasons from this session; narrow Firebase roles only; API key restrictions (keep Firebase's API allowlist; add the Android app restriction with the Play app-signing SHA-1 and the debug key's SHA-1, and the iOS bundle restriction, then rerun Task 2 step 2 and a `main` mapping upload, reverting the restriction if either fails); Play Console Data safety answers mapped from Firebase's Play disclosure page; App Store privacy for later; the test-crash procedure (Tasks 2 and 5); troubleshooting (no reports from a debugger-attached run, debug builds never send, missing config builds).
- [ ] **Step 2: Privacy policy.** Replace "does not connect to the internet" and "no crash-reporting tools" with a "Crash reports" section: what a report contains (stack trace, device model, OS and app version, app state at the crash, the Crashlytics installation identifier and Firebase installation ID), that it never contains audio, recordings, projects or file names, Google as the processor, the retention period from Firebase's privacy page, the INTERNET permission; new effective date; the rest unchanged.
- [ ] **Step 3: Publishing doc.** `docs/google-play-publishing.md`: the requirements table's crash-reports row, the Data safety step, and the build job's Firebase config in the security model. `docs/README.md` lists the guide. `app/README.md` § Build and run: where the two files go and that builds without them run with crash reporting off. `CLAUDE.md`: one line pointing at `docs/crash-reporting.md`.
- [ ] **Step 4:** `grounded-writing` skill review of the guide and the policy (public text).
- [ ] **Step 5: Commit** `docs: crash reporting guide, privacy policy and publishing updates`.

### Task 8: Lanes, baseline profile, pull request

- [ ] **Step 1: Lanes** with the gates: `checkAndroidHost`, `checkIos`, `engineHostTest`; `checkAndroidDevice` on every attached Android target (`tools/gradlew-device.sh <serial>`, run conditions first); name any target skipped and why.
- [ ] **Step 2: Baseline profile.** Firebase changes the startup path: `cd app/perf && uv run tracepulse profile generate --device pixel6` (about 2 hours, Pixel 6 Pro attached, SD card mounted), then `compare` and commit the regenerated profile `perf: regenerate the baseline profile for Firebase startup`. If the Pixel is not attached, say so and leave it as an open item in the pull request.
- [ ] **Step 3: Pull request** from `feat/crashlytics`: what changed, the owner's checks (Task 2 step 4, Task 5), the Play Console Data safety update that must happen before the merge (the merge releases to internal testing), the labelled perf session owed after the merge. Never merge it.
