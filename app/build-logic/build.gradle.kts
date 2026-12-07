plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(libs.kotlin.gradle.plugin)
    implementation(libs.kotlin.compose.compiler.gradle.plugin)
    // The kotlinx.serialization plugin must share KGP's classloader (feature 009); :shared:core and :shared:data apply it by id.
    implementation(libs.kotlin.serialization.gradle.plugin)
    implementation(libs.android.gradle.plugin)
    implementation(libs.compose.gradle.plugin)
    implementation(libs.metro.gradle.plugin)
    // The Baseline Profile plugin must share AGP's classloader (feature 008); the modules apply it by id.
    implementation(libs.baselineprofile.gradle.plugin)
    // Crash reporting (docs/crash-reporting.md): the google-services and Crashlytics plugins must share AGP's classloader
    // too; applied apart from it, the Crashlytics plugin cannot see AGP's ApplicationAndroidComponentsExtension
    // (firebase/firebase-android-sdk#7652). The tembra.android.crashlytics convention applies both by id.
    implementation(libs.google.services.gradle.plugin)
    implementation(libs.firebase.crashlytics.gradle.plugin)
}

// Gradle generates type-safe accessors for every task type of the applied plugins, including Metro's graph
// analysis tasks, which are marked @ExperimentalMetroGradleApi; opting in keeps the build-logic compile
// warning-free. Convention plugins never call those APIs themselves.
kotlin {
    compilerOptions {
        optIn.add("dev.zacsweers.metro.gradle.ExperimentalMetroGradleApi")
    }
}
