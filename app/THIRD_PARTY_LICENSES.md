# Third-party licences

Every dependency of the application, with its licence (Constitution VI: permissive licences only in the
shipped binary, with one exception since v1.4.0: the closed-source Google libraries Crashlytics needs on Android; the iOS Firebase SDK
is open source). Versions are pinned in `gradle/libs.versions.toml` unless a path is given.
Last reviewed: 2026-12-08 (the bundled sounds of the drum kits, `tools/kits/manifest.json`; the dependencies on
2026-12-07, crash reporting with Firebase Crashlytics, `docs/crash-reporting.md`).

## Shipped in the app binaries

| Dependency | Version | Licence | Source |
|---|---|---|---|
| Kotlin standard library, kotlinx-coroutines | 2.5.0, 1.11.0 | Apache-2.0 | https://github.com/JetBrains/kotlin, https://github.com/Kotlin/kotlinx.coroutines |
| Compose Multiplatform (runtime, foundation, material3, ui, components-resources) | 1.12.1 | Apache-2.0 | https://github.com/JetBrains/compose-multiplatform |
| Jetpack Compose (Android artifacts used by Compose Multiplatform) | 1.12.1 | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| AndroidX Lifecycle multiplatform (`lifecycle-viewmodel-compose`, `lifecycle-runtime-compose`) | 2.11.0 | Apache-2.0 | https://github.com/JetBrains/compose-multiplatform-core |
| AndroidX Activity Compose | 1.13.0 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/activity |
| Navigation 3 multiplatform (`org.jetbrains.androidx.navigation3:navigation3-ui`) | 1.1.2 | Apache-2.0 | https://github.com/JetBrains/compose-multiplatform-core |
| Navigation 3 runtime (`androidx.navigation3:navigation3-runtime`, transitive) | 1.1.7 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/navigation3 |
| AndroidX Lifecycle multiplatform (`lifecycle-viewmodel-navigation3`) | 2.11.0 | Apache-2.0 | https://github.com/JetBrains/compose-multiplatform-core |
| Material 3 adaptive (`org.jetbrains.compose.material3.adaptive:adaptive`) | 1.2.0 | Apache-2.0 | https://github.com/JetBrains/compose-multiplatform-core |
| Material 3 adaptive navigation suite (`org.jetbrains.compose.material3:material3-adaptive-navigation-suite`) | 1.9.0 | Apache-2.0 | https://github.com/JetBrains/compose-multiplatform-core |
| AndroidX Window core (`androidx.window:window-core`, `org.jetbrains.androidx.window:window-core`, transitive) | 1.4.0 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/window |
| Material Symbols Outlined glyphs (`shared/ui/src/commonMain/composeResources/drawable/ic_*_24.xml`) | google/material-design-icons@27e9ef1dbeedc13d682fece4a58e1eda4cb0961a (master, 2026-09-18; no usable release tag) | Apache-2.0 (`composeResources/files/LICENSE-MaterialSymbols.txt`) | https://github.com/google/material-design-icons |
| Metro (compiler plugin runtime, `metrox-viewmodel-compose`) | 1.6.1 | Apache-2.0 | https://github.com/ZacSweers/metro |
| AndroidX DataStore Preferences (`androidx.datastore:datastore-preferences-core`, with `datastore-core-okio`) | 1.2.1 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/datastore |
| Okio (`com.squareup.okio:okio`, direct dependency of `:shared:data`; `okio-fakefilesystem` in tests only) | 3.9.1 | Apache-2.0 | https://github.com/square/okio |
| kotlinx.serialization (`kotlinx-serialization-json` and the compiler plugin; the project document of feature 009) | 1.11.0 | Apache-2.0 | https://github.com/Kotlin/kotlinx.serialization |
| kotlinx.collections.immutable (`kotlinx-collections-immutable`; the project document's persistent collections, feature 009) | 0.4.0 | Apache-2.0 | https://github.com/Kotlin/kotlinx.collections.immutable |
| Oboe (Android only, via Prefab) | 1.11.0 | Apache-2.0 | https://github.com/google/oboe |
| miniaudio (`engine/third_party/miniaudio`; the resampler, and since feature 009 its bundled WAV, FLAC and MP3 decoders) | 0.11.25 | MIT-0 or public domain (dual) | https://github.com/mackron/miniaudio |
| dr_wav from dr_libs (`engine/third_party/dr_libs`) | 0.14.5 | MIT-0 or public domain (dual) | https://github.com/mackron/dr_libs |
| Signalsmith Stretch with its `dsp/` headers (`engine/third_party/signalsmith-stretch`) | 1.1.0 | MIT | https://github.com/Signalsmith-Audio/signalsmith-stretch |
| Space Grotesk (`shared/ui/src/commonMain/composeResources/font/space_grotesk_*.ttf`) | 2.0.0 (Medium and Bold static files; SemiBold instanced from the variable font with fontTools) | SIL Open Font License 1.1 (`composeResources/files/OFL-SpaceGrotesk.txt`) | https://github.com/floriankarsten/space-grotesk |
| Inter (`shared/ui/src/commonMain/composeResources/font/inter_*.ttf`) | 4.x variable font from google/fonts, Regular/Medium/SemiBold instanced with fontTools | SIL Open Font License 1.1 (`composeResources/files/OFL-Inter.txt`) | https://github.com/rsms/inter |
| Android NDK libc++ shared runtime (`libc++_shared.so`) | NDK 29.0.14206865 | Apache-2.0 with LLVM exceptions | https://developer.android.com/ndk |
| Firebase Crashlytics for Android with its NDK handler, and the Firebase libraries it brings (`com.google.firebase`: `firebase-crashlytics-ndk`, `firebase-crashlytics`, `firebase-sessions`, `firebase-installations`, `firebase-installations-interop`, `firebase-common`, `firebase-components`, `firebase-annotations`, `firebase-config-interop`, `firebase-datatransport`, `firebase-encoders`, `firebase-encoders-json`, `firebase-encoders-proto`; Android only, `:androidApp`) | BoM 35.2.0 (Crashlytics 21.1.0) | Apache-2.0 | https://github.com/firebase/firebase-android-sdk |
| Crashpad, linux-syscall-support and mini_chromium, compiled into Crashlytics' NDK libraries (`libcrashlytics*.so`) | as bundled by `firebase-crashlytics-ndk` 21.1.0 | Apache-2.0 (Crashpad), BSD-3-Clause (linux-syscall-support, mini_chromium) | https://github.com/firebase/firebase-android-sdk/tree/main/firebase-crashlytics-ndk/src/third_party |
| Google Data Transport (`com.google.android.datatransport`: `transport-api`, `transport-runtime`, `transport-backend-cct`; delivers Crashlytics reports) | 5.0.0 | Apache-2.0 | https://github.com/firebase/firebase-android-sdk |
| Google Play services client libraries (`com.google.android.gms:play-services-basement`, `play-services-tasks`) and `com.google.firebase:firebase-measurement-connector`, transitive dependencies of Crashlytics | 18.9.0, 18.4.0, 20.0.1 | Android Software Development Kit License (closed source; the one exception Constitution VI allows, v1.4.0) | https://developer.android.com/studio/terms |
| kotlinx-coroutines-play-services (transitive, through Firebase) | 1.11.0 | Apache-2.0 | https://github.com/Kotlin/kotlinx.coroutines |
| AndroidX Fragment (`androidx.fragment:fragment`, held at the catalogue's version over the 1.1.0 Play services asks for), with `androidx.loader:loader` and `androidx.viewpager:viewpager` | 1.9.1 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/fragment |
| javax.inject (transitive, through Firebase) | 1 | Apache-2.0 | https://github.com/javax-inject/javax-inject |
| Firebase Apple SDK, iOS only through Swift Package Manager (`firebase-ios-sdk`: FirebaseCrashlytics with FirebaseCore, FirebaseCoreExtension, FirebaseCoreInternal, FirebaseInstallations, FirebaseSessions, FirebaseRemoteConfigInterop); pinned in `iosApp/iosApp.xcodeproj/project.xcworkspace/xcshareddata/swiftpm/Package.resolved` | 13.2.0 | Apache-2.0 | https://github.com/firebase/firebase-ios-sdk |
| GoogleDataTransport (iOS, through Firebase; delivers Crashlytics reports) | 10.1.1 | Apache-2.0 | https://github.com/google/GoogleDataTransport |
| GoogleUtilities (iOS, through Firebase: Environment, Logger, NSData, UserDefaults) | 8.1.6 | Apache-2.0 | https://github.com/google/GoogleUtilities |
| Promises (`FBLPromises`, iOS, through Firebase) | 2.4.1 | Apache-2.0 | https://github.com/google/promises |
| nanopb (iOS, through Firebase) | 2.30910.1 | zlib | https://github.com/firebase/nanopb |

`Package.resolved` also pins packages that `firebase-ios-sdk` declares for its other products (abseil-cpp-binary,
app-check, google-ads-on-device-conversion-ios-sdk, GoogleAppMeasurement, grpc-binary, gtm-session-fetcher,
interop-ios-for-google-sdks, leveldb); Crashlytics links none of them, so none ships in the app.

## Bundled sounds

The four drum kits of the drum sequencer (feature 014): 32 one-shots at
`shared/ui/src/commonMain/composeResources/files/kits/<kit>/<sound>.wav`, written by `tools/make-drum-kits.py`. The
record of every sound is `tools/kits/manifest.json`: its file and SHA-256, its origin and licence and, for a recorded
or derived sound, the source's repository, commit, path and SHA-256, with each repository's licence file as it was read
on 2026-12-08. `tools/tests/test_drum_kits.py` holds the files to that record. No sound is taken from another maker's
machine or product, and no kit is named after one.

| Kit | Origin | Licence | Sources |
|---|---|---|---|
| Studio | Recordings: kick, snare, closed and open hat, low and high tom and crash from Virtuosity Drums (Versilian Studios and Karoryfer Samples), the clap from `body_percussion`; one microphone of each, trimmed, faded and levelled by the tool | CC0 1.0 Universal (the `LICENSE` of each repository) | https://github.com/sfzinstruments/virtuosity_drums at 9f04cf9a734527edfbb0a4eee1f674e45bbf71bc, https://github.com/sfzinstruments/body_percussion at 4ac9d8966679c648b62fa10a188179e186b97f24; the file of each sound in `tools/kits/manifest.json` |
| Vintage | Synthesised by the tool (analogue recipes: resonators, enveloped noise, six detuned square waves for the metal) | The project's own work | None: the tool is the provenance (`tools/kits/manifest.json`) |
| Electro | Synthesised by the tool (the same generators, harder and shorter) | The project's own work | None: the tool is the provenance (`tools/kits/manifest.json`) |
| Lo-Fi | Derived by the tool from the Studio kit's files (slowed, saturated, band-limited, a noise floor) | The project's own work on CC0 1.0 material | The Studio kit's recordings, sound for sound (`tools/kits/manifest.json`) |

The tuner's 25 reference recordings: `shared/ui/src/commonMain/composeResources/files/tuner/<instrument>-<note>.wav`,
written by `tools/make-tuner-sounds.py`. The record of every file is `tools/tuner/manifest.json`, and the `README.md`
beside the files names the original of each.

| Instrument | Origin | Licence | Source |
|---|---|---|---|
| Guitar | Recordings: Electric Guitar FSBS (clean) by the FreePats project, retuned, trimmed and levelled by the tool | CC0 1.0 Universal | https://github.com/freepats/electric-guitar-FSBS-clean at 192cf0d9bf2c4ba6ead8e3524ba3f78818e4fe91 |
| Cello | Recordings: Karoryfer x bigcat cello by Karoryfer Lecolds and bigcat instruments, played by Kamila Borowiak; the same changes | CC0 1.0 Universal | https://github.com/sfzinstruments/karoryfer-bigcat.cello at 6fd75fbfc1dbb3109bf26220ba1adea46188a18b |

## Test-only

| Dependency | Version | Licence | Source |
|---|---|---|---|
| kotlin-test, kotlinx-coroutines-test | 2.5.0, 1.11.0 | Apache-2.0 | JetBrains |
| kotlinx-serialization-json (theme parity test on the JVM) | 1.11.0 | Apache-2.0 | https://github.com/Kotlin/kotlinx.serialization |
| Compose UI test (`org.jetbrains.compose.ui:ui-test`, `ui-test-junit4-android`, `ui-test-manifest`) | 1.12.1 | Apache-2.0 | JetBrains, AndroidX |
| AndroidX Test runner, rules, Espresso core | 1.7.0, 1.7.0, 3.7.0 | Apache-2.0 | https://developer.android.com/testing |
| Catch2 (fetched by CMake for `engine/tests`) | v3.16.0 | Boost Software License 1.0 | https://github.com/catchorg/Catch2 |

## Build tooling (not shipped)

| Tool | Version | Licence |
|---|---|---|
| Gradle (wrapper) | 9.9.1 | Apache-2.0 |
| Android Gradle Plugin | 9.5.3 | Apache-2.0 |
| Google services Gradle plugin, Firebase Crashlytics Gradle plugin (mapping file and native symbol upload) | 4.6.0, 3.0.8 | Apache-2.0 |
| Crashlytics `upload-symbols` (dSYM upload, run from the `firebase-ios-sdk` package checkout) | 13.2.0 | Apache-2.0 |
| Kotlin Gradle Plugin, Compose Multiplatform Gradle plugin, Metro Gradle plugin | 2.5.0, 1.12.1, 1.6.1 | Apache-2.0 |
| CMake (Android SDK package), Ninja | 3.31.6 | BSD-3-Clause, Apache-2.0 |
| Android NDK | 29.0.14206865 | Apache-2.0 / NDK licence |
| fontTools (used once to instance the static font files) | 4.x | MIT |

## Attribution

- `iosApp/` was derived from Kotlin/KMP-App-Template (JetBrains, Apache-2.0): https://github.com/Kotlin/KMP-App-Template
- The Android launcher glyph and the iOS app icon are original placeholder artwork in the project's colours.
- The note-figure glyphs (`shared/ui/src/commonMain/composeResources/drawable/ic_note_*_24.xml`) are original artwork generated by `tools/make-note-glyphs.py`, not Material Symbols.
