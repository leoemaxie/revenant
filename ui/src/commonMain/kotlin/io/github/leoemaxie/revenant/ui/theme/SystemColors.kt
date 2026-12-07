package io.github.leoemaxie.revenant.ui.theme

import androidx.compose.material3.ColorScheme

/**
 * Implemented by a platform's services when it can supply its own Material colors, such as Material
 * You on Android 12 and later. It goes with `PlatformServices.supportsSystemColors`, which the
 * Compose-free code can read.
 */
interface SystemColors {
    /** The system's colors for the dark or light appearance, or null when they are not available. */
    fun systemColorScheme(dark: Boolean): ColorScheme?
}
