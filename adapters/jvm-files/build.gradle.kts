// Plain JVM file access shared by the desktop app and the command line tool. Depends on `core`
// only, so the command line tool never pulls in Compose.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kover)
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())
}

dependencies {
    api(projects.core)
    testImplementation(libs.kotlin.test)
}
