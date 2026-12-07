package io.github.leoemaxie.revenant.ui.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.leoemaxie.revenant.ui.platform.PlatformServices

/**
 * How the app is colored. It is one choice for the whole app, not per vault, so it is kept under
 * its own storage key. Where the platform offers system colors, such as Material You on Android 12
 * and later, they are used unless the user switches back to Revenant's own colors.
 */
class Appearance(
    private val services: PlatformServices,
) {
    /** True when the system's colors are used. Only has an effect when [available] is true. */
    var useSystemColors by mutableStateOf(true)
        private set

    /** True when the platform can supply its own colors, so the choice is worth showing. */
    val available: Boolean get() = services.systemColorScheme(dark = false) != null

    /** Reads the saved choice. */
    suspend fun load() {
        val saved = runCatching { services.storage.load(KEY) }.getOrNull()?.trim()
        useSystemColors = saved != BRAND
    }

    /** Saves and applies the choice. */
    suspend fun setUseSystemColors(on: Boolean) {
        useSystemColors = on
        runCatching { services.storage.save(KEY, if (on) SYSTEM else BRAND) }
    }

    private companion object {
        const val KEY = "app:appearance"
        const val SYSTEM = "system"
        const val BRAND = "brand"
    }
}
