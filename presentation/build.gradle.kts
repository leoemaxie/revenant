// Presentation logic shared by every front end: VaultSession, the controllers, the formatting helpers
// and the PlatformServices interface. It has no Compose and no platform API, so the Compose app, the
// terminal UI and tests all drive the same code. See docs/adr/0006-presentation-module-and-tui.md.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kover)
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())

    jvm()

    android {
        namespace = "io.github.leoemaxie.revenant.presentation"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
    }

    // wasmJs disabled for now (web Playground only). Re-enable together with `:apps:web`.

    sourceSets {
        commonMain.dependencies {
            api(projects.core)
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
