// Revenant without a window: for scripts, cron jobs, git hooks and the integration tests.
// Depends on `core` and the shared file adapters only, never on Compose.
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())
}

version = (findProperty("appVersion") as String?)?.removePrefix("v") ?: "1.0.0"

application {
    mainClass.set("io.github.leoemaxie.revenant.cli.MainKt")
    applicationName = "revenant"
    applicationDefaultJvmArgs = listOf("-Drevenant.version=$version")
}

dependencies {
    implementation(projects.adapters.jvmFiles)
    testImplementation(libs.kotlin.test)
}
