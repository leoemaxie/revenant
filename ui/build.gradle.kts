// Shared Compose Multiplatform screens, components and theme. The view logic lives in `:presentation`.
// Platform specifics come in through PlatformServices, implemented by each app module.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kover)
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())

    jvm("desktop")

    android {
        namespace = "io.github.leoemaxie.revenant.ui"
        // Compose 1.13 libraries require API 37.1 or later, so the minor level is set explicitly, as in apps/android.
        compileSdk {
            version =
                release(libs.versions.android.compileSdk.get().toInt()) {
                    minorApiLevel = 2
                }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
    }

    // wasmJs disabled for now (web Playground only). Re-enable together with `:apps:web`.
    // @OptIn(ExperimentalWasmDsl::class)
    // wasmJs {
    //     browser()
    // }

    sourceSets {
        commonMain.dependencies {
            api(projects.presentation)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.material3)
            implementation(libs.compose.icons.core)
            implementation(libs.navigationevent.compose)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        getByName("desktopTest") {
            dependencies {
                // Compose UI tests render the real screens on the JVM with the Skia renderer. The
                // Compose artifacts in commonMain carry the native binaries for every desktop OS.
                implementation(libs.compose.ui.test)
            }
        }
    }
}
