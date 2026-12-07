package io.github.leoemaxie.revenant.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leoemaxie.revenant.core.model.Severity

/**
 * Revenant's own colors, as Material 3 schemes. Neutrals follow the Windows 11 layering: a flat
 * window color with lighter (or, in dark mode, lighter again) cards on top. The accent is the
 * ghost's green and the alert color is its red. Every text color meets WCAG AA contrast (4.5:1)
 * on the surfaces it is used on.
 *
 * On Android 12 and later the user can switch to the system's own colors instead, see
 * `PlatformServices.systemColorScheme`.
 */
object Brand {
    private val Light =
        lightColorScheme(
            primary = Color(0xFF086A4C),
            onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFC6F0DD),
            onPrimaryContainer = Color(0xFF002115),
            secondary = Color(0xFF3F5A4E),
            onSecondary = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFD3EBDF),
            onSecondaryContainer = Color(0xFF0B1F17),
            tertiary = Color(0xFF8F5200),
            onTertiary = Color(0xFFFFFFFF),
            tertiaryContainer = Color(0xFFFFDDB8),
            onTertiaryContainer = Color(0xFF2C1700),
            error = Color(0xFFB01E31),
            onError = Color(0xFFFFFFFF),
            errorContainer = Color(0xFFFFDAD9),
            onErrorContainer = Color(0xFF410008),
            background = Color(0xFFF3F3F3),
            onBackground = Color(0xFF1A1C1B),
            surface = Color(0xFFF3F3F3),
            onSurface = Color(0xFF1A1C1B),
            surfaceVariant = Color(0xFFE1E6E2),
            onSurfaceVariant = Color(0xFF4B524E),
            outline = Color(0xFF727974),
            outlineVariant = Color(0xFFD6DBD8),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFF9F9F9),
            surfaceContainer = Color(0xFFFFFFFF),
            surfaceContainerHigh = Color(0xFFEBEDEC),
            surfaceContainerHighest = Color(0xFFE4E6E5),
        )

    private val Dark =
        darkColorScheme(
            primary = Color(0xFF7CF5C4),
            onPrimary = Color(0xFF003826),
            primaryContainer = Color(0xFF0E4D3A),
            onPrimaryContainer = Color(0xFFB6F5DB),
            secondary = Color(0xFFB4CCC0),
            onSecondary = Color(0xFF1F352B),
            secondaryContainer = Color(0xFF2C4A3F),
            onSecondaryContainer = Color(0xFFD0EDE0),
            tertiary = Color(0xFFF5B95C),
            onTertiary = Color(0xFF462A00),
            tertiaryContainer = Color(0xFF653E00),
            onTertiaryContainer = Color(0xFFFFDDB8),
            error = Color(0xFFFF6B79),
            onError = Color(0xFF3B0009),
            errorContainer = Color(0xFF5A1620),
            onErrorContainer = Color(0xFFFFDAD9),
            background = Color(0xFF202020),
            onBackground = Color(0xFFE6E8E7),
            surface = Color(0xFF202020),
            onSurface = Color(0xFFE6E8E7),
            surfaceVariant = Color(0xFF3F4642),
            onSurfaceVariant = Color(0xFFC6CBC8),
            outline = Color(0xFF8C938F),
            outlineVariant = Color(0xFF404542),
            surfaceContainerLowest = Color(0xFF1A1A1A),
            surfaceContainerLow = Color(0xFF262626),
            surfaceContainer = Color(0xFF2B2B2B),
            surfaceContainerHigh = Color(0xFF333333),
            surfaceContainerHighest = Color(0xFF3B3B3B),
        )

    /** The brand scheme for the light or the dark appearance. */
    fun scheme(dark: Boolean): ColorScheme = if (dark) Dark else Light
}

/**
 * Revenant's palette. [RevenantTheme] selects a Material scheme and every color read afterwards
 * follows it, so the same screens work with the brand colors and with Android's system colors.
 */
object Palette {
    private var current by mutableStateOf(Brand.scheme(dark = true))

    /** Makes [scheme] the one every color below is read from. */
    fun use(scheme: ColorScheme) {
        current = scheme
    }

    /** The whole Material scheme, for the few places that need a container or an "on" color. */
    val Scheme: ColorScheme get() = current

    val Background get() = current.background
    val Surface get() = current.surfaceContainer
    val SurfaceRaised get() = current.surfaceContainerHigh
    val Outline get() = current.outlineVariant
    val Mist get() = current.onSurface
    val Faded get() = current.onSurfaceVariant
    val Ectoplasm get() = current.primary
    val Candle get() = current.tertiary
    val Blood get() = current.error
    val LostLine get() = current.error.copy(alpha = LINE_TINT_ALPHA)
    val KeptLine get() = current.primary.copy(alpha = LINE_TINT_ALPHA)

    /** Accent color for a severity. */
    fun severity(severity: Severity): Color =
        when (severity) {
            Severity.HIGH -> Blood
            Severity.MEDIUM -> Candle
            Severity.LOW -> Faded
        }

    private const val LINE_TINT_ALPHA = 0.16f
}

