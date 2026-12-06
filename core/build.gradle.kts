// Pure Kotlin domain logic. This module must never depend on a library or a platform API, so that
// every line of it runs and is tested identically on every target. See docs/adr/0001.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kover)
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())

    jvm()

    android {
        namespace = "io.github.leoemaxie.revenant.core"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
    }

    // wasmJs disabled for now (web Playground only). Re-enable together with `:apps:web`.
    // @OptIn(ExperimentalWasmDsl::class)
    // wasmJs {
    //     browser()
    //     nodejs()
    // }

    sourceSets {
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
