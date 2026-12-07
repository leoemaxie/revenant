plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.kover)
}

// One coverage report for the modules that run on the JVM. Run `./gradlew koverXmlReport koverHtmlReport`.
dependencies {
    kover(projects.core)
    kover(projects.presentation)
    kover(projects.ui)
    kover(projects.adapters.jvmFiles)
    kover(projects.apps.desktop)
}

val ktlintVersion: String =
    extensions
        .getByType<VersionCatalogsExtension>()
        .named("libs")
        .findVersion("ktlint")
        .get()
        .requiredVersion

subprojects {
    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    extensions.configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
        version.set(ktlintVersion)
        filter {
            exclude { it.file.path.contains("/build/") }
        }
    }
}

/** Prints how much Kotlin code is shared. Run with `./gradlew sharedCodeReport`. */
tasks.register<Exec>("sharedCodeReport") {
    group = "verification"
    description = "Counts Kotlin lines in shared source sets versus platform source sets."
    commandLine("bash", "scripts/shared-code-report.sh")
}
