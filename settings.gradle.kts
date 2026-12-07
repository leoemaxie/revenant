rootProject.name = "revenant"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
}

// Shared code. `core` has no dependencies; `presentation` is Compose free view logic;
// `ui` is the Compose Multiplatform interface.
include(":core")
include(":presentation")
include(":ui")

// Plain JVM file access shared by the desktop app and the command line tool. Depends on `core` only.
include(":adapters:jvm-files")

// Thin entry points, one per platform. They only provide PlatformServices and call App().
include(":apps:desktop")
include(":apps:android")

// Command line tool for scripts, cron jobs and integration tests. No Compose.
include(":apps:cli")

// Disabled for now: the web Playground needs the wasmJs targets in :core and :ui as well.
// include(":apps:web")
