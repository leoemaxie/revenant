import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kover)
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())
}

// The release workflow passes -PappVersion=1.2.3 from the tag. Local builds use 1.0.0.
val appVersion: String = (findProperty("appVersion") as String?)?.removePrefix("v") ?: "1.0.0"

/** MSI needs MAJOR.MINOR.BUILD with numbers only, so any suffix such as -beta.1 is dropped. */
fun installerVersion(version: String): String {
    val numbers =
        version
            .substringBefore('-')
            .substringBefore('+')
            .split('.')
            .map { part -> part.takeWhile { it.isDigit() }.ifEmpty { "0" } }
    return (numbers + listOf("0", "0", "0")).take(3).joinToString(".")
}

dependencies {
    implementation(projects.ui)
    implementation(projects.adapters.jvmFiles)
    // These carry the native binaries for every desktop OS. Packaging drops the ones it does not need.
    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(libs.kotlin.test)
}

compose.desktop {
    application {
        mainClass = "io.github.leoemaxie.revenant.desktop.MainKt"
        jvmArgs += "-Drevenant.version=$appVersion"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Revenant"
            packageVersion = installerVersion(appVersion)
            description = "Catches silent sync overwrites in your notes and helps you get the text back."
            vendor = "Team Triumph"
            windows {
                iconFile.set(project.file("icons/revenant.ico"))
                menuGroup = "Revenant"
                upgradeUuid = "6f2c1c63-6d1c-4f53-9a4c-1f6f0d7f3a10"
            }
            linux {
                iconFile.set(project.file("icons/revenant.png"))
            }
            macOS {
                // jpackage on macOS rejects a major version of 0, so 0.x.y is packaged as 1.x.y.
                val mac = installerVersion(appVersion).split('.')
                val macVersion = (listOf(mac[0].toInt().coerceAtLeast(1).toString()) + mac.drop(1)).joinToString(".")
                packageVersion = macVersion
                dmgPackageVersion = macVersion
            }
        }
    }
}
