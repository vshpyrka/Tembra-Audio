// :shared:ui — Compose Multiplatform screens, ViewModels, Metro graph and the iOS framework "TembraShared".
plugins {
    id("tembra.kmp.compose")
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "TembraShared"
            isStatic = true
            binaryOption("bundleId", "audio.tembra.shared")
            // Size optimisation for shipped binaries only; Kotlin/Native ignores it for debug builds.
            if (buildType == org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.RELEASE) {
                binaryOption("smallBinary", "true")
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":shared:core"))
            implementation(project(":shared:engine"))
            implementation(project(":shared:data"))
            implementation(libs.androidx.datastore.preferences.core)
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(libs.androidx.lifecycle.runtime.compose)
            implementation(libs.metrox.viewmodel.compose)
            implementation(libs.androidx.navigation3.ui)
            implementation(libs.androidx.lifecycle.viewmodel.navigation3)
            implementation(libs.compose.material3.adaptive)
            implementation(libs.compose.material3.adaptive.navigation.suite)
            // The Projects library's relative times need the local wall clock (feature 009, FR-051).
            implementation(libs.kotlinx.datetime)
        }
        androidMain.dependencies {
            // ReportFirstContentDrawn's Android actual is activity-compose's ReportDrawnWhen (feature 007).
            implementation(libs.androidx.activity.compose)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.kotlinx.serialization.json)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.compose.ui.test.junit4.android)
            implementation(libs.androidx.compose.ui.test.manifest)
            // Compose UI tests idle through Espresso; older Espresso uses a hidden InputManager API removed in Android 17.
            implementation(libs.androidx.test.espresso.core)
        }
    }
}

compose.resources {
    publicResClass = false
    packageOfResClass = "audio.tembra.ui.resources"
}

// ThemeJsonParityTest reads design/stitch/theme.json from the repository root.
tasks.withType<Test>().configureEach {
    systemProperty("tembra.repoRoot", rootDir.parentFile.absolutePath)
    // The allocation tests (`*AllocationTest`) count the bytes a frame's code allocates. HotSpot's optimising compiler
    // removes an allocation that does not leave its method, a number boxed on its way through a generic range for
    // one, and the tests then read zero for code that allocates on every frame on Android, whose runtime does not.
    // With the removals off (of objects that stay in their method, and of boxes that are only unboxed again) the count
    // is the code's own.
    jvmArgs("-XX:-DoEscapeAnalysis", "-XX:-EliminateAllocations", "-XX:-EliminateAutoBox")
    // UiTestEntryPointTest reads every source set of the module, the ones the host lane does not compile among them:
    // a change to any of them runs the host tests again instead of leaving them up to date.
    inputs.dir(layout.projectDirectory.dir("src"))
        .withPropertyName("moduleSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
