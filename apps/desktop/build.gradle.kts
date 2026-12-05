import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())
}

dependencies {
    implementation(projects.ui)
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(libs.kotlin.test)
}

compose.desktop {
    application {
        mainClass = "io.github.leoemaxie.revenant.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Revenant"
            packageVersion = "1.0.0"
            description = "Catches silent sync overwrites in your notes and helps you get the text back."
            vendor = "Team Triumph"
            windows {
                iconFile.set(project.file("icons/revenant.ico"))
                menuGroup = "Revenant"
            }
            linux {
                iconFile.set(project.file("icons/revenant.png"))
            }
        }
    }
}
