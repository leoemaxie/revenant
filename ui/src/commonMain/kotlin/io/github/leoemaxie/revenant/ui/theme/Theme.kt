package io.github.leoemaxie.revenant.ui.theme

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

/** One complete set of colours. Revenant has a dark and a light scheme. */
class Colors(
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val outline: Color,
    val mist: Color,
    val faded: Color,
    val ectoplasm: Color,
    val candle: Color,
    val blood: Color,
    val lostLine: Color,
    val keptLine: Color,
)

private val DarkColors =
    Colors(
        background = Color(0xFF0B0A10),
        surface = Color(0xFF15131D),
        surfaceRaised = Color(0xFF1F1B2B),
        outline = Color(0xFF332D45),
        mist = Color(0xFFEDE9F7),
        faded = Color(0xFFA59FBD),
        ectoplasm = Color(0xFF7CF5C4),
        candle = Color(0xFFF5B95C),
        blood = Color(0xFFFF6B79),
        lostLine = Color(0x33FF6B79),
        keptLine = Color(0x267CF5C4),
    )

private val LightColors =
    Colors(
        background = Color(0xFFF6F4FA),
        surface = Color(0xFFFFFFFF),
        surfaceRaised = Color(0xFFEDE9F5),
        outline = Color(0xFFD3CCE2),
        mist = Color(0xFF1B1826),
        faded = Color(0xFF5B5473),
        ectoplasm = Color(0xFF0B7A58),
        candle = Color(0xFF8F5200),
        blood = Color(0xFFC12236),
        lostLine = Color(0x26C12236),
        keptLine = Color(0x1F0B7A58),
    )

/**
 * Revenant's palette. Call [use] once at the top of the UI with the system theme; every colour
 * read afterwards follows it. Body text meets WCAG AA contrast against [Background] in both schemes.
 */
object Palette {
    private var scheme by mutableStateOf(DarkColors)

    /** Switches between the dark and light scheme. */
    fun use(dark: Boolean) {
        scheme = if (dark) DarkColors else LightColors
    }

    val Background get() = scheme.background
    val Surface get() = scheme.surface
    val SurfaceRaised get() = scheme.surfaceRaised
    val Outline get() = scheme.outline
    val Mist get() = scheme.mist
    val Faded get() = scheme.faded
    val Ectoplasm get() = scheme.ectoplasm
    val Candle get() = scheme.candle
    val Blood get() = scheme.blood
    val LostLine get() = scheme.lostLine
    val KeptLine get() = scheme.keptLine

    /** Accent colour for a severity. */
    fun severity(severity: Severity): Color =
        when (severity) {
            Severity.HIGH -> Blood
            Severity.MEDIUM -> Candle
            Severity.LOW -> Faded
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

/** Widest the content grows before it is centred, so lines stay readable on large windows. */
val MaxContentWidth = 1120.dp

/**
 * Text styles. They use the platform's own UI font (Segoe UI on Windows, San Francisco on macOS,
 * Roboto on Android). Code and note content use a monospace face so lines align in comparisons.
 */
object Type {
    private val Sans = FontFamily.Default

    val Display
        get() =
            TextStyle(
                color = Palette.Mist,
                fontFamily = Sans,
                fontSize = 30.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
            )
    val Title
        get() =
            TextStyle(
                color = Palette.Mist,
                fontFamily = Sans,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.2).sp,
            )
    val Heading
        get() =
            TextStyle(
                color = Palette.Mist,
                fontFamily = Sans,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
    val Body get() = TextStyle(color = Palette.Mist, fontFamily = Sans, fontSize = 15.sp, lineHeight = 23.sp)
    val Caption get() = TextStyle(color = Palette.Faded, fontFamily = Sans, fontSize = 13.sp, lineHeight = 19.sp)
    val Label
        get() =
            TextStyle(
                color = Palette.Mist,
                fontFamily = Sans,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
    val Code
        get() =
            TextStyle(
                color = Palette.Mist,
                fontSize = 13.5.sp,
                fontFamily = FontFamily.Monospace,
                lineHeight = 21.sp,
            )
}
