// :androidApp — thin Android shell: Application (Metro graph) and MainActivity (Compose host).
import com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension

plugins {
    id("tembra.android.app")
    // Crash reporting (docs/crash-reporting.md, constitution v1.4.0): the official Crashlytics plugin, and google-services
    // when google-services.json is present, applied by the convention beside AGP.
    id("tembra.android.crashlytics")
}

// Crash reporting: google-services.json is the owner's git-ignored copy, or the Play workflow's, written from the
// `firebase` environment's secret on main. Without it (a fork, a pull request, a contributor) the app builds with no
// Firebase configuration, Firebase finds nothing to start, and no build uploads anything.
val firebaseConfigured: Boolean = layout.projectDirectory.file("google-services.json").asFile.isFile

// Google Play needs a larger version code on every upload: the Play workflow passes the number of commits on main as
// -Ptembra.versionCode (docs/google-play-publishing.md); local builds keep 1. The version name comes from
// gradle.properties, with the build number appended when there is one: "0.1.0 (370)".
val playVersionCode: Provider<Int> = providers.gradleProperty("tembra.versionCode").map(String::toInt)
val baseVersionName: String = providers.gradleProperty("tembra.versionName").get()

android {
    namespace = "audio.tembra.android"
    defaultConfig {
        applicationId = "com.tembraaudio"
        versionCode = playVersionCode.getOrElse(1)
        versionName = baseVersionName + playVersionCode.map { " ($it)" }.getOrElse("")
        // The engine ships for these two ABIs only (tembra.android.native; specs/001-project-scaffold/research.md R4).
        // Without the same filter here the androidx libraries' 32-bit copies give the bundle armeabi-v7a and x86
        // folders, and Google Play would offer the app to 32-bit devices, where loading the engine fails.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }
    // BuildConfig.DEBUG gates the developer-view launch argument (feature 002, FR-022).
    buildFeatures {
        buildConfig = true
    }
    buildTypes {
        // Shrunk and obfuscated since feature 008 (spec FR-005a, D3): R8 is what lays the startup profile's classes
        // out together, and it makes the app smaller. Keep rules live in src/main/keepRules/*.keep (AGP 9.3 reads
        // them with either DSL), each with its reason; docs/research/r8-configuration-analysis.md has the analysis.
        // Still the legacy switches, not AGP 9.3's `optimization { enable = true }`: the baseline-profile plugin
        // (1.5.0, and 1.6.0-alpha01) derives nonMinifiedRelease with initWith(release) + isMinifyEnabled = false,
        // which does not switch the new block off, so the profile-generation build came out shrunk (2026-11-05).
        // No signing config: the bundle leaves Gradle unsigned and the Play workflow signs it with the upload key in a
        // separate job that never runs Gradle (docs/google-play-publishing.md § Keys and credentials).
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // The engine's symbol table rides in the bundle, so Play Console names the C++ frames of a crash or ANR.
            ndk.debugSymbolLevel = "SYMBOL_TABLE"
        }
        // Measurement build (feature 007, D3): release optimisations, profileable, debug signing so the
        // pipeline can install it fresh. Macrobenchmark (:perf-benchmarks) targets this type; build it with
        // `-Ptembra.perf=true` so the generated PerfBuild/PerfNames and the engine's TEMBRA_TRACING match.
        create("perf") {
            initWith(getByName("release"))
            isProfileable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
        // Crash reports come from the release build type alone. Debug, perf and the baseline-profile builds start
        // Crashlytics with collection off (the manifest's firebase_crashlytics_collection_enabled, set per variant in
        // androidComponents below), and only release uploads its R8 mapping file and the engine's native symbols, and
        // only when the config is present.
        configureEach {
            val reportsCrashes = name == "release"
            configure<CrashlyticsExtension> {
                mappingFileUploadEnabled = reportsCrashes && firebaseConfigured
                nativeSymbolUploadEnabled = reportsCrashes && firebaseConfigured
            }
        }
    }
}

// The Crashlytics plugin uploads the mapping file with the build but leaves the native symbols to a task of their own;
// every release build that carries the config runs it, so the engine's frames are readable in any crash it reports.
if (firebaseConfigured) {
    tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" }.configureEach {
        finalizedBy("uploadCrashlyticsSymbolFileRelease")
    }
}

// Baseline profile consumer (feature 008, contracts/build-config.md): generation is on demand
// (`uv run tracepulse profile generate`), never during a build; the two files are committed; one copy
// in src/main serves every variant; no filter, so the framework rules the journeys exercise stay in.
baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
    mergeIntoMain = true
    warnings {
        // The three variants below are disabled on purpose; the plugin need not say so on every build.
        disabledVariants = false
    }
}

// A release-like build never ships without a committed profile (feature 008, FR-006, D9): the check runs before
// the ART-profile merge of the `release` and `perf` variants only — never for nonMinifiedRelease, which is the
// generation build that must succeed before any profile exists, and never for debug.
val checkBaselineProfileCommitted = tasks.register("checkBaselineProfileCommitted") {
    group = "verification"
    description = "Fails when src/main/generated/baselineProfiles/baseline-prof.txt is missing or has no rule"
    val profile = layout.projectDirectory.file("src/main/generated/baselineProfiles/baseline-prof.txt")
    inputs.files(profile).withPropertyName("baselineProfile")
    doLast {
        val file = profile.asFile
        val hasRule = file.isFile && file.useLines { lines -> lines.any { it.isNotBlank() && !it.startsWith("#") } }
        if (!hasRule) {
            throw GradleException(
                "no committed baseline profile: run `uv run tracepulse profile generate --device <id>` from app/perf " +
                    "(expected a rule in $file)"
            )
        }
    }
}

