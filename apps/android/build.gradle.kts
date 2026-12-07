plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

// The release workflow passes -PappVersion=1.2.3 from the tag. Local builds use 1.0.0.
val appVersion: String = (findProperty("appVersion") as String?)?.removePrefix("v") ?: "1.0.0"

/** 1.2.3 becomes 10203, so every release has a higher version code than the one before. */
fun versionCodeOf(version: String): Int {
    val (major, minor, patch) =
        (
            version
                .substringBefore('-')
                .split('.')
                .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 } + listOf(0, 0, 0)
        ).take(3)
    return (major * 10_000 + minor * 100 + patch).coerceAtLeast(1)
}

// Release signing reads everything from the environment and is skipped when it is absent, so local
// and debug builds work without a keystore. Never commit a keystore. See docs/releasing.md.
val releaseKeystore: String? = System.getenv("REVENANT_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }

android {
    namespace = "io.github.leoemaxie.revenant.android"
    // Compose 1.13 libraries require API 37.1 or later, a minor release of 37, so the plain Int form no
    // longer fits. 37.2 is the installed one.
    compileSdk {
        version =
            release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = 2
            }
    }

    defaultConfig {
        applicationId = "io.github.leoemaxie.revenant"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = versionCodeOf(appVersion)
        versionName = appVersion
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("REVENANT_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("REVENANT_KEY_ALIAS")
                keyPassword = System.getenv("REVENANT_KEY_PASSWORD")
            }
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())
}

dependencies {
    implementation(projects.ui)
    // AndroidServices returns the system's dynamic color scheme, which is a Material 3 type.
    implementation(libs.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.work.runtime)
}