/**
 * Applies [scheme] to Material components and to [Palette], with Revenant's type and shapes. On
 * desktop the 48 point minimum touch target is dropped, so a 32 point button is 32 points high.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RevenantTheme(
    scheme: ColorScheme,
    content: @Composable () -> Unit,
) {
    Palette.use(scheme)
    MaterialTheme(
        colorScheme = scheme,
        typography = Type.material(),
        shapes = Metrics.shapes(),
    ) {
        if (Metrics.desktop) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp, content = content)
        } else {
            content()
        }
    }
}

/** Spacing scale in density independent pixels. */
object Spacing {
    val Xs = 4.dp
    val S = 8.dp
    val M = 12.dp
    val L = 16.dp
    val Xl = 24.dp
    val Xxl = 40.dp
}

/**
 * Density and shape of the layout. Desktop apps are denser than phone apps and follow the Windows
 * 11 shapes: small 4 point corners on controls, 8 point cards. Phones get Material's larger touch
 * targets and rounder shapes. The desktop entry point turns [desktop] on through
 * `PlatformServices.desktopStyle`.
 */
object Metrics {
    /** True for the dense desktop layout. */
    var desktop by mutableStateOf(false)

    /** [phone] on touch platforms and [desktop] on desktops. */
    fun <T> pick(
        desktop: T,
        phone: T,
    ): T = if (this.desktop) desktop else phone

    /** Height of a button or text field. */
    val ControlHeight get() = pick(32.dp, 40.dp)

    /** Height of a sidebar item. */
    val NavHeight get() = pick(36.dp, 48.dp)

    /** Corners of buttons and menus. */
    val ControlShape get() = pick(RoundedCornerShape(4.dp), RoundedCornerShape(50))

    /** Corners of text fields and rows inside a card. */
    val FieldShape get() = pick(RoundedCornerShape(4.dp), RoundedCornerShape(12.dp))

    /** Corners of cards and notice strips. */
    val CardShape get() = pick(RoundedCornerShape(8.dp), RoundedCornerShape(16.dp))

    /** Corners of navigation items. */
    val NavShape get() = pick(RoundedCornerShape(4.dp), RoundedCornerShape(28.dp))

    /** The Material shape scale for this density. */
    fun shapes(): Shapes =
        Shapes(
            extraSmall = RoundedCornerShape(4.dp),
            small = pick(RoundedCornerShape(4.dp), RoundedCornerShape(8.dp)),
            medium = pick(RoundedCornerShape(8.dp), RoundedCornerShape(12.dp)),
            large = pick(RoundedCornerShape(8.dp), RoundedCornerShape(16.dp)),
            extraLarge = pick(RoundedCornerShape(8.dp), RoundedCornerShape(28.dp)),
        )
}

/**
 * Text styles. They use the platform's own UI font (Segoe UI on Windows, San Francisco on macOS,
 * Roboto on Android). Code and note content use a monospace face so lines align in comparisons.
 * On desktop the sizes follow the 14 and 12 point rhythm of native apps.
 */
object Type {
    private val Sans = FontFamily.Default

    val Display
        get() =
            TextStyle(
                color = Palette.Mist,
                fontFamily = Sans,
                fontSize = Metrics.pick(26.sp, 30.sp),
                lineHeight = Metrics.pick(32.sp, 36.sp),
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
            )
    val Title
        get() =
            TextStyle(
                color = Palette.Mist,
                fontFamily = Sans,
                fontSize = Metrics.pick(20.sp, 22.sp),
                lineHeight = Metrics.pick(26.sp, 28.sp),
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.2).sp,
            )
    val Heading
        get() =
            TextStyle(
                color = Palette.Mist,
                fontFamily = Sans,
                fontSize = Metrics.pick(14.sp, 16.sp),
                lineHeight = Metrics.pick(20.sp, 22.sp),
                fontWeight = FontWeight.SemiBold,
            )
    val Body
        get() =
            TextStyle(
                color = Palette.Mist,
                fontFamily = Sans,
                fontSize = Metrics.pick(14.sp, 15.sp),
                lineHeight = Metrics.pick(20.sp, 23.sp),
            )
    val Caption
        get() =
            TextStyle(
                color = Palette.Faded,
                fontFamily = Sans,
                fontSize = Metrics.pick(12.sp, 13.sp),
                lineHeight = Metrics.pick(17.sp, 19.sp),
            )
    val Label
        get() =
            TextStyle(
                color = Palette.Mist,
                fontFamily = Sans,
                fontSize = Metrics.pick(13.sp, 14.sp),
                lineHeight = Metrics.pick(18.sp, 20.sp),
                fontWeight = Metrics.pick(FontWeight.Medium, FontWeight.SemiBold),
            )
    val Code
        get() =
            TextStyle(
                color = Palette.Mist,
                fontSize = Metrics.pick(13.sp, 13.5.sp),
                fontFamily = FontFamily.Monospace,
                lineHeight = Metrics.pick(19.sp, 21.sp),
            )

    /**
     * The Material type scale built from the styles above, without colors, so Material components
     * take their text color from the component that holds them.
     */
    fun material(): Typography {
        val none = Color.Unspecified
        return Typography(
            headlineSmall = Display.copy(color = none),
            titleLarge = Title.copy(color = none),
            titleMedium = Heading.copy(color = none),
            titleSmall = Label.copy(color = none),
            bodyLarge = Body.copy(color = none),
            bodyMedium = Body.copy(color = none),
            bodySmall = Caption.copy(color = none),
            labelLarge = Label.copy(color = none),
            labelMedium = Caption.copy(color = none, fontWeight = FontWeight.Medium),
            labelSmall = Caption.copy(color = none),
        )
    }
}