// The coverage test reads these two files at run time; without them as inputs Gradle serves the test from the
// cache when only a rule or the profile changed (seen 2026-10-12: a rule pointed at a missing class and the lane
// stayed green), which would make the check a no-op in the lane and in `profile generate`.
tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
    inputs.files(
        layout.projectDirectory.file("baseline-profile-coverage.txt"),
        layout.projectDirectory.file("src/main/generated/baselineProfiles/baseline-prof.txt"),
    ).withPropertyName("baselineProfileCoverageInputs").withPathSensitivity(PathSensitivity.RELATIVE)
}

androidComponents {
    beforeVariants { variant ->
        // The plugin adds nonMinified<Type> and benchmark<Type> for every non-debuggable type. Only
        // nonMinifiedRelease is used (the generation target, D1); the rest would just configure.
        if (variant.buildType in setOf("benchmarkRelease", "benchmarkPerf", "nonMinifiedPerf")) {
            variant.enable = false
        }
    }
    onVariants { variant ->
        // Crash collection is on in the release variant alone. Set per variant rather than per build type: the
        // baseline-profile plugin derives nonMinifiedRelease with initWith(release), which copies release's placeholders,
        // so a build-type value would switch collection on in the profile-generation build.
        variant.manifestPlaceholders.put("crashlyticsCollectionEnabled", (variant.buildType == "release").toString())
        if (variant.buildType in setOf("release", "perf")) {
            val mergeTask = "merge${variant.name.replaceFirstChar { it.uppercase() }}ArtProfile"
            tasks.matching { it.name == mergeTask }.configureEach { dependsOn(checkBaselineProfileCommitted) }
        }
    }
}

dependencies {
    implementation(project(":shared:ui"))
    implementation(project(":shared:engine"))
    implementation(project(":shared:data"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.metrox.viewmodel.compose)
    // Metro generates AndroidAppGraph here, and the shared AppBindings expose the one DataStore<Preferences> (feature 004).
    implementation(libs.androidx.datastore.preferences.core)
    // AndroidMicrophonePermission suspends on the activity result (feature 003, research R6).
    implementation(libs.kotlinx.coroutines.core)
    // AndroidAudioFilePicker hands the importer an Okio source over the picked document (feature 009, research R11).
    implementation(libs.okio)
    // Writes the shipped baseline profile into ART's profile directory on the first launch, so a direct
    // `adb install` benefits (feature 008, FR-006) and the comparison's Partial(Require) state can rely on it (D4).
    implementation(libs.androidx.profileinstaller)
    // Crash reporting (docs/crash-reporting.md): Crashlytics with its NDK handler, declared here and in no other module
    // (constitution v1.4.0, Principle VI). It starts itself through Firebase's content provider, so the app has no
    // Firebase code; without google-services.json there is nothing for it to start.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.crashlytics.ndk)
    // play-services-basement, which Crashlytics brings, asks for androidx.fragment 1.1.0; the activity-result API needs
    // 1.3.0 or newer, and lint fails the release build on the old one. The constraint holds it to the catalogue's line.
    constraints {
        implementation(libs.androidx.fragment)
    }
    // Debug builds report leaked activities and services (app/README.md § Memory leaks); release, perf and the
    // baseline-profile generation build (nonMinifiedRelease) never carry it.
    debugImplementation(libs.leakcanary.android)
    // MemoryLeakTest asserts that closed windows and a stopped playback service are collected.
    androidTestImplementation(libs.leakcanary.android.instrumentation)
    // AndroidMicrophonePermissionTest (feature 003) and the feature 004 host and picker tests are instrumented tests of this module.
    androidTestImplementation(libs.androidx.test.runner)
    // AndroidBackgroundPlaybackHostTest (feature 004): ServiceTestRule binds the metronome foreground service.
    androidTestImplementation(libs.androidx.test.rules)
    // AndroidMicrophonePermissionTest answers the system's microphone prompt where the platform refuses the runner's
    // grant (ColorOS without "Disable permission monitoring", 2026-10-16).
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.kotlinx.coroutines.core)
    // Feature 011's desktop tests (androidTest/.../desktop/: window resize, minimum, full screen, focus return) read the
    // free-form window's bounds with WindowMetricsCalculator.
    androidTestImplementation(libs.androidx.window)
    // The app itself ships androidx.window through Material 3 adaptive, and the build holds the test classpath to the
    // app's own versions: with the catalogue's 1.5.1 for the tests alone and 1.5.0 arriving for the app, the device
    // tests' classpath did not resolve ("strictly 1.5.0", after the update of 2026-11). The constraint gives the app's
    // classpath the catalogue's version too, so one line moves both.
    constraints {
        implementation(libs.androidx.window)
    }
    // PointerShapesDesktopTest starts a long import through the session, which takes beats from the domain module.
    androidTestImplementation(project(":shared:core"))
    // BaselineProfileCoverageTest (feature 008, FR-011): a JVM test over two text files of this module. The JUnit 4
    // variant is named because the Kotlin plugin's framework inference covers KMP commonTest, not a plain Android
    // module's unit tests (`kotlin.test.Test` stayed unresolved with `kotlin-test` alone).
    testImplementation(libs.kotlin.test.junit)
    // The producer of the profile is the Macrobenchmark module, which joins the build only for measurement
    // runs (settings.gradle.kts); the generation task exists only then (feature 008, D1).
    if (providers.gradleProperty("tembra.perf").isPresent) {
        baselineProfile(project(":perf-benchmarks"))
    }
}
